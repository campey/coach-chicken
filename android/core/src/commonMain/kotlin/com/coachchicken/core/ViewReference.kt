package com.coachchicken.core

/**
 * Where "straight ahead" is for the 3D view: the phone's heading and pitch when the plank starts, against which its turns steer
 * the view (yaw, pitch in degrees). Both platforms feed it their rotation sensor's readings (issue #31).
 *
 * It used to be the first reading after the sensor was registered, at the plank's start. A tester's phone, propped still, read
 * yaw 0 until then, went straight to -60 (the clamp) and stayed there all run: its first reading was 60+ degrees off the steady
 * ones after it. So the sensor is now listened to from when the camera opens, its first [IGNORE_FIRST_MS] are ignored, straight
 * ahead is taken only once the readings have held within [STEADY_DEG] for [STEADY_MS] (or after [GIVE_UP_MS], whatever they do),
 * and it then slowly follows the reading ([RECENTRE_MS]), so nothing can hold the view off to one side for a whole run.
 */
class ViewReference {
    private var firstMs: Long? = null
    private var resetMs: Long? = null
    private var heading0: Double? = null
    private var pitch0: Double? = null
    private var lastMs = 0L
    private val window = ArrayDeque<Triple<Long, Double, Double>>()

    /** When straight ahead was last taken (ms, the readings' clock), or null while it is still being looked for. */
    var settledAtMs: Long? = null
        private set

    /** Looks for straight ahead afresh: the plank started. */
    fun reset() {
        resetMs = null; heading0 = null; pitch0 = null; settledAtMs = null; window.clear()
    }

    /**
     * One reading at [tMs]: [heading] (degrees, any zero) and [pitch] (degrees up). Returns (yaw, pitch) from straight ahead,
     * yaw positive turned right, or null while straight ahead isn't known yet (the view stays as it is).
     */
    fun update(tMs: Long, heading: Double, pitch: Double): Pair<Double, Double>? {
        val first = firstMs ?: tMs.also { firstMs = it }
        val h0 = heading0
        val p0 = pitch0
        if (h0 == null || p0 == null) {
            if (tMs - first < IGNORE_FIRST_MS) return null
            val since = resetMs ?: tMs.also { resetMs = it }
            window.addLast(Triple(tMs, heading, pitch))
            while (tMs - window.first().first > STEADY_MS) window.removeFirst()
            val steady = tMs - since >= STEADY_MS &&
                window.all { abs(turn(heading, it.second)) <= STEADY_DEG && kotlin.math.abs(pitch - it.third) <= STEADY_DEG }
            if (!steady && tMs - since < GIVE_UP_MS) return null
            heading0 = heading; pitch0 = pitch; settledAtMs = tMs; lastMs = tMs
            return 0.0 to 0.0
        }
        // follows the reading slowly: a real turn shows at once, and anything left after a while fades
        val k = ((tMs - lastMs).coerceAtLeast(0L).toDouble() / RECENTRE_MS).coerceAtMost(1.0)
        lastMs = tMs
        val nh = h0 + turn(h0, heading) * k
        val np = p0 + (pitch - p0) * k
        heading0 = nh; pitch0 = np
        return turn(nh, heading) to pitch - np
    }

    companion object {
        /** A freshly registered sensor's first readings can be stale or a default; none of these is taken. */
        const val IGNORE_FIRST_MS = 500L
        /** How long the readings must hold still... */
        const val STEADY_MS = 300L
        /** ...and within how much (degrees; a propped phone's readings move well under 1 degree). */
        const val STEADY_DEG = 2.0
        /** A phone that never holds still (hand-held) gets its straight ahead after this anyway. */
        const val GIVE_UP_MS = 2000L
        /** The time constant of the slow follow: a wrong straight ahead fades to a third in this, nearly gone in a minute. */
        const val RECENTRE_MS = 15_000.0

        /** The turn from heading [from] to [to], degrees in -180..180. */
        fun turn(from: Double, to: Double): Double {
            var d = (to - from) % 360.0
            if (d > 180.0) d -= 360.0
            if (d < -180.0) d += 360.0
            return d
        }

        private fun abs(d: Double) = kotlin.math.abs(d)
    }
}
