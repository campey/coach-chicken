package com.coachchicken.core.spike

import kotlin.math.abs

/**
 * Spike (issue #16): a small Gauss–Newton least-squares solver with a numeric Jacobian and a little damping (Levenberg).
 * Minimises |r(x)|² from [x0]; returns the solution.
 */
fun gaussNewton(x0: DoubleArray, iterations: Int = 8, damping: Double = 1e-4, residuals: (DoubleArray) -> DoubleArray): DoubleArray {
    val x = x0.copyOf(); val n = x.size
    repeat(iterations) {
        val r = residuals(x); val m = r.size
        val jac = Array(m) { DoubleArray(n) }
        for (k in 0 until n) {
            val h = 1e-6 * maxOf(1.0, abs(x[k])); val save = x[k]
            x[k] = save + h; val rp = residuals(x); x[k] = save
            for (i in 0 until m) jac[i][k] = (rp[i] - r[i]) / h
        }
        val a = Array(n) { i -> DoubleArray(n) { j -> (0 until m).sumOf { jac[it][i] * jac[it][j] } + if (i == j) damping else 0.0 } }
        val b = DoubleArray(n) { i -> -(0 until m).sumOf { jac[it][i] * r[it] } }
        val dx = solve(a, b) ?: return x
        for (k in 0 until n) x[k] += dx[k]
        if (dx.sumOf { it * it } < 1e-14) return x
    }
    return x
}

/** Solves a·x = b by Gaussian elimination with partial pivoting; null if singular. */
fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
    val n = b.size; val m = Array(n) { i -> a[i].copyOf() + b[i] }
    for (c in 0 until n) {
        val p = (c until n).maxBy { abs(m[it][c]) }
        if (abs(m[p][c]) < 1e-12) return null
        val t = m[p]; m[p] = m[c]; m[c] = t
        for (r in c + 1 until n) { val f = m[r][c] / m[c][c]; for (k in c..n) m[r][k] -= f * m[c][k] }
    }
    val x = DoubleArray(n)
    for (r in n - 1 downTo 0) x[r] = (m[r][n] - (r + 1 until n).sumOf { m[r][it] * x[it] }) / m[r][r]
    return x
}
