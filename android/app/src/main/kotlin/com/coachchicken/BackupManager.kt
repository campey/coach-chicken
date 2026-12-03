package com.coachchicken

import android.content.Context
import android.net.Uri

/** Moves the backup's bytes (built and merged by the shared [Backups]) to and from a file the person picks. */
class BackupManager(private val context: Context) {
    private val backups = Backups(AndroidFiles(context), BuildConfig.VERSION_NAME)

    /** Writes the backup to [uri]; returns how many sessions it holds. */
    fun export(uri: Uri): Int {
        val (bytes, sessions) = backups.export()
        val out = context.contentResolver.openOutputStream(uri) ?: error("cannot open the file to write")
        out.use { it.write(bytes) }
        return sessions
    }

    /** Merges the backup at [uri] into what is on the phone. Null if the file is not a backup. */
    fun restore(uri: Uri): RestoreResult? {
        val input = context.contentResolver.openInputStream(uri) ?: error("cannot open the file to read")
        return backups.restore(input.use { it.readBytes() })
    }
}
