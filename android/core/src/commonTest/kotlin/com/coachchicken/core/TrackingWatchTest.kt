package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrackingWatchTest {
    /** A side-on plank: shoulders and hips at these picture positions, everything else blank. */
    private fun plank(hipX: Float = 0.38f, shoulderX: Float = 0.73f, y: Float = 0.42f, vis: Float = 0.99f): List<Landmark> =
        List(PoseIdx.COUNT) { i ->
            when (i) {
                PoseIdx.L_SHOULDER, PoseIdx.R_SHOULDER -> Landmark(shoulderX, y - 0.05f, vis)
                PoseIdx.L_HIP, PoseIdx.R_HIP -> Landmark(hipX, y, vis)
                else -> Landmark(0f, 0f, 0f)
            }
        }

    @Test fun aSteadyPlankIsTracked() {
        val w = TrackingWatch()
        for (i in 0 until 120) assertFalse(w.update(i * 33L, plank(hipX = 0.38f + 0.003f * (i % 3)), 1.333f))
    }

    @Test fun aGlitchLongerThanAMomentDropsItAndItComesBack() {
        val w = TrackingWatch()
        var t = 0L
        repeat(30) { w.update(t, plank(), 1.333f); t += 33 }
        // the arm reaching over the phone: the detector's torso jumps and swells (as when the owner took a screenshot)
        assertFalse(w.update(t, plank(hipX = 0.55f, shoulderX = 1.0f, y = 0.2f), 1.333f)); t += 33 // one frame: not yet
        repeat(15) { w.update(t, plank(hipX = 0.55f, shoulderX = 1.0f, y = 0.2f), 1.333f); t += 33 }
        assertTrue(w.lost, "half a second of glitching: lost")
        // back in place: found again after a while, not at once
        assertTrue(w.update(t, plank(), 1.333f)); t += 33
        repeat(30) { w.update(t, plank(), 1.333f); t += 33 }
        assertFalse(w.lost)
    }

    @Test fun noBodyOrNoTorsoIsLost() {
        val w = TrackingWatch()
        var t = 0L
        repeat(20) { w.update(t, null, 1.333f); t += 33 }
        assertTrue(w.lost)
        val w2 = TrackingWatch()
        t = 0
        repeat(20) { w2.update(t, plank(vis = 0.3f), 1.333f); t += 33 } // barely seen
        assertTrue(w2.lost)
    }

    @Test fun aRealMoveIsAcceptedOnceItHasLasted() {
        val w = TrackingWatch()
        var t = 0L
        repeat(30) { w.update(t, plank(), 1.333f); t += 33 }
        // the player shuffles along and settles: a jump, then holding still there
        repeat(60) { w.update(t, plank(hipX = 0.2f, shoulderX = 0.55f), 1.333f); t += 33 }
        assertFalse(w.lost, "settled in the new place: tracked")
    }
}
