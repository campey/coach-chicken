package com.coachchicken

import com.coachchicken.core.Backup
import com.coachchicken.core.BackupContents
import com.coachchicken.core.PlankRecording
import com.coachchicken.core.PlankRecordingCodec
import com.coachchicken.core.SessionCsv
import com.coachchicken.core.SessionRecord
import kotlinx.datetime.Instant

/**
 * The app's private text files, by path relative to its storage root ("sessions.csv", "planks/<ms>.txt"). Formats in docs/DATA.md.
 * Android: Context.filesDir. iOS: the app's Application Support folder.
 */
interface TextFiles {
    /** The file's text, or null if there is no such file. */
    fun read(path: String): String?
    /** Creates or replaces the file (and its folder). */
    fun write(path: String, text: String)
    /** Adds to the end of the file, creating it if need be. */
    fun append(path: String, text: String)
    /** The names of the files directly in [dir] (not folders); empty if there is no such folder. */
    fun list(dir: String): List<String>
}

/** The session log: an append-only CSV of every plank. */
class SessionStore(private val files: TextFiles) {
    fun append(record: SessionRecord) {
        if (files.read(FILE) == null) files.write(FILE, SessionCsv.HEADER + "\n")
        files.append(FILE, SessionCsv.format(record) + "\n")
    }

    fun readAll(): List<SessionRecord> = files.read(FILE)?.let { SessionCsv.parseAll(it) } ?: emptyList()

    /** The raw log text, for a backup. */
    fun readText(): String = files.read(FILE) ?: ""

    /** Replaces the log with [text] (the merged log, when restoring a backup). */
    fun writeText(text: String) = files.write(FILE, text)

    private companion object {
        const val FILE = "sessions.csv"
    }
}

/** One small text file per plank, named by its start time, so its card can be replayed. */
class PlankStore(private val files: TextFiles) {
    private fun pathFor(startedAt: Instant) = "$DIR/${startedAt.toEpochMilliseconds()}.txt"

    fun save(r: PlankRecording) = files.write(pathFor(r.startedAt), PlankRecordingCodec.encode(r))

    /** Null when there is no recording for that plank (it predates recording, or the file is unreadable). */
    fun load(startedAt: Instant): PlankRecording? = files.read(pathFor(startedAt))?.let { PlankRecordingCodec.decode(it) }

    /** Every saved replay as file name to text, for a backup. */
    fun readAllRaw(): Map<String, String> =
        files.list(DIR).filter { it.endsWith(".txt") }.mapNotNull { name -> files.read("$DIR/$name")?.let { name to it } }.toMap()

    /** Writes a replay from a backup unless one with that name is already here. True if it was written. */
    fun writeRawIfMissing(name: String, text: String): Boolean {
        if (files.read("$DIR/$name") != null) return false
        files.write("$DIR/$name", text)
        return true
    }

    private companion object {
        const val DIR = "planks"
    }
}

/** What a restore changed. */
data class RestoreResult(val sessionsAdded: Int, val replaysAdded: Int)

/** The backup file's bytes from what is stored, and a merge of one back in. The platform only moves the bytes to and from a file the person picks. */
class Backups(files: TextFiles, private val appVersion: String) {
    private val sessions = SessionStore(files)
    private val planks = PlankStore(files)

    /** The backup's bytes, and how many sessions it holds. */
    fun export(): Pair<ByteArray, Int> {
        val text = sessions.readText()
        return Backup.encode(BackupContents(text, planks.readAllRaw()), appVersion) to SessionCsv.parseAll(text).size
    }

    /** Merges the backup in [bytes] into what is stored. Null if it is not a backup. */
    fun restore(bytes: ByteArray): RestoreResult? {
        val contents = Backup.decode(bytes) ?: return null
        val (merged, added) = Backup.mergeSessions(sessions.readText(), contents.sessionsCsv)
        if (added > 0) sessions.writeText(merged)
        val replays = contents.planks.count { (name, text) -> planks.writeRawIfMissing(name, text) }
        return RestoreResult(added, replays)
    }
}
