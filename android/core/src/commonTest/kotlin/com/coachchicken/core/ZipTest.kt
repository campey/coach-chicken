package com.coachchicken.core

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The backup zip, on every platform. The backup is a promise to the user: an Android-written one must always restore. */
class ZipTest {
    @OptIn(ExperimentalEncodingApi::class)
    private val javaWritten: ByteArray = Base64.Mime.decode(readFixture("java_written_backup.zip.b64"))

    @Test fun crcMatchesTheStandardCheckValue() =
        assertEquals(0xCBF43926.toInt(), Crc32.of("123456789".encodeToByteArray()))

    @Test fun readsAZipWrittenByJavasZipOutputStream() {
        // deflated entries with data descriptors (sizes after the data), exactly as the Android app has always written backups
        val entries = Zip.read(javaWritten)
        assertEquals(listOf("about.txt", "sessions.csv", "planks/1762154100000.txt", "planks/empty.txt"), entries.map { it.name })
        assertEquals("", entries.last().data.decodeToString())
        assertTrue(entries[1].data.decodeToString().startsWith("startedAt,exercise,durationMs,completed\n2026-11-03T07:15:00Z,plank,61234,true"))
    }

    @Test fun anAndroidBackupRestores() {
        val b = assertNotNull(Backup.decode(javaWritten))
        assertEquals(2, SessionCsv.parseAll(b.sessionsCsv).size)
        assertEquals(setOf("1762154100000.txt"), b.planks.keys) // "empty.txt" isn't a plank's name: ignored
    }

    @Test fun roundTripsEverySizeIncludingEmptyAndIncompressible() {
        val noise = ByteArray(5000) { ((it * 7919) xor (it ushr 3)).toByte() }
        val files = listOf(
            Zip.Entry("a.txt", "hello ".repeat(2000).encodeToByteArray()),
            Zip.Entry("empty.txt", ByteArray(0)),
            Zip.Entry("noise.bin", noise),
            Zip.Entry("ünïcödé/name.txt", "ok".encodeToByteArray()),
        )
        val back = Zip.read(Zip.write(files))
        assertEquals(files.map { it.name }, back.map { it.name })
        files.zip(back).forEach { (a, b) -> assertContentEquals(a.data, b.data, a.name) }
    }

    @Test fun backupRoundTrips() {
        val c = BackupContents("startedAt,exercise,durationMs,completed\n2026-11-03T07:15:00Z,plank,61234,true\n", mapOf("1762154100000.txt" to "#plank v1 x\n1,2,3"))
        assertEquals(c, Backup.decode(Backup.encode(c, "test")))
    }

    @Test fun somethingThatIsNotAZipIsNotABackup() {
        assertNull(Backup.decode("not a zip at all".encodeToByteArray()))
        assertNull(Backup.decode(ByteArray(0)))
        assertFailsWith<Zip.FormatException> { Zip.read(ByteArray(100)) }
    }

    @Test fun aDamagedEntryIsRefusedNotMisread() {
        val bytes = Zip.write(listOf(Zip.Entry("a.txt", "the quick brown fox ".repeat(50).encodeToByteArray())))
        bytes[40] = (bytes[40].toInt() xor 0x55).toByte() // inside the compressed data
        assertFailsWith<Zip.FormatException> { Zip.read(bytes) }
    }
}
