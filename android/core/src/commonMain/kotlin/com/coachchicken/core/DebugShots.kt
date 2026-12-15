package com.coachchicken.core

/** When a debug build saves a screenshot of a plank, seconds into the hold: the start, early, the middle and the goal. */
val DEBUG_SHOT_SECONDS = listOf(1, 10, 30, 60)

/**
 * The debug screenshots due as a plank's clock goes from [beforeMs] to [nowMs]: each mark it passed. Taking them on the phone
 * means reaching across it, which the detector sees (6 Dec: the owner's arm turned the player into a giant), so they are automatic.
 */
fun debugShotsDue(beforeMs: Long, nowMs: Long): List<Int> =
    if (nowMs <= beforeMs) emptyList() else DEBUG_SHOT_SECONDS.filter { it * 1000L in (beforeMs + 1)..nowMs }

/** How often a debug build keeps the camera's frame through a plank or a pose session (with the debug pictures on). */
const val DEBUG_FRAME_EVERY_MS = 2_000L

/** How many [DEBUG_FRAME_EVERY_MS] marks a session's clock passed going from [beforeMs] to [nowMs]; any above 0 means take one. */
fun debugFramesDue(beforeMs: Long, nowMs: Long): Int =
    if (nowMs <= beforeMs) 0 else (nowMs / DEBUG_FRAME_EVERY_MS - beforeMs / DEBUG_FRAME_EVERY_MS).toInt()
