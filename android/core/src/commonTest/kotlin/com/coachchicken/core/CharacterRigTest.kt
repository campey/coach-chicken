package com.coachchicken.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CharacterRigTest {
    private fun near(a: Vec3, b: Vec3, tol: Double = 1e-6) = assertTrue((a - b).length < tol, "$a != $b")
    private fun near(a: Quat, b: Quat, tol: Double = 1e-6) = assertTrue(a.angleTo(b) < tol, "$a != $b (${a.angleTo(b)} rad apart)")

    // a small rig in the shape of the one gltf_rig.py writes: glTF space (Y up), facing +X with its left at -Z, as the Stylized
    // Skeleton is; a root node turned like the CC rig's RL_BoneRoot, so bind rotations are not all identity
    private val rigText = """
        bone Armature - 1 0 0 0
        bone Root Armature 0.5 -0.5 0.5 0.5
        bone CC_Base_Hip Root 0.7885 0 0 0.6150
        bone CC_Base_Spine02 CC_Base_Hip 1 0 0 0
        bone CC_Base_Head CC_Base_Spine02 1 0 0 0
        bone CC_Base_L_Upperarm CC_Base_Spine02 0.7071 0 0.7071 0
        bone CC_Base_L_Forearm CC_Base_L_Upperarm 1 0 0 0
        bone CC_Base_R_Upperarm CC_Base_Spine02 0.7071 0 -0.7071 0
        bone CC_Base_R_Forearm CC_Base_R_Upperarm 1 0 0 0
        bone CC_Base_L_Thigh CC_Base_Hip 0 1 0 0
        bone CC_Base_L_Calf CC_Base_L_Thigh 1 0 0 0
        bone CC_Base_L_Foot CC_Base_L_Calf 0.7071 0.7071 0 0
        bone CC_Base_R_Thigh CC_Base_Hip 0 1 0 0
        bone CC_Base_R_Calf CC_Base_R_Thigh 1 0 0 0
        bone CC_Base_R_Foot CC_Base_R_Calf 0.7071 0.7071 0 0
        bone CC_Base_L_Finger0 CC_Base_L_Forearm 0.9 0.1 0.3 0.3
        joint HIPS 0.05 0.90 0
        joint CHEST 0 1.39 0
        joint HEAD 0.17 1.58 0
        joint L_SHOULDER 0 1.39 -0.18
        joint L_ELBOW 0 1.34 -0.45
        joint L_WRIST 0.08 1.34 -0.73
        joint R_SHOULDER 0 1.39 0.18
        joint R_ELBOW 0 1.34 0.45
        joint R_WRIST 0.08 1.34 0.73
        joint L_HIP 0.05 0.90 -0.10
        joint L_KNEE 0.10 0.51 -0.17
        joint L_ANKLE 0.06 0.11 -0.20
        joint L_TOE 0.19 0.02 -0.26
        joint R_HIP 0.05 0.90 0.10
        joint R_KNEE 0.10 0.51 0.17
        joint R_ANKLE 0.06 0.11 0.20
        joint R_TOE 0.19 0.02 0.26
    """.trimIndent()

    private val rig = CharacterRig.parse(rigText, BoneMap.CC_BASE)

    /** What the detector would report for the body in [joints] (model space), as landmarks with world positions. */
    private fun landmarks(joints: Map<HumanJoint, Vec3>): List<Landmark> {
        val at = mapOf(
            PoseIdx.L_SHOULDER to HumanJoint.L_SHOULDER, PoseIdx.R_SHOULDER to HumanJoint.R_SHOULDER, PoseIdx.L_ELBOW to HumanJoint.L_ELBOW,
            PoseIdx.R_ELBOW to HumanJoint.R_ELBOW, PoseIdx.L_WRIST to HumanJoint.L_WRIST, PoseIdx.R_WRIST to HumanJoint.R_WRIST,
            PoseIdx.L_HIP to HumanJoint.L_HIP, PoseIdx.R_HIP to HumanJoint.R_HIP, PoseIdx.L_KNEE to HumanJoint.L_KNEE, PoseIdx.R_KNEE to HumanJoint.R_KNEE,
            PoseIdx.L_ANKLE to HumanJoint.L_ANKLE, PoseIdx.R_ANKLE to HumanJoint.R_ANKLE, PoseIdx.L_FOOT_INDEX to HumanJoint.L_TOE,
            PoseIdx.R_FOOT_INDEX to HumanJoint.R_TOE, PoseIdx.L_EAR to HumanJoint.HEAD, PoseIdx.R_EAR to HumanJoint.HEAD,
        )
        return List(PoseIdx.COUNT) { i ->
            val m = at[i]?.let { joints.getValue(it) }
            Landmark(0.5f, 0.5f, if (m != null) 1f else 0f, world = m?.let { Vec3(it.x, -it.y, -it.z) }) // model -> MediaPipe's axes
        }
    }

    @Test fun aRigIsReadParentsFirstWithItsRestJoints() {
        assertEquals(16, rig.bones.size)
        assertEquals("Armature", rig.bones.first().name)
        assertEquals(null, rig.bones.first().parent)
        assertEquals("CC_Base_Hip", rig.bones[2].name)
        assertEquals(HumanJoint.entries.toSet() - UNBONED_JOINTS, rig.rest.keys)
        near(Vec3(0.17, 1.58, 0.0), rig.rest.getValue(HumanJoint.HEAD))
    }

    @Test fun theRestPoseLeavesEveryBoneAsItWasBoundAndOnTheFloor() {
        val pose = rig.pose(landmarks(rig.rest), screenUp = Vec3(0.0, 1.0, 0.0), front = false)!!
        rig.bones.forEach { near(it.bindLocal.normalized(), pose.locals.getValue(it.name)) }
        near(Vec3.ZERO, pose.offset)
    }

    @Test fun aPhoneProppedBackShowsTheSameStandingBody() {
        // the phone leans back 20 degrees: the detector sees the body tipped, gravity says by how much, and the character stands
        val lean = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 20 * PI / 180)
        val seen = rig.rest.mapValues { (_, v) -> lean.rotate(v) }
        val pose = rig.pose(landmarks(seen), screenUp = lean.rotate(Vec3(0.0, 1.0, 0.0)), front = false)!!
        rig.bones.forEach { near(it.bindLocal.normalized(), pose.locals.getValue(it.name), 1e-5) }
        // with no gravity reading it is drawn as seen: leaning
        val unlevelled = rig.pose(landmarks(seen), screenUp = null, front = false)!!
        assertTrue(unlevelled.locals.getValue("CC_Base_Hip").angleTo(pose.locals.getValue("CC_Base_Hip")) > 0.3)
    }

    @Test fun noDepthNoCharacterPose() {
        val flat = landmarks(rig.rest).map { it.copy(world = null) }
        assertNull(rig.pose(flat, Vec3(0.0, 1.0, 0.0), front = false))
        assertNull(rig.pose(emptyList(), Vec3(0.0, 1.0, 0.0), front = false))
    }

    @Test fun aNodeTransformIsTranslateRotateScaleInColumnOrder() {
        val q = Quat.axisAngle(Vec3(0.3, 1.0, -0.2).normalized(), 1.1)
        val t = Vec3(1.0, 2.0, 3.0); val s = Vec3(2.0, 2.0, 2.0)
        val m = trsColumnMajor(t, q, s)
        val v = Vec3(0.4, -0.7, 0.25)
        val out = Vec3(m[0] * v.x + m[4] * v.y + m[8] * v.z + m[12], m[1] * v.x + m[5] * v.y + m[9] * v.z + m[13], m[2] * v.x + m[6] * v.y + m[10] * v.z + m[14])
        near(t + q.rotate(v * 2.0), out, 1e-5)
        assertEquals(listOf(0f, 0f, 0f, 1f), listOf(m[3], m[7], m[11], m[15]))
    }

    @Test fun theCameraIsFittedSoTheCharacterLiesOverThePlayerInThePicture() {
        // the detector's 2D points are (close to) a scaled, shifted orthographic view of its 3D ones: x right, y down, in a 4:3 frame
        val aspect = 4.0 / 3.0
        val seen = rig.rest.mapValues { (_, v) -> Quat.axisAngle(Vec3(0.0, 0.0, 1.0), -1.4).rotate(v) } // lying down, as in a plank
        val lean = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 15 * PI / 180) // and the phone leans back
        val camera = seen.mapValues { (_, v) -> lean.rotate(v) }
        val lms = landmarks(camera).map { lm ->
            val w = lm.world ?: return@map lm
            Landmark(((0.3 * w.x + 0.9) / aspect).toFloat(), (0.3 * w.y + 0.6).toFloat(), lm.visibility, world = w) // world is MediaPipe's, y down
        }
        val pose = rig.pose(lms, screenUp = lean.rotate(Vec3(0.0, 1.0, 0.0)), front = false)!!
        val frame = pose.frameFor(lms, aspect)!!
        // every posed joint lands where the detector saw it, as a fraction of the frame
        for (j in listOf(HumanJoint.HEAD, HumanJoint.L_WRIST, HumanJoint.R_ANKLE, HumanJoint.HIPS)) {
            val p = pose.joints.getValue(j) - frame.eye
            val u = ((p dot frame.right) - frame.left) / (frame.rightEdge - frame.left)
            val v = (frame.top - (p dot frame.up)) / (frame.top - frame.bottom)
            val lm2 = jointsFromLandmarks { i -> lms.getOrNull(i)?.let { Vec3(it.x.toDouble(), it.y.toDouble(), 0.0) } }.getValue(j)
            assertTrue(kotlin.math.abs(u - lm2.x) < 0.01 && kotlin.math.abs(v - lm2.y) < 0.01, "$j at $u,$v but seen at ${lm2.x},${lm2.y}")
        }
        near(frame.forward, (frame.right cross frame.up).normalized() * -1.0) // a right-handed camera looking along -Z of its own axes
        assertNull(pose.frameFor(lms.map { it.copy(visibility = 0f) }, aspect)) // nothing seen: nothing to fit
    }

    @Test fun aRigWithoutTheJointsItNeedsIsRefused() {
        val broken = rigText.lines().filterNot { it.startsWith("joint HEAD") }.joinToString("\n")
        val e = runCatching { CharacterRig.parse(broken, BoneMap.CC_BASE) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException && "HEAD" in e.message.orEmpty(), "$e")
        val unknownBone = rigText.replace("CC_Base_Spine02 CC_Base_Hip", "CC_Base_Spine01 CC_Base_Hip")
        assertTrue(runCatching { CharacterRig.parse(unknownBone, BoneMap.CC_BASE) }.isFailure)
    }
}
