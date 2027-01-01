package com.coachchicken.core.replay

import com.coachchicken.core.BoneMap
import com.coachchicken.core.CharacterRig
import com.coachchicken.core.fitPlankLimbs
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
        val fit = System.getenv("FIT") != "0" // FIT=0: as the rules drew it, to compare
        for (f in files) println(formatScores(f.name, replayBody(PoseLogFile.parse(f.name, f.readText()), rig) { it.fitLimbs = fit }))
    }

    @Test fun scoresTheFixtures() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val forearm = replayBody(PoseLogFile.fixture("forearm.txt"), rig)
        val fhf = replayBody(PoseLogFile.fixture("forearm-high-forearm.txt"), rig)
        println("BODY REPLAY of the fixtures\n" + formatScores("forearm.txt", forearm) + "\n" + formatScores("forearm-high-forearm.txt", fhf))
        val f = forearm.getValue("forearm")
        assertEquals(0.0, f.unposed, "every planking frame of the whole-body forearm plank poses")
        assertTrue(f.floatingCm.n > 300, "frames measured: ${f.floatingCm.n}")
        assertTrue(f.rollDeg!!.n > 300, "feet measured: ${f.rollDeg!!.n} (a roll on no feet would read 0)")
        assertTrue(f.rollDeg!!.median < 3.0, "the heels turn the feet (25 Dec: 27 and 51 degrees before, 0 after): ${f.rollDeg}")
        assertTrue("high" in fhf, "the high plank in the middle of the 26 Dec log is scored on its own")
    }

    @Test fun seatsThePlankAsTheAppDoes() {
        // the app seats the plank on any OK or PERFECT frame that isn't free posing (PoseScene), READY ones before the plank included
        fun f(phase: String, grade: String) = LogFrame(0, phase, grade, null, 1.333f, emptyList(), null)
        assertTrue(drivesAsPlanking(f("READY", "PERFECT")))
        assertTrue(drivesAsPlanking(f("PLANKING", "OK")))
        assertTrue(!drivesAsPlanking(f("PLANKING", "WARN")))
        assertTrue(!drivesAsPlanking(f("POSING", "PERFECT")))
    }

    @Test fun rollCountsTheHeelsTheDriverUses() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        // heavy trusts a heel down to 0.1 visibility (unreliableVisibilityFor), not lite's 0.5: 412 feet of the 502 planking rows
        // measured at 0.1 against 201 at 0.5 (1 Jan 2027). A heel whose ankle or toe is out of the picture isn't trusted at either.
        val s = replayBody(PoseLogFile.fixture("forearm-high-forearm.txt"), rig).getValue("all")
        assertTrue(s.rollDeg!!.n > 350, "feet measured: ${s.rollDeg!!.n}")
    }

    @Test fun anUnmeasuredRollShowsNotAScore() {
        val empty = Summary.of(emptyList(), ROLL_OVER_DEG)
        val table = formatScores("x", mapOf("forearm" to BodyScores(10, 0.0, empty, empty, empty, empty)))
        assertTrue("n/a" in table && "n=0" in table, table)
    }

    @Test fun theFitBeatsTheRules() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        // the rules' legs floated 6.2 / 22.4 cm (median / 90th percentile) here with the feet at the picture's edge (1 Jan 2027)
        val s = replayBody(PoseLogFile.fixture("forearm-high-forearm.txt"), rig).getValue("forearm")
        assertTrue(s.floatingCm.median < 1.0 && s.floatingCm.p90 < 2.0, "floating ${s.floatingCm}")
        assertTrue(s.rollDeg!!.median < 2.0, "foot roll ${s.rollDeg}")
    }

    @Test fun timesTheFit() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val log = PoseLogFile.fixture("forearm-high-forearm.txt")
        fun ms(fit: Boolean): Double { repeat(2) { replayBody(log, rig) { it.fitLimbs = fit } }; val t = System.nanoTime(); replayBody(log, rig) { it.fitLimbs = fit }; return (System.nanoTime() - t) / 1e6 / log.frames.size }
        val off = ms(false); val on = ms(true)
        println("FIT TIME %.2f ms a frame with the fit, %.2f without (+%.2f)".format(on, off, on - off))
    }

    @Test fun aV3LogScoresWithoutRoll() {
        val rig = rig ?: return println("SKIPPED: no CHARACTER_RIG")
        val s = replayBody(PoseLogFile.parse("v3", withoutHeels(fixtureText("forearm.txt"))), rig).getValue("forearm")
        assertNull(s.rollDeg, "no heels, no foot roll")
        assertTrue(s.floatingCm.n > 300)
    }

    /**
     * The body as measured on the fixtures with the limb fit (1 Jan 2027, [fitPlankLimbs]; the rules before it floated 0.8 / 1.9,
     * 6.2 / 22.4 and 13.5 / 19.1 cm here), the assets' rig at the commit CI pins; median / 90th percentile.
     * It may only get better: each value's limit is this plus 10%, or plus [MARGIN] where that is larger. Only plank types with 50
     * frames or more (the untyped and knee frames of these logs are too few to hold steady). When the body gets better, lower these.
     */
    private val baseline = mapOf(
        ("forearm.txt" to "forearm") to mapOf("unposed" to 0.0, "floating" to 0.2, "floating90" to 0.3, "roll" to 0.0, "roll90" to 1.0,
            "gap" to 0.4, "gap90" to 0.6, "jitter" to 0.2),
        ("forearm-high-forearm.txt" to "forearm") to mapOf("unposed" to 0.0, "floating" to 0.4, "floating90" to 0.6, "roll" to 1.0,
            "roll90" to 2.0, "gap" to 0.5, "gap90" to 1.1, "jitter" to 0.4),
        ("forearm-high-forearm.txt" to "high") to mapOf("unposed" to 0.0, "floating" to 0.2, "floating90" to 0.5, "roll" to 0.0,
            "roll90" to 1.0, "gap" to 0.3, "gap90" to 0.7, "jitter" to 0.6),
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
