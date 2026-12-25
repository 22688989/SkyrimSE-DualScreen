package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * SKSE plugins built for old Skyrim (SKSEPlugin_Query, no SKSEPlugin_Version) are found before they cause trouble, and an
 * old EngineFixes.dll keeps Engine Fixes' preloader out so Skyrim still starts (issue #15).
 */
class SksePluginsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val assets = File("src/main/assets/skyrimayn/skse")
    private val ours = File(assets, "Data/SKSE/Plugins/SkyrimAYN.dll")   // a 1.7.104 SKSE plugin
    private val proxy = File(assets, "dinput8.dll")                     // a 64-bit DLL with no SKSE exports

    @Test fun readsExports() {
        assertTrue("SKSEPlugin_Version" in SksePlugins.exports(ours)!!)
        assertTrue("DirectInput8Create" in SksePlugins.exports(proxy)!!)
        assertFalse(SksePlugins.isOldBuild(ours))
        assertTrue(SksePlugins.isOldBuild(oldSe()))
    }

    /** A helper DLL a mod ships next to its plugin (Crash Logger's msdia140.dll): not an SKSE plugin, never "old". */
    @Test fun helperDll_isNotAnOldPlugin() {
        val g = game(engineFixes = null)
        proxy.copyTo(File(g, "Data/SKSE/Plugins/msdia140.dll"))
        assertFalse(SksePlugins.isOldBuild(proxy))
        assertEquals(emptyList<String>(), SksePlugins.oldBuilds(g))
    }

    /** A plugin that exports SKSEPlugin_Version as well as the old entry points is current, even if its data is unreadable. */
    @Test fun onlyDllsWithoutAnySkseEntryPoint_areHelpers() {
        assertTrue(SksePlugins.isHelper(SksePlugins.Info(setOf("DllGetClassObject", "DllCanUnloadNow"), null)))
        assertTrue(SksePlugins.isHelper(SksePlugins.Info(emptySet(), null)))
        assertFalse(SksePlugins.isHelper(SksePlugins.Info(setOf("SKSEPlugin_Load"), null)))
        assertFalse(SksePlugins.isHelper(SksePlugins.Info(setOf("SKSEPlugin_Query", "SKSEPlugin_Load"), null)))
        assertFalse(SksePlugins.isHelper(SksePlugins.Info(setOf("SKSEPlugin_Version"), null)))
    }

    @Test fun pluginWithVersionExport_isNotOld_evenWithoutReadableData() {
        val both = setOf("SKSEPlugin_Version", "SKSEPlugin_Query", "SKSEPlugin_Load")
        assertFalse(SksePlugins.isOldBuild(SksePlugins.Info(both, null), "Both.dll"))
        assertTrue(SksePlugins.isOldBuild(SksePlugins.Info(both - "SKSEPlugin_Version", null), "Old.dll"))
    }

    /** Our plugin rewritten to look like a Skyrim 1.5.97 build: SKSEPlugin_Query instead of SKSEPlugin_Version. */
    private fun oldSe(): File {
        val b = ours.readBytes()
        val from = "SKSEPlugin_Version".toByteArray()
        val at = (0..b.size - from.size).first { i -> from.indices.all { b[i + it] == from[it] } }
        "SKSEPlugin_Query\u0000\u0000".toByteArray().copyInto(b, at)
        return tmp.newFile("OldSe.dll").apply { writeBytes(b) }
    }

    /** Our plugin rewritten to look like SSE Engine Fixes 7.0.20 (AE): listed for 1.6.1170, no 1.7.99+ Address Library flag. */
    private fun engineFixes(compatible: Int, independenceEx: Int): File {
        val b = ours.readBytes()
        val name = "SkyrimAYN\u0000".toByteArray()
        val at = (8 until b.size - 1100).first { i ->
            b[i - 8] == 1.toByte() && b[i - 7] == 0.toByte() && b[i - 6] == 0.toByte() && b[i - 5] == 0.toByte() &&
                name.indices.all { b[i + it] == name[it] }
        }
        "EngineFixes\u0000".toByteArray().copyInto(b, at)
        val flags = at + 256 + 256 + 252
        fun put(off: Int, v: Int) { for (k in 0..3) b[off + k] = (v ushr (8 * k)).toByte() }
        put(flags, independenceEx)
        put(flags + 4, 0x5)            // address library (post-AE) + 1.6.629+ structures
        put(flags + 8, compatible); put(flags + 12, 0)
        return tmp.newFile("EngineFixes-${Integer.toHexString(compatible)}-$independenceEx.dll").apply { writeBytes(b) }
    }

    @Test fun engineFixesFor1_6_1170_isOld_butItsSuccessorIsNot() {
        val v1_6_1170 = (1 shl 24) or (6 shl 16) or (1170 shl 4)
        val v1_7_99 = (1 shl 24) or (7 shl 16) or (99 shl 4)   // what the real 7.0.21 beta lists
        val old = engineFixes(v1_6_1170, independenceEx = 0)
        assertEquals("EngineFixes", SksePlugins.read(old)!!.version!!.name)
        assertTrue(SksePlugins.isOldBuild(old.copyTo(File(tmp.newFolder(), "EngineFixes.dll"))))
        assertFalse(SksePlugins.isOldBuild(engineFixes(v1_6_1170, independenceEx = 2).copyTo(File(tmp.newFolder(), "EngineFixes.dll"))))
        assertFalse(SksePlugins.isOldBuild(engineFixes(v1_7_99, independenceEx = 0).copyTo(File(tmp.newFolder(), "EngineFixes.dll"))))
    }

    @Test fun notADll_isNotJudged() {
        val f = tmp.newFile("Broken.dll").apply { writeText("not a dll") }
        assertEquals(null, SksePlugins.exports(f))
        assertFalse(SksePlugins.isOldBuild(f))
    }

    private fun game(engineFixes: File?): File {
        val g = tmp.newFolder("game")
        val plugins = File(g, "Data/SKSE/Plugins").apply { mkdirs() }
        ours.copyTo(File(plugins, "SkyrimAYN.dll"))
        engineFixes?.copyTo(File(plugins, "EngineFixes.dll"))
        File(g, "d3dx9_42.dll").writeText("preloader")
        return g
    }

    @Test fun oldEngineFixes_preloaderKeptOut_andExplained() {
        val g = game(engineFixes = oldSe())
        assertEquals(listOf("EngineFixes.dll"), SksePlugins.oldBuilds(g))
        val o = SkyrimEngine.dllOverrides("d3dx9_42=n,b", g).split(';')
        assertTrue("d3dx9_42=b" in o)
        assertFalse("d3dx9_42=n,b" in o)
        assertTrue(SksePlugins.problem(SksePlugins.oldBuilds(g))!!.contains("switched off"))
    }

    /** 7.0.20's AE build crashes when SKSE loads it, preloader or not: it's hidden for the launch and put back after. */
    @Test fun oldPlugins_hiddenForLaunch_thenRestored() {
        val g = game(engineFixes = oldSe())
        val dll = File(g, "Data/SKSE/Plugins/EngineFixes.dll")
        SksePlugins.switchOff(g, SksePlugins.oldBuilds(g))
        assertFalse(dll.exists())
        assertTrue(SksePlugins.engineFixesOld(g))                       // so the preloader stays out too
        assertTrue("d3dx9_42=b" in SkyrimEngine.dllOverrides("", g).split(';'))
        assertEquals(emptyList<String>(), SksePlugins.oldBuilds(g))
        SksePlugins.restore(g)
        assertTrue(dll.isFile)
        assertEquals(listOf("EngineFixes.dll"), SksePlugins.oldBuilds(g))
        assertTrue(File(g, "Data/SKSE/Plugins/SkyrimAYN.dll").isFile)  // ours is never touched
    }

    @Test fun currentEngineFixes_preloaderLoads() {
        val g = game(engineFixes = ours)
        assertEquals(emptyList<String>(), SksePlugins.oldBuilds(g))
        assertTrue("d3dx9_42=n,b" in SkyrimEngine.dllOverrides("", g).split(';'))
        assertEquals(null, SksePlugins.problem(emptyList()))
    }
}
