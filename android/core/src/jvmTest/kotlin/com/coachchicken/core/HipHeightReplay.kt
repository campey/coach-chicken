package com.coachchicken.core

import java.io.File
import kotlin.test.Test

/** Hip height through a 3D pose log (POSE_LOG3D=<log>, OUT=<file>; skipped without them): every row's grade without and with the hip height check. Issue #26. */
class HipHeightReplay {
    @Test fun replay() {
        val path = System.getenv("POSE_LOG3D") ?: return
        val lines = File(path).readLines()
        val front = lines.any { it.contains("camera=front") }
        val header = lines.first { it.startsWith("t_ms,") }.split(',')
        val names = mapOf(PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb", PoseIdx.R_ELBOW to "relb",
            PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip", PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne",
            PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank", PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear", PoseIdx.L_FOOT_INDEX to "lfoot", PoseIdx.R_FOOT_INDEX to "rfoot")
        var up: Vec3? = null
        val out = StringBuilder()
        for (line in lines) {
            if (line.startsWith("# ") && line.contains(" VIEW ")) {
                up = line.substringAfter("screen_up=").substringBefore(' ').split(',').map { it.toDouble() }.let { Vec3(it[0], it[1], it.getOrElse(2) { 0.0 }) }
                continue
            }
            if (line.startsWith("# ")) { out.append("EV ").append(line).append('\n'); continue }
            if (line.isEmpty() || !line[0].isDigit()) continue
            val row = line.split(',')
            if (row.size != header.size) continue
            fun d(c: String) = header.indexOf(c).takeIf { it >= 0 }?.let { row[it].toDoubleOrNull() }
            val aspect = (d("aspect") ?: (4.0 / 3)).toFloat()
            val lms = List(PoseIdx.COUNT) { i ->
                val n = names[i] ?: return@List Landmark(0f, 0f, 0f)
                val x = d("${n}_x") ?: return@List Landmark(0f, 0f, 0f); val y = d("${n}_y") ?: return@List Landmark(0f, 0f, 0f)
                val w = d("${n}_wx")?.let { wx -> Vec3(wx, d("${n}_wy")!!, d("${n}_wz")!!) }
                Landmark(x.toFloat(), y.toFloat(), (d("${n}_v") ?: 1.0).toFloat(), world = w)
            }
            val body = LevelledBody.of(lms, up, front)
            val m = plankMetrics(lms, aspect, body = body)
            val g0 = gradePlank(lms, aspect)
            val g1 = gradePlank(lms, aspect, body = body)
            out.append("R %d %s %s %s %s %s %s %s %s\n".format(row[0].toLong(), row[1], row[2], g0, g1,
                m?.hipFlexionDeg?.let { "%.1f".format(it) } ?: "-", m?.hipHeight?.let { "%.3f".format(it) } ?: "-",
                body?.let { b -> listOf(HumanJoint.L_TOE, HumanJoint.R_TOE, HumanJoint.L_ANKLE, HumanJoint.R_ANKLE).joinToString("/") { j -> b.height(j)?.let { "%.2f".format(it) } ?: "-" } } ?: "-",
                body?.let { b -> listOf(HumanJoint.L_KNEE, HumanJoint.R_KNEE).joinToString("/") { j -> b.heightShare(j, of = HumanJoint.HIPS)?.let { "%.2f".format(it) } ?: "-" } } ?: "-"))
        }
        System.getenv("OUT")?.let { File(it).writeText(out.toString()) } ?: print(out)
    }
}
