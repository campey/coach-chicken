package com.coachchicken.core

import kotlin.math.PI
import kotlin.math.acos
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The feet's roll, from the heels. Each foot was aimed ankle to toe, and how it turned about that line was carried over from the
 * shin, so nothing said which way the sole faced: on 25 Dec (0.9.3-34.1, heavy, a forearm plank on the toes) the drawn feet were
 * rolled 27 (far foot) and 51 degrees (near foot) off the heels' reading on every plank frame (26-28 and 47-54 for 10-90% of 447),
 * and the near foot looked twisted onto its side. The heels are among the detector's surest leg points (near 0.94, far 0.67, where
 * the far ankle was 0.27 and the far knee 0.09), so the foot turns about the ankle-to-toe line until "up the heel" (ankle minus
 * heel) is up its back.
 */
class FeetTest {
    // a standing figure, feet flat and forward (+x), as a rig's rest pose is
    private val rest = mapOf(
        HumanJoint.HIPS to Vec3(0.0, 1.0, 0.0), HumanJoint.CHEST to Vec3(0.0, 1.4, 0.0), HumanJoint.HEAD to Vec3(0.0, 1.65, 0.0),
        HumanJoint.L_SHOULDER to Vec3(0.0, 1.4, 0.18), HumanJoint.R_SHOULDER to Vec3(0.0, 1.4, -0.18),
        HumanJoint.L_ELBOW to Vec3(0.0, 1.13, 0.2), HumanJoint.R_ELBOW to Vec3(0.0, 1.13, -0.2),
        HumanJoint.L_WRIST to Vec3(0.0, 0.88, 0.2), HumanJoint.R_WRIST to Vec3(0.0, 0.88, -0.2),
        HumanJoint.L_HIP to Vec3(0.0, 1.0, 0.1), HumanJoint.R_HIP to Vec3(0.0, 1.0, -0.1),
        HumanJoint.L_KNEE to Vec3(0.0, 0.55, 0.1), HumanJoint.R_KNEE to Vec3(0.0, 0.55, -0.1),
        HumanJoint.L_ANKLE to Vec3(0.0, 0.08, 0.1), HumanJoint.R_ANKLE to Vec3(0.0, 0.08, -0.1),
        HumanJoint.L_TOE to Vec3(0.14, 0.02, 0.1), HumanJoint.R_TOE to Vec3(0.14, 0.02, -0.1),
    )

    /** The fixture's rows as the detector's landmarks (3D only, as the 3D character reads them). */
    private fun rows(): List<List<Landmark>> {
        val lines = readFixture("heels_forearm_plank.csv").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val header = lines.first().split(',')
        val names = mapOf(PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb", PoseIdx.R_ELBOW to "relb",
            PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip", PoseIdx.L_KNEE to "lkne",
            PoseIdx.R_KNEE to "rkne", PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank", PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear",
            PoseIdx.L_FOOT_INDEX to "lfoot", PoseIdx.R_FOOT_INDEX to "rfoot", PoseIdx.NOSE to "nose", PoseIdx.L_HEEL to "lheel", PoseIdx.R_HEEL to "rheel")
        return lines.drop(1).map { line ->
            val row = line.split(',')
            fun d(c: String) = row[header.indexOf(c)].toDouble()
            List(PoseIdx.COUNT) { i ->
                val n = names[i] ?: return@List Landmark(0f, 0f, 0f)
                Landmark(0.5f, 0.5f, 0.9f, world = Vec3(d("${n}_wx"), d("${n}_wy"), d("${n}_wz")))
            }
        }
    }

    /** How far (degrees) the foot [bone], turned by [deltas], is rolled from the heel's reading in [measured]. */
    private fun rollOff(deltas: Map<HumanBone, Quat>, measured: Map<HumanJoint, Vec3>, bone: HumanBone, ankle: HumanJoint, toe: HumanJoint, heel: HumanJoint): Double {
        val axis = (measured.getValue(toe) - measured.getValue(ankle)).normalized()
        val want = (measured.getValue(ankle) - measured.getValue(heel)).perpendicularTo(axis).normalized()
        val have = deltas.getValue(bone).rotate(Vec3(0.0, 1.0, 0.0)).perpendicularTo(axis).normalized() // the rest foot's up: its sole is flat
        return acos((want dot have).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    @Test fun eachFootRollsAsItsHeelSays() {
        for (lms in rows()) {
            val measured = jointsFromWorldLandmarks(lms)
            val deltas = retarget(rest, measured)
            val l = rollOff(deltas, measured, HumanBone.L_FOOT, HumanJoint.L_ANKLE, HumanJoint.L_TOE, HumanJoint.L_HEEL)
            val r = rollOff(deltas, measured, HumanBone.R_FOOT, HumanJoint.R_ANKLE, HumanJoint.R_TOE, HumanJoint.R_HEEL)
            assertTrue(l < 3.0 && r < 3.0, "rolled off the heels: left $l, right $r degrees")
        }
    }

    /** Without a heel (planks and logs from before heels were read) the foot is aimed as before, ankle to toe. */
    @Test fun withoutAHeelTheFootIsAimedAsBefore() {
        val lms = rows().first()
        val noHeels = lms.mapIndexed { i, l -> if (i == PoseIdx.L_HEEL || i == PoseIdx.R_HEEL) Landmark(0f, 0f, 0f) else l }
        val measured = jointsFromWorldLandmarks(noHeels)
        val deltas = retarget(rest, measured)
        val drawn = deltas.getValue(HumanBone.L_FOOT).rotate(rest.getValue(HumanJoint.L_TOE) - rest.getValue(HumanJoint.L_ANKLE)).normalized()
        val seen = (measured.getValue(HumanJoint.L_TOE) - measured.getValue(HumanJoint.L_ANKLE)).normalized()
        assertTrue(acos((drawn dot seen).coerceIn(-1.0, 1.0)) * 180 / PI < 0.5)
    }
}

/** The heel goes where its foot goes: moved with the shin, and not trusted once the foot is rebuilt. */
class HeelFollowsTheFootTest {
    @Test fun aLiftedShinCarriesItsHeel() {
        val m = mutableMapOf(
            HumanJoint.L_KNEE to Vec3(0.0, 0.05, 0.1), HumanJoint.R_KNEE to Vec3(0.0, 0.05, -0.1),
            HumanJoint.L_ANKLE to Vec3(0.4, -0.02, 0.1), HumanJoint.L_TOE to Vec3(0.45, -0.1, 0.1), HumanJoint.L_HEEL to Vec3(0.43, 0.02, 0.1),
        )
        val before = m.toMap()
        liftShins(m, 0.12)
        assertTrue(m.getValue(HumanJoint.L_ANKLE) != before.getValue(HumanJoint.L_ANKLE), "the shin swung up")
        // the foot moved rigidly: the heel kept its place relative to the ankle and toe
        for ((a, b) in listOf(HumanJoint.L_HEEL to HumanJoint.L_ANKLE, HumanJoint.L_HEEL to HumanJoint.L_TOE)) {
            val was = (before.getValue(a) - before.getValue(b)).length; val now = (m.getValue(a) - m.getValue(b)).length
            assertTrue(kotlin.math.abs(was - now) < 1e-9, "$a to $b: $was, now $now")
        }
    }

    @Test fun aHeelIsUnreliableWhenItsFootIs() {
        fun lms(edit: (MutableList<Landmark>) -> Unit) = MutableList(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 0.9f) }.also(edit)
        assertTrue(HumanJoint.L_HEEL !in unreliableJoints(lms { }))
        assertTrue(HumanJoint.L_HEEL in unreliableJoints(lms { it[PoseIdx.L_HEEL] = Landmark(0.5f, 0.5f, 0.05f) }), "unsure")
        assertTrue(HumanJoint.L_HEEL in unreliableJoints(lms { it[PoseIdx.L_HEEL] = Landmark(1.5f, 0.5f, 0.9f) }), "far past the edge")
        assertTrue(HumanJoint.L_HEEL in unreliableJoints(lms { it[PoseIdx.L_ANKLE] = Landmark(1.2f, 0.5f, 0.9f) }), "its ankle rebuilt")
        assertTrue(HumanJoint.L_HEEL in unreliableJoints(lms { it[PoseIdx.L_FOOT_INDEX] = Landmark(0.5f, 0.5f, 0.05f) }), "its toe rebuilt")
        assertTrue(HumanJoint.R_HEEL !in unreliableJoints(lms { it[PoseIdx.L_ANKLE] = Landmark(1.2f, 0.5f, 0.9f) }), "the other foot is its own")
    }

    /**
     * A heel just past the picture's edge that the detector is sure of counts, as a leg point does in the grading
     * ([PlankTolerances.offFrameMinVisibility], [PlankTolerances.offFrameMargin]). On 26 Dec (0.9.3-34.1, heavy) the feet were at the
     * picture's left edge: the near heel 0-15% past it (median 4%) on 470 of 502 plank frames, rated 0.58-0.65, with the same shape
     * as heels inside the picture (4 cm to the ankle, 10-11 to the toe, 8 above the toe); the far heel past it was rated 0.22.
     */
    @Test fun aSureHeelJustPastTheEdgeCounts() {
        fun lms(edit: (MutableList<Landmark>) -> Unit) = MutableList(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 0.9f) }.also(edit)
        assertTrue(HumanJoint.R_HEEL !in unreliableJoints(lms { it[PoseIdx.R_HEEL] = Landmark(-0.04f, 0.65f, 0.6f) }, 0.1f), "sure, 4% past")
        assertTrue(HumanJoint.L_HEEL in unreliableJoints(lms { it[PoseIdx.L_HEEL] = Landmark(-0.04f, 0.65f, 0.22f) }, 0.1f), "unsure, past")
        assertTrue(HumanJoint.L_HEEL !in unreliableJoints(lms { it[PoseIdx.L_HEEL] = Landmark(0.1f, 0.65f, 0.22f) }, 0.1f), "unsure but inside: heavy's 0.1")
    }
}
