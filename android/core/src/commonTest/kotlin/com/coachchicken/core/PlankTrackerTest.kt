package com.coachchicken.core

import com.coachchicken.core.PlankTracker.Event
import com.coachchicken.core.PoseReading.NOT_PLANK
import com.coachchicken.core.PoseReading.PLANK
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Frames arrive ~every 100ms here (the real camera is faster, which only smooths things further). */
class PlankTrackerTest {
    private class Run(val tracker: PlankTracker = PlankTracker()) {
        val events = mutableListOf<Pair<Long, Event>>()

        fun feed(from: Long, to: Long, reading: PoseReading, step: Long = 100) {
            var t = from
            while (t <= to) {
                tracker.update(t, reading)?.let { events += t to it }
                t += step
            }
        }

        fun feedPattern(from: Long, to: Long, step: Long = 100, reading: (Int) -> PoseReading) {
            var t = from
            var i = 0
            while (t <= to) {
                tracker.update(t, reading(i++))?.let { events += t to it }
                t += step
            }
        }

        val kinds get() = events.map { it.second }
        fun at(e: Event) = events.first { it.second == e }.first
    }

    // --- starting ------------------------------------------------------------------------

    @Test fun startsAfterAHeldPlank() {
        val r = Run()
        r.feed(0, 3_000, PLANK)
        assertEquals(listOf(Event.STARTED), r.kinds)
        assertTrue(r.at(Event.STARTED) in 800..2_200, "started at ${r.at(Event.STARTED)}")
        assertTrue(r.tracker.active)
    }

    @Test fun aBlipDoesNotStart() {
        val r = Run()
        r.feed(0, 200, PLANK)
        r.feed(300, 5_000, NOT_PLANK)
        assertTrue(r.events.isEmpty())
        assertTrue(!r.tracker.active)
    }

    @Test fun halfBadFramesWhileGettingIntoPositionDoNotStart() {
        val r = Run()
        r.feedPattern(0, 10_000) { if (it % 2 == 0) PLANK else NOT_PLANK }
        assertTrue(r.events.isEmpty())
    }

    // --- the low-pass filter: scattered bad frames inside a plank --------------------------

    @Test fun aThirdOfFramesBeingBadNeverEndsAPlank() {
        // the real-phone failure: a good plank with scattered NOT_PLANK frames kept "restarting" a lapse
        val r = Run()
        r.feed(0, 1_500, PLANK)
        r.feedPattern(1_600, 60_000) { if (it % 3 == 0) NOT_PLANK else PLANK }
        assertEquals(listOf(Event.STARTED), r.kinds)
        assertTrue(r.tracker.active)
    }

    @Test fun clustersOfBadFramesUnderAHalfSecondAreIgnored() {
        val r = Run()
        r.feed(0, 1_500, PLANK)
        for (k in 0 until 20) { // every 2s: 0.4s of bad frames
            val t0 = 2_000L + k * 2_000
            r.feed(t0, t0 + 400, NOT_PLANK)
            r.feed(t0 + 500, t0 + 1_900, PLANK)
        }
        assertEquals(listOf(Event.STARTED), r.kinds)
    }

    // --- a real lapse -------------------------------------------------------------------

    @Test fun aRealLapseWarnsThenEndsThreeSecondsAfterTheLastGoodFrame() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 12_000, NOT_PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.ENDED), r.kinds)
        assertEquals(6_000L, r.at(Event.WARNING))  // 1s after the last good frame
        assertEquals(8_000L, r.at(Event.ENDED))    // 3s after it
        assertEquals(5_000L, r.tracker.lastEndedLostAtMs) // back-dated to when the plank was last held
        assertTrue(!r.tracker.active)
    }

    @Test fun aBriefDropoutRaisesNothing() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 5_600, NOT_PLANK) // 0.6s
        r.feed(5_700, 15_000, PLANK)
        assertEquals(listOf(Event.STARTED), r.kinds)
        assertTrue(r.tracker.active)
    }

    @Test fun gettingBackWithinTheGraceSilencesTheWarning() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 6_500, NOT_PLANK) // lapse, warned at 6.0s
        r.feed(6_600, 12_000, PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.RECOVERED), r.kinds)
        assertTrue(r.tracker.active)
        assertTrue(!r.tracker.isWarning)
    }

    @Test fun warnsAgainOnTheNextLapse() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 6_500, NOT_PLANK)
        r.feed(6_600, 12_000, PLANK)
        r.feed(12_100, 13_500, NOT_PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.RECOVERED, Event.WARNING), r.kinds)
    }

    @Test fun needsAFreshStartAfterEnding() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 9_000, NOT_PLANK) // ended
        r.feed(9_100, 9_500, PLANK)
        assertTrue(!r.tracker.active)
        r.feed(9_600, 12_000, PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.ENDED, Event.STARTED), r.kinds)
    }

    @Test fun lapseIsReportedWhileItHappens() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 6_200, NOT_PLANK)
        assertEquals(1_200L, r.tracker.lapseMs(6_200))
        assertTrue(r.tracker.isWarning)
        assertEquals(3_000L, r.tracker.endGraceMs)
    }

    // --- started from a button ----------------------------------------------------------

    @Test fun buttonStartDoesNotEndWhileGettingIntoPosition() {
        val r = Run()
        r.tracker.startedExternally()
        assertTrue(r.tracker.active)
        r.feed(0, 30_000, NOT_PLANK) // far past the grace period, still getting down
        assertTrue(r.events.isEmpty())
        assertTrue(r.tracker.active)
    }

    @Test fun buttonStartThenPlankSeenThenGettingUpEnds() {
        val r = Run()
        r.tracker.startedExternally()
        r.feed(0, 5_000, NOT_PLANK)
        r.feed(5_100, 20_000, PLANK)
        r.feed(20_100, 30_000, NOT_PLANK)
        assertEquals(listOf(Event.WARNING, Event.ENDED), r.kinds)
        assertEquals(20_000L, r.tracker.lastEndedLostAtMs)
    }

    @Test fun aSingleFalsePlankFrameDoesNotArmAButtonStart() {
        val r = Run()
        r.tracker.startedExternally()
        r.feed(1_000, 1_100, PLANK) // blip
        r.feed(1_200, 30_000, NOT_PLANK)
        assertTrue(r.events.isEmpty())
        assertTrue(r.tracker.active)
    }

    @Test fun resetDisarms() {
        val t = PlankTracker()
        t.startedExternally()
        t.reset()
        assertTrue(!t.active)
        assertNull(t.update(0L, NOT_PLANK))
    }

    // --- signals for the UI ----------------------------------------------------------------

    @Test fun holdProgressRisesToOneOnceStarted() {
        val r = Run()
        assertEquals(0f, r.tracker.holdProgress(0))
        var last = 0f
        var t = 0L
        while (!r.tracker.active) {
            r.tracker.update(t, PLANK)
            val p = r.tracker.holdProgress(t)
            assertTrue(p >= last, "progress went backwards at $t: $last -> $p")
            last = p
            t += 100
        }
        assertEquals(1f, r.tracker.holdProgress(t))
    }

    @Test fun smoothedSignalTracksPlankiness() {
        val r = Run()
        r.feed(0, 3_000, PLANK)
        assertTrue(r.tracker.smoothed > 0.95f)
        r.feed(3_100, 6_000, NOT_PLANK)
        assertTrue(r.tracker.smoothed < 0.1f)
    }

    // --- the resume window (an unfinished plank pauses instead of ending) -------------------

    private fun Run.feedOpen(from: Long, to: Long, reading: PoseReading, step: Long = 100) {
        var t = from
        while (t <= to) {
            tracker.update(t, reading, holdOpen = true)?.let { events += t to it }
            t += step
        }
    }

    @Test fun anUnfinishedPlankPausesAndResumesWhenFormComesBack() {
        val r = Run()
        r.feedOpen(0, 5_000, PLANK)
        r.feedOpen(5_100, 9_500, NOT_PLANK) // 4.4 s away: past the 3 s grace
        r.feedOpen(9_600, 12_000, PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.PAUSED, Event.RESUMED), r.kinds)
        assertTrue(r.tracker.active)
        assertTrue(!r.tracker.isPaused)
    }

    @Test fun aPauseThatOutlastsTheWindowEndsBackDated() {
        val r = Run()
        r.feedOpen(0, 5_000, PLANK)
        r.feedOpen(5_100, 15_000, NOT_PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.PAUSED, Event.ENDED), r.kinds)
        val paused = r.at(Event.PAUSED)
        assertTrue(r.at(Event.ENDED) - paused in 4_900..5_100, "ended ${r.at(Event.ENDED) - paused} ms after pausing")
        assertEquals(5_000L, r.tracker.lastEndedLostAtMs, "dated from the last plank frame")
        assertTrue(!r.tracker.active)
    }

    @Test fun withoutHoldOpenTheGraceStillEndsThePlank() {
        val r = Run()
        r.feed(0, 5_000, PLANK)
        r.feed(5_100, 15_000, NOT_PLANK)
        assertEquals(listOf(Event.STARTED, Event.WARNING, Event.ENDED), r.kinds)
    }
}

/**
 * A real 0.6.3 session (cat_run.csv): a good plank, then a cat in front of the camera for ~3.6 s while the plank was held.
 * The 3 s grace ended it 50 ms before good frames came back; the resume window must carry it on instead.
 */
class CatRunReplayTest {
    private val rows: List<Pair<Long, PoseReading>> = readFixture("cat_run.csv").lines()
        .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("t_ms") }
        .map { line ->
            val f = line.split(',')
            f[0].toLong() to when (f[2]) { "PERFECT", "OK" -> PoseReading.PLANK; "NOT_PLANK" -> PoseReading.NOT_PLANK; else -> PoseReading.NO_BODY }
        }

    private fun replay(holdOpen: Boolean): List<Pair<Long, Event>> {
        val t = PlankTracker()
        return rows.mapNotNull { (ms, reading) -> t.update(ms, reading, holdOpen)?.let { ms to it } }
    }

    @Test fun theGraceAloneEndsThePlankWhenTheCatWalksIn() {
        val ended = replay(holdOpen = false).firstOrNull { it.second == Event.ENDED }
        assertTrue(ended != null && ended.first in 38_000..39_500, "ended at ${ended?.first}")
    }

    @Test fun theResumeWindowCarriesThePlankOnPastTheCat() {
        val events = replay(holdOpen = true)
        assertTrue(events.none { it.second == Event.ENDED }, "events: $events")
        val paused = events.single { it.second == Event.PAUSED }.first
        val resumed = events.single { it.second == Event.RESUMED }.first
        assertTrue(paused in 38_000..39_500, "paused at $paused")
        assertTrue(resumed - paused < 2_000, "resumed ${resumed - paused} ms after pausing")
    }

    // --- counting -------------------------------------------------------------------------

    /**
     * Two drops to the floor near the end of a real plank (6 Dec, app 0.7.0-3d.12, front camera): the graded readings from the
     * pose log, OK and PERFECT both reading PLANK. Each was shorter than the 3 s grace, so the plank carried on, and the clock used to
     * count them; now the lapses (from the last plank frame to recovering) are left out.
     */
    @Test fun dropsToTheFloorTheyCameBackFromDontCount() {
        val t = PlankTracker()
        var now = 8000L
        while (now < 62477) { t.update(now, PLANK); now += 140 }
        val log = listOf(62477 to PLANK, 62623 to PLANK, 62757 to PLANK, 62913 to PLANK, 63083 to NOT_PLANK, 63232 to NOT_PLANK,
            63363 to NOT_PLANK, 63512 to NOT_PLANK, 63659 to NOT_PLANK, 63815 to NOT_PLANK, 63952 to PLANK, 64129 to PLANK, 64299 to PLANK,
            64444 to PLANK, 64658 to PLANK) + (64829..66833 step 150).map { it to PLANK } + listOf(67029 to PLANK, 67154 to NOT_PLANK,
            67286 to NOT_PLANK, 67456 to NOT_PLANK, 67606 to NOT_PLANK, 67739 to NOT_PLANK, 67908 to NOT_PLANK, 68039 to NOT_PLANK,
            68204 to NOT_PLANK, 68371 to PLANK) + (68543..70000 step 150).map { it to PLANK }
        val events = log.mapNotNull { (ms, r) -> t.update(ms.toLong(), r) }
        assertTrue(Event.ENDED !in events && Event.PAUSED !in events, "$events")
        assertTrue(t.uncountedMs in 3000L..3800L, "uncounted ${t.uncountedMs}") // 62913-64299 and 67029-69045 in the log's own filter
        assertEquals(70000L - 8000 - t.uncountedMs, t.countedMs(70000, 8000))
    }

    @Test fun theClockHoldsDuringALapse() {
        val t = PlankTracker()
        for (ms in 0L..3000L step 100) t.update(ms, PLANK)
        for (ms in 3100L..4000L step 100) t.update(ms, NOT_PLANK)
        val lapse = t.lapseMs(4000)
        assertTrue(lapse > 0)
        assertEquals(4000L - 1000 - lapse, t.countedMs(4000, 1000)) // held from the last plank frame
    }
}
