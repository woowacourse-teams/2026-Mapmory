package com.mapmory.shared.presentation.map

import com.mapmory.shared.R
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.mapmory.shared.presentation.map.domain.GeoPoint

@Composable
actual fun rememberCurrentLocationActions(
    onLocation: (GeoPoint) -> Unit,
    onError: (String) -> Unit,
    cachedLocationMaxAgeMillis: Long,
): CurrentLocationActions {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val manager = remember(context) { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    val latestLocation = rememberUpdatedState(onLocation)
    val latestError = rememberUpdatedState(onError)
    var isLoading by remember { mutableStateOf(false) }
    var requestId by remember { mutableStateOf(0) }
    var permissionRequestId by remember { mutableStateOf(0) }
    var showPermissionSettings by remember { mutableStateOf(false) }
    var showLocationServicesSettings by remember { mutableStateOf(false) }
    val cancellationSignals = remember { mutableListOf<CancellationSignal>() }
    var timeout by remember { mutableStateOf<Runnable?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val isEmulator = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"

    fun clearPendingRequest() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        val signals = cancellationSignals.toList()
        cancellationSignals.clear()
        signals.forEach { it.cancel() }
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun showSettingsIfPermissionWasPermanentlyDenied() {
        val hasRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.ACCESS_FINE_LOCATION) ||
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.ACCESS_COARSE_LOCATION)
        } ?: true
        if (!hasLocationPermission() && !hasRationale) showPermissionSettings = true
    }

    fun finish(id: Int, location: Location?, error: String? = null) {
        if (!isLoading || id != requestId) return
        isLoading = false
        clearPendingRequest()
        if (location == null) {
            latestError.value(
                error ?: context.getString(R.string.platform_location_unavailable),
            )
        } else {
            latestLocation.value(GeoPoint(location.longitude.toFloat(), location.latitude.toFloat()))
        }
    }

    lateinit var requestLocation: (Int) -> Unit
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val id = permissionRequestId
        if (isLoading && id == requestId) {
            if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            ) {
                requestLocation(id)
            } else {
                finish(id, null, context.getString(R.string.platform_location_permission_to_view))
                showSettingsIfPermissionWasPermanentlyDenied()
            }
        }
    }

    requestLocation = requestLocation@{ id ->
        try {
            val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
            if (!LocationManagerCompat.isLocationEnabled(manager) || providers.isEmpty()) {
                finish(id, null, context.getString(R.string.platform_location_provider_unavailable))
                showLocationServicesSettings = true
            } else {
                val now = SystemClock.elapsedRealtimeNanos()
                val recentLocation = providers.mapNotNull { provider ->
                    try {
                        manager.getLastKnownLocation(provider)
                    } catch (_: SecurityException) {
                        null
                    }
                }.filter {
                    isRecentCurrentLocation(
                        nowNanos = now,
                        locationNanos = it.elapsedRealtimeNanos,
                        maxAgeNanos = cachedLocationMaxAgeMillis * 1_000_000L,
                    )
                }
                    .maxByOrNull { it.elapsedRealtimeNanos }
                if (recentLocation != null) {
                    finish(id, recentLocation)
                    return@requestLocation
                }
                timeout = Runnable {
                    finish(
                        id,
                        null,
                        if (isEmulator) context.getString(R.string.platform_location_emulator_setup_required)
                        else context.getString(R.string.platform_location_android_slow),
                    )
                }.also { handler.postDelayed(it, LocationRequestTimeoutMillis) }
                val pendingProviders = providers.toMutableSet()
                fun onResult(provider: String, location: Location?) {
                    if (!isLoading || id != requestId) return
                    pendingProviders.remove(provider)
                    if (location != null) {
                        finish(id, location)
                    } else if (pendingProviders.isEmpty()) {
                        finish(
                            id,
                            null,
                            if (isEmulator) context.getString(R.string.platform_location_emulator_setup_or_search)
                            else context.getString(R.string.platform_location_signal_or_network),
                        )
                    }
                }
                // 한 제공자가 실패해도 다른 제공자의 현재 위치 결과를 기다린다.
                for (provider in providers) {
                    if (!isLoading || id != requestId) break
                    val signal = CancellationSignal()
                    cancellationSignals.add(signal)
                    try {
                        LocationManagerCompat.getCurrentLocation(
                            manager,
                            provider,
                            signal,
                            { command -> handler.post(command) },
                        ) { onResult(provider, it) }
                    } catch (_: SecurityException) {
                        if (hasLocationPermission()) onResult(provider, null) else {
                            finish(id, null, context.getString(R.string.platform_location_permission_revoked))
                            showSettingsIfPermissionWasPermanentlyDenied()
                        }
                    } catch (_: IllegalArgumentException) {
                        onResult(provider, null)
                    }
                }
            }
        } catch (_: SecurityException) {
            finish(id, null, context.getString(R.string.platform_location_permission_needed))
            showSettingsIfPermissionWasPermanentlyDenied()
        } catch (_: IllegalArgumentException) {
            finish(id, null, context.getString(R.string.platform_location_service_check))
        }
    }

    fun cancel() {
        requestId += 1
        isLoading = false
        clearPendingRequest()
        showPermissionSettings = false
        showLocationServicesSettings = false
    }

    DisposableEffect(manager) {
        onDispose { cancel() }
    }

    if (showPermissionSettings) {
        LocationSettingsDialog(
            onDismiss = { showPermissionSettings = false },
            onOpenSettings = {
                showPermissionSettings = false
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (_: Exception) {
                    latestError.value(context.getString(R.string.platform_location_app_settings_failed))
                }
            },
        )
    }
    if (showLocationServicesSettings) {
        LocationSettingsDialog(
            title = context.getString(R.string.platform_location_services_off),
            message = context.getString(R.string.platform_location_services_off_message),
            openSettingsLabel = context.getString(R.string.platform_location_settings_open),
            onDismiss = { showLocationServicesSettings = false },
            onOpenSettings = {
                showLocationServicesSettings = false
                try {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    latestError.value(context.getString(R.string.platform_location_settings_failed))
                }
            },
        )
    }

    return CurrentLocationActions(
        isLoading = isLoading,
        request = {
            if (!isLoading) {
                requestId += 1
                isLoading = true
                if (hasLocationPermission()) {
                    requestLocation(requestId)
                } else {
                    permissionRequestId = requestId
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            }
        },
        cancel = ::cancel,
    )
}

private const val LocationRequestTimeoutMillis = 15_000L
