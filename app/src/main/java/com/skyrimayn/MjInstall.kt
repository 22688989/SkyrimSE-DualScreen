package com.skyrimayn

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Properties
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile

/** Where an archive comes from. [type] is Wabbajack's name for the site: Nexus, Http, GameFileSource... */
internal class MjSource(val type: String, private val fields: Map<String, Any?>) {
    fun text(key: String) = fields[key] as? String ?: ""
    fun long(key: String) = text(key).toLongOrNull() ?: 0L
    @Suppress("UNCHECKED_CAST") fun list(key: String) = (fields[key] as? List<String?>).orEmpty().filterNotNull()
}
/** [md5] is for files that aren't known by xxHash (Nexus collections, where [hash] is only a number for the file): the MD5, or empty when only the size can be checked. */
internal class MjArchive(val hash: Long, val name: String, val size: Long, val source: MjSource, val md5: String? = null) {
    val isGameFile get() = source.type == "GameFileSource"
    val gamePath get() = source.text("GameFile").replace('\\', '/')
}

internal enum class MjKind { PLAIN, PATCHED, TEXTURE, INLINE, REMAPPED }
/** One file the list installs. [path] leads to it inside the archive, through archives in archives. */
internal class MjFile(
    val kind: MjKind, val to: String, val hash: Long, val size: Long,
    val archive: Long = 0, val path: List<String> = emptyList(), val data: String = "", val sourceHash: Long = 0,
    val width: Int = 0, val height: Int = 0, val mips: Int = 0,
)
internal class MjBsa(val to: String, val size: Long, val id: String, val version: Int, val flags: Int, val fileFlags: Int, val files: List<Pair<String, Boolean>>, val hash: Long = 0)
internal class MjMerge(val to: String, val hash: Long, val size: Long, val patch: String, val sources: List<String>)

/**
 * A .wabbajack file, cut down to what the game needs: the mods any profile uses, the profiles, overwrite and the
 * list's own game folder. Mod Organizer itself and the PC tools a list brings are left out, and so are their downloads.
 * Read twice, piece by piece: first for the profiles, then for the files.
 */
internal class MjList(val file: File, /** Also the mods that every profile has switched off. */ private val everything: Boolean = false) {
    var name = ""; private set
    var version = ""; private set
    var gameType = ""; private set
    var author = ""; private set
    var description = ""; private set
    var readme = ""; private set
    var website = ""; private set
    var community = ""; private set
    var adult = false; private set
    /** The Skyrim the list was made with; null when it takes nothing from the game. */
    var madeFor: String? = null; private set
    /** Some lists keep Mod Organizer and everything else in a folder of their own ("files/"): it's left off all paths. */
    private var base = ""
    val archives = HashMap<Long, MjArchive>()
    val files = ArrayList<MjFile>()
    val bsas = ArrayList<MjBsa>()
    val merges = ArrayList<MjMerge>()
    /** Files of the list's own game folder that are the player's own files: checked, never copied. */
    val ownFiles = ArrayList<MjArchive>()
    /** "Stock Game" or similar, which can be a folder in a folder; null when the list uses the player's folder. */
    var stock: String? = null; private set

    init {
        ZipFile(file).use { zip ->
            val profiles = ArrayList<String>()
            val used = HashSet<String>()
            val allBsas = ArrayList<MjBsa>()
            val allMerges = ArrayList<MjMerge>()
            var atTop = false
            val paths = HashSet<String>()
            parse(zip) { d -> d["To"]?.let { norm(it as String) }?.let { if (it.endsWith("/modorganizer.ini") && it.count { c -> c == '/' } == 1) base = it.substringBefore('/') + "/" else if (it == "modorganizer.ini") atTop = true } }
            if (atTop) base = ""
            parse(zip) { d ->
                val to = inBase(d["To"] as? String ?: return@parse) ?: return@parse
                val low = norm(to)
                if (low.endsWith("/" + LinkedList.SKSE_LOADER)) paths += low else low.substringBefore('/', "").takeIf { it.isNotEmpty() }?.let { paths += "$it/" }
                when (type(d)) {
                    "InlineFile", "RemappedInlineFile" -> {
                        if (low == "modorganizer.ini") stock = stockName(zip.text(d["SourceDataID"] as String), base)
                        if (low.startsWith("profiles/") && low.endsWith("/modlist.txt") && low.count { it == '/' } == 2) {
                            profiles += to
                            zip.text(d["SourceDataID"] as String).lines().let { l -> LinkedList.enabledMods(l) + if (everything) LinkedList.disabledMods(l) else emptyList() }.mapTo(used) { it.lowercase() }
                        }
                    }
                    "CreateBSA" -> allBsas += bsa(d, to)
                    "MergedPatch" -> allMerges += MjMerge(to, hash(d["Hash"]), long(d["Size"]), d["PatchID"] as String,
                        (d["Sources"] as List<*>).map { (it as Map<*, *>)["RelativePath"] as String }.map { inBase(it) ?: it })
                }
            }
            if (profiles.isEmpty() || used.isEmpty()) throw IOException("This list isn't made with Mod Organizer, so it can't be played here")
            val stockLow = stock?.lowercase()
            val gameFolders = LinkedList.gameFolders(paths.asSequence(), stockLow)
            fun needed(low: String): Boolean {
                if (low.endsWith(".mohidden")) return false
                if (stockLow != null && low.startsWith("$stockLow/")) return low.removePrefix("$stockLow/") !in LinkedList.SKIP_ROOT
                if (gameFolders.any { low.startsWith("$it/") }) return true
                return when (low.substringBefore('/')) {
                    "modorganizer.ini", "profiles", "overwrite" -> true
                    "mods" -> low.split('/', limit = 3).let { it.size == 3 && it[1] in used }
                    else -> false
                }
            }
            merges += allMerges.filter { needed(norm(it.to)) }
            val extra = merges.flatMapTo(HashSet()) { m -> m.sources.map(::norm) }
            bsas += allBsas.filter { norm(it.to).let { p -> needed(p) || p in extra } }
            val ids = bsas.mapTo(HashSet()) { it.id.lowercase() }
            parse(zip) { d ->
                val to = inBase(d["To"] as? String ?: return@parse) ?: return@parse
                val low = norm(to)
                if (low.split('/').any { it == ".." || it.isEmpty() }) throw IOException("Unsafe path in the list: $to")
                val wanted = if (low.startsWith("$TEMP/")) low.split('/')[1] in ids else needed(low) || low in extra
                if (!wanted) return@parse
                val from = (d["ArchiveHashPath"] as? List<*>)?.map { it as String }
                val archive = from?.let { hash(it[0]) } ?: 0L
                val inside = from?.drop(1).orEmpty()
                val h = hash(d["Hash"]); val size = long(d["Size"])
                when (type(d)) {
                    "FromArchive" -> {
                        val a = archives[archive]
                        if (stockLow != null && inside.isEmpty() && a != null && a.isGameFile && low == "$stockLow/${a.gamePath.lowercase()}") ownFiles += a
                        else files += MjFile(MjKind.PLAIN, to, h, size, archive, inside, sourceHash = h)
                    }
                    "PatchedFromArchive" -> files += MjFile(MjKind.PATCHED, to, h, size, archive, inside, d["PatchID"] as String, hash(d["FromHash"]))
                    "TransformedTexture" -> (d["ImageState"] as Map<*, *>).let { i ->
                        files += MjFile(MjKind.TEXTURE, to, h, size, archive, inside, width = long(i["Width"]).toInt(), height = long(i["Height"]).toInt(), mips = long(i["MipLevels"]).toInt())
                    }
                    "InlineFile" -> files += MjFile(MjKind.INLINE, to, h, size, data = d["SourceDataID"] as String)
                    "RemappedInlineFile" -> files += MjFile(MjKind.REMAPPED, to, h, size, data = d["SourceDataID"] as String)
                    "CreateBSA", "MergedPatch", "ArchiveMeta", "PropertyFile" -> {}
                    else -> throw IOException("This list uses something this app doesn't know: ${type(d)}")
                }
            }
            madeFor = archives.values.firstOrNull { it.isGameFile && it.source.text("Game").equals("SkyrimSpecialEdition", true) }?.source?.text("GameVersion")?.takeIf { it.isNotEmpty() }
            val need = files.mapTo(HashSet()) { it.archive }
            archives.keys.retainAll(need)
            (need - archives.keys - 0L).firstOrNull()?.let { throw IOException("The list's file is incomplete") }
        }
    }

    /** [to] without the list's own top folder; null for what's outside it. BSA parts are never in it. */
    private fun inBase(to: String): String? = if (base.isEmpty() || norm(to).startsWith("$TEMP/")) to else if (norm(to).startsWith(base)) to.replace('\\', '/').trim('/').substringAfter('/') else null
    val baseFolder get() = base.trimEnd('/')

    private fun parse(zip: ZipFile, directive: (Map<*, *>) -> Unit) {
        val entry = zip.getEntry("modlist") ?: zip.getEntry("modlist.json") ?: throw IOException("Not a Wabbajack list")
        zip.getInputStream(entry).bufferedReader().use { r ->
            val j = JsonPull(r)
            j.obj { key ->
                when (key) {
                    "Name" -> name = j.str().orEmpty()
                    "Version" -> version = j.str().orEmpty()
                    "GameType" -> gameType = j.str().orEmpty()
                    "Author" -> author = j.str().orEmpty()
                    "Description" -> description = j.str().orEmpty()
                    "Readme" -> readme = j.str().orEmpty()
                    "Website" -> website = j.str().orEmpty()
                    "Community" -> community = j.str().orEmpty()
                    "IsNSFW" -> adult = j.value().toString() == "true"
                    "Archives" -> j.arr { val a = j.value() as Map<*, *>; archive(a).let { archives.putIfAbsent(it.hash, it) } }
                    "Directives" -> j.arr { directive(j.value() as Map<*, *>) }
                    else -> j.skip()
                }
            }
        }
    }

    private fun bsa(d: Map<*, *>, to: String): MjBsa {
        val s = d["State"] as Map<*, *>
        if ("BSAState" !in type(s)) return MjBsa(to, 0, d["TempID"] as String, 0, 0, 0, emptyList())   // another game's kind
        return MjBsa(to, long(d["Size"]), d["TempID"] as String, long(s["Version"]).toInt(), long(s["ArchiveFlags"]).toInt(), long(s["FileFlags"]).toInt(),
            (d["FileStates"] as List<*>).map { it as Map<*, *> }.map { (it["Path"] as String) to (it["FlipCompression"] == "true") }, hash(d["Hash"]))
    }

    companion object {
        const val TEMP = "temp_bsa_files"
        fun norm(p: String) = p.replace('\\', '/').trim('/').lowercase()
        fun type(m: Map<*, *>) = (m["\$type"] as? String).orEmpty().substringBefore(',').trim()
        fun hash(v: Any?) = (v as? String)?.takeIf { it.isNotEmpty() }?.let(XxHash64::parse) ?: 0L
        fun long(v: Any?) = (v as? String)?.toLongOrNull() ?: 0L
        @Suppress("UNCHECKED_CAST") fun archive(a: Map<*, *>): MjArchive {
            val s = a["State"] as Map<String, Any?>
            return MjArchive(hash(a["Hash"]), a["Name"] as? String ?: "", long(a["Size"]), MjSource(type(s).substringBefore('+').removeSuffix("Downloader"), s))
        }
        fun ZipFile.text(id: String) = getInputStream(getEntry(id) ?: throw IOException("The list's file is incomplete")).use { it.readBytes() }.toString(Charsets.UTF_8)
        fun stockName(ini: String, base: String = ""): String? = ini.lines().firstOrNull { it.trimStart().startsWith("gamePath", true) && it.substringBefore('=').trim().equals("gamePath", true) }
            ?.substringAfter('=')?.trim()?.takeIf { "MO2_PATH_MAGIC" in it }?.removeSurrounding("@ByteArray(", ")")?.substringAfter("||--}")
            ?.replace('\\', '/')?.split('/')?.filter { it.isNotEmpty() }?.joinToString("/")?.let { if (base.isNotEmpty() && it.startsWith(base, true)) it.substring(base.length) else it }
            ?.takeIf { it.isNotEmpty() && "{--" !in it && ".." !in it }
    }
}

/** Where a list's files go. Keeps one spelling per folder: lists mix "Textures" and "textures", which the app's storage would keep apart. */
internal class MjPaths(list: MjList) {
    private val folders = HashMap<String, String>()
    init {
        list.files.forEach { add(it.to) }; list.bsas.forEach { add(it.to) }; list.merges.forEach { add(it.to) }
        list.stock?.let { add("$it/Data/x") }
    }
    private fun add(to: String) {
        val parts = to.replace('\\', '/').trim('/').split('/')
        if (parts[0].equals(MjList.TEMP, true)) return
        var low = ""; var real = ""
        for (p in parts.dropLast(1)) { low += p.lowercase() + "/"; real = folders.getOrPut(low) { real + p + "/" } }
    }
    fun dest(store: File, to: String): File {
        val low = MjList.norm(to)
        if (low.startsWith(MjList.TEMP + "/")) return File(store, low)
        val p = to.replace('\\', '/').trim('/')
        return File(store, folders[low.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }].orEmpty() + p.substringAfterLast('/'))
    }
}

/** Unpacks the wanted entries of one archive, one at a time: [sink] gets the entry's name and a temporary file it may move. */
internal fun interface MjExtractor { fun extract(archive: File, work: File, wanted: (String) -> Boolean, sink: (String, File) -> Unit) }

/** Zip and BSA here; 7z, RAR and unusual zips go to [other] (libarchive on the device). */
internal class MjUnpack(private val other: MjExtractor) : MjExtractor {
    override fun extract(archive: File, work: File, wanted: (String) -> Boolean, sink: (String, File) -> Unit) {
        val tmp = File(work, "entry")
        if (BsaArchive.isBsa(archive)) {
            java.io.RandomAccessFile(archive, "r").use { f ->
                val index = BsaArchive.read(f)
                for (e in index.files) if (wanted(MjList.norm(e.path))) { tmp.writeBytes(BsaArchive.extract(f, index, e)); sink(MjList.norm(e.path), tmp) }
            }
            return
        }
        val magic = ByteArray(4).also { b -> archive.inputStream().use { it.read(b) } }
        if (magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) {
            val given = HashSet<String>()
            try {
                ZipFile(archive).use { zip ->
                    for (e in zip.entries()) {
                        val n = MjList.norm(e.name)
                        if (e.isDirectory || !wanted(n)) continue
                        zip.getInputStream(e).use { i -> tmp.outputStream().use { o -> i.copyTo(o, 1 shl 18) } }
                        given += n
                        sink(n, tmp)
                    }
                }
            } catch (e: Exception) {
                if (e !is java.util.zip.ZipException && e !is IllegalArgumentException) throw e
                other.extract(archive, work, { it !in given && wanted(it) }, sink)
            }
            return
        }
        other.extract(archive, work, wanted, sink)
    }
}

/**
 * Installs a list from its downloaded archives into [store]. Can be stopped and run again: archives that are done are
 * written down, and checked against the files on disk before they're skipped.
 */
internal class MjInstaller(
    private val list: MjList, private val store: File, private val game: File, private val downloads: String,
    private val unpack: MjExtractor, private val source: (MjArchive) -> File?,
    private val stopped: () -> Boolean = { false }, private val paths: MjPaths = MjPaths(list), private val onProgress: (Long, Long, String) -> Unit = { _, _, _ -> },
    /** TEXTURE SIZE: textures larger than this on either side are shrunk while they're written. 0: kept as they are. */
    private val textureLimit: Int = 0,
) {
    private val journal = File(store, "modjack-progress.txt")
    private val finished = HashSet<String>()
    private val byArchive = list.files.filter { it.archive != 0L }.groupBy { it.archive }
    private val bsaOf = HashMap<String, MjBsa>().also { m -> list.bsas.forEach { m[it.id.lowercase()] = it } }
    /** Archives each BSA still waits for. */
    private val waiting = HashMap<MjBsa, HashSet<Long>>()
    private val order: List<Long>

    init {
        for (b in list.bsas) waiting[b] = HashSet()
        for ((a, items) in byArchive) for (f in items) bsaFor(f)?.let { waiting.getValue(it) += a }
        // Archives that go into the same BSA together, so its loose files can be removed as early as possible.
        order = (list.bsas.flatMap { waiting.getValue(it) } + byArchive.keys).distinct()
    }

    private fun bsaFor(f: MjFile) = MjList.norm(f.to).let { if (it.startsWith(MjList.TEMP + "/")) bsaOf[it.split('/')[1]] else null }

    private fun dest(to: String) = paths.dest(store, to)

    /** Space used at the fullest moment, counting the loose files of archives still being built. */
    fun peakBytes(): Long {
        val loose = HashMap<MjBsa, Long>()
        for (f in list.files) bsaFor(f)?.let { loose[it] = (loose[it] ?: 0L) + f.size }
        var now = list.files.filter { it.archive == 0L }.sumOf { it.size } + list.merges.sumOf { it.size }
        var peak = now
        val left = HashMap(waiting.mapValues { HashSet(it.value) })
        for (a in order) {
            now += byArchive.getValue(a).sumOf { it.size }
            for (b in left.filter { it.value.remove(a) && it.value.isEmpty() }.keys) {
                peak = maxOf(peak, now + b.size)
                now += b.size - (loose[b] ?: 0L)
            }
            peak = maxOf(peak, now)
        }
        return peak
    }

    private val total = byArchive.values.sumOf { l -> l.sumOf { it.size } }
    private val done = AtomicLong()

    /** [onInstalled] runs when every file is in place, before the notes needed to carry on are thrown away. */
    fun run(threads: Int = 3, onInstalled: () -> Unit = {}) {
        store.mkdirs()
        if (journal.isFile) finished += journal.readLines()
        val work = File(store, "modjack-work").apply { deleteRecursively(); mkdirs() }
        ZipFile(list.file).use { zip ->
            for (f in list.files) if (f.kind == MjKind.INLINE || f.kind == MjKind.REMAPPED) { check(); inline(zip, f) }
            val pool = Executors.newFixedThreadPool(threads)
            try {
                val jobs = order.map { a ->
                    pool.submit {
                        check()
                        val items = byArchive.getValue(a)
                        if (!isDone(a, items)) {
                            val dir = File(work, java.lang.Long.toHexString(a)).apply { mkdirs() }
                            installArchive(zip, list.archives.getValue(a), items, dir)
                            dir.deleteRecursively()
                            note("A" + XxHash64.text(a))
                        }
                        onProgress(done.addAndGet(items.sumOf { it.size }), total, list.archives.getValue(a).name)
                        val ready = synchronized(waiting) { waiting.filter { it.value.remove(a) && it.value.isEmpty() }.keys.toList() }
                        ready.forEach(::buildBsa)
                    }
                }
                for (j in jobs) j.get()
                waiting.filter { it.value.isEmpty() }.keys.forEach(::buildBsa)   // any made of the list's own files only
            } catch (e: java.util.concurrent.ExecutionException) {
                pool.shutdownNow()
                throw e.cause ?: e
            } finally {
                pool.shutdownNow()
                pool.awaitTermination(10, java.util.concurrent.TimeUnit.MINUTES)
            }
            for (m in list.merges) { check(); merge(zip, m, work) }
        }
        work.deleteRecursively()
        File(store, MjList.TEMP).deleteRecursively()
        File(store, "mods").mkdirs()
        list.stock?.let { LinkedList.writeOwnFiles(store, list.ownFiles.map { f -> f.gamePath }) }
        list.stock?.let { dest("$it/Data/x").parentFile?.mkdirs() }   // what marks it as the list's game folder
        onInstalled()
        journal.delete()
    }

    class Stopped : IOException("Stopped")
    private fun check() { if (stopped() || Thread.currentThread().isInterrupted) throw Stopped() }
    private fun note(line: String) = synchronized(finished) { finished += line; java.io.FileOutputStream(journal, true).use { it.write("$line\n".toByteArray()); it.fd.sync() } }
    private fun noted(line: String) = synchronized(finished) { line in finished }

    private fun isDone(a: Long, items: List<MjFile>) = noted("A" + XxHash64.text(a)) && items.all { f ->
        bsaFor(f)?.let { bsaDone(it) } == true || dest(f.to).let { if (f.kind == MjKind.TEXTURE || shrinks(f.to)) it.length() > 0 else it.isFile && it.length() == f.size }
    }
    /** A texture that TEXTURE SIZE may have made smaller, so its size and hash can differ from the list's. */
    private fun shrinks(to: String) = textureLimit > 0 && to.endsWith(".dds", true)

    private fun bsaDone(b: MjBsa) = noted("B" + b.to) && dest(b.to).isFile

    private fun inline(zip: ZipFile, f: MjFile) {
        if (bsaFor(f)?.let(::bsaDone) == true) return
        val bytes = open(zip, f.data).use { it.readBytes() }
        val out = if (f.kind == MjKind.INLINE) {
            val name = MjList.norm(f.to).substringAfterLast('/')
            if (XxHash64.of(bytes) != f.hash && name != "modlist.txt" && name != "skyrimprefs.ini") throw IOException("${f.to} in the list's file is damaged")
            bytes
        } else {
            var t = bytes.toString(Charsets.UTF_8)
            for ((tag, path) in listOf("GAME" to game.path, "MO2" to store.path, "DOWNLOAD" to downloads)) {
                val win = "Z:" + path.replace('/', '\\')
                t = t.replace("{--||${tag}_PATH_MAGIC_BACK||--}", win).replace("{--||${tag}_PATH_MAGIC_DOUBLE_BACK||--}", win.replace("\\", "\\\\"))
                    .replace("{--||${tag}_PATH_MAGIC_FORWARD||--}", win.replace('\\', '/'))
                if (tag == "MO2" && list.baseFolder.isNotEmpty()) for (sep in listOf("\\\\", "\\", "/")) {
                    val top = if (sep == "/") win.replace('\\', '/') else win.replace("\\", sep)
                    t = t.replace("$top$sep${list.baseFolder}$sep", "$top$sep", ignoreCase = true)
                }
            }
            t.toByteArray()
        }
        dest(f.to).apply { parentFile?.mkdirs() }.writeBytes(out)
    }

    private fun open(zip: ZipFile, id: String): InputStream = zip.getInputStream(zip.getEntry(id) ?: throw IOException("The list's file is incomplete"))

    private fun installArchive(zip: ZipFile, a: MjArchive, items: List<MjFile>, work: File) {
        val file = source(a) ?: throw IOException("${a.name} isn't downloaded")
        try {
            val (whole, inside) = items.partition { it.path.isEmpty() }
            place(zip, file, whole, mayMove = false)
            if (inside.isNotEmpty()) unpackInto(zip, file, inside, 0, work)
        } catch (e: Stopped) { throw e } catch (e: Exception) { throw IOException("${a.name}: ${e.message}", e) }
    }

    private fun unpackInto(zip: ZipFile, archive: File, items: List<MjFile>, depth: Int, work: File) {
        val wanted = items.groupByTo(HashMap()) { MjList.norm(it.path[depth]) }
        fun give(tmp: File, for_: List<MjFile>) {
            check()
            val (here, deeper) = for_.partition { it.path.size == depth + 1 }
            place(zip, tmp, here, mayMove = deeper.isEmpty())
            if (deeper.isNotEmpty()) {
                // Kept out of the way: the entry's own contents are unpacked under the same name.
                val sub = File(work, "in").apply { mkdirs() }
                val inner = File(work, "inner")
                inner.delete(); if (!tmp.renameTo(inner)) tmp.copyTo(inner, overwrite = true)
                unpackInto(zip, inner, deeper, depth + 1, sub)
                inner.delete()
            }
        }
        unpack.extract(archive, work, { it in wanted }) { name, tmp -> wanted.remove(name)?.let { give(tmp, it) } }
        if (wanted.isEmpty()) return
        // Names in old archives can be in any alphabet and come out differently here: find those files by content.
        val byHash = HashMap<Long, String>()
        for ((name, l) in wanted) l.firstOrNull { it.path.size == depth + 1 && it.sourceHash != 0L }?.let { byHash[it.sourceHash] = name }
        if (byHash.isNotEmpty()) unpack.extract(archive, work, { n -> wanted.isNotEmpty() && n.any { it.code > 126 } }) { _, tmp ->
            byHash.remove(XxHash64.of(tmp))?.let { wanted.remove(it) }?.let { give(tmp, it) }
        }
        if (wanted.isNotEmpty()) throw IOException("has no ${wanted.keys.first()}")
    }

    private fun place(zip: ZipFile, from: File, items: List<MjFile>, mayMove: Boolean) {
        if (items.isEmpty()) return
        val plainHash by lazy(LazyThreadSafetyMode.NONE) { XxHash64.of(from) }
        // Moved last: the others still need to read it.
        val sorted = items.sortedBy { it.kind == MjKind.PLAIN }
        for ((i, f) in sorted.withIndex()) {
            val to = dest(f.to).apply { parentFile?.mkdirs() }
            when (f.kind) {
                MjKind.PATCHED -> {
                    OctoDelta.apply(from, open(zip, f.data), to)
                    if (XxHash64.of(to) != f.hash) throw IOException("${f.to} didn't come out right")
                }
                MjKind.TEXTURE -> Dds.fit(from, to, f.width, f.height, f.mips)
                else -> {
                    if (plainHash != f.hash) throw IOException("${f.to} isn't the file the list expects")
                    to.delete()
                    if (!(mayMove && i == sorted.lastIndex && from.renameTo(to))) from.inputStream().use { s -> to.outputStream().use { o -> s.copyTo(o, 1 shl 18) } }
                }
            }
            // Also the textures that go into an archive the list builds: they're written here first.
            if (shrinks(f.to)) Dds.cap(to, textureLimit)
        }
    }

    @Synchronized private fun buildBsa(b: MjBsa) {
        if (bsaDone(b)) return
        check()
        if (b.version == 0) throw IOException("${b.to}: a kind of archive Skyrim SE doesn't use")
        onProgress(done.get(), total, b.to.replace('\\', '/').substringAfterLast('/'))
        val base = File(store, "${MjList.TEMP}/${b.id.lowercase()}")
        val inputs = b.files.map { (p, flip) -> BsaArchive.Input(p, flip, File(base, MjList.norm(p)).also { if (!it.isFile) throw IOException("${b.to} is missing $p") }) }
        val to = dest(b.to).apply { parentFile?.mkdirs() }
        try { BsaArchive.write(to, b.version, b.flags, b.fileFlags, inputs) } catch (e: BsaArchive.TooBig) { BsaArchive.write(to, b.version, b.flags, b.fileFlags, inputs, depth = 1024) }
        note("B" + b.to)
        base.deleteRecursively()
    }

    private fun merge(zip: ZipFile, m: MjMerge, work: File) {
        val joined = File(work, "merge")
        joined.outputStream().use { o -> m.sources.forEach { s -> dest(s).inputStream().use { it.copyTo(o) } } }
        val to = dest(m.to).apply { parentFile?.mkdirs() }
        OctoDelta.apply(joined, open(zip, m.patch), to)
        joined.delete()
        if (XxHash64.of(to) != m.hash) throw IOException("${m.to} didn't come out right")
    }
}

/** Remembers the hash of files already checked, by path, size and date: hashing 100 GB again on every start takes an hour. */
internal class MjHashes(private val file: File) {
    private val known = Properties().also { p -> if (file.isFile) runCatching { file.reader().use(p::load) } }
    private fun key(f: File) = "${f.path}|${f.length()}|${f.lastModified()}"
    /** What's known about [f], also from before its folder was renamed (see [MjFolder]): reading tens of GB again takes long. */
    private fun recall(f: File, more: String = "") = known.getProperty(key(f) + more) ?: known.getProperty(key(f).replace("/${MjFolder.NAME}/", "/${MjFolder.OLD}/") + more)
    @Synchronized private fun get(f: File) = recall(f)
    @Synchronized fun put(f: File, hash: Long) { known.setProperty(key(f), XxHash64.text(hash)); file.parentFile?.mkdirs(); file.appendText(line(key(f), XxHash64.text(hash))) }
    private fun line(k: String, v: String) = java.io.StringWriter().also { w -> Properties().apply { setProperty(k, v) }.store(w, null) }.toString().lines().filter { it.isNotBlank() && !it.startsWith("#") }.joinToString("\n", postfix = "\n")
    fun of(f: File): Long = get(f)?.let(XxHash64::parse) ?: XxHash64.of(f).also { put(f, it) }
    @Synchronized private fun putMd5(f: File, v: String) { known.setProperty(key(f) + "|md5", v); file.parentFile?.mkdirs(); file.appendText(line(key(f) + "|md5", v)) }
    private fun md5(f: File): String = synchronized(this) { recall(f, "|md5") } ?: NxInstaller.md5(f).also { putMd5(f, it) }
    fun matches(f: File, a: MjArchive) = f.isFile && (f.length() == a.size || a.md5 != null && a.size <= 0 && f.length() > 0) &&
        when { a.md5 == null -> of(f) == a.hash; a.md5.isEmpty() -> true; else -> md5(f) == a.md5 }
}

/** The downloads' own folder at the top of a storage. Lowercase and without spaces, so no script or link has to quote it. */
internal object MjFolder {
    const val NAME = "modjack_downloads"
    /** Its name in the first builds. */
    const val OLD = "ModJack downloads"

    /** Gives an old folder in [root] the new name, with everything in it. Nothing is copied, replaced or lost. */
    fun rename(root: File) {
        val old = File(root, OLD)
        if (!old.isDirectory) return
        val new = File(root, NAME)
        if (!new.exists() && old.renameTo(new)) return
        // Both are there: what the new one doesn't have moves over. The old one goes only when it's empty.
        if (new.isDirectory) { old.listFiles().orEmpty().forEach { f -> File(new, f.name).let { if (!it.exists()) f.renameTo(it) } }; old.delete() }
    }
    /** The folder for new downloads: the old one only if it couldn't be renamed. */
    fun of(root: File) = File(root, OLD).takeIf { it.isDirectory && !File(root, NAME).isDirectory } ?: File(root, NAME)
    /** Where a remembered [path] is now. */
    fun now(path: String) = if ("/$OLD" !in path || File(path).exists()) path else path.replace("/$OLD", "/$NAME")
}
