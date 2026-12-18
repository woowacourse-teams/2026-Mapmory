package com.mapmory.shared.presentation.date

import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterFullStyle
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeIntervalSince1970
import platform.Foundation.NSTimeZone

internal actual fun formatLocalDate(
    date: LocalDate,
    localeTag: String,
    includeWeekday: Boolean,
): String {
    val formatter = NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = localeTag)
        calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        dateStyle = if (includeWeekday) NSDateFormatterFullStyle else NSDateFormatterMediumStyle
    }
    val utcDate = NSDate(
        timeIntervalSinceReferenceDate = date.toDatePickerEpochMillis() / 1_000.0 - NSTimeIntervalSince1970,
    )
    return formatter.stringFromDate(utcDate)
}
