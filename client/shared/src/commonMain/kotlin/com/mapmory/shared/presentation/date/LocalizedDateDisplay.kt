package com.mapmory.shared.presentation.date

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.mapmory.shared.localization.appLocaleTag
import kotlinx.datetime.LocalDate

@Composable
internal fun localizedDateDisplay(value: String?, includeWeekday: Boolean = false): String? {
    val localeTag = appLocaleTag()
    return remember(value, localeTag, includeWeekday) {
        value.toStoredLocalDate()?.let { formatLocalDate(it, localeTag, includeWeekday) }
    }
}

// Photo dates can be old dotted values or date-time strings. The captured calendar day is
// already stored in the string, so display it without interpreting the time or its offset.
internal fun String?.toStoredLocalDate(): LocalDate? {
    val match = storedDatePattern.find(this?.trim().orEmpty()) ?: return null
    val (year, month, day) = match.destructured
    return runCatching {
        LocalDate.parse("$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}")
    }.getOrNull()
}

internal expect fun formatLocalDate(date: LocalDate, localeTag: String, includeWeekday: Boolean): String

private val storedDatePattern = Regex("(\\d{4})[.\\-/](\\d{1,2})[.\\-/](\\d{1,2})")
