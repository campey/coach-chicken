package com.coachchicken.core.replay

import com.coachchicken.core.Landmark
import com.coachchicken.core.PoseIdx
import com.coachchicken.core.Vec3

/** One row of a pose log: what the detector saw on a frame, and what the app decided. */
data class LogFrame(
    val tMs: Long,
    val phase: String,
    val grade: String,
    /** The plank type's id (forearm, high, knee, high-knee), or null when the row has none. */
    val type: String?,
    val aspect: Float,
    /** All 33 points; `Landmark(0f, 0f, 0f)` where the log has no columns for one (v3 and older have no heels or hands). */
    val landmarks: List<Landmark>,
    /** Which way is up on the screen, in the camera's axes, from the latest `VIEW` line at or before this row (null before the first). */
    val screenUp: Vec3?,
)

/**
 * A pose log read back (the format is [com.coachchicken.core.PoseLog]; docs/DATA.md). Columns are found by name, so v3 logs (no heels,
 * hands or eye corners) read too.
 */
data class PoseLogFile(
    val name: String,
    /** The `# camera=front on=true detector=heavy ...` line's key=value pairs. */
    val meta: Map<String, String>,
    /** The comment lines before the column header that are not events (format, column names, meta). */
    val headerLines: List<String>,
    /** The `# <t_ms> KIND ...` event lines. */
    val eventLines: List<String>,
    val frames: List<LogFrame>,
) {
    val front: Boolean get() = meta["camera"] == "front"
    val detector: String get() = meta["detector"] ?: "lite"

    companion object {
        /** Each point's column name in the log, by MediaPipe index. */
        private val COLUMN = mapOf(
            PoseIdx.NOSE to "nose", PoseIdx.L_EYE_INNER to "leyei", 2 to "leye", PoseIdx.L_EYE_OUTER to "leyeo",
            PoseIdx.R_EYE_INNER to "reyei", 5 to "reye", PoseIdx.R_EYE_OUTER to "reyeo", PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear",
            9 to "lmou", 10 to "rmou", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb",
            PoseIdx.R_ELBOW to "relb", PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_PINKY to "lpinky",
            PoseIdx.R_PINKY to "rpinky", PoseIdx.L_INDEX to "lindex", PoseIdx.R_INDEX to "rindex", PoseIdx.L_THUMB to "lthumb",
            PoseIdx.R_THUMB to "rthumb", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip", PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne",
            PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank", PoseIdx.L_HEEL to "lheel", PoseIdx.R_HEEL to "rheel",
            PoseIdx.L_FOOT_INDEX to "lfoot", PoseIdx.R_FOOT_INDEX to "rfoot",
        )
        private val EVENT = Regex("^# -?\\d+ ")

        fun fixture(file: String): PoseLogFile =
            parse(file, PoseLogFile::class.java.getResource("/replay/$file")?.readText() ?: error("no fixture /replay/$file"))

        fun parse(name: String, text: String): PoseLogFile {
            val lines = text.lines()
            val headerAt = lines.indexOfFirst { it.startsWith("t_ms,") }
            require(headerAt >= 0) { "$name: no t_ms header" }
            val header = lines[headerAt].split(',')
            val col = header.withIndex().associate { (i, c) -> c to i }
            val comments = lines.filter { it.startsWith("#") }
            val events = comments.filter { EVENT.containsMatchIn(it) }
            val headerLines = comments.filter { !EVENT.containsMatchIn(it) }
            val metaLine = headerLines.firstOrNull { it.startsWith("# camera=") }
            val meta = metaLine?.removePrefix("# ")?.substringBefore(" (")?.split(' ')?.mapNotNull { kv ->
                kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }?.toMap() ?: emptyMap()
            // screen-up from the VIEW lines, in time order
            val views = events.mapNotNull { e ->
                val parts = e.split(' ')
                if (parts.getOrNull(2) != "VIEW") return@mapNotNull null
                val up = e.substringAfter("screen_up=", "").substringBefore(' ').split(',').mapNotNull { it.toDoubleOrNull() }
                if (up.size < 2) null else parts[1].toLong() to Vec3(up[0], up[1], up.getOrElse(2) { 0.0 })
            }.sortedBy { it.first }
            val frames = ArrayList<LogFrame>()
            var vi = -1
            for (line in lines.subList(headerAt + 1, lines.size)) {
                if (line.isEmpty() || !(line[0].isDigit() || line[0] == '-')) continue
                val row = line.split(',')
                if (row.size != header.size) continue
                fun d(c: String) = col[c]?.let { row[it].toDoubleOrNull() }
                val t = row[0].toLongOrNull() ?: continue
                while (vi + 1 < views.size && views[vi + 1].first <= t) vi++
                val lms = List(PoseIdx.COUNT) { i ->
                    val n = COLUMN[i] ?: return@List Landmark(0f, 0f, 0f)
                    val x = d("${n}_x") ?: return@List Landmark(0f, 0f, 0f)
                    val y = d("${n}_y") ?: return@List Landmark(0f, 0f, 0f)
                    val wx = d("${n}_wx"); val wy = d("${n}_wy"); val wz = d("${n}_wz")
                    Landmark(x.toFloat(), y.toFloat(), (d("${n}_v") ?: 1.0).toFloat(), (d("${n}_p") ?: 1.0).toFloat(),
                        world = if (wx != null && wy != null && wz != null) Vec3(wx, wy, wz) else null)
                }
                fun s(c: String) = col[c]?.let { row[it] }?.takeIf { it.isNotEmpty() }
                frames += LogFrame(t, s("phase") ?: "", s("grade") ?: "", s("type"),
                    (d("aspect") ?: (4.0 / 3)).toFloat(), lms, if (vi >= 0) views[vi].second else null)
            }
            return PoseLogFile(name, meta, headerLines, events, frames)
        }
    }
}
