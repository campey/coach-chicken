package com.coachchicken.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RigTest {
    private fun near(a: Vec3, b: Vec3, tol: Double = 1e-6) = assertTrue((a - b).length < tol, "$a != $b")
    private fun near(a: Quat, b: Quat, tol: Double = 1e-6) = assertTrue(a.angleTo(b) < tol, "$a != $b (${a.angleTo(b)} rad apart)")

    // A rest pose like a CC/AccuRig T-pose (model space: Y up, X to the character's left, Z forward), in metres.
    private val rest = mapOf(
        HumanJoint.HIPS to Vec3(0.0, 1.0, 0.0), HumanJoint.CHEST to Vec3(0.0, 1.45, 0.0), HumanJoint.HEAD to Vec3(0.0, 1.62, 0.02),
        HumanJoint.L_SHOULDER to Vec3(0.18, 1.40, 0.0), HumanJoint.L_ELBOW to Vec3(0.45, 1.40, 0.0), HumanJoint.L_WRIST to Vec3(0.70, 1.40, 0.0),
        HumanJoint.R_SHOULDER to Vec3(-0.18, 1.40, 0.0), HumanJoint.R_ELBOW to Vec3(-0.45, 1.40, 0.0), HumanJoint.R_WRIST to Vec3(-0.70, 1.40, 0.0),
        HumanJoint.L_HIP to Vec3(0.10, 0.92, 0.0), HumanJoint.L_KNEE to Vec3(0.11, 0.52, 0.0), HumanJoint.L_ANKLE to Vec3(0.12, 0.10, 0.0), HumanJoint.L_TOE to Vec3(0.13, 0.02, 0.14),
        HumanJoint.R_HIP to Vec3(-0.10, 0.92, 0.0), HumanJoint.R_KNEE to Vec3(-0.11, 0.52, 0.0), HumanJoint.R_ANKLE to Vec3(-0.12, 0.10, 0.0), HumanJoint.R_TOE to Vec3(-0.13, 0.02, 0.14),
    )

    private fun transformed(q: Quat, shift: Vec3 = Vec3.ZERO) = rest.mapValues { (_, v) -> q.rotate(v) + shift }

    @Test fun quaternionBasics() {
        val q = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), PI / 2)
        near(q.rotate(Vec3(1.0, 0.0, 0.0)), Vec3(0.0, 1.0, 0.0))
        near(Quat.fromTo(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0)).rotate(Vec3(1.0, 0.0, 0.0)), Vec3(0.0, 0.0, 1.0))
        near(Quat.fromTo(Vec3(1.0, 0.0, 0.0), Vec3(-1.0, 0.0, 0.0)).rotate(Vec3(1.0, 0.0, 0.0)), Vec3(-1.0, 0.0, 0.0)) // half a turn
        near((q * q.conjugate()), Quat.IDENTITY)
        near(Quat.IDENTITY.slerp(q, 0.5), Quat.axisAngle(Vec3(0.0, 0.0, 1.0), PI / 4))
    }

    @Test fun twistLinesUpTheSideAsWell() {
        val q = Quat.fromToWithTwist(Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), Vec3(0.0, 1.0, 0.0))
        near(q.rotate(Vec3(0.0, 1.0, 0.0)), Vec3(0.0, 0.0, 1.0))
        near(q.rotate(Vec3(1.0, 0.0, 0.0)), Vec3(0.0, 1.0, 0.0))
    }

    @Test fun theRestPoseIsNoRotationAtAll() {
        retarget(rest, rest).forEach { (bone, q) -> near(q, Quat.IDENTITY) .also { bone } }
    }

    @Test fun aWholeBodyTurnedAndMovedTurnsEveryBoneTheSame() {
        // lying face down, as in a plank: the body tipped forward a quarter turn, and moved
        val turn = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), PI / 2)
        val deltas = retarget(rest, transformed(turn, Vec3(0.3, -0.6, 1.2)))
        HumanBone.entries.forEach { near(deltas.getValue(it), turn) }
    }

    @Test fun aBentElbowTurnsOnlyTheForearm() {
        val bent = rest.toMutableMap()
        bent[HumanJoint.L_WRIST] = Vec3(0.45, 1.40, 0.25) // forearm now points forward
        val d = retarget(rest, bent)
        near(d.getValue(HumanBone.L_UPPER_ARM), Quat.IDENTITY)
        near(d.getValue(HumanBone.L_FOREARM).rotate(Vec3(1.0, 0.0, 0.0)), Vec3(0.0, 0.0, 1.0))
        near(d.getValue(HumanBone.R_FOREARM), Quat.IDENTITY)
    }

    @Test fun missingJointsFollowTheParent() {
        val turn = Quat.axisAngle(Vec3(0.0, 1.0, 0.0), 0.4)
        val partial = transformed(turn) - HumanJoint.L_WRIST - HumanJoint.L_TOE
        val d = retarget(rest, partial)
        near(d.getValue(HumanBone.L_FOREARM), d.getValue(HumanBone.L_UPPER_ARM))
        near(d.getValue(HumanBone.L_FOOT), d.getValue(HumanBone.L_CALF))
    }

    @Test fun posingASkeletonKeepsUndrivenBonesAtRestRelativeToTheirParents() {
        // a tiny CC-like chain: Hip > Waist (not driven) > Spine02 (driven)
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 0.3)
        val bones = listOf(
            RigBone("CC_Base_Hip", null, Quat.IDENTITY),
            RigBone("CC_Base_Waist", "CC_Base_Hip", tilt),
            RigBone("CC_Base_Spine02", "CC_Base_Waist", Quat.IDENTITY),
        )
        val turn = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), PI / 2)
        val local = poseSkeleton(bones, mapOf("CC_Base_Hip" to turn, "CC_Base_Spine02" to turn))
        near(local.getValue("CC_Base_Hip"), turn)
        near(local.getValue("CC_Base_Waist"), tilt) // not driven: keeps its rest offset from the hip
        // Spine02's model-space rotation is turn * (its bind), so locally it undoes nothing: identity, as in its bind pose
        near(local.getValue("CC_Base_Spine02"), Quat.IDENTITY)
        assertEquals(listOf("CC_Base_Hip", "CC_Base_Waist", "CC_Base_Spine02"), local.keys.toList())
    }

    @Test fun standingNeedsNoGroundingButAPlankComesDownToTheFloor() {
        val up = Vec3(0.0, 1.0, 0.0)
        assertTrue(groundOffset(rest, retarget(rest, rest), up).length < 1e-9)
        // tipped forward a quarter turn about the hips: the head end would hang in the air at hip height
        val turn = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), PI / 2)
        val hips = rest.getValue(HumanJoint.HIPS)
        val lying = rest.mapValues { (_, v) -> hips + turn.rotate(v - hips) }
        val offset = groundOffset(rest, retarget(rest, lying), up)
        val lowestAfter = lying.values.minOf { it.y } + offset.y
        val floor = rest.values.minOf { it.y }
        assertTrue(kotlin.math.abs(lowestAfter - floor) < 1e-6, "lowest joint ends at ${'$'}lowestAfter, floor is ${'$'}floor")
        assertTrue(offset.y < -0.5, "a plank comes down: ${'$'}offset")
    }

    @Test fun mediaPipeWorldBecomesModelSpaceWithUpUpAndTheSameHandedness() {
        // MediaPipe world: x right, y down, z away from the camera. A head above the hips has a negative y.
        assertEquals(Vec3(0.1, 0.6, -0.2), mediaPipeWorldToModel(Vec3(0.1, -0.6, 0.2)))
        val x = mediaPipeWorldToModel(Vec3(1.0, 0.0, 0.0)); val y = mediaPipeWorldToModel(Vec3(0.0, 1.0, 0.0)); val z = mediaPipeWorldToModel(Vec3(0.0, 0.0, 1.0))
        near(x cross y, z) // still right-handed: rotations keep their meaning
    }

    @Test fun jointsComeFromWorldPositionsWhenTheDetectorGivesThem() {
        val lms = List(PoseIdx.COUNT) { i -> Landmark(0f, 0f, world = Vec3(i.toDouble(), -1.0, 0.5)) }
        val j = jointsFromWorldLandmarks(lms)
        assertEquals(Vec3(PoseIdx.L_KNEE.toDouble(), 1.0, -0.5), j[HumanJoint.L_KNEE])
        assertTrue(jointsFromWorldLandmarks(List(PoseIdx.COUNT) { Landmark(0.5f, 0.5f) }).isEmpty()) // 2D only: nothing to drive
    }

    @Test fun aTiltedCameraIsLevelledByGravity() {
        // the phone propped back 15 degrees: what the camera calls up is tipped, and gravity says by how much
        val tilt = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 15 * PI / 180)
        val tipped = rest.mapValues { (_, v) -> tilt.rotate(v) }
        val gravityUp = tilt.rotate(Vec3(0.0, 1.0, 0.0))
        val levelled = levelToGravity(tipped, gravityUp)
        val hips = levelled.getValue(HumanJoint.HIPS); val chest = levelled.getValue(HumanJoint.CHEST)
        near((chest - hips).normalized(), (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).normalized())
        retarget(rest, levelled).forEach { (_, q) -> near(q, Quat.IDENTITY) } // standing straight again
        assertEquals(tipped, levelToGravity(tipped, Vec3.ZERO)) // no gravity reading: unchanged
    }

    @Test fun gravityIsTurnedFromThePhonesAxesToTheScreensAndThenTheCameras() {
        // propped in landscape with the phone's top to the left (Android ROTATION_90, iOS landscapeRight): the phone's x axis is up
        near(Vec3(0.0, 1.0, 0.0), screenUpFromDevice(Vec3(1.0, 0.0, 0.0), 1))
        near(Vec3(0.0, 1.0, 0.0), screenUpFromDevice(Vec3(-1.0, 0.0, 0.0), 3)) // the other way round
        near(Vec3(0.0, 1.0, 0.0), screenUpFromDevice(Vec3(0.0, -1.0, 0.0), 2)) // upside down
        near(Vec3(0.0, 0.97, 0.26), screenUpFromDevice(Vec3(0.0, 0.97, 0.26), 0)) // portrait, leaning back: unchanged
        near(Vec3(0.0, 0.97, 0.26), screenUpFromDevice(Vec3(0.97, 0.0, 0.26), 1)) // leaning back in landscape keeps its lean
        // the back camera looks through the screen like a window, so its model space is the screen's; the front camera looks out of
        // the screen at you, unmirrored: its right is the screen's left and "towards the camera" is into the screen
        val leanBack = Vec3(0.0, 0.97, 0.26)
        assertEquals(leanBack, cameraUpInModel(leanBack, front = false))
        assertEquals(Vec3(-0.1, 0.97, -0.26), cameraUpInModel(Vec3(0.1, 0.97, 0.26), front = true))
    }

    @Test fun theCcBoneMapNamesEveryDrivenBone() {
        assertEquals(HumanBone.entries.toSet(), BoneMap.CC_BASE.names.keys)
        assertTrue(BoneMap.CC_BASE.names.values.all { it.startsWith("CC_Base_") })
    }

    @Test fun jointsComeFromTheRightLandmarks() {
        val pts = (0 until PoseIdx.COUNT).associateWith { Vec3(it.toDouble(), 0.0, 0.0) }
        val j = jointsFromLandmarks { pts[it] }
        assertEquals(Vec3((PoseIdx.L_HIP + PoseIdx.R_HIP) / 2.0, 0.0, 0.0), j[HumanJoint.HIPS])
        assertEquals(Vec3((PoseIdx.L_EAR + PoseIdx.R_EAR) / 2.0, 0.0, 0.0), j[HumanJoint.HEAD])
        assertEquals(Vec3(PoseIdx.R_FOOT_INDEX.toDouble(), 0.0, 0.0), j[HumanJoint.R_TOE])
    }
}
