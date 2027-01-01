package com.coachchicken.core.replay

import com.coachchicken.core.BoneMap
import com.coachchicken.core.CharacterRig
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Replays pose logs through the app's 3D path ([replayBody]) and reports how the drawn body goes wrong (issue #16). Needs the real
 * rig (CHARACTER_RIG=<aura-farm-assets>/built/stylized-skeleton/rig.txt; CI fetches it); without it the rig tests skip.
 * Over a folder of your own logs: REPLAY_LOGS=<folder> CHARACTER_RIG=... gradle :core:jvmTest --tests '*BodyReplayTest*' -i
 */
class BodyReplayTest {
    private val rig: CharacterRig? = System.getenv("CHARACTER_RIG")?.let { CharacterRig.parse(File(it).readText(), BoneMap.CC_BASE) }

    @Test fun reportsAFolder() {
        val dir = System.getenv("REPLAY_LOGS")?.let(::File) ?: return
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }!!.sortedBy { it.name }
        println("BODY REPLAY of ${files.size} logs in $dir")
        for (f in files) println(formatScores(f.name, replayBody(PoseLogFile.parse(f.name, f.readText()), rig)))
    }

    @Test fun scoresTheFixtures() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val forearm = replayBody(PoseLogFile.fixture("forearm.txt"), rig)
        val fhf = replayBody(PoseLogFile.fixture("forearm-high-forearm.txt"), rig)
        println("BODY REPLAY of the fixtures\n" + formatScores("forearm.txt", forearm) + "\n" + formatScores("forearm-high-forearm.txt", fhf))
        val f = forearm.getValue("forearm")
        assertEquals(0.0, f.unposed, "every planking frame of the whole-body forearm plank poses")
        assertTrue(f.floatingCm.n > 300, "frames measured: ${f.floatingCm.n}")
        assertTrue(f.rollDeg!!.median < 3.0, "the heels turn the feet (25 Dec: 27 and 51 degrees before, 0 after): ${f.rollDeg}")
        assertTrue("high" in fhf, "the high plank in the middle of the 26 Dec log is scored on its own")
    }

    @Test fun aV3LogScoresWithoutRoll() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val s = replayBody(PoseLogFile.parse("v3", withoutHeels(fixtureText("forearm.txt"))), rig).getValue("forearm")
        assertNull(s.rollDeg, "no heels, no foot roll")
        assertTrue(s.floatingCm.n > 300)
    }
}
