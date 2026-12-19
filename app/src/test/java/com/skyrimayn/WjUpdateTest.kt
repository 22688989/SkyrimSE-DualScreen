package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Updating, checking and repairing an installed list, on the small list of [WjInstallTest]. */
class WjUpdateTest : WjInstallTest() {
    /** Another .wabbajack file, with its list and Mod Organizer settings changed as text. */
    private fun changed(name: String, ini: (String) -> String = { it }, list: (String) -> String): File = File(downloads, name).also { out ->
        ZipFile(listFile).use { z -> ZipOutputStream(out.outputStream()).use { o -> for (e in z.entries()) {
            val b = z.getInputStream(e).readBytes()
            o.putNextEntry(ZipEntry(e.name)); o.write(when (e.name) { "modlist" -> list(b.toString(Charsets.UTF_8)).toByteArray(); "i1" -> ini(b.toString(Charsets.UTF_8)).toByteArray(); else -> b })
        } } }
    }
    private fun install(files: File, file: File, version: String): Pair<WjPlan, Set<String>> {
        val list = WjList(file)
        val plan = WjPlan(list, LinkedList.storeNamed(files, "Small"), LinkedList.keeps(files, "Small", version))
        val needed = list.archives.values.map { it.name }.toSet()
        val store = LinkedList.begin(files, "Small", version, update = true)
        plan.removeOld()
        installer(list, store, paths = plan.paths).run { plan.record() }
        LinkedList.finish(files, "Small")
        return plan to needed
    }

    @Test fun anUpdateOnlyTouchesWhatChanged() {
        val files = tmp.newFolder("files")
        val (first, needed) = install(files, listFile, "1")
        assertEquals(0, first.keptFiles); assertEquals(setOf("A.zip"), needed)
        val store = LinkedList.storeNamed(files, "Small")
        // The same list again needs no downloads at all.
        assertEquals(emptySet<String>(), install(files, listFile, "2").second)
        // What a mod or the player wrote is kept, and so are changed settings.
        File(store, "mods/First/MCM").mkdirs(); File(store, "mods/First/MCM/settings.ini").writeText("mine")
        File(store, "profiles/Deck/saves").mkdirs(); File(store, "profiles/Deck/saves/a.ess").writeText("save")
        val bsa = File(store, "mods/First/List.bsa").apply { setLastModified(1_000_000_000_000) }
        WjRecord.of(store).also { r -> val k = WjRecord.key("mods/First/List.bsa"); val o = r.rows.getValue(k); r.rows[k] = WjRecord.Row(o.asked, o.onDisk, o.size, bsa.lastModified()); r.save() }
        // New version: one file renamed, the rest the same.
        val next = changed("next.wabbajack") { it.replace("mods\\\\Second\\\\deep.txt", "mods\\\\Second\\\\deeper.txt") }
        assertEquals(setOf("A.zip"), install(files, next, "3").second)
        assertFalse(File(store, "mods/Second/deep.txt").exists()); assertEquals("deep", File(store, "mods/Second/deeper.txt").readText())
        assertEquals("not built again", 1_000_000_000_000, bsa.lastModified())
        assertEquals("mine", File(store, "mods/First/MCM/settings.ini").readText()); assertTrue(File(store, "profiles/Deck/saves/a.ess").isFile)
        assertTrue(LinkedList.stored(files).single() == store)
    }

    @Test fun findsAndRepairsDamage() {
        val files = tmp.newFolder("files"); install(files, listFile, "1")
        val store = LinkedList.storeNamed(files, "Small")
        val good = WjCheck.run(store)!!
        assertTrue(good.ok); assertTrue(good.checked >= 8)
        File(store, "mods/First/List.esp").let { f -> f.writeBytes(f.readBytes().also { it[10] = 99 }) }
        File(store, "mods/Second/Meshes/a2.nif").delete()
        val r = WjCheck.run(store)!!
        assertEquals(listOf("mods/First/List.esp"), r.bad); assertEquals(1, r.missing)
        val (plan, _) = install(files, listFile, "1")
        assertTrue(plan.keptFiles > 5)
        assertTrue(WjCheck.run(store)!!.ok)
        assertEquals("mesh", File(store, "mods/Second/Meshes/a2.nif").readText())
        assertNull(WjCheck.run(tmp.newFolder("another")))
    }

    @Test fun anUpdateThatStopsCarriesOn() {
        val files = tmp.newFolder("files"); install(files, listFile, "1")
        val next = changed("next.wabbajack") { it.replace("mods\\\\Second\\\\deep.txt", "mods\\\\Second\\\\deeper.txt").replace("mods\\\\First\\\\meshes", "mods\\\\First\\\\meshes2") }
        val list = WjList(next); val plan = WjPlan(list, LinkedList.storeNamed(files, "Small"), true)
        val store = LinkedList.begin(files, "Small", "2", update = true); plan.removeOld()
        try { installer(list, store, stopAfter = 4, paths = plan.paths).run { plan.record() }; org.junit.Assert.fail() } catch (e: WjInstaller.Stopped) {}
        assertEquals(emptyList<File>(), LinkedList.stored(files))
        install(files, next, "2")
        assertTrue(WjCheck.run(store)!!.ok)
        assertEquals("mesh", File(store, "mods/First/meshes2/a.nif").readText()); assertFalse(File(store, "mods/First/meshes").exists())
        // A third version over a half-done second one starts clean.
        LinkedList.begin(files, "Small", "3", update = true)
        assertFalse(LinkedList.keeps(files, "Small", "4"))
        assertEquals(emptyList<String>(), LinkedList.begin(files, "Small", "4", update = true).list()!!.toList())
    }

    /** Librum keeps its game one folder deeper than "Stock Game". */
    @Test fun aGameFolderInsideAFolder() {
        val f = changed("nested.wabbajack", { it.replace("\\\\Stock Game", "\\\\Game\\\\Skyrim") }) { it.replace("Stock Game\\\\", "Game\\\\Skyrim\\\\") }
        val l = WjList(f)
        assertEquals("Game/Skyrim", l.stock); assertEquals(listOf("Data/Own.bsa"), l.ownFiles.map { it.gamePath })
        val files = tmp.newFolder("files"); install(files, f, "1")
        val store = LinkedList.storeNamed(files, "Small")
        assertEquals(File(store, "Game/Skyrim"), LinkedList.stockGame(store))
        File(game, "Data/ccextra.esl").writeText("x")
        val r = LinkedList.build(files, LinkedList.Setup(store, "Deck"), game)
        assertTrue(File(r, "skse64_loader.exe").isFile); assertFalse(File(r, "Data/ccextra.esl").exists())
    }

    /** Some lists keep everything below "files". */
    @Test fun aListInsideAFolder() {
        val f = changed("inner.wabbajack", { it.replace("||--}\\\\Stock Game", "||--}\\\\files\\\\Stock Game") }) {
            it.replace("\"To\":\"", "\"To\":\"files\\\\").replace("files\\\\TEMP_BSA", "TEMP_BSA").replace("\"RelativePath\":\"", "\"RelativePath\":\"files\\\\") }
        val files = tmp.newFolder("files"); install(files, f, "1")
        val store = LinkedList.storeNamed(files, "Small")
        assertEquals(listOf("Deck"), LinkedList.profiles(store)); assertEquals(File(store, "Stock Game"), LinkedList.stockGame(store))
        assertFalse("files\\\\Stock" in File(store, "ModOrganizer.ini").readText())
        assertTrue(File(store, "mods/First/List.bsa").isFile); assertTrue(File(store, "mods/Second/merged.esp").isFile)
    }

    @Test fun readsWhatTheListSaysAboutItself() {
        val l = WjList(changed("about.wabbajack") { it.replace("\"GameType\"", "\"Author\":\"Me\",\"IsNSFW\":true,\"Readme\":\"https://r/\",\"GameType\"") })
        assertEquals("Me", l.author); assertTrue(l.adult); assertEquals("https://r/", l.readme); assertEquals("1.7.104.0", l.madeFor)
    }

    @Test fun modsThatDontWorkAreLeftOut() {
        val files = tmp.newFolder("files"); install(files, listFile, "1")
        val s = LinkedList.Setup(LinkedList.storeNamed(files, "Small"), "Deck")
        assertTrue(File(LinkedList.build(files, s, game), "Data/List.esp").isFile)
        LinkedList.switchOff(files, listOf("First"))
        assertFalse(LinkedList.isBuilt(files, s, game))
        assertFalse(File(LinkedList.build(files, s, game), "Data/List.esp").exists())
    }

    @Test fun modsThatAreOffCanBeInstalledToo() {
        val f = changed("off.wabbajack") { it.replace("mods\\\\Second\\\\deep.txt", "mods\\\\Off\\\\deep.txt") }
        assertFalse(WjList(f).files.any { it.to.endsWith("deep.txt") }); assertTrue(WjList(f, everything = true).files.any { it.to.endsWith("deep.txt") })
    }
}
