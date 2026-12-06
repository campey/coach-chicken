package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

// Built like the first 3D log (4 Dec, front camera, phone low by the head): the detector's forearm plank comes out tilted in the
// picture by perspective (about 18 degrees), and the feet, past the picture's edge, are guesses.
class PlankGroundTest {
    private fun j(x: Double, y: Double, z: Double) = Vec3(x, y, z)
    // a true forearm plank, floor at y = 0, head towards +x, the character's left at -z
    private val truth = mapOf(
        HumanJoint.L_SHOULDER to j(0.60, 0.34, -0.18), HumanJoint.R_SHOULDER to j(0.60, 0.34, 0.18),
        HumanJoint.L_ELBOW to j(0.62, 0.04, -0.15), HumanJoint.R_ELBOW to j(0.62, 0.04, 0.15),
        HumanJoint.L_WRIST to j(0.88, 0.04, -0.12), HumanJoint.R_WRIST to j(0.88, 0.04, 0.12),
        HumanJoint.L_HIP to j(0.0, 0.28, -0.10), HumanJoint.R_HIP to j(0.0, 0.28, 0.10),
        HumanJoint.L_KNEE to j(-0.45, 0.17, -0.10), HumanJoint.R_KNEE to j(-0.45, 0.17, 0.10),
        HumanJoint.L_ANKLE to j(-0.88, 0.10, -0.10), HumanJoint.R_ANKLE to j(-0.88, 0.10, 0.10),
        HumanJoint.L_TOE to j(-0.92, 0.02, -0.10), HumanJoint.R_TOE to j(-0.92, 0.02, 0.10),
    ).let { m -> m + mapOf(
        HumanJoint.HIPS to Vec3.midpoint(m.getValue(HumanJoint.L_HIP), m.getValue(HumanJoint.R_HIP)),
        HumanJoint.CHEST to Vec3.midpoint(m.getValue(HumanJoint.L_SHOULDER), m.getValue(HumanJoint.R_SHOULDER)),
        HumanJoint.HEAD to j(0.78, 0.40, 0.0),
    ) }

    private val rest = mapOf( // a rig standing on y = 0, legs 0.4 + 0.4, torso 0.49, ankle 0.09 above the ball of the foot
        HumanJoint.HIPS to j(0.0, 0.9, 0.0), HumanJoint.CHEST to j(0.0, 1.39, 0.0), HumanJoint.HEAD to j(0.17, 1.58, 0.0),
        HumanJoint.L_SHOULDER to j(0.0, 1.39, -0.18), HumanJoint.R_SHOULDER to j(0.0, 1.39, 0.18),
        HumanJoint.L_ELBOW to j(0.0, 1.34, -0.45), HumanJoint.R_ELBOW to j(0.0, 1.34, 0.45),
        HumanJoint.L_WRIST to j(0.08, 1.34, -0.73), HumanJoint.R_WRIST to j(0.08, 1.34, 0.73),
        HumanJoint.L_HIP to j(0.05, 0.90, -0.10), HumanJoint.R_HIP to j(0.05, 0.90, 0.10),
        HumanJoint.L_KNEE to j(0.10, 0.50, -0.17), HumanJoint.R_KNEE to j(0.10, 0.50, 0.17),
        HumanJoint.L_ANKLE to j(0.06, 0.11, -0.20), HumanJoint.R_ANKLE to j(0.06, 0.11, 0.20),
        HumanJoint.L_TOE to j(0.19, 0.02, -0.26), HumanJoint.R_TOE to j(0.19, 0.02, 0.26),
    )

    private val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 18 * PI / 180)
    private fun seen(feetGarbage: Boolean) = truth.mapValues { (k, v) ->
        val t = tilt.rotate(v)
        if (feetGarbage && (k == HumanJoint.L_ANKLE || k == HumanJoint.R_ANKLE || k == HumanJoint.L_TOE || k == HumanJoint.R_TOE)) t + j(0.1, 0.35, 0.05) else t
    }
    private val cutOff = setOf(HumanJoint.L_ANKLE, HumanJoint.R_ANKLE, HumanJoint.L_TOE, HumanJoint.R_TOE)

    private fun height(m: Map<HumanJoint, Vec3>, k: HumanJoint) = m.getValue(k).y

    @Test fun elbowsAndToesShareTheFloorAndTheFeetAreRebuiltAlongTheLegs() {
        val (g, _) = groundPlank(seen(feetGarbage = true), cutOff, rest)!!
        val elbows = (height(g, HumanJoint.L_ELBOW) + height(g, HumanJoint.R_ELBOW)) / 2
        val toes = (height(g, HumanJoint.L_TOE) + height(g, HumanJoint.R_TOE)) / 2
        // the ball of each foot on the floor the elbows rest on (an elbow's centre is a forearm's thickness above it)
        assertTrue(abs(toes - (elbows - PLANK_ELBOW_HEIGHT * scaleOf(g))) < 0.03, "toes $toes, elbows $elbows")
        assertTrue(abs(height(g, HumanJoint.L_ELBOW) - height(g, HumanJoint.R_ELBOW)) < 0.01, "both elbows down")
        assertTrue(abs(height(g, HumanJoint.L_WRIST) - height(g, HumanJoint.L_ELBOW)) < 0.01, "forearms flat")
        assertTrue(height(g, HumanJoint.HIPS) - elbows > 0.1, "hips up, as in a plank: ${height(g, HumanJoint.HIPS) - elbows}")
        // rebuilt feet carry on from the legs: the ankle lies along the thigh's line, a shin's length past the knee
        val thigh = (g.getValue(HumanJoint.L_KNEE) - g.getValue(HumanJoint.L_HIP)).normalized()
        val shin = (g.getValue(HumanJoint.L_ANKLE) - g.getValue(HumanJoint.L_KNEE)).normalized()
        assertTrue(thigh.dot(shin) > 0.99, "straight leg")
        // and the body is the right way up: the head above the floor, levelled to +Y
        assertTrue(height(g, HumanJoint.HEAD) > elbows)
    }

    @Test fun feetInThePictureAreKept() {
        val (g, _) = groundPlank(seen(feetGarbage = false), emptySet(), rest)!!
        val elbows = (height(g, HumanJoint.L_ELBOW) + height(g, HumanJoint.R_ELBOW)) / 2
        val toe = height(g, HumanJoint.L_TOE)
        assertTrue(abs(toe - (elbows - PLANK_ELBOW_HEIGHT * scaleOf(g))) < 0.04, "seen toes on the floor: $toe vs $elbows")
        // the seen ankle is where the detector put it relative to the knee (only turned with everything else)
        val before = seen(false); val k = HumanJoint.L_ANKLE
        assertTrue(abs((g.getValue(k) - g.getValue(HumanJoint.L_KNEE)).length - (before.getValue(k) - before.getValue(HumanJoint.L_KNEE)).length) < 1e-9)
    }

    @Test fun theCharactersOwnElbowsAndToesMeetTheFloorWhateverItsProportions() {
        // the floor is found on the person, but the character's limbs differ (here longer legs and shorter forearms): posed with the
        // person's angles its toes would sink and its elbows lift. Seating tips it about the shoulder line until they meet.
        val (g, _) = groundPlank(seen(feetGarbage = true), cutOff, rest)!!
        val stretch = mapOf(HumanBone.L_THIGH to 1.3, HumanBone.R_THIGH to 1.3, HumanBone.L_CALF to 1.2, HumanBone.R_CALF to 1.2)
        fun gap(m: Map<HumanJoint, Vec3>): Double {
            val p = posedJoints(rest, retarget(rest, m), stretch)
            val elbows = minOf(p.getValue(HumanJoint.L_ELBOW).y, p.getValue(HumanJoint.R_ELBOW).y) - PLANK_ELBOW_HEIGHT
            val toes = minOf(p.getValue(HumanJoint.L_TOE).y, p.getValue(HumanJoint.R_TOE).y) - rest.getValue(HumanJoint.L_TOE).y // its floor
            return elbows - toes
        }
        assertTrue(abs(gap(g)) > 0.05, "unseated, the character's contacts disagree: ${gap(g)}")
        val (seated, tip) = seatPlank(rest, g, stretch)
        assertTrue(abs(gap(seated)) < 0.005, "seated: ${gap(seated)}")
        for ((e, w) in listOf(HumanJoint.L_ELBOW to HumanJoint.L_WRIST, HumanJoint.R_ELBOW to HumanJoint.R_WRIST))
            assertTrue(abs(seated.getValue(w).y - seated.getValue(e).y - (PLANK_WRIST_HEIGHT - PLANK_ELBOW_HEIGHT)) < 1e-9, "the forearm on the floor, the wrist propped by the fist")
        assertTrue(tip.angleTo(Quat.IDENTITY) < 30 * PI / 180, "a small tip, not a somersault")
        // nothing to fix: no turn
        val (same, none) = seatPlank(rest, g.mapValues { it.value }, emptyMap())
        assertTrue(abs(gap(same)) < 0.005 || none.angleTo(Quat.IDENTITY) < 30 * PI / 180)
    }

    private fun scaleOf(m: Map<HumanJoint, Vec3>) =
        (m.getValue(HumanJoint.CHEST) - m.getValue(HumanJoint.HIPS)).length / (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).length
}
