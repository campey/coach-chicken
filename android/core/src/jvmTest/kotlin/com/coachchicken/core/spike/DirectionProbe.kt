package com.coachchicken.core.spike
import com.coachchicken.core.*
import com.coachchicken.core.replay.*
import java.io.File
import kotlin.test.Test
/** Spike probe: does the drawn leg point where the held joints point? (issue #16) */
class DirectionProbe {
    @Test fun probe() {
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        var shown = 0
        replayBody(PoseLogFile.fixture("forearm-high-forearm.txt"), rig) { d -> d.heldFix = { held, bad, poseOf ->
            if (shown++ % 80 == 0) {
                val dr = rig.drawnJoints(poseOf(held))
                fun dir(m: Map<HumanJoint, Vec3>, a: HumanJoint, b: HumanJoint) = (m.getValue(b) - m.getValue(a)).normalized()
                for ((a, b) in listOf(HumanJoint.L_HIP to HumanJoint.L_KNEE, HumanJoint.L_KNEE to HumanJoint.L_ANKLE, HumanJoint.L_ANKLE to HumanJoint.L_TOE, HumanJoint.L_SHOULDER to HumanJoint.L_ELBOW)) {
                    val h = dir(held, a, b); val w = dir(dr, a, b)
                    println("PROBE $a-$b angle=%.2f° held=%s drawn=%s".format(Math.toDegrees(kotlin.math.acos((h dot w).coerceIn(-1.0, 1.0))), h, w))
                }
                println("PROBE lens thigh=%.3f shin=%.3f foot=%.3f bad=%s".format((dr.getValue(HumanJoint.L_KNEE) - dr.getValue(HumanJoint.L_HIP)).length, (dr.getValue(HumanJoint.L_ANKLE) - dr.getValue(HumanJoint.L_KNEE)).length, (dr.getValue(HumanJoint.L_TOE) - dr.getValue(HumanJoint.L_ANKLE)).length, bad.filter { "L_" in it.name }))
            }
            held
        } }
    }
}
