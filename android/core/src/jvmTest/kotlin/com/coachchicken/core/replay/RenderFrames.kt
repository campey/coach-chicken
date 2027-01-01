package com.coachchicken.core.replay

import com.coachchicken.core.*
import java.io.File
import kotlin.math.abs
import kotlin.test.Test

/**
 * Side-on pictures of the body drawn by the rules (`fitLimbs` off) and by the limb fit (on), issue #16: at the worst frame of each
 * plank type in the fixtures (a second or more from a change of type) and a typical one. Writes `<out>/<fixture>-<t>-{today,fit}.txt`
 * (render_frame.py's pose format, a side camera 15 degrees down, the farm hidden) and `<out>/floors.txt` (each picture's front
 * floor height and floating, cm). RENDER_OUT=<dir> CHARACTER_RIG=...; then, per pose, pose_glb.py and
 * `blender -b --python tools/character/render_frame.py -- <glb> <pose> <png> --no-dots --floor <height>` (docs/DEVELOPMENT.md).
 * The pictures show licensed content: keep them out of the repository.
 */
class RenderFrames {
    private class Drawn(val t: Long, val type: String, val pose: CharacterPose, val floating: Double, val floor: Double)

    private fun run(log: PoseLogFile, rig: CharacterRig, fit: Boolean): List<Drawn> {
        val driver = CharacterDriver(rig).also { it.detector = log.detector; it.fitLimbs = fit }
        val out = ArrayList<Drawn>()
        for (f in log.frames) {
            val pose = driver.pose(f.landmarks, f.screenUp, log.front, planking = drivesAsPlanking(f), aspect = f.aspect) ?: continue
            if (f.phase != "PLANKING" || f.type == null) continue
            val d = rig.drawnJoints(pose)
            val high = f.type == "high"
            val front = if (high) minOf(d.getValue(HumanJoint.L_WRIST).y, d.getValue(HumanJoint.R_WRIST).y) - PLANK_WRIST_HEIGHT
                else minOf(d.getValue(HumanJoint.L_ELBOW).y, d.getValue(HumanJoint.R_ELBOW).y) - PLANK_ELBOW_HEIGHT
            val toe = minOf(d.getValue(HumanJoint.L_TOE).y, d.getValue(HumanJoint.R_TOE).y) - rig.floorHeight
            out += Drawn(f.tMs, f.type, pose, abs(toe - front), front)
        }
        return out
    }

    private fun write(file: File, rig: CharacterRig, pose: CharacterPose) {
        val d = rig.drawnJoints(pose)
        val c = (d.getValue(HumanJoint.HIPS) + d.getValue(HumanJoint.CHEST)) * 0.5
        fun v(p: Vec3) = "${p.x} ${p.y} ${p.z}"
        // side on: the body runs along x, the camera looks across it, 15 degrees down so the floor shows
        val a = Math.toRadians(15.0); val fwd = Vec3(0.0, -kotlin.math.sin(a), -kotlin.math.cos(a)); val up = Vec3(0.0, kotlin.math.cos(a), -kotlin.math.sin(a))
        val eye = c - fwd * 4.0
        file.writeText(buildString {
            appendLine("offset ${v(pose.offset)}"); appendLine("aspect 2.0")
            appendLine("frame ${v(eye)} ${v(fwd)} ${v(up)} ${v(Vec3(1.0, 0.0, 0.0))} -1.3 1.3 -0.65 0.65 4.0 0")
            rig.matrices(pose).forEach { (n, m) -> appendLine("matrix $n ${if (n == WORLD_NODE) "0 0 0 0 0 0 0 0 0 0 0 0 0 -100 0 1" else m.joinToString(" ")}") } // the farm hidden
        })
    }

    @Test fun render() {
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val dir = File(System.getenv("RENDER_OUT") ?: return).also { it.mkdirs() }
        val floors = StringBuilder()
        // RENDER_LOG=<path>: one log of your own instead of the fixtures
        val logs = System.getenv("RENDER_LOG")?.let { val f = File(it); listOf(f.name to PoseLogFile.parse(f.name, f.readText())) }
            ?: listOf("forearm.txt", "forearm-high-forearm.txt").map { it to PoseLogFile.fixture(it) }
        for ((name, log) in logs) {
            val today = run(log, rig, false).associateBy { it.t }
            val fitted = run(log, rig, true).associateBy { it.t }
            val worst = today.values.filter { it.t in fitted }.sortedByDescending { it.floating }
            // the worst of each plank type, away from a change of type (a second either side), and a typical frame
            val changes = log.eventLines.filter { " PLANK_TYPE " in it }.map { it.split(' ')[1].toLong() }
            val steady = worst.filter { w -> changes.none { abs(it - w.t) < 1000 } }
            val picks = (steady.groupBy { it.type }.values.map { it.first() } + steady[steady.size / 2]).distinctBy { it.t }
            for (p in picks) {
                val base = "${name.removeSuffix(".txt")}-${p.t}"
                write(File(dir, "$base-today.txt"), rig, p.pose); write(File(dir, "$base-fit.txt"), rig, fitted.getValue(p.t).pose)
                floors.appendLine("$base ${p.type} today ${p.floor} %.1f fit ${fitted.getValue(p.t).floor} %.1f".format(p.floating * 100, fitted.getValue(p.t).floating * 100))
            }
        }
        File(dir, "floors.txt").writeText(floors.toString())
        println("RENDER wrote to $dir:\n$floors")
    }
}
