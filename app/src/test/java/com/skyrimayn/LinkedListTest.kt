package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** A Mod Organizer setup played in place through links. Needs symbolic links, so not on a stock Windows PC. */
class LinkedListTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var files: File
    private lateinit var game: File
    private lateinit var list: File

    private fun w(f: File, text: String) { f.parentFile!!.mkdirs(); f.writeText(text) }
    private fun link(f: File) = Files.isSymbolicLink(f.toPath())
    private fun setup(profile: String = "Deck") = LinkedList.Setup(list, profile)
    private fun snapshot(d: File) = d.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }

    @Before fun make() {
        files = tmp.newFolder("files"); game = File(tmp.root, "Skyrim Special Edition"); list = File(tmp.root, "Tuxborn")
        w(File(game, "SkyrimSE.exe"), "player exe"); w(File(game, "Data/Skyrim.esm"), "esm"); w(File(game, "Data/Interface/base.swf"), "base")
        w(File(game, "SkyrimAYN/state.bin"), "state")
        w(File(list, "ModOrganizer.ini"), "[General]\ngamePath=@ByteArray(Z:\\\\home\\\\me\\\\Tuxborn\\\\Stock Game)\nselected_profile=@ByteArray(Deck)\n")
        w(File(list, "Stock Game/SkyrimSE.exe"), "stock exe"); w(File(list, "Stock Game/skse64_loader.exe"), "skse")
        w(File(list, "Stock Game/Data/Skyrim.esm"), "esm"); w(File(list, "Stock Game/d3d11.dll"), "enb")
        w(File(list, "mods/Low/Meshes/a.nif"), "low"); w(File(list, "mods/Low/Interface/base.swf"), "modded")
        w(File(list, "mods/Low/meta.ini"), "x"); w(File(list, "mods/Low/Textures/only/t.dds"), "t")
        w(File(list, "mods/High/meshes/A.nif"), "high"); w(File(list, "mods/High/High.esp"), "p")
        w(File(list, "mods/High/Root/d3dx9_42.dll"), "preload"); w(File(list, "mods/High/Scripts/bad.pex.mohidden"), "h")
        w(File(list, "mods/High/Scripts/ok.pex"), "ok")
        w(File(list, "mods/Off/Off.esp"), "off")
        w(File(list, "profiles/Deck/modlist.txt"), "# by MO2\r\n+High\r\n-Off\r\n+Visuals_separator\r\n+Low\r\n*DLC: Dawnguard\r\n")
        w(File(list, "profiles/Deck/plugins.txt"), "*High.esp\r\n")
        w(File(list, "profiles/Desktop/modlist.txt"), "+Low\r\n")
        w(File(list, "overwrite/SKSE/Plugins/gen.ini"), "gen")
    }

    @Test fun readsProfilesAndStockGame() {
        val p = LinkedList.profiles(list)
        assertEquals(listOf("Deck", "Desktop"), p)
        assertEquals("Deck", LinkedList.selectedProfile(list, p))
        assertEquals("Stock Game", LinkedList.stockGame(list)!!.name)
    }

    @Test fun mergesInPriorityOrderWithoutTouchingSources() {
        val before = snapshot(game) + snapshot(list)
        val r = LinkedList.build(files, setup(), game)
        assertEquals(game.name, r.name)
        val meshes = File(r, "Data").listFiles()!!.filter { it.name.equals("meshes", true) }
        assertEquals(1, meshes.size)
        assertEquals(1, meshes[0].listFiles()!!.size)
        assertEquals("high", meshes[0].listFiles()!![0].readText())
        assertEquals("modded", File(r, "Data/Interface/base.swf").readText())
        assertEquals("player exe", File(r, "SkyrimSE.exe").readText())
        assertTrue(File(r, "skse64_loader.exe").isFile)
        assertEquals("preload", File(r, "d3dx9_42.dll").readText())
        assertEquals("gen", File(r, "Data/SKSE/Plugins/gen.ini").readText())
        assertEquals("state", File(r, "SkyrimAYN/state.bin").readText())
        listOf("d3d11.dll", "Data/Off.esp", "Data/meta.ini", "Data/Root", "Data/Scripts/bad.pex.mohidden").forEach { assertFalse(it, File(r, it).exists()) }
        assertTrue(File(r, "Data/Scripts/ok.pex").isFile)
        assertEquals(before, snapshot(game) + snapshot(list))
    }

    @Test fun findsTheFoldersForTheGameFolder() {
        fun f(vararg p: String) = LinkedList.gameFolders(p.asSequence(), "stock game")
        assertEquals(setOf("files requiring manual install"), f("files requiring manual install/skse64_loader.exe", "tools/xedit/x.exe"))
        assertEquals(setOf("game folder files/skyrim root"), f("game folder files/skyrim root/skse64_loader.exe", "game folder files/readme.txt"))
        assertEquals(setOf("copy me"), f("copy me/skse64_loader.exe", "stock game/skse64_loader.exe", "mods/skse/root/skse64_loader.exe", "downloads/skse64_loader.exe", "skse64_loader.exe"))
        assertEquals(setOf("game folder files"), f("game folder files/d3dx9_42.dll"))
        assertEquals(emptySet<String>(), f("mods/a/b.esp", "modorganizer.ini"))
    }
    @Test fun usesTheScriptExtenderWhereverTheListKeepsIt() {
        File(list, "Stock Game").deleteRecursively(); w(File(list, "mods/Low/SKSE/Plugins/x.dll"), "dll")
        assertTrue(LinkedList.lacksSkse(list, game))
        w(File(list, "Files Requiring Manual Install/SKSE64_Loader.exe"), "skse"); w(File(list, "Files Requiring Manual Install/Data/Scripts/a.pex"), "pex")
        assertFalse(LinkedList.lacksSkse(list, game))
        val r = LinkedList.build(files, setup(), game)
        assertEquals("pex", File(r, "Data/Scripts/a.pex").readText()); assertTrue(r.list()!!.any { it.equals("skse64_loader.exe", true) })
        File(list, "Files Requiring Manual Install").deleteRecursively(); w(File(list, "mods/High/Root/skse64_loader.exe"), "skse"); assertFalse(LinkedList.lacksSkse(list, game))
        File(list, "mods/High/Root/skse64_loader.exe").delete(); File(list, "mods/Low/SKSE").deleteRecursively(); assertFalse(LinkedList.lacksSkse(list, game))
    }
    @Test fun usesTheAppsScriptExtenderOnlyWithoutItsOwn() {
        val own = File(tmp.root, "mirror"); w(File(own, "skse64_loader.exe"), "app"); w(File(own, "Data/Scripts/Form.pex"), "app script"); w(File(own, "Data/Scripts/ok.pex"), "app ok")
        val skse = own.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(own).invariantSeparatorsPath }
        assertEquals("skse", File(LinkedList.build(files, setup(), game, skse), "skse64_loader.exe").readText())   // the list's
        File(list, "Stock Game/skse64_loader.exe").delete()
        assertFalse(File(LinkedList.build(files, setup(), game), "skse64_loader.exe").exists())
        assertFalse(LinkedList.isBuilt(files, setup(), game, skse))   // installed since: built again
        val r = LinkedList.build(files, setup(), game, skse)
        assertTrue(LinkedList.isBuilt(files, setup(), game, skse))
        assertEquals("app", File(r, "skse64_loader.exe").readText()); assertEquals("app script", File(r, "Data/Scripts/Form.pex").readText())
        assertEquals("ok", File(r, "Data/Scripts/ok.pex").readText()); assertEquals("high", File(r, "Data/Meshes").listFiles()!!.first { it.name.equals("a.nif", true) }.readText())   // the mods still win
        assertFalse(link(File(r, "Data/Scripts")))
        // One mod alone with scripts: its folder must not stand in for SKSE's.
        File(list, "mods/High/Scripts/bad.pex.mohidden").delete()
        val r2 = LinkedList.build(files, setup(), game, skse)
        assertEquals("app script", File(r2, "Data/Scripts/Form.pex").readText()); assertEquals("ok", File(r2, "Data/Scripts/ok.pex").readText())
    }
    @Test fun theEngineSeesTheGameAfterARebuild() {
        val m = LinkedList.INSTALLED
        val root = LinkedList.build(files, setup(), game)
        assertTrue(LinkedList.markInstalled(root)); assertTrue(File(root, m).exists()); assertFalse(File(game, m).exists())
        LinkedList.build(files, setup(), game)
        assertFalse(File(root, m).exists()); assertTrue(LinkedList.markInstalled(root)); assertTrue(File(root, m).exists())
        // Linked from the player's folder, then deleted there.
        w(File(game, m), ""); LinkedList.build(files, setup(), game); assertTrue(link(File(root, m)))
        File(game, m).delete(); assertFalse(File(root, m).exists())
        assertTrue(LinkedList.markInstalled(root)); assertTrue(File(root, m).exists()); assertFalse(link(File(root, m))); assertFalse(File(game, m).exists())
    }
    @Test fun wholeFoldersAreOneLinkButSkseIsReal() {
        val r = LinkedList.build(files, setup(), game)
        assertTrue(link(File(r, "Data/Textures")))
        assertFalse(link(File(r, "Data/Scripts")))   // a hidden file inside
        listOf("Data", "Data/SKSE", "Data/SKSE/Plugins").forEach { assertFalse(it, link(File(r, it))) }
    }

    @Test fun rebuildKeepsWhatTheGameWroteAndDropsRootLeftovers() {
        val r = LinkedList.build(files, setup(), game)
        w(File(r, "Data/SKSE/Plugins/settings.json"), "mine"); w(File(r, "Data/SKSE/Plugins/SkyrimAYN.dll"), "ours"); w(File(r, "steam_api64.dll"), "drm")
        LinkedList.build(files, setup(), game)
        assertEquals("mine", File(r, "Data/SKSE/Plugins/settings.json").readText())
        assertFalse(File(r, "Data/SKSE/Plugins/SkyrimAYN.dll").exists())
        assertFalse(File(r, "steam_api64.dll").exists())
        // And once more: the kept file is now a link to the kept copy.
        LinkedList.build(files, setup(), game)
        assertEquals("mine", File(r, "Data/SKSE/Plugins/settings.json").readText())
    }

    @Test fun rebuildIsAskedForWhenTheListOrProfileChanges() {
        assertFalse(LinkedList.isBuilt(files, setup(), game))
        LinkedList.build(files, setup(), game)
        assertTrue(LinkedList.isBuilt(files, setup(), game))
        assertFalse(LinkedList.isBuilt(files, setup("Desktop"), game))
        File(list, "profiles/Deck/modlist.txt").writeText("+Low\r\n")
        assertFalse(LinkedList.isBuilt(files, setup(), game))
    }

    @Test fun aMissingModIsReportedAndAllMissingStops() {
        File(list, "mods/Low").deleteRecursively()
        LinkedList.build(files, setup(), game)
        assertEquals(listOf("Low"), LinkedList.lastMissing)
        File(list, "mods/High").deleteRecursively()
        try { LinkedList.build(files, setup(), game); fail() } catch (e: IOException) { assertTrue(e.message!!.startsWith("None of the list's mods")) }
    }

    private fun bring(move: Boolean) = LinkedList.bringIn(files, list, game, move)

    @Test fun copyLeavesTheSourceAndPlaysTheSame() {
        val before = snapshot(list)
        val direct = LinkedList.build(files, setup(), game).let { r -> r.walkTopDown().filter { it.isFile }.associate { it.relativeTo(r).path.lowercase() to it.readText() } }
        val store = bring(move = false)
        assertEquals(before, snapshot(list))
        assertEquals(listOf(store), LinkedList.stored(files))
        val r = LinkedList.build(files, LinkedList.Setup(store, "Deck"), game)
        assertEquals(direct, r.walkTopDown().filter { it.isFile }.associate { it.relativeTo(r).path.lowercase() to it.readText() })
        assertFalse(File(store, "mods/Off").exists())
    }

    @Test fun movedListPlaysWithoutTheSourceAndCanChangeProfile() {
        val store = bring(move = true)
        assertTrue(File(list, "mods/Off/Off.esp").isFile)   // no profile uses it
        assertFalse(File(list, "mods/Low").exists())
        list.deleteRecursively()
        assertEquals("high", File(LinkedList.build(files, LinkedList.Setup(store, "Deck"), game), "Data").walkTopDown().first { it.name.equals("a.nif", true) }.readText())
        assertEquals("low", File(LinkedList.build(files, LinkedList.Setup(store, "Desktop"), game), "Data").walkTopDown().first { it.name.equals("a.nif", true) }.readText())
    }

    @Test fun interruptedMoveCarriesOnAndLosesNothing() {
        val all = list.walkTopDown().filter { it.isFile && (it.path.contains("/mods/Low/") || it.path.contains("/mods/High/")) && !it.name.endsWith(".mohidden") }
            .associate { it.relativeTo(list).path to it.readText() }
        for (stopAt in 1..6) {
            if (stopAt > 1) { LinkedList.delete(files, LinkedList.storeFor(files, list)); list.deleteRecursively(); files.deleteRecursively(); tmp.root.listFiles()!!.forEach { it.deleteRecursively() }; tmp.newFolder("files").also { files = it; it.delete() }; make() }
            var n = 0
            try { LinkedList.bringIn(files, list, game, true) { _, _, _ -> if (++n > stopAt) throw IOException("stop") }; fail() } catch (e: IOException) { assertEquals("stop", e.message) }
            assertTrue(LinkedList.stored(files).isEmpty())
            val store = bring(move = true)
            for ((rel, text) in all) assertEquals(rel, text, File(store, rel).readText())
        }
    }

    @Test fun pickingAnEmptiedFolderNeverDeletesTheStoredList() {
        val store = bring(move = true)
        val before = snapshot(store)
        try { bring(move = true); fail() } catch (e: IOException) { assertTrue(e.message!!, e.message!!.contains("already moved in")) }
        assertEquals(before, snapshot(store))
        assertEquals(listOf(store), LinkedList.stored(files))
    }

    @Test fun newerVersionReplacesTheStoredOne() {
        val store = bring(move = false)
        LinkedList.activate(files, LinkedList.Setup(store, "Deck"))
        File(list, "mods/High/Scripts/ok.pex").delete(); w(File(list, "mods/High/High.esp"), "p2")
        bring(move = false)
        assertFalse(File(store, "mods/High/Scripts/ok.pex").exists())
        assertEquals("p2", File(store, "mods/High/High.esp").readText())
        assertNull(LinkedList.active(files))
    }

    @Test fun ownGameArchivesArentStoredTwice() {
        w(File(game, "Data/Skyrim - Textures0.bsa"), "same"); w(File(list, "Stock Game/Data/skyrim - textures0.bsa"), "same")
        w(File(list, "Stock Game/Data/Extra.bsa"), "extra")
        val store = bring(move = true)
        assertFalse(File(store, "Stock Game/Data/skyrim - textures0.bsa").exists())
        assertTrue(File(store, "Stock Game/Data/Extra.bsa").isFile)
        w(File(game, "Data/ccextra.esl"), "not the list's")
        val r = LinkedList.build(files, LinkedList.Setup(store, "Deck"), game)
        assertEquals("same", File(r, "Data/Skyrim - Textures0.bsa").readText())
        assertEquals("esm", File(r, "Data/Skyrim.esm").readText())
        assertFalse(File(r, "Data/ccextra.esl").exists())
    }

    @Test fun spaceIsForOneFileOrForAll() {
        val gb = 1L shl 30
        assertEquals(3 * gb, LinkedList.spaceNeeded(listOf(gb, 2 * gb), move = true, sameVolume = true))
        assertEquals(4 * gb, LinkedList.spaceNeeded(listOf(gb, 2 * gb), move = false, sameVolume = true))
        assertEquals(4 * gb, LinkedList.spaceNeeded(listOf(gb, 2 * gb), move = true, sameVolume = false))
    }

    @Test fun deleteRemovesOnlyTheList() {
        val store = bring(move = false)
        val s = LinkedList.Setup(store, "Deck")
        LinkedList.build(files, s, game); LinkedList.activate(files, s)
        val before = snapshot(game) + snapshot(list)
        LinkedList.delete(files, store)
        assertEquals(before, snapshot(game) + snapshot(list))
        assertNull(LinkedList.active(files)); assertTrue(LinkedList.stored(files).isEmpty())
        assertFalse(store.exists())
    }

    @Test fun activeListIsRememberedAndCleared() {
        assertNull(LinkedList.active(files))
        LinkedList.activate(files, setup())
        assertEquals(setup(), LinkedList.active(files))
        LinkedList.deactivate(files)
        assertNull(LinkedList.active(files))
    }

    @Test fun inisGoInAndThePlayersComeBack() {
        val docs = tmp.newFolder("docs")
        w(File(docs, "Skyrim.ini"), "player")
        w(File(list, "profiles/Deck/skyrim.ini"), "list"); w(File(list, "profiles/Deck/skyrimcustom.ini"), "custom")
        repeat(2) { LinkedList.applyInis(docs, setup()) }
        assertEquals("list", File(docs, "Skyrim.ini").readText()); assertEquals("custom", File(docs, "SkyrimCustom.ini").readText())
        LinkedList.applyInis(docs, null)
        assertEquals("player", File(docs, "Skyrim.ini").readText()); assertFalse(File(docs, "SkyrimCustom.ini").exists())
        assertEquals(1, docs.list()!!.size)
    }

    @Test fun modsCanBeSwitched() {
        val files = tmp.newFolder(); val store = File(files, "mo2lists/S"); val s = LinkedList.Setup(store, "P")
        fun put(p: String, t: String) = File(store, p).run { parentFile!!.mkdirs(); writeText(t) }
        put("profiles/P/modlist.txt", "# by MO2\r\n+B\r\n-Part_separator\r\n-Off\r\n-Gone\r\n+A\r\n"); put("profiles/P/plugins.txt", "*b.esp\r\n")
        put("mods/A/a.txt", "a"); put("mods/B/b.esp", "b"); put("mods/Off/Extra.esp", "x")
        assertEquals(listOf("B" to true, "Off" to false, "A" to true), LinkedList.mods(s))
        LinkedList.setMods(s, mapOf("Off" to true, "A" to false))
        assertEquals("# by MO2\r\n+B\r\n-Part_separator\r\n+Off\r\n-Gone\r\n-A\r\n", File(store, "profiles/P/modlist.txt").readText())
        assertEquals("*b.esp\r\n*Extra.esp\r\n", File(store, "profiles/P/plugins.txt").readText())
        LinkedList.setMods(s, mapOf("Off" to false)); LinkedList.setMods(s, mapOf("Off" to true)); assertEquals(2, File(store, "profiles/P/plugins.txt").readLines().size)
    }
}
