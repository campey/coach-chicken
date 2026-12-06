package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrbitTest {
    private val frame = CharacterFrame(
        eye = Vec3(0.3, 0.4, 10.0), forward = Vec3(0.0, 0.0, -1.0), up = Vec3(0.0, 1.0, 0.0), right = Vec3(1.0, 0.0, 0.0),
        left = -1.0, rightEdge = 1.0, bottom = -0.6, top = 0.6,
    )
    private val centre = Vec3(0.3, 0.4, 0.0)

    private fun project(f: CharacterFrame, p: Vec3) = (p - f.eye).let { Pair(it dot f.right, it dot f.up) }

    @Test fun orbitingKeepsThePlayerWhereTheyAreAndTurnsTheView() {
        val o = frame.orbited(centre, yaw = 10 * PI / 180, pitch = 3 * PI / 180)
        val before = project(frame, centre); val after = project(o, centre)
        assertEquals(before.first, after.first, 1e-9); assertEquals(before.second, after.second, 1e-9) // the body's centre stays put
        assertEquals(10.0, (o.eye - centre).length, 1e-9) // at the same distance
        assertTrue(abs(o.forward.x) > 0.15, "turned about the vertical: ${o.forward}")
        // still a proper camera: unit axes at right angles, forward = -(right x up)
        for (v in listOf(o.forward, o.up, o.right)) assertEquals(1.0, v.length, 1e-9)
        assertEquals(0.0, o.right dot o.up, 1e-9)
        assertTrue(((o.right cross o.up) + o.forward).length < 1e-9)
        assertEquals(frame.left, o.left); assertEquals(frame.top, o.top) // the same framing
    }

    @Test fun aWiderViewKeepsThePictureWhereItWas() {
        val aspect = 4.0 / 3
        val pictureFrame = frame.copy(left = -0.8, rightEdge = 0.8, bottom = -0.6, top = 0.6)
        val same = pictureFrame.over(aspect, 0.0, aspect, 0.0, 1.0) // the picture itself: unchanged
        for ((a, b) in listOf(same.left to pictureFrame.left, same.rightEdge to pictureFrame.rightEdge, same.top to pictureFrame.top, same.bottom to pictureFrame.bottom)) assertEquals(b, a, 1e-12)
        val wide = pictureFrame.over(aspect, -0.5, aspect + 0.5, -0.2, 1.2) // half a height more each side, a fifth above and below
        val perUnit = (pictureFrame.rightEdge - pictureFrame.left) / aspect
        assertEquals(pictureFrame.left - 0.5 * perUnit, wide.left, 1e-9); assertEquals(pictureFrame.rightEdge + 0.5 * perUnit, wide.rightEdge, 1e-9)
        assertEquals(pictureFrame.top + 0.2 * perUnit, wide.top, 1e-9); assertEquals(pictureFrame.bottom - 0.2 * perUnit, wide.bottom, 1e-9)
    }

    @Test fun theDriftIsSubtleSlowAndStartsAtRest() {
        val (y0, p0) = orbitAngles(0.0)
        assertEquals(0.0, y0, 1e-9); assertEquals(0.0, p0, 1e-9)
        var maxYaw = 0.0; var maxPitch = 0.0
        for (t in 0..600) { val (y, p) = orbitAngles(t / 10.0); maxYaw = maxOf(maxYaw, abs(y)); maxPitch = maxOf(maxPitch, abs(p)) }
        assertEquals(ORBIT_YAW_DEG * PI / 180, maxYaw, 0.01)
        assertTrue(maxPitch <= ORBIT_PITCH_DEG * PI / 180 + 1e-9 && maxPitch > 0.02)
        val (y1, _) = orbitAngles(0.1) // slow: a tenth of a second moves it a fraction of a degree
        assertTrue(abs(y1) < 0.5 * PI / 180)
        val same = frame.orbited(centre, 0.0, 0.0)
        assertTrue((same.eye - frame.eye).length < 1e-12)
    }
}
