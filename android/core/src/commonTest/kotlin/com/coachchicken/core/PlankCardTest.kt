package com.coachchicken.core

import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlankCardTest {
    private fun rec(frames: List<RecFrame>, durationMs: Long = 20_000) =
        PlankRecording(Instant.parse("2026-11-04T05:19:13Z"), 1.3333f, true, 60_000, durationMs, false, frames)

    private fun frame(tMs: Long, grade: Int = 3, hip: Float? = -5f, landmarks: List<Landmark>? = null) = RecFrame(tMs, grade, 0.5f, hip, landmarks)

    /** A detector pose as the session gets it: every point with a position, a visibility and a 3D point; the legs at [legs]. */
    private fun seen(legs: Float = 0.9f) = List(PoseIdx.COUNT) { i ->
        val leg = i in listOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)
        Landmark(0.1f + i / 100f, 0.5f - i / 200f, if (leg) legs else 0.9f, world = Vec3(i / 10.0, -0.2, 0.05 * i))
    }

    @Test fun codecRoundTrips() {
        val r = rec(listOf(frame(-500, 1, null), frame(0, 3, -7.5f, seen())))
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r)))
        assertEquals(r.startedAt, back.startedAt)
        assertEquals(true, back.mirror)
        assertEquals(2, back.frames.size)
        assertEquals(-500, back.frames[0].tMs)
        assertNull(back.frames[0].hipFlexionDeg)
        assertNull(back.frames[0].landmarks) // no body
        assertEquals(-7.5f, back.frames[1].hipFlexionDeg)
    }

    /**
     * The card replays what the session saw (issue: a tester's knees and ankles, past the picture's edge, rated 0.00-0.05 by heavy;
     * the session drew him, the card drew nothing, as the recording dropped every point under 0.3). Every stored point keeps its
     * position, visibility and 3D point, and the plank keeps its detector, so the replay can judge them as the session did.
     */
    @Test fun aPlankKeepsWhatTheSessionSaw() {
        val lms = seen(legs = 0.02f)
        val r = PlankRecording(Instant.parse("2026-11-04T05:19:13Z"), 1.3333f, true, 60_000, 1000, true, listOf(frame(0, 3, -5f, lms)), detector = "heavy")
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r)))
        assertEquals("heavy", back.detector)
        val l = assertNotNull(back.frames[0].landmarks)
        assertEquals(PoseIdx.COUNT, l.size)
        for (i in 0 until PoseIdx.COUNT) { // all 33, as the session gets them: hands and heels too
            assertEquals(lms[i].x, l[i].x, 0.001f); assertEquals(lms[i].y, l[i].y, 0.001f)
            assertEquals(lms[i].visibility, l[i].visibility, 0.01f)
            assertEquals(lms[i].world!!.z, l[i].world!!.z, 0.001)
        }
        assertEquals(0.02f, l[PoseIdx.L_KNEE].visibility, 0.01f) // a leg past the picture's edge is still there, unsure
    }

    /** The 0.9.3-33.1 test build wrote v3 rows of 21 points (the logged joints and the feet): they still load. */
    @Test fun testBuildRowsOf21PointsStillLoad() {
        val points = PoseLog.LOGGED + PoseLog.FEET
        val row = "0,3,0.50,-5.0," + points.joinToString(",") { i -> "${0.1f + i / 100f},0.500,0.02,${i / 10.0},-0.200,0.000" }
        val back = assertNotNull(PlankRecordingCodec.decode("#plank v3 startedAt=2026-12-23T07:50:54Z aspect=1.3333 mirror=true goalMs=60000 durationMs=1000 completed=true scene=farm detector=heavy\n$row\n"))
        val l = assertNotNull(back.frames[0].landmarks)
        assertEquals(0.02f, l[PoseIdx.R_ELBOW].visibility, 0.001f)
        assertEquals(PoseIdx.R_FOOT_INDEX / 10.0, l[PoseIdx.R_FOOT_INDEX].world!!.x, 0.001)
        assertEquals(0f, l[1].visibility) // not kept by that build
    }

    @Test fun aDetectorWithoutWorldPointsStillRecords() {
        val lms = seen().map { it.copy(world = null) }
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(rec(listOf(frame(0, 3, -5f, lms))))))
        val l = assertNotNull(back.frames[0].landmarks)
        assertEquals(lms[PoseIdx.L_HIP].x, l[PoseIdx.L_HIP].x, 0.001f)
        assertNull(l[PoseIdx.L_HIP].world)
        assertNull(back.detector) // planks from before it was kept
    }

    @Test fun replayedPosesMoveSmoothlyBetweenFrames() {
        val a = listOf(Landmark(0.2f, 0.4f, 0.9f, world = Vec3(0.0, 0.0, 0.0)), Landmark(0.5f, 0.5f, 0.9f, world = Vec3(1.0, 1.0, 1.0)))
        val b = listOf(Landmark(0.4f, 0.6f, 0.6f, world = Vec3(1.0, 2.0, 3.0)), Landmark(0f, 0f, 0f))
        val m = lerpLandmarks(a, b, 0.25)
        assertEquals(0.25f, m[0].x, 1e-6f); assertEquals(0.45f, m[0].y, 1e-6f); assertEquals(0.6f, m[0].visibility)
        assertEquals(0.5, m[0].world!!.y, 1e-9)
        assertEquals(a[1], m[1]) // not seen in the next frame: stays put
    }

    /** An old (v1/v2) row: t, grade, aura, hip, then x,y per [PoseLog.LOGGED] joint ([xy], blank when not seen), then [world] cells. */
    private fun oldRow(t: Int, hip: String, xy: List<Pair<Float, Float>?>, world: List<String> = emptyList()) =
        "$t,3,0.50,$hip," + xy.joinToString(",") { p -> p?.let { "${it.first},${it.second}" } ?: "," } + (if (world.isEmpty()) "" else "," + world.joinToString(","))

    @Test fun oldRecordingsWithoutTheHeadPointsStillLoad() {
        val old = "#plank v1 startedAt=2026-11-04T05:19:13Z aspect=1.3333 mirror=true goalMs=60000 durationMs=5000 completed=true\n" +
            "0,3,0.50,172.0," + (0 until 26).joinToString(",") { "0.5" } + "\n"
        val back = assertNotNull(PlankRecordingCodec.decode(old))
        val l = assertNotNull(back.frames[0].landmarks)
        assertEquals(0.5f, l[PoseIdx.R_ANKLE].x, 0.001f) // the 13th joint, the last of the old 26 values
        assertEquals(0f, l[PoseIdx.L_EAR].visibility) // the eyes, ears and mouth were not recorded
        assertNull(l[PoseIdx.L_HIP].world) // 2D only: no replay
    }

    /** A v2 recording with its 3D block (0.7.0-3d.8 to 0.9.2): its points load, and a joint it dropped (under 0.3) stays unseen. */
    @Test fun aV2RecordingWithItsThreeDPointsStillLoads() {
        val xy = PoseLog.LOGGED.map { i -> if (i == PoseIdx.L_KNEE) null else (0.1f + i / 100f) to 0.5f }
        val world = listOf("0.900", "0.600", "0.910", "0.610") + // the feet's picture x,y
            (PoseLog.LOGGED + PoseLog.FEET).flatMap { i -> listOf("${i / 10.0}", "-0.200", "${0.05 * i}", if (i == PoseIdx.L_KNEE) "0.02" else "0.90") }
        val old = "#plank v2 startedAt=2026-11-04T05:19:13Z aspect=1.3333 mirror=true goalMs=60000 durationMs=5000 completed=true scene=farm\n" +
            oldRow(0, "-5.0", xy, world) + "\n"
        val back = assertNotNull(PlankRecordingCodec.decode(old))
        val l = assertNotNull(back.frames[0].landmarks)
        assertEquals(0.1f + PoseIdx.L_HIP / 100f, l[PoseIdx.L_HIP].x, 0.001f)
        assertEquals(0.9f, l[PoseIdx.L_HIP].visibility, 0.01f)
        assertEquals(PoseIdx.L_HIP / 10.0, l[PoseIdx.L_HIP].world!!.x, 0.001)
        assertEquals(0.9f, l[PoseIdx.L_FOOT_INDEX].x, 0.001f)
        assertEquals(0f, l[PoseIdx.L_KNEE].visibility) // dropped when it was recorded
        assertNull(back.detector)
    }

    @Test fun theLocationIsKeptAndOldRecordingsAreOnTheFarm() {
        val r = rec(listOf(frame(0)))
        assertEquals(Scene.FARM, assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r))).scene)
        assertTrue(PlankRecordingCodec.encode(r).lines().first().contains("scene=farm"))
        val old = "#plank v1 startedAt=2026-11-04T05:19:13Z aspect=1.3333 mirror=true goalMs=60000 durationMs=5000 completed=true\n0,3,0.50,172.0\n"
        assertEquals(Scene.FARM, assertNotNull(PlankRecordingCodec.decode(old)).scene)
        assertEquals(Scene.FARM, Scene.fromId("somewhere-from-a-newer-version"))
    }

    @Test fun decodeRejectsGarbage() {
        assertNull(PlankRecordingCodec.decode(""))
        assertNull(PlankRecordingCodec.decode("hello"))
    }

    @Test fun recorderKeepsTheLeadInOnly() {
        val rec = PlankRecorder(minIntervalMs = 250, leadInMs = 10_000)
        for (ms in 0..30_000L step 100) rec.add(ms, 3, 0f, -10f, null)
        val frames = rec.framesFor(plankStartMs = 20_000, untilMs = 25_000)
        assertTrue(frames.first().tMs in -10_000..-9_500)
        assertTrue(frames.last().tMs in 4_500..5_000)
        assertTrue(frames.zipWithNext().all { (a, b) -> b.tMs - a.tMs >= 250 })
    }

    @Test fun smoothingCalmsNoise() {
        val frames = (0..80).map { frame(it * 250L, hip = if (it % 2 == 0) -10f else 0f) }
        val track = CardTrack(rec(frames, 20_000))
        val mid = track.hip[40]
        assertEquals(-5.0, mid, 2.0)
    }

    @Test fun missingHipStaysMissing() {
        val frames = (0..20).map { frame(it * 250L, hip = if (it == 10) null else -5f) }
        val track = CardTrack(rec(frames, 5_000))
        assertTrue(track.hip[10].isNaN())
        assertTrue(!track.hip[9].isNaN())
    }

    @Test fun timerStopsBeforeTheBodyDiverges() {
        // 12 s of a steady plank, then the hips collapse (extension) over the last 2 s
        val frames = (0..56).map { i ->
            val t = i * 250L
            val hip = if (t < 12_000) -5f else -5f - (t - 12_000) / 10f
            frame(t, grade = if (hip > -16) 3 else 1, hip = hip)
        }
        val track = CardTrack(rec(frames, 14_000))
        assertTrue(track.stopS in 11.0..13.6, "stop was ${track.stopS}")
    }

    @Test fun stopIsTheLastPerfectFrameNotTheLastOkOne() {
        val frames = (0..60).map { i -> frame(i * 250L, grade = if (i < 40) 3 else 2, hip = -10f) } // perfect to 9.75 s, then ok
        val track = CardTrack(rec(frames, 15_000))
        assertEquals(9.75, track.stopS, 0.01)
    }

    /** A side-on plank's joints (picture x,y per [PoseLog.LOGGED], null = unseen) with the hip at [hipY]: below the shoulder-to-ankle line sags (extension), above it pikes. */
    private fun plankJoints(hipY: Float): List<Pair<Float, Float>?> {
        val at = mapOf(PoseIdx.L_SHOULDER to (0.25f to 0.50f), PoseIdx.L_ELBOW to (0.25f to 0.62f), PoseIdx.L_HIP to (0.50f to hipY),
            PoseIdx.L_KNEE to (0.65f to 0.57f), PoseIdx.L_ANKLE to (0.80f to 0.58f))
        return PoseLog.LOGGED.map { at[it] }
    }

    @Test fun aV1RecordingStillLoadsWithItsHipAngleAsFlexion() {
        // v1 (up to 0.8.0) stored the hip as an angle, 180 = straight: 160 is 20 from straight, which way the row's joints say
        val v1 = "#plank v1 startedAt=2026-11-04T05:19:13Z aspect=1.3333 mirror=true goalMs=60000 durationMs=5000 completed=true\n" +
            oldRow(0, "160.0", plankJoints(0.62f)) + "\n" + oldRow(250, "160.0", plankJoints(0.40f)) + "\n" + oldRow(500, "175.0", PoseLog.LOGGED.map { null }) + "\n"
        val back = assertNotNull(PlankRecordingCodec.decode(v1))
        assertEquals(-20f, back.frames[0].hipFlexionDeg!!, 0.01f) // hips below the line: extension
        assertEquals(20f, back.frames[1].hipFlexionDeg!!, 0.01f) // above: flexion
        assertEquals(-5f, back.frames[2].hipFlexionDeg!!, 0.01f) // no joints to tell: taken as extension
    }

    @Test fun recordingsAreWrittenAsV3() = assertTrue(PlankRecordingCodec.encode(rec(emptyList())).startsWith("#plank v3 "))

    @Test fun aRecordingFromANewerVersionIsNotMisread() =
        assertNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(rec(emptyList())).replace("#plank v3 ", "#plank v4 ")))

    @Test fun targetSurvivesTheCodec() {
        val r = PlankRecording(Instant.parse("2026-11-04T05:19:13Z"), 1.5f, false, 60_000, 1000, true, emptyList(), PlankTarget(0.1f, 0.2f, 0.9f, 0.5f, 0.07f, 'L'))
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r)))
        assertEquals('L', back.target!!.side)
        assertEquals(0.9f, back.target!!.bx, 0.001f)
    }

    @Test fun statsCoverThePlankOnly() {
        val frames = (-20..40).map { i -> frame(i * 250L, grade = if (i < 0) 1 else 3, hip = -4f) }
        val s = CardTrack(rec(frames, 10_000)).stats
        assertEquals(1f, s.perfectFraction, 0.01f)
        assertEquals(-4f, s.avgFlexionDeg!!, 0.5f)
        assertTrue(s.bestStreakMs in 8_000..10_000)
    }

    /** A plank whose knees were never seen has almost no hip readings: the card says so instead of drawing an empty chart. */
    @Test fun aPlankWithItsKneesUnseenSaysSo() {
        // the tester's plank: 16 of 242 frames had a hip angle
        val frames = (0 until 242).map { i -> frame(i * 250L, hip = if (i % 15 == 0) 1f else null) }
        assertTrue(CardTrack(rec(frames, 60_000)).kneesUnseen)
        assertTrue(!CardTrack(rec((0 until 242).map { frame(it * 250L) }, 60_000)).kneesUnseen)
    }

    /** The card, the overlay and the grading judge a point alike: the legs against the detector's own limit. */
    @Test fun theLegsAreJudgedByTheDetectorsLimit() {
        val heavy = PlankTolerances.forDetector("heavy"); val lite = PlankTolerances.forDetector("lite")
        val knee = Landmark(0.5f, 0.5f, 0.2f)
        assertTrue(heavy.sees(PoseIdx.L_KNEE, knee))
        assertTrue(!lite.sees(PoseIdx.L_KNEE, knee))
        assertTrue(!heavy.sees(PoseIdx.L_SHOULDER, knee)) // the body keeps its own limit
    }
}
