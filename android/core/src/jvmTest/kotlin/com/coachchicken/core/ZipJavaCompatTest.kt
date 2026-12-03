package com.coachchicken.core

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/** Backups the app now writes still open in any ordinary zip tool: here, Java's own reader. */
class ZipJavaCompatTest {
    @Test fun javaReadsWhatWeWrite() {
        val c = BackupContents("startedAt,exercise,durationMs,completed\n", mapOf("1.txt" to "x".repeat(3000), "2.txt" to ""))
        val names = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(Backup.encode(c, "test"))).use { z ->
            while (true) { val e = z.nextEntry ?: break; names[e.name] = z.readBytes().decodeToString() }
        }
        assertEquals(setOf("about.txt", "sessions.csv", "planks/1.txt", "planks/2.txt"), names.keys)
        assertEquals("x".repeat(3000), names["planks/1.txt"])
        assertEquals("", names["planks/2.txt"])
    }
}
