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
}
