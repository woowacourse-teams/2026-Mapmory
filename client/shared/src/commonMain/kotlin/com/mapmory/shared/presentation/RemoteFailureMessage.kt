package com.mapmory.shared.presentation

import com.mapmory.shared.data.remote.ConnectionFailureKind
import com.mapmory.shared.data.remote.MapmoryApiException
import com.mapmory.shared.data.remote.MapmoryConnectionException
import com.mapmory.shared.data.remote.MapmoryRemoteRequestException
import com.mapmory.shared.localization.getString
import mapmoryclient.shared.generated.resources.Res
import mapmoryclient.shared.generated.resources.network_connection_failed
import mapmoryclient.shared.generated.resources.network_request_failed
import mapmoryclient.shared.generated.resources.network_timed_out
import org.jetbrains.compose.resources.StringResource

internal fun Throwable.remoteFailureMessageResource(): StringResource? = when (this) {
    is MapmoryConnectionException -> when (kind) {
        ConnectionFailureKind.UNAVAILABLE -> Res.string.network_connection_failed
        ConnectionFailureKind.TIMEOUT -> Res.string.network_timed_out
    }
    is MapmoryRemoteRequestException -> Res.string.network_request_failed
    is MapmoryApiException -> Res.string.network_request_failed.takeIf { message == null }
    else -> null
}

internal suspend fun Throwable.localizedFailureMessage(): String? =
    remoteFailureMessageResource()?.let { getString(it) } ?: message
