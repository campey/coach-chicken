package com.coachchicken.core

/** When a debug build saves a screenshot of a plank, seconds into the hold: the start, early, the middle and the goal. */
val DEBUG_SHOT_SECONDS = listOf(1, 10, 30, 60)

/**
 * The debug screenshots due as a plank's clock goes from [beforeMs] to [nowMs]: each mark it passed. Taking them on the phone
 * means reaching across it, which the detector sees (6 Dec: the owner's arm turned the player into a giant), so they are automatic.
 */
fun debugShotsDue(beforeMs: Long, nowMs: Long): List<Int> =
    if (nowMs <= beforeMs) emptyList() else DEBUG_SHOT_SECONDS.filter { it * 1000L in (beforeMs + 1)..nowMs }
