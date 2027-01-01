package com.coachchicken.core.replay

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Pose logs are not personal data (the maintainer's decision, Jan 2027, issue #16) and may be committed as fixtures: joint positions,
 * visibility, 3D points and the app's own events. Their comment lines must stay that way: nothing that names or places a person or
 * a phone (names, accounts, device ids, places). So every fixture's header lines, meta keys and event kinds are held to the lists
 * below. Extend them only for lines the app itself writes (`PoseLog`, `CoachController`, `SessionDebug`, the cameras).
 * Photos are never committed without the explicit permission of the person in them (CLAUDE.md rule 7).
 */
class FixtureHeadersTest {
    private val headerStarts = listOf("# Aura Farm pose log v", "# Landmarks are normalised", "# camera=")
    private val metaKeys = setOf("camera", "on", "detector", "delegate", "app", "t")
    private val eventKinds = setOf(
        "VIEW", "VIEW_SENSOR", "VIEW_REFERENCE", "DETECTOR", "DETECTOR_LOADED", "DETECTOR_FAILED", "DETECTOR_FAILING", "DELEGATE", "MODE",
        "CAMERA_BOUND", "CAMERA_FOV", "FLIP_CAMERA", "TRACKING_LOST", "TRACKING_FOUND", "TRACKER_STARTED", "TRACKER_WARNING",
        "TRACKER_RECOVERED", "TRACKER_PAUSED", "TRACKER_RESUMED", "TRACKER_ENDED", "PLANK_START", "PLANK_END", "PLANK_TYPE",
        "POSE_START", "POSE_END",
    )

    /** What in [log]'s comment lines is not on the lists, each as "<file>: <line>". */
    private fun unknown(log: PoseLogFile): List<String> =
        log.headerLines.filter { h -> headerStarts.none { h.startsWith(it) } }.map { "${log.name}: $it" } +
            log.meta.keys.filter { it !in metaKeys }.map { "${log.name}: meta key '$it'" } +
            log.eventLines.filter { e -> e.split(' ').getOrNull(2)?.substringBefore('=') !in eventKinds }.map { "${log.name}: $it" }

    @Test fun everyFixtureHeaderIsKnown() {
        val dir = File(javaClass.getResource("/replay")!!.toURI())
        val files = dir.listFiles { f -> f.isFile }!!.sortedBy { it.name }
        assertTrue(files.isNotEmpty())
        val bad = files.flatMap { unknown(PoseLogFile.parse(it.name, it.readText())) }
        if (bad.isNotEmpty()) fail("fixture log lines not on the allow-list (check them for anything personal):\n" + bad.joinToString("\n"))
    }

    @Test fun anUnknownLineIsCaught() {
        val log = PoseLogFile.parse("made-up", """
            # Aura Farm pose log v4. Rows: t_ms,phase
            # camera=front detector=heavy user=someone
            # 12 ACCOUNT id=x
            # 13 VIEW rot=1 screen_up=0,1,0
            t_ms,phase
            14,IDLE
        """.trimIndent())
        val bad = unknown(log)
        assertTrue(bad.any { "meta key 'user'" in it }, bad.toString())
        assertTrue(bad.any { "ACCOUNT" in it }, bad.toString())
        assertTrue(bad.none { "VIEW" in it }, bad.toString())
    }
}
