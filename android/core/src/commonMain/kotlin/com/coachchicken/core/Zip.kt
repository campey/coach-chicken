package com.coachchicken.core

/**
 * Just enough of the zip format for the backup file, on every platform: read any ordinary zip (stored or deflated entries,
 * with or without data descriptors, as Android's `ZipOutputStream` writes them), and write one with deflated entries.
 * The deflate itself is the platform's own zlib ([deflateRaw] / [inflateRaw]). Not supported: ZIP64, encryption,
 * multi-disk archives; a backup needs none of them.
 */
internal object Zip {
    class Entry(val name: String, val data: ByteArray)

    class FormatException(message: String) : Exception(message)

    private const val LOCAL = 0x04034b50
    private const val CENTRAL = 0x02014b50
    private const val END = 0x06054b50
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val UTF8_NAMES = 0x0800
    private const val DOS_DATE_1980_01_01 = 0x0021 // entries carry no real timestamp: the backup's contents have their own

    fun write(entries: List<Entry>): ByteArray {
        val out = Bytes()
        val central = Bytes()
        for (e in entries) {
            val name = e.name.encodeToByteArray()
            val crc = Crc32.of(e.data)
            val deflated = deflateRaw(e.data)
            val (method, body) = if (deflated.size < e.data.size) DEFLATED to deflated else STORED to e.data
            val offset = out.size
            out.int(LOCAL); out.short(20); out.short(UTF8_NAMES); out.short(method); out.short(0); out.short(DOS_DATE_1980_01_01)
            out.int(crc); out.int(body.size); out.int(e.data.size); out.short(name.size); out.short(0)
            out.bytes(name); out.bytes(body)
            central.int(CENTRAL); central.short(20); central.short(20); central.short(UTF8_NAMES); central.short(method)
            central.short(0); central.short(DOS_DATE_1980_01_01); central.int(crc); central.int(body.size); central.int(e.data.size)
            central.short(name.size); central.short(0); central.short(0); central.short(0); central.short(0); central.int(0)
            central.int(offset); central.bytes(name)
        }
        val centralOffset = out.size
        out.bytes(central.toByteArray())
        out.int(END); out.short(0); out.short(0); out.short(entries.size); out.short(entries.size)
        out.int(central.size); out.int(centralOffset); out.short(0)
        return out.toByteArray()
    }

    /** The files in [zip] (directories skipped), in the order of its central directory. Throws [FormatException] if it isn't a zip. */
    fun read(zip: ByteArray): List<Entry> {
        val end = findEnd(zip) ?: throw FormatException("not a zip: no end of central directory")
        val count = zip.u16(end + 10)
        var p = zip.s32(end + 16)
        val result = ArrayList<Entry>(count)
        repeat(count) {
            if (p < 0 || p + 46 > zip.size || zip.s32(p) != CENTRAL) throw FormatException("bad central directory")
            val flags = zip.u16(p + 8)
            val method = zip.u16(p + 10)
            val crc = zip.s32(p + 16)
            val compressed = zip.s32(p + 20)
            val size = zip.s32(p + 24)
            val nameLen = zip.u16(p + 28)
            val extraLen = zip.u16(p + 30)
            val commentLen = zip.u16(p + 32)
            val local = zip.s32(p + 42)
            if (p + 46 + nameLen > zip.size) throw FormatException("bad central directory")
            val name = zip.decodeToString(p + 46, p + 46 + nameLen)
            p += 46 + nameLen + extraLen + commentLen
            if (flags and 1 != 0) throw FormatException("encrypted entries are not supported")
            if (compressed < 0 || size < 0 || compressed == -1 || size == -1) throw FormatException("ZIP64 is not supported")
            if (name.endsWith("/")) return@repeat
            if (local < 0 || local + 30 > zip.size || zip.s32(local) != LOCAL) throw FormatException("bad local header for $name")
            val start = local + 30 + zip.u16(local + 26) + zip.u16(local + 28)
            if (start + compressed > zip.size) throw FormatException("truncated entry $name")
            val raw = zip.copyOfRange(start, start + compressed)
            val data = when (method) {
                STORED -> raw
                DEFLATED -> inflateRaw(raw, size)
                else -> throw FormatException("compression method $method is not supported")
            }
            if (data.size != size || Crc32.of(data) != crc) throw FormatException("$name is damaged (checksum)")
            result += Entry(name, data)
        }
        return result
    }

    private fun findEnd(zip: ByteArray): Int? {
        var i = zip.size - 22
        val stop = maxOf(0, zip.size - 22 - 0xFFFF)
        while (i >= stop) {
            if (zip.s32(i) == END) return i
            i--
        }
        return null
    }

    private fun ByteArray.u16(i: Int) = (this[i].toInt() and 0xFF) or ((this[i + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.s32(i: Int) = u16(i) or (u16(i + 2) shl 16)

    /** A growable little-endian byte buffer. */
    private class Bytes {
        private var buf = ByteArray(1024)
        var size = 0
            private set

        private fun room(n: Int) {
            if (size + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + n))
        }

        fun short(v: Int) { room(2); buf[size++] = v.toByte(); buf[size++] = (v ushr 8).toByte() }
        fun int(v: Int) { short(v and 0xFFFF); short(v ushr 16) }
        fun bytes(b: ByteArray) { room(b.size); b.copyInto(buf, size); size += b.size }
        fun toByteArray() = buf.copyOf(size)
    }
}

/** CRC-32 (the zip and gzip polynomial), as a signed Int with the same bits as the unsigned value. */
internal object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    fun of(data: ByteArray): Int {
        var c = -1
        for (b in data) c = table[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
        return c.inv()
    }
}

/** Raw deflate (no zlib header), the platform's own implementation. */
internal expect fun deflateRaw(data: ByteArray): ByteArray

/** Raw inflate of [data] to exactly [size] bytes; throws [Zip.FormatException] if the data is damaged. */
internal expect fun inflateRaw(data: ByteArray, size: Int): ByteArray
