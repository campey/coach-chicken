package com.coachchicken.core

import java.io.File
import kotlin.test.Test

/** Replays a pose log (POSE_LOG=<path>) through [TrackingWatch] and prints when tracking is lost and found. Does nothing without it. */
class TrackingReplay {
    @Test fun replayALog() {
        val lines = File(System.getenv("POSE_LOG") ?: return).readLines()
        val header = lines.first { it.startsWith("t_ms,") }.split(',')
        val names = mapOf(PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip")
        val w = TrackingWatch()
        var was = false
        for (row in lines.filter { it.isNotEmpty() && it[0].isDigit() }.map { it.split(',') }) {
            if (row.size != header.size) continue
            fun d(c: String) = header.indexOf(c).takeIf { it >= 0 }?.let { row[it].toDoubleOrNull() }
            val lms = if (row[2] == "NO_BODY") null else List(PoseIdx.COUNT) { i ->
                val n = names[i] ?: return@List Landmark(0f, 0f, 0f)
                Landmark((d("${n}_x") ?: 0.0).toFloat(), (d("${n}_y") ?: 0.0).toFloat(), (d("${n}_v") ?: 1.0).toFloat())
            }
            val lost = w.update(row[0].toLong(), lms, (d("aspect") ?: 1.333).toFloat())
            if (lost != was) println("t=${row[0]} ${row[1]} ${row[2]} -> ${if (lost) "LOST" else "found"}")
            was = lost
        }
        println("end lost=$was")
    }
}
