package com.coachchicken.core

import java.io.File
import kotlin.test.Test

/**
 * A development tool, not a check: poses a real rig with a real recorded plank through [retarget] and [poseSkeleton], for rendering
 * in Blender (see docs/CHARACTERS.md, "Checking the retargeting on the real rig"). It runs only when asked:
 *
 *     RIG_FILE=rig.txt POSE_OUT=pose.txt gradle :core:jvmTest --tests '*RigPoseExport*'
 *
 * rig.txt (written by the Blender script) has `bone <name> <parent|-> w x y z` lines (parents first, rest local rotations) and
 * `joint <HumanJoint> x y z` lines (rest positions), in Blender's space (Z up). The recorded plank is a pose-log row from the
 * cat_run fixture (2D image coordinates); it is placed in the same space with image right = +X, image up = +Z, and, since a 2D
 * log has no depth, the body's left side set towards spine x down (the person faces the floor in a plank). The app will use
 * MediaPipe's 3D world landmarks instead.
 */
class RigPoseExport {
    @Test fun exportAPlankPose() {
        val rigFile = System.getenv("RIG_FILE") ?: return
        val out = File(System.getenv("POSE_OUT") ?: return)
        val bones = ArrayList<RigBone>()
        val rest = LinkedHashMap<HumanJoint, Vec3>()
        File(rigFile).readLines().forEach { line ->
            val p = line.trim().split(' ')
            when (p[0]) {
                "bone" -> bones += RigBone(p[1], p[2].takeIf { it != "-" }, Quat(p[3].toDouble(), p[4].toDouble(), p[5].toDouble(), p[6].toDouble()))
                "joint" -> rest[HumanJoint.valueOf(p[1])] = Vec3(p[2].toDouble(), p[3].toDouble(), p[4].toDouble())
            }
        }
        val t = System.getenv("POSE_T")?.toLong() ?: 20184L // a perfect plank in cat_run.csv
        val measured = plankFromLog(t)
        val human = retarget(rest, measured)
        val local = poseSkeleton(bones, BoneMap.CC_BASE.deltasByName(human))
        val g = groundOffset(rest, human, Vec3(0.0, 0.0, 1.0)) // Blender's up is Z
        out.writeText("offset ${g.x} ${g.y} ${g.z}\n" + local.entries.joinToString("\n", postfix = "\n") { (n, q) -> "$n ${q.w} ${q.x} ${q.y} ${q.z}" })
        println("wrote ${local.size} bone rotations for t=$t to $out")
    }

    private fun plankFromLog(t: Long): Map<HumanJoint, Vec3> {
        val lines = readFixture("cat_run.csv").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val header = lines.first().split(',')
        val row = lines.drop(1).map { it.split(',') }.first { it[0].toLong() >= t }
        val aspect = row[header.indexOf("aspect")].toDouble()
        fun at(name: String): Vec3? {
            val x = row.getOrNull(header.indexOf("${name}_x"))?.toDoubleOrNull() ?: return null
            val y = row.getOrNull(header.indexOf("${name}_y"))?.toDoubleOrNull() ?: return null
            return Vec3(x * aspect, 0.0, -y)
        }
        val byIndex = mapOf(
            PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb",
            PoseIdx.R_ELBOW to "relb", PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip",
            PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne", PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank",
            PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear",
        )
        val flat = jointsFromLandmarks { i -> byIndex[i]?.let(::at) }
        // a 2D log has no depth: put the body's left side towards spine x down, half a hip-width out
        val spine = flat.getValue(HumanJoint.CHEST) - flat.getValue(HumanJoint.HIPS)
        val left = (spine cross Vec3(0.0, 0.0, -1.0)).normalized()
        val d = spine.length * 0.25
        val leftJoints = setOf(HumanJoint.L_SHOULDER, HumanJoint.L_ELBOW, HumanJoint.L_WRIST, HumanJoint.L_HIP, HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE)
        val rightJoints = setOf(HumanJoint.R_SHOULDER, HumanJoint.R_ELBOW, HumanJoint.R_WRIST, HumanJoint.R_HIP, HumanJoint.R_KNEE, HumanJoint.R_ANKLE, HumanJoint.R_TOE)
        return flat.mapValues { (j, v) -> when (j) { in leftJoints -> v + left * d; in rightJoints -> v - left * d; else -> v } }
    }
}
