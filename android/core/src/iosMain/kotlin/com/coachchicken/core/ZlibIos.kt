package com.coachchicken.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.deflate
import platform.zlib.deflateBound
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

// Apple's zlib, in raw-deflate mode (windowBits -15: no zlib header), the same stream format zip entries use.

@OptIn(ExperimentalForeignApi::class)
internal actual fun deflateRaw(data: ByteArray): ByteArray = memScoped {
    val s = alloc<z_stream>()
    check(deflateInit2_(s.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, -15, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().convert()) == Z_OK) { "deflateInit2 failed" }
    try {
        val out = ByteArray(deflateBound(s.ptr, data.size.convert()).toInt() + 16)
        val input = if (data.isEmpty()) ByteArray(1) else data
        input.usePinned { i ->
            out.usePinned { o ->
                s.next_in = i.addressOf(0).reinterpret()
                s.avail_in = data.size.convert()
                s.next_out = o.addressOf(0).reinterpret()
                s.avail_out = out.size.convert()
                check(deflate(s.ptr, Z_FINISH) == Z_STREAM_END) { "deflate did not finish" }
            }
        }
        out.copyOf(s.total_out.toInt())
    } finally {
        deflateEnd(s.ptr)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun inflateRaw(data: ByteArray, size: Int): ByteArray = memScoped {
    val s = alloc<z_stream>()
    if (inflateInit2_(s.ptr, -15, ZLIB_VERSION, sizeOf<z_stream>().convert()) != Z_OK) throw Zip.FormatException("inflateInit2 failed")
    try {
        val out = ByteArray(maxOf(size, 1))
        val input = if (data.isEmpty()) ByteArray(1) else data
        val result = input.usePinned { i ->
            out.usePinned { o ->
                s.next_in = i.addressOf(0).reinterpret()
                s.avail_in = data.size.convert()
                s.next_out = o.addressOf(0).reinterpret()
                s.avail_out = out.size.convert()
                inflate(s.ptr, Z_FINISH)
            }
        }
        if (result != Z_STREAM_END || s.total_out.toInt() != size) throw Zip.FormatException("damaged data (zlib $result)")
        out.copyOf(size)
    } finally {
        inflateEnd(s.ptr)
    }
}
