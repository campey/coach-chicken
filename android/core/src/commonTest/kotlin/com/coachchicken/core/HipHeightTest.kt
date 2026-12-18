package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hips on the floor from the hips' height (issue #26): the 3D points levelled by the phone's gravity ([LevelledBody]), real
 * rows from the 7 and 8 Dec runs (front camera, filmed from low by the head). Each joint: picture x y visibility, then the 3D
 * point (metres) wx wy wz.
 */
class HipHeightTest {
    private class Row(val aspect: Float, val up: Vec3, val landmarks: List<Landmark>) {
        val body get() = LevelledBody.of(landmarks, up, front = true)
    }

    private val index = mapOf(
        "lsho" to PoseIdx.L_SHOULDER, "rsho" to PoseIdx.R_SHOULDER, "lelb" to PoseIdx.L_ELBOW, "relb" to PoseIdx.R_ELBOW,
        "lwri" to PoseIdx.L_WRIST, "rwri" to PoseIdx.R_WRIST, "lhip" to PoseIdx.L_HIP, "rhip" to PoseIdx.R_HIP,
        "lkne" to PoseIdx.L_KNEE, "rkne" to PoseIdx.R_KNEE, "lank" to PoseIdx.L_ANKLE, "rank" to PoseIdx.R_ANKLE,
        "lear" to PoseIdx.L_EAR, "rear" to PoseIdx.R_EAR, "lfoot" to PoseIdx.L_FOOT_INDEX, "rfoot" to PoseIdx.R_FOOT_INDEX,
    )

    private fun row(aspect: Float, up: Vec3, vararg joints: String): Row {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        for (j in joints) {
            val p = j.split(' ')
            val n = p.drop(1).map { it.toDouble() }
            l[index.getValue(p[0])] = Landmark(n[0].toFloat(), n[1].toFloat(), n[2].toFloat(), world = Vec3(n[3], n[4], n[5]))
        }
        return Row(aspect, up, l)
    }

    private val hipsDown = listOf(
        // 7 Dec t=52015: hips on the floor, 21 of extension
        row(1.333f, Vec3(0.00, 0.97, 0.23),
            "lsho 0.243 0.453 1.00 -0.451 -0.187 -0.242",
            "rsho 0.225 0.527 0.99 -0.501 -0.143 0.028",
            "lelb 0.229 0.727 0.99 -0.460 0.051 -0.255",
            "relb 0.236 0.723 0.18 -0.469 0.071 0.063",
            "lwri 0.076 0.717 0.95 -0.650 0.094 -0.188",
            "rwri 0.092 0.709 0.31 -0.604 0.068 -0.028",
            "lhip 0.606 0.643 0.99 0.003 -0.027 -0.091",
            "rhip 0.581 0.662 0.96 -0.006 0.027 0.092",
            "lkne 0.878 0.685 0.82 0.334 -0.038 -0.019",
            "rkne 0.858 0.677 0.16 0.341 0.028 0.148",
            "lank 1.139 0.642 0.77 0.718 -0.068 0.070",
            "rank 1.097 0.658 0.18 0.700 -0.005 0.279",
            "lear 0.113 0.417 1.00 -0.595 -0.236 -0.208",
            "rear 0.092 0.461 1.00 -0.641 -0.191 -0.080",
            "lfoot 1.195 0.756 0.74 0.779 0.004 0.031",
            "rfoot 1.138 0.748 0.29 0.770 0.073 0.257",
        ),
        // 8 Dec t=33790: hips on the floor with only 15 of extension, which the angle rule lets through
        row(1.333f, Vec3(-0.01, 0.98, 0.18),
            "lsho 0.816 0.393 1.00 0.522 -0.190 0.039",
            "rsho 0.809 0.448 1.00 0.458 -0.116 -0.251",
            "lelb 0.798 0.536 0.25 0.520 -0.063 0.161",
            "relb 0.807 0.677 0.99 0.465 0.080 -0.256",
            "lwri 0.918 0.546 0.35 0.666 -0.006 0.213",
            "rwri 0.960 0.674 0.96 0.648 0.138 -0.199",
            "lhip 0.467 0.552 1.00 0.008 -0.009 0.085",
            "rhip 0.453 0.604 1.00 -0.008 0.009 -0.085",
            "lkne 0.221 0.578 0.70 -0.360 0.037 0.184",
            "rkne 0.196 0.654 0.98 -0.382 0.071 -0.031",
            "lank 0.032 0.567 0.73 -0.705 0.012 0.314",
            "rank -0.029 0.637 0.99 -0.759 0.056 0.074",
            "lear 0.945 0.387 1.00 0.665 -0.191 -0.079",
            "rear 0.934 0.389 1.00 0.616 -0.179 -0.209",
            "lfoot -0.003 0.655 0.80 -0.786 0.098 0.325",
            "rfoot -0.076 0.724 0.97 -0.848 0.121 0.062",
        ),
    )
    private val goodHolds = listOf(
        // 7 Dec t=75188: a good hold, its hips at their lowest
        row(1.333f, Vec3(0.00, 0.97, 0.23),
            "lsho 0.165 0.476 1.00 -0.475 -0.087 -0.247",
            "rsho 0.168 0.446 1.00 -0.500 -0.161 0.023",
            "lelb 0.221 0.750 0.98 -0.444 0.142 -0.214",
            "relb 0.228 0.668 0.17 -0.454 0.043 0.120",
            "lwri 0.082 0.736 0.89 -0.595 0.155 -0.087",
            "rwri 0.095 0.705 0.23 -0.612 0.119 0.125",
            "lhip 0.571 0.612 0.99 0.002 0.012 -0.101",
            "rhip 0.553 0.585 0.98 -0.003 -0.012 0.102",
            "lkne 0.815 0.673 0.89 0.338 0.044 0.016",
            "rkne 0.780 0.635 0.31 0.339 0.019 0.205",
            "lank 1.061 0.657 0.85 0.718 0.035 0.140",
            "rank 0.999 0.635 0.37 0.703 0.007 0.346",
            "lear 0.036 0.437 1.00 -0.628 -0.119 -0.197",
            "rear 0.030 0.453 1.00 -0.655 -0.148 -0.070",
            "lfoot 1.104 0.788 0.78 0.768 0.129 0.144",
            "rfoot 1.035 0.752 0.43 0.746 0.104 0.358",
        ),
        // 8 Dec t=39944: a good hold, the lowest hips of them
        row(1.333f, Vec3(-0.01, 0.98, 0.18),
            "lsho 0.807 0.364 1.00 0.511 -0.141 0.082",
            "rsho 0.835 0.433 1.00 0.502 -0.066 -0.213",
            "lelb 0.774 0.573 0.40 0.505 0.065 0.192",
            "relb 0.828 0.695 0.98 0.510 0.171 -0.185",
            "lwri 0.903 0.601 0.39 0.660 0.119 0.219",
            "rwri 0.961 0.679 0.91 0.689 0.197 -0.081",
            "lhip 0.438 0.494 1.00 -0.001 -0.017 0.080",
            "rhip 0.434 0.561 1.00 0.002 0.017 -0.080",
            "lkne 0.190 0.530 0.66 -0.368 0.040 0.200",
            "rkne 0.165 0.601 0.97 -0.376 0.082 -0.016",
            "lank -0.005 0.512 0.67 -0.686 0.016 0.309",
            "rank -0.063 0.567 0.98 -0.727 0.049 0.082",
            "lear 0.943 0.398 1.00 0.673 -0.128 -0.023",
            "rear 0.944 0.403 1.00 0.653 -0.100 -0.160",
            "lfoot -0.066 0.587 0.73 -0.781 0.083 0.308",
            "rfoot -0.133 0.619 0.95 -0.833 0.084 0.074",
        ),
    )

    @Test fun hipsOnTheFloorAreLow() = hipsDown.forEach {
        val share = it.body!!.heightShare(HumanJoint.HIPS, of = HumanJoint.CHEST)!!
        assertTrue(share < 0.56, "hips at $share of the shoulders' height")
    }

    @Test fun goodHoldsKeepTheirHipsUp() = goodHolds.forEach {
        val share = it.body!!.heightShare(HumanJoint.HIPS, of = HumanJoint.CHEST)!!
        assertTrue(share > 0.66, "hips at $share of the shoulders' height")
    }

    @Test fun hipsOnTheFloorAreNotAPlank() = hipsDown.forEach {
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(it.landmarks, it.aspect, body = it.body))
    }

    @Test fun goodHoldsStayPerfect() = goodHolds.forEach {
        assertEquals(PlankGrade.PERFECT, gradePlank(it.landmarks, it.aspect, body = it.body))
    }

    /**
     * A high plank's hips sit lower against its shoulders by nature (up on straight arms): 16 Dec 26.24 t=48331, a good high plank
     * (the camera frame at 47.9 s, the feet in the picture; 12 of extension), read 0.61 and paused at 49.7 s. Over every log, good
     * high planks read down to 0.45, and every high-plank drop under that the angle already caught, so the height is a forearm
     * plank's check.
     */
    @Test fun aHighPlanksHipsAreNotJudgedByHeight() {
        val r = row(1.333f, Vec3(-0.06, 0.98, 0.17),
            "lsho 0.801 0.261 1.00 0.449 -0.175 -0.028",
            "rsho 0.792 0.212 1.00 0.464 -0.200 -0.230",
            "lelb 0.769 0.471 0.16 0.423 0.044 0.016",
            "relb 0.785 0.460 0.95 0.419 0.086 -0.318",
            "lwri 0.790 0.666 0.15 0.433 0.283 0.043",
            "rwri 0.821 0.697 0.79 0.476 0.277 -0.311",
            "lhip 0.498 0.443 1.00 0.013 -0.003 0.111",
            "rhip 0.476 0.426 1.00 -0.006 0.002 -0.110",
            "lkne 0.303 0.535 0.11 -0.362 0.115 0.240",
            "rkne 0.287 0.549 0.77 -0.301 0.144 0.025",
            "lank 0.151 0.563 0.18 -0.650 0.175 0.421",
            "rank 0.093 0.566 0.87 -0.696 0.160 0.200",
            "lear 0.927 0.260 1.00 0.591 -0.181 -0.214",
            "rear 0.911 0.178 1.00 0.500 -0.239 -0.319",
            "lfoot 0.162 0.642 0.40 -0.643 0.228 0.468",
            "rfoot 0.098 0.681 0.83 -0.651 0.249 0.138",
        )
        val m = plankMetrics(r.landmarks, r.aspect, body = r.body)!!
        assertEquals(PlankType.HIGH, plankType(m))
        assertTrue(m.hipHeight!! < PlankTolerances().okHipHeight, "it does read low: ${m.hipHeight}")
        assertTrue(gradePlank(r.landmarks, r.aspect, body = r.body) != PlankGrade.NOT_PLANK)
    }

    /**
     * A straight body the 3D reads a little low: the hips don't sag at the angle, so the height alone doesn't fail it. 17 Dec
     * 0.8.0-26.27 (the cat run) t=35942: 5 of extension, the hips at 0.57 of the shoulders' height, a good plank in the camera
     * frame at 35.5 s, warned for 0.4 s on the height alone.
     */
    @Test fun aStraightBodyIsNotFailedByItsHeightAlone() {
        val r = row(1.333f, Vec3(0.00, 0.97, 0.25),
            "lsho 0.722 0.531 1.00 0.496 -0.100 0.042",
            "rsho 0.696 0.505 1.00 0.488 -0.152 -0.114",
            "lelb 0.728 0.728 0.28 0.558 0.086 0.088",
            "relb 0.691 0.761 0.97 0.479 0.105 -0.199",
            "lwri 0.870 0.722 0.47 0.730 0.099 0.132",
            "rwri 0.869 0.750 0.97 0.658 0.073 -0.179",
            "lhip 0.386 0.657 0.99 0.010 0.013 0.096",
            "rhip 0.373 0.638 0.99 -0.002 -0.013 -0.095",
            "lkne 0.130 0.682 0.03 -0.380 0.037 0.102",
            "rkne 0.117 0.709 0.37 -0.334 0.064 -0.091",
            "lank -0.117 0.658 0.02 -0.752 0.022 0.230",
            "rank -0.130 0.650 0.21 -0.750 -0.030 0.032",
            "lear 0.832 0.519 1.00 0.616 -0.132 -0.130",
            "rear 0.805 0.453 1.00 0.508 -0.208 -0.204",
            "lfoot -0.138 0.730 0.04 -0.789 0.066 0.282",
            "rfoot -0.153 0.725 0.17 -0.750 0.015 -0.008",
        )
        val m = plankMetrics(r.landmarks, r.aspect, body = r.body)!!
        assertTrue(m.hipHeight!! < PlankTolerances().okHipHeight && -m.hipFlexionDeg < PlankTolerances().minHeightSagDeg, "low, but straight: $m")
        assertTrue(gradePlank(r.landmarks, r.aspect, body = r.body) != PlankGrade.NOT_PLANK)
    }

    /** 8 Dec t=33790: the hips are down, but at 15 of extension the angle alone lets it through. */
    @Test fun theHeightCatchesADropTheAngleMisses() {
        val r = hipsDown[1]
        assertEquals(PlankGrade.OK, gradePlank(r.landmarks, r.aspect))
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(r.landmarks, r.aspect, body = r.body))
    }

    /** With the legs out of the picture the angle can't see a sag at all (it is measured to the hip itself); the height still can. */
    @Test fun theHeightSeesASagWithTheLegsOutOfThePicture() {
        val r = hipsDown[1]
        val noLegs = r.landmarks.mapIndexed { i, l ->
            if (i in listOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE)) l.copy(visibility = 0f) else l
        }
        assertEquals('H', plankMetrics(noLegs, r.aspect)!!.lower)
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(noLegs, r.aspect, body = LevelledBody.of(noLegs, r.up, front = true)))
    }

    @Test fun withoutGravityThereIsNoHeight() {
        val r = goodHolds[0]
        assertNull(LevelledBody.of(r.landmarks, null, front = true))
        assertNull(plankMetrics(r.landmarks, r.aspect)!!.hipHeight)
    }

    @Test fun withoutThe3dPointsThereIsNoHeight() {
        val r = goodHolds[0]
        assertNull(LevelledBody.of(r.landmarks.map { it.copy(world = null) }, r.up, front = true))
    }

    @Test fun theFloorIsUnderTheLowestJoint() {
        val body = assertNotNull(goodHolds[0].body)
        assertEquals(0.0, body.joints.keys.minOf { body.height(it)!! }, 1e-9)
    }
}
