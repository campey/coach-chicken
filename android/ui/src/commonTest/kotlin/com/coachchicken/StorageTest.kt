package com.coachchicken

import com.coachchicken.core.PlankRecording
import com.coachchicken.core.SessionCsv
import com.coachchicken.core.SessionRecord
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Files in memory: what the platform's TextFiles must behave like. */
class MemoryFiles : TextFiles {
    val files = linkedMapOf<String, String>()
    override fun read(path: String) = files[path]
    override fun write(path: String, text: String) { files[path] = text }
    override fun append(path: String, text: String) { files[path] = (files[path] ?: "") + text }
    override fun list(dir: String) = files.keys.filter { it.startsWith("$dir/") && '/' !in it.removePrefix("$dir/") }.map { it.removePrefix("$dir/") }.sorted()
}

class StorageTest {
    private val t1 = Instant.parse("2026-11-03T07:15:00Z")
    private fun rec(t: Instant, done: Boolean = true) = SessionRecord("plank", t, 61_000, done)

    @Test fun theSessionLogStartsWithItsHeaderAndAppends() {
        val f = MemoryFiles()
        val s = SessionStore(f)
        s.append(rec(t1)); s.append(rec(Instant.parse("2026-11-04T07:15:00Z"), false))
        assertEquals(SessionCsv.HEADER + "\n" + SessionCsv.format(rec(t1)) + "\n" + SessionCsv.format(rec(Instant.parse("2026-11-04T07:15:00Z"), false)) + "\n", f.files["sessions.csv"])
        assertEquals(2, s.readAll().size)
    }

    @Test fun aPlankIsSavedUnderItsStartTimeAndLoadsBack() {
        val f = MemoryFiles()
        val p = PlankStore(f)
        p.save(PlankRecording(t1, 1.333f, true, 60_000, 61_000, true, emptyList()))
        assertTrue("planks/${t1.toEpochMilliseconds()}.txt" in f.files)
        assertEquals(61_000, assertNotNull(p.load(t1)).durationMs)
        assertNull(p.load(Instant.parse("2026-01-01T00:00:00Z")))
    }

    @Test fun aRestoreMergesAndNeverOverwrites() {
        val phone = MemoryFiles()
        SessionStore(phone).append(rec(t1))
        phone.write("planks/1.txt", "mine")
        val other = MemoryFiles()
        SessionStore(other).append(rec(t1)); SessionStore(other).append(rec(Instant.parse("2026-11-05T07:15:00Z")))
        other.write("planks/1.txt", "theirs"); other.write("planks/2.txt", "new")
        val (bytes, count) = Backups(other, "test").export()
        assertEquals(2, count)
        val result = assertNotNull(Backups(phone, "test").restore(bytes))
        assertEquals(RestoreResult(sessionsAdded = 1, replaysAdded = 1), result)
        assertEquals("mine", phone.files["planks/1.txt"])
        assertEquals("new", phone.files["planks/2.txt"])
        assertEquals(2, SessionStore(phone).readAll().size)
        assertFalse(Backups(phone, "test").restore("not a backup".encodeToByteArray()) != null)
    }
}
