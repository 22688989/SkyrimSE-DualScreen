package com.skyrimayn

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

// File formats a Wabbajack list is made of: xxHash64, Octodiff deltas, BSA archives (with LZ4) and DDS textures.
// Written from Wabbajack's source (GPL-3.0, github.com/wabbajack-tools/wabbajack) and Octodiff's (Apache-2.0).
// Plain Java calls only, so all of it is tested off the device.

private val buffers = object : ThreadLocal<ByteArray>() { override fun initialValue() = ByteArray(1 shl 18) }
internal fun ioBuffer(): ByteArray = buffers.get()!!

/** xxHash64, seed 0. Wabbajack writes it as base64 of the little-endian value. */
internal class XxHash64 {
    private var v1 = P1 + P2
    private var v2 = P2
    private var v3 = 0L
    private var v4 = -P1
    private val rest = ByteArray(32)
    private var restLen = 0
    private var total = 0L

    fun update(b: ByteArray, offset: Int, length: Int) {
        var p = offset
        val end = offset + length
        total += length
        if (restLen > 0) {
            val n = minOf(32 - restLen, length)
            System.arraycopy(b, p, rest, restLen, n)
            restLen += n; p += n
            if (restLen < 32) return
            stripe(rest, 0); restLen = 0
        }
        while (p + 32 <= end) { stripe(b, p); p += 32 }
        if (p < end) { System.arraycopy(b, p, rest, 0, end - p); restLen = end - p }
    }

    private fun stripe(b: ByteArray, p: Int) {
        v1 = round(v1, le64(b, p)); v2 = round(v2, le64(b, p + 8)); v3 = round(v3, le64(b, p + 16)); v4 = round(v4, le64(b, p + 24))
    }

    fun digest(): Long {
        var h = if (total >= 32) {
            var x = v1.rotateLeft(1) + v2.rotateLeft(7) + v3.rotateLeft(12) + v4.rotateLeft(18)
            x = merge(x, v1); x = merge(x, v2); x = merge(x, v3); merge(x, v4)
        } else P5
        h += total
        var p = 0
        while (p + 8 <= restLen) { h = (h xor round(0, le64(rest, p))).rotateLeft(27) * P1 + P4; p += 8 }
        if (p + 4 <= restLen) { h = (h xor ((le32(rest, p).toLong() and 0xFFFFFFFFL) * P1)).rotateLeft(23) * P2 + P3; p += 4 }
        while (p < restLen) { h = (h xor ((rest[p].toLong() and 0xFF) * P5)).rotateLeft(11) * P1; p++ }
        h = (h xor (h ushr 33)) * P2
        h = (h xor (h ushr 29)) * P3
        return h xor (h ushr 32)
    }

    private fun round(acc: Long, v: Long) = (acc + v * P2).rotateLeft(31) * P1
    private fun merge(h: Long, v: Long) = (h xor round(0, v)) * P1 + P4

    companion object {
        private const val P1 = -7046029288634856825L
        private const val P2 = -4417276706812531889L
        private const val P3 = 1609587929392839161L
        private const val P4 = -8796714831421723037L
        private const val P5 = 2870177450012600261L

        fun of(f: File): Long = f.inputStream().use { of(it) }
        fun of(s: InputStream): Long {
            val h = XxHash64(); val b = ioBuffer()
            while (true) { val n = s.read(b); if (n < 0) return h.digest(); h.update(b, 0, n) }
        }
        fun of(b: ByteArray): Long = XxHash64().apply { update(b, 0, b.size) }.digest()

        fun parse(base64: String): Long = le64(java.util.Base64.getDecoder().decode(base64), 0)
        fun text(h: Long): String = java.util.Base64.getEncoder().encodeToString(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(h).array())
    }
}

internal fun le32(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or ((b[p + 2].toInt() and 0xFF) shl 16) or (b[p + 3].toInt() shl 24)
internal fun le64(b: ByteArray, p: Int) = (le32(b, p).toLong() and 0xFFFFFFFFL) or (le32(b, p + 4).toLong() shl 32)

/** Reads JSON a token at a time: a big list's file is hundreds of MB, far too much to hold as a tree. */
internal class JsonPull(private val r: Reader) {
    private val buf = CharArray(1 shl 16)
    private var pos = 0
    private var len = 0

    private fun peek(): Char {
        if (pos == len) { len = r.read(buf); pos = 0; if (len <= 0) { len = 0; throw EOFException("The list's file ends too early") } }
        return buf[pos]
    }
    private fun next(): Char = peek().also { pos++ }
    private fun token(): Char { while (true) { val c = peek(); if (c > ' ' && c != '\uFEFF') return c; pos++ } }
    private fun expect(c: Char) { val got = token(); if (got != c) throw IOException("Expected $c in the list's file, got $got"); pos++ }

    /** Calls [field] for each key of an object; it must read or [skip] the value. Null objects have no fields. */
    fun obj(field: (String) -> Unit) {
        if (token() == 'n') { skip(); return }
        expect('{')
        if (token() == '}') { pos++; return }
        while (true) { val k = str()!!; expect(':'); field(k); if (token() == ',') { pos++; continue }; expect('}'); return }
    }

    fun arr(item: () -> Unit) {
        if (token() == 'n') { skip(); return }
        expect('[')
        if (token() == ']') { pos++; return }
        while (true) { item(); if (token() == ',') { pos++; continue }; expect(']'); return }
    }

    /** A string, or a number or boolean as text; null for null. */
    fun str(): String? {
        if (token() != '"') return scalar().takeIf { it != "null" }
        pos++
        val sb = StringBuilder()
        while (true) {
            when (val c = next()) {
                '"' -> return sb.toString()
                '\\' -> when (val e = next()) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                    'u' -> sb.append(String(CharArray(4) { next() }).toInt(16).toChar())
                    else -> sb.append(e)
                }
                else -> sb.append(c)
            }
        }
    }

    private fun scalar(): String {
        val sb = StringBuilder()
        while (true) { val c = try { peek() } catch (e: EOFException) { break }; if (c == ',' || c == '}' || c == ']' || c <= ' ') break; sb.append(c); pos++ }
        return sb.toString()
    }

    /** Any value: Map, List, String (also numbers and booleans) or null. For small objects. */
    fun value(): Any? = when (token()) {
        '{' -> HashMap<String, Any?>().also { m -> obj { k -> m[k] = value() } }
        '[' -> ArrayList<Any?>().also { l -> arr { l.add(value()) } }
        else -> str()
    }
    fun skip() { when (token()) { '{' -> obj { skip() }; '[' -> arr { skip() }; '"' -> str(); else -> scalar() } }
}

/** Octodiff deltas: a new file as pieces copied from the old one plus new bytes. */
internal object OctoDelta {
    fun apply(basis: File, delta: InputStream, out: File) {
        val d = delta.buffered(1 shl 16)
        fun full(n: Int) = ByteArray(n).also { b -> var o = 0; while (o < n) { val r = d.read(b, o, n - o); if (r < 0) throw EOFException("Patch ends too early"); o += r } }
        if (String(full(9), Charsets.US_ASCII) != "OCTODELTA" || d.read() != 1) throw IOException("Not a patch this app can read")
        val algorithm = String(full(d.read()), Charsets.US_ASCII)
        val expected = full(le32(full(4), 0))
        if (String(full(3), Charsets.US_ASCII) != ">>>") throw IOException("Damaged patch")
        val sha = if (algorithm == "SHA1") MessageDigest.getInstance("SHA-1") else null
        val buf = ioBuffer()
        RandomAccessFile(basis, "r").use { src ->
            out.outputStream().use { o ->
                while (true) {
                    when (val cmd = d.read()) {
                        -1 -> break
                        0x60 -> {
                            src.seek(le64(full(8), 0))
                            var left = le64(full(8), 0)
                            while (left > 0) {
                                val n = src.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                                if (n < 0) break   // as Octodiff does: the check below decides
                                o.write(buf, 0, n); sha?.update(buf, 0, n); left -= n
                            }
                        }
                        0x80 -> {
                            var left = le64(full(8), 0)
                            while (left > 0) {
                                val n = d.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                                if (n < 0) throw EOFException("Patch ends too early")
                                o.write(buf, 0, n); sha?.update(buf, 0, n); left -= n
                            }
                        }
                        else -> throw IOException("Damaged patch (command $cmd)")
                    }
                }
            }
        }
        if (sha != null && !sha.digest().contentEquals(expected)) throw IOException("The patched file isn't right")
    }
}

/** LZ4 frames, as Skyrim SE's archives use them: 64 KB blocks that may refer back to the block before. */
internal object Lz4Frame {
    fun decodeFrame(b: ByteArray, start: Int, end: Int, size: Int): ByteArray {
        var p = start
        if (le32(b, p) != 0x184D2204) throw IOException("Not an LZ4 frame")
        val flags = b[p + 4].toInt()
        p += 6 + (if (flags and 8 != 0) 8 else 0) + (if (flags and 1 != 0) 4 else 0) + 1
        val out = ByteArray(size)
        var o = 0
        while (o < size && p + 4 <= end) {
            val raw = le32(b, p); p += 4
            val n = raw and 0x7FFFFFFF
            if (n == 0) break
            if (n > end - p) throw IOException("Damaged LZ4 data")
            if (raw < 0) { System.arraycopy(b, p, out, o, n); o += n } else o = block(b, p, p + n, out, o)
            p += n + (if (flags and 16 != 0) 4 else 0)
        }
        if (o != size) throw IOException("Damaged LZ4 data")
        return out
    }

    private fun block(b: ByteArray, start: Int, end: Int, out: ByteArray, at: Int): Int {
        var p = start
        var o = at
        while (true) {
            val t = b[p++].toInt() and 0xFF
            var lit = t ushr 4
            if (lit == 15) { while (true) { val x = b[p++].toInt() and 0xFF; lit += x; if (x != 255) break } }
            System.arraycopy(b, p, out, o, lit); p += lit; o += lit
            if (p >= end) return o
            val back = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8); p += 2
            var m = t and 15
            if (m == 15) { while (true) { val x = b[p++].toInt() and 0xFF; m += x; if (x != 255) break } }
            m += 4
            if (back == 0 || back > o) throw IOException("Damaged LZ4 data")
            if (back >= m) { System.arraycopy(out, o - back, out, o, m); o += m } else repeat(m) { out[o] = out[o - back]; o++ }
        }
    }

    private const val BLOCK = 1 shl 16

    /** Writes [b] as one frame. Searching [depth] earlier places per byte trades time for size. */
    fun encodeFrame(b: ByteArray, out: OutputStream, depth: Int) {
        val le = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        fun int(v: Int) { le.clear(); le.putInt(v); out.write(le.array()) }
        int(0x184D2204)
        val desc = byteArrayOf(0x40, 0x40)   // version 1, blocks refer back, 64 KB
        out.write(desc); out.write((xx32(desc) ushr 8) and 0xFF)
        val head = IntArray(1 shl 15) { -1 }
        val prev = IntArray(BLOCK)
        val tmp = ByteArray(BLOCK + BLOCK / 200 + 32)
        var p = 0
        while (p < b.size) {
            val end = minOf(p + BLOCK, b.size)
            val n = encodeBlock(b, p, end, tmp, head, prev, depth)
            if (n >= end - p) { int((end - p) or Int.MIN_VALUE); out.write(b, p, end - p) } else { int(n); out.write(tmp, 0, n) }
            p = end
        }
        int(0)
    }

    private fun encodeBlock(b: ByteArray, start: Int, end: Int, out: ByteArray, head: IntArray, prev: IntArray, depth: Int): Int {
        var o = 0
        var anchor = start
        var p = start
        val lastStart = end - 12
        val matchEnd = end - 5
        fun hash(i: Int) = (le32(b, i) * -1640531535) ushr 17
        fun insert(i: Int) { if (i + 4 <= b.size) { val h = hash(i); prev[i and (BLOCK - 1)] = head[h]; head[h] = i } }
        fun length(v: Int) { var x = v; while (x >= 255) { out[o++] = -1; x -= 255 }; out[o++] = x.toByte() }
        fun literals(to: Int, match: Int): Int {
            val lit = to - anchor
            val at = o++
            if (lit >= 15) length(lit - 15)
            System.arraycopy(b, anchor, out, o, lit); o += lit
            out[at] = ((minOf(lit, 15) shl 4) or minOf(match, 15)).toByte()
            return at
        }
        while (p <= lastStart) {
            var best = 3
            var from = -1
            var c = head[hash(p)]
            var tries = depth
            while (c >= 0 && p - c < BLOCK && tries-- > 0) {
                if (p + best < matchEnd && b[c + best] == b[p + best] && le32(b, c) == le32(b, p)) {
                    var m = 4
                    while (p + m < matchEnd && b[c + m] == b[p + m]) m++
                    if (m > best) { best = m; from = c }
                }
                val older = prev[c and (BLOCK - 1)]
                if (older >= c) break
                c = older
            }
            if (from < 0) { insert(p++); continue }
            if (o + (p - anchor) + 32 + best / 255 > out.size) return Int.MAX_VALUE   // won't shrink
            literals(p, best - 4)
            out[o++] = (p - from).toByte(); out[o++] = ((p - from) ushr 8).toByte()
            if (best - 4 >= 15) length(best - 4 - 15)
            repeat(best) { insert(p++) }
            anchor = p
        }
        while (p < end) insert(p++)
        if (o + (end - anchor) + 32 > out.size) return Int.MAX_VALUE
        literals(end, 0)
        return o
    }

    /** xxHash32 of fewer than 16 bytes, seed 0: the frame header's check byte. */
    private fun xx32(b: ByteArray): Int {
        var h = 374761393 + b.size
        for (x in b) h = (h + (x.toInt() and 0xFF) * 374761393).rotateLeft(11) * -1640531535
        h = (h xor (h ushr 15)) * -2048144777
        h = (h xor (h ushr 13)) * -1028477379
        return h xor (h ushr 16)
    }
}

/** Bethesda archives: Skyrim SE's (version 105), and the older 103 and 104 for mods that pack those. */
internal object BsaArchive {
    private val TEXT = charset("windows-1252")
    class Entry(val path: String, val offset: Long, val rawSize: Int, val compressed: Boolean)
    class Index(val version: Int, val flags: Int, val fileFlags: Int, val files: List<Entry>)

    fun isBsa(f: File) = f.length() > 36 && f.inputStream().use { s -> ByteArray(4).let { s.read(it) == 4 && le32(it, 0) == 0x00415342 } }

    fun read(f: RandomAccessFile): Index {
        val h = ByteArray(36); f.seek(0); f.readFully(h)
        val version = le32(h, 4)
        if (le32(h, 0) != 0x00415342 || version !in 103..105) throw IOException("Unsupported BSA archive")
        val flags = le32(h, 12)
        val folders = le32(h, 16)
        val files = le32(h, 20)
        val recordSize = if (version == 105) 24 else 16
        val records = ByteArray(recordSize * folders); f.seek(le32(h, 8).toLong() and 0xFFFFFFFFL); f.readFully(records)
        val block = ByteArray(files * 16 + (if (flags and 1 != 0) le32(h, 24) + folders else 0)); f.readFully(block)
        val names = ByteArray(le32(h, 28)); f.readFully(names)
        val out = ArrayList<Entry>(files)
        var p = 0
        var n = 0
        for (i in 0 until folders) {
            var folder = ""
            if (flags and 1 != 0) { val len = block[p].toInt() and 0xFF; folder = String(block, p + 1, maxOf(len - 1, 0), TEXT); p += 1 + len }
            repeat(le32(records, i * recordSize + 8)) {
                var e = n; while (names[e] != 0.toByte()) e++
                val name = String(names, n, e - n, TEXT); n = e + 1
                val size = le32(block, p + 8)
                out += Entry(if (folder.isEmpty()) name else "$folder\\$name", le32(block, p + 12).toLong() and 0xFFFFFFFFL, size and 0x3FFFFFFF,
                    (flags and 4 != 0) != (size and 0x40000000 != 0))
                p += 16
            }
        }
        return Index(version, flags, le32(h, 32), out)
    }

    fun extract(f: RandomAccessFile, index: Index, e: Entry): ByteArray {
        val raw = ByteArray(e.rawSize); f.seek(e.offset); f.readFully(raw)
        var p = if (index.flags and 0x100 != 0 && index.version != 103) 1 + (raw[0].toInt() and 0xFF) else 0
        if (!e.compressed) return if (p == 0) raw else raw.copyOfRange(p, raw.size)
        val size = le32(raw, p); p += 4
        if (size == 0) return ByteArray(0)
        if (index.version == 105) return Lz4Frame.decodeFrame(raw, p, raw.size, size)
        val out = ByteArray(size)
        Inflater().run { setInput(raw, p, raw.size - p); var o = 0; while (o < size) { val n = inflate(out, o, size - o); if (n == 0) throw IOException("Damaged BSA archive"); o += n }; end() }
        return out
    }

    class Input(val path: String, val flip: Boolean, val file: File)

    /** Writes an archive. Throws if it goes past the 2 GB Skyrim can read. */
    fun write(to: File, version: Int, flags: Int, fileFlags: Int, inputs: List<Input>, depth: Int = 32) {
        if (version !in 103..105) throw IOException("Can't make BSA archives of version $version")
        class F(val input: Input, val name: String) { val hash = hash(name); var at = 0L }
        val folders = inputs.map { it to it.path.replace('/', '\\') }.groupBy({ it.second.substringBeforeLast('\\', "") }, { F(it.first, it.second.substringAfterLast('\\')) })
            .map { (name, files) -> Triple(name, hash(name, ""), files.sortedBy { it.hash.toULong() }) }.sortedBy { it.second.toULong() }
        fun folderBytes(name: String) = name.toByteArray(TEXT).let { byteArrayOf((it.size + 1).toByte()) + it + 0 }
        val names = folders.flatMap { it.third }.map { it.name.toByteArray(TEXT) + 0 }
        val nameLength = names.sumOf { it.size }
        val hasFolderNames = flags and 1 != 0
        val recordSize = if (version == 105) 24 else 16
        RandomAccessFile(to, "rw").use { out ->
            out.setLength(0)
            val head = ByteBuffer.allocate(36 + recordSize * folders.size + folders.sumOf { (if (hasFolderNames) folderBytes(it.first).size else 0) + 16 * it.third.size } + nameLength).order(ByteOrder.LITTLE_ENDIAN)
            head.putInt(0x00415342).putInt(version).putInt(36).putInt(flags).putInt(folders.size).putInt(inputs.size)
                .putInt(folders.sumOf { folderBytes(it.first).size - 1 }).putInt(nameLength).putInt(fileFlags)
            var at = 36 + recordSize * folders.size + nameLength   // Bethesda's offsets count the name block that comes later
            for ((name, hash, files) in folders) {
                head.putLong(hash).putInt(files.size)
                if (version == 105) head.putInt(0).putLong(at.toLong()) else head.putInt(at)
                at += (if (hasFolderNames) folderBytes(name).size else 0) + 16 * files.size
            }
            for ((name, _, files) in folders) {
                if (hasFolderNames) head.put(folderBytes(name))
                for (f in files) { head.putLong(f.hash); f.at = head.position().toLong(); head.putLong(0) }
            }
            names.forEach { head.put(it) }
            out.write(head.array())
            val record = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            for ((_, _, files) in folders) for (f in files) {
                val start = out.filePointer
                val buffered = object : java.io.BufferedOutputStream(object : OutputStream() {
                    override fun write(b: Int) = out.write(b)
                    override fun write(b: ByteArray, o: Int, l: Int) = out.write(b, o, l)
                }, 1 shl 18) {}
                if (flags and 0x100 != 0 && version != 103) f.input.path.replace('/', '\\').toByteArray(Charsets.US_ASCII).let { buffered.write(it.size); buffered.write(it) }
                if ((flags and 4 != 0) != f.input.flip) {
                    val data = f.input.file.readBytes()
                    buffered.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array())
                    if (version == 105) Lz4Frame.encodeFrame(data, buffered, depth)
                    else Deflater(6).let { z -> java.util.zip.DeflaterOutputStream(buffered, z).apply { write(data); finish() }; z.end() }
                } else f.input.file.inputStream().use { s -> val b = ioBuffer(); while (true) { val n = s.read(b); if (n < 0) break; buffered.write(b, 0, n) } }
                buffered.flush()
                val end = out.filePointer
                if (end > Int.MAX_VALUE) throw TooBig()
                record.clear()
                record.putInt((end - start).toInt() or (if (f.input.flip) 0x40000000 else 0)).putInt(start.toInt())
                out.seek(f.at); out.write(record.array()); out.seek(end)
            }
        }
    }
    class TooBig : IOException("The archive would be larger than the 2 GB Skyrim can read")

    internal fun hash(file: String): Long { val dot = file.lastIndexOf('.'); return if (dot < 0) hash(file, "") else hash(file.substring(0, dot), file.substring(dot).takeIf { it.length > 1 }.orEmpty()) }
    internal fun hash(nameIn: String, extIn: String): Long {
        val name = nameIn.lowercase(java.util.Locale.ROOT)
        val ext = extIn.lowercase(java.util.Locale.ROOT)
        if (name.isEmpty()) return 0
        fun c(i: Int) = name[i].code and 0xFF
        var h1 = c(name.length - 1) or ((if (name.length < 3) 0 else c(name.length - 2)) shl 8) or ((name.length and 0xFF) shl 16) or (c(0) shl 24)
        h1 = h1 or when (ext) { ".kf" -> 0x80; ".nif" -> 0x8000; ".dds" -> 0x8080; ".wav" -> Int.MIN_VALUE; else -> 0 }
        var h2 = 0
        for (i in 1 until name.length - 2) h2 = h2 * 0x1003F + c(i)
        var h3 = 0
        for (ch in ext) h3 = h3 * 0x1003F + (ch.code and 0xFF)
        return ((h2 + h3).toLong() shl 32) + (h1.toLong() and 0xFFFFFFFFL)
    }
}

/**
 * Wabbajack re-encodes some textures to a smaller size with Microsoft's texconv, a Windows program. A DDS file already
 * holds its smaller sizes, so here the larger ones are dropped instead: nothing is re-encoded, the picture is the
 * mod's own, and it is quick. The compression format stays the mod's, so a few textures end up larger than in Wabbajack.
 */
internal object Dds {
    /** The largest size for the player's choice in TEXTURE SIZE ("Full", "4K", "2K", "1K"); 0: no limit. */
    fun limit(choice: String): Int = when (choice) { "4K" -> 4096; "2K" -> 2048; "1K" -> 1024; else -> 0 }

    /**
     * Shrinks [file] in place until neither side is over [max], by dropping its largest sizes, the same way as [fit].
     * A texture that has no smaller sizes stored, or isn't a DDS this understands, stays as it is. Returns true if it shrank.
     */
    fun cap(file: File, max: Int): Boolean {
        if (max <= 0) return false
        val head = ByteArray(32)
        val got = file.inputStream().use { s -> var n = 0; while (n < 32) { val r = s.read(head, n, 32 - n); if (r < 0) break; n += r }; n }
        if (got < 32 || le32(head, 0) != 0x20534444) return false
        val h = le32(head, 12); val w = le32(head, 16); val have = maxOf(1, le32(head, 28))
        if (w <= 0 || h <= 0) return false
        var drop = 0
        while (drop < have - 1 && maxOf(w shr drop, h shr drop) > max) drop++
        if (drop == 0) return false
        val tmp = File(file.path + ".small")
        try {
            fit(file, tmp, maxOf(1, w shr drop), maxOf(1, h shr drop), 0)
            if (tmp.length() >= file.length()) { tmp.delete(); return false }
            if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw IOException("${file.name} couldn't be replaced") }
        } finally { tmp.delete() }
        return true
    }

    fun fit(from: File, to: File, width: Int, height: Int, mips: Int) {
        val head = ByteArray(148)
        val got = from.inputStream().use { s -> var n = 0; while (n < 148) { val r = s.read(head, n, 148 - n); if (r < 0) break; n += r }; n }
        val plan = if (got >= 128 && le32(head, 0) == 0x20534444) plan(head, got, from.length(), width, height, mips) else null
        if (plan == null) { from.copyTo(to, overwrite = true); return }
        RandomAccessFile(from, "r").use { src ->
            to.outputStream().use { out ->
                out.write(head, 0, plan.header)
                val b = ioBuffer()
                for (face in 0 until plan.faces) {
                    src.seek(plan.header + face * plan.faceSize + plan.skip)
                    var left = plan.keep
                    while (left > 0) { val n = src.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n < 0) throw EOFException(); out.write(b, 0, n); left -= n }
                }
            }
        }
    }

    private class Plan(val header: Int, val faces: Int, val faceSize: Long, val skip: Long, val keep: Long)

    /** What to copy, with [head] changed to match; null to keep the file as it is. */
    private fun plan(head: ByteArray, got: Int, length: Long, width: Int, height: Int, mips: Int): Plan? {
        val h = le32(head, 12); val w = le32(head, 16)
        val have = maxOf(1, le32(head, 28))
        val caps2 = le32(head, 112)
        if (caps2 and 0x200000 != 0) return null   // volume texture
        val four = if (le32(head, 80) and 4 != 0) String(head, 84, 4, Charsets.US_ASCII) else ""
        val dx10 = four == "DX10"
        if (dx10 && got < 148) return null
        val header = if (dx10) 148 else 128
        var faces = if (caps2 and 0x200 != 0) Integer.bitCount(caps2 and 0xFC00) else 1
        val format = if (dx10) le32(head, 128) else 0
        if (dx10) faces = maxOf(1, le32(head, 140)) * (if (le32(head, 136) and 4 != 0) 6 else 1)
        val block = when { four in setOf("DXT1", "ATI1", "BC4U", "BC4S") || format in 70..72 || format in 79..81 -> 8
            four in setOf("DXT2", "DXT3", "DXT4", "DXT5", "ATI2", "BC5U", "BC5S") || format in 73..78 || format in 82..84 || format in 94..99 -> 16
            else -> 0 }
        val bits = if (dx10) when (format) { 2 -> 128; 10, 11, 13 -> 64; 24, 28, 29, 41, 87, 88, 91, 93 -> 32; 49, 54, 56, 85, 86, 115 -> 16; 61, 65 -> 8; else -> 0 } else if (four.isEmpty()) le32(head, 88) else 0
        if (block == 0 && (bits == 0 || bits % 8 != 0)) return null
        fun size(m: Int): Long { val mw = maxOf(1, w shr m).toLong(); val mh = maxOf(1, h shr m).toLong()
            return if (block > 0) ((mw + 3) / 4) * ((mh + 3) / 4) * block else mw * mh * (bits / 8) }
        val faceSize = (0 until have).sumOf(::size)
        if (w <= 0 || h <= 0 || header + faceSize * faces > length) return null
        val drop = (0 until have).last { it == 0 || (w shr it) >= width && (h shr it) >= height }
        val keep = minOf(have - drop, if (mips > 0) mips else Int.MAX_VALUE)
        if (drop == 0 && keep == have) return null
        ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).run {
            putInt(12, maxOf(1, h shr drop)); putInt(16, maxOf(1, w shr drop)); putInt(28, keep)
            if (le32(head, 8) and 0x80000 != 0) putInt(20, size(drop).toInt()) else if (le32(head, 8) and 8 != 0) putInt(20, maxOf(1, w shr drop) * bits / 8)
        }
        return Plan(header, faces, faceSize, (0 until drop).sumOf(::size), (drop until drop + keep).sumOf(::size))
    }
}
