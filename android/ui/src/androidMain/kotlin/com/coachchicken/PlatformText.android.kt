package com.coachchicken

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaInstant
import kotlinx.datetime.toJavaLocalDate

actual fun formatCardTime(instant: Instant): String =
    DateTimeFormatter.ofPattern("HH:mm EEE dd MMM ''yy", Locale.getDefault()).format(instant.toJavaInstant().atZone(ZoneId.systemDefault()))

actual fun formatDayTitle(date: LocalDate): String =
    DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault()).format(date.toJavaLocalDate())
