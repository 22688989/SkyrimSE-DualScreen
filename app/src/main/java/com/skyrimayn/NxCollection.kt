package com.skyrimayn

import app.gamenative.mods.FomodDependencyExpression
import app.gamenative.mods.FomodEnvironmentSnapshot
import app.gamenative.mods.FomodFactState
import app.gamenative.mods.FomodFileMapping
import app.gamenative.mods.FomodGroupType
import app.gamenative.mods.FomodInstaller
import app.gamenative.mods.FomodInstallerDetector
import app.gamenative.mods.FomodParser
import app.gamenative.mods.FomodPlugin
import app.gamenative.mods.FomodPluginType
import app.gamenative.mods.effectiveType
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.PriorityQueue
import java.util.zip.CRC32

/** One mod of a collection, as its collection.json describes it. */
internal class NxMod(val index: Int, private val m: Map<*, *>) {
    private val source = m["source"] as? Map<*, *> ?: emptyMap<String, Any>()
    private fun text(o: Map<*, *>, k: String) = (o[k] as? String).orEmpty()
    val name = text(m, "name").ifBlank { "Mod ${index + 1}" }
    val version = text(m, "version")
    val optional = text(m, "optional") == "true"
    val domain = text(m, "domainName").ifBlank { "skyrimspecialedition" }
    /** nexus, direct, browse, manual or bundle. */
    val from = text(source, "type")
    var modId = MjList.long(source["modId"] ?: "0"); private set
    var fileId = MjList.long(source["fileId"] ?: "0"); private set
    /** Empty when only the size is known. */
    var md5 = text(source, "md5").lowercase(); private set
    var size = MjList.long(source["fileSize"] ?: "0"); private set
    val url = text(source, "url")
    val logical = text(source, "logicalFilename")
    val expression = text(source, "fileExpression")
    val tag = text(source, "tag")
    val instructions = listOf(text(m, "instructions"), text(source, "instructions")).filter { it.isNotBlank() }.distinct().joinToString("\n")
    /** Where each file goes and its MD5 or xxHash: the author copied the mod file by file. */
    val files = (m["hashes"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.map { Triple(text(it, "path"), text(it, "md5").lowercase(), text(it, "xxh64")) }.filter { it.first.isNotBlank() }
    private val choices = m["choices"] as? Map<*, *>
    /** Installer step, group and option names the author picked; null when there are none on record. */
    val picked: List<Triple<String, String, String>>? = (choices?.get("options") as? List<*>)?.flatMap { s -> (s as Map<*, *>).let { step -> (step["groups"] as? List<*>).orEmpty().flatMap { g ->
        (g as Map<*, *>).let { group -> (group["choices"] as? List<*>).orEmpty().map { c -> Triple(text(step, "name"), text(group, "name"), text(c as Map<*, *>, "name")) } } } } }
    /** File to patch and the CRC-32 it must have first. */
    val patches = (m["patches"] as? Map<*, *>).orEmpty().entries.associate { (k, v) -> k as String to v.toString() }
    val phase = MjList.long(m["phase"] ?: "0").toInt()
    /** Files another mod should supply instead. */
    val givesWay = (m["fileOverrides"] as? List<*>).orEmpty().mapNotNull { it as? String }
    /** Vortex's mod type: "dinput" and "enb" go next to SkyrimSE.exe. */
    val type = text(m["details"] as? Map<*, *> ?: emptyMap<String, Any>(), "type")
    val inGameFolder get() = type == "dinput" || type == "enb"

    /** What the player chooses optional mods by. */
    val key get() = if (modId > 0) "$modId:$fileId" else name
    /** Uses another file of the same mod: one for our Skyrim instead of the author's. */
    fun replace(file: Long, bytes: Long) { fileId = file; size = bytes; md5 = "" }

    /** Changes when the mod has to be installed again. */
    val spec: String get() = java.lang.Long.toHexString(XxHash64.of(listOf(FORMAT, domain, modId, fileId, md5, size, url, expression, type, files, picked, patches.toSortedMap()).toString().toByteArray()))

    /** For the downloader, which knows files by a number: this one is made up from what the file is. */
    fun archive() = MjArchive(XxHash64.of((if (from == "nexus") "$domain/$modId/$fileId" else "$md5/$url/$name").toByteArray()), fileName(), size, when {
        from == "nexus" -> MjSource("Nexus", mapOf("GameName" to domain, "ModID" to "$modId", "FileID" to "$fileId"))
        from == "direct" && url.startsWith("http") -> MjSource("Http", mapOf("Url" to url))
        else -> MjSource("Manual", mapOf("Url" to url))
    }, md5)
    private fun fileName() = logical.ifBlank { expression }.ifBlank { name }

    private companion object { const val FORMAT = 1 }
}

/** A Nexus collection's collection.json. Written from Vortex's source (GPL-3.0). */
internal class NxCollection(reader: Reader) {
    private var info: Map<*, *> = emptyMap<String, Any>()
    val mods = ArrayList<NxMod>()
    private val rules = ArrayList<Map<*, *>>()
    /** Plugins in the author's load order, and whether they're on. */
    val plugins = ArrayList<Pair<String, Boolean>>()
    /** "This plugin after those": only needed for plugins the order above doesn't have. */
    val after = HashMap<String, List<String>>()

    init {
        JsonPull(reader).let { j -> j.obj { k -> when (k) {
            "info" -> info = j.value() as? Map<*, *> ?: info
            "mods" -> j.arr { (j.value() as? Map<*, *>)?.let { mods += NxMod(mods.size, it) } }
            "modRules" -> j.arr { (j.value() as? Map<*, *>)?.let { rules += it } }
            "plugins" -> j.arr { (j.value() as? Map<*, *>)?.let { p -> (p["name"] as? String)?.let { plugins += it to (p["enabled"].toString() != "false") } } }
            // Newer collections ordered by hand.
            "loadOrder" -> (j.value() as? List<*>)?.forEach { e -> val p = e as? Map<*, *>; listOf(p?.get("name"), p?.get("id")).firstOrNull { it is String && isPlugin(it) }?.let { plugins += it as String to (p!!["enabled"].toString() != "false") } }
            "pluginRules" -> (j.value() as? Map<*, *>)?.let { r -> (r["plugins"] as? List<*>).orEmpty().forEach { e -> (e as Map<*, *>).let { p ->
                after[(p["name"] as? String ?: return@let).lowercase()] = (p["after"] as? List<*>).orEmpty().mapNotNull { a -> (a as? String ?: (a as? Map<*, *>)?.get("name") as? String)?.lowercase() } } } }
            else -> j.skip()
        } } }
        plugins.distinctBy { it.first.lowercase() }.let { d -> plugins.clear(); plugins += d }
    }
    /** Adds a mod the author left out. */
    fun add(name: String, modId: Int, fileId: Int, size: Long) = NxMod(mods.size, mapOf("name" to name, "optional" to "false", "source" to mapOf("type" to "nexus", "modId" to "$modId", "fileId" to "$fileId", "fileSize" to "$size"))).also { mods += it }
    val name = (info["name"] as? String).orEmpty()
    val domain = (info["domainName"] as? String).orEmpty()
    val instructions = (info["installInstructions"] as? String).orEmpty()
    val madeFor = (info["gameVersions"] as? List<*>).orEmpty().mapNotNull { it as? String }

    /** The mods a rule speaks of, matched like Vortex: by tag, then the file itself, then its names. */
    private fun matching(ref: Any?): List<NxMod> {
        val r = ref as? Map<*, *> ?: return emptyList()
        fun t(k: String) = (r[k] as? String).orEmpty()
        val repo = r["repo"] as? Map<*, *>
        val expression = t("fileExpression")
        val tests = listOf<(NxMod) -> Boolean>(
            { it.tag.isNotEmpty() && it.tag == t("tag") },
            { it.md5.isNotEmpty() && (it.md5 == t("fileMD5").lowercase() || it.md5 == t("md5Hint").lowercase()) },
            { repo != null && it.fileId > 0 && "${it.fileId}" == repo["fileId"].toString() },
            { it.logical.isNotEmpty() && it.logical.equals(t("logicalFileName"), true) && exact(t("versionMatch"), it.version) },
            { it.logical.isNotEmpty() && it.logical.equals(t("logicalFileName"), true) },
            { m -> expression.isNotEmpty() && listOf(m.expression, m.logical).any { it.isNotEmpty() && (it.equals(expression, true) || glob(expression).matches(it)) } },
            { repo != null && it.modId > 0 && "${it.modId}" == repo["modId"].toString() },
            { it.name.equals(t("description"), true) },
        )
        for (test in tests) mods.filter(test).let { if (it.isNotEmpty()) return it }
        return emptyList()
    }
    private fun exact(want: String, have: String) = want.isNotEmpty() && want.removeSuffix("+prefer").trimStart('>', '=') == have
    private fun glob(g: String) = Regex(g.split('*').joinToString(".*") { p -> p.split('?').joinToString(".") { Regex.escape(it) } }, RegexOption.IGNORE_CASE)

    /** [these] mods, the one that wins a conflict last. A rule that contradicts others is dropped, as there is no right answer. */
    fun order(these: List<NxMod>): List<NxMod> {
        val here = these.associateBy { it.index }
        val next = HashMap<Int, MutableSet<Int>>(); val before = HashMap<Int, Int>()
        for (r in rules) {
            val type = r["type"]
            if (type != "before" && type != "after") continue
            for (a in matching(r["source"])) for (b in matching(r["reference"])) {
                val (first, second) = if (type == "before") a.index to b.index else b.index to a.index
                if (first == second || first !in here || second !in here) continue
                if (next.getOrPut(first) { HashSet() }.add(second)) before[second] = (before[second] ?: 0) + 1
            }
        }
        val ready = PriorityQueue(here.keys.filter { (before[it] ?: 0) == 0 })
        val left = java.util.TreeSet(here.keys)
        val out = ArrayList<NxMod>()
        while (left.isNotEmpty()) {
            val i = ready.poll() ?: left.minWith(compareBy({ before[it] ?: 0 }, { it }))   // a circle: break it at the mod with the fewest rules open
            if (!left.remove(i)) continue
            out += here.getValue(i)
            for (n in next[i].orEmpty()) { before[n] = before.getValue(n) - 1; if (before[n] == 0 && n in left) ready += n }
        }
        return out
    }

    /** One unique folder name per mod, safe in modlist.txt. */
    fun folders(): Map<NxMod, String> {
        val taken = HashSet<String>()
        return mods.associateWith { m ->
            val base = m.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80).trim().ifEmpty { "Mod" }.let { if (it.endsWith("_separator", true)) "$it mod" else it }
            generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { taken.add(it.lowercase()) }
        }
    }

    companion object {
        fun isPlugin(n: String) = n.lowercase().let { it.endsWith(".esp") || it.endsWith(".esm") || it.endsWith(".esl") }
        /** A collection's address: the website's, or an nxm:// link. Returns its short name and revision (0: the newest). */
        fun address(text: String): Pair<String, Int>? = Regex("(?i)^(?:nxm://([a-z0-9]+)|https?://(?:[a-z]+\\.)?nexusmods\\.com/(?:games/)?([a-z0-9]+))/collections/([a-z0-9]+)(?:/revisions/(\\d+))?").find(text.trim())
            ?.takeIf { (it.groupValues[1] + it.groupValues[2]).equals("skyrimspecialedition", true) }?.let { it.groupValues[3].lowercase() to (it.groupValues[4].toIntOrNull() ?: 0) }
    }
}

/** Applies a BSDIFF40 patch, the kind collections carry for files their author edited. */
internal object BsDiff {
    private const val MOST = 512L shl 20
    private fun off(b: ByteArray, at: Int): Long { var y = (b[at + 7].toLong() and 0x7F); for (i in 6 downTo 0) y = y * 256 + (b[at + i].toLong() and 0xFF); return if (b[at + 7].toInt() and 0x80 != 0) -y else y }
    private fun InputStream.full(b: ByteArray, at: Int, n: Int) { var o = 0; while (o < n) { val r = read(b, at + o, n - o); if (r < 0) throw IOException("The patch ends too early"); o += r } }

    fun apply(old: ByteArray, patch: ByteArray): ByteArray {
        if (patch.size < 32 || String(patch, 0, 8, Charsets.US_ASCII) != "BSDIFF40") throw IOException("Not a patch")
        val control = off(patch, 8); val diff = off(patch, 16); val size = off(patch, 24)
        if (control < 0 || diff < 0 || size < 0 || size > MOST || 32 + control + diff > patch.size) throw IOException("The patch is damaged")
        fun part(at: Long, n: Long) = BZip2CompressorInputStream(patch.inputStream(at.toInt(), n.toInt()))
        val c = part(32, control); val d = part(32 + control, diff); val extra by lazy { part(32 + control + diff, patch.size - 32 - control - diff) }
        val out = ByteArray(size.toInt())
        var at = 0; var from = 0L
        val step = ByteArray(24)
        while (at < out.size) {
            c.full(step, 0, 24)
            val add = off(step, 0); val copy = off(step, 8); val seek = off(step, 16)
            if (add < 0 || copy < 0 || at + add + copy > out.size) throw IOException("The patch is damaged")
            d.full(out, at, add.toInt())
            for (i in 0 until add.toInt()) { val o = from + i; if (o >= 0 && o < old.size) out[at + i] = (out[at + i] + old[o.toInt()]).toByte() }
            at += add.toInt(); from += add
            if (copy > 0) extra.full(out, at, copy.toInt())
            at += copy.toInt(); from += seek
        }
        return out
    }
}

/**
 * Installs a collection into [store] as a list [LinkedList] can play: one folder per mod in mods/, and one profile with
 * the order. Each finished mod is written down, so an interrupted or newer install only does what's missing.
 *
 * [plain] says where an unpacked archive without an installer goes (data files by path, others with [ROOT] in front).
 */
internal class NxInstaller(
    private val c: NxCollection, private val selected: List<NxMod>, private val store: File, private val game: File, private val parts: File,
    private val unpack: MjExtractor, private val plain: (File, Boolean) -> Map<String, File>, private val archive: (NxMod) -> File?,
    private val stopped: () -> Boolean = { false }, private val onProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
) {
    private val folders = c.folders()
    private val lists = File(store, "collection")
    private val mods = File(store, "mods")
    /** Things the player should know, in the order they came up. */
    val notes = ArrayList<String>()
    /** Every file name a mod can ask about, lowercased and below Data. */
    private val present = HashSet<String>()
    /** Mods that couldn't be installed this time. */
    val failed = ArrayList<NxMod>()
    private val spelling = c.plugins.associate { it.first.lowercase() to it.first }

    private fun folder(m: NxMod) = File(mods, folders.getValue(m))
    private fun list(m: NxMod) = File(lists, folders.getValue(m) + ".txt")

    private class Line(val path: String, val size: Long, val date: Long, val hash: Long)
    private fun read(f: File): Pair<String, List<Line>>? = runCatching { f.readLines().let { l -> l[0] to l.drop(1).filter { it.isNotEmpty() }.map { val p = it.split('\t', limit = 4); Line(p[3], p[0].toLong(), p[1].toLong(), p[2].toLong()) } } }.getOrNull()

    /** A file that gives way to another mod's keeps its place under this name, which LinkedList passes over. */
    private fun real(f: File) = if (f.isFile) f else File(f.path + HIDDEN)

    private fun done(m: NxMod, record: MjRecord): Boolean {
        val (spec, lines) = read(list(m)) ?: return false
        return spec == m.spec && lines.all { l ->
            val f = real(File(folder(m), l.path))
            f.isFile && (MjRecord.isSettings(l.path) || f.length() == l.size && f.lastModified() == l.date) && (record.rows.isEmpty() || MjRecord.key(f.relativeTo(store).invariantSeparatorsPath) in record.rows)
        }
    }

    /** What still has to be installed. */
    fun todo(): List<NxMod> = MjRecord.of(store).let { r -> selected.filter { !done(it, r) } }

    fun run() {
        val todo = todo()
        lists.mkdirs(); mods.mkdirs()
        // From here on the mods' own notes say what's done: the record is made again at the end.
        todo.forEach { list(it).delete() }
        File(store, MjRecord.NAME).delete()
        val wanted = selected.map { folders.getValue(it).lowercase() }.toSet()
        mods.listFiles().orEmpty().filter { it.name.lowercase() !in wanted }.forEach { it.deleteRecursively(); File(lists, it.name + ".txt").delete(); File(lists, it.name + OLD).delete() }

        File(game, "Data").listFiles().orEmpty().forEach { present += it.name.lowercase() }
        c.plugins.filter { it.second }.forEach { present += it.first.lowercase() }
        val again = todo.toSet()
        selected.filter { it !in again }.forEach { m -> read(list(m))?.second?.forEach { present += it.path.lowercase() } }
        // Phases matter: an installer can ask what earlier mods brought.
        val work = File(store, ".work").apply { deleteRecursively(); mkdirs() }
        for ((i, m) in todo.sortedWith(compareBy({ it.phase }, { it.index })).withIndex()) {
            if (stopped()) throw MjInstaller.Stopped()
            onProgress(i, todo.size, m.name)
            try { one(m, work) } catch (e: MjInstaller.Stopped) { throw e } catch (e: Exception) {
                if ("ENOSPC" in e.message.orEmpty() || "No space left" in e.message.orEmpty()) throw IOException("Internal storage is full. Make room, then carry on.", e)
                // Like Vortex: one bad mod doesn't stop the rest. CHECK ITS FILES and REPAIR try it again.
                failed += m
                notes.add(0, "${m.name} couldn't be installed: ${e.message}")
            }
            work.listFiles()?.forEach { it.deleteRecursively() }
        }
        work.deleteRecursively()
        if (failed.size == selected.size) throw IOException(notes.firstOrNull() ?: "There's nothing in this collection to install")
        giveWay()
        profile()
        record()
    }

    private fun one(m: NxMod, work: File) {
        val from = File(work, "from").apply { mkdirs() }
        val source = if (m.from == "bundle") bundled(m) else archive(m) ?: throw IOException("its download is missing")
        if (source.isDirectory) source.walkTopDown().filter { it.isFile }.forEach { put(it, File(from, MjList.norm(it.relativeTo(source).path)), copy = true) }
        else if (source.extension.lowercase() in LOOSE) put(source, File(from, source.name), copy = true)
        else unpack.extract(source, work, { true }) { n, f ->
            if (stopped()) throw MjInstaller.Stopped()
            if (n.split('/').any { it == ".." || it.isEmpty() || it == "." }) throw IOException("unsafe path in the archive: $n")
            put(f, File(from, n), copy = false)
        }
        val script = from.walkTopDown().any { it.isFile && it.name.equals("skse64_loader.exe", true) }
        var files = when {
            m.files.isNotEmpty() -> copied(m, from)
            else -> null
        } ?: FomodInstallerDetector.moduleConfigFile(from)?.let { chosen(m, it, from) } ?: plain(from, script)
        if (m.inGameFolder && m.files.isEmpty()) files = files.mapKeys { (k, _) -> if (k.startsWith(ROOT)) k else ROOT + k }
        if (files.isEmpty()) notes += "${m.name}: nothing in it to install"
        patch(m, files)

        val out = File(work, "out").apply { mkdirs() }
        val lines = ArrayList<Line>()
        val seen = HashSet<String>()
        val uses = files.values.groupingBy { it }.eachCount()
        for ((to, f) in files.entries.reversed()) {   // the last one to claim a path has it
            val clean = to.removePrefix(ROOT).replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (clean.isEmpty() || ".." in clean) continue
            var path = clean.joinToString("/")
            if (path.substringBefore('/').equals("data", true) && '/' in path) path = path.substringAfter('/')
            else if (to.startsWith(ROOT)) path = "Root/$path"
            if ('/' !in path) path = spelling[path.lowercase()] ?: path
            if (!seen.add(path.lowercase())) continue
            val at = File(out, path)
            put(f, at, copy = uses.getValue(f) > 1)
            lines += Line(path, at.length(), at.lastModified(), XxHash64.of(at))
        }
        val dir = folder(m)
        // Files the game or a mod made in the older version's folder stay: a mod's saved settings, for example.
        val before = read(File(lists, dir.name + OLD))?.second?.map { it.path.lowercase() }?.toSet()
        if (dir.isDirectory && before != null) dir.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(dir).path
            if (rel.removeSuffix(HIDDEN).lowercase() !in before && rel.lowercase() !in seen) put(f, File(out, rel), copy = false)
        }
        dir.deleteRecursively()
        if (!out.renameTo(dir)) throw IOException("couldn't be moved into place")
        val text = lines.joinToString("\n", prefix = m.spec + "\n") { "${it.size}\t${it.date}\t${it.hash}\t${it.path}" }
        File(lists, dir.name + OLD).writeText(text)
        val tmp = File(lists, "new"); tmp.writeText(text)
        if (!tmp.renameTo(list(m))) throw IOException("couldn't be written down")
        lines.forEach { present += it.path.lowercase() }
    }

    private fun put(f: File, to: File, copy: Boolean) {
        to.parentFile?.mkdirs()
        if (copy) f.copyTo(to, overwrite = true) else { to.delete(); if (!f.renameTo(to)) { f.copyTo(to, overwrite = true); f.delete() } }
    }

    private fun below(dir: File, vararg path: String): File? = path.flatMap { it.replace('\\', '/').split('/') }.filter { it.isNotEmpty() }
        .fold(dir as File?) { d, n -> d?.listFiles()?.firstOrNull { it.name.equals(n, true) } }

    private fun bundled(m: NxMod): File = below(parts, "bundled")?.listFiles().orEmpty().let { all ->
        val names = listOf(m.expression, m.logical, m.name).filter { it.isNotBlank() }.map { it.replace('\\', '/').substringAfterLast('/').lowercase() }
        names.firstNotNullOfOrNull { n -> all.firstOrNull { it.name.lowercase() == n || it.nameWithoutExtension.lowercase() == n } }
            ?: names.firstNotNullOfOrNull { n -> all.firstOrNull { n in it.name.lowercase() } }
    } ?: throw IOException("the collection should include it, but doesn't")

    /** The author's copy, file by file. Null when nothing in the archive matches it. */
    private fun copied(m: NxMod, from: File): Map<String, File>? {
        val all = from.walkTopDown().filter { it.isFile }.toList()
        val md5 = if (m.files.any { it.second.isNotEmpty() }) all.associateBy { md5(it) } else emptyMap()
        val xx = if (m.files.any { it.second.isEmpty() }) all.flatMap { f -> XxHash64.of(f).let { h -> listOf(XxHash64.text(h) to f, XxHash64.text(java.lang.Long.reverseBytes(h)) to f) } }.toMap() else emptyMap()
        val out = LinkedHashMap<String, File>(); var gone = 0
        for ((path, a, b) in m.files) { val f = md5[a] ?: xx[b]; if (f == null) gone++ else out[(if (m.inGameFolder) ROOT else "") + path.replace('\\', '/')] = f }
        if (out.isEmpty()) return null
        if (gone > 0) notes += "${m.name}: $gone of ${m.files.size} files aren't in its download"
        return out
    }

    /** Runs the mod's installer with the author's choices, or with what it recommends when there are none. */
    private fun chosen(m: NxMod, config: File, from: File): Map<String, File>? {
        val inst = FomodParser.parse(config, from)
        val scripted = FomodInstallerDetector.hasCSharpInstaller(from)
        if (scripted) notes += "${m.name}: has a scripted installer that only runs on a PC. Its files were put in as they are."
        if (scripted || inst.steps.all { it.groups.isEmpty() } && inst.requiredFiles.isEmpty() && inst.conditionalFileInstalls.isEmpty()) return null
        val flags = HashMap<String, String>()
        val env = environment(inst)
        val on = ArrayList<FomodPlugin>()
        val wanted = m.picked
        fun same(a: String, b: String) = a.trim().equals(b.trim(), true)
        var found = 0
        for (step in inst.steps) for (g in step.groups) {
            val types = g.plugins.map { it.effectiveType(flags, env) }
            val mine = wanted?.filter { same(it.first, step.name) && same(it.second, g.name) }
            val now = when {
                mine == null -> defaults(g.type, types).map { g.plugins[it] }
                else -> g.plugins.filterIndexed { i, p -> mine.any { same(it.third, p.name) } || mine.isNotEmpty() && types[i] == FomodPluginType.REQUIRED }
            }
            found += now.size
            now.forEach { on += it; flags.putAll(it.conditionFlags) }
        }
        if (wanted == null && inst.steps.any { s -> s.groups.any { it.plugins.size > 1 } }) notes += "${m.name}: the author's installer choices aren't on record, so its recommended options were used"
        if (!wanted.isNullOrEmpty() && found < wanted.size) notes += "${m.name}: ${wanted.size - found} of the author's installer choices no longer exist"
        val maps = inst.requiredFiles + on.flatMap { it.files } + inst.conditionalFileInstalls.filter { it.dependencies.evaluate(flags, env) == FomodFactState.TRUE }.flatMap { it.files }
        return place(inst, maps, from)
    }

    private fun defaults(type: FomodGroupType, types: List<FomodPluginType>): List<Int> {
        val good = types.indices.filter { types[it] == FomodPluginType.REQUIRED } + types.indices.filter { types[it] == FomodPluginType.RECOMMENDED }
        val usable = types.indices.filter { types[it] != FomodPluginType.NOT_USABLE }
        return when (type) {
            FomodGroupType.SELECT_EXACTLY_ONE -> good.ifEmpty { usable }.take(1)
            FomodGroupType.SELECT_AT_LEAST_ONE -> good.ifEmpty { usable.take(1) }
            FomodGroupType.SELECT_AT_MOST_ONE -> good.take(1)
            FomodGroupType.SELECT_ANY -> good
        }
    }

    private fun place(inst: FomodInstaller, maps: List<FomodFileMapping>, from: File): Map<String, File> {
        val base = inst.basePath.trim('/')
        val lookup = from.walkTopDown().associateBy { it.relativeTo(from).invariantSeparatorsPath.lowercase() }
        val out = LinkedHashMap<String, File>()
        for (x in maps.withIndex().sortedWith(compareBy({ it.value.priority }, { it.index })).map { it.value }) {
            val clean = x.source.replace('\\', '/').trim('/')
            val src = lookup[(if (base.isEmpty()) clean else "$base/$clean").lowercase()] ?: continue
            val dest = x.destination.replace('\\', '/').trim('/')
            fun add(to: String, f: File) { out.keys.firstOrNull { it.equals(to, true) }?.let(out::remove); out[to] = f }
            if (src.isDirectory) src.walkTopDown().filter { it.isFile }.forEach { f -> val rel = f.relativeTo(src).invariantSeparatorsPath; out[(if (dest.isEmpty()) rel else "$dest/$rel").lowercase()] = f }
            else add(dest.ifEmpty { clean }.lowercase(), src)
        }
        return out
    }

    /** Answers an installer's questions about other files. Each file it names gets a yes or no: an unknown one would count as neither. */
    private fun environment(inst: FomodInstaller): FomodEnvironmentSnapshot {
        val asked = HashSet<String>()
        fun walk(e: FomodDependencyExpression) { e.fileDependencies.forEach { asked += it.file }; e.childGroups.forEach(::walk) }
        inst.conditionalFileInstalls.forEach { walk(it.dependencies) }
        inst.steps.forEach { s -> s.groups.forEach { g -> g.plugins.forEach { p -> p.typePatterns.forEach { walk(it.dependencies) } } } }
        val facts = HashMap<String, Boolean>()
        for (a in asked) { val low = a.replace('\\', '/').trim('/').lowercase(); (low.removePrefix("data/") in present).let { y -> facts[low] = y; facts[low.removePrefix("data/")] = y } }
        present.forEach { facts.putIfAbsent(it, true) }
        val plugins = present.filter { '/' !in it && NxCollection.isPlugin(it) }.toSet()
        val off = c.plugins.filter { !it.second }.map { it.first.lowercase() }.toSet()
        return FomodEnvironmentSnapshot(gameName = "Skyrim Special Edition", gameVersion = VERSION, fileFacts = facts, pluginStateKnown = true, presentPlugins = plugins, activePlugins = plugins - off)
    }

    private fun patch(m: NxMod, files: Map<String, File>) {
        if (m.patches.isEmpty()) return
        val dir = below(parts, "patches", m.name)
        val at = files.entries.associate { it.key.removePrefix(ROOT).replace('\\', '/').lowercase() to it.value }
        for ((path, crc) in m.patches) {
            val f = at[path.replace('\\', '/').lowercase()]
            val diff = dir?.let { below(it, "$path.diff") }
            if (f == null || diff == null) { notes += "${m.name}: the author's change to $path couldn't be made (${if (f == null) "the file isn't there" else "the patch is missing"})"; continue }
            val old = f.readBytes()
            val have = CRC32().apply { update(old) }.value
            if (have != crc.toLongOrNull(16)) { notes += "${m.name}: the author's change to $path doesn't fit the downloaded file"; continue }
            try { f.writeBytes(BsDiff.apply(old, diff.readBytes())) } catch (e: IOException) { notes += "${m.name}: $path: ${e.message}" }
        }
    }

    /** Hides files their mod gives up, but only where another mod has them. */
    private fun giveWay() {
        val have = selected.associateWith { m -> read(list(m))?.second.orEmpty().associateBy { it.path.lowercase() } }
        val count = HashMap<String, Int>()
        have.values.forEach { l -> l.keys.forEach { count[it] = (count[it] ?: 0) + 1 } }
        for (m in selected) {
            val lines = have.getValue(m)
            for (l in lines.values) File(folder(m), l.path).let { f -> File(f.path + HIDDEN).let { h -> if (h.isFile && !f.exists()) h.renameTo(f) } }
            for (g in m.givesWay) {
                val low = g.replace('\\', '/').lowercase().let { if ("/data/" in it) it.substringAfterLast("/data/") else it.removePrefix("data/") }
                val l = lines[low] ?: continue
                if (count.getValue(low) > 1) { File(folder(m), l.path).let { it.renameTo(File(it.path + HIDDEN)) }; count[low] = count.getValue(low) - 1 }
            }
        }
    }

    private fun profile() {
        val ordered = c.order(selected).filter { it !in failed }
        val dir = File(store, "profiles/$PROFILE").apply { mkdirs() }
        File(dir, "modlist.txt").writeText(ordered.reversed().joinToString("\n", postfix = "\n") { "+" + folders.getValue(it) })
        val files = LinkedHashMap<String, File>()
        for (m in ordered) folder(m).listFiles().orEmpty().filter { it.isFile && NxCollection.isPlugin(it.name) }.forEach { files[it.name.lowercase()] = it }
        File(dir, "plugins.txt").writeText(sort(files).joinToString("\r\n", postfix = "\r\n") { (n, on) -> (if (on) "*" else "") + n })
        tweaks(dir)
        File(store, "overwrite").mkdirs()
    }

    /** The author's order, then plugins it doesn't have; masters first, and each plugin after the ones it needs. */
    private fun sort(files: Map<String, File>): List<Pair<String, Boolean>> {
        val known = c.plugins.withIndex().associate { it.value.first.lowercase() to it.index }
        val heads = files.mapValues { head(it.value) }
        fun master(n: String) = heads.getValue(n).first || !n.endsWith(".esp")
        val start = files.keys.sortedWith(compareBy({ known[it] ?: Int.MAX_VALUE }, { !master(it) }, { it })).withIndex().associate { it.value to it.index }
        val needs = files.keys.associateWith { n -> (heads.getValue(n).second + if (n in known) emptyList() else c.after[n].orEmpty()).filter { it in files && it != n }.toMutableSet() }
        val users = HashMap<String, MutableList<String>>(); needs.forEach { (n, l) -> l.forEach { users.getOrPut(it) { ArrayList() } += n } }
        val by = compareBy<String>({ !master(it) }, { start.getValue(it) })
        val ready = PriorityQueue(by).apply { addAll(needs.filter { it.value.isEmpty() }.keys) }
        val left = LinkedHashSet(start.keys); val out = ArrayList<String>()
        while (left.isNotEmpty()) {
            val n = ready.poll() ?: left.minWith(by)
            if (!left.remove(n)) continue
            out += n
            users[n].orEmpty().forEach { u -> needs.getValue(u).let { it.remove(n); if (it.isEmpty() && u in left) ready += u } }
        }
        val on = c.plugins.associate { it.first.lowercase() to it.second }
        return out.map { files.getValue(it).name to (on[it] ?: true) }
    }

    /** Whether a plugin is a master file, and the masters it needs. */
    private fun head(f: File): Pair<Boolean, List<String>> = runCatching {
        f.inputStream().buffered().use { i ->
            val h = ByteArray(24); if (i.read(h) != 24 || String(h, 0, 4, Charsets.US_ASCII) != "TES4") return false to emptyList()
            val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN); val flags = b.getInt(8)
            val data = ByteArray(b.getInt(4).coerceIn(0, 1 shl 20)); var at = 0
            while (at < data.size) { val n = i.read(data, at, data.size - at); if (n < 0) break; at += n }
            val d = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN); val masters = ArrayList<String>(); var o = 0
            while (o + 6 <= at) { val n = d.getShort(o + 4).toInt() and 0xFFFF; if (String(data, o, 4, Charsets.US_ASCII) == "MAST" && o + 6 + n <= at) masters += String(data, o + 6, n, Charsets.ISO_8859_1).trimEnd('\u0000').lowercase(); o += 6 + n }
            (flags and 1 != 0) to masters
        }
    }.getOrDefault(false to emptyList())

    /**
     * The collection's INI changes, "Name [Skyrim.ini].ini". They go into SkyrimCustom.ini, which the game reads over
     * Skyrim.ini, so the player's own file stays. Changes to SkyrimPrefs.ini are left out: the launcher sets those.
     */
    private fun tweaks(dir: File) {
        val sections = LinkedHashMap<String, LinkedHashMap<String, String>>(); val spelled = HashMap<String, String>()
        var prefs = 0
        for (f in below(parts, "Ini Tweaks")?.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith("(optional)", true) }.sortedBy { it.name.lowercase() }) {
            if (f.name.contains("[SkyrimPrefs.ini]", true)) { prefs++; continue }
            var section = ""
            for (line in f.readText(Charsets.ISO_8859_1).lines().map { it.trim() }) when {
                line.startsWith("[") && line.endsWith("]") -> { section = line.drop(1).dropLast(1).trim(); spelled.putIfAbsent(section.lowercase(), section) }
                '=' in line && !line.startsWith(";") && !line.startsWith("#") && section.isNotEmpty() -> sections.getOrPut(section.lowercase()) { LinkedHashMap() }[line.substringBefore('=').trim().lowercase()] = line.substringBefore('=').trim() + "=" + line.substringAfter('=').trim()
            }
        }
        val to = File(dir, "SkyrimCustom.ini")
        if (sections.isEmpty()) to.delete() else to.writeText(sections.entries.joinToString("\r\n\r\n", postfix = "\r\n") { (s, v) -> "[${spelled[s]}]\r\n" + v.values.joinToString("\r\n") }, Charsets.ISO_8859_1)
        if (prefs > 0) notes += "The collection's graphics settings (SkyrimPrefs.ini) aren't used: the launcher's Graphics setting decides those"
    }

    private fun record() {
        val r = MjRecord.of(store); r.rows.clear()
        for (m in selected) for (l in read(list(m))?.second.orEmpty()) {
            val name = if (File(folder(m), l.path).isFile) l.path else l.path + HIDDEN
            r.rows[MjRecord.key("mods/${folders[m]}/$name")] = MjRecord.Row(l.hash, l.hash, l.size, l.date)
        }
        r.save()
    }

    companion object {
        const val ROOT = "<root>/"
        const val PROFILE = "Default"
        private const val VERSION = "1.7.104"
        private const val HIDDEN = ".mohidden"
        private const val OLD = ".old"
        private val LOOSE = setOf("esp", "esm", "esl", "bsa", "dll", "ini", "exe")
        fun md5(f: File): String {
            val d = MessageDigest.getInstance("MD5"); val b = ByteArray(1 shl 18)
            f.inputStream().use { i -> while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
