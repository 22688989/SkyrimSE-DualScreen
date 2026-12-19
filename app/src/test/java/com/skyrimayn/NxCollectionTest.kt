package com.skyrimayn

import org.junit.Assert.assertArrayEquals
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
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Nexus collections: reading one, installing it like its author had it, changing it into a newer one, and playing it. */
open class NxCollectionTest {
    @get:Rule val tmp = TemporaryFolder()
    protected lateinit var files: File
    protected lateinit var game: File
    protected lateinit var parts: File
    protected lateinit var downloads: File
    protected val store get() = LinkedList.storeNamed(files, "Test")
    private val old = "The quick brown fox jumps over the lazy dog. ".repeat(20).toByteArray()
    private val new = old.decodeToString().let { var n = 0; Regex("lazy").replace(it) { m -> if (n++ < 3) "sleepy" else m.value } }.dropLast(30).toByteArray() + "END".toByteArray()
    /** Made by the bsdiff4 program. */
    private val diff = java.util.Base64.getDecoder().decode("QlNESUZGNDBJAAAAAAAAAC0AAAAAAAAAbwMAAAAAAABCWmg5MUFZJlNZpnG+6wAAJVRQ+hgIEBAARAAEABAAIAAhJT0IQ8oQAAIZ2usc6l0kgvPoDK9hJrRbMk8yJ/F3JFOFCQpnG+6wQlpoOTFBWSZTWQGyLYIAAAHCAMAAAAQACCAAIKptQZi6g8XckU4UJABsi2CAQlpoOTFBWSZTWU4nEzMAAAiFgAYBAgRIACAAIj1B6QhgMdRIWdU8XckU4UJBOJxMzA==")

    private fun w(f: File, t: String) { f.parentFile!!.mkdirs(); f.writeText(t) }
    protected fun zip(name: String, vararg entries: Pair<String, ByteArray>) = File(downloads, name).also { f -> ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b) } } }
    private fun b(t: String) = t.toByteArray()
    private fun crc(b: ByteArray) = "%08X".format(CRC32().apply { update(b) }.value)
    /** A plugin file with these masters. */
    private fun plugin(master: Boolean, vararg masters: String): ByteArray {
        val d = java.io.ByteArrayOutputStream(); masters.forEach { m -> d.write("MAST".toByteArray()); d.write(m.length + 1); d.write(0); d.write(m.toByteArray()); d.write(0) }
        val h = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN); h.put("TES4".toByteArray()); h.putInt(d.size()); h.putInt(if (master) 1 else 0); return h.array() + d.toByteArray()
    }
    private fun nexus(name: String, id: Int, f: File, more: String = "") =
        """{"name":"$name","version":"1.0","optional":${"\"opt\"" in more},"domainName":"skyrimspecialedition","source":{"type":"nexus","modId":$id,"fileId":${id}0,"md5":"${NxInstaller.md5(f)}","fileSize":${f.length()},"logicalFilename":"${f.name}","tag":"t$id"}$more}"""
    private fun ref(id: Int) = """{"tag":"t$id"}"""

    private val fomod = """<config><moduleName>F</moduleName><requiredInstallFiles><file source="core\core.txt" destination="core.txt"/></requiredInstallFiles>
        <installSteps><installStep name="Main"><optionalFileGroups><group name="Size" type="SelectExactlyOne"><plugins>
        <plugin name="1K"><files><folder source="1k" destination="textures"/></files><conditionFlags><flag name="s">1</flag></conditionFlags><typeDescriptor><type name="Recommended"/></typeDescriptor></plugin>
        <plugin name="2K"><files><folder source="2k" destination="textures"/></files><conditionFlags><flag name="s">2</flag></conditionFlags><typeDescriptor><type name="Optional"/></typeDescriptor></plugin>
        </plugins></group></optionalFileGroups></installStep></installSteps>
        <conditionalFileInstalls><patterns>
        <pattern><dependencies operator="And"><flagDependency flag="s" value="2"/><fileDependency file="Master.esm" state="Active"/></dependencies><files><file source="patch\p.esp" destination="Patch.esp"/></files></pattern>
        <pattern><dependencies><fileDependency file="Nope.esp" state="Missing"/></dependencies><files><file source="patch\n.txt" destination="n.txt"/></files></pattern>
        </patterns></conditionalFileInstalls></config>"""

    private lateinit var json: String
    @Before fun setUp() {
        files = tmp.newFolder("files"); game = tmp.newFolder("Skyrim"); parts = tmp.newFolder("parts"); downloads = tmp.newFolder("downloads")
        w(File(game, "SkyrimSE.exe"), "x"); w(File(game, "Data/Skyrim.esm"), "x")
        val base = zip("base.zip", "Base 1.0/Data/Master.esm" to plugin(true), "Base 1.0/Data/Textures/Sky.dds" to b("base"), "Base 1.0/Data/Base.esp" to plugin(false, "Skyrim.esm", "Late.esp"))
        val choice = zip("fomod.zip", "x/fomod/ModuleConfig.xml" to b(fomod), "x/core/core.txt" to b("core"), "x/1k/sky.dds" to b("1k"), "x/2k/Sky.dds" to b("2k"), "x/patch/p.esp" to plugin(false, "Master.esm"), "x/patch/n.txt" to b("n"))
        val copy = zip("copy.zip", "a/one.txt" to b("one"), "b/two.txt" to b("two"), "Late.esp" to plugin(false))
        val edited = zip("edited.zip", "meshes/fox.nif" to old, "textures/sky.dds" to b("edited"))
        val extra = zip("extra.zip", "textures/sky.dds" to b("extra"), "Extra.esp" to plugin(false))
        w(File(parts, "bundled/Bundled - Mine/interface/mine.swf"), "mine")
        File(parts, "patches/Edited/Meshes").mkdirs(); File(parts, "patches/Edited/Meshes/Fox.nif.diff").writeBytes(diff)
        w(File(parts, "INI Tweaks/Grass [Skyrim.ini].ini"), "[Grass]\niMinGrassSize=40\n; no\n[Papyrus]\nfUpdateBudgetMS=2\n"); w(File(parts, "INI Tweaks/B [Skyrim.ini].ini"), "[Grass]\niMinGrassSize = 60"); w(File(parts, "INI Tweaks/P [SkyrimPrefs.ini].ini"), "[Display]\na=1")
        json = """{"info":{"name":"Test","author":"me","domainName":"skyrimspecialedition","installInstructions":"Do it","gameVersions":["1.6.1170.0"]},"mods":[
            ${nexus("Extra", 5, extra, ",\"optional2\":\"opt\"")},
            ${nexus("Edited", 4, edited, ",\"patches\":{\"Meshes\\\\Fox.nif\":\"${crc(old)}\"},\"fileOverrides\":[\"textures\\\\sky.dds\"]")},
            ${nexus("Copied", 3, copy, ",\"hashes\":[{\"path\":\"SKSE\\\\One.ini\",\"md5\":\"${NxInstaller.md5(w2("one"))}\"},{\"path\":\"Late.esp\",\"xxh64\":\"${XxHash64.text(XxHash64.of(plugin(false)))}\"}]")},
            ${nexus("Choices", 2, choice, ",\"phase\":1,\"choices\":{\"type\":\"fomod\",\"options\":[{\"name\":\"Main\",\"groups\":[{\"name\":\"Size\",\"choices\":[{\"name\":\"2K\",\"idx\":1}]}]}]}")},
            ${nexus("Base", 1, base)},
            {"name":"Mine","version":"1","optional":false,"source":{"type":"bundle","fileExpression":"Bundled - Mine"}}],
          "modRules":[{"type":"before","source":${ref(1)},"reference":${ref(2)}},{"type":"after","source":${ref(4)},"reference":${ref(2)}},{"type":"before","source":${ref(4)},"reference":${ref(5)}},
            {"type":"before","source":${ref(2)},"reference":{"logicalFileName":"copy.zip"}},{"type":"requires","source":${ref(1)},"reference":${ref(5)}}],
          "plugins":[{"name":"MASTER.esm","enabled":true},{"name":"Base.esp","enabled":true},{"name":"Patch.esp","enabled":false},{"name":"Late.esp"}],"pluginRules":{"plugins":[{"name":"Extra.esp","after":["Patch.esp"]}],"groups":[]}}"""
    }
    private fun w2(t: String) = tmp.newFile().apply { writeText(t) }

    /** What ModManager.mapArchive does, as far as these archives need it. */
    private fun plain(d: File): Map<String, File> { val data = d.walkTopDown().firstOrNull { it.isDirectory && it.name.equals("data", true) } ?: d; return data.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(data).path } }

    internal fun installer(c: NxCollection, pick: (NxMod) -> Boolean = { !it.optional }, stopAfter: Int = Int.MAX_VALUE): NxInstaller {
        var n = 0
        return NxInstaller(c, c.mods.filter(pick), store, game, parts, WjUnpack { _, _, _, _ -> throw java.io.IOException("not an archive") }, { d, _ -> plain(d) }, { m -> File(downloads, m.logical) }, { n > stopAfter }, { _, _, _ -> n++ })
    }
    private fun install(text: String = json, pick: (NxMod) -> Boolean = { !it.optional }): NxInstaller {
        LinkedList.begin(files, "Test", "collection", update = true)
        return installer(NxCollection(text.reader()), pick).also { it.run(); LinkedList.finish(files, "Test") }
    }
    private fun merged() = LinkedList.build(files, LinkedList.Setup(store, NxInstaller.PROFILE), game)

    @Test fun reads() {
        val c = NxCollection(json.reader())
        assertEquals(listOf("Extra", "Edited", "Copied", "Choices", "Base", "Mine"), c.mods.map { it.name }); assertEquals(listOf("1.6.1170.0"), c.madeFor); assertEquals("Do it", c.instructions)
        assertEquals(listOf("Base", "Choices", "Edited", "Extra"), c.order(c.mods).map { it.name }.filter { it != "Mine" && it != "Copied" })
        assertTrue(c.order(c.mods).map { it.name }.let { it.indexOf("Copied") > it.indexOf("Choices") })
        val a = c.mods[4].archive(); assertEquals("https://www.nexusmods.com/skyrimspecialedition/mods/1?tab=files&file_id=10", WjDownload.page(a)); assertEquals(32, a.md5!!.length)
    }

    @Test fun installsLikeTheAuthorHadIt() {
        val notes = install().notes
        assertEquals(listOf("The collection's graphics settings (SkyrimPrefs.ini) aren't used: the launcher's Graphics setting decides those"), notes)
        val r = merged()
        fun t(p: String) = File(r, p).readText()
        // The 2K option, its condition on a file from an earlier phase, and a question about a file nobody has.
        assertEquals("core", t("Data/core.txt")); assertTrue(File(r, "Data/Patch.esp").isFile); assertEquals("n", t("Data/n.txt"))
        assertEquals("one", t("Data/SKSE/One.ini")); assertFalse(File(r, "Data/b").exists()); assertEquals("mine", t("Data/interface/mine.swf"))
        assertArrayEquals(new, File(r, "Data/meshes/fox.nif").readBytes())
        // Edited comes last but gives this file up, so Choices has it rather than Base.
        assertEquals("2k", File(r, "Data").walkTopDown().first { it.name.equals("sky.dds", true) }.readText())
        val profile = LinkedList.Setup(store, NxInstaller.PROFILE).profileDir
        assertEquals(listOf("*MASTER.ESM", "PATCH.ESP", "*LATE.ESP", "*BASE.ESP"), File(profile, "plugins.txt").readLines().map { it.uppercase() })
        assertEquals("[Grass]\r\niMinGrassSize=40\r\n\r\n[Papyrus]\r\nfUpdateBudgetMS=2\r\n", File(profile, "SkyrimCustom.ini").readText())
        assertTrue(WjCheck.run(store)!!.ok); assertNull(LinkedList.stockGame(store)); assertTrue(LinkedList.lastMissing.isEmpty())
        assertFalse(File(store, ".work").exists())
    }

    @Test fun optionalModsCanBeAddedAndTakenOut() {
        install(); val base = File(store, "mods/Base/Master.esm").also { it.setLastModified(it.lastModified()) }; val date = base.lastModified()
        val i = installer(NxCollection(json.reader()), { true }); assertEquals(listOf("Extra"), i.todo().map { it.name })
        install { true }
        assertEquals("extra", File(merged(), "Data").walkTopDown().first { it.name.equals("sky.dds", true) }.readText())
        assertEquals(date, base.lastModified()); assertTrue(File(store, "profiles/Default/plugins.txt").readText().endsWith("*Extra.esp\r\n", true))
        install(); assertFalse(File(store, "mods/Extra").exists()); assertTrue(WjCheck.run(store)!!.ok)
    }

    @Test fun aNewRevisionOnlyTouchesWhatChanged() {
        install()
        w(File(store, "mods/Copied/SKSE/made-by-the-game.ini"), "mine"); File(store, "mods/Base/stay").writeText("stay")
        val v2 = json.replace("\"name\":\"2K\"", "\"name\":\"1K\"").replace("SKSE\\\\One.ini", "SKSE\\\\Uno.ini")
        assertEquals(listOf("Copied", "Choices"), installer(NxCollection(v2.reader())).todo().map { it.name })
        install(v2)
        assertEquals("1k", File(merged(), "Data").walkTopDown().first { it.name.equals("sky.dds", true) }.readText())
        assertFalse(File(store, "mods/Choices/patch.esp").exists()); assertTrue(File(store, "mods/Base/stay").isFile)
        assertEquals("mine", File(store, "mods/Copied/SKSE/made-by-the-game.ini").readText()); assertFalse(File(store, "mods/Copied/SKSE/One.ini").exists()); assertEquals("one", File(store, "mods/Copied/SKSE/Uno.ini").readText())
    }

    @Test fun carriesOnAfterAStop() {
        LinkedList.begin(files, "Test", "collection", update = true)
        try { installer(NxCollection(json.reader()), stopAfter = 2).run(); fail() } catch (e: WjInstaller.Stopped) {}
        assertTrue(LinkedList.stored(files).isEmpty()); assertEquals(3, installer(NxCollection(json.reader())).todo().size)
        install(); assertTrue(WjCheck.run(store)!!.ok); assertTrue(File(merged(), "Data/core.txt").isFile)
    }

    @Test fun findsAndRepairsDamage() {
        install()
        File(store, "mods/Base/Base.esp").let { f -> val f2 = f.takeIf { it.isFile } ?: File(f.parentFile, "base.esp"); f2.writeBytes(f2.readBytes().also { it[20] = 9 }) }
        File(store, "mods/Mine/interface/mine.swf").delete()
        val c = WjCheck.run(store)!!; assertEquals(1, c.bad.size); assertEquals(1, c.missing)
        assertEquals(listOf("Base", "Mine"), installer(NxCollection(json.reader())).todo().map { it.name })
        install(); assertTrue(WjCheck.run(store)!!.ok)
    }

    @Test fun oneBadModDoesntStopTheRest() {
        File(downloads, "base.zip").writeText("not a zip")
        val i = install(); assertEquals(listOf("Base"), i.failed.map { it.name }); assertTrue(i.notes[0].startsWith("Base couldn't be installed"))
        assertEquals("core", File(merged(), "Data/core.txt").readText()); assertEquals(listOf("Base"), installer(NxCollection(json.reader())).todo().map { it.name })
    }

    @Test fun rulesThatContradictEachOtherDontHang() {
        val c = NxCollection(json.replace("\"modRules\":[", "\"modRules\":[{\"type\":\"before\",\"source\":${ref(2)},\"reference\":${ref(1)}},").reader())
        assertEquals(6, c.order(c.mods).size)
    }

    @Test fun addresses() {
        assertEquals("abc12" to 7, NxCollection.address("nxm://SkyrimSpecialEdition/collections/abc12/revisions/7")); assertEquals("abc12" to 0, NxCollection.address("https://www.nexusmods.com/games/skyrimspecialedition/collections/abc12"))
        assertEquals("abc12" to 3, NxCollection.address(" https://next.nexusmods.com/skyrimspecialedition/collections/ABC12/revisions/3?x=1")); assertNull(NxCollection.address("nxm://fallout4/collections/abc/revisions/1")); assertNull(NxCollection.address("nxm://skyrimspecialedition/mods/1/files/2"))
    }

    @Test fun patches() {
        assertArrayEquals(new, BsDiff.apply(old, diff))
        for (bad in listOf(ByteArray(40), diff.copyOf(60), b("BSDIFF40"))) try { BsDiff.apply(old, bad); fail() } catch (e: java.io.IOException) {}
    }

    @Test fun handmadeOrder() {
        val c = NxCollection("""{"info":{},"mods":[],"loadOrder":[{"id":"a.esp","name":"A.esp","enabled":true},{"id":"b.esp","name":"b","enabled":false}]}""".reader())
        assertEquals(listOf("A.esp" to true, "b.esp" to false), c.plugins)
    }

    @Test fun noFileLeavesItsFolder() {
        zip("base.zip", "../../evil.txt" to b("x")); val i = install()
        assertEquals(listOf("Base"), i.failed.map { it.name }); assertFalse(files.walkTopDown().any { it.name == "evil.txt" })
    }
}
