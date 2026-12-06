package com.coachchicken.core

import kotlin.math.abs

/**
 * Whether the player is being tracked well enough to draw them as the 3D character, frame by frame ([update]). A frame is bad when
 * no body is seen, when the torso isn't (no shoulder and hip seen well inside the picture), or when it glitches: the hips jump
 * more than [jumpPerSec] picture heights a second, or the torso (shoulders to hips) changes length by more than [stretch] of the
 * last good frame's. The phone's owner reaching across to take a screenshot (6 Dec) had the detector draw them as a giant through
 * the 3D camera; a plank barely moves, so a jump like that is the detector, not the player.
 *
 * Lost after [lostAfterMs] of bad frames, found again after [foundAfterMs] of good ones (so one stray frame neither drops nor
 * restores the world). While lost the session fades back to the camera's picture and the plank pauses as when the form is lost.
 */
class TrackingWatch(
    private val lostAfterMs: Long = 400,
    private val foundAfterMs: Long = 800,
    private val jumpPerSec: Double = 1.5,
    private val stretch: Double = 0.35,
) {
    var lost = false
        private set
    private var since = Long.MIN_VALUE // when the frames started disagreeing with [lost]
    private var lastGood: Pair<Long, Torso>? = null

    private class Torso(val hipX: Double, val hipY: Double, val length: Double)

    /** [landmarks] is the frame (null: no body), [aspect] the picture's width over height, [tMs] a steady clock. Returns [lost]. */
    fun update(tMs: Long, landmarks: List<Landmark>?, aspect: Float): Boolean {
        val good = landmarks?.let { goodFrame(tMs, it, aspect.toDouble()) } ?: false
        if (good != lost) { since = Long.MIN_VALUE; return lost } // agrees: nothing to change
        if (since == Long.MIN_VALUE) since = tMs
        if (tMs - since >= (if (lost) foundAfterMs else lostAfterMs)) { lost = !lost; since = Long.MIN_VALUE }
        return lost
    }

    /** Clears it, for a new session. */
    fun reset() { lost = false; since = Long.MIN_VALUE; lastGood = null }

    private fun goodFrame(tMs: Long, lms: List<Landmark>, aspect: Double): Boolean {
        fun seen(i: Int) = lms.getOrNull(i)?.takeIf { it.visibility >= 0.5f && inPicture(it.x.toDouble(), it.y.toDouble(), margin = -0.01) }
        val shoulder = listOfNotNull(seen(PoseIdx.L_SHOULDER), seen(PoseIdx.R_SHOULDER))
        val hip = listOfNotNull(seen(PoseIdx.L_HIP), seen(PoseIdx.R_HIP))
        if (shoulder.isEmpty() || hip.isEmpty()) return false
        val sx = shoulder.map { it.x * aspect }.average(); val sy = shoulder.map { it.y.toDouble() }.average()
        val hx = hip.map { it.x * aspect }.average(); val hy = hip.map { it.y.toDouble() }.average()
        val torso = Torso(hx, hy, kotlin.math.hypot(sx - hx, sy - hy))
        val prev = lastGood
        if (prev != null) {
            val dt = ((tMs - prev.first) / 1000.0).coerceAtLeast(1.0 / 60)
            val moved = kotlin.math.hypot(torso.hipX - prev.second.hipX, torso.hipY - prev.second.hipY)
            val changed = abs(torso.length - prev.second.length) / prev.second.length.coerceAtLeast(1e-6)
            // a glitch: the frame is bad and does not become the reference (so the next one is still judged against the last real one),
            // unless it has lasted long enough that it is the new truth (the player really moved)
            if ((moved / dt > jumpPerSec || changed > stretch) && tMs - prev.first < foundAfterMs) return false
        }
        lastGood = tMs to torso
        return true
    }
}
