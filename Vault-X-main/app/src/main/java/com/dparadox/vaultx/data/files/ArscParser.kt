package com.dparadox.vaultx.data.files

import java.io.File
import java.util.zip.ZipFile

/**
 * Read-only viewer for the global string pool of a resources.arsc file,
 * written for VaultX. This is intentionally partial: it parses the ResTable
 * header and the first (global) ResStringPool chunk — UTF-8 or UTF-16 — and
 * returns its strings. It does NOT decode packages, resource ids, values or
 * configurations; per-package string pools are not read. Nothing is modified.
 */
object ArscParser {

    data class ArscStrings(
        val strings: List<String>,
        /** true = UTF-8 pool, false = UTF-16 pool. */
        val utf8: Boolean,
        /** Package count from the ResTable header (0 if the file was a bare pool). */
        val packageCount: Int,
        /** true when a safety cap cut the pool short. */
        val truncated: Boolean
    )

    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val UTF8_FLAG = 0x00000100
    private const val MAX_STRINGS = 200_000
    private const val MAX_STRING_CHARS = 100_000
    private const val MAX_ARSC_BYTES = 128 * 1024 * 1024

    fun parseFile(file: File): Result<ArscStrings> = runCatching {
        require(file.isFile) { "Not a file: ${file.name}" }
        require(file.length() <= MAX_ARSC_BYTES) { "resources.arsc too large to inspect (${file.length()} bytes)" }
        parse(file.readBytes()).getOrThrow()
    }

    /** Reads the resources.arsc entry out of an APK. */
    fun parseFromApk(apk: File): Result<ArscStrings> = runCatching {
        ZipFile(apk).use { z ->
            val e = z.getEntry("resources.arsc") ?: error("No resources.arsc inside this APK")
            require(e.size in 0..MAX_ARSC_BYTES.toLong()) { "resources.arsc too large to inspect (${e.size} bytes)" }
            parse(z.getInputStream(e).use { it.readBytes() }).getOrThrow()
        }
    }

    fun parse(bytes: ByteArray): Result<ArscStrings> = runCatching {
        require(bytes.size >= 8) { "Too small to be resources.arsc (${bytes.size} bytes)" }
        val r = Reader(bytes)
        var packageCount = 0
        var poolOff = -1

        when (r.u16(0)) {
            RES_STRING_POOL_TYPE -> poolOff = 0 // bare string pool
            RES_TABLE_TYPE -> {
                val headerSize = r.u16(2).coerceAtLeast(12)
                packageCount = r.u32(8).coerceIn(0, 10_000)
                // Walk top-level chunks looking for the global string pool.
                var off = headerSize
                var guard = 0
                while (off + 8 <= bytes.size && guard++ < 10_000) {
                    val type = r.u16(off)
                    val size = r.u32(off + 4)
                    if (type == RES_STRING_POOL_TYPE) { poolOff = off; break }
                    if (size < 8) break
                    off += size
                }
                require(poolOff >= 0) { "No global string pool found in this resources.arsc" }
            }
            else -> error("Not a resources.arsc file (unexpected chunk type 0x${r.u16(0).toString(16)})")
        }

        parsePool(r, bytes.size, poolOff, packageCount)
    }

    private fun parsePool(r: Reader, fileSize: Int, off: Int, packageCount: Int): ArscStrings {
        val headerSize = r.u16(off + 2).coerceAtLeast(28)
        val declared = r.u32(off + 8)
        val flags = r.u32(off + 16)
        val stringsStart = r.u32(off + 20)
        val utf8 = flags and UTF8_FLAG != 0

        var truncated = declared > MAX_STRINGS
        val count = declared.coerceIn(0, MAX_STRINGS)
        val offsetsBase = off + headerSize
        val stringsBase = off + stringsStart
        require(stringsStart >= headerSize && stringsBase < fileSize) { "Corrupt string pool offsets" }

        val strings = ArrayList<String>(count)
        for (i in 0 until count) {
            val rel = r.u32(offsetsBase + i * 4)
            val at = stringsBase + rel
            strings += if (at !in 0 until fileSize) "<bad string offset>"
            else if (utf8) r.utf8String(at) else r.utf16String(at)
            if (strings.last().length >= MAX_STRING_CHARS) truncated = true
        }
        return ArscStrings(strings, utf8, packageCount, truncated)
    }

    private class Reader(private val b: ByteArray) {
        fun u16(off: Int): Int {
            if (off < 0 || off + 2 > b.size) return 0
            return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        }

        fun u32(off: Int): Int {
            if (off < 0 || off + 4 > b.size) return 0
            return (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)
        }

        /** ResStringPool UTF-8 length: 1 byte, or 2 when the high bit is set. */
        private fun utf8Len(off: Int): Pair<Int, Int> {
            if (off !in b.indices) return 0 to off
            val first = b[off].toInt() and 0xFF
            return if (first and 0x80 != 0 && off + 1 < b.size) {
                (((first and 0x7F) shl 8) or (b[off + 1].toInt() and 0xFF)) to off + 2
            } else first to off + 1
        }

        /** UTF-8 pool string: UTF-16 length, UTF-8 length, bytes, NUL. */
        fun utf8String(off: Int): String {
            val (_, afterUtf16Len) = utf8Len(off)
            val (byteLen, start) = utf8Len(afterUtf16Len)
            val len = byteLen.coerceIn(0, minOf(MAX_STRING_CHARS, b.size - start))
            if (len <= 0 || start !in b.indices) return ""
            return String(b, start, len, Charsets.UTF_8)
        }

        /** UTF-16 pool string: u16 length (two u16s when high bit set), chars, NUL. */
        fun utf16String(off: Int): String {
            var p = off
            var len = u16(p); p += 2
            if (len and 0x8000 != 0) {
                len = ((len and 0x7FFF) shl 16) or u16(p); p += 2
            }
            len = len.coerceIn(0, MAX_STRING_CHARS)
            val sb = StringBuilder(minOf(len, 1024))
            var i = 0
            while (i < len && p + 2 <= b.size) {
                sb.append(u16(p).toChar()); p += 2; i++
            }
            return sb.toString()
        }
    }
}
