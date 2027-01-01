package com.coachchicken.core.spike

import com.coachchicken.core.*
import com.coachchicken.core.replay.*

/**
 * Spike 3 (issue #16): each point's 3D path smoothed before posing, by fixed-memory least squares (after Dr Norman Morrison): a
 * polynomial of [degree] fitted to the point's last [windowSec] of positions, read at the current frame. A straight line follows
 * steady movement without lag, where an average would trail it. Returns [log] with the world points smoothed; the rest as logged.
 */
fun smoothPaths(log: PoseLogFile, windowSec: Double = 0.5, degree: Int = 1): PoseLogFile {
    val frames = log.frames
    val out = frames.mapIndexed { fi, f ->
        val t0 = f.tMs / 1000.0
        val window = (fi downTo 0).map { frames[it] }.takeWhile { t0 - it.tMs / 1000.0 <= windowSec }
        val lms = f.landmarks.mapIndexed { i, l ->
            val w = l.world ?: return@mapIndexed l
            val pts = window.mapNotNull { g -> g.landmarks[i].world?.let { (g.tMs / 1000.0 - t0) to it } }
            if (pts.size <= degree + 1) return@mapIndexed l
            fun fit(c: (Vec3) -> Double): Double {
                // least squares on 1, t, t²..; the value at t = 0 (now) is the first coefficient
                val n = degree + 1
                val a = Array(n) { r -> DoubleArray(n) { k -> pts.sumOf { (t, _) -> Math.pow(t, (r + k).toDouble()) } } }
                val b = DoubleArray(n) { r -> pts.sumOf { (t, p) -> Math.pow(t, r.toDouble()) * c(p) } }
                return solve(a, b)?.get(0) ?: c(w)
            }
            l.copy(world = Vec3(fit { it.x }, fit { it.y }, fit { it.z }))
        }
        f.copy(landmarks = lms)
    }
    return log.copy(frames = out)
}
