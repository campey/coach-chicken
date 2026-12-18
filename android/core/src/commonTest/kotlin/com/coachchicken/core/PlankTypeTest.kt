package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The plank's type: forearm, high (arms straight) or knee (knees down), all planks (the owner, 14 Dec). Real rows from the 14 Dec
 * demonstration (0.8.0-26.17, front camera, landscape): forearm 16-31 s, high 32-45 s, knee on the forearms 47-81 s. Each joint:
 * picture x y visibility.
 */
class PlankTypeTest {
    private val aspect = 1.333f
    private val index = mapOf(
        "lsho" to PoseIdx.L_SHOULDER, "rsho" to PoseIdx.R_SHOULDER, "lelb" to PoseIdx.L_ELBOW, "relb" to PoseIdx.R_ELBOW,
        "lwri" to PoseIdx.L_WRIST, "rwri" to PoseIdx.R_WRIST, "lhip" to PoseIdx.L_HIP, "rhip" to PoseIdx.R_HIP,
        "lkne" to PoseIdx.L_KNEE, "rkne" to PoseIdx.R_KNEE, "lank" to PoseIdx.L_ANKLE, "rank" to PoseIdx.R_ANKLE,
        "lfoot" to PoseIdx.L_FOOT_INDEX, "rfoot" to PoseIdx.R_FOOT_INDEX,
    )
    private fun row(vararg joints: String): List<Landmark> {
        val l = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        for (j in joints) { val p = j.split(' '); l[index.getValue(p[0])] = Landmark(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) }
        return l
    }

    private val forearm = listOf(
        // 14 Dec t=19862: forearm
        row("lsho 0.724 0.546 1.00", "rsho 0.738 0.601 1.00", "lelb 0.703 0.731 0.37", "relb 0.729 0.826 0.95", "lwri 0.860 0.751 0.34", "rwri 0.881 0.802 0.87", "lhip 0.378 0.614 1.00", "rhip 0.367 0.637 1.00", "lkne 0.166 0.683 0.46", "rkne 0.126 0.722 0.87", "lank 0.064 0.618 0.35", "rank -0.005 0.647 0.83", "lfoot 0.028 0.638 0.41", "rfoot -0.067 0.666 0.80"),
        // 14 Dec t=27906: forearm
        row("lsho 0.779 0.557 1.00", "rsho 0.792 0.558 1.00", "lelb 0.765 0.752 0.45", "relb 0.797 0.810 0.96", "lwri 0.898 0.755 0.46", "rwri 0.925 0.795 0.88", "lhip 0.440 0.646 1.00", "rhip 0.440 0.646 1.00", "lkne 0.213 0.687 0.68", "rkne 0.203 0.699 0.91", "lank 0.011 0.679 0.60", "rank -0.014 0.705 0.91", "lfoot -0.038 0.741 0.64", "rfoot -0.075 0.759 0.88"),
    )
    private val high = listOf(
        // 14 Dec t=39960: high
        row("lsho 0.717 0.365 1.00", "rsho 0.746 0.360 1.00", "lelb 0.692 0.595 0.58", "relb 0.767 0.601 0.99", "lwri 0.731 0.793 0.64", "rwri 0.841 0.820 0.98", "lhip 0.428 0.536 1.00", "rhip 0.432 0.535 1.00", "lkne 0.211 0.654 0.44", "rkne 0.189 0.666 0.94", "lank 0.036 0.658 0.43", "rank -0.019 0.690 0.96", "lfoot -0.009 0.731 0.58", "rfoot -0.079 0.747 0.95"),
        // 14 Dec t=42895: high
        row("lsho 0.722 0.383 1.00", "rsho 0.741 0.357 1.00", "lelb 0.707 0.595 0.57", "relb 0.760 0.593 0.99", "lwri 0.737 0.790 0.62", "rwri 0.836 0.816 0.97", "lhip 0.432 0.539 1.00", "rhip 0.425 0.524 1.00", "lkne 0.232 0.631 0.47", "rkne 0.194 0.639 0.94", "lank 0.066 0.624 0.41", "rank -0.008 0.677 0.96", "lfoot 0.021 0.681 0.54", "rfoot -0.066 0.717 0.94"),
    )
    private val knee = listOf(
        // 14 Dec t=62091: knee
        row("lsho 0.773 0.552 1.00", "rsho 0.777 0.573 1.00", "lelb 0.762 0.777 0.46", "relb 0.774 0.832 0.98", "lwri 0.905 0.766 0.53", "rwri 0.920 0.800 0.95", "lhip 0.426 0.651 1.00", "rhip 0.412 0.689 1.00", "lkne 0.190 0.756 0.59", "rkne 0.166 0.794 0.97", "lank 0.048 0.678 0.53", "rank -0.023 0.685 0.97", "lfoot -0.023 0.730 0.60", "rfoot -0.110 0.712 0.94"),
        // 14 Dec t=56982: knee
        row("lsho 0.762 0.531 0.99", "rsho 0.779 0.572 1.00", "lelb 0.753 0.757 0.31", "relb 0.782 0.831 0.97", "lwri 0.917 0.767 0.35", "rwri 0.941 0.795 0.87", "lhip 0.440 0.655 0.99", "rhip 0.433 0.719 1.00", "lkne 0.221 0.737 0.40", "rkne 0.164 0.788 0.96", "lank 0.111 0.654 0.38", "rank 0.007 0.673 0.96", "lfoot 0.064 0.686 0.49", "rfoot -0.059 0.689 0.94"),
        // 14 Dec t=74852: knee
        row("lsho 0.767 0.553 1.00", "rsho 0.776 0.593 1.00", "lelb 0.727 0.755 0.29", "relb 0.774 0.840 0.97", "lwri 0.842 0.768 0.36", "rwri 0.929 0.798 0.92", "lhip 0.416 0.636 1.00", "rhip 0.405 0.686 1.00", "lkne 0.175 0.757 0.58", "rkne 0.166 0.812 0.97", "lank -0.024 0.677 0.55", "rank -0.067 0.688 0.96", "lfoot -0.100 0.738 0.62", "rfoot -0.156 0.729 0.94"),
    )

    // 14 Dec, 0.8.0-26.19, 77-88 s: lying flat on the floor, the head on the hands. Graded OK: the elbows were below the shoulders,
    // the body straight, the hips at 0.67-0.75 of the shoulders' height. The arms gave it away: folded back under the head
    private val lyingFlat = listOf(
        // 14 Dec t=80074: lying flat, the head on the hands
        row("lsho 0.862 0.563 1.00", "rsho 0.881 0.609 1.00", "lelb 0.751 0.647 0.23", "relb 0.760 0.726 0.86", "lwri 0.847 0.676 0.22", "rwri 0.879 0.743 0.70", "lhip 0.510 0.642 0.99", "rhip 0.508 0.688 1.00", "lkne 0.257 0.652 0.51", "rkne 0.241 0.710 0.88", "lank 0.072 0.625 0.52", "rank 0.018 0.650 0.92", "lfoot 0.007 0.690 0.61", "rfoot -0.072 0.695 0.89"),
        // 14 Dec t=84979: lying flat, the head on the hands
        row("lsho 0.859 0.562 1.00", "rsho 0.867 0.622 1.00", "lelb 0.750 0.651 0.14", "relb 0.762 0.730 0.94", "lwri 0.877 0.679 0.16", "rwri 0.913 0.728 0.78", "lhip 0.507 0.645 0.99", "rhip 0.503 0.699 1.00", "lkne 0.242 0.664 0.45", "rkne 0.228 0.717 0.91", "lank 0.040 0.622 0.48", "rank 0.002 0.642 0.95", "lfoot -0.035 0.682 0.59", "rfoot -0.085 0.680 0.92"),
    )

    private fun typeOf(l: List<Landmark>) = plankType(plankMetrics(l, aspect)!!)

    /** Lying flat with the head on the hands is no plank: the elbow folds to 33-54 degrees, where every plank read 55 or more. */
    @Test fun lyingFlatOnFoldedArmsIsNotAPlank() = lyingFlat.forEach {
        assertTrue(plankMetrics(it, aspect)!!.elbowAngleDeg!! < PlankTolerances().minElbowBendDeg)
        assertEquals(PlankGrade.NOT_PLANK, gradePlank(it, aspect))
    }

    /** A knee plank's hips sit low against its shoulders (0.56 at 73 s): the hip-height check is for a full plank's hips on the floor. */
    @Test fun aKneePlanksLowHipsStillCount() = knee.forEach {
        val m = plankMetrics(it, aspect)!!.copy(hipHeight = 0.56)
        assertEquals(PoseReading.PLANK, gradeMetrics(m).reading)
    }

    @Test fun aForearmPlank() = forearm.forEach { assertEquals(PlankType.FOREARM, typeOf(it)) }

    @Test fun aHighPlankHasItsArmsStraight() = high.forEach { assertEquals(PlankType.HIGH, typeOf(it)) }

    @Test fun aKneePlankHasItsKneesDown() = knee.forEach { assertEquals(PlankType.KNEE, typeOf(it)) }

    /** All three are planks. A knee plank's body line runs to the knee, its contact: to the lifted ankle its hips read sagging. */
    @Test fun allThreeArePlanks() = (forearm + high + knee).forEach { assertEquals(PoseReading.PLANK, gradePlank(it, aspect).reading) }

    @Test fun aKneePlanksLineRunsToTheKnee() = knee.forEach { assertEquals('K', plankMetrics(it, aspect)!!.lower) }

    /** The type held steady: a second of the new one before it takes over; a flicker, or frames that aren't a plank, don't count. */
    // 17 Dec 0.8.0-26.26 (heavy on the GPU, front camera): a knee plank with the shins nearly flat, its knee at 149-153 against the
    // 150 limit; read as a forearm plank, its line to the ankle "sagged" 15-19 and it warned twice (73.3 s, 80.2 s)
    private val kneeAtTheLimit = row("lsho 0.723 0.354 1.00", "rsho 0.748 0.371 1.00", "lelb 0.696 0.600 0.52", "relb 0.715 0.643 0.99", "lwri 0.841 0.606 0.66", "rwri 0.865 0.619 0.98", "lhip 0.419 0.503 1.00", "rhip 0.419 0.534 1.00", "lkne 0.161 0.585 0.16", "rkne 0.146 0.632 0.87", "lank -0.051 0.535 0.18", "rank -0.089 0.556 0.83", "lfoot -0.110 0.605 0.33", "rfoot -0.116 0.634 0.78") // t=73875
    // ...and the same run a moment later, legs straight on the toes: a forearm plank, knee 169
    private val straightAfterKneeling = row("lsho 0.725 0.366 1.00", "rsho 0.751 0.370 1.00", "lelb 0.699 0.600 0.71", "relb 0.718 0.644 1.00", "lwri 0.840 0.596 0.77", "rwri 0.866 0.625 0.99", "lhip 0.423 0.465 1.00", "rhip 0.417 0.465 1.00", "lkne 0.150 0.503 0.13", "rkne 0.138 0.531 0.74", "lank -0.100 0.516 0.09", "rank -0.113 0.531 0.64", "lfoot -0.109 0.582 0.20", "rfoot -0.111 0.634 0.60") // t=75117
    // 13 Dec 0.8.0-26.14 t=25416: a hip drop in a full plank, 20 of extension, the knees near the floor (0.06) and the legs straight-ish (158)
    private val hipDrop = row("lsho 0.756 0.318 1.00", "rsho 0.769 0.337 1.00", "lelb 0.701 0.486 0.23", "relb 0.743 0.533 0.99", "lwri 0.827 0.514 0.37", "rwri 0.875 0.551 0.94", "lhip 0.469 0.457 1.00", "rhip 0.469 0.472 1.00", "lkne 0.245 0.508 0.48", "rkne 0.232 0.526 0.93", "lank 0.052 0.471 0.62", "rank 0.022 0.463 0.95", "lfoot 0.022 0.544 0.74", "rfoot -0.041 0.548 0.94")

    /** Once kneeling, a knee plank stays one until the knee opens past [KNEE_STAYS_BENT_DEG]: at the 150 limit it flickered and warned. */
    @Test fun aKneePlankStaysOneAtTheLimit() {
        assertEquals(PoseReading.NOT_PLANK, gradePlank(kneeAtTheLimit, aspect).reading) // taken alone, it reads as a sagging forearm plank
        assertEquals(PlankType.KNEE, plankType(plankMetrics(kneeAtTheLimit, aspect, kneeling = true)!!))
        assertEquals(PoseReading.PLANK, gradePlank(kneeAtTheLimit, aspect, kneeling = true).reading)
    }

    /** Straightening the legs leaves the knee plank at once, kneeling or not. */
    @Test fun straightLegsLeaveAKneePlank() {
        assertEquals(PlankType.FOREARM, plankType(plankMetrics(straightAfterKneeling, aspect, kneeling = true)!!))
    }

    /** A hip drop in a full plank never started as a knee plank, so it is still caught: only kneeling widens the knee's limit. */
    @Test fun aHipDropIsStillCaught() {
        assertEquals(PlankType.FOREARM, plankType(plankMetrics(hipDrop, aspect)!!))
        assertEquals(PoseReading.NOT_PLANK, gradePlank(hipDrop, aspect).reading)
    }

    // 16 Dec 0.8.0-26.24 (heavy on the GPU, front camera, the whole body in the picture) t=73411: a knee plank with the shins up (the
    // camera frame at 73.5 s). Heavy put the knee and ankle where the frame shows them but rated them 0.12 and 0.19, under the 0.3
    // lite's points need, so the legs were dropped and it was logged a forearm plank
    private val heavyKneePlank = row("lsho 0.052 0.267 0.99", "rsho 0.105 0.248 0.99", "lelb 0.116 0.523 0.52", "relb 0.194 0.483 0.02", "lwri -0.012 0.478 0.27", "rwri 0.042 0.476 0.03", "lhip 0.413 0.356 0.99", "rhip 0.416 0.357 1.00", "lkne 0.676 0.497 0.12", "rkne 0.668 0.465 0.01", "lank 0.940 0.416 0.19", "rank 0.920 0.403 0.01", "lfoot 0.983 0.559 0.21", "rfoot 0.973 0.517 0.03")

    /** Heavy's legs count from a confidence of 0.1 ([PlankTolerances.forDetector]); lite's from 0.3, as before. */
    @Test fun heavysUnsureLegsStillCount() {
        val heavy = PlankTolerances.forDetector("heavy")
        val m = plankMetrics(heavyKneePlank, aspect, heavy.minVisibility, heavy.offFrameMinVisibility, heavy.offFrameMargin, legMinVisibility = heavy.legMinVisibility)!!
        assertEquals('K', m.lower)
        assertEquals(PlankType.KNEE, plankType(m))
        assertEquals(PoseReading.PLANK, gradePlank(heavyKneePlank, aspect, heavy).reading)
        assertEquals('H', plankMetrics(heavyKneePlank, aspect)!!.lower) // lite's limit: the legs are dropped
        assertEquals(PlankTolerances(), PlankTolerances.forDetector("lite"))
    }

    @Test fun theSteadyTypeTakesASecondToChange() {
        val f = PlankTypeFilter(holdMs = 1000)
        assertTrue(f.update(0, PlankType.FOREARM))
        assertEquals(false, f.update(100, PlankType.HIGH)) // a flicker...
        assertEquals(false, f.update(200, PlankType.FOREARM)) // ...gone
        assertEquals(false, f.update(300, PlankType.HIGH))
        assertEquals(false, f.update(800, null)) // not a plank frame: no change either way
        assertEquals(false, f.update(1200, PlankType.HIGH))
        assertEquals(PlankType.FOREARM, f.type)
        assertTrue(f.update(1300, PlankType.HIGH)) // a second of it
        assertEquals(PlankType.HIGH, f.type)
    }
}
