package com.coachchicken.core.replay

import com.coachchicken.core.BoneMap
import com.coachchicken.core.CharacterRig
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Replays pose logs through the app's 3D path ([replayBody]) and reports how the drawn body goes wrong (issue #16). Needs the real
 * rig (CHARACTER_RIG=<aura-farm-assets>/built/stylized-skeleton/rig.txt; CI fetches it); without it the rig tests skip.
 * Over a folder of your own logs: REPLAY_LOGS=<folder> CHARACTER_RIG=... gradle :core:jvmTest --tests '*BodyReplayTest*' -i
 */
class BodyReplayTest {
    private val rig: CharacterRig? = System.getenv("CHARACTER_RIG")?.takeIf { it.isNotBlank() }?.let { CharacterRig.parse(File(it).readText(), BoneMap.CC_BASE) }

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

    /**
     * The body as measured on the fixtures when this check was added (1 Jan 2027, the 0.9.3-34.1 driver; median / 90th percentile).
     * It may only get better: each value's limit is this plus 10%, or plus [MARGIN] where that is larger. Only plank types with 50
     * frames or more (the untyped and knee frames of these logs are too few to hold steady). When the body gets better, lower these.
     */
    private val baseline = mapOf(
        ("forearm.txt" to "forearm") to mapOf("unposed" to 0.0, "floating" to 1.3, "floating90" to 2.8, "roll" to 0.0, "roll90" to 0.0,
            "gap" to 2.1, "gap90" to 3.9, "jitter" to 0.2),
        ("forearm-high-forearm.txt" to "forearm") to mapOf("unposed" to 0.0, "floating" to 5.8, "floating90" to 20.8, "roll" to 0.0,
            "roll90" to 0.0, "gap" to 2.7, "gap90" to 6.3, "jitter" to 0.4),
        ("forearm-high-forearm.txt" to "high") to mapOf("unposed" to 0.0, "floating" to 13.5, "floating90" to 19.1, "roll" to 0.0,
            "roll90" to 0.0, "gap" to 1.7, "gap90" to 5.1, "jitter" to 1.4),
    )
    /** The least room each metric gets over its baseline: floating and contact gap cm, foot roll degrees, unposed a share, jitter cm. */
    private val MARGIN = mapOf("unposed" to 0.01, "floating" to 1.0, "roll" to 2.0, "gap" to 1.0, "jitter" to 0.2)

    @Test fun holdsTheLimits() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val scores = baseline.keys.map { it.first }.distinct().associateWith { replayBody(PoseLogFile.fixture(it), rig) }
        val worse = ArrayList<String>()
        for ((key, base) in baseline) {
            val (file, type) = key
            val s = scores.getValue(file)[type]
            if (s == null) { worse += "$file $type: no frames of this type any more"; continue }
            val now = mapOf("unposed" to s.unposed, "floating" to s.floatingCm.median, "floating90" to s.floatingCm.p90,
                "roll" to (s.rollDeg?.median ?: 0.0), "roll90" to (s.rollDeg?.p90 ?: 0.0), "gap" to s.contactGapCm.median,
                "gap90" to s.contactGapCm.p90, "jitter" to s.jitterCm.median)
            for ((metric, b) in base) {
                val limit = b + maxOf(b * 0.1, MARGIN.getValue(metric.removeSuffix("90")))
                val v = now.getValue(metric)
                if (v > limit) worse += "$file $type $metric: %.2f, over its limit %.2f (baseline %.2f)".format(v, limit, b)
            }
        }
        if (worse.isNotEmpty()) fail("the body got worse on the fixture logs (if it got better instead, lower the baseline):\n" + worse.joinToString("\n"))
    }
}
