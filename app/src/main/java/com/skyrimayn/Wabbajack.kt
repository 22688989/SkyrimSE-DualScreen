package com.skyrimayn

import android.content.Context
import android.content.Intent
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Installs Wabbajack lists on the device: picks from Wabbajack's public gallery, downloads the archives to any storage
 * (an SD card is fine, they're only read once), and builds the list in the app's own storage, where LinkedList plays it.
 * Not Wabbajack or Jackify themselves, which are PC programs; it reads the same .wabbajack files.
 *
 * One job at a time, remembered in wabbajack/job.properties until it's done, so it carries on after a stop, a lost
 * connection or a restart. WabbajackService keeps the app alive meanwhile.
 */
object Wabbajack {
    data class Entry(val title: String, val author: String, val version: String, val description: String, val adult: Boolean,
                     val url: String, val hash: String, val size: Long, val downloads: Long, val installed: Long, val report: String)
    data class Place(val label: String, val folder: File, val free: Long)
    /** A file the player has to fetch. Nexus's for free accounts go through its SLOW DOWNLOAD page in the app. */
    data class Hand(val hash: Long, val name: String, val size: Long, val page: String, val domain: String?, val mod: Long, val file: Long)
    enum class Phase { WORKING, STOPPED, BY_HAND, READY }
    data class State(val list: String, val phase: Phase, val title: String, val detail: String = "", val progress: Float = -1f,
                     val byHand: List<Hand> = emptyList(), val store: File? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    @Volatile private var stop = false
    @Volatile private var working = false
    val isWorking get() = working
    private lateinit var app: Context

    private fun home() = File(app.filesDir, "wabbajack")
    private fun jobFile() = File(home(), "job.properties")
    private val hashes by lazy { WjHashes(File(home(), "hashes.properties")) }

    /** Shows an unfinished job after a restart. */
    fun init(context: Context) {
        app = context.applicationContext
        ModManager.init(app)   // the Nexus account: without it every file would count as a free member's
        if (_state.value == null) job()?.let { _state.value = State(it.title, Phase.STOPPED, "PAUSED") }
    }

    // ---------------------------------------------------------------- choosing a list

    private const val LISTS = "https://raw.githubusercontent.com/wabbajack-tools/mod-lists/master"
    private fun json(url: String): Any? = (URL(url.replace(" ", "%20")).openConnection() as HttpURLConnection).run {
        connectTimeout = 15_000; readTimeout = 30_000
        try { if (responseCode !in 200..299) throw IOException("The list gallery said $responseCode"); inputStream.bufferedReader().use { JsonPull(it).value() } } finally { disconnect() }
    }

    /** Skyrim Special Edition lists in Wabbajack's gallery, smallest first. */
    suspend fun gallery(): List<Entry> = withContext(Dispatchers.IO) {
        val sources = json("$LISTS/repositories.json") as Map<*, *>
        coroutineScope {
            sources.map { (name, url) -> async { runCatching { (json(url as String) as List<*>).mapNotNull { entry(name as String, it as Map<*, *>) } }.getOrDefault(emptyList()) } }.awaitAll()
        }.flatten().sortedBy { it.downloads + it.installed }.also { if (it.isEmpty()) throw IOException("The list gallery can't be reached") }
    }

    private fun entry(repository: String, m: Map<*, *>): Entry? {
        fun text(k: String) = m[k] as? String ?: ""
        val about = m["download_metadata"] as? Map<*, *> ?: return null
        val links = m["links"] as? Map<*, *> ?: return null
        if (!text("game").equals("skyrimspecialedition", true) || m["force_down"] == "true" || m["utility_list"] == "true") return null
        return Entry(text("title"), text("author"), text("version"), text("description"), m["nsfw"] == "true", links["download"] as? String ?: return null,
            about["Hash"] as? String ?: return null, WjList.long(about["Size"]), WjList.long(about["SizeOfArchives"]), WjList.long(about["SizeOfInstalledFiles"]),
            "$LISTS/reports/$repository/${links["machineURL"]}/status.json")
    }

    /** The Skyrim version a list takes game files from, as Wabbajack's own report has it; null when it doesn't say. */
    suspend fun madeFor(e: Entry): String? = withContext(Dispatchers.IO) {
        runCatching {
            ((json(e.report) as Map<*, *>)["Archives"] as List<*>).firstNotNullOfOrNull { a ->
                (((a as Map<*, *>)["Original"] as? Map<*, *>)?.get("State") as? Map<*, *>)?.takeIf { it["Game"].toString().equals("SkyrimSpecialEdition", true) }?.get("GameVersion") as? String
            }
        }.getOrNull()
    }

    /** Storage the downloads can go to: the Thor's own, and any card. */
    fun places(context: Context): List<Place> = context.getExternalFilesDirs(null).filterNotNull().mapIndexed { i, d ->
        val root = File(d.path.substringBefore("/Android/"))
        Place(if (i == 0) "INTERNAL STORAGE" else "SD CARD", File(root, "Wabbajack downloads"), root.usableSpace)
    }

    // ---------------------------------------------------------------- the job

    private class Job(val title: String, val url: String, val hash: String, val size: Long, val folder: File) { val name = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().trimStart('.').ifEmpty { "List" } }
    private fun job(): Job? = jobFile().takeIf { it.isFile }?.let { f ->
        val p = Properties().apply { f.reader().use(::load) }
        runCatching { Job(p.getProperty("title"), p.getProperty("url"), p.getProperty("hash"), p.getProperty("size").toLong(), File(p.getProperty("folder"))) }.getOrNull()
    }

    fun start(context: Context, e: Entry, folder: File) {
        init(context)
        if (working) return
        jobFile().parentFile?.mkdirs()
        Properties().apply { setProperty("title", e.title); setProperty("url", e.url); setProperty("hash", e.hash); setProperty("size", "${e.size}"); setProperty("folder", folder.path) }
            .let { p -> jobFile().writer().use { p.store(it, null) } }
        resume(context)
    }

    /** Starts or carries on the remembered job. */
    @Synchronized fun resume(context: Context) {
        init(context)
        val job = job() ?: return
        if (working) return
        working = true; stop = false
        show(job, "STARTING")
        runCatching { app.startForegroundService(Intent(app, WabbajackService::class.java)) }.onFailure { Timber.w(it, "Wabbajack: no background service") }
        scope.launch {
            try { run(job) } catch (e: Throwable) {
                Timber.w(e, "Wabbajack: ${job.title} stopped")
                val why = if (e is WjInstaller.Stopped) (if (ModManager.gameRunning()) "Skyrim is running. Carry on when it's closed." else "") else if (e is OutOfMemoryError) "Not enough memory. Close other apps and carry on." else e.message ?: e.toString()
                _state.value = State(job.title, Phase.STOPPED, if (e is WjInstaller.Stopped) "PAUSED" else "STOPPED", why)
            } finally {
                working = false   // WabbajackService notices and ends itself: stopping it before it has started would crash the app
            }
        }
    }

    fun pause() { stop = true }

    /** Forgets the job and what was built so far. Downloads stay where they are. */
    fun cancel() {
        val job = job() ?: return
        if (working) return
        _state.value = State(job.title, Phase.WORKING, "REMOVING")
        scope.launch {
            val store = LinkedList.storeNamed(app.filesDir, job.name)
            if (LinkedList.unfinished(app.filesDir, job.name)) runCatching { LinkedList.delete(app.filesDir, store) }
            jobFile().delete()
            _state.value = null
        }
    }
    /** The finished list has been picked up by the screen. */
    fun done() { if (_state.value?.phase == Phase.READY) _state.value = null }

    private fun show(j: Job, title: String, detail: String = "", progress: Float = -1f) { _state.value = State(j.title, Phase.WORKING, title, detail, progress) }
    private fun halted() = stop || ModManager.gameRunning()
    private fun gb(b: Long) = "%.1f".format(b / 1e9)

    private fun run(job: Job) {
        val game = GameFolder.dir.value?.let(::File) ?: throw IOException("Choose your Skyrim folder first")
        if (!job.folder.isDirectory && !job.folder.mkdirs()) throw IOException("Can't make the download folder. Is the card in?")
        val download = downloader()

        val listFile = File(job.folder, "${job.name}.wabbajack")
        val self = WjArchive(XxHash64.parse(job.hash), listFile.name, job.size, WjSource(if (onWabbajack(job.url)) "WabbajackCDN" else "Http", mapOf("Url" to listAddress(job.url))))
        if (!hashes.matches(listFile, self)) hashes.put(listFile, download.fetch(self, listFile) { show(job, "GETTING THE LIST", "${gb(it)} of ${gb(job.size)} GB", it.toFloat() / job.size) }.also { LinkedList.settle(listFile) })
        show(job, "READING THE LIST")
        val list = WjList(listFile)
        if (!list.gameType.equals("SkyrimSpecialEdition", true)) throw IOException("This list is for another game (${list.gameType})")

        show(job, "CHECKING YOUR SKYRIM")
        val gameFiles = list.archives.values.filter { it.isGameFile }
        val wrong = list.ownFiles.filter { File(game, it.gamePath).length() != it.size } + gameFiles.filter { if (halted()) throw WjInstaller.Stopped(); !hashes.matches(File(game, it.gamePath), it) }
        if (wrong.isNotEmpty()) throw IOException("${wrong.size} of your Skyrim files are missing or differ from what this list needs (${wrong.take(2).joinToString { it.gamePath.substringAfterLast('/') }}). " +
            "It needs an unmodded Skyrim ${GameFolder.SUPPORTED_VERSION} with the content it lists, often the Anniversary Edition.")

        val store = LinkedList.storeNamed(app.filesDir, job.name)
        val found = ConcurrentHashMap<Long, File>()
        gameFiles.forEach { found[it.hash] = File(game, it.gamePath) }
        val wanted = list.archives.values.filter { !it.isGameFile }
        val names = wanted.associateWith { File(job.folder, WjDownload.fileName(it, wanted)) }
        show(job, "CHECKING DOWNLOADS")
        // Files the player fetched can also be in the system's Download folder or among the app's own downloads.
        val others = listOf(job.folder, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), File(game, "SkyrimAYN/downloads"))
            .flatMap { it.listFiles().orEmpty().toList() }.filter { it.isFile }.groupBy { it.length() }
        for ((i, a) in wanted.withIndex()) {
            if (halted()) throw WjInstaller.Stopped()
            (listOf(names.getValue(a)) + others[a.size].orEmpty()).firstOrNull { hashes.matches(it, a) }?.let { found[a.hash] = it }
            if (i % 20 == 0) show(job, "CHECKING DOWNLOADS", "$i of ${wanted.size}", i.toFloat() / wanted.size)
        }

        val installer = WjInstaller(list, store, game, job.folder.path, WjUnpack(LibArchive), { found[it.hash] }, ::halted) { done, total, what ->
            show(job, "INSTALLING  ${gb(done)} OF ${gb(total)} GB", what, if (total > 0) done.toFloat() / total else -1f)
        }
        val missing = wanted.filter { !found.containsKey(it.hash) }
        val toGet = missing.sumOf { it.size - minOf(it.size, File(names.getValue(it).path + ".part").length()) }
        val have = store.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val toBuild = installer.peakBytes() / 20 * 21 + (3L shl 30) - have
        val same = LinkedList.sameVolume(job.folder, app.filesDir)
        space("The download folder", toGet + (1L shl 30) + if (same) toBuild else 0, job.folder.usableSpace)
        if (!same) space("The Thor's internal storage", toBuild, app.filesDir.usableSpace)

        val byHand = get(job, download, missing, names, found)
        if (byHand.isNotEmpty()) { _state.value = State(job.title, Phase.BY_HAND, "${byHand.size} FILES NEED YOU", byHand = byHand); return }

        // Only now: until every file is here, an older version of this list stays playable.
        show(job, "INSTALLING")
        LinkedList.begin(app.filesDir, job.name, job.hash)
        installer.run()
        LinkedList.finish(app.filesDir, job.name)
        jobFile().delete()
        _state.value = State(job.title, Phase.READY, "READY", store = store)
    }

    private fun space(where: String, need: Long, free: Long) { if (free < need) throw IOException("$where needs ${gb(need)} GB free and has ${gb(free)} GB") }

    /** Downloads three at a time. Returns what the player has to fetch. */
    private fun get(job: Job, download: WjDownload, missing: List<WjArchive>, names: Map<WjArchive, File>, found: MutableMap<Long, File>): List<Hand> {
        if (missing.isEmpty()) return emptyList()
        val total = missing.sumOf { it.size }
        val bytes = ConcurrentHashMap<Long, Long>()
        val count = AtomicInteger()
        val hand = java.util.Collections.synchronizedList(ArrayList<Hand>())
        val failed = java.util.Collections.synchronizedList(ArrayList<String>())
        val inARow = AtomicInteger()
        val began = System.currentTimeMillis()
        val before = missing.sumOf { minOf(it.size, File(names.getValue(it).path + ".part").length()) }
        var shown = 0L
        fun report() {
            val now = System.currentTimeMillis()
            if (now - shown < 500) return
            shown = now
            val got = bytes.values.sum()
            val speed = (got - before).coerceAtLeast(0) / 1e6 / ((now - began) / 1000.0).coerceAtLeast(1.0)
            show(job, "DOWNLOADING  ${gb(got)} OF ${gb(total)} GB", "${count.get()} of ${missing.size} files  ·  ${"%.0f".format(speed)} MB/s", got.toFloat() / total)
        }
        val pool = Executors.newFixedThreadPool(3)
        try {
            val jobs = missing.map { a ->
                pool.submit {
                    val to = names.getValue(a)
                    try {
                        val hash = download.fetch(a, to) { bytes[a.hash] = it; report() }
                        LinkedList.settle(to)
                        hashes.put(to, hash)
                        found[a.hash] = to
                        bytes[a.hash] = a.size; count.incrementAndGet(); inARow.set(0)
                    } catch (e: WjDownload.ByHand) { hand += byHand(a, e.page) } catch (e: WjInstaller.Stopped) { throw e } catch (e: WjDownload.Final) { throw IOException("${a.name}: ${e.message}", e) } catch (e: Exception) {
                        if (Thread.currentThread().isInterrupted || e is InterruptedException) throw WjInstaller.Stopped()
                        // One bad file shouldn't stop a night's downloads; a dead connection should.
                        Timber.w(e, "Wabbajack: ${a.name}")
                        failed += "${a.name}: ${e.message}"
                        if (inARow.incrementAndGet() >= 10) throw IOException("Downloads keep failing (${e.message}). Check the connection, then carry on.", e)
                    }
                }
            }
            for (j in jobs) j.get()
        } catch (e: ExecutionException) { throw e.cause ?: e } finally { pool.shutdownNow(); pool.awaitTermination(2, TimeUnit.MINUTES) }
        if (failed.isNotEmpty()) throw IOException("${failed.size} of ${missing.size} files couldn't be downloaded. CARRY ON tries them again. First: ${failed.first()}")
        return hand.toList()
    }

    private fun byHand(a: WjArchive, page: String) = a.source.run { if (type == "Nexus") Hand(a.hash, a.name, a.size, page, WjDownload.domain(text("GameName").ifEmpty { text("Game") }), long("ModID"), long("FileID"))
        else Hand(a.hash, a.name, a.size, page, null, 0, 0) }

    private fun onWabbajack(url: String) = "authored-files.wabbajack.org" in url || ".b-cdn.net" in url || "build.wabbajack.org/authored_files/download/" in url
    private fun listAddress(url: String) = url.replace("https://build.wabbajack.org/authored_files/download/", "https://authored-files.wabbajack.org/")

    private fun downloader(link: String? = null) = WjDownload({ domain, mod, file ->
        val key = ModManager.apiKey() ?: throw WjDownload.Final("Sign in to Nexus Mods first (GET MODS)")
        when {
            link != null -> link
            ModManager.account.value?.premium != true -> null   // Nexus gives free accounts links only through its page
            else -> try { NexusApi.link(key, domain, mod, file) } catch (e: IOException) {
                when (e.message) { "PREMIUM_ONLY" -> null; "Nexus said 429" -> throw WjDownload.Http(429, 60_000); "Nexus said 404" -> throw WjDownload.Http(404, 0); "That API key wasn't accepted" -> throw WjDownload.Final(e.message!!); else -> throw e }
            }
        }
    }, ::halted)

    // ---------------------------------------------------------------- free Nexus accounts, one SLOW DOWNLOAD page per file

    private val running = AtomicInteger()

    /** Opens Nexus's page for the first waiting file. The next follows by itself. */
    fun askNext(): Boolean {
        val h = _state.value?.byHand?.firstOrNull { it.domain != null } ?: return false
        ModManager.askFree(h.domain!!, h.mod.toInt(), h.file.toInt(), h.name)
        return true
    }

    private fun waiting(mod: Long, file: Long) = _state.value?.takeIf { it.phase == Phase.BY_HAND }?.byHand?.firstOrNull { it.mod == mod && it.file == file && it.domain != null }

    /** Nexus answered for a file this job waits for: [link] makes the address. False when it isn't ours. */
    fun take(mod: Long, file: Long, link: () -> String): Boolean {
        val h = waiting(mod, file) ?: return false
        val job = job() ?: return false
        _state.value = _state.value?.let { s -> s.copy(byHand = s.byHand - h, title = "${s.byHand.size - 1} FILES NEED YOU") }
        running.incrementAndGet()
        if (!askNext()) ModManager.cancelFreeConfirm()
        scope.launch {
            try {
                val a = WjArchive(h.hash, h.name, h.size, WjSource("Nexus", mapOf("GameName" to h.domain, "ModID" to "$mod", "FileID" to "$file")))
                val to = File(job.folder, java.lang.Long.toHexString(h.hash) + "-" + WjDownload.fileName(a, listOf(a)))
                hashes.put(to, downloader(link()).fetch(a, to).also { LinkedList.settle(to) })
            } catch (e: Exception) {
                ModManager.postNotice("${h.name}: ${e.message}")
                _state.value = _state.value?.let { s -> s.copy(byHand = s.byHand + h, title = "${s.byHand.size + 1} FILES NEED YOU") }
            }
            if (running.decrementAndGet() == 0 && _state.value?.let { it.phase == Phase.BY_HAND && it.byHand.isEmpty() } == true) resume(app)
        }
        return true
    }
}

/** 7z, RAR (4 and 5) and zips Java can't read. */
private object LibArchive : WjExtractor {
    override fun extract(archive: File, work: File, wanted: (String) -> Boolean, sink: (String, File) -> Unit) {
        val a = Archive.readNew()
        val tmp = File(work, "entry")
        try {
            Archive.setCharset(a, "UTF-8".toByteArray())
            Archive.readSupportFilterAll(a)
            Archive.readSupportFormatAll(a)
            Archive.readOpenFileName(a, archive.path.toByteArray(), 1L shl 20)
            val buffer = ByteBuffer.allocateDirect(1 shl 20)
            while (true) {
                val entry = try { Archive.readNextHeader(a) } catch (e: ArchiveException) { if (e.code == Archive.ERRNO_EOF) break else throw e }
                if (entry == 0L) break
                if (ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFDIR) continue
                val name = WjList.norm(ArchiveEntry.pathnameUtf8(entry)?.takeIf { it.isNotBlank() } ?: ArchiveEntry.pathname(entry)?.toString(Charsets.ISO_8859_1) ?: continue)
                if (!wanted(name)) continue
                FileOutputStream(tmp).use { out ->
                    while (true) {
                        buffer.clear()
                        try { Archive.readData(a, buffer) } catch (e: ArchiveException) { if (e.code == Archive.ERRNO_EOF) break else throw e }
                        if (buffer.position() == 0) break
                        buffer.flip()
                        while (buffer.hasRemaining()) out.channel.write(buffer)
                    }
                }
                sink(name, tmp)
            }
        } catch (e: ArchiveException) { throw IOException("can't be unpacked (${e.message})", e) } finally {
            runCatching { Archive.readClose(a) }
            runCatching { Archive.readFree(a) }
        }
    }
}
