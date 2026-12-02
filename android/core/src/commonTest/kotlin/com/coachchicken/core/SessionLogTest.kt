package com.coachchicken.core

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionLogTest {
    private val rec = SessionRecord("plank", Instant.parse("2026-11-03T23:30:00Z"), 60_000, true)

    @Test fun roundTrip() = assertEquals(rec, SessionCsv.parse(SessionCsv.format(rec)))

    @Test fun skipsHeaderBlankAndGarbage() {
        val text = listOf(SessionCsv.HEADER, "", "nonsense", SessionCsv.format(rec), "a,b,c,d").joinToString("\n")
        assertEquals(listOf(rec), SessionCsv.parseAll(text))
        assertNull(SessionCsv.parse(SessionCsv.HEADER))
    }

    @Test fun onlyCompletedSessionsCount() {
        val incomplete = rec.copy(startedAt = Instant.parse("2026-11-02T10:00:00Z"), completed = false)
        val days = completedSessionTimes(listOf(rec, incomplete), TimeZone.of("UTC"))
        assertEquals(mapOf(LocalDate(2026, 11, 3) to listOf(LocalTime(23, 30))), days)
    }

    @Test fun daysAndTimesUseLocalZone() {
        // 23:30Z is already the next day in Auckland (UTC+13 in November)
        val days = completedSessionTimes(listOf(rec), TimeZone.of("Pacific/Auckland"))
        assertEquals(mapOf(LocalDate(2026, 11, 4) to listOf(LocalTime(12, 30))), days)
    }

    @Test fun multipleSessionsInADayAreSortedByTime() {
        val evening = rec.copy(startedAt = Instant.parse("2026-11-03T18:00:00Z"))
        val morning = rec.copy(startedAt = Instant.parse("2026-11-03T07:15:00Z"))
        val days = completedSessionTimes(listOf(evening, morning), TimeZone.of("UTC"))
        assertEquals(listOf(LocalTime(7, 15), LocalTime(18, 0)), days.getValue(LocalDate(2026, 11, 3)))
    }
}
