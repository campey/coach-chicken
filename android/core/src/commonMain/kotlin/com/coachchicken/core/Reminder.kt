package com.coachchicken.core

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** The three daily nudges. The streak saver only goes out to someone with a streak to lose. */
enum class ReminderSlot(val time: LocalTime) {
    MORNING(LocalTime(6, 0)),
    MIDDAY(LocalTime(13, 0)),
    STREAK_SAVER(LocalTime(21, 0)),
}

/** Today's plank done means no more nudges; the streak saver also needs a streak to save. */
fun shouldSend(slot: ReminderSlot, streak: Streak): Boolean =
    !streak.doneToday && (slot != ReminderSlot.STREAK_SAVER || streak.days > 0)

/** The next slot to fire after [now] in [zone], and when: the earliest slot time still ahead, else the first one tomorrow. */
fun nextSlot(now: Instant, zone: TimeZone): Pair<ReminderSlot, Instant> {
    val today = now.toLocalDateTime(zone).date
    for (slot in ReminderSlot.entries) {
        val at = LocalDateTime(today, slot.time).toInstant(zone)
        if (at > now) return slot to at
    }
    val first = ReminderSlot.entries.first()
    return first to LocalDateTime(today.plus(1, DateTimeUnit.DAY), first.time).toInstant(zone)
}

/** What the notification says. */
data class ReminderText(val title: String, val body: String)

/** Plucky, cluck-flavoured copy. Varies by day so a line never repeats back to back, and a streak at stake is named. */
object ReminderCopy {
    private val morning = listOf(
        ReminderText("Cock-a-doodle-doo! 🐓", "Good morning! Start the day with a minute of plank."),
        ReminderText("Bawk! Rise and shine ☀️", "The chicken is up. One minute of plank before the day gets going?"),
        ReminderText("Morning, champ! 🥚", "Lay down a plank first thing and the rest of the day is a breeze."),
        ReminderText("Cluck cluck, early bird 🐔", "Get the plank done early. Sixty seconds!"),
    )
    private val midday = listOf(
        ReminderText("Lunchtime cluck 🐔", "No plank yet today. A minute before lunch?"),
        ReminderText("Bawk bawk! Plank o'clock", "Halfway through the day and the plank is still waiting."),
        ReminderText("Psst. Cluck cluck.", "Quick, a minute on the floor. The chicken is watching 👀"),
        ReminderText("The chicken is not useless!", "Prove it. One minute of plank."),
    )
    private val saver = listOf(
        ReminderText("Squawk! Streak alert 🚨", "%d days on the line and today's plank isn't in. Sixty seconds and it's safe."),
        ReminderText("Don't let the eggs go cold 🥚", "Your %d-day streak needs a plank tonight. One minute!"),
        ReminderText("Bawk bawk BAWK!", "%d days in a row, and tonight is the last call. Plank time!"),
        ReminderText("Streak scrambled? Not yet!", "%d days. A minute of plank keeps it whole."),
    )

    fun pick(slot: ReminderSlot, streak: Streak, date: LocalDate): ReminderText {
        val pool = when (slot) {
            ReminderSlot.MORNING -> morning
            ReminderSlot.MIDDAY -> midday
            ReminderSlot.STREAK_SAVER -> saver
        }
        val t = pool[date.toEpochDays().mod(pool.size)]
        return if (slot == ReminderSlot.STREAK_SAVER) t.copy(body = t.body.replace("%d", streak.days.toString())) else t
    }
}
