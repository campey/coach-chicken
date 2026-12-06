package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PerspectiveTest {
    // a camera looking along -Z with its window 2 wide and 1.5 high at the body, the picture 1.5 units high
    private val ortho = CharacterFrame(
        eye = Vec3(0.0, 0.0, 10.0), forward = Vec3(0.0, 0.0, -1.0), up = Vec3(0.0, 1.0, 0.0), right = Vec3(1.0, 0.0, 0.0),
        left = -1.0, rightEdge = 1.0, bottom = -0.5, top = 1.0, pictureHeight = 1.5,
    )

    /** Where a point lands in the window, 0..1 across and up. */
    private fun project(f: CharacterFrame, p: Vec3): Pair<Double, Double> {
        val d = p - f.eye
        val depth = d dot f.forward
        val k = if (f.perspective) f.focus / depth else 1.0
        val x = (d dot f.right) * k; val y = (d dot f.up) * k
        return (x - f.left) / (f.rightEdge - f.left) to (y - f.bottom) / (f.top - f.bottom)
    }

    @Test fun theBodysPlaneStaysPutAndTheFloorRecedes() {
        val persp = ortho.withPerspective(54 * PI / 180)
        assertEquals(1.5 / (2 * tan(27 * PI / 180)), persp.focus, 1e-12) // a 54-degree lens sees 1.5 units at about 1.47 away
        for (p in listOf(Vec3(0.3, 0.2, 0.0), Vec3(-0.8, -0.4, 0.0), Vec3(0.9, 0.9, 0.0))) { // on the body's plane: exactly where it was
            val a = project(ortho, p); val b = project(persp, p)
            assertEquals(a.first, b.first, 1e-9); assertEquals(a.second, b.second, 1e-9)
        }
        // the floor below, a metre further away, drifts towards the middle (it recedes); orthographic, it wouldn't
        val far = Vec3(0.8, -0.4, -1.0)
        assertTrue(project(persp, far).first < project(ortho, far).first)
        assertTrue(project(persp, far).second > project(ortho, far).second)
    }

    @Test fun theFrustumIsTheWindowScaledToTheNearPlane() {
        val persp = ortho.withPerspective(54 * PI / 180)
        val fr = persp.frustum(0.1)
        assertEquals(-1.0 * 0.1 / persp.focus, fr[0], 1e-12); assertEquals(1.0 * 0.1 / persp.focus, fr[3], 1e-12)
        assertEquals(-1.0, ortho.frustum(0.1)[0], 1e-12) // orthographic: the window itself
        // widening the view (over) and drifting the camera (orbited) keep the lens
        val wide = persp.over(4.0 / 3, -0.5, 1.8, -0.2, 1.2).orbited(Vec3.ZERO, 0.1, 0.02)
        assertTrue(wide.perspective); assertEquals(persp.focus, wide.focus, 1e-12)
    }

    @Test fun portraitPicturesUseTheLongSide() {
        assertEquals(54 * PI / 180, pictureVerticalFov(4.0 / 3), 1e-12)
        assertEquals(68.3 * PI / 180, pictureVerticalFov(3.0 / 4), 1e-12)
    }

    @Test fun theWorldsFloorIsTheBodysFloorUnderTheHips() {
        val joints = mapOf(HumanJoint.HIPS to Vec3(1.0, 0.33, 2.0), HumanJoint.L_TOE to Vec3(0.0, 0.025, 2.0), HumanJoint.L_ELBOW to Vec3(2.0, 0.045, 2.0))
        val m = worldMatrix(joints, floorHeight = 0.025)
        assertEquals(1.0, m[12].toDouble(), 1e-6); assertEquals(0.0, m[13].toDouble(), 1e-6); assertEquals(2.0, m[14].toDouble(), 1e-6)
    }

    @Test fun theLensTiltsAsThePhoneDoesAndStaysAboveTheFloor() {
        // a plank side-on, the detector's points tipped 20 degrees (as on the 6 Dec log), the phone held level
        val tip = Quat.axisAngle(Vec3(1.0, 0.0, 0.0), 20 * PI / 180)
        val joints = mapOf(
            HumanJoint.HIPS to Vec3(0.0, 0.30, 0.0), HumanJoint.CHEST to Vec3(0.5, 0.33, 0.0), HumanJoint.HEAD to Vec3(0.75, 0.32, 0.0),
            HumanJoint.L_ELBOW to Vec3(0.5, 0.04, 0.0), HumanJoint.L_TOE to Vec3(-1.0, 0.02, 0.0), HumanJoint.L_KNEE to Vec3(-0.5, 0.2, 0.0),
        )
        val pose = CharacterPose(Vec3.ZERO, emptyMap(), joints, cameraTurn = tip)
        // the landmarks where a level camera 1.5 m off would see those joints (only their layout matters to the fit)
        fun lm(p: Vec3) = Landmark((0.5 + p.x / 3).toFloat(), (0.5 - (p.y - 0.3) / 2.25).toFloat(), 1f)
        val lms = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        lms[PoseIdx.L_HIP] = lm(joints.getValue(HumanJoint.HIPS)); lms[PoseIdx.R_HIP] = lms[PoseIdx.L_HIP]
        lms[PoseIdx.L_SHOULDER] = lm(joints.getValue(HumanJoint.CHEST)); lms[PoseIdx.R_SHOULDER] = lms[PoseIdx.L_SHOULDER]
        lms[PoseIdx.NOSE] = lm(joints.getValue(HumanJoint.HEAD))
        lms[PoseIdx.L_ELBOW] = lm(joints.getValue(HumanJoint.L_ELBOW)); lms[PoseIdx.L_KNEE] = lm(joints.getValue(HumanJoint.L_KNEE))
        val tipped = assertNotNullFrame(pose.frameFor(lms, 4.0 / 3))
        assertTrue(tipped.forward.y > 0.3) // the detector's own axes look 20 degrees up
        val level = assertNotNullFrame(pose.frameFor(lms, 4.0 / 3, gravityUp = Vec3(0.0, 1.0, 0.0)))
        assertEquals(0.0, level.forward.y, 1e-9) // gravity says level: so it is
        // tipped, a perspective camera would sit under the floor; the guard lifts it just over
        val floor = floorUnder(joints, 0.02)!!
        val guarded = tipped.withPerspective(54 * PI / 180, floor, joints.getValue(HumanJoint.HIPS))
        assertTrue(tipped.withPerspective(54 * PI / 180).eye.y < floor)
        assertEquals(floor + CAMERA_MIN_HEIGHT, guarded.eye.y, 1e-6)
    }

    private fun assertNotNullFrame(f: CharacterFrame?): CharacterFrame = kotlin.test.assertNotNull(f)

    @Test fun picturePointsCarryIntoTheSceneAndBack() {
        val view = doubleArrayOf(-0.4, 1.7, 0.0, 1.0) // the overlay, wider than the picture
        val persp = ortho.withPerspective(54 * PI / 180)
        for ((u, v) in listOf(0.2 to 0.3, 1.1 to 0.8, -0.3 to 0.05)) {
            val p = persp.project(persp.pictureToWorld(u, v, view))!!
            assertEquals((u - view[0]) / (view[1] - view[0]), p[0], 1e-9)
            assertEquals((v - view[2]) / (view[3] - view[2]), p[1], 1e-9)
        }
        // through a drifted camera the same point moves, and a point behind it has no place
        val moved = persp.orbited(persp.eye + persp.forward * persp.focus, 0.1, 0.0)
        assertTrue(kotlin.math.abs(moved.project(persp.pictureToWorld(0.2, 0.3, view))!![0] - (0.2 + 0.4) / 2.1) > 0.005)
        kotlin.test.assertNull(persp.project(persp.eye - persp.forward))
    }
}
