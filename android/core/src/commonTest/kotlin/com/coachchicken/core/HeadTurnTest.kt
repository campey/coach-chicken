package com.coachchicken.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The head turned as the face is: the ears give its turn and tilt, the nose its nod (the detector's face points; before, the head
 * only pointed along the neck, from chest to between the ears).
 */
class HeadTurnTest {
    // like RigTest's rest pose: Y up, X to the character's left, Z forward
    private val rest = mapOf(
        HumanJoint.HIPS to Vec3(0.0, 1.0, 0.0), HumanJoint.CHEST to Vec3(0.0, 1.45, 0.0), HumanJoint.HEAD to Vec3(0.0, 1.62, 0.02),
        HumanJoint.L_SHOULDER to Vec3(0.18, 1.40, 0.0), HumanJoint.R_SHOULDER to Vec3(-0.18, 1.40, 0.0),
        HumanJoint.L_HIP to Vec3(0.10, 0.92, 0.0), HumanJoint.R_HIP to Vec3(-0.10, 0.92, 0.0),
    )
    private val head = rest.getValue(HumanJoint.HEAD)
    // the face looking straight ahead: the ears either side of the head, the nose in front
    private fun face(turn: Quat) = mapOf(
        HumanJoint.L_EAR to head + turn.rotate(Vec3(0.07, 0.0, 0.0)),
        HumanJoint.R_EAR to head + turn.rotate(Vec3(-0.07, 0.0, 0.0)),
        HumanJoint.NOSE to head + turn.rotate(Vec3(0.0, -0.01, 0.10)),
    )

    private fun headDelta(turn: Quat) = retarget(rest, rest + face(turn)).getValue(HumanBone.HEAD)

    @Test fun lookingAheadTheHeadIsAtRest() = assertTrue(headDelta(Quat.IDENTITY).angleTo(Quat.IDENTITY) < 0.1, "${headDelta(Quat.IDENTITY)}")

    @Test fun theHeadTurnsTiltsAndNodsWithTheFace() {
        for (q in listOf(
            Quat.axisAngle(Vec3(0.0, 1.0, 0.0), 40 * PI / 180), // turned to its left
            Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 20 * PI / 180), // tilted
            Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 30 * PI / 180), // nodding down
        )) {
            val d = headDelta(q)
            val rest0 = headDelta(Quat.IDENTITY)
            assertEquals(0.0, (d * rest0.conjugate()).angleTo(q), 0.02, "the head follows the face: $q")
        }
    }

    /**
     * A face reading that would fold the neck (here the nose pointing back down the body: the head folded chin to chest on the
     * 26.8 build) turns the head no further than [HEAD_TURN_LIMIT_DEG] from the chest.
     */
    @Test fun aWildFaceReadingCantFoldTheNeck() {
        val all = retarget(rest, rest + face(Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 150 * PI / 180)))
        val off = all.getValue(HumanBone.HEAD).angleTo(all.getValue(HumanBone.CHEST))
        assertTrue(off <= HEAD_TURN_LIMIT_DEG * PI / 180 + 1e-6, "head ${off * 180 / PI} degrees from the chest")
    }

    @Test fun withoutTheFaceTheHeadFollowsTheNeckAsBefore() {
        val bent = rest + (HumanJoint.HEAD to Vec3(0.0, 1.58, 0.10))
        val d = retarget(rest, bent).getValue(HumanBone.HEAD)
        val dir = d.rotate(head - rest.getValue(HumanJoint.CHEST)).normalized()
        assertTrue((dir - (bent.getValue(HumanJoint.HEAD) - rest.getValue(HumanJoint.CHEST)).normalized()).length < 1e-6)
    }

    @Test fun theFacePointsComeFromTheDetector() {
        val lms = MutableList(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 1f, world = Vec3(0.0, 0.0, 0.0)) }
        lms[PoseIdx.NOSE] = Landmark(0.5f, 0.5f, 1f, world = Vec3(0.0, -0.6, -0.1))
        val j = jointsFromWorldLandmarks(lms)
        assertTrue(HumanJoint.NOSE in j && HumanJoint.L_EAR in j && HumanJoint.R_EAR in j)
        assertEquals(Vec3(0.0, 0.6, 0.1), j[HumanJoint.NOSE])
    }
}
