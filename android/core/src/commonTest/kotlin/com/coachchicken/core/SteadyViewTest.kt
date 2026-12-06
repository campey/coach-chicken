package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SteadyViewTest {
    private val base = CharacterFrame(
        eye = Vec3(0.0, 0.3, 1.5), forward = Vec3(0.0, 0.0, -1.0), up = Vec3(0.0, 1.0, 0.0), right = Vec3(1.0, 0.0, 0.0),
        left = -1.0, rightEdge = 1.0, bottom = -0.5, top = 1.0, pictureHeight = 1.5, focus = 1.5, perspective = true,
    )

    @Test fun theCameraRidesOutFrameToFrameJitter() {
        val steady = SteadyCamera(tauSec = 0.5)
        var worst = 0.0
        // 60 frames a second of fits jittering 2 cm about the same place: the steadied eye moves a fraction of that
        for (i in 0 until 180) {
            val jitter = if (i % 2 == 0) 0.02 else -0.02
            val f = steady.update(base.copy(eye = base.eye + Vec3(jitter, jitter, 0.0)), i / 60.0)
            if (i > 120) worst = maxOf(worst, (f.eye - base.eye).length) // once settled (2 s in)
        }
        assertTrue(worst < 0.004, "steadied jitter $worst")
        // and a real move is followed: after 2 s it has arrived
        var f = base
        for (i in 0 until 120) f = steady.update(base.copy(eye = base.eye + Vec3(0.5, 0.0, 0.0)), 3.0 + i / 60.0)
        assertEquals(0.5, f.eye.x, 0.01)
        assertEquals(1.0, f.forward.length, 1e-9); assertEquals(0.0, f.forward dot f.up, 1e-9) // still a proper camera
    }

    @Test fun theGroundHoldsStillUnderASmallSwayAndFollowsARealMove() {
        val g = GroundAnchor(holdRadius = 0.6)
        fun body(x: Double, floorNoise: Double) = mapOf(HumanJoint.HIPS to Vec3(x, 0.3, 0.0), HumanJoint.L_TOE to Vec3(x - 1.0, 0.023 + floorNoise, 0.0))
        val start = g.update(body(0.0, 0.0), 0.023, 0.0)!!
        var at = start
        for (i in 1 until 120) at = g.update(body(0.1 * kotlin.math.sin(i / 5.0), if (i % 2 == 0) 0.01 else -0.01), 0.023, i / 60.0)!!
        assertEquals(start.x, at.x, 1e-12) // a 10 cm sway: the farm stays put
        assertTrue(abs(at.y) < 0.004, "floor noise smoothed: ${at.y}")
        for (i in 0 until 300) at = g.update(body(2.0, 0.0), 0.023, 2.0 + i / 60.0)!!
        assertTrue(abs(at.x - 2.0) < 0.6 + 1e-6, "followed the player: ${at.x}") // gliding after them, to within its hold
    }

    @Test fun turningThePhoneTurnsTheCameraAtItsEye() {
        val right = base.panned(10.0, 0.0, 0.0, mirror = false)
        assertEquals(base.eye, right.eye)
        assertTrue(right.forward.x > 0.15) // turned right: looks to the right
        assertTrue(base.panned(10.0, 0.0, 0.0, mirror = true).forward.x < -0.15) // the mirrored view turns the other way
        assertTrue(base.panned(0.0, 5.0, 0.0, mirror = false).forward.y > 0.08) // tilted up
        val rolled = base.panned(0.0, 0.0, 10.0, mirror = false)
        assertTrue(rolled.up.x < -0.15) // clockwise on screen: the camera's up leans left
        assertEquals(1.0, rolled.right.length, 1e-9); assertEquals(0.0, rolled.right dot rolled.up, 1e-9)
    }

    @Test fun theShadowAndWorldSitOnTheHeldGround() {
        val joints = mapOf(HumanJoint.HIPS to Vec3(0.0, 0.3, 0.0), HumanJoint.L_TOE to Vec3(-1.0, 0.03, 0.0))
        val m = shadowMatrix(joints, 0.023, floorY = 0.1)
        assertEquals(0.105, m[13].toDouble(), 1e-6)
        assertTrue(PI > 0) // (keeps the import used)
    }
}
