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
                else -> error("spike $spike")
            }
            println("SPIKE $spike\n" + formatScores(f, scores))
        }
    }
}
