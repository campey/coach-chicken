package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PoseLogTest {
    private fun pose(): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        l[11] = Landmark(0.25f, 0.50f); l[13] = Landmark(0.25f, 0.62f)
        l[23] = Landmark(0.50f, 0.54f); l[27] = Landmark(0.80f, 0.58f)
        return l
    }

    private fun rows(log: PoseLog) = log.render().lines().filter { it.isNotBlank() && !it.startsWith("#") }.drop(1) // drop header

    @Test fun rowHasAColumnPerHeaderField() {
        val log = PoseLog()
        log.addFrame(0, "IDLE", pose(), 0.75f, PlankGrade.PERFECT)
        val header = log.render().lines().first { it.startsWith("t_ms,") }
        assertEquals(header.split(',').size, rows(log).single().split(',').size)
    }

    @Test fun rowsCarryTheVerdictThenTheJoints() {
        val log = PoseLog()
        log.addFrame(1234, "RUNNING", pose(), 1f, PlankGrade.PERFECT)
        val row = rows(log).single()
        assertTrue(row.startsWith("1234,RUNNING,PERFECT,,0.00,0.00,,1.000,0.000,0.000,0.250,0.500,"), row) // then nose, left shoulder x,y
    }

    /** Raw input and decisions only: measures worked out from the joints go stale when a rule changes, so a replay works them out. */
    @Test fun noDerivedMeasuresAreLogged() {
        val header = PoseLog().render().lines().first { it.startsWith("t_ms,") }.split(',')
        for (gone in listOf("side", "lower", "body_deg", "hip_flex", "thigh_flex", "elbow_drop", "elbow_off", "min_vis", "min_pres", "hip_h")) {
            assertTrue(gone !in header, gone)
        }
    }

    /** The plank's type is a decision, like the grade: written next to it when the frame is a plank. */
    @Test fun thePlanksTypeFollowsTheGrade() {
        val log = PoseLog()
        log.addFrame(0, "PLANKING", pose(), 1f, PlankGrade.PERFECT, type = PlankType.KNEE)
        assertTrue(rows(log).single().startsWith("0,PLANKING,PERFECT,knee,"), rows(log).single())
        assertEquals(3, log.render().lines().first { it.startsWith("t_ms,") }.split(',').indexOf("type"))
    }

    @Test fun theFormatVersionIsInTheFirstLine() {
        assertTrue(PoseLog().render().lines().first().startsWith("# Aura Farm pose log v${PoseLog.VERSION}. Rows: t_ms,"))
        assertEquals(4, PoseLog.VERSION)
    }

    /** How long the detector took on the frame (ms): the row's last column, to compare models' cost on the phone; empty if unknown. */
    /**
     * v4 logs all 33 of the detector's points, so the heels, hands and eye corners can be tuned on real runs (the 3D character's
     * heels first): each extra point's picture x,y, its 3D point, visibility and presence, by name, before det_ms.
     */
    @Test fun allThirtyThreePointsAreLogged() {
        val l = pose().toMutableList()
        l[PoseIdx.L_HEEL] = Landmark(0.71f, 0.62f, 0.44f, 0.9f, world = Vec3(0.30, 0.65, -0.05))
        val log = PoseLog()
        log.addFrame(0, "PLANKING", l, 1f, PlankGrade.PERFECT)
        val header = log.render().lines().first { it.startsWith("t_ms,") }.split(',')
        val row = rows(log).single().split(',')
        assertEquals(header.size, row.size)
        fun cell(name: String) = row[header.indexOf(name).also { assertTrue(it >= 0, name) }]
        assertEquals("0.710", cell("lheel_x")); assertEquals("0.620", cell("lheel_y"))
        assertEquals("0.300", cell("lheel_wx")); assertEquals("0.650", cell("lheel_wy")); assertEquals("-0.050", cell("lheel_wz"))
        assertEquals("0.44", cell("lheel_v")); assertEquals("0.90", cell("lheel_p"))
        for (name in listOf("leyei", "leyeo", "reyei", "reyeo", "lpinky", "rpinky", "lindex", "rindex", "lthumb", "rthumb", "rheel")) {
            assertTrue("${name}_x" in header && "${name}_wz" in header && "${name}_p" in header, name)
        }
        assertEquals("det_ms", header.last())
    }

    @Test fun theDetectorsTimeEndsTheRow() {
        val log = PoseLog()
        log.addFrame(0, "READY", pose(), 1f, PlankGrade.OK, detectMs = 23)
        log.addFrame(1000, "READY", pose(), 1f, PlankGrade.OK)
        val header = log.render().lines().first { it.startsWith("t_ms,") }.split(',')
        assertEquals("det_ms", header.last())
        assertEquals(listOf("23", ""), rows(log).map { it.split(',').last() })
        assertEquals(header.size, rows(log).first().split(',').size)
    }

    @Test fun filterAndAuraAreLogged() {
        val log = PoseLog()
        log.addFrame(500, "PLANKING", pose(), 1f, PlankGrade.OK, smoothed = 0.83f, aura = 0.4f)
        assertTrue(rows(log).single().startsWith("500,PLANKING,OK,,0.83,0.40,,1.000,"), rows(log).single())
    }

    @Test fun targetOffsetIsLogged() {
        val log = PoseLog()
        log.addFrame(500, "PLANKING", pose(), 1f, PlankGrade.OK, targetOffset = 0.42f)
        assertTrue(rows(log).single().startsWith("500,PLANKING,OK,,0.00,0.00,0.42,1.000,"), rows(log).single())
    }

    @Test fun eachJointsPresenceComesLast() {
        val log = PoseLog()
        val p = pose().toMutableList().also { it[23] = Landmark(0.50f, 0.54f, visibility = 0.9f, presence = 0.37f) }
        log.addFrame(0, "PLANKING", p, 1f, PlankGrade.OK)
        val header = log.render().lines().first { it.startsWith("t_ms,") }.split(',')
        val row = rows(log).single().split(',')
        assertEquals("0.90", row[header.indexOf("lhip_v")])
        assertEquals("0.37", row[header.indexOf("lhip_p")], rows(log).single())
        assertTrue(header.indexOf("rfoot_v") < header.indexOf("nose_p"))
        assertEquals(header.indexOf("leyei_x") - 1, header.indexOf("rfoot_p")) // then the rest of the 33 (v4), then the detector's time
    }

    @Test fun theDetectorsWorldPositionsAndTheToesComeAtTheEndOfARow() {
        // issue #14: the 3D character is posed from world positions, so real logs can replay it; added at the end, so older readers
        // (which look columns up by name) and older logs are unaffected
        val log = PoseLog()
        val p = pose().toMutableList().also {
            it[23] = Landmark(0.50f, 0.54f, world = Vec3(0.1, -0.02, 0.3))
            it[PoseIdx.L_FOOT_INDEX] = Landmark(0.85f, 0.60f)
        }
        log.addFrame(0, "PLANKING", p, 1f, PlankGrade.OK)
        val header = log.render().lines().first { it.startsWith("t_ms,") }.split(',')
        val row = rows(log).single().split(',')
        assertEquals(header.size, row.size)
        assertTrue(header.indexOf("rmou_y") < header.indexOf("lfoot_x"))
        assertEquals("0.850", row[header.indexOf("lfoot_x")])
        assertEquals(listOf("0.100", "-0.020", "0.300"), listOf("lhip_wx", "lhip_wy", "lhip_wz").map { row[header.indexOf(it)] })
        assertEquals("", row[header.indexOf("lsho_wx")]) // no world position: empty
        assertEquals("1.00", row[header.indexOf("lhip_v")]) // each joint's visibility, after everything else
        assertTrue(header.indexOf("lsho_wx") > header.indexOf("rfoot_y"))
        // the face's 3D points, which turn the 3D head, after the body's
        assertTrue(header.indexOf("nose_wx") > header.indexOf("rfoot_wz") && header.indexOf("rmou_wz") < header.indexOf("nose_v"))
    }

    @Test fun framesAreThrottled() {
        val log = PoseLog(minIntervalMs = 250) // the throttle itself, at the old rate
        listOf(0L, 100L, 249L, 250L, 400L, 520L).forEach { log.addFrame(it, "IDLE", pose(), 1f, PlankGrade.NOT_PLANK) }
        assertEquals(listOf("0", "250", "520"), rows(log).map { it.substringBefore(',') })
    }

    @Test fun noPersonStillLogsARow() {
        val log = PoseLog()
        log.addFrame(0, "IDLE", null, 0.75f, PlankGrade.NO_BODY)
        val row = rows(log).single()
        val header = log.render().lines().first { it.startsWith("t_ms,") }
        assertEquals(header.split(',').size, row.split(',').size)
        assertTrue(row.startsWith("0,IDLE,NO_BODY,,0.00,0.00,,0.750,"), row)
    }

    @Test fun eventsAreInterleavedAsComments() {
        val log = PoseLog()
        log.addFrame(0, "IDLE", pose(), 1f, PlankGrade.PERFECT)
        log.addEvent(1500, "STARTED")
        assertTrue("# 1500 STARTED" in log.render())
    }

    @Test fun keepsOnlyTheMostRecentLines() {
        val log = PoseLog(capacity = 3, minIntervalMs = 0)
        (0L..9L).forEach { log.addFrame(it, "IDLE", pose(), 1f, PlankGrade.PERFECT) }
        assertEquals(listOf("7", "8", "9"), rows(log).map { it.substringBefore(',') })
    }

    @Test fun clearStartsOverWithNewMeta() {
        val log = PoseLog()
        log.addFrame(0, "IDLE", pose(), 1f, PlankGrade.PERFECT)
        log.clear("camera=front")
        assertEquals(0, log.size)
        assertTrue("# camera=front" in log.render())
    }
}
