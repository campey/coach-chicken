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
    // the face looking straight ahead: the ears either side of the head, the nose in front and below the ear line (by
    // [NEUTRAL_NOSE_DROP_DEG], as the detector reads a relaxed head)
    private val drop = NEUTRAL_NOSE_DROP_DEG * PI / 180
    private fun face(turn: Quat) = mapOf(
        HumanJoint.L_EAR to head + turn.rotate(Vec3(0.07, 0.0, 0.0)),
        HumanJoint.R_EAR to head + turn.rotate(Vec3(-0.07, 0.0, 0.0)),
        HumanJoint.NOSE to head + turn.rotate(Vec3(0.0, -0.10 * kotlin.math.sin(drop), 0.10 * kotlin.math.cos(drop))),
    )

    private fun headDelta(turn: Quat) = retarget(rest, rest + face(turn)).getValue(HumanBone.HEAD)

    /**
     * The nose tip sits below the ear line, so a relaxed head is not a nod: on the 26.9 build (13 Dec log) reading the nose level
     * with the ears drew a relaxed plank's head tucked chin to chest.
     */
    @Test fun lookingAheadTheHeadIsAtRest() = assertTrue(headDelta(Quat.IDENTITY).angleTo(Quat.IDENTITY) < 1e-6, "${headDelta(Quat.IDENTITY)}")

    @Test fun theHeadTiltsAndNodsWithTheFace() {
        for (q in listOf(
            Quat.axisAngle(Vec3(0.0, -kotlin.math.sin(drop), kotlin.math.cos(drop)), 20 * PI / 180), // tilted, about the face's own forward line
            Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 30 * PI / 180), // nodding down
        )) assertEquals(0.0, headDelta(q).angleTo(q), 0.02, "the head follows the face: $q")
    }

    /**
     * The detector's face points read a turn of the head at a fraction of its size: on the 13 Dec log (26.9), each look over the
     * left shoulder at the phone (the face square to the camera in the picture) read +20 to +29 degrees, against -5 face down, for
     * a real turn of 70 or more. So the turn about the neck is read [HEAD_TURN_GAIN] times over.
     */
    @Test fun aTurnIsReadLarger() {
        val d = headDelta(Quat.axisAngle(Vec3(0.0, 1.0, 0.0), 20 * PI / 180)) // turned 20 to its left, as the detector reads it
        assertEquals(0.0, d.angleTo(Quat.axisAngle(Vec3(0.0, 1.0, 0.0), HEAD_TURN_GAIN * 20 * PI / 180)), 0.02, "turned ${d.angleTo(Quat.IDENTITY) * 180 / PI}")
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

    /**
     * The neck carries the head to where the ears are (chest to between them): undriven, the character's neck kept its rest lean
     * (40 degrees forward on the Stylized Skeleton), which in a plank points at the floor, so the skull hung by the fists while the
     * player's head was up level with the shoulders (13 Dec camera frames).
     */
    @Test fun theNeckPointsFromTheChestToTheHead() {
        val up = rest + (HumanJoint.HEAD to Vec3(0.0, 1.62, 0.12)) // the head stretched forward
        val d = retarget(rest, up).getValue(HumanBone.NECK)
        val chest = rest.getValue(HumanJoint.CHEST)
        val dir = d.rotate(head - chest).normalized()
        assertTrue((dir - (up.getValue(HumanJoint.HEAD) - chest).normalized()).length < 1e-6)
        assertEquals("CC_Base_NeckTwist01", BoneMap.CC_BASE.names[HumanBone.NECK])
        assertTrue(HumanBone.NECK in BoneMap.CC_BASE.optional) // rigs without a neck bone still load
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
