package com.coachchicken

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toNSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone

private fun formatter(pattern: String) = NSDateFormatter().apply {
    dateFormat = pattern
    locale = NSLocale.currentLocale
    timeZone = NSTimeZone.localTimeZone
}

actual fun formatCardTime(instant: Instant): String = formatter("HH:mm EEE dd MMM ''yy").stringFromDate(instant.toNSDate())

actual fun formatDayTitle(date: LocalDate): String =
    formatter("EEE d MMM yyyy").stringFromDate(date.atTime(LocalTime(12, 0)).toInstant(TimeZone.currentSystemDefault()).toNSDate())
