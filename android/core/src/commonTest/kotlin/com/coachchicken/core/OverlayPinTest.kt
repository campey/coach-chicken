package com.coachchicken.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverlayPinTest {
    private fun close(a: DoubleArray, b: DoubleArray) = abs(a[0] - b[0]) < 1e-9 && abs(a[1] - b[1]) < 1e-9

    @Test fun aTurnScaleAndShiftIsRecoveredExactly() {
        val k = 1.3; val th = 0.2
        fun move(p: DoubleArray) = doubleArrayOf(k * (cos(th) * p[0] - sin(th) * p[1]) + 40, k * (sin(th) * p[0] + cos(th) * p[1]) - 12)
        val pts = listOf(doubleArrayOf(100.0, 200.0), doubleArrayOf(400.0, 260.0), doubleArrayOf(700.0, 300.0))
        val s = assertNotNull(ScreenSimilarity.fit(pts.map { it to move(it) }))
        pts.forEach { assertTrue(close(s.apply(it[0], it[1]), move(it))) }
        assertTrue(close(s.apply(-50.0, 900.0), move(doubleArrayOf(-50.0, 900.0)))) // and the zone's corners with them
    }

    @Test fun tooFewOrOnePointIsNoPin() {
        assertNull(ScreenSimilarity.fit(listOf(doubleArrayOf(1.0, 1.0) to doubleArrayOf(2.0, 2.0))))
        assertNull(ScreenSimilarity.fit(List(3) { doubleArrayOf(1.0, 1.0) to doubleArrayOf(it.toDouble(), 2.0) }))
    }

    @Test fun onlyWellSeenLandmarksInThePicturePin() {
        val lms = MutableList(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 0f) }
        lms[PoseIdx.L_SHOULDER] = Landmark(0.2f, 0.3f, 0.9f)
        lms[PoseIdx.L_HIP] = Landmark(0.5f, 0.4f, 0.9f)
        lms[PoseIdx.L_KNEE] = Landmark(1.2f, 0.45f, 0.9f) // past the picture's edge: a guess
        val asked = mutableListOf<HumanJoint>()
        val pin = overlayPin(lms, { x, y -> doubleArrayOf(x * 1000.0, y * 1000.0) }) { j -> asked += j; doubleArrayOf(10.0 * asked.size, 0.0) }
        assertNotNull(pin)
        assertTrue(asked == listOf(HumanJoint.L_SHOULDER, HumanJoint.L_HIP), "$asked")
    }
}
