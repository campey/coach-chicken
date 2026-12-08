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

    @Test fun rowsCarryTheVerdictAndMetrics() {
        val log = PoseLog()
        log.addFrame(1234, "RUNNING", pose(), 1f, PlankGrade.PERFECT)
        val row = rows(log).single()
        assertTrue(row.startsWith("1234,RUNNING,PERFECT,0.00,0.00,,1.000,L,A,"), row)
        assertTrue("0.250,0.500" in row, row) // left shoulder x,y
    }

    @Test fun filterAndAuraAreLogged() {
        val log = PoseLog()
        log.addFrame(500, "PLANKING", pose(), 1f, PlankGrade.OK, smoothed = 0.83f, aura = 0.4f)
        assertTrue(rows(log).single().startsWith("500,PLANKING,OK,0.83,0.40,,1.000,"), rows(log).single())
    }

    @Test fun targetOffsetIsLogged() {
        val log = PoseLog()
        log.addFrame(500, "PLANKING", pose(), 1f, PlankGrade.OK, targetOffset = 0.42f)
        assertTrue(rows(log).single().startsWith("500,PLANKING,OK,0.00,0.00,0.42,1.000,"), rows(log).single())
    }

    @Test fun theLowestPresenceIsLoggedAfterTheLowestVisibility() {
        val log = PoseLog()
        val p = pose().toMutableList().also { it[23] = Landmark(0.50f, 0.54f, visibility = 0.9f, presence = 0.37f) }
        log.addFrame(0, "PLANKING", p, 1f, PlankGrade.OK)
        val header = log.render().lines().first { it.startsWith("t_ms,") }.split(',')
        val row = rows(log).single().split(',')
        assertEquals("0.37", row[header.indexOf("min_pres")], rows(log).single())
        assertEquals(header.indexOf("min_vis") + 1, header.indexOf("min_pres"))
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
        assertEquals(header.size - 2, header.indexOf("rfoot_v"))
        assertEquals("", row[header.indexOf("hip_h")]) // no gravity read: no hip height
        assertEquals(header.size - 1, header.indexOf("hip_h")) // added last (issue #26), so older readers' columns stay put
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
        assertTrue(row.startsWith("0,IDLE,NO_BODY,0.00,0.00,,0.750,"), row)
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
