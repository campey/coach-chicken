package com.coachchicken.core

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarGridTest {
    // Wednesday
    private val today = LocalDate(2026, 11, 4)

    @Test fun fiveWeeksOfSevenDays() {
        val grid = buildCalendar(today, emptyMap())
        assertEquals(5, grid.size)
        assertTrue(grid.all { it.size == 7 })
    }

    @Test fun weeksStartOnSunday() {
        val grid = buildCalendar(today, emptyMap())
        assertTrue(grid.all { it.first().date.dayOfWeek == DayOfWeek.SUNDAY })
        assertEquals(LocalDate(2026, 11, 1), grid.last().first().date)
        assertEquals(LocalDate(2026, 10, 4), grid.first().first().date)
    }

    @Test fun todayOnSundayIsFirstCellOfLastWeek() {
        val sunday = LocalDate(2026, 11, 1)
        assertEquals(sunday, buildCalendar(sunday, emptyMap()).last().first().date)
    }

    @Test fun marksTodayFutureAndTrained() {
        val morning = LocalTime(7, 30)
        val trained = mapOf(LocalDate(2026, 11, 3) to listOf(morning), LocalDate(2026, 10, 10) to listOf(morning))
        val days = buildCalendar(today, trained).flatten()
        assertEquals(1, days.count { it.isToday })
        assertTrue(days.single { it.isToday }.date == today)
        assertEquals(3, days.count { it.isFuture }) // Thu, Fri, Sat
        assertEquals(trained.keys, days.filter { it.trained }.map { it.date }.toSet())
        assertFalse(days.single { it.isToday }.trained)
    }

    @Test fun sessionTimesCarriedOntoTheirDay() {
        val times = listOf(LocalTime(7, 0), LocalTime(18, 30))
        val day = buildCalendar(today, mapOf(today to times)).flatten().single { it.isToday }
        assertEquals(times, day.sessions)
    }

    @Test fun clockMarkAngles() {
        assertEquals(0f, clockMark(LocalTime(0, 0)).angleDegrees)
        assertEquals(90f, clockMark(LocalTime(3, 0)).angleDegrees)
        assertEquals(180f, clockMark(LocalTime(6, 0)).angleDegrees)
        assertEquals(195f, clockMark(LocalTime(18, 30)).angleDegrees)
        assertEquals(0f, clockMark(LocalTime(12, 0)).angleDegrees) // noon is also at the top
    }

    @Test fun clockMarkAmPm() {
        assertTrue(clockMark(LocalTime(0, 0)).isAm)
        assertTrue(clockMark(LocalTime(11, 59)).isAm)
        assertFalse(clockMark(LocalTime(12, 0)).isAm)
        assertFalse(clockMark(LocalTime(23, 59)).isAm)
    }

    @Test fun theHomePromptStartsANewStreakWhenThereIsNone() {
        assertEquals("Zero: l'œuf, the egg. Do a plank today to hatch a new streak!", streakMessage(Streak(0, false)).text) // lost (or never begun): nothing to extend
        assertEquals("Do a plank today to extend your streak!", streakMessage(Streak(12, false)).text)
        assertEquals("Today's plank is done. Streak extended!", streakMessage(Streak(12, true)).text)
    }
}
