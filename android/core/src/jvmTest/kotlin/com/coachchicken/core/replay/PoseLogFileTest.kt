package com.coachchicken.core.replay

import com.coachchicken.core.PoseIdx
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PoseLogFileTest {
    @Test fun readsTheForearmLog() {
        val log = PoseLogFile.fixture("forearm.txt")
        assertEquals("heavy", log.detector)
        assertTrue(log.front)
        val planking = log.frames.filter { it.phase == "PLANKING" }
        assertTrue(planking.size >= 400, "planking frames: ${planking.size}")
        val first = planking.first()
        assertNotNull(first.landmarks[PoseIdx.L_HEEL].world)
        assertEquals("forearm", first.type)
        // the first VIEW line is at 17251 ms, after the plank starts (16933): no screen-up before it, as in the app
        assertNull(first.screenUp)
        assertNotNull(planking.first { it.tMs >= 17251 }.screenUp)
    }

    @Test fun readsAllThirtyThreePoints() {
        val log = PoseLogFile.fixture("forearm-high-forearm.txt")
        assertTrue(log.frames.isNotEmpty())
        log.frames.forEach { assertEquals(PoseIdx.COUNT, it.landmarks.size) }
        assertTrue(log.frames.any { it.type == "high" }, "the high plank in the middle")
    }

    @Test fun aV3LogHasNoHeels() {
        val log = PoseLogFile.parse("v3", withoutHeels(fixtureText("forearm.txt")))
        val f = log.frames.first { it.phase == "PLANKING" }
        assertNull(f.landmarks[PoseIdx.L_HEEL].world)
        assertNotNull(f.landmarks[PoseIdx.L_ANKLE].world)
    }
}

internal fun fixtureText(file: String): String = PoseLogFile::class.java.getResource("/replay/$file")!!.readText()

/** [text], a v4 pose log, as a v3 one would have it: without the heels' columns. */
internal fun withoutHeels(text: String): String {
    val lines = text.lines()
    val header = lines.first { it.startsWith("t_ms,") }.split(',')
    val keep = header.indices.filter { !header[it].startsWith("lheel_") && !header[it].startsWith("rheel_") }
    return lines.joinToString("\n") { line ->
        if (line.startsWith("t_ms,") || (line.isNotEmpty() && line[0].isDigit() && line.split(',').size == header.size)) {
            val cells = line.split(','); keep.joinToString(",") { cells[it] }
        } else line
    }
}
