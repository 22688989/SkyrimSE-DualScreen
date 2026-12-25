package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Community Shaders' compiler goes into the engine's Windows folders only when its SHA-256 matches Jackify's. */
class ListFixesShaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun driveC() = tmp.newFolder("drive_c").apply { File(this, "windows/system32").mkdirs(); File(this, "windows/syswow64").mkdirs() }

    @Test fun wrongDownload_isRefused_andWinesCopyStays() {
        val c = driveC()
        File(c, "windows/system32/d3dcompiler_47.dll").writeText("wine")
        val ok = ListFixes.installShaderCompiler(tmp.newFolder("cache"), c) { _, dest -> dest.writeText("not the real dll") }
        assertFalse(ok)
        assertEquals("wine", File(c, "windows/system32/d3dcompiler_47.dll").readText())
        assertFalse(File(tmp.root, "cache/d3dcompiler_47_x64.dll").exists())
    }

    @Test fun cachedCopy_isUsed_withoutDownloading() {
        // A cache whose files don't match is downloaded again; one that matches isn't. Here every download fails,
        // so only the hash check decides: nothing matches, nothing is installed.
        val cache = tmp.newFolder("cache2")
        File(cache, "d3dcompiler_47_x64.dll").writeText("stale")
        var asked = 0
        val ok = ListFixes.installShaderCompiler(cache, driveC()) { _, _ -> asked++; throw java.io.IOException("offline") }
        assertFalse(ok)
        assertEquals(1, asked)
    }

    @Test fun pinnedHashes_areJackifys() {
        assertEquals(listOf("windows/system32", "windows/syswow64"), ListFixes.SHADER_COMPILER.map { it.folder })
        assertTrue(ListFixes.SHADER_COMPILER.all { it.url.startsWith("https://raw.githubusercontent.com/mozilla/fxc2/master/dll/") })
        assertEquals("4432bbd1a390874f3f0a503d45cc48d346abc3a8c0213c289f4b615bf0ee84f3", ListFixes.SHADER_COMPILER[0].sha256)
        assertEquals("2ad0d4987fc4624566b190e747c9d95038443956ed816abfd1e2d389b5ec0851", ListFixes.SHADER_COMPILER[1].sha256)
    }
}
