package com.coachchicken

import kotlinx.datetime.Instant

/** When a plank happened, for its card ("07:15 Tue 03 Nov '26"), in the phone's time zone and language. */
expect fun formatCardTime(instant: Instant): String

/** A day's heading in the calendar's day view ("Tue 3 Nov 2026"), in the phone's language. */
expect fun formatDayTitle(date: kotlinx.datetime.LocalDate): String
