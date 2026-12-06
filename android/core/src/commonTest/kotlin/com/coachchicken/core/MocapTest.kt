package com.coachchicken.core

import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Tuned on a real session's pose log (30 Nov, 0.6.3, front camera; a person's log, so not a fixture): see MocapExperiment and
// docs/CHARACTERS.md "Cleaning up the points". These tests pin the behaviour with made-up data.
class MocapTest {
    private val params = PoseFilterParams(measurementSigma = 0.05, accelSigma = 0.25)

    @Test fun holdingStillTheJitterShrinks() {
        val f = PoseFilter(params)
        var rawStep = 0.0; var outStep = 0.0; var last: Vec3? = null; var lastRaw: Vec3? = null
        for (k in 0 until 80) {
            val noise = Vec3(0.02 * sin(k * 2.3), 0.02 * sin(k * 1.7 + 1), 0.0) // a still joint, read with noise, 4 times a second
            val raw = Vec3(0.5, 0.6, 0.0) + noise
            val p = f.update(k * 250L, mapOf(PoseIdx.L_HIP to (raw to 1.0))).getValue(PoseIdx.L_HIP).position
            if (k > 10) { rawStep += (raw - lastRaw!!).length; outStep += (p - last!!).length }
            last = p; lastRaw = raw
        }
        assertTrue(outStep < rawStep * 0.6, "filtered steps $outStep vs raw $rawStep")
    }

    @Test fun aRealMoveIsFollowed() {
        val f = PoseFilter(params)
        var p = Vec3.ZERO
        for (k in 0 until 40) {
            val at = if (k < 20) Vec3(0.5, 0.6, 0.0) else Vec3(0.5, 0.3, 0.0) // getting up: the hip rises a third of the picture
            p = f.update(k * 250L, mapOf(PoseIdx.L_HIP to (at to 1.0))).getValue(PoseIdx.L_HIP).position
        }
        assertTrue(abs(p.y - 0.3) < 0.03, "the hip should have arrived: $p")
    }

    @Test fun aSwappedPairIsSwappedBack() {
        val f = PoseFilter(params)
        val near = Vec3(0.40, 0.60, 0.0); val far = Vec3(0.40, 0.70, 0.0)
        for (k in 0 until 10) f.update(k * 250L, mapOf(PoseIdx.L_SHOULDER to (near to 1.0), PoseIdx.R_SHOULDER to (far to 1.0)))
        val out = f.update(2500, mapOf(PoseIdx.L_SHOULDER to (far to 1.0), PoseIdx.R_SHOULDER to (near to 1.0))) // the detector swaps them
        assertTrue((out.getValue(PoseIdx.L_SHOULDER).position - near).length < 0.02)
        val keep = PoseFilter(params.copy(untangleSides = false))
        for (k in 0 until 10) keep.update(k * 250L, mapOf(PoseIdx.L_SHOULDER to (near to 1.0), PoseIdx.R_SHOULDER to (far to 1.0)))
        val swapped = keep.update(2500, mapOf(PoseIdx.L_SHOULDER to (far to 1.0), PoseIdx.R_SHOULDER to (near to 1.0)))
        assertTrue((swapped.getValue(PoseIdx.L_SHOULDER).position - near).length > 0.02)
    }

    private fun body(scale: Double = 1.0, garble: Boolean = false): Map<Int, Vec3> {
        val m = mutableMapOf(
            PoseIdx.L_SHOULDER to Vec3(0.9, 0.55, 0.0), PoseIdx.R_SHOULDER to Vec3(0.9, 0.6, 0.0),
            PoseIdx.L_ELBOW to Vec3(0.9, 0.75, 0.0), PoseIdx.R_ELBOW to Vec3(0.9, 0.78, 0.0),
            PoseIdx.L_WRIST to Vec3(1.1, 0.75, 0.0), PoseIdx.R_WRIST to Vec3(1.1, 0.78, 0.0),
            PoseIdx.L_HIP to Vec3(0.45, 0.6, 0.0), PoseIdx.R_HIP to Vec3(0.45, 0.63, 0.0),
            PoseIdx.L_KNEE to Vec3(0.1, 0.65, 0.0), PoseIdx.R_KNEE to Vec3(0.1, 0.68, 0.0),
        ).mapValues { it.value * scale }.toMutableMap()
        if (garble) { m[PoseIdx.L_ELBOW] = Vec3(0.2, 0.2, 0.0); m[PoseIdx.R_HIP] = Vec3(1.2, 0.1, 0.0); m[PoseIdx.L_KNEE] = Vec3(0.88, 0.58, 0.0); m[PoseIdx.R_WRIST] = Vec3(0.3, 0.9, 0.0) }
        return m
    }

    @Test fun aGarbledFrameIsNotABodyButMovingCloserIsOnlySlowlyDifferent() {
        val c = BodyCoherence(0.3)
        repeat(20) { assertTrue(c.accept(body())) }
        assertFalse(c.accept(body(garble = true)), "a cat-like frame: limbs of the wrong lengths everywhere")
        assertTrue(c.accept(body(1.1)), "10% closer to the camera is still the same body")
    }

    @Test fun aFootOutOfThePictureHangsOffTheKneeAtTheLastSeenAngle() {
        val c = LimbCompletion()
        val seen = body() + mapOf(PoseIdx.L_ANKLE to Vec3(-0.2, 0.70, 0.0))
        repeat(10) { c.complete(it * 250L, seen) }
        val (out, guessed) = c.complete(2500, body()) // the ankle leaves the picture
        assertTrue(PoseIdx.L_ANKLE in guessed)
        assertTrue((out.getValue(PoseIdx.L_ANKLE) - Vec3(-0.2, 0.70, 0.0)).length < 0.01, "${out[PoseIdx.L_ANKLE]}")
        // never seen at all: straight on from the thigh, at a typical shin length, and the toes turn down towards the floor
        val fresh = LimbCompletion()
        val (o2, g2) = fresh.complete(0, body())
        val thigh = (body().getValue(PoseIdx.L_KNEE) - body().getValue(PoseIdx.L_HIP)).normalized()
        val shin = (o2.getValue(PoseIdx.L_ANKLE) - o2.getValue(PoseIdx.L_KNEE)).normalized()
        assertTrue(PoseIdx.L_ANKLE in g2 && thigh.dot(shin) > 0.99)
        assertTrue(o2.getValue(PoseIdx.L_FOOT_INDEX).y > o2.getValue(PoseIdx.L_ANKLE).y, "toes below the ankle (y grows down)")
    }

    @Test fun badFramesTeachNothing() {
        val c = LimbCompletion()
        val seen = body() + mapOf(PoseIdx.L_ANKLE to Vec3(-0.2, 0.70, 0.0))
        repeat(10) { c.complete(it * 250L, seen) }
        c.complete(2500, body() + mapOf(PoseIdx.L_ANKLE to Vec3(0.1, 0.2, 0.0)), learn = false) // a cat frame, not believed
        val (out, _) = c.complete(2750, body())
        assertTrue((out.getValue(PoseIdx.L_ANKLE) - Vec3(-0.2, 0.70, 0.0)).length < 0.01)
    }
}
