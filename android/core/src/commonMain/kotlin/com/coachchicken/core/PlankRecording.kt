package com.coachchicken.core

import kotlinx.datetime.Instant

/**
 * One sampled moment of a plank, for replaying it later on the summary card.
 * [tMs] is relative to the plank's start (negative = the lead-in), [grade] is 0 no body, 1 not a plank, 2 ok, 3 perfect,
 * [hipFlexionDeg] is the bend at the hip in degrees from straight (flexion +, extension -; [PlankMetrics.hipFlexionDeg]), null
 * when it could not be measured, and [landmarks] are the detector's points as the session saw them (all [PoseIdx.COUNT]: picture
 * position, visibility and 3D point), null when no body was seen. Nothing is dropped
 * for being unsure: the card judges each point as the session did, from the plank's [PlankRecording.detector].
 */
class RecFrame(val tMs: Long, val grade: Int, val aura: Float, val hipFlexionDeg: Float?, val landmarks: List<Landmark>? = null)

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
    /** The pose detector ("lite", "heavy", ...) the plank was graded with; null for planks from before it was kept (lite). */
    val detector: String? = null,
)

/**
 * Plain text, one file per plank: a `#plank v3` header line, then rows of `t_ms,grade,aura,hip` and, for each of the 33 points, the
 * point's picture x,y, visibility and 3D x,y,z (all blank when no body was seen). See docs/DATA.md. Older versions still load:
 * v1 (up to 0.8.0) stored `hip` as the angle at the hip, 180 = straight and unsigned (it becomes flexion, signed from the row's own
 * joints: [v1Flexion]); v1 and v2 stored only the picture x,y of the points seen at 0.3 or more, and (from 0.7.0-3d.8) a block of
 * 3D points after them. Their dropped points load as unseen (visibility 0).
 */
object PlankRecordingCodec {
    /** The version written now. */
    const val VERSION = 3
    /** The points kept: all the detector's, as the session gets them (hands, heels and eye corners too, used or not). */
    val KEPT = (0 until PoseIdx.COUNT).toList()
    /** The points of v2's 3D block, and of v3 rows from the 0.9.3-33.1 test build: [PoseLog.LOGGED] and the feet. */
    private val V2_POINTS = PoseLog.LOGGED + PoseLog.FEET
    private const val PER_POINT = 6

    // v1 and v2: x,y for each of [PoseLog.LOGGED] (the oldest only the first 13), then optionally the 3D block: the feet's picture
    // x,y, then for each of [V2_POINTS] the 3D x,y,z and visibility
    private val V2_JOINT_VALUES = 2 * PoseLog.LOGGED.size
    private const val V1_JOINT_VALUES = 26
    private val V2_WORLD_VALUES = 2 * PoseLog.FEET.size + 4 * V2_POINTS.size

    fun encode(r: PlankRecording): String = buildString {
        append("#plank v$VERSION startedAt=${r.startedAt} aspect=${f(r.aspect, 4)} mirror=${r.mirror} goalMs=${r.goalMs} durationMs=${r.durationMs} completed=${r.completed} scene=${r.scene.id}")
        r.target?.let { append(" target=${f(it.ax,4)};${f(it.ay,4)};${f(it.bx,4)};${f(it.by,4)};${f(it.halfWidth,4)};${it.side}") }
        r.detector?.let { append(" detector=$it") }
        append('\n')
        for (fr in r.frames) {
            append(fr.tMs).append(',').append(fr.grade).append(',').append(f(fr.aura, 2)).append(',')
            append(fr.hipFlexionDeg?.let { f(it, 1) } ?: "")
            for (i in KEPT) {
                val l = fr.landmarks?.getOrNull(i)
                if (l == null) { repeat(PER_POINT) { append(',') }; continue }
                append(',').append(f(l.x, 3)).append(',').append(f(l.y, 3)).append(',').append(f(l.visibility, 2))
                val w = l.world
                if (w == null) append(",,,") else append(',').append(fd(w.x)).append(',').append(fd(w.y)).append(',').append(fd(w.z))
            }
            append('\n')
        }
    }

    /** Null if the text is not a recording. Malformed rows are skipped. */
    fun decode(text: String): PlankRecording? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return null
        val head = lines.next()
        val version = (1..VERSION).firstOrNull { head.startsWith("#plank v$it ") || head == "#plank v$it" }
            ?: return null // not a recording, or one from a newer version than this one reads
        val kv = head.split(' ').drop(2).mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        return try {
            val frames = ArrayList<RecFrame>()
            for (line in lines) {
                val p = line.split(',')
                frames += (if (version >= 3) v3Frame(p) else oldFrame(p, version, kv["aspect"]?.toFloatOrNull() ?: 1f)) ?: continue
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
                detector = kv["detector"],
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun v3Frame(p: List<String>): RecFrame? {
        val points = when (p.size) {
            4 + PER_POINT * KEPT.size -> KEPT
            4 + PER_POINT * V2_POINTS.size -> V2_POINTS // the 0.9.3-33.1 test build kept 21
            else -> return null
        }
        val body = p.subList(4, p.size)
        val lms = if (body.all { it.isEmpty() }) null else MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }.also { out ->
            points.forEachIndexed { k, i ->
                val c = body.subList(PER_POINT * k, PER_POINT * (k + 1))
                val x = c[0].toFloatOrNull() ?: return@forEachIndexed; val y = c[1].toFloatOrNull() ?: return@forEachIndexed
                val wx = c[3].toDoubleOrNull(); val wy = c[4].toDoubleOrNull(); val wz = c[5].toDoubleOrNull()
                out[i] = Landmark(x, y, c[2].toFloatOrNull() ?: 0f, world = if (wx != null && wy != null && wz != null) Vec3(wx, wy, wz) else null)
            }
        }
        return RecFrame(p[0].toLong(), p[1].toInt(), p[2].toFloat(), p[3].toFloatOrNull(), lms)
    }

    /** A v1 or v2 row as landmarks: the picture x,y of the points seen then, and their 3D points and visibility where the row has them. */
    private fun oldFrame(p: List<String>, version: Int, aspect: Float): RecFrame? {
        if (p.size != 4 + V2_JOINT_VALUES && p.size != 4 + V1_JOINT_VALUES && p.size != 4 + V2_JOINT_VALUES + V2_WORLD_VALUES) return null
        val jointCells = p.subList(4, minOf(p.size, 4 + V2_JOINT_VALUES))
        val worldCells = if (p.size > 4 + V2_JOINT_VALUES) p.subList(4 + V2_JOINT_VALUES, p.size) else emptyList()
        val hasWorld = worldCells.any { it.isNotEmpty() }
        val lms = if (jointCells.all { it.isEmpty() }) null else MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }.also { out ->
            fun xy(i: Int): Pair<Float, Float>? {
                val k = PoseLog.LOGGED.indexOf(i)
                if (k >= 0) return jointCells.getOrNull(2 * k)?.toFloatOrNull()?.let { x -> jointCells.getOrNull(2 * k + 1)?.toFloatOrNull()?.let { x to it } }
                val f = PoseLog.FEET.indexOf(i)
                return worldCells.getOrNull(2 * f)?.toFloatOrNull()?.let { x -> worldCells.getOrNull(2 * f + 1)?.toFloatOrNull()?.let { x to it } }
            }
            V2_POINTS.forEachIndexed { k, i ->
                val (x, y) = xy(i) ?: return@forEachIndexed
                if (!hasWorld) { if (i in PoseLog.LOGGED) out[i] = Landmark(x, y, 1f); return@forEachIndexed }
                val o = 2 * PoseLog.FEET.size + 4 * k
                val w = worldCells.subList(o, o + 4).map { it.toDoubleOrNull() }
                out[i] = Landmark(x, y, w[3]?.toFloat() ?: 1f, world = if (w[0] != null && w[1] != null && w[2] != null) Vec3(w[0]!!, w[1]!!, w[2]!!) else null)
            }
        }
        val hip = p[3].toFloatOrNull()?.let { if (version == 1) v1Flexion(it, lms, aspect) else it }
        return RecFrame(p[0].toLong(), p[1].toInt(), p[2].toFloat(), hip, lms)
    }

    private fun f(v: Float, digits: Int) = formatFixed(v.toDouble(), digits)
    private fun fd(v: Double) = formatFixed(v, 3)

    /**
     * A v1 row's hip angle (180 = straight, unsigned) as flexion: its size is 180 minus the angle; whether the hips were up
     * (flexion) or down (extension) is measured again from the row's joints, as [plankMetrics] does. Without joints to measure,
     * or if they don't say, it is taken as extension (a sag is what dips in a plank; flexion is rarer).
     */
    internal fun v1Flexion(angle: Float, landmarks: List<Landmark>?, aspect: Float): Float {
        val size = 180f - angle
        if (size == 0f) return 0f
        val measured = landmarks?.let { plankMetrics(it, aspect) }?.takeIf { it.lower != 'H' }?.hipFlexionDeg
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
    /** [landmarks]: the detector's points as the session saw them, or null when no body was seen. */
    fun add(tMs: Long, grade: Int, aura: Float, hipFlexionDeg: Float?, landmarks: List<Landmark>?) {
        if (lastMs != Long.MIN_VALUE && tMs - lastMs < minIntervalMs) return
        lastMs = tMs
        samples.addLast(Sample(tMs, RecFrame(tMs, grade, aura, hipFlexionDeg, landmarks?.toList())))
        while (samples.size > capacity) samples.removeFirst()
    }

    /** The samples from [leadInMs] before [plankStartMs] up to [untilMs], with times made relative to the plank start. */
    fun framesFor(plankStartMs: Long, untilMs: Long): List<RecFrame> =
        samples.filter { it.tMs >= plankStartMs - leadInMs && it.tMs <= untilMs }
            .map { RecFrame(it.tMs - plankStartMs, it.frame.grade, it.frame.aura, it.frame.hipFlexionDeg, it.frame.landmarks) }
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
