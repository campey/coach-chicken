package com.coachchicken.core

import java.io.InputStream
import java.io.OutputStream

/** Writes the backup to [out] (the Android file picker's stream). */
fun Backup.write(contents: BackupContents, appVersion: String, out: OutputStream) = out.write(encode(contents, appVersion))

/** Reads a backup from [input]; null if it isn't one. */
fun Backup.read(input: InputStream): BackupContents? = decode(input.readBytes())
