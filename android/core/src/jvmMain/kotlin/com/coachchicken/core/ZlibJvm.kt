package com.coachchicken.core

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

internal actual fun deflateRaw(data: ByteArray): ByteArray {
    val d = Deflater(Deflater.DEFAULT_COMPRESSION, true)
    try {
        d.setInput(data)
        d.finish()
        val out = ByteArrayOutputStream(maxOf(64, data.size / 2))
        val buf = ByteArray(8192)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        return out.toByteArray()
    } finally {
        d.end()
    }
}

internal actual fun inflateRaw(data: ByteArray, size: Int): ByteArray {
    val inf = Inflater(true)
    try {
        // a raw stream may need one extra byte of input to finish (the Inflater "nowrap" quirk)
        inf.setInput(data + 0)
        val out = ByteArray(size)
        var n = 0
        while (n < size) {
            val k = inf.inflate(out, n, size - n)
            if (k == 0 && (inf.finished() || inf.needsInput() || inf.needsDictionary())) break
            n += k
        }
        if (n != size) throw Zip.FormatException("inflated $n of $size bytes")
        return out
    } catch (e: DataFormatException) {
        throw Zip.FormatException("damaged data: ${e.message}")
    } finally {
        inf.end()
    }
}
