package com.skyrimayn

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Installing a Wabbajack list, with a small list made here. */
open class MjInstallTest {
    @get:Rule val tmp = TemporaryFolder()
    protected lateinit var game: File
    protected lateinit var downloads: File
    protected lateinit var listFile: File
    private val none = MjExtractor { f, _, _, _ -> throw IOException("no extractor for $f") }
    private val texture = dds(64, 64, 7)
    private val old = ByteArray(5000) { (it * 7).toByte() }
    private val new = old.copyOfRange(0, 3000) + "new bytes".toByteArray() + old.copyOfRange(4000, 5000)

    private fun zip(entries: Map<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b) } } }.toByteArray()
    private fun h(b: ByteArray) = XxHash64.text(XxHash64.of(b))
    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""

    private fun dds(w: Int, h: Int, mips: Int): ByteArray {
        var size = 0
        val marks = ArrayList<Pair<Int, Byte>>()
        for (m in 0 until mips) { val n = maxOf(1, ((w shr m) + 3) / 4) * maxOf(1, ((h shr m) + 3) / 4) * 16; marks += n to m.toByte(); size += n }
        val b = ByteBuffer.allocate(128 + size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, 0x20534444).putInt(4, 124).putInt(8, 0xA1007).putInt(12, h).putInt(16, w).putInt(28, mips).putInt(76, 32).putInt(80, 4)
        "DXT5".toByteArray().forEachIndexed { i, c -> b.put(84 + i, c) }
        b.position(128); marks.forEach { (n, v) -> repeat(n) { b.put(v) } }
        return b.array()
    }
    private fun delta(): ByteArray = ByteArrayOutputStream().also { o ->
        fun l(v: Long) = o.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        val sha = MessageDigest.getInstance("SHA-1").digest(new)
        o.write("OCTODELTA".toByteArray()); o.write(1); o.write(4); o.write("SHA1".toByteArray()); o.write(byteArrayOf(20, 0, 0, 0)); o.write(sha); o.write(">>>".toByteArray())
        o.write(0x60); l(0); l(3000); o.write(0x80); l(9); o.write("new bytes".toByteArray()); o.write(0x60); l(4000); l(1000)
    }.toByteArray()

    @Before fun make() {
        game = tmp.newFolder("Skyrim Special Edition"); downloads = tmp.newFolder("sdcard")
        File(game, "Data").mkdirs(); File(game, "SkyrimSE.exe").writeText("exe"); File(game, "Data/Skyrim.esm").writeText("esm"); File(game, "Data/Own.bsa").writeText("own archive")
        val inner = zip(mapOf("deep/x.txt" to "deep".toByteArray()))
        val a = zip(mapOf("Data\\Meshes\\a.nif" to "mesh".toByteArray(), "tex/t.dds" to texture, "old.bin" to old, "in.zip" to inner, "snd.wav" to ByteArray(9000) { 5 }))
        val b = zip(mapOf("readme.txt" to "unused".toByteArray(), "tool.exe" to "tool".toByteArray()))
        File(downloads, "A.zip").writeBytes(a); File(downloads, "B.zip").writeBytes(b)
        fun state(t: String, x: String = "") = "{\"\$type\":\"$t, ModJack.Lib\"$x}"
        fun archive(n: String, d: ByteArray, s: String) = "{\"Hash\":${q(h(d))},\"Meta\":\"\",\"Name\":${q(n)},\"Size\":${d.size},\"State\":$s}"
        fun gameFile(p: String) = File(game, p.replace('\\', '/')).readBytes().let { archive(p, it, state("GameFileSourceDownloader", ",\"Game\":\"SkyrimSpecialEdition\",\"GameFile\":${q(p)},\"GameVersion\":\"1.7.104.0\"")) }
        fun dir(t: String, to: String, d: ByteArray, x: String) = "{\"\$type\":\"$t, ModJack.Lib\",$x,\"Hash\":${q(h(d))},\"Size\":${d.size},\"To\":${q(to)}}"
        fun from(to: String, d: ByteArray, arc: ByteArray, vararg p: String) = dir("FromArchive", to, d, "\"ArchiveHashPath\":[${(listOf(h(arc)) + p).joinToString(",") { q(it) }}]")
        val ini = "[General]\r\ngamePath=@ByteArray({--||MO2_PATH_MAGIC_DOUBLE_BACK||--}\\\\Stock Game)\r\nselected_profile=@ByteArray(Deck)\r\n"
        val modlist = "+Second\r\n-Off\r\n+First\r\n"
        val plugins = "*List.esp\r\n"
        val inline = mapOf("i1" to ini.toByteArray(), "i2" to modlist.toByteArray(), "i3" to plugins.toByteArray(), "p1" to delta(), "p2" to delta())
        val d = listOf(
            dir("RemappedInlineFile", "ModOrganizer.ini", ini.toByteArray(), "\"SourceDataID\":\"i1\""),
            dir("InlineFile", "profiles\\Deck\\modlist.txt", modlist.toByteArray(), "\"SourceDataID\":\"i2\""),
            dir("InlineFile", "profiles\\Deck\\plugins.txt", plugins.toByteArray(), "\"SourceDataID\":\"i3\""),
            from("mods\\First\\meshes\\a.nif", "mesh".toByteArray(), a, "data\\meshes\\A.nif"),
            from("mods\\Second\\Meshes\\a2.nif", "mesh".toByteArray(), a, "data\\meshes\\A.nif"),
            from("mods\\Second\\deep.txt", "deep".toByteArray(), a, "in.zip", "deep\\x.txt"),
            dir("PatchedFromArchive", "mods\\First\\List.esp", new, "\"ArchiveHashPath\":[${q(h(a))},\"old.bin\"],\"FromHash\":${q(h(old))},\"PatchID\":\"p1\""),
            dir("TransformedTexture", "mods\\First\\textures\\t.dds", texture, "\"ArchiveHashPath\":[${q(h(a))},\"tex\\\\t.dds\"],\"ImageState\":{\"Width\":32,\"Height\":32,\"Format\":\"BC3_UNORM\",\"MipLevels\":6,\"PerceptualHash\":\"AA==\"}"),
            from("mods\\Off\\off.txt", "unused".toByteArray(), b, "readme.txt"),
            // As in A Dragonborn's Fate: the player would copy this next to SkyrimSE.exe.
            from("Files Requiring Manual Install\\Root\\skse64_loader.exe", "deep".toByteArray(), a, "in.zip", "deep\\x.txt"),
            from("Files Requiring Manual Install\\Root\\skse64_1_7_104.dll", "mesh".toByteArray(), a, "data\\meshes\\A.nif"),
            from("Files Requiring Manual Install\\readme.txt", "unused".toByteArray(), b, "readme.txt"),
            from("tools\\tool.exe", "tool".toByteArray(), b, "tool.exe"),
            from("Stock Game\\Data\\Own.bsa", "own archive".toByteArray(), "own archive".toByteArray()),
            from("Stock Game\\SkyrimSE.exe", "exe".toByteArray(), "exe".toByteArray()),
            from("Stock Game\\skse64_loader.exe", "deep".toByteArray(), a, "in.zip", "deep\\x.txt"),
            from("TEMP_BSA_FILES\\id1\\Sound\\s.wav", ByteArray(9000) { 5 }, a, "snd.wav"),
            from("TEMP_BSA_FILES\\id1\\meshes\\a.nif", "mesh".toByteArray(), a, "data\\meshes\\A.nif"),
            dir("CreateBSA", "mods\\First\\List.bsa", ByteArray(500), "\"TempID\":\"id1\",\"State\":{\"\$type\":\"BSAState, Compression.BSA\",\"Version\":105,\"ArchiveFlags\":7,\"FileFlags\":0},\"FileStates\":[" +
                "{\"\$type\":\"BSAFileState, Compression.BSA\",\"FlipCompression\":false,\"Index\":0,\"Path\":\"Sound\\\\s.wav\"},{\"\$type\":\"BSAFileState, Compression.BSA\",\"FlipCompression\":true,\"Index\":1,\"Path\":\"meshes\\\\a.nif\"}]"),
            dir("MergedPatch", "mods\\Second\\merged.esp", new, "\"PatchID\":\"p2\",\"Sources\":[{\"Hash\":\"AAAAAAAAAAA=\",\"RelativePath\":\"mods\\\\First\\\\half1\"},{\"Hash\":\"AAAAAAAAAAA=\",\"RelativePath\":\"mods\\\\Off\\\\half2\"}]"),
            dir("InlineFile", "mods\\First\\half1", old.copyOf(2000), "\"SourceDataID\":\"h1\""),
            dir("InlineFile", "mods\\Off\\half2", old.copyOfRange(2000, 5000), "\"SourceDataID\":\"h2\""),
            dir("ArchiveMeta", "A.zip.meta", ByteArray(0), "\"SourceDataID\":\"m\""),
        )
        val json = "{\"\$type\":\"ModList, ModJack.Lib\",\"Archives\":[" + listOf(archive("A.zip", a, state("NexusDownloader", ",\"ModID\":1,\"FileID\":2,\"GameName\":\"SkyrimSpecialEdition\"")),
            archive("B.zip", b, state("HttpDownloader", ",\"Url\":\"http://x/\",\"Headers\":[]")), gameFile("Data\\Own.bsa"), gameFile("SkyrimSE.exe")).joinToString(",") +
            "],\"Directives\":[" + d.joinToString(",") + "],\"GameType\":\"SkyrimSpecialEdition\",\"Name\":\"Small L\\u00efst\",\"Version\":\"1.0\"}"
        listFile = File(downloads, "list.wabbajack").apply { writeBytes(zip(inline + mapOf("modlist" to json.toByteArray(), "h1" to old.copyOf(2000), "h2" to old.copyOfRange(2000, 5000)))) }
    }

    internal fun installer(list: MjList, store: File, stopAfter: Int = Int.MAX_VALUE, paths: MjPaths = MjPaths(list)): MjInstaller {
        var n = 0
        return MjInstaller(list, store, game, downloads.path, MjUnpack(none), { a -> if (a.isGameFile) File(game, a.gamePath) else File(downloads, a.name) }, { ++n > stopAfter }, paths)
    }

    @Test fun readsOnlyWhatTheGameNeeds() {
        val l = MjList(listFile)
        assertEquals("Small L\u00efst", l.name); assertEquals("Stock Game", l.stock)
        assertEquals(listOf("A.zip"), l.archives.values.map { it.name })
        assertEquals(listOf("Data/Own.bsa"), l.ownFiles.map { it.gamePath })
        assertTrue(l.files.none { it.to.startsWith("tools") || it.to.endsWith("off.txt") || it.to.endsWith("SkyrimSE.exe") })
        assertEquals(setOf("Files Requiring Manual Install/Root/skse64_loader.exe", "Files Requiring Manual Install/Root/skse64_1_7_104.dll"), l.files.map { it.to.replace('\\', '/') }.filter { it.startsWith("Files") }.toSet())
        assertTrue(l.files.any { it.to.endsWith("half2") })   // an unused mod, but a merge is made from it
    }

    private fun checkInstalled(store: File) {
        assertEquals("mesh", File(store, "mods/First/meshes/a.nif").readText())
        assertEquals("mesh", File(store, "mods/Second/Meshes/a2.nif").readText())
        assertEquals("deep", File(store, "mods/Second/deep.txt").readText())
        assertArrayEquals(new, File(store, "mods/First/List.esp").readBytes()); assertArrayEquals(new, File(store, "mods/Second/merged.esp").readBytes())
        val t = File(store, "mods/First/textures/t.dds").readBytes()
        assertEquals(32, le32(t, 16)); assertEquals(6, le32(t, 28)); assertEquals(1, t[128].toInt()); assertEquals(128 + texture.size - 128 - 4096, t.size)
        RandomAccessFile(File(store, "mods/First/List.bsa"), "r").use { f ->
            val i = BsaArchive.read(f)
            assertEquals(setOf("Sound\\s.wav" to true, "meshes\\a.nif" to false), i.files.map { it.path to it.compressed }.toSet())
            assertArrayEquals(ByteArray(9000) { 5 }, BsaArchive.extract(f, i, i.files.first { it.compressed }))
        }
        assertFalse(File(store, "TEMP_BSA_FILES").exists()); assertFalse(File(store, "temp_bsa_files").exists()); assertFalse(File(store, "modjack-work").exists())
    }

    @Test fun installsAndPlays() {
        val files = tmp.newFolder("files")
        val store = LinkedList.begin(files, "Small", "1")
        assertTrue(LinkedList.stored(files).isEmpty())
        installer(MjList(listFile), store).run()
        LinkedList.finish(files, "Small")
        checkInstalled(store)
        assertEquals(listOf(store), LinkedList.stored(files))
        assertEquals(listOf("Deck"), LinkedList.profiles(store))
        val r = LinkedList.build(files, LinkedList.Setup(store, "Deck"), game)
        assertEquals("mesh", File(r, "skse64_1_7_104.dll").readText()); assertFalse(File(r, "Root").exists())
        assertEquals("deep", File(r, "skse64_loader.exe").readText()); assertEquals("own archive", File(r, "Data/Own.bsa").readText())
        assertEquals(1, File(r, "Data").list()!!.count { it.equals("meshes", true) })
    }

    /** Creations the player has but the list doesn't must not load with it: plugins nobody asked for. */
    @Test fun thePlayersOtherDataFilesStayOut() {
        File(game, "Data/ccextra.esl").writeText("extra"); File(game, "Data/Video").mkdirs(); File(game, "Data/Video/v.bik").writeText("v")
        val files = tmp.newFolder("files"); val store = LinkedList.begin(files, "Small", "1")
        installer(MjList(listFile), store).run(); LinkedList.finish(files, "Small")
        val r = LinkedList.build(files, LinkedList.Setup(store, "Deck"), game)
        assertTrue(File(r, "Data/Own.bsa").isFile); assertTrue(File(r, "SkyrimSE.exe").isFile); assertTrue(File(r, "SkyrimAYN").isDirectory)
        assertFalse(File(r, "Data/ccextra.esl").exists()); assertFalse(File(r, "Data/Video").exists()); assertFalse(File(r, "Data/Skyrim.esm").exists())
    }

    @Test fun carriesOnAfterAStopAtAnyPoint() {
        val l = MjList(listFile)
        for (stop in 0..14) {
            val store = tmp.newFolder("s$stop")
            try { installer(l, store, stop).run(1) } catch (e: MjInstaller.Stopped) { }
            installer(l, store).run()
            checkInstalled(store)
        }
    }

    @Test fun redoesAnArchiveWhoseFilesAreGone() {
        val l = MjList(listFile); val store = tmp.newFolder("s")
        try { installer(l, store, 12).run(1) } catch (e: MjInstaller.Stopped) { }
        File(store, "mods/First/List.esp").delete()
        installer(l, store).run()
        checkInstalled(store)
    }

    @Test fun aDamagedDownloadIsNamed() {
        File(downloads, "A.zip").writeBytes(zip(mapOf("Data/Meshes/a.nif" to "evil".toByteArray())))
        try { installer(MjList(listFile), tmp.newFolder("s")).run(); fail() } catch (e: IOException) { assertTrue(e.message!!, e.message!!.startsWith("A.zip: ")) }
    }

    @Test fun lz4SurvivesEverySize() {
        val r = Random(1)
        for (n in listOf(0, 1, 4, 5, 12, 13, 17, 100, 65535, 65536, 65537, 70000, 200001)) for (kind in 0..2) {
            val b = ByteArray(n) { when (kind) { 0 -> 0; 1 -> r.nextInt().toByte(); else -> ((it / 37 * 31) xor (it % 11)).toByte() } }
            for (depth in listOf(1, 32)) {
                val o = ByteArrayOutputStream().also { Lz4Frame.encodeFrame(b, it, depth) }.toByteArray()
                assertArrayEquals("$n $kind", b, Lz4Frame.decodeFrame(o, 0, o.size, n))
            }
        }
    }

    @Test fun hashCacheRemembersAndNotices() {
        val cache = File(tmp.root, "h.properties"); val f = File(downloads, "A.zip"); val want = XxHash64.of(f)
        assertEquals(want, MjHashes(cache).of(f))
        MjHashes(cache).put(f, 42)
        assertEquals(42, MjHashes(cache).of(f))   // from the cache
        f.appendText("x")
        assertEquals(XxHash64.of(f), MjHashes(cache).of(f))
    }
    @Test fun theDownloadFolderIsRenamed() {
        val root = tmp.newFolder("card"); val old = File(root, MjFolder.OLD); val new = File(root, MjFolder.NAME)
        MjFolder.rename(root); assertFalse(new.exists()); assertEquals(new, MjFolder.of(root))
        old.mkdirs(); File(old, "a.zip").writeText("a"); File(old, "b.zip.part").writeText("b")
        val cache = File(root, "hashes"); MjHashes(cache).put(File(old, "a.zip"), 42)
        assertEquals(old, MjFolder.of(root)); assertEquals("$old/a.zip", MjFolder.now("$old/a.zip"))
        MjFolder.rename(root)
        assertFalse(old.exists()); assertEquals(setOf("a.zip", "b.zip.part"), new.list()!!.toSet()); assertEquals(new, MjFolder.of(root))
        assertEquals("$new", MjFolder.now("$old")); assertEquals("$new/a.zip", MjFolder.now("$old/a.zip")); assertEquals("/x/Other", MjFolder.now("/x/Other"))
        assertEquals(42, MjHashes(cache).of(File(new, "a.zip")))   // not read again
        // Both there: nothing is replaced, and what can't move stays.
        old.mkdirs(); File(old, "a.zip").writeText("older"); File(old, "c.zip").writeText("c")
        MjFolder.rename(root)
        assertEquals("a", File(new, "a.zip").readText()); assertEquals("c", File(new, "c.zip").readText()); assertEquals(listOf("a.zip"), old.list()!!.toList())
        assertEquals(new, MjFolder.of(root))
    }
}
