package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoneStretchTest {
    private fun near(a: Vec3, b: Vec3, tol: Double = 1e-6) = assertTrue((a - b).length < tol, "$a != $b")

    // an arm as the CC rig has it: each bone points along its own +Y, the next joint at its end, a twist bone at its start
    private val arm = listOf(
        RigBone("Root", null, Quat.IDENTITY),
        RigBone("Upper", "Root", Quat.axisAngle(Vec3(0.0, 0.0, 1.0), -PI / 2), Vec3(0.2, 1.4, 0.0)), // pointing along +X
        RigBone("UpperTwist", "Upper", Quat.IDENTITY, Vec3.ZERO),
        RigBone("Fore", "Upper", Quat.IDENTITY, Vec3(0.0, 0.27, 0.0)),
        RigBone("Hand", "Fore", Quat.IDENTITY, Vec3(0.0, 0.30, 0.0)),
    )

    private fun world(m: Map<String, FloatArray>, name: String): DoubleArray {
        var b = arm.first { it.name == name }
        var w = m.getValue(b.name).map { it.toDouble() }.toDoubleArray()
        while (b.parent != null) { b = arm.first { it.name == b.parent }; w = mat4Mul(m.getValue(b.name).map { it.toDouble() }.toDoubleArray(), w) }
        return w
    }
    private fun origin(w: DoubleArray) = Vec3(w[12], w[13], w[14])
    private fun column(w: DoubleArray, c: Int) = Vec3(w[4 * c], w[4 * c + 1], w[4 * c + 2])

    @Test fun aStretchedUpperArmPutsTheElbowFurtherOutAndLeavesTheForearmAlone() {
        val bent = mapOf("Fore" to Quat.axisAngle(Vec3(0.0, 0.0, 1.0), PI / 2)) // a right-angled elbow
        val locals = arm.associate { it.name to (bent[it.name] ?: it.bindLocal) }
        val m = nodeMatrices(arm, locals, mapOf("Upper" to 1.3), Vec3.ZERO)
        val shoulder = origin(world(m, "Upper")); val elbow = origin(world(m, "Fore")); val wrist = origin(world(m, "Hand"))
        assertEquals(0.27 * 1.3, (elbow - shoulder).length, 1e-6) // the humerus is 30% longer
        assertEquals(0.30, (wrist - elbow).length, 1e-6) // the forearm keeps its length, bent or not
        val f = world(m, "Fore") // and isn't skewed: its axes stay at right angles and unit length
        for (c in 0..2) assertEquals(1.0, column(f, c).length, 1e-6)
        assertEquals(0.0, column(f, 0).dot(column(f, 1)), 1e-6)
        // the twist bone, which carries the humerus's mesh, stretches with it: its long axis is 1.3, its others 1
        val t = world(m, "UpperTwist")
        assertEquals(1.3, column(t, 1).length, 1e-6); assertEquals(1.0, column(t, 0).length, 1e-6)
    }

    @Test fun withNoStretchItIsThePlainTransformAndTheRootMoves() {
        val locals = arm.associate { it.name to it.bindLocal }
        val m = nodeMatrices(arm, locals, emptyMap(), Vec3(0.0, -0.5, 0.0))
        near(Vec3(0.2 + 0.27 + 0.30, 1.4 - 0.5, 0.0), origin(world(m, "Hand")))
        val plain = trsColumnMajor(Vec3(0.0, 0.27, 0.0), Quat.IDENTITY, Vec3(1.0, 1.0, 1.0))
        assertTrue(m.getValue("Fore").zip(plain).all { (a, b) -> abs(a - b) < 1e-6 })
    }

    private val rest = mapOf( // the rig: upper arm 0.27, forearm 0.30, thigh 0.40, shin 0.40, torso 0.50
        HumanJoint.HIPS to Vec3(0.0, 1.0, 0.0), HumanJoint.CHEST to Vec3(0.0, 1.5, 0.0), HumanJoint.HEAD to Vec3(0.0, 1.7, 0.0),
        HumanJoint.L_SHOULDER to Vec3(0.2, 1.5, 0.0), HumanJoint.L_ELBOW to Vec3(0.47, 1.5, 0.0), HumanJoint.L_WRIST to Vec3(0.77, 1.5, 0.0),
        HumanJoint.R_SHOULDER to Vec3(-0.2, 1.5, 0.0), HumanJoint.R_ELBOW to Vec3(-0.47, 1.5, 0.0), HumanJoint.R_WRIST to Vec3(-0.77, 1.5, 0.0),
        HumanJoint.L_HIP to Vec3(0.1, 1.0, 0.0), HumanJoint.L_KNEE to Vec3(0.1, 0.6, 0.0), HumanJoint.L_ANKLE to Vec3(0.1, 0.2, 0.0), HumanJoint.L_TOE to Vec3(0.1, 0.1, 0.1),
        HumanJoint.R_HIP to Vec3(-0.1, 1.0, 0.0), HumanJoint.R_KNEE to Vec3(-0.1, 0.6, 0.0), HumanJoint.R_ANKLE to Vec3(-0.1, 0.2, 0.0), HumanJoint.R_TOE to Vec3(-0.1, 0.1, 0.1),
    )

    /** A player whose upper arms are [upper] x the rig's (against the torso), seen with some limbs foreshortened now and then. */
    private fun player(upper: Double, k: Int): Map<HumanJoint, Vec3> {
        val shorten = if (k % 3 == 0) 0.7 else 1.0 // a limb pointing at the camera looks shorter, never longer
        return rest.toMutableMap().also {
            it[HumanJoint.L_ELBOW] = Vec3(0.2 + 0.27 * upper * shorten, 1.5, 0.0)
            it[HumanJoint.L_WRIST] = it.getValue(HumanJoint.L_ELBOW) + Vec3(0.30, 0.0, 0.0)
            it[HumanJoint.R_ELBOW] = Vec3(-0.2 - 0.27 * upper, 1.5, 0.0)
            it[HumanJoint.R_WRIST] = it.getValue(HumanJoint.R_ELBOW) + Vec3(-0.30, 0.0, 0.0)
        }
    }

    @Test fun theStretchFitsThePlayersProportionsAndIgnoresForeshortening() {
        val p = BoneProportions()
        assertTrue(p.stretch(rest).isEmpty(), "nothing learned yet: no stretch")
        repeat(60) { p.observe(player(1.3, it)) }
        val s = p.stretch(rest)
        assertEquals(1.3, s.getValue(HumanBone.L_UPPER_ARM), 0.02)
        assertEquals(1.3, s.getValue(HumanBone.R_UPPER_ARM), 0.02)
        assertEquals(1.0, s.getValue(HumanBone.L_FOREARM), 0.02)
        assertEquals(1.0, s.getValue(HumanBone.L_THIGH), 0.02)
    }

    @Test fun aWildPlayerIsKeptWithinBounds() {
        val p = BoneProportions()
        repeat(60) { p.observe(player(3.0, 1)) }
        assertEquals(BoneProportions.MAX, p.stretch(rest).getValue(HumanBone.L_UPPER_ARM), 1e-9)
    }

    @Test fun anAverageAdultLengthensAShortHumerus() {
        // this test rig: upper arm 0.27, forearm 0.30, torso 0.50, the Stylized Skeleton's proportions near enough
        val s = BoneProportions.averageAdult(rest)
        assertEquals(0.66 / (0.27 / 0.5), s.getValue(HumanBone.L_UPPER_ARM), 1e-9) // about +22%
        assertEquals(0.52 / (0.30 / 0.5), s.getValue(HumanBone.L_FOREARM), 1e-9) // about -13%
        val upper = 0.27 * s.getValue(HumanBone.L_UPPER_ARM); val fore = 0.30 * s.getValue(HumanBone.L_FOREARM)
        assertEquals(0.66 / 0.52, upper / fore, 1e-9) // a humerus about 1.27x the forearm, as an adult's
    }

    @Test fun posedJointsAndGroundingUseTheStretchedLengths() {
        val stretch = mapOf(HumanBone.L_CALF to 1.25, HumanBone.R_CALF to 1.25)
        val posed = posedJoints(rest, emptyMap(), stretch)
        assertEquals(0.40 * 1.25, (posed.getValue(HumanJoint.L_ANKLE) - posed.getValue(HumanJoint.L_KNEE)).length, 1e-9)
        // standing on longer shins: the body is lifted, not sunk into the floor
        assertEquals(0.40 * 0.25, groundOffset(rest, emptyMap(), Vec3(0.0, 1.0, 0.0), stretch).y, 1e-9)
    }
}
