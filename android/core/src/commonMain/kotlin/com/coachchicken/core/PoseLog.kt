package com.coachchicken.core

/**
 * A compact, pasteable log of what the camera saw: one CSV row per (throttled) frame, interleaved with `# event` lines. A row holds
 * raw input (the joints in the picture, their visibility, the detector's 3D points) and what the app decided from it (the grade
 * NO_BODY / NOT_PLANK / OK / PERFECT, the filtered plank signal, the aura, the hip's distance from the green zone: tgt_off, 1 = the
 * zone's edge). Measures derived from the joints are not logged: a replay works them out under whatever rules it is testing, and
 * logged ones went stale when a rule changed (hip_deg became hip_flex). Keeps only the most recent [capacity] lines.
 */
class PoseLog(
    private val capacity: Int = 2000,
    /** 8 rows a second (4 until the 3D character's clean-up needed to see its delay). */
    private val minIntervalMs: Long = 125,
) {
    private val lines = ArrayDeque<String>()
    private var meta = ""
    private var lastFrameMs = Long.MIN_VALUE

    fun clear(meta: String = "") {
        lines.clear()
        this.meta = meta
        lastFrameMs = Long.MIN_VALUE
    }

    fun addEvent(tMs: Long, text: String) = push("# $tMs $text")

    /** Adds a row unless the previous one was less than [minIntervalMs] ago. */
    fun addFrame(
        tMs: Long,
        phase: String,
        landmarks: List<Landmark>?,
        aspect: Float,
        grade: PlankGrade,
        smoothed: Float = 0f,
        aura: Float = 0f,
        targetOffset: Float? = null,
        /** The plank's type when it is one (forearm, high, knee, high-knee: [PlankType]), else null (written empty). */
        type: PlankType? = null,
        /** How long the pose detector took on this frame, ms (the platform's measure; null when it doesn't give one). */
        detectMs: Long? = null,
    ) {
        if (lastFrameMs != Long.MIN_VALUE && tMs - lastFrameMs < minIntervalMs) return
        lastFrameMs = tMs
        val joints = LOGGED.joinToString(",") { i ->
            val l = landmarks?.getOrNull(i)
            if (l == null) "," else "${f(l.x.toDouble(), 3)},${f(l.y.toDouble(), 3)}"
        }
        val feet = FEET.joinToString(",") { i ->
            val l = landmarks?.getOrNull(i)
            if (l == null) "," else "${f(l.x.toDouble(), 3)},${f(l.y.toDouble(), 3)}"
        }
        val world = WORLD.joinToString(",") { i ->
            val w = landmarks?.getOrNull(i)?.world
            if (w == null) ",," else "${f(w.x, 3)},${f(w.y, 3)},${f(w.z, 3)}"
        }
        val vis = (LOGGED + FEET).joinToString(",") { i -> landmarks?.getOrNull(i)?.let { f(it.visibility.toDouble(), 2) } ?: "" }
        val pres = (LOGGED + FEET).joinToString(",") { i -> landmarks?.getOrNull(i)?.let { f(it.presence.toDouble(), 2) } ?: "" }
        // the rest of the 33 (v4): eye corners, hands, heels, each whole
        val extra = EXTRA.joinToString(",") { i ->
            val l = landmarks?.getOrNull(i) ?: return@joinToString ",,,,,,"
            val w = l.world
            "${f(l.x.toDouble(), 3)},${f(l.y.toDouble(), 3)}," + (if (w == null) ",," else "${f(w.x, 3)},${f(w.y, 3)},${f(w.z, 3)}") +
                ",${f(l.visibility.toDouble(), 2)},${f(l.presence.toDouble(), 2)}"
        }
        push("$tMs,$phase,$grade,${type?.id ?: ""},${f(smoothed.toDouble(), 2)},${f(aura.toDouble(), 2)},${targetOffset?.let { f(it.toDouble(), 2) } ?: ""},${f(aspect.toDouble(), 3)},$joints,$feet,$world,$vis,$pres,$extra,${detectMs ?: ""}")
    }

    fun render(): String = buildString {
        append("# Aura Farm pose log v$VERSION. Rows: ").append(HEADER).append('\n')
        append("# Landmarks are normalised image coords (x right, y down), joints: ").append(NAMES.joinToString(" ")).append('\n')
        if (meta.isNotEmpty()) append("# ").append(meta).append('\n')
        append(HEADER).append('\n')
        lines.forEach { append(it).append('\n') }
    }

    val size: Int get() = lines.size

    private fun push(line: String) {
        lines.addLast(line)
        while (lines.size > capacity) lines.removeFirst()
    }

    private fun f(v: Double, digits: Int) = formatFixed(v, digits)

    companion object {
        /**
         * The row format. 2: raw input and decisions only (the derived measures side..min_pres dropped; each joint's presence added
         * after its visibility). 3: the detector's time on the frame (`det_ms`) at the end of the row. Logs before 2 carry no number
         * (call them 1). 4: the rest of the detector's 33 points (eye corners, hands, heels), each as x, y, 3D x/y/z, visibility,
         * presence, before det_ms.
         */
        const val VERSION = 4
        /** Nose, shoulders, elbows, wrists, hips, knees, ankles, then the rest of the head: eyes, ears, mouth corners. */
        val LOGGED = listOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28, 2, 5, 7, 8, 9, 10)
        private val NAMES = listOf(
            "nose", "lsho", "rsho", "lelb", "relb", "lwri", "rwri", "lhip", "rhip", "lkne", "rkne", "lank", "rank",
            "leye", "reye", "lear", "rear", "lmou", "rmou",
        )
        /** The toes (foot index points), logged after the joints above since the 3D character (issue #14). */
        val FEET = listOf(PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)
        /**
         * The detector's world positions (metres, x right, y down, z away): the points the 3D character is posed from, then the rest
         * of the face (nose, eyes, mouth corners), which turn its head.
         */
        private val WORLD = listOf(11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28, 7, 8, PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX, 0, 2, 5, 9, 10)
        private val WORLD_NAMES = listOf("lsho", "rsho", "lelb", "relb", "lwri", "rwri", "lhip", "rhip", "lkne", "rkne", "lank", "rank", "lear", "rear", "lfoot", "rfoot",
            "nose", "leye", "reye", "lmou", "rmou")
        /** The points not in the columns above (v4), named for their columns: every one of the 33 is logged. */
        private val EXTRA = listOf(PoseIdx.L_EYE_INNER, PoseIdx.L_EYE_OUTER, PoseIdx.R_EYE_INNER, PoseIdx.R_EYE_OUTER, PoseIdx.L_PINKY, PoseIdx.R_PINKY,
            PoseIdx.L_INDEX, PoseIdx.R_INDEX, PoseIdx.L_THUMB, PoseIdx.R_THUMB, PoseIdx.L_HEEL, PoseIdx.R_HEEL)
        private val EXTRA_NAMES = listOf("leyei", "leyeo", "reyei", "reyeo", "lpinky", "rpinky", "lindex", "rindex", "lthumb", "rthumb", "lheel", "rheel")
        private val HEADER = "t_ms,phase,grade,type,plank_s,aura,tgt_off,aspect," +
            NAMES.joinToString(",") { "${it}_x,${it}_y" } + ",lfoot_x,lfoot_y,rfoot_x,rfoot_y," +
            WORLD_NAMES.joinToString(",") { "${it}_wx,${it}_wy,${it}_wz" } + "," +
            (NAMES + listOf("lfoot", "rfoot")).joinToString(",") { "${it}_v" } + "," +
            (NAMES + listOf("lfoot", "rfoot")).joinToString(",") { "${it}_p" } + "," +
            EXTRA_NAMES.joinToString(",") { "${it}_x,${it}_y,${it}_wx,${it}_wy,${it}_wz,${it}_v,${it}_p" } + ",det_ms"
    }
}
