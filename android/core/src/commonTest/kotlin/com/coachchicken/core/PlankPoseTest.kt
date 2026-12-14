package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlankPoseTest {
    /** 33 invisible landmarks, with the given left-side points filled in. */
    private fun pose(
        s: Pair<Float, Float>, e: Pair<Float, Float>, h: Pair<Float, Float>, a: Pair<Float, Float>,
        vis: Float = 1f, left: Boolean = true,
    ): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        val (si, ei, hi, ai) = if (left) listOf(11, 13, 23, 27) else listOf(12, 14, 24, 28)
        l[si] = Landmark(s.first, s.second, vis); l[ei] = Landmark(e.first, e.second, vis)
        l[hi] = Landmark(h.first, h.second, vis); l[ai] = Landmark(a.first, a.second, vis)
        return l
    }

    private val plankRight = pose(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.54f, 0.80f to 0.58f)

    @Test fun plankFacingRight() = assertEquals(PoseReading.PLANK, readPlank(plankRight))

    @Test fun plankFacingLeftAndOnTheRightSideOfTheBody() {
        val mirrored = pose(0.75f to 0.50f, 0.75f to 0.62f, 0.50f to 0.54f, 0.20f to 0.58f, left = false)
        assertEquals(PoseReading.PLANK, readPlank(mirrored))
    }

    @Test fun standingIsNotAPlank() {
        val standing = pose(0.5f to 0.20f, 0.5f to 0.35f, 0.5f to 0.50f, 0.5f to 0.90f)
        assertEquals(PoseReading.NOT_PLANK, readPlank(standing))
    }

    @Test fun lyingFlatWithoutPropUpIsNotAPlank() {
        val lying = pose(0.25f to 0.60f, 0.25f to 0.60f, 0.50f to 0.60f, 0.80f to 0.60f)
        assertEquals(PoseReading.NOT_PLANK, readPlank(lying))
    }

    @Test fun pikedHipsAreNotAPlank() {
        val piked = pose(0.25f to 0.55f, 0.25f to 0.65f, 0.50f to 0.35f, 0.80f to 0.58f)
        assertEquals(PoseReading.NOT_PLANK, readPlank(piked))
    }

    @Test fun saggingHipsAreNotAPlank() {
        val sagging = pose(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.75f, 0.80f to 0.58f)
        assertEquals(PoseReading.NOT_PLANK, readPlank(sagging))
    }

    @Test fun lowVisibilityMeansNoBody() =
        assertEquals(PoseReading.NO_BODY, readPlank(pose(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.54f, 0.80f to 0.58f, vis = 0.2f)))

    @Test fun tooFewLandmarksMeansNoBody() = assertEquals(PoseReading.NO_BODY, readPlank(emptyList()))

    @Test fun aspectRatioIsAccountedFor() {
        // In a portrait image (aspect 0.5) a shallow-looking line in normalised coords is steeper in reality.
        val steep = pose(0.40f to 0.30f, 0.40f to 0.42f, 0.50f to 0.45f, 0.60f to 0.60f)
        assertEquals(PoseReading.NOT_PLANK, readPlank(steep, aspect = 0.5f))
    }
}

class PlankMetricsTest {
    @Test fun metricsForAStraightPlank() {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[11] = Landmark(0.25f, 0.50f); l[13] = Landmark(0.25f, 0.62f)
        l[23] = Landmark(0.50f, 0.54f); l[27] = Landmark(0.80f, 0.58f)
        val m = plankMetrics(l)!!
        assertEquals('L', m.side)
        assertTrue(m.bodyAngleDeg < 10)
        assertTrue(kotlin.math.abs(m.hipFlexionDeg) < 10) // straight at the hip
        assertTrue(m.elbowDropRatio > 0.4)
        assertEquals(0.0, m.elbowOffsetRatio, 1e-6)
    }

    @Test fun nullWithoutEnoughLandmarks() = assertEquals(null, plankMetrics(emptyList()))
}

class MissingLegsTest {
    private fun pose(ankleVis: Float, kneeVis: Float): MutableList<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[11] = Landmark(0.25f, 0.50f); l[13] = Landmark(0.25f, 0.62f); l[23] = Landmark(0.50f, 0.54f)
        l[25] = Landmark(0.65f, 0.56f, kneeVis); l[27] = Landmark(0.80f, 0.58f, ankleVis)
        return l
    }

    @Test fun usesTheAnkleWhenVisible() {
        assertEquals('A', plankMetrics(pose(1f, 1f))!!.lower)
        assertEquals(PoseReading.PLANK, readPlank(pose(1f, 1f)))
    }

    @Test fun fallsBackToTheKneeWhenTheAnkleIsMissing() {
        assertEquals('K', plankMetrics(pose(0.1f, 0.9f))!!.lower)
        assertEquals(PoseReading.PLANK, readPlank(pose(0.1f, 0.9f)))
    }

    @Test fun fallsBackToTheTorsoWhenBothLegPointsAreMissing() {
        assertEquals('H', plankMetrics(pose(0.1f, 0.1f))!!.lower)
        assertEquals(PoseReading.PLANK, readPlank(pose(0.1f, 0.1f)))
    }

    @Test fun torsoOnlyStillRejectsAStandingBody() {
        val standing = pose(0f, 0f).also { it[11] = Landmark(0.5f, 0.2f); it[13] = Landmark(0.5f, 0.35f); it[23] = Landmark(0.5f, 0.5f) }
        assertEquals(PoseReading.NOT_PLANK, readPlank(standing))
    }

    @Test fun torsoOnlyStillNeedsTheArmProp() {
        val lying = pose(0f, 0f).also { it[13] = Landmark(0.25f, 0.50f) } // elbow level with shoulder
        assertEquals(PoseReading.NOT_PLANK, readPlank(lying))
    }

    @Test fun kneeFallbackStillRejectsPikedHips() {
        val piked = pose(0f, 1f).also { it[23] = Landmark(0.50f, 0.30f) }
        assertEquals(PoseReading.NOT_PLANK, readPlank(piked))
    }
}

/** Rows lifted from a real phone log (front camera, portrait, loose jersey, legs out of frame). Aspect 0.75. */
class RealPhoneRowsTest {
    private val aspect = 0.75f

    /** The log's right-side joints; the rest of the body is left invisible. */
    private fun row(
        sho: Pair<Float, Float>, elb: Pair<Float, Float>, hip: Pair<Float, Float>,
        kne: Pair<Float, Float>, ank: Pair<Float, Float>, vis: Float,
    ): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[PoseIdx.R_SHOULDER] = Landmark(sho.first, sho.second, vis)
        l[PoseIdx.R_ELBOW] = Landmark(elb.first, elb.second, vis)
        l[PoseIdx.R_HIP] = Landmark(hip.first, hip.second, vis)
        l[PoseIdx.R_KNEE] = Landmark(kne.first, kne.second, vis)
        l[PoseIdx.R_ANKLE] = Landmark(ank.first, ank.second, vis)
        return l
    }

    // t=47705: graded a good plank mid-set until issue #26. The legs are off the left edge (negative x) but MediaPipe is 64%
    // sure where they are. The hips are BELOW the shoulder-to-ankle line: 39 degrees of extension (a hip angle of 141)
    // to the extrapolated ankle. With the extension limit (16) that is no longer a plank; revisited on 8 Dec, when hips on the floor
    // (16-24 down) had to stop counting.
    private val goodPlankLegsOffFrame = row(0.752f to 0.523f, 0.712f to 0.732f, 0.207f to 0.605f, -0.092f to 0.685f, -0.115f to 0.481f, 0.64f)

    // t=6861: the loose jersey drags the elbow point up (elbow only 0.13 torso-lengths below the shoulder).
    private val sleeveDraggedElbow = row(0.834f to 0.491f, 0.683f to 0.541f, 0.327f to 0.593f, -0.026f to 0.680f, -0.263f to 0.674f, 0.50f)

    // t=30266: a hip angle of 148.5 against a 150 limit, counted as a slight dip until issue #26: it is 31 degrees of extension
    // to the extrapolated ankle, more than hips on the floor (16-24), so it no longer counts.
    private val hipDipped = row(0.840f to 0.564f, 0.668f to 0.691f, 0.298f to 0.613f, -0.048f to 0.719f, -0.067f to 0.489f, 0.55f)

    // t=66330: starting to get up; the hips are lifting (about 63 degrees of flexion with the off-frame ankle).
    private val gettingUp = row(0.778f to 0.531f, 0.747f to 0.751f, 0.220f to 0.438f, 0.224f to 0.804f, -0.061f to 0.698f, 0.74f)

    // t=67707: standing facing the camera.
    private val standing = row(0.311f to 0.106f, 0.166f to 0.234f, 0.153f to 0.489f, 0.266f to 0.741f, 0.261f to 0.809f, 0.83f)

    @Test fun aConfidentOffFrameAnkleIsUsed() {
        val m = plankMetrics(goodPlankLegsOffFrame, aspect)!!
        assertEquals('A', m.lower)
        assertTrue(m.hipFlexionDeg in -42.0..-35.0, "hip ${m.hipFlexionDeg}") // 39 of extension
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(goodPlankLegsOffFrame, aspect))
    }

    @Test fun aLessConfidentOffFrameAnkleFallsBackToTheTorso() {
        val unsure = goodPlankLegsOffFrame.map { it.copy(visibility = if (it.visibility > 0f) 0.4f else 0f) }
        assertEquals('H', plankMetrics(unsure, aspect)!!.lower)
        assertEquals(PoseReading.PLANK, readPlank(unsure, aspect))
    }

    @Test fun anAnkleFarOutsideTheFrameIsNotTrusted() {
        val far = goodPlankLegsOffFrame.toMutableList().also {
            it[PoseIdx.R_ANKLE] = Landmark(-0.9f, 0.48f, 0.9f)
            it[PoseIdx.R_KNEE] = Landmark(-0.7f, 0.68f, 0.9f)
        }
        assertEquals('H', plankMetrics(far, aspect)!!.lower)
    }

    @Test fun anElbowDraggedByALooseSleeveStillCountsButIsNotPerfect() {
        assertEquals(PlankGrade.OK, gradePlank(sleeveDraggedElbow, aspect))
    }

    @Test fun aDeepHipDipIsNotAPlank() = assertEquals(PoseReading.NOT_PLANK, readPlank(hipDipped, aspect))

    @Test fun startingToGetUpIsNotAPlank() = assertEquals(PoseReading.NOT_PLANK, readPlank(gettingUp, aspect))

    @Test fun standingIsNotAPlank() = assertEquals(PoseReading.NOT_PLANK, readPlank(standing, aspect))
}

class GradingTest {
    private fun pose(hipY: Float = 0.54f, elbowY: Float = 0.62f, ankleY: Float = 0.58f): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[11] = Landmark(0.25f, 0.50f); l[13] = Landmark(0.25f, elbowY)
        l[23] = Landmark(0.50f, hipY); l[27] = Landmark(0.80f, ankleY)
        return l
    }

    @Test fun aCleanStraightPlankIsPerfect() = assertEquals(PlankGrade.PERFECT, gradePlank(pose()))

    @Test fun aSaggingHipIsNotAPlank() {
        // hip drops 0.12 below the shoulder-ankle line: 32 degrees of extension (the limit is 16)
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(pose(hipY = 0.66f)))
    }

    @Test fun theSameBendUpIsOkNotPerfect() {
        // hip 0.12 above the line: 32 degrees of flexion (a pike): within the 50 allowed, more than PERFECT's 20
        assertEquals(PlankGrade.OK, gradePlank(pose(hipY = 0.42f)))
    }

    @Test fun aSmallSagIsPerfectAndALittleMoreIsNot() {
        assertEquals(PlankGrade.PERFECT, gradePlank(pose(hipY = 0.56f))) // about 10 of extension
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(pose(hipY = 0.58f))) // about 18 of extension
    }

    @Test fun aShallowElbowDropIsOk() = assertEquals(PlankGrade.OK, gradePlank(pose(elbowY = 0.54f)))

    @Test fun aWobblingElbowStillGradesPerfectButLyingFlatDoesNot() {
        // elbow drop 0.24 of the torso length: the sleeve-wobble case from a real run
        assertEquals(PlankGrade.PERFECT, gradePlank(pose(elbowY = 0.50f + 0.24f * 0.253f)))
        // elbow level with the shoulder (lying flat, no prop) is not a plank at all
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(pose(elbowY = 0.50f)))
    }

    @Test fun veryBentIsNotAPlank() = assertEquals(PlankGrade.NOT_PLANK, gradePlank(pose(hipY = 0.82f)))

    @Test fun gradeMapsToReading() {
        assertEquals(PoseReading.PLANK, PlankGrade.PERFECT.reading)
        assertEquals(PoseReading.PLANK, PlankGrade.OK.reading)
        assertEquals(PoseReading.NOT_PLANK, PlankGrade.NOT_PLANK.reading)
        assertEquals(PoseReading.NO_BODY, PlankGrade.NO_BODY.reading)
    }
}

/** Rows from a second real phone run (landscape, phone propped at a slight tilt: a straight plank read 12-17 degrees). */
class TiltedCameraTest {
    private fun row(
        sho: Pair<Float, Float>, elb: Pair<Float, Float>, hip: Pair<Float, Float>,
        kne: Pair<Float, Float>, ank: Pair<Float, Float>, vis: Float,
    ): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[PoseIdx.R_SHOULDER] = Landmark(sho.first, sho.second, vis); l[PoseIdx.R_ELBOW] = Landmark(elb.first, elb.second, vis)
        l[PoseIdx.R_HIP] = Landmark(hip.first, hip.second, vis); l[PoseIdx.R_KNEE] = Landmark(kne.first, kne.second, vis)
        l[PoseIdx.R_ANKLE] = Landmark(ank.first, ank.second, vis)
        return l
    }

    private val aspect = 4f / 3f

    // t=36082: body angle 12.6, hip bent 6.5 from straight, elbow drop 0.58. Used to be OK only because of the 12 degree body limit.
    private val tiltedAnkle = row(0.624f to 0.530f, 0.546f to 0.816f, 0.270f to 0.666f, 0.019f to 0.746f, -0.168f to 0.766f, 0.52f)


    @Test fun aStraightPlankOnATiltedPhoneStillGradesPerfect() {
        val m = plankMetrics(tiltedAnkle, aspect)!!
        assertTrue(m.bodyAngleDeg > 12.0, "body ${m.bodyAngleDeg}")
        assertEquals(PlankGrade.PERFECT, gradePlank(tiltedAnkle, aspect))
    }

    @Test fun theGradeDoesNotFlipWhenTheLegPointFlipsBetweenAnkleAndKnee() {
        val withKnee = tiltedAnkle.toMutableList().also { it[PoseIdx.R_ANKLE] = Landmark(0f, 0f, 0f) }
        assertEquals('K', plankMetrics(withKnee, aspect)!!.lower)
        assertEquals(gradePlank(tiltedAnkle, aspect), gradePlank(withKnee, aspect))
    }

    @Test fun aPerfectPlankMustStayInTheGreenZone() {
        val target = lockTarget(tiltedAnkle, aspect)!!
        assertEquals(PlankGrade.PERFECT, gradePlank(tiltedAnkle, aspect, target = target))
        // the hips lift well out of the zone, though the arms and the hip angle still look fine
        val lifted = tiltedAnkle.toMutableList().also { it[PoseIdx.R_HIP] = Landmark(0.270f, 0.50f, 0.52f) }
        val grade = gradePlank(lifted, aspect, target = target)
        assertTrue(grade != PlankGrade.PERFECT, "grade $grade")
    }
}

/** The hands-and-knees cheat, and the knee plank that is still a plank. */
class AllFoursTest {
    /** Like [pose] with a knee (left side) as well. */
    private fun poseWithKnee(
        s: Pair<Float, Float>, e: Pair<Float, Float>, h: Pair<Float, Float>, k: Pair<Float, Float>, a: Pair<Float, Float>?,
    ): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[11] = Landmark(s.first, s.second); l[13] = Landmark(e.first, e.second)
        l[23] = Landmark(h.first, h.second); l[25] = Landmark(k.first, k.second)
        if (a != null) l[27] = Landmark(a.first, a.second)
        return l
    }

    // On all fours the thigh hangs straight down from the hip. Measured to the ankle (which trails behind on the floor)
    // the hip still read about 50 degrees of flexion and the shoulder-to-ankle slope about 27, so it passed as a plank.
    private val allFours = poseWithKnee(0.30f to 0.50f, 0.30f to 0.64f, 0.60f to 0.50f, 0.60f to 0.76f, 0.86f to 0.78f)

    @Test fun allFoursIsNotAPlank() = assertEquals(PoseReading.NOT_PLANK, readPlank(allFours))

    @Test fun allFoursWithoutTheAnkleIsNotAPlank() =
        assertEquals(PoseReading.NOT_PLANK, readPlank(poseWithKnee(0.30f to 0.50f, 0.30f to 0.64f, 0.60f to 0.50f, 0.60f to 0.76f, null)))

    @Test fun aKneePlankCountsWithItsShinsInViewOrNot() {
        // knees down, the shoulder, hip and knee in one line: a knee plank is a plank (the owner, 14 Dec). With the lifted shins in
        // view the line used to run to the ankle in the air, where the hips read dropped; with the knees down it runs to the knee
        val kneePlank = poseWithKnee(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.56f, 0.68f to 0.62f, 0.78f to 0.52f)
        assertEquals(PoseReading.PLANK, readPlank(kneePlank))
        assertEquals(PlankType.KNEE, plankType(plankMetrics(kneePlank)!!))
        assertEquals(PoseReading.PLANK, readPlank(poseWithKnee(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.56f, 0.68f to 0.62f, null)))
    }

    @Test fun aFullPlankWithAKneeOnTheLineStillCounts() {
        val full = poseWithKnee(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.54f, 0.65f to 0.56f, 0.80f to 0.58f)
        assertEquals(PlankGrade.PERFECT, gradePlank(full))
    }

    @Test fun theThighsFlexionIsMeasuredAtTheHip() {
        val m = assertNotNull(plankMetrics(allFours))
        assertTrue(m.thighFlexionDeg!! > 80, "thigh hangs down from the hip, flexed: ${m.thighFlexionDeg}")
        assertNull(plankMetrics(poseWithKnee(0.25f to 0.50f, 0.25f to 0.62f, 0.50f to 0.54f, 0.65f to 0.56f, 0.80f to 0.58f).toMutableList().also { it[25] = Landmark(0f, 0f, 0f) })!!.thighFlexionDeg) // no knee seen: nothing to judge
    }
}

/**
 * Rows of a real 63 s front-camera run (app 0.5.17, before the knee check) in which the knees were on the floor for long
 * stretches yet nearly every frame graded PERFECT. Columns: the pose log's, up to the right ankle. The straight-legged
 * stretches (26-35 s, 46 s, 52 s) must stay perfect; the knees-down frames must not count.
 */
class KneesDownRunTest {
    private class Row(val t: Long, val logged: String, val lms: List<Landmark>)

    private val rows: List<Row> = readFixture("knees_down_run.csv").lines().filter { it.isNotBlank() }.map { line ->
        val f = line.split(',')
        val v = f.drop(14).map { it.toFloat() }
        val lms = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        // nose, lsho, rsho, lelb, relb, lwri, rwri, lhip, rhip, lkne, rkne, lank, rank
        val ids = intArrayOf(PoseIdx.NOSE, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)
        ids.forEachIndexed { q, id -> lms[id] = Landmark(v[2 * q], v[2 * q + 1]) }
        Row(f[0].toLong(), f[2], lms)
    }

    private fun grade(t: Long) = gradePlank(rows.first { it.t == t }.lms, 1.333f)

    @Test fun theStraightLeggedStretchesStayPerfect() {
        for (t in listOf(26753L, 33006L, 52790L, 46636L)) assertEquals(PlankGrade.PERFECT, grade(t), "t=$t")
    }

    @Test fun kneesOnTheFloorFramesDoNotCount() {
        for (t in listOf(10259L, 11604L, 12664L, 42361L, 5727L)) assertEquals(PlankGrade.NOT_PLANK, grade(t), "t=$t")
    }
}

/**
 * Rows from two 0.8.0 planks filmed from low by the head (7 and 8 Dec, landscape; issue #26): the hips let down to the floor,
 * graded PERFECT or OK while the plank carried on. The better-seen side's joints as logged, each with its visibility (the ankles
 * sit just past the frame's edge, seen confidently enough to be used). Dropped hips read 16-24 degrees of extension; the good
 * holds in the same runs at most 15. (The same amount of flexion, a slight pike, still counts: the tutorial video in
 * [RecordedVideoReplayTest] holds one at 15-17 degrees.)
 */
class HipsOnTheFloorTest {
    private val aspect = 4f / 3f

    private fun row(left: Boolean, vararg j: Triple<Float, Float, Float>): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        val idx = if (left) listOf(PoseIdx.L_SHOULDER, PoseIdx.L_ELBOW, PoseIdx.L_HIP, PoseIdx.L_KNEE, PoseIdx.L_ANKLE)
        else listOf(PoseIdx.R_SHOULDER, PoseIdx.R_ELBOW, PoseIdx.R_HIP, PoseIdx.R_KNEE, PoseIdx.R_ANKLE)
        idx.forEachIndexed { i, k -> l[k] = Landmark(j[i].first, j[i].second, j[i].third) }
        return l
    }

    private val goodHolds = listOf(
        // 7 Dec t=20093: 5 degrees of extension
        row(true, Triple(0.250f, 0.489f, 1.00f), Triple(0.252f, 0.746f, 0.99f), Triple(0.642f, 0.566f, 0.99f),
            Triple(0.902f, 0.641f, 0.92f), Triple(1.129f, 0.604f, 0.89f)),
        // 8 Dec t=22003: 12 of extension
        row(false, Triple(0.836f, 0.430f, 1.00f), Triple(0.832f, 0.700f, 0.98f), Triple(0.440f, 0.551f, 1.00f),
            Triple(0.186f, 0.598f, 0.97f), Triple(-0.046f, 0.565f, 0.97f)),
    )
    private val hipsDown = listOf(
        // 7 Dec t=46127 and t=50100: 20 and 19 of extension, the hips level with the ankles in the picture
        row(true, Triple(0.249f, 0.458f, 1.00f), Triple(0.228f, 0.731f, 0.98f), Triple(0.639f, 0.646f, 0.99f),
            Triple(0.898f, 0.673f, 0.80f), Triple(1.135f, 0.644f, 0.74f)),
        row(true, Triple(0.244f, 0.466f, 1.00f), Triple(0.227f, 0.737f, 0.99f), Triple(0.619f, 0.644f, 0.99f),
            Triple(0.883f, 0.687f, 0.81f), Triple(1.150f, 0.653f, 0.76f)),
        // 8 Dec t=31323 and t=42230: 21 and 16.5 of extension (the second drop, the shallowest)
        row(false, Triple(0.824f, 0.431f, 1.00f), Triple(0.825f, 0.691f, 0.99f), Triple(0.456f, 0.604f, 1.00f),
            Triple(0.196f, 0.648f, 0.97f), Triple(-0.021f, 0.583f, 0.97f)),
        row(false, Triple(0.811f, 0.441f, 1.00f), Triple(0.816f, 0.679f, 0.99f), Triple(0.443f, 0.604f, 1.00f),
            Triple(0.194f, 0.644f, 0.98f), Triple(-0.018f, 0.624f, 0.98f)),
    )

    @Test fun goodHoldsArePerfect() = goodHolds.forEach { assertEquals(PlankGrade.PERFECT, gradePlank(it, aspect)) }

    @Test fun hipsOnTheFloorAreNotAPlank() = hipsDown.forEach {
        assertTrue(plankMetrics(it, aspect)!!.hipFlexionDeg < -16.0) // more than 16 of extension
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(it, aspect))
    }
}

/**
 * Knees on the floor, hips in line (14 Dec log, 0.8.0-26.16): a knee plank, which counts. The thigh carries on from the torso, so
 * only where the knee is tells it from a full plank: in the picture the lower knee comes down to the floor (the lowest of the
 * elbows, wrists and toes): kneeling read 0.05-0.13 of the torso's length above it, planks 0.15-0.32 that run. Measured, for telling
 * the plank's type, not judged. Each joint: picture x y visibility.
 */
class KneesDownTest {
    private val aspect = 4f / 3f
    private val index = mapOf(
        "lsho" to PoseIdx.L_SHOULDER, "rsho" to PoseIdx.R_SHOULDER, "lelb" to PoseIdx.L_ELBOW, "relb" to PoseIdx.R_ELBOW,
        "lwri" to PoseIdx.L_WRIST, "rwri" to PoseIdx.R_WRIST, "lhip" to PoseIdx.L_HIP, "rhip" to PoseIdx.R_HIP,
        "lkne" to PoseIdx.L_KNEE, "rkne" to PoseIdx.R_KNEE, "lank" to PoseIdx.L_ANKLE, "rank" to PoseIdx.R_ANKLE,
        "lfoot" to PoseIdx.L_FOOT_INDEX, "rfoot" to PoseIdx.R_FOOT_INDEX,
    )
    private fun row(vararg joints: String): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        for (j in joints) { val p = j.split(' '); l[index.getValue(p[0])] = Landmark(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) }
        return l
    }

    private val kneesDown = listOf(
        // 14 Dec t=155985: kneesDown
        row("lsho 0.248 0.366 1.00", "rsho 0.246 0.384 1.00", "lelb 0.265 0.590 0.99", "relb 0.285 0.579 0.28", "lwri 0.144 0.593 0.95", "rwri 0.238 0.581 0.39", "lhip 0.574 0.437 1.00", "rhip 0.566 0.428 1.00", "lkne 0.785 0.568 0.96", "rkne 0.789 0.497 0.42", "lank 0.990 0.499 0.95", "rank 0.959 0.498 0.47", "lfoot 1.072 0.591 0.93", "rfoot 0.998 0.576 0.56"),
        // 14 Dec t=156565: kneesDown
        row("lsho 0.247 0.363 1.00", "rsho 0.245 0.398 1.00", "lelb 0.267 0.588 0.99", "relb 0.285 0.581 0.28", "lwri 0.145 0.593 0.95", "rwri 0.225 0.582 0.39", "lhip 0.575 0.436 1.00", "rhip 0.567 0.442 1.00", "lkne 0.789 0.566 0.96", "rkne 0.781 0.520 0.41", "lank 0.993 0.493 0.94", "rank 0.964 0.490 0.46", "lfoot 1.076 0.579 0.93", "rfoot 1.006 0.568 0.56")
    )
    private val planks = listOf(
        // 14 Dec t=129192: plank
        row("lsho 0.236 0.393 1.00", "rsho 0.271 0.251 1.00", "lelb 0.246 0.629 0.99", "relb 0.335 0.401 0.31", "lwri 0.114 0.595 0.95", "rwri 0.292 0.511 0.31", "lhip 0.585 0.392 1.00", "rhip 0.605 0.300 0.99", "lkne 0.804 0.528 0.95", "rkne 0.827 0.409 0.32", "lank 1.107 0.500 0.95", "rank 1.005 0.468 0.35", "lfoot 1.122 0.623 0.94", "rfoot 1.068 0.577 0.48"),
        // 14 Dec t=165104: plank
        row("lsho 0.241 0.352 1.00", "rsho 0.241 0.391 1.00", "lelb 0.270 0.576 0.97", "relb 0.279 0.573 0.20", "lwri 0.151 0.596 0.91", "rwri 0.190 0.575 0.30", "lhip 0.553 0.406 1.00", "rhip 0.551 0.421 1.00", "lkne 0.793 0.481 0.94", "rkne 0.779 0.480 0.49", "lank 0.993 0.489 0.94", "rank 0.966 0.484 0.51", "lfoot 1.052 0.596 0.92", "rfoot 0.986 0.576 0.58"),
    )

    @Test fun aKneePlankCountsWithItsKneesOnTheFloor() = kneesDown.forEach {
        assertTrue(plankMetrics(it, aspect)!!.kneeClearance!! < 0.09)
        assertEquals(PoseReading.PLANK, gradePlank(it, aspect).reading)
    }

    @Test fun aFullPlankKeepsItsKneesUp() = planks.forEach {
        assertTrue(plankMetrics(it, aspect)!!.kneeClearance!! > 0.13)
        assertEquals(PlankGrade.PERFECT, gradePlank(it, aspect))
    }

    @Test fun withoutAKneeThereIsNoClearance() {
        val noKnees = planks[0].mapIndexed { i, l -> if (i == PoseIdx.L_KNEE || i == PoseIdx.R_KNEE) l.copy(visibility = 0f) else l }
        assertNull(plankMetrics(noKnees, aspect)!!.kneeClearance)
    }
}
