package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreakMessagesTest {
    @Test fun milestonesAreFibonacciEarlyThenEveryTenthPlusTheLoreDays() {
        val upTo120 = (0..120).filter(StreakMilestones::isMilestone)
        assertEquals(
            listOf(1, 2, 3, 5, 8, 10, 13, 16, 20, 21, 22, 30, 33, 40, 42, 50, 60, 67, 69, 70, 80, 90, 100, 110, 111, 120),
            upTo120,
        )
    }

    @Test fun dayOneStartsTheStreakAndHatchesTheEgg() {
        val m = streakMessage(Streak(1, true))
        assertEquals("Day one: your streak starts here! See you tomorrow.", m.text)
        assertEquals("🐣", m.icon)
        assertTrue(m.milestone)
    }

    @Test fun zeroIsTheEgg() {
        val m = streakMessage(Streak(0, false))
        assertEquals("🥚", m.icon)
        assertFalse(m.milestone)
    }

    @Test fun loreDaysSayTheirLine() {
        assertEquals("Day 3: Un, dos, tres!", streakMessage(Streak(3, true)).text)
        assertEquals("Day 42: The answer to life, the universe and everything!", streakMessage(Streak(42, true)).text)
        assertEquals("Day 111: Nelson!", streakMessage(Streak(111, true)).text)
        assertTrue(StreakMilestones.LORE.values.all { it.isNotEmpty() })
    }

    @Test fun otherMilestonesCountTheDaysAndCenturiesAreCounted() {
        assertEquals("Day 5! That's 5 days in a row.", streakMessage(Streak(5, true)).text)
        assertEquals("Day 300: 3 centuries!", streakMessage(Streak(300, true)).text)
    }

    @Test fun anOrdinaryDayOrAPlankStillToDoIsNoShoutOut() {
        assertNull(StreakMilestones.shoutOut(4))
        val ordinary = streakMessage(Streak(4, true))
        assertEquals("Today's plank is done. Streak extended!", ordinary.text)
        assertFalse(ordinary.milestone)
        assertFalse(streakMessage(Streak(13, false)).milestone, "the shout-out waits for today's plank")
    }
}
