package com.coachchicken.core.spike

import com.coachchicken.core.*
import com.coachchicken.core.replay.*
import java.io.File
import kotlin.test.Test

/** Spikes (issue #16) scored by the replay against today's driver on both fixtures. SPIKE=legs|body|smooth. */
class SpikeScores {
    @Test fun score() {
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val spike = System.getenv("SPIKE") ?: return
        for (f in listOf("forearm.txt", "forearm-high-forearm.txt")) {
            val log = PoseLogFile.fixture(f)
            println("SPIKE baseline\n" + formatScores(f, replayBody(log, rig)))
            val scores = when (spike) {
                "legs" -> { val fit = LegFit(rig, wFloor = System.getenv("W_FLOOR")?.toDouble() ?: 20.0, wTime = System.getenv("W_TIME")?.toDouble() ?: 0.5); replayBody(log, rig) { it.heldFix = fit::fix }.also {
                    val dv = fit.deviation.sorted(); println("SPIKE seen-leg deviation ° n=${dv.size} median=%.1f p90=%.1f".format(dv[dv.size / 2], dv[dv.size * 9 / 10])) } }
                "body" -> { val fit = BodyFit(rig, wFloor = System.getenv("W_FLOOR")?.toDouble() ?: 5.0, wTime = System.getenv("W_TIME")?.toDouble() ?: 0.5); replayBody(log, rig) { it.heldFix = fit::fix }.also {
                    val dv = fit.deviation.sorted(); println("SPIKE seen-limb deviation ° n=${dv.size} median=%.1f p90=%.1f".format(dv[dv.size / 2], dv[dv.size * 9 / 10])) } }
                "time" -> { val log2 = log; repeat(2) { replayBody(log2, rig) } // warm up
                    val t0 = System.nanoTime(); replayBody(log2, rig); val t1 = System.nanoTime()
                    val fit = BodyFit(rig, wFloor = 20.0); var n = 0
                    val t2 = System.nanoTime(); replayBody(log2, rig) { it.heldFix = { h, b, p -> n++; fit.fix(h, b, p) } }; val t3 = System.nanoTime()
                    println("SPIKE time $f: today %.1f ms/frame, body fit +%.2f ms per fitted frame (%d fitted)".format((t1 - t0) / 1e6 / log2.frames.size, ((t3 - t2) - (t1 - t0)) / 1e6 / n, n))
                    replayBody(log2, rig) }
                "smooth" -> replayBody(smoothPaths(log, System.getenv("WINDOW")?.toDouble() ?: 0.5, System.getenv("DEGREE")?.toInt() ?: 1), rig)
                "smooth+body" -> { val fit = BodyFit(rig, wFloor = System.getenv("W_FLOOR")?.toDouble() ?: 20.0)
                    replayBody(smoothPaths(log, System.getenv("WINDOW")?.toDouble() ?: 0.5, System.getenv("DEGREE")?.toInt() ?: 1), rig) { it.heldFix = fit::fix } }
                else -> error("spike $spike")
            }
            println("SPIKE $spike\n" + formatScores(f, scores))
        }
    }
}
