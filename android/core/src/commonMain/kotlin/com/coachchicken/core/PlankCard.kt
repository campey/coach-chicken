package com.coachchicken.core

import kotlin.math.exp

data class CardStats(
    /** The hip's flexion over the plank, degrees from straight (flexion +, extension -): its average, lowest and highest. */
    val avgFlexionDeg: Float?,
    val minFlexionDeg: Float?,
    val maxFlexionDeg: Float?,
    /** 0..1 of the plank's time graded perfect. */
    val perfectFraction: Float,
    val bestStreakMs: Long,
)

/**
 * Everything the summary card draws, prepared from a [PlankRecording]: the hip's flexion, grade, aura smoothed
 * over time (so replaying looks calm rather than jittery), and where the plank stops being a plank.
 * Times are seconds relative to the plank start.
 */
class CardTrack(val rec: PlankRecording) {
    val n = rec.frames.size
    val t = DoubleArray(n) { rec.frames[it].tMs / 1000.0 }
    private val rawGrade = IntArray(n) { rec.frames[it].grade }
    private val rawHip = DoubleArray(n) { rec.frames[it].hipFlexionDeg?.toDouble() ?: Double.NaN }

    /** The hip's flexion, degrees from straight (flexion +, extension -), smoothed. */
    val hip: DoubleArray = gaussian(t, rawHip, 0.6, keepMissing = true)
    /** 0 = not a plank, 0.5 = ok, 1 = perfect, smoothed: drives the colours. */
    val gradeScore: DoubleArray = gaussian(t, DoubleArray(n) { when (rawGrade[it]) { 3 -> 1.0; 2 -> 0.5; else -> 0.0 } }, 0.7, keepMissing = false)
    val aura: DoubleArray = gaussian(t, DoubleArray(n) { rec.frames[it].aura.toDouble() }, 0.5, keepMissing = false)
    /** The slow-building bonus (0..1): grows over about 15 s of perfect form, fades over about 4 s without it. */
    val streak: DoubleArray = run {
        val out = DoubleArray(n)
        var s = 0.0
        for (i in 0 until n) {
            val dt = if (i == 0) 0.0 else t[i] - t[i - 1]
            val target = if (rawGrade[i] == 3) 1.0 else 0.0
            s += (target - s) * (1 - exp(-dt / (if (target > s) 15.0 else 4.0)))
            out[i] = s
        }
        out
    }
    /**
     * Where the timer stops: the last frame of perfect form that is still before the final curve out. It needs two
     * perfect samples in a row (a lone blip does not count), a smoothed grade of at least ok, and the smoothed hip
     * still near its usual bend (no more than 6 degrees past it, and within 20 of straight either way), so the form does not
     * read as dropped at the end. With no such frame, the last frame that is ok with the hip near its usual bend.
     */
    val stopS: Double = run {
        val durS = rec.durationMs / 1000.0
        val inPlank = (0 until n).filter { t[it] >= 0 && t[it] <= durS }
        val hs = inPlank.mapNotNull { hip[it].takeUnless { v -> v.isNaN() }?.let { v -> kotlin.math.abs(v) } }.sorted()
        val thr = minOf(20.0, (if (hs.isEmpty()) 10.0 else hs[hs.size / 2]) + 6.0)
        val nearUsual = { i: Int -> hip[i].isNaN() || kotlin.math.abs(hip[i]) <= thr }
        var stop = inPlank.lastOrNull { it > 0 && rawGrade[it] == 3 && rawGrade[it - 1] == 3 && gradeScore[it] >= 0.5 && nearUsual(it) }?.let { t[it] }
            ?: inPlank.lastOrNull { rawGrade[it] >= 2 && nearUsual(it) }?.let { t[it] }
            ?: 0.0
        maxOf(stop, 1.0).coerceAtMost(maxOf(durS, 1.0))
    }

    /** The detector's limits for this plank's points ([sees]): planks from before the detector was kept were lite's. */
    val tolerances: PlankTolerances = PlankTolerances.forDetector(rec.detector ?: "lite")

    /** Whether the plank can be replayed: its points have 3D positions (planks from before 0.7.0-3d.8 have none). */
    val replays: Boolean = rec.frames.any { f -> f.landmarks?.any { it.world != null } == true }

    /**
     * The knees were out of sight for most of the plank, so the hip, which is measured to the knee, mostly could not be: under a
     * third of its frames have a hip angle (a tester's phone, the knees past the picture's edge: 16 of 242).
     */
    val kneesUnseen: Boolean = run {
        val durS = rec.durationMs / 1000.0
        val inPlank = (0 until n).filter { t[it] >= 0 && t[it] <= durS }
        inPlank.isNotEmpty() && inPlank.count { !rawHip[it].isNaN() } < inPlank.size / 3.0
    }

    val startS: Double = if (n == 0) 0.0 else t[0]
    val endS: Double = if (n == 0) 0.0 else t[n - 1]

    val stats: CardStats = run {
        var perf = 0.0; var tot = 0.0; var run3 = 0.0; var best = 0.0
        var sum = 0.0; var cnt = 0.0; var mn = Double.MAX_VALUE; var mx = -Double.MAX_VALUE
        for (i in 0 until n) {
            if (t[i] < 0) continue
            if (t[i] >= stopS) break
            val next = if (i < n - 1) t[i + 1] else t[i] + 0.25
            val dt = minOf(next - t[i], stopS - t[i])
            tot += dt
            if (rawGrade[i] == 3) { perf += dt; run3 += dt; best = maxOf(best, run3) } else run3 = 0.0
            val h = hip[i]
            if (!h.isNaN()) { sum += h * dt; cnt += dt; mn = minOf(mn, h); mx = maxOf(mx, h) }
        }
        CardStats(
            avgFlexionDeg = if (cnt > 0) (sum / cnt).toFloat() else null,
            minFlexionDeg = if (cnt > 0) mn.toFloat() else null,
            maxFlexionDeg = if (cnt > 0) mx.toFloat() else null,
            perfectFraction = if (tot > 0) (perf / tot).toFloat() else 0f,
            bestStreakMs = (best * 1000).toLong(),
        )
    }

    /** Index of the last frame at or before [tSec] (0 if before the first). */
    fun indexAt(tSec: Double): Int {
        var lo = 0; var hi = n - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (t[m] <= tSec) lo = m else hi = m - 1 }
        return lo
    }
}

/** Symmetric Gaussian smoothing over time. NaN is "missing": it is ignored as input, and kept as NaN when [keepMissing]. */
internal fun gaussian(t: DoubleArray, v: DoubleArray, sigma: Double, keepMissing: Boolean): DoubleArray {
    val n = v.size
    return DoubleArray(n) { i ->
        if (keepMissing && v[i].isNaN()) return@DoubleArray Double.NaN
        var s = 0.0; var w = 0.0
        var j = i
        while (j >= 0 && t[i] - t[j] < 3 * sigma) {
            if (!v[j].isNaN()) { val d = t[i] - t[j]; val k = exp(-d * d / (2 * sigma * sigma)); s += k * v[j]; w += k }
            j--
        }
        j = i + 1
        while (j < n && t[j] - t[i] < 3 * sigma) {
            if (!v[j].isNaN()) { val d = t[j] - t[i]; val k = exp(-d * d / (2 * sigma * sigma)); s += k * v[j]; w += k }
            j++
        }
        if (w > 0) s / w else Double.NaN
    }
}
