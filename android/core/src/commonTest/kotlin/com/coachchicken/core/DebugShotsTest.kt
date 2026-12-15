package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DebugShotsTest {
    @Test fun eachMarkIsTakenOnceAsTheClockPassesIt() {
        assertEquals(listOf(1), debugShotsDue(900, 1000))
        assertEquals(emptyList(), debugShotsDue(1000, 1100)) // already taken
        assertEquals(listOf(10, 30), debugShotsDue(9_500, 31_000)) // a stalled clock catching up takes both
        assertEquals(emptyList(), debugShotsDue(5_000, 5_000))
        assertEquals(listOf(60), debugShotsDue(59_990, 60_010))
    }

    /** A camera frame every [DEBUG_FRAME_EVERY_MS] through the hold, to run other detectors on: one per mark passed, at most one at once. */
    @Test fun aFrameIsDueAsTheClockPassesEachTwoSeconds() {
        assertEquals(0, debugFramesDue(0, 1_999))
        assertEquals(1, debugFramesDue(1_999, 2_000))
        assertEquals(0, debugFramesDue(2_000, 3_900))
        assertEquals(2, debugFramesDue(3_900, 6_100)) // a stalled clock passed two marks: still one frame to take
        assertEquals(0, debugFramesDue(6_100, 6_100))
    }
}
