package com.coachchicken.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandsTest {
    // a left arm and hand like the CC rig's: the arm along -Z (the character's left), fingers carrying on along it, palm down
    private val text = buildString {
        fun bone(n: String, p: String, q: Quat, t: Vec3) = appendLine("bone $n $p ${q.w} ${q.x} ${q.y} ${q.z} ${t.x} ${t.y} ${t.z} 1 1 1")
        val alongMinusZ = Quat.fromTo(Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, -1.0)) // a bone's +Y pointing along -Z
        appendLine("bone Armature - 1 0 0 0 0 0 0 1 1 1")
        bone("CC_Base_Hip", "Armature", Quat.IDENTITY, Vec3(0.0, 1.0, 0.0))
        bone("CC_Base_Spine02", "CC_Base_Hip", Quat.IDENTITY, Vec3(0.0, 0.4, 0.0))
        bone("CC_Base_Head", "CC_Base_Spine02", Quat.IDENTITY, Vec3(0.0, 0.25, 0.0))
        for (s in listOf("L", "R")) {
            val sign = if (s == "L") -1.0 else 1.0
            bone("CC_Base_${s}_Upperarm", "CC_Base_Spine02", Quat.fromTo(Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, sign)), Vec3(0.0, 0.1, 0.18 * sign))
            bone("CC_Base_${s}_Forearm", "CC_Base_${s}_Upperarm", Quat.IDENTITY, Vec3(0.0, 0.27, 0.0))
            bone("CC_Base_${s}_Hand", "CC_Base_${s}_Forearm", Quat.IDENTITY, Vec3(0.0, 0.30, 0.0))
            for ((f, x) in listOf("Index" to 0.03, "Mid" to 0.01, "Ring" to -0.01, "Pinky" to -0.03, "Thumb" to 0.05)) {
                bone("CC_Base_${s}_${f}1", "CC_Base_${s}_Hand", Quat.IDENTITY, Vec3(x, 0.08, 0.0))
                bone("CC_Base_${s}_${f}2", "CC_Base_${s}_${f}1", Quat.IDENTITY, Vec3(0.0, 0.05, 0.0))
                bone("CC_Base_${s}_${f}3", "CC_Base_${s}_${f}2", Quat.IDENTITY, Vec3(0.0, 0.04, 0.0))
            }
            bone("CC_Base_${s}_Thigh", "CC_Base_Hip", Quat.fromTo(Vec3(0.0, 1.0, 0.0), Vec3(0.0, -1.0, 0.0)), Vec3(0.0, 0.0, 0.1 * sign))
            bone("CC_Base_${s}_Calf", "CC_Base_${s}_Thigh", Quat.IDENTITY, Vec3(0.0, 0.4, 0.0))
            // the foot bone runs along the foot, forwards and down (in the calf's frame, turned half a turn from the world's)
            bone("CC_Base_${s}_Foot", "CC_Base_${s}_Calf", Quat.fromTo(Vec3(0.0, 1.0, 0.0), Vec3(-1.0, 1.0, 0.0)), Vec3(0.0, 0.4, 0.0))
            bone("CC_Base_${s}_ToeBase", "CC_Base_${s}_Foot", Quat.IDENTITY, Vec3(0.0, 0.15, 0.0))
        }
        val j = mapOf(
            "HIPS" to Vec3(0.0, 1.0, 0.0), "CHEST" to Vec3(0.0, 1.4, 0.0), "HEAD" to Vec3(0.0, 1.65, 0.0),
            "L_SHOULDER" to Vec3(0.0, 1.5, -0.18), "L_ELBOW" to Vec3(0.0, 1.5, -0.45), "L_WRIST" to Vec3(0.0, 1.5, -0.75),
            "R_SHOULDER" to Vec3(0.0, 1.5, 0.18), "R_ELBOW" to Vec3(0.0, 1.5, 0.45), "R_WRIST" to Vec3(0.0, 1.5, 0.75),
            "L_HIP" to Vec3(0.0, 1.0, -0.1), "L_KNEE" to Vec3(0.0, 0.6, -0.1), "L_ANKLE" to Vec3(0.0, 0.2, -0.1), "L_TOE" to Vec3(0.1, 0.1, -0.1),
            "R_HIP" to Vec3(0.0, 1.0, 0.1), "R_KNEE" to Vec3(0.0, 0.6, 0.1), "R_ANKLE" to Vec3(0.0, 0.2, 0.1), "R_TOE" to Vec3(0.1, 0.1, 0.1),
        )
        j.forEach { (k, v) -> appendLine("joint $k ${v.x} ${v.y} ${v.z}") }
    }
    private val rig = CharacterRig.parse(text, BoneMap.CC_BASE)

    /** Where each node ends up, from the matrices the renderer would set. */
    private fun worldOrigins(m: Map<String, FloatArray>): Map<String, Vec3> {
        val w = HashMap<String, DoubleArray>()
        for (b in rig.bones) {
            val local = m.getValue(b.name).map { it.toDouble() }.toDoubleArray()
            w[b.name] = b.parent?.let { mat4Mul(w.getValue(it), local) } ?: local
        }
        return w.mapValues { (_, a) -> Vec3(a[12], a[13], a[14]) }
    }

    @Test fun aFistCurlsEveryFingerIntoThePalmAndTheHandsMoveWithTheArms() {
        val open = worldOrigins(rig.matrices(rig.poseFrom(rig.rest, hands = Hands.OPEN)))
        val fist = worldOrigins(rig.matrices(rig.poseFrom(rig.rest, hands = Hands.FIST)))
        for (s in listOf("L", "R")) {
            val hand = fist.getValue("CC_Base_${s}_Hand")
            for (f in listOf("Index", "Mid", "Ring", "Pinky")) {
                val tipOpen = open.getValue("CC_Base_${s}_${f}3"); val tipFist = fist.getValue("CC_Base_${s}_${f}3")
                assertTrue((tipFist - hand).length < (tipOpen - open.getValue("CC_Base_${s}_Hand")).length * 0.8, "$s $f curls in")
                assertTrue(tipFist.y < open.getValue("CC_Base_${s}_${f}1").y, "$s $f curls towards the palm (down), not the back of the hand")
            }
            // the thumb tucks across towards the index finger instead of jutting out
            val index2 = fist.getValue("CC_Base_${s}_Index2")
            assertTrue((fist.getValue("CC_Base_${s}_Thumb3") - index2).length < (open.getValue("CC_Base_${s}_Thumb3") - open.getValue("CC_Base_${s}_Index2")).length, "$s thumb tucks")
            // the knuckles stay where they were: a fist moves only the fingers
            assertTrue((fist.getValue("CC_Base_${s}_Index1") - open.getValue("CC_Base_${s}_Index1")).length < 1e-6)
        }
    }

    /** A forearm plank along +X (head at +X): elbows under the shoulders, forearms flat on the floor, [leftLegLift] raising the left foot. */
    private fun forearmPlank(leftLegLift: Double = 0.0): Map<HumanJoint, Vec3> {
        val lie = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), -PI / 2)
        val laid = rig.rest.mapValues { (_, v) -> lie.rotate(v) }.toMutableMap()
        for (s in listOf("L", "R")) {
            val sh = laid.getValue(HumanJoint.valueOf("${s}_SHOULDER"))
            val elbow = Vec3(sh.x, sh.y - 0.27, sh.z)
            laid[HumanJoint.valueOf("${s}_ELBOW")] = elbow
            laid[HumanJoint.valueOf("${s}_WRIST")] = elbow + Vec3(0.30, 0.0, 0.0)
            val ankle = laid.getValue(HumanJoint.valueOf("${s}_ANKLE"))
            laid[HumanJoint.valueOf("${s}_TOE")] = ankle + Vec3(0.03, -0.1, 0.0)
        }
        if (leftLegLift != 0.0) {
            // the left leg swung up about its hip, as a foot seen badly can come out
            val hip = laid.getValue(HumanJoint.L_HIP)
            val q = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), leftLegLift)
            for (j in listOf(HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE)) laid[j] = hip + q.rotate(laid.getValue(j) - hip)
        }
        return laid
    }

    @Test fun plankFistsRestOnTheirLittleFingerSide() {
        val posed = rig.poseFrom(forearmPlank(), planking = true)
        val w = worldOrigins(rig.matrices(posed))
        for (s in listOf("L", "R")) {
            val index = w.getValue("CC_Base_${s}_Index1"); val pinky = w.getValue("CC_Base_${s}_Pinky1")
            assertTrue(pinky.y < index.y - 0.04, "$s: little finger under the index finger (thumb up), not side by side palm down: $pinky $index")
        }
        // standing (not planking) the hands are left as they were
        val stand = worldOrigins(rig.matrices(rig.poseFrom(rig.rest, hands = Hands.FIST)))
        assertEquals(stand.getValue("CC_Base_L_Index1").y, stand.getValue("CC_Base_L_Pinky1").y, 1e-6)
    }

    @Test fun aRaisedFootIsSwungDownToTheOther() {
        val posed = rig.poseFrom(forearmPlank(leftLegLift = -0.08), planking = true)
        assertEquals(posed.joints.getValue(HumanJoint.R_TOE).y, posed.joints.getValue(HumanJoint.L_TOE).y, CONTACT_TOLERANCE + 1e-6)
    }

    /**
     * A leg lifted on purpose stays up (issue #26): the swing down is for a foot seen a few cm off, not a raised one. Lifts in the
     * 7 and 8 Dec runs put one toe 0.3-0.65 m above the other (levelled by gravity); here about 0.35 m.
     */
    @Test fun aLiftedLegStaysUp() {
        val posed = rig.poseFrom(forearmPlank(leftLegLift = -0.4), planking = true)
        val j = posed.joints
        val lift = j.getValue(HumanJoint.L_TOE).y - j.getValue(HumanJoint.R_TOE).y
        assertTrue(lift > LIFTED_FOOT, "the left foot is up: $lift")
        // the other foot and the elbows still carry the plank, on one floor
        assertEquals(j.getValue(HumanJoint.R_TOE).y - rig.floorHeight, minOf(j.getValue(HumanJoint.L_ELBOW).y, j.getValue(HumanJoint.R_ELBOW).y) - PLANK_ELBOW_HEIGHT, CONTACT_TOLERANCE + 1e-6)
    }

    /** [joints] (model space) as the detector's landmarks: world points in its axes, tipped by [tilt] as it reports a plank. */
    private fun asLandmarks(joints: Map<HumanJoint, Vec3>, tilt: Quat): List<Landmark> {
        val idx = mapOf(
            HumanJoint.L_SHOULDER to PoseIdx.L_SHOULDER, HumanJoint.R_SHOULDER to PoseIdx.R_SHOULDER, HumanJoint.L_ELBOW to PoseIdx.L_ELBOW,
            HumanJoint.R_ELBOW to PoseIdx.R_ELBOW, HumanJoint.L_WRIST to PoseIdx.L_WRIST, HumanJoint.R_WRIST to PoseIdx.R_WRIST,
            HumanJoint.L_HIP to PoseIdx.L_HIP, HumanJoint.R_HIP to PoseIdx.R_HIP, HumanJoint.L_KNEE to PoseIdx.L_KNEE, HumanJoint.R_KNEE to PoseIdx.R_KNEE,
            HumanJoint.L_ANKLE to PoseIdx.L_ANKLE, HumanJoint.R_ANKLE to PoseIdx.R_ANKLE, HumanJoint.L_TOE to PoseIdx.L_FOOT_INDEX, HumanJoint.R_TOE to PoseIdx.R_FOOT_INDEX,
        )
        val out = MutableList(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 0f) }
        val hips = joints.getValue(HumanJoint.HIPS)
        // the picture: the plank side-on (model x across, y up), at one scale both ways (an aspect of 1)
        fun put(i: Int, v: Vec3) { out[i] = Landmark((0.5 + v.x * 0.4).toFloat(), (0.6 - v.y * 0.4).toFloat(), 1f, world = mediaPipeWorldToModel(tilt.rotate(v - hips))) }
        idx.forEach { (j, i) -> joints[j]?.let { put(i, it) } }
        joints[HumanJoint.HEAD]?.let { put(PoseIdx.L_EAR, it); put(PoseIdx.R_EAR, it); put(PoseIdx.NOSE, it) }
        return out
    }

    /**
     * Once a plank has settled, the ground is held where it was found ([PLANK_SEAT_FRAMES] frames in) and the limbs are drawn as
     * the detector sees them, so even a small lift shows at once (issue #26: solved afresh every frame, the seating swung a foot back
     * onto the floor until it was 0.25 m up, and a lift came in with a snap).
     */
    @Test fun afterTheFirstMomentsASmallLiftShowsAtOnce() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180) // the detector reports a plank tipped (about 18 degrees, 4 Dec)
        val driver = CharacterDriver(rig, LimbFit.OWN)
        repeat(PLANK_SEAT_FRAMES + 2) { driver.pose(asLandmarks(forearmPlank(), tilt), null, front = false, planking = true, aspect = 1f) }
        val flat = driver.pose(asLandmarks(forearmPlank(), tilt), null, front = false, planking = true, aspect = 1f)!!.joints
        // held, the plank still rests on one floor: the balls of both feet and both forearms within 2 cm of it
        val floor = floorUnder(flat, rig.floorHeight)!!
        for (t in listOf(HumanJoint.L_TOE, HumanJoint.R_TOE)) assertEquals(floor, flat.getValue(t).y - rig.floorHeight, 0.02, "$t on the floor")
        for (e in listOf(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW)) assertEquals(floor, flat.getValue(e).y - PLANK_ELBOW_HEIGHT, 0.02, "$e on the floor")
        val lifted = driver.pose(asLandmarks(forearmPlank(leftLegLift = -0.08), tilt), null, front = false, planking = true, aspect = 1f)!!.joints
        val lift = lifted.getValue(HumanJoint.L_TOE).y - lifted.getValue(HumanJoint.R_TOE).y
        assertTrue(lift > 0.04, "a 7 cm lift shows: $lift")
    }

    /**
     * Once the ground is held, a foot the picture shows down is planted, whatever depth the detector gave it: it read a planted foot
     * 5-11 cm in the air (13 Dec log; the camera frames showed both toes on the rug). Here the detector puts one ankle 7 cm high in
     * 3D while the picture keeps both toes level.
     */
    @Test fun aFootThePictureShowsDownIsPlanted() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val driver = CharacterDriver(rig, LimbFit.OWN)
        repeat(PLANK_SEAT_FRAMES + 2) { driver.pose(asLandmarks(forearmPlank(), tilt), null, front = false, planking = true, aspect = 1f) }
        val picture = asLandmarks(forearmPlank(), tilt)
        val high = forearmPlank().toMutableMap().also { it[HumanJoint.R_ANKLE] = it.getValue(HumanJoint.R_ANKLE) + Vec3(0.0, 0.07, 0.0) }
        val lms = asLandmarks(high, tilt).mapIndexed { i, l -> l.copy(x = picture[i].x, y = picture[i].y) } // 3D high, the picture level
        assertEquals(true, feetDownInPicture(lms, 1f))
        val j = driver.pose(lms, null, front = false, planking = true, aspect = 1f)!!.joints
        assertEquals(j.getValue(HumanJoint.L_TOE).y, j.getValue(HumanJoint.R_TOE).y, CONTACT_TOLERANCE + 1e-6, "both feet down")
    }

    /** The bend at the hips of [j], degrees from straight: shoulders' middle (chest), hips, ankles' middle. */
    private fun hipBend(j: Map<HumanJoint, Vec3>): Double {
        val hips = j.getValue(HumanJoint.HIPS)
        val chest = j[HumanJoint.CHEST] ?: Vec3.midpoint(j.getValue(HumanJoint.L_SHOULDER), j.getValue(HumanJoint.R_SHOULDER))
        val ankles = Vec3.midpoint(j.getValue(HumanJoint.L_ANKLE), j.getValue(HumanJoint.R_ANKLE))
        return 180 - kotlin.math.acos(((chest - hips).normalized() dot (ankles - hips).normalized()).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    /**
     * With heavy, the ground is calibrated once as the plank settles and then the body is drawn as the detector sees it, turned
     * and set on the floor: no limb is rebuilt or swung. Heavy's 3D bent at the hips as the picture did (17 Dec 26.28, high plank:
     * 21 and 21 degrees at 56.6 s), but the corrections straightened it and the feet floated (6-22 cm). Here a sag (the hips 7 cm
     * down, the elbows and toes where they were) keeps its bend, with the toes and elbows on the floor.
     */
    @Test fun withHeavyTheBodyIsDrawnAsSeenOnTheCalibratedGround() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val sag = forearmPlank().toMutableMap()
        for ((j, d) in listOf(HumanJoint.HIPS to 0.07, HumanJoint.L_HIP to 0.07, HumanJoint.R_HIP to 0.07, HumanJoint.L_KNEE to 0.035, HumanJoint.R_KNEE to 0.035)) {
            sag[j] = sag.getValue(j) - Vec3(0.0, d, 0.0)
        }
        val seen = hipBend(sag)
        // heavy's legs come rated low (0.04-0.4 in that run): seen as 0.2 here
        val legs = setOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)
        fun heavy(j: Map<HumanJoint, Vec3>) = asLandmarks(j, tilt).mapIndexed { i, l -> if (i in legs) l.copy(visibility = 0.2f) else l }
        val driver = CharacterDriver(rig, LimbFit.OWN).also { it.detector = "heavy" }
        repeat(PLANK_SEAT_FRAMES + 2) { driver.pose(heavy(forearmPlank()), null, front = false, planking = true, aspect = 1f) }
        val j = driver.pose(heavy(sag), null, front = false, planking = true, aspect = 1f)!!.joints
        // 3.5: the rules drew 17.9 degrees here against 14.9 seen (2.96 over); the limb fit (issue #16) draws 18.2, as it brings the
        // drawn toes from 0.7 to 0.3 cm off the floor the elbows give (1 Jan 2027)
        assertEquals(seen, hipBend(j), 3.5, "the sag as seen: $seen")
        val floor = floorUnder(j, rig.floorHeight)!!
        for (t in listOf(HumanJoint.L_TOE, HumanJoint.R_TOE)) assertEquals(floor, j.getValue(t).y - rig.floorHeight, 0.03, "$t on the floor")
        for (e in listOf(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW)) assertEquals(floor, j.getValue(e).y - PLANK_ELBOW_HEIGHT, 0.03, "$e on the floor")
    }

    /**
     * The screen redraws faster than the detector (60 Hz against 15-30): a redraw with the same landmarks is the same pose. The limb
     * fit (issue #16) once ran again on each redraw from its own last answer, so the body crept between detections.
     */
    @Test fun aRedrawIsTheSamePose() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val legs = setOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)
        fun heavy(j: Map<HumanJoint, Vec3>) = asLandmarks(j, tilt).mapIndexed { i, l -> if (i in legs) l.copy(visibility = 0.2f) else l }
        val driver = CharacterDriver(rig, LimbFit.OWN).also { it.detector = "heavy" }
        repeat(PLANK_SEAT_FRAMES + 2) { driver.pose(heavy(forearmPlank()), null, front = false, planking = true, aspect = 1f) }
        val sag = forearmPlank().toMutableMap().also { it[HumanJoint.L_KNEE] = it.getValue(HumanJoint.L_KNEE) - Vec3(0.0, 0.05, 0.0) }
        val lms = heavy(sag)
        val first = driver.pose(lms, null, front = false, planking = true, aspect = 1f)!!
        val again = driver.pose(lms, null, front = false, planking = true, aspect = 1f)!!
        for ((j, p) in first.joints) assertTrue((p - again.joints.getValue(j)).length < 1e-9, "$j moved on a redraw")
    }

    /**
     * The card replays what the session drew only if it keeps the points the detector was unsure of. A tester's plank (23 Dec,
     * iPhone, heavy) had the far elbow and wrist rated 0.01-0.02 and the knees and ankles 0.00-0.05 (past the picture's edge); the
     * recording dropped every point under 0.3, and the 3D driver posed 20 of its 242 plank frames, so the card drew no one. Replayed
     * with its dropped points put back from the file's 3D block: 242 of 242 (the far arm is what mattered; the legs and face changed
     * nothing). That plank can't be a fixture (a person's own recording), and this synthetic plank is posed with the far arm dropped
     * too, so here: unsure points (0.02), kept, are posed on every frame.
     */
    @Test fun aPlankIsPosedFromItsUnsurePoints() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val unsure = setOf(PoseIdx.R_ELBOW, PoseIdx.R_WRIST, PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE)
        val lms = asLandmarks(forearmPlank(), tilt).mapIndexed { i, l -> if (i in unsure) l.copy(visibility = 0.02f) else l }
        val driver = CharacterDriver(rig, LimbFit.OWN).also { it.detector = "heavy" }
        // a fresh list each frame, as the replay gives
        val posed = (0 until PLANK_SEAT_FRAMES + 10).count { driver.pose(lms.toList(), null, front = false, planking = true, aspect = 1f) != null }
        assertEquals(PLANK_SEAT_FRAMES + 10, posed)
    }

    /**
     * Heavy's depth for forearms on the floor wobbles: on 17 Dec 26.30 one fist was drawn lowest and the elbows 6-19 cm up, changing
     * every frame, and set on its lowest joint the body bounced at the shoulders. The forearms lie on the floor and the body's height
     * comes from its contacts (both elbows, the lower foot), steadied: with the fist's depth jumping 8 cm frame to frame, the
     * shoulders stay within 1.5 cm.
     */
    @Test fun withHeavyAForearmPlankDoesNotBounce() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val driver = CharacterDriver(rig, LimbFit.OWN).also { it.detector = "heavy" }
        repeat(PLANK_SEAT_FRAMES + 2) { driver.pose(asLandmarks(forearmPlank(), tilt), null, front = false, planking = true, aspect = 1f) }
        val heights = (0 until 12).map { k ->
            val frame = forearmPlank().toMutableMap()
            // the left fist 8 cm too deep on every other frame, and the elbows a centimetre or two off, as heavy reads them
            if (k % 2 == 0) frame[HumanJoint.L_WRIST] = frame.getValue(HumanJoint.L_WRIST) - Vec3(0.0, 0.08, 0.0)
            frame[HumanJoint.R_ELBOW] = frame.getValue(HumanJoint.R_ELBOW) + Vec3(0.0, if (k % 3 == 0) 0.02 else -0.01, 0.0)
            val j = driver.pose(asLandmarks(frame, tilt), null, front = false, planking = true, aspect = 1f)!!.joints
            (j.getValue(HumanJoint.L_SHOULDER).y + j.getValue(HumanJoint.R_SHOULDER).y) / 2 - floorUnder(j, rig.floorHeight)!!
        }
        assertTrue(heights.max() - heights.min() < 0.015, "the shoulders held: ${heights.map { formatFixed(it, 3) }}")
    }

    /** A high plank: the [forearmPlank]'s body with the arms straight down from the shoulders, the hands under them. */
    private fun highPlank(): Map<HumanJoint, Vec3> {
        val p = forearmPlank().toMutableMap()
        for (s in listOf("L", "R")) {
            val sh = p.getValue(HumanJoint.valueOf("${s}_SHOULDER"))
            p[HumanJoint.valueOf("${s}_ELBOW")] = Vec3(sh.x + 0.02, sh.y - 0.27, sh.z)
            p[HumanJoint.valueOf("${s}_WRIST")] = Vec3(sh.x + 0.04, sh.y - 0.52, sh.z)
        }
        return p
    }

    /**
     * A high plank (the arms straight: the picture's elbow at least [HIGH_PLANK_ELBOW_DEG]) rests on its hands, not its forearms: the
     * seating laid every plank's forearms on the floor and pinned the elbows to it (14 Dec demonstration, the high plank at 32-45 s).
     */
    @Test fun aHighPlankRestsOnItsHands() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val lms = asLandmarks(highPlank(), tilt)
        assertEquals(PlankType.HIGH, plankType(plankMetrics(lms, 1f)!!))
        val driver = CharacterDriver(rig, LimbFit.OWN)
        var pose: CharacterPose? = null
        repeat(PLANK_SEAT_FRAMES + PROP_SWITCH_FRAMES + 4) { pose = driver.pose(asLandmarks(highPlank(), tilt), null, front = false, planking = true, aspect = 1f) }
        val j = pose!!.joints
        val floor = floorUnder(j, rig.floorHeight)!!
        for (w in listOf(HumanJoint.L_WRIST, HumanJoint.R_WRIST)) assertEquals(floor, j.getValue(w).y - PLANK_WRIST_HEIGHT, 0.03, "$w: the hand on the floor")
        for (e in listOf(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW)) assertTrue(j.getValue(e).y - floor > 0.15, "$e up off the floor: ${j.getValue(e).y - floor}")
        for (s in listOf("L", "R")) {
            val sh = j.getValue(HumanJoint.valueOf("${s}_SHOULDER")); val el = j.getValue(HumanJoint.valueOf("${s}_ELBOW")); val wr = j.getValue(HumanJoint.valueOf("${s}_WRIST"))
            val bend = kotlin.math.acos(((sh - el).normalized() dot (wr - el).normalized()).coerceIn(-1.0, 1.0)) * 180 / PI
            assertTrue(bend > 150, "$s arm straight: $bend")
        }
    }

    /**
     * A knee plank: the [forearmPlank]'s arms and torso, each knee a kneecap ([PLANK_KNEE_HEIGHT]) over the forearms' floor, the
     * shins raised behind (the picture's knee about 100 degrees, as at 68-90 s on the 14 Dec 26.20 run).
     */
    private fun kneePlank(): Map<HumanJoint, Vec3> {
        val p = forearmPlank().toMutableMap()
        val floor = p.getValue(HumanJoint.L_ELBOW).y - PLANK_ELBOW_HEIGHT
        for (s in listOf("L", "R")) {
            val hip = p.getValue(HumanJoint.valueOf("${s}_HIP"))
            val thigh = (rig.rest.getValue(HumanJoint.L_KNEE) - rig.rest.getValue(HumanJoint.L_HIP)).length
            val ky = floor + PLANK_KNEE_HEIGHT
            val knee = Vec3(hip.x - kotlin.math.sqrt(thigh * thigh - (hip.y - ky) * (hip.y - ky)), ky, hip.z)
            val shin = Vec3(-kotlin.math.cos(40 * PI / 180), kotlin.math.sin(40 * PI / 180), 0.0) * 0.4
            p[HumanJoint.valueOf("${s}_KNEE")] = knee
            p[HumanJoint.valueOf("${s}_ANKLE")] = knee + shin
            p[HumanJoint.valueOf("${s}_TOE")] = knee + shin * 1.3
        }
        return p
    }

    private fun assertKneels(j: Map<HumanJoint, Vec3>) {
        val floor = floorUnder(j, rig.floorHeight)!!
        for (k in listOf(HumanJoint.L_KNEE, HumanJoint.R_KNEE)) assertEquals(floor, j.getValue(k).y - PLANK_KNEE_HEIGHT, 0.03, "$k on the floor")
        for (e in listOf(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW)) assertEquals(floor, j.getValue(e).y - PLANK_ELBOW_HEIGHT, 0.03, "$e on the floor")
        for (t in listOf(HumanJoint.L_TOE, HumanJoint.R_TOE)) assertTrue(j.getValue(t).y - rig.floorHeight >= floor - 0.01, "$t not under the floor")
    }

    /**
     * A knee plank rests on its forearms and its knees, not its toes: the seating put every plank's toes on the floor, so a knee plank
     * was drawn as a full one (14 Dec 26.20 run, 68-90 s: typed knee, the drawn knees 20-25 cm up, the toes down).
     */
    @Test fun aKneePlankRestsOnItsKnees() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        assertEquals(PlankType.KNEE, plankType(plankMetrics(asLandmarks(kneePlank(), tilt), 1f)!!))
        val driver = CharacterDriver(rig, LimbFit.OWN)
        var pose: CharacterPose? = null
        repeat(PLANK_SEAT_FRAMES + PROP_SWITCH_FRAMES + 4) { pose = driver.pose(asLandmarks(kneePlank(), tilt), null, front = false, planking = true, aspect = 1f) }
        assertKneels(pose!!.joints)
    }

    /**
     * The detector's depth doesn't see the knees come down: on the 26.20 run its 3D knees stayed where a full plank's are while the
     * picture showed them on the rug. The picture's type decides: the body comes down onto the knees, the shins swing up off the floor.
     */
    @Test fun aKneePlankTheDetectorSeesStraightStillKneels() {
        val tilt = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), 15 * PI / 180)
        val picture = asLandmarks(kneePlank(), tilt)
        fun lms() = asLandmarks(forearmPlank(), tilt).mapIndexed { i, l -> l.copy(x = picture[i].x, y = picture[i].y) } // 3D straight, the picture kneeling
        val driver = CharacterDriver(rig, LimbFit.OWN)
        var pose: CharacterPose? = null
        repeat(PLANK_SEAT_FRAMES + PROP_SWITCH_FRAMES + 4) { pose = driver.pose(lms(), null, front = false, planking = true, aspect = 1f) }
        assertKneels(pose!!.joints)
    }

    @Test fun aPlankSettlesTheDrawnSkeletonOntoItsContacts() {
        // seated on the approximation the drawn skeleton's feet floated and its back elbow stood up (6 Dec log): the drawn one is
        // what must touch. A badly seen left leg, raised, and the forearms on the floor
        val pose = rig.poseFrom(forearmPlank(leftLegLift = -0.08), planking = true)
        val j = pose.joints // the drawn skeleton's joints (each carried by its bone's drawn node)
        val lt = j.getValue(HumanJoint.L_TOE); val rt = j.getValue(HumanJoint.R_TOE)
        val le = j.getValue(HumanJoint.L_ELBOW); val re = j.getValue(HumanJoint.R_ELBOW)
        assertEquals(lt.y, rt.y, CONTACT_TOLERANCE + 1e-6) // both feet down
        assertEquals(le.y, re.y, CONTACT_TOLERANCE + 1e-6) // both elbows down
        assertEquals(minOf(lt.y, rt.y) - rig.floorHeight, minOf(le.y, re.y) - PLANK_ELBOW_HEIGHT, CONTACT_TOLERANCE + 1e-6) // on one floor
        // and they are the drawn ones: the elbow is the drawn forearm bone's start (where this rig's rest elbow is)
        assertTrue((rig.nodeOrigins(pose).getValue("CC_Base_R_Forearm") - re).length < 1e-6)
    }

    @Test fun inAPlankTheToesBendFlatOntoTheFloorPointingTowardsTheHead() {
        // the rest pose laid face down along +X (head at +X)
        val lie = Quat.axisAngle(Vec3(0.0, 0.0, 1.0), -PI / 2)
        val laid = rig.rest.mapValues { (_, v) -> lie.rotate(v) }
        // and on their toes, as in a plank: the ankle bent so each foot points down and a little towards the head, heels up
        val plank = laid + listOf("L", "R").associate { s ->
            HumanJoint.valueOf("${s}_TOE") to laid.getValue(HumanJoint.valueOf("${s}_ANKLE")) + Vec3(0.03, -0.1, 0.0)
        }
        val m = rig.matrices(rig.poseFrom(plank, hands = Hands.OPEN))
        val w = HashMap<String, DoubleArray>()
        for (b in rig.bones) { val l = m.getValue(b.name).map { it.toDouble() }.toDoubleArray(); w[b.name] = b.parent?.let { mat4Mul(w.getValue(it), l) } ?: l }
        for (s in listOf("L", "R")) {
            val t = w.getValue("CC_Base_${s}_ToeBase")
            val toe = Vec3(t[4], t[5], t[6]).normalized() // the toe bone's +Y in the world
            assertTrue(kotlin.math.abs(toe.y) < 0.05, "$s toe lies flat: $toe")
            assertTrue(toe.x > 0.9, "$s toe points towards the head: $toe")
        }
    }

    @Test fun shorterFingersAreShorterAndOpenHandsAreTheRig() {
        val open = worldOrigins(rig.matrices(rig.poseFrom(rig.rest, hands = Hands.OPEN, fingerLength = 0.8)))
        val first = (open.getValue("CC_Base_L_Index2") - open.getValue("CC_Base_L_Index1")).length
        assertEquals(0.05 * 0.8, first, 1e-6)
        val plain = worldOrigins(rig.matrices(rig.poseFrom(rig.rest, hands = Hands.OPEN, fingerLength = 1.0)))
        assertEquals(0.05, (plain.getValue("CC_Base_L_Index2") - plain.getValue("CC_Base_L_Index1")).length, 1e-6)
        assertTrue(PI > 0)
    }
}
