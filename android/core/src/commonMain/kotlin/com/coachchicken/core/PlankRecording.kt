package com.coachchicken.core

import kotlinx.datetime.Instant

/**
 * One sampled moment of a plank, for replaying it later on the summary card.
 * [tMs] is relative to the plank's start (negative = the lead-in), [grade] is 0 no body, 1 not a plank, 2 ok, 3 perfect,
 * [hipFlexionDeg] is the bend at the hip in degrees from straight (flexion +, extension -; [PlankMetrics.hipFlexionDeg]), null
 * when it could not be measured, and [joints] holds the x,y of [PoseLog.LOGGED] joints
 * (26 floats, NaN for a joint that was not visible) or is null when no body was seen. [world] holds the detector's 3D points, for
 * replaying the plank with the 3D character (planks recorded before they were kept have none, and replay in 2D): see
 * [PlankRecordingCodec.WORLD_VALUES].
 */
class RecFrame(val tMs: Long, val grade: Int, val aura: Float, val hipFlexionDeg: Float?, val joints: FloatArray?, val world: FloatArray? = null) {
    /**
     * The frame as the detector's landmarks, world positions and visibility included, for the 3D character; null without [world].
     * Joints not kept are blank (visibility 0).
     */
    fun landmarks(): List<Landmark>? {
        val w = world ?: return null
        val j = joints ?: return null
        val xy = HashMap<Int, Pair<Float, Float>>()
        PoseLog.LOGGED.forEachIndexed { k, idx -> if (!j[2 * k].isNaN() && !j[2 * k + 1].isNaN()) xy[idx] = j[2 * k] to j[2 * k + 1] }
        PoseLog.FEET.forEachIndexed { k, idx -> if (!w[2 * k].isNaN() && !w[2 * k + 1].isNaN()) xy[idx] = w[2 * k] to w[2 * k + 1] }
        val out = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
        PlankRecordingCodec.WORLD_JOINTS.forEachIndexed { k, idx ->
            val o = 2 * PoseLog.FEET.size + 4 * k
            val p = xy[idx]
            if (p == null || w[o].isNaN() || w[o + 1].isNaN() || w[o + 2].isNaN()) return@forEachIndexed
            out[idx] = Landmark(p.first, p.second, if (w[o + 3].isNaN()) 1f else w[o + 3], world = Vec3(w[o].toDouble(), w[o + 1].toDouble(), w[o + 2].toDouble()))
        }
        return out
    }
}

/** Where a plank happened: the background of its session and its card. Add a location here and in the app's `drawScene`. */
enum class Scene(val id: String) {
    FARM("farm");

    companion object {
        /** The scene saved as [id]; planks from before locations existed, and ids this version does not know, are on the farm. */
        fun fromId(id: String?): Scene = entries.firstOrNull { it.id == id } ?: FARM
    }
}

/** A finished plank, kept so its card can be replayed. [mirror] is true for the front camera (the preview is mirrored). */
class PlankRecording(
    val startedAt: Instant,
    val aspect: Float,
    val mirror: Boolean,
    val goalMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val frames: List<RecFrame>,
    /** The green goal zone as it was when the plank started, drawn on the form tile. */
    val target: PlankTarget? = null,
    /** The location, drawn behind the skeleton on the card. */
    val scene: Scene = Scene.FARM,
)

/**
 * Plain text, one file per plank: a `#plank v2` header line, then `t_ms,grade,aura,hip,x0,y0,...` rows, optionally followed by the
 * 3D block ([WORLD_VALUES]). See docs/DATA.md. Versions: v1 (up to 0.8.0) stored `hip` as the angle at the hip, 180 = straight
 * and unsigned; v2 stores the hip's flexion from straight, signed. v1 files still load: their angle becomes flexion, signed
 * from the row's own joints ([v1Flexion]).
 */
object PlankRecordingCodec {
    /** The version written now. */
    const val VERSION = 2
    /** x,y for each of [PoseLog.LOGGED]. Older recordings hold only the first 26 (no eyes, ears or mouth) and are padded. */
    val JOINT_VALUES = 2 * PoseLog.LOGGED.size
    private const val LEGACY_VALUES = 26
    /** The joints whose 3D points are kept: [PoseLog.LOGGED] and the feet. */
    val WORLD_JOINTS = PoseLog.LOGGED + PoseLog.FEET
    /**
     * The 3D block after the joints (kept since 0.7.0-3d.8): the feet's picture x,y (not in [PoseLog.LOGGED]), then for each of
     * [WORLD_JOINTS] the detector's world x,y,z (metres, hips at the origin, y down) and visibility.
     */
    val WORLD_VALUES = 2 * PoseLog.FEET.size + 4 * WORLD_JOINTS.size

    fun encode(r: PlankRecording): String = buildString {
        append("#plank v$VERSION startedAt=${r.startedAt} aspect=${f(r.aspect, 4)} mirror=${r.mirror} goalMs=${r.goalMs} durationMs=${r.durationMs} completed=${r.completed} scene=${r.scene.id}${r.target?.let { " target=${f(it.ax,4)};${f(it.ay,4)};${f(it.bx,4)};${f(it.by,4)};${f(it.halfWidth,4)};${it.side}" } ?: ""}\n")
        for (fr in r.frames) {
            append(fr.tMs).append(',').append(fr.grade).append(',').append(f(fr.aura, 2)).append(',')
            append(fr.hipFlexionDeg?.let { f(it, 1) } ?: "")
            for (k in 0 until JOINT_VALUES) {
                append(',')
                val v = fr.joints?.get(k)
                if (v != null && !v.isNaN()) append(f(v, 3))
            }
            fr.world?.let { w ->
                for (k in 0 until WORLD_VALUES) {
                    append(',')
                    val v = w.getOrNull(k)
                    if (v != null && !v.isNaN()) append(f(v, if ((k - 2 * PoseLog.FEET.size) % 4 == 3) 2 else 3))
                }
            }
            append('\n')
        }
    }

    /** Null if the text is not a recording. Malformed rows are skipped. */
    fun decode(text: String): PlankRecording? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return null
        val head = lines.next()
        val version = when {
            head.startsWith("#plank v1 ") || head == "#plank v1" -> 1
            head.startsWith("#plank v2 ") || head == "#plank v2" -> 2
            else -> return null // not a recording, or one from a newer version than this one reads
        }
        val kv = head.split(' ').drop(2).mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        return try {
            val frames = ArrayList<RecFrame>()
            for (line in lines) {
                val p = line.split(',')
                if (p.size != 4 + JOINT_VALUES && p.size != 4 + LEGACY_VALUES && p.size != 4 + JOINT_VALUES + WORLD_VALUES) continue
                val jointCells = p.subList(4, minOf(p.size, 4 + JOINT_VALUES))
                val joints = if (jointCells.all { it.isEmpty() }) null
                else FloatArray(JOINT_VALUES) { p.getOrNull(4 + it)?.toFloatOrNull() ?: Float.NaN }
                val worldCells = if (p.size > 4 + JOINT_VALUES) p.subList(4 + JOINT_VALUES, p.size) else emptyList()
                val world = if (worldCells.all { it.isEmpty() }) null else FloatArray(WORLD_VALUES) { worldCells[it].toFloatOrNull() ?: Float.NaN }
                val hip = p[3].toFloatOrNull()?.let { if (version == 1) v1Flexion(it, joints, kv["aspect"]?.toFloatOrNull() ?: 1f) else it }
                frames += RecFrame(p[0].toLong(), p[1].toInt(), p[2].toFloat(), hip, joints, world)
            }
            PlankRecording(
                startedAt = Instant.parse(kv.getValue("startedAt")),
                aspect = kv.getValue("aspect").toFloat(),
                mirror = kv.getValue("mirror").toBooleanStrict(),
                goalMs = kv.getValue("goalMs").toLong(),
                durationMs = kv.getValue("durationMs").toLong(),
                completed = kv.getValue("completed").toBooleanStrict(),
                frames = frames,
                scene = Scene.fromId(kv["scene"]),
                target = kv["target"]?.split(';')?.takeIf { it.size == 6 }?.let {
                    PlankTarget(it[0].toFloat(), it[1].toFloat(), it[2].toFloat(), it[3].toFloat(), it[4].toFloat(), it[5][0])
                },
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun f(v: Float, digits: Int) = formatFixed(v.toDouble(), digits)

    /**
     * A v1 row's hip angle (180 = straight, unsigned) as flexion: its size is 180 minus the angle; whether the hips were up
     * (flexion) or down (extension) is measured again from the row's joints, as [plankMetrics] does. Without joints to measure,
     * or if they don't say, it is taken as extension (a sag is what dips in a plank; flexion is rarer).
     */
    internal fun v1Flexion(angle: Float, joints: FloatArray?, aspect: Float): Float {
        val size = 180f - angle
        if (size == 0f) return 0f
        val lms = joints?.let { j ->
            MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }.also { out ->
                PoseLog.LOGGED.forEachIndexed { k, idx ->
                    if (!j[2 * k].isNaN() && !j[2 * k + 1].isNaN()) out[idx] = Landmark(j[2 * k], j[2 * k + 1], 1f)
                }
            }
        }
        val measured = lms?.let { plankMetrics(it, aspect) }?.takeIf { it.lower != 'H' }?.hipFlexionDeg
        return if (measured != null && measured > 0) size else -size
    }
}

/**
 * Collects samples (about 4 a second) from the moment a session opens, so that when the plank starts the seconds
 * before it are still there as lead-in. Keeps only the most recent [capacity] samples.
 */
class PlankRecorder(
    private val capacity: Int = 500,
    private val minIntervalMs: Long = 250,
    private val leadInMs: Long = 10_000,
) {
    private class Sample(val tMs: Long, val frame: RecFrame)
    private val samples = ArrayDeque<Sample>()
    private var lastMs = Long.MIN_VALUE

    val size: Int get() = samples.size

    fun clear() {
        samples.clear()
        lastMs = Long.MIN_VALUE
    }

    /** [tMs] is on any steady clock; [grade] is 0..3, see [RecFrame]. Skipped if the last sample was too recent. */
    fun add(tMs: Long, grade: Int, aura: Float, hipFlexionDeg: Float?, joints: FloatArray?, world: FloatArray? = null) {
        if (lastMs != Long.MIN_VALUE && tMs - lastMs < minIntervalMs) return
        lastMs = tMs
        samples.addLast(Sample(tMs, RecFrame(tMs, grade, aura, hipFlexionDeg, joints, world)))
        while (samples.size > capacity) samples.removeFirst()
    }

    /** The samples from [leadInMs] before [plankStartMs] up to [untilMs], with times made relative to the plank start. */
    fun framesFor(plankStartMs: Long, untilMs: Long): List<RecFrame> =
        samples.filter { it.tMs >= plankStartMs - leadInMs && it.tMs <= untilMs }
            .map { RecFrame(it.tMs - plankStartMs, it.frame.grade, it.frame.aura, it.frame.hipFlexionDeg, it.frame.joints, it.frame.world) }
}

/** The joint values for a pose, in [PoseLog.LOGGED] order; a joint below [minVisibility] is NaN. */
fun jointsOf(landmarks: List<Landmark>, minVisibility: Float = 0.3f): FloatArray {
    val out = FloatArray(PlankRecordingCodec.JOINT_VALUES)
    PoseLog.LOGGED.forEachIndexed { k, idx ->
        val l = landmarks.getOrNull(idx)
        val ok = l != null && l.visibility >= minVisibility
        out[2 * k] = if (ok) l!!.x else Float.NaN
        out[2 * k + 1] = if (ok) l!!.y else Float.NaN
    }
    return out
}

/**
 * The 3D block for a pose ([PlankRecordingCodec.WORLD_VALUES]): null when the detector gave no world positions (so the plank
 * replays in 2D). Joints without one are NaN.
 */
fun worldOf(landmarks: List<Landmark>): FloatArray? {
    if (landmarks.none { it.world != null }) return null
    val feet = PoseLog.FEET.size
    val out = FloatArray(PlankRecordingCodec.WORLD_VALUES) { Float.NaN }
    PoseLog.FEET.forEachIndexed { k, idx -> landmarks.getOrNull(idx)?.let { out[2 * k] = it.x; out[2 * k + 1] = it.y } }
    PlankRecordingCodec.WORLD_JOINTS.forEachIndexed { k, idx ->
        val l = landmarks.getOrNull(idx) ?: return@forEachIndexed
        val w = l.world ?: return@forEachIndexed
        val o = 2 * feet + 4 * k
        out[o] = w.x.toFloat(); out[o + 1] = w.y.toFloat(); out[o + 2] = w.z.toFloat(); out[o + 3] = l.visibility
    }
    return out
}

/**
 * Between two recorded poses, [f] of the way from [a] to [b] (0..1), for a smooth replay of frames kept 4 times a second: picture
 * and world positions move, visibility is the lower of the two; a joint missing from either keeps [a]'s.
 */
fun lerpLandmarks(a: List<Landmark>, b: List<Landmark>, f: Double): List<Landmark> = a.mapIndexed { i, p ->
    val q = b.getOrNull(i)
    val pw = p.world; val qw = q?.world
    if (q == null || pw == null || qw == null || p.visibility <= 0f || q.visibility <= 0f) return@mapIndexed p
    val g = f.toFloat()
    Landmark(p.x + (q.x - p.x) * g, p.y + (q.y - p.y) * g, minOf(p.visibility, q.visibility), world = pw + (qw - pw) * f)
}
