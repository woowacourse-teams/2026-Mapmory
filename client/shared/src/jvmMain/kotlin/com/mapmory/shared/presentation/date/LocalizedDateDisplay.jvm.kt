package com.mapmory.shared.presentation.date

import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

internal actual fun formatLocalDate(
    date: LocalDate,
    localeTag: String,
    includeWeekday: Boolean,
): String {
    val style = if (includeWeekday) FormatStyle.FULL else FormatStyle.MEDIUM
    return DateTimeFormatter.ofLocalizedDate(style)
        .withLocale(Locale.forLanguageTag(localeTag))
        .format(date.toJavaLocalDate())
}
