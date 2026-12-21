package com.skyrimayn

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEXTURE SIZE: textures over the limit lose their largest sizes while a list installs. */
class MjTexturesTest {
    private val dir = Files.createTempDirectory("mjtex").toFile().apply { deleteOnExit() }

    /** A DXT1 texture of [side] x [side] with [mips] sizes stored; every byte of size n is n, so what's kept can be told apart. */
    private fun dxt1(name: String, side: Int, mips: Int): File {
        fun size(m: Int) = maxOf(1, ((side shr m) + 3) / 4).let { it * it * 8 }
        val head = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, 0x20534444); putInt(4, 124); putInt(8, 0x1 or 0x2 or 0x4 or 0x1000 or 0x20000 or 0x80000)
            putInt(12, side); putInt(16, side); putInt(20, size(0)); putInt(28, mips)
            putInt(76, 32); putInt(80, 4); put(84, 'D'.code.toByte()); put(85, 'X'.code.toByte()); put(86, 'T'.code.toByte()); put(87, '1'.code.toByte())
            putInt(108, 0x1000 or 0x400000 or 0x8)
        }.array()
        return File(dir, name).apply { outputStream().use { o -> o.write(head); for (m in 0 until mips) o.write(ByteArray(size(m)) { m.toByte() }) } }
    }
    private fun le32(b: ByteArray, at: Int) = ByteBuffer.wrap(b, at, 4).order(ByteOrder.LITTLE_ENDIAN).int

    @Test fun choices() {
        assertEquals(0, Dds.limit("Full"))
        assertEquals(4096, Dds.limit("4K"))
        assertEquals(2048, Dds.limit("2K"))
        assertEquals(1024, Dds.limit("1K"))
        assertEquals(0, Dds.limit(""))
    }

    @Test fun largestSizesAreDropped() {
        val f = dxt1("big.dds", 1024, 11)
        assertTrue(Dds.cap(f, 256))
        val b = f.readBytes()
        assertEquals(256, le32(b, 12)); assertEquals(256, le32(b, 16)); assertEquals(9, le32(b, 28))
        assertEquals(64 * 64 * 8, le32(b, 20))
        assertEquals(2.toByte(), b[128])                      // starts with what was the third size
        val kept = (2 until 11).sumOf { maxOf(1, ((1024 shr it) + 3) / 4).let { s -> s * s * 8 } }
        assertEquals(128L + kept, f.length())
        assertFalse(File(f.path + ".small").exists())
    }

    @Test fun smallTexturesStay() {
        val f = dxt1("small.dds", 256, 9)
        val before = f.readBytes()
        assertFalse(Dds.cap(f, 256))
        assertFalse(Dds.cap(f, 0))
        assertArrayEquals(before, f.readBytes())
    }

    @Test fun withoutSmallerSizesItStays() {
        val f = dxt1("one.dds", 1024, 1)
        val before = f.readBytes()
        assertFalse(Dds.cap(f, 256))
        assertArrayEquals(before, f.readBytes())
    }

    @Test fun notATexture() {
        val f = File(dir, "notes.dds").apply { writeText("not a texture at all, but long enough to have a header") }
        assertFalse(Dds.cap(f, 256))
        assertEquals("not a texture at all, but long enough to have a header", f.readText())
    }
}
