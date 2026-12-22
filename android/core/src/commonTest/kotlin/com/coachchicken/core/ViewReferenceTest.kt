package com.coachchicken.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Where "straight ahead" is for the 3D view (issue #31). A tester's phone, propped still, read yaw 0 until the plank started and
 * then went straight to -60 (the clamp) and stayed there for the whole run: its first reading after the sensor was registered was
 * 60+ degrees off the steady ones that followed. There is no log from that phone, so these readings are made up to that shape.
 */
class ViewReferenceTest {
    /** Feeds readings every 20 ms (the game sensor's rate) from [fromMs] for [forMs]; returns the last (yaw, pitch). */
    private fun ViewReference.feed(fromMs: Long, forMs: Long, heading: Double, pitch: Double = 10.0): Pair<Double, Double>? {
        var last: Pair<Double, Double>? = null
        var t = fromMs
        while (t < fromMs + forMs) { last = update(t, heading, pitch); t += 20 }
        return last
    }

    @Test fun aWrongFirstReadingIsNotTakenAsStraightAhead() {
        val v = ViewReference()
        v.reset()
        assertNull(v.update(0, heading = 100.0, pitch = 10.0), "nothing is turned until straight ahead is known")
        val (yaw, pitch) = assertNotNull(v.feed(20, 2000, heading = 35.0))
        assertTrue(abs(yaw) < 1.0, "the steady readings are straight ahead, not 65 degrees off: yaw $yaw")
        assertTrue(abs(pitch) < 1.0, "pitch $pitch")
    }

    /** The sensor is listened to from when the camera opens; straight ahead is taken when the plank starts (reset). */
    @Test fun straightAheadIsWherePhoneIsWhenThePlankStarts() {
        val v = ViewReference()
        v.feed(0, 5000, heading = 80.0) // setting the phone up
        v.reset()
        val (yaw, _) = assertNotNull(v.feed(5000, 1000, heading = 20.0))
        assertTrue(abs(yaw) < 1.0, "yaw $yaw")
        // then turning the phone 30 degrees right turns the view (at once; recentring is slow)
        val (turned, _) = assertNotNull(v.update(6000, 50.0, 10.0))
        assertEquals(30.0, turned, 0.5)
    }

    @Test fun headingsWrapAround() {
        val v = ViewReference()
        v.reset()
        v.feed(0, 1000, heading = 179.0)
        val (yaw, _) = assertNotNull(v.update(1000, -171.0, 10.0))
        assertEquals(10.0, yaw, 0.5)
    }

    /** A phone that never holds still (hand-held) still gets a straight ahead, after a while. */
    @Test fun aPhoneThatNeverSettlesStillGetsAReference() {
        val v = ViewReference()
        v.reset()
        var t = 0L
        var last: Pair<Double, Double>? = null
        while (t <= ViewReference.IGNORE_FIRST_MS + ViewReference.GIVE_UP_MS + 100) { last = v.update(t, if ((t / 20) % 2 == 0L) 0.0 else 10.0, 10.0); t += 20 }
        assertNotNull(last)
    }

    /** Whatever went wrong, a phone held still for a whole run ends up looking (nearly) straight ahead again. */
    @Test fun aWrongReferenceEasesBackToCentre() {
        val v = ViewReference()
        v.reset()
        v.feed(0, 1000, heading = 0.0)
        v.feed(1000, 400, heading = 60.0) // a jump the reference can't tell from a real turn
        val (soon, _) = assertNotNull(v.update(1400, 60.0, 10.0))
        assertTrue(soon > 55.0, "a real turn still shows at once: $soon")
        val (later, _) = assertNotNull(v.feed(1420, 60_000, heading = 60.0))
        assertTrue(abs(later) < 5.0, "a minute later it has come back to centre: $later")
    }
}
