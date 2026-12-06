package com.coachchicken.core

/** What the home screen says about the streak, and the emoji beside it; [milestone] days get the bigger shout-out (issue #20). */
data class StreakMessage(val text: String, val icon: String, val milestone: Boolean = false)

/**
 * The streak's milestones and their shout-outs (issue #20). A milestone is a Fibonacci-ish early day (1, 2, 3, 5, 8, 13), every tenth
 * day, or a day with number lore of its own. Each lore day has a list so it can say different things; only the first is used for now.
 */
object StreakMilestones {
    private val EARLY = setOf(1, 2, 3, 5, 8, 13)

    /** Number lore, with a nod to bingo calls. Add lines to a list to give a day more than one thing to say. */
    val LORE: Map<Int, List<String>> = mapOf(
        3 to listOf("Un, dos, tres!"),
        8 to listOf("A fatty and a skinny and a G-H-T!"),
        13 to listOf("Freddy's coming for you!"),
        16 to listOf("Sweet! Sixteen."),
        21 to listOf("Key to the door!"),
        22 to listOf("Twenty-two, Swifty!"),
        33 to listOf("Thirty-three and a third?"),
        42 to listOf("The answer to life, the universe and everything!"),
        67 to listOf("Six seven!"),
        69 to listOf("Nice."),
        100 to listOf("Century!"),
        111 to listOf("Nelson!"),
    )

    fun isMilestone(days: Int): Boolean = days > 0 && (days in EARLY || days % 10 == 0 || days in LORE)

    /** The shout-out for a milestone [days] long, or null on an ordinary day. */
    fun shoutOut(days: Int): String? = when {
        !isMilestone(days) -> null
        days == 1 -> "Day one: your streak starts here! See you tomorrow."
        days in LORE -> "Day $days: ${LORE.getValue(days).first()}"
        days % 100 == 0 -> "Day $days: ${days / 100} centuries!"
        else -> "Day $days! That's $days days in a row."
    }
}

/**
 * The home screen's line about [streak]: a shout-out on a milestone day once today's plank is in, otherwise the call to action (a streak
 * to keep going, or none: never started, or lost, issue #17, where "extend your streak" next to a 0 made no sense, so a 0 is an egg).
 */
fun streakMessage(streak: Streak): StreakMessage = when {
    streak.doneToday -> StreakMilestones.shoutOut(streak.days)?.let { StreakMessage(it, if (streak.days == 1) "🐣" else "🎉", milestone = true) }
        ?: StreakMessage("Today's plank is done. Streak extended!", "✅")
    streak.days > 0 -> StreakMessage("Do a plank today to extend your streak!", "⏱️")
    else -> StreakMessage("Zero: l'œuf, the egg. Do a plank today to hatch a new streak!", "🥚") // a 0 looks like an egg; day one hatches it
}
