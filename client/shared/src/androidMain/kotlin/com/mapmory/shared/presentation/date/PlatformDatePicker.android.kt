package com.mapmory.shared.presentation.date

import android.app.DatePickerDialog
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mapmory.shared.localization.appLocaleTag
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import java.util.Locale
import kotlin.time.Clock

@Composable
actual fun PlatformDatePicker(
    visible: Boolean,
    initialDate: String?,
    minimumDate: String?,
    maximumDate: String?,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = Locale.forLanguageTag(appLocaleTag())
    val latestOnDateSelected by rememberUpdatedState(onDateSelected)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    var dialog by remember { mutableStateOf<DatePickerDialog?>(null) }

    DisposableEffect(visible, initialDate, minimumDate, maximumDate, context, locale) {
        if (!visible) {
            onDispose { }
        } else {
            val initial = initialDate.toDatePickerLocalDate()
                ?: Clock.System.now()
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                    .date
            var callbackSent = false
            val localizedContext = if (context.resources.configuration.locales[0] == locale) {
                context
            } else {
                ContextThemeWrapper(context, context.theme).apply {
                    applyOverrideConfiguration(Configuration().apply { setLocale(locale) })
                }
            }
            val picker = DatePickerDialog(
                localizedContext,
                { _, year, month, dayOfMonth ->
                    callbackSent = true
                    latestOnDateSelected(LocalDate(year, month + 1, dayOfMonth).toString())
                    latestOnDismiss()
                },
                initial.year,
                initial.month.number - 1,
                initial.day,
            )
            // The framework picker initializes some date labels from the process locale.
            if (locale != Locale.getDefault()) {
                picker.datePicker.dispatchConfigurationChanged(localizedContext.resources.configuration)
            }
            minimumDate
                .toDatePickerLocalDate()
                ?.toDatePickerLocalEpochMillis()
                ?.let { picker.datePicker.minDate = it }
            maximumDate
                .toDatePickerLocalDate()
                ?.toDatePickerLocalEpochMillis()
                ?.let { picker.datePicker.maxDate = it }
            picker.setOnDismissListener {
                if (!callbackSent) latestOnDismiss()
                if (dialog === picker) dialog = null
            }
            dialog = picker
            picker.show()

            onDispose {
                callbackSent = true
                picker.setOnDismissListener(null)
                picker.dismiss()
                if (dialog === picker) dialog = null
            }
        }
    }
}

private fun LocalDate.toDatePickerLocalEpochMillis(): Long =
    atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
