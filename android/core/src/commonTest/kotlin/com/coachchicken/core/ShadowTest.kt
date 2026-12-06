package com.coachchicken.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShadowTest {
    private fun apply(m: FloatArray, p: Vec3) = Vec3(
        m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12], m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13], m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14],
    )

    // a plank lying along a diagonal on the floor: forearms at one end (their contacts at their clearances), toes at the other, the ball of the foot 0.02 up
    private val dir = Vec3(0.8, 0.0, 0.6)
    private val side = Vec3(-0.6, 0.0, 0.8)
    private fun at(along: Double, up: Double, across: Double = 0.0) = dir * along + side * across + Vec3(0.0, up, 0.0) + Vec3(1.0, 0.0, 2.0)
    private val plank = mapOf(
        HumanJoint.L_ELBOW to at(0.0, PLANK_ELBOW_HEIGHT, 0.15), HumanJoint.R_ELBOW to at(0.0, PLANK_ELBOW_HEIGHT, -0.15),
        HumanJoint.L_WRIST to at(0.28, PLANK_WRIST_HEIGHT, 0.12), HumanJoint.R_WRIST to at(0.28, PLANK_WRIST_HEIGHT, -0.12),
        HumanJoint.CHEST to at(-0.05, 0.35), HumanJoint.HIPS to at(-0.6, 0.32), HumanJoint.HEAD to at(0.15, 0.38),
        HumanJoint.L_TOE to at(-1.5, 0.02, 0.1), HumanJoint.R_TOE to at(-1.5, 0.02, -0.1),
    )

    @Test fun theShadowLiesOnTheFloorUnderAPlankFromForearmsToToes() {
        val m = shadowMatrix(plank, floorHeight = 0.02)
        val centre = apply(m, Vec3.ZERO)
        assertEquals(0.005, centre.y, 1e-9) // on the floor (the ball of the foot is 0.02 above it), just over it
        // the square's long ends land past the fists and past the toes, along the body
        val ends = listOf(apply(m, Vec3(0.5, 0.0, 0.0)), apply(m, Vec3(-0.5, 0.0, 0.0)))
        val alongEnds = ends.map { (it - Vec3(1.0, 0.0, 2.0)) dot dir }.sorted()
        assertEquals(-1.5 - SHADOW_MARGIN, alongEnds[0], 1e-6)
        assertEquals(0.28 + SHADOW_MARGIN, alongEnds[1], 1e-6)
        // and it is wide enough for both elbows, its side edges square to the body
        val sides = listOf(apply(m, Vec3(0.0, 0.0, 0.5)), apply(m, Vec3(0.0, 0.0, -0.5)))
        assertTrue(sides.all { abs((it - centre) dot dir) < 1e-6 })
        assertEquals(0.3 + 2 * SHADOW_MARGIN, (sides[0] - sides[1]).length, 1e-6)
    }

    @Test fun standingItIsASmallPoolAtTheFeet() {
        val stand = mapOf(HumanJoint.HIPS to Vec3(0.0, 0.9, 0.0), HumanJoint.HEAD to Vec3(0.0, 1.6, 0.0), HumanJoint.L_TOE to Vec3(0.1, 0.02, 0.1), HumanJoint.R_TOE to Vec3(-0.1, 0.02, 0.1))
        val m = shadowMatrix(stand, floorHeight = 0.02)
        assertEquals(0.005, apply(m, Vec3.ZERO).y, 1e-9)
        assertTrue((apply(m, Vec3(0.5, 0.0, 0.0)) - apply(m, Vec3(-0.5, 0.0, 0.0))).length < 0.2 + 2 * SHADOW_MARGIN + 1e-6)
    }

    @Test fun theRigSetsTheShadowWithItsBones() {
        val rig = CharacterRig(listOf(RigBone("Root", null, Quat.IDENTITY)), HumanJoint.entries.associateWith { Vec3(0.0, if (it == HumanJoint.L_TOE) 0.02 else 1.0, 0.0) }, BoneMap(emptyMap()))
        assertEquals(listOf("Root", SHADOW_NODE, WORLD_NODE), rig.nodeNames)
        assertEquals(0.02, rig.floorHeight, 1e-12)
        assertTrue(SHADOW_NODE in rig.matrices(CharacterPose(Vec3.ZERO, emptyMap(), plank)))
    }
}
