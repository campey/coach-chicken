package com.coachchicken.core

/**
 * A turn, a scale and a shift of the screen ([apply]: x' = a x - b y + tx, y' = b x + a y + ty), fitted by least squares ([fit]).
 * It pins what is drawn in picture coordinates over the 3D view (the goal zone, the form dots) to the skeleton as drawn: carried
 * through the camera alone, the dots sat 7 to 10% of the picture's height off the drawn joints all plank long (the 6 Dec 3d.12 log,
 * replayed by OverlayReplay; the 3D body's proportions never quite match the picture's), and moved more than it did.
 */
class ScreenSimilarity(val a: Double, val b: Double, val tx: Double, val ty: Double) {
    fun apply(x: Double, y: Double): DoubleArray = doubleArrayOf(a * x - b * y + tx, b * x + a * y + ty)

    companion object {
        /** The similarity taking each pair's first point onto its second as nearly as can be; null for under two, or all one point. */
        fun fit(pairs: List<Pair<DoubleArray, DoubleArray>>): ScreenSimilarity? {
            if (pairs.size < 2) return null
            val px = pairs.sumOf { it.first[0] } / pairs.size; val py = pairs.sumOf { it.first[1] } / pairs.size
            val qx = pairs.sumOf { it.second[0] } / pairs.size; val qy = pairs.sumOf { it.second[1] } / pairs.size
            var dot = 0.0; var cross = 0.0; var norm = 0.0
            for ((p, q) in pairs) {
                val ux = p[0] - px; val uy = p[1] - py; val vx = q[0] - qx; val vy = q[1] - qy
                dot += ux * vx + uy * vy; cross += ux * vy - uy * vx; norm += ux * ux + uy * uy
            }
            if (norm < 1e-12) return null
            val a = dot / norm; val b = cross / norm
            return ScreenSimilarity(a, b, qx - (a * px - b * py), qy - (b * px + a * py))
        }
    }
}

/** The landmarks the form dots and zone hang on, and the drawn joint each stands for. */
val OVERLAY_PINS = listOf(
    PoseIdx.L_SHOULDER to HumanJoint.L_SHOULDER, PoseIdx.R_SHOULDER to HumanJoint.R_SHOULDER, PoseIdx.L_HIP to HumanJoint.L_HIP,
    PoseIdx.R_HIP to HumanJoint.R_HIP, PoseIdx.L_KNEE to HumanJoint.L_KNEE, PoseIdx.R_KNEE to HumanJoint.R_KNEE,
)

/**
 * The pin for this frame: each well-seen landmark of [OVERLAY_PINS] in the picture, where the overlay would draw it ([onScreen]),
 * against where its joint is drawn ([drawnOnScreen]); null when fewer than two can be paired.
 */
fun overlayPin(landmarks: List<Landmark>, onScreen: (Float, Float) -> DoubleArray, drawnOnScreen: (HumanJoint) -> DoubleArray?): ScreenSimilarity? =
    ScreenSimilarity.fit(OVERLAY_PINS.mapNotNull { (i, j) ->
        val l = landmarks.getOrNull(i)?.takeIf { it.visibility >= 0.5f && inPicture(it.x.toDouble(), it.y.toDouble()) } ?: return@mapNotNull null
        drawnOnScreen(j)?.let { onScreen(l.x, l.y) to it }
    })

/** More landmarks whose dots go on their joints as drawn, though not fitted on (the ankles: often past the picture's edge, guessed). */
val OVERLAY_SNAP_EXTRA = listOf(PoseIdx.L_ANKLE to HumanJoint.L_ANKLE, PoseIdx.R_ANKLE to HumanJoint.R_ANKLE)
