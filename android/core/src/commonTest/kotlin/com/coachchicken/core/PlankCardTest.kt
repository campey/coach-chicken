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

    private fun frame(tMs: Long, grade: Int = 3, hip: Float? = -5f, joints: FloatArray? = null) = RecFrame(tMs, grade, 0.5f, hip, joints)

    @Test fun codecRoundTrips() {
        val j = FloatArray(PlankRecordingCodec.JOINT_VALUES) { it / 30f }.also { it[3] = Float.NaN }
        val r = rec(listOf(frame(-500, 1, null), frame(0, 3, -7.5f, j)))
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r)))
        assertEquals(r.startedAt, back.startedAt)
        assertEquals(true, back.mirror)
        assertEquals(2, back.frames.size)
        assertEquals(-500, back.frames[0].tMs)
        assertNull(back.frames[0].hipFlexionDeg)
        assertNull(back.frames[0].joints)
        assertEquals(-7.5f, back.frames[1].hipFlexionDeg)
        assertTrue(back.frames[1].joints!![3].isNaN())
        assertEquals(0.2f, back.frames[1].joints!![6], 0.001f)
    }

    @Test fun the3dPointsRoundTripAndReplayAsLandmarks() {
        // a detector pose with world positions, as the session sees it
        val lms = List(PoseIdx.COUNT) { i -> Landmark(0.1f + i / 100f, 0.5f, if (i == PoseIdx.L_ANKLE) 0.4f else 0.9f, world = Vec3(i / 10.0, -0.2, 0.05 * i)) }
        val r = rec(listOf(RecFrame(0, 3, 0.5f, -5f, jointsOf(lms), worldOf(lms)), frame(250, 3, -5f, jointsOf(lms))))
        val back = assertNotNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(r)))
        val l = assertNotNull(back.frames[0].landmarks())
        assertEquals(PoseIdx.COUNT, l.size)
        for (i in PlankRecordingCodec.WORLD_JOINTS) {
            assertEquals(lms[i].x, l[i].x, 0.001f); assertEquals(lms[i].y, l[i].y, 0.001f)
            assertEquals(lms[i].world!!.z, l[i].world!!.z, 0.001)
            assertEquals(lms[i].visibility, l[i].visibility, 0.01f) // kept: the 3D character mistrusts joints under 0.5
        }
        assertNull(back.frames[1].world) // a frame without the block replays in 2D
        assertNull(back.frames[1].landmarks())
        assertNull(worldOf(lms.map { it.copy(world = null) })) // no world positions: nothing to keep
    }

    @Test fun replayedPosesMoveSmoothlyBetweenFrames() {
        val a = listOf(Landmark(0.2f, 0.4f, 0.9f, world = Vec3(0.0, 0.0, 0.0)), Landmark(0.5f, 0.5f, 0.9f, world = Vec3(1.0, 1.0, 1.0)))
        val b = listOf(Landmark(0.4f, 0.6f, 0.6f, world = Vec3(1.0, 2.0, 3.0)), Landmark(0f, 0f, 0f))
        val m = lerpLandmarks(a, b, 0.25)
        assertEquals(0.25f, m[0].x, 1e-6f); assertEquals(0.45f, m[0].y, 1e-6f); assertEquals(0.6f, m[0].visibility)
        assertEquals(0.5, m[0].world!!.y, 1e-9)
        assertEquals(a[1], m[1]) // not seen in the next frame: stays put
    }

    @Test fun oldRecordingsWithoutTheHeadPointsStillLoad() {
        val old = "#plank v1 startedAt=2026-11-04T05:19:13Z aspect=1.3333 mirror=true goalMs=60000 durationMs=5000 completed=true\n" +
            "0,3,0.50,172.0," + (0 until 26).joinToString(",") { "0.5" } + "\n"
        val back = assertNotNull(PlankRecordingCodec.decode(old))
        val j = back.frames[0].joints!!
        assertEquals(PlankRecordingCodec.JOINT_VALUES, j.size)
        assertEquals(0.5f, j[25], 0.001f)
        assertTrue(j[26].isNaN()) // the eyes, ears and mouth were not recorded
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

    /** A side-on plank's joints with the hip at [hipY]: below the shoulder-to-ankle line sags (extension), above it pikes. */
    private fun plankJoints(hipY: Float): FloatArray {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[PoseIdx.L_SHOULDER] = Landmark(0.25f, 0.50f, 1f); l[PoseIdx.L_ELBOW] = Landmark(0.25f, 0.62f, 1f)
        l[PoseIdx.L_HIP] = Landmark(0.50f, hipY, 1f); l[PoseIdx.L_KNEE] = Landmark(0.65f, 0.57f, 1f); l[PoseIdx.L_ANKLE] = Landmark(0.80f, 0.58f, 1f)
        return jointsOf(l)
    }

    @Test fun aV1RecordingStillLoadsWithItsHipAngleAsFlexion() {
        // v1 (up to 0.8.0) stored the hip as an angle, 180 = straight: 160 is 20 from straight, which way the row's joints say
        val v1 = PlankRecordingCodec.encode(rec(listOf(frame(0, 2, 160f, plankJoints(0.62f)), frame(250, 2, 160f, plankJoints(0.40f)),
            frame(500, 2, 175f, null)))).replace("#plank v2 ", "#plank v1 ")
        val back = assertNotNull(PlankRecordingCodec.decode(v1))
        assertEquals(-20f, back.frames[0].hipFlexionDeg!!, 0.01f) // hips below the line: extension
        assertEquals(20f, back.frames[1].hipFlexionDeg!!, 0.01f) // above: flexion
        assertEquals(-5f, back.frames[2].hipFlexionDeg!!, 0.01f) // no joints to tell: taken as extension
    }

    @Test fun recordingsAreWrittenAsV2() = assertTrue(PlankRecordingCodec.encode(rec(emptyList())).startsWith("#plank v2 "))

    @Test fun aRecordingFromANewerVersionIsNotMisread() =
        assertNull(PlankRecordingCodec.decode(PlankRecordingCodec.encode(rec(emptyList())).replace("#plank v2 ", "#plank v3 ")))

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
}
