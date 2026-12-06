package com.coachchicken.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The phone camera's picture corners carried onto a plane through the player (CharacterFrame.pictureCorners). */
class CameraCornersTest {
    // the fitted camera: looking along -z from 2 m off, its edges the overlay [-0.2, 1.6] x [0, 1] in picture units
    private val fit = CharacterFrame(Vec3(0.0, 0.3, 2.0), Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0),
        left = -0.9, rightEdge = 0.9, bottom = -0.5, top = 0.5, focus = 2.0, perspective = true)
    private val view = doubleArrayOf(-0.2, 1.6, 0.0, 1.0)
    private val aspect = 4.0 / 3

    private fun near(a: Double, b: Double) = abs(a - b) < 1e-9

    @Test fun theCornersLookLikeThePicturesCornersFromTheFittedCamera() {
        for (hips in listOf(Vec3(0.1, 0.2, 0.0), Vec3(-0.3, 0.1, -0.8), Vec3(0.2, 0.4, 0.7))) {
            val corners = fit.pictureCorners(aspect, view, hips)
            assertEquals(4, corners.size)
            // top left, top right, bottom right, bottom left of the picture, where the overlay lays it out
            val expected = listOf(0.0 to 0.0, aspect to 0.0, aspect to 1.0, 0.0 to 1.0)
            corners.zip(expected).forEach { (c, e) ->
                val p = fit.project(c)!!
                assertTrue(near(p[0], (e.first - view[0]) / (view[1] - view[0])) && near(p[1], (e.second - view[2]) / (view[3] - view[2])), "$c lands at ${p.toList()}")
                assertTrue(near((c - hips) dot fit.forward, 0.0), "$c is on the plane through the hips, facing the camera")
            }
        }
    }

    @Test fun anOrthographicCameraPutsThemOnThePlaneToo() {
        val ortho = fit.copy(perspective = false, eye = Vec3(0.0, 0.3, 10.0), focus = 10.0)
        val hips = Vec3(0.0, 0.2, -0.5)
        ortho.pictureCorners(aspect, view, hips).forEach { c ->
            assertTrue(near((c - hips) dot ortho.forward, 0.0))
            assertTrue(near(ortho.project(c)!![1], 0.0) || near(ortho.project(c)!![1], 1.0))
        }
    }
}
