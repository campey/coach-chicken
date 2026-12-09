package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The 3D camera pulled back to show the whole player (CharacterFrame.framing, FramingPull). */
class FramingPullTest {
    // looking along -z from 2 m off, 1 m of view high at the body, 2 m wide: a plank 1.8 m long overflows it
    private val camera = CharacterFrame(Vec3(0.0, 0.3, 2.0), Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0),
        left = -1.0, rightEdge = 1.0, bottom = -0.5, top = 0.5, focus = 2.0, perspective = true)
    private val plank = listOf(Vec3(-0.3, 0.4, 0.0), Vec3(1.5, 0.1, 0.0), Vec3(0.6, 0.3, 0.0), Vec3(-0.4, 0.05, 0.1))

    private fun inView(c: CharacterFrame, margin: Double) = plank.all { p -> c.project(p)!!.let { it[0] in margin..1 - margin && it[1] in margin..1 - margin } }

    @Test fun backsOffUntilTheWholeBodyFitsWithAMargin() {
        assertTrue(!inView(camera, FRAMING_MARGIN))
        val (back, shift) = camera.framing(plank)
        assertTrue(back > 0)
        val c = camera.dollied(back, shift)
        assertTrue(inView(c, FRAMING_MARGIN - 1e-6))
        assertTrue(!inView(camera.dollied(back * 0.9, shift), FRAMING_MARGIN)) // no further than needed
    }

    /**
     * The view is the picture's region on screen, so its middle needn't be where the camera points (here the axis is near the top).
     * Backing off draws everything towards the axis, so a slide worked out only at the start left the body past the margin from far
     * off; the search then found no distance that fitted and backed off as far as it goes (4 m) at every leg lift (9 Dec log).
     */
    @Test fun anOffCentreViewStillFitsWithoutBackingOffAllTheWay() {
        val offAxis = camera.copy(bottom = -0.85, top = 0.15)
        val (back, shift) = offAxis.framing(plank)
        assertTrue(back < FRAMING_MAX_BACK - 0.5, "backed off $back m")
        val c = offAxis.dollied(back, shift)
        assertTrue(plank.all { p -> c.project(p)!!.let { it[0] in FRAMING_MARGIN - 1e-6..1 - FRAMING_MARGIN + 1e-6 && it[1] in FRAMING_MARGIN - 1e-6..1 - FRAMING_MARGIN + 1e-6 } })
    }

    @Test fun keepsTheFieldOfView() {
        val c = camera.dollied(3.0, Vec3(0.0, 0.0, 0.0))
        assertEquals(camera.frustum(CAMERA_NEAR).toList(), c.frustum(CAMERA_NEAR).toList())
    }

    @Test fun neverMovesInOnABodyThatFits() {
        val small = plank.map { Vec3(it.x * 0.1, it.y * 0.1, it.z) }
        assertEquals(0.0, camera.framing(small).first)
    }

    @Test fun pullsBackWithTheFieldComingInAndStaysAboveTheFloor() {
        val pull = FramingPull(tauSec = 0.5)
        assertEquals(camera.eye, pull.update(camera, plank, 0.0, 0.0).eye) // over the camera's picture: as the phone framed it
        var c = camera
        for (i in 1..120) c = pull.update(camera, plank, 1.0, i / 30.0, floorY = 0.28)
        assertTrue(inView(c.copy(eye = c.eye), FRAMING_MARGIN - 0.02))
        assertTrue(c.eye.y >= 0.28 + CAMERA_MIN_HEIGHT - 1e-9)
    }
}
