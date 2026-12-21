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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
 * ModJack: installs Wabbajack lists and Nexus collections on the device. It picks from Wabbajack's public gallery, downloads the archives to any storage
 * (an SD card is fine, they're only read once), and builds the list in the app's own storage, where LinkedList plays it.
 * Not Wabbajack or Jackify themselves, which are PC programs; it reads the same .wabbajack files.
 *
 * One job at a time, remembered in modjack/job.properties until it's done, so it carries on after a stop, a lost
 * connection or a restart. ModJackService keeps the app alive meanwhile.
 */
object ModJack {
    data class Place(val label: String, val folder: File, val free: Long)
    /** A file the player has to fetch. Nexus's for free accounts go through its SLOW DOWNLOAD page in the app. */
    data class Hand(val hash: Long, val name: String, val size: Long, val page: String, val domain: String?, val mod: Long, val file: Long, val md5: String? = null, val note: String = "")
    enum class Phase { WORKING, STOPPED, BY_HAND, READY, CHECKED }
    /** Something the player has to know, with the files it's about. */
    class Trouble(message: String, val lines: List<String>) : IOException(message)
    data class State(val list: String, val phase: Phase, val title: String, val detail: String = "", val progress: Float = -1f,
                     val byHand: List<Hand> = emptyList(), val store: File? = null, val lines: List<String> = emptyList(), val canSkip: Boolean = false)

    /** A file being downloaded now. */
    data class Active(val name: String, val got: Long, val size: Long)
    /** How the job is going: [speed] in bytes a second over the last half minute, [left] in seconds (-1: not known yet), [limit]: the player's own speed limit. */
    data class Live(val speed: Long, val left: Long, val since: Long, val active: List<Active> = emptyList(), val done: Int = 0, val all: Int = 0, val failed: Int = 0, val limit: String? = null)
    data class Said(val at: Long, val text: String)

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live
    private val _log = MutableStateFlow<List<Said>>(emptyList())
    /** What the job did, oldest first. */
    val log: StateFlow<List<Said>> = _log
    private fun note(text: String) { Timber.i("ModJack: $text"); _log.update { (if (it.size >= 400) it.drop(it.size - 399) else it) + Said(System.currentTimeMillis(), text) } }
    private var stage = ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    @Volatile private var stop = false
    @Volatile private var working = false
    val isWorking get() = working
    private lateinit var app: Context

    private fun home() = File(app.filesDir, "modjack")
    private fun jobFile() = File(home(), "job.properties")
    private val hashes by lazy { MjHashes(File(home(), "hashes.properties")) }

    /** Shows an unfinished job after a restart. */
    fun init(context: Context) {
        app = context.applicationContext
        ModManager.init(app)   // the Nexus account: without it every file would count as a free member's
        if (_state.value == null) renameFolders()
        if (_state.value == null) job()?.let { _state.value = State(it.title, Phase.STOPPED, "PAUSED") }
    }

    // ---------------------------------------------------------------- choosing a list

    private const val LISTS = "https://raw.githubusercontent.com/wabbajack-tools/mod-lists/master"
    private fun json(url: String): Any? = (URL(url.replace(" ", "%20")).openConnection() as HttpURLConnection).run {
        connectTimeout = 15_000; readTimeout = 30_000
        try { if (responseCode !in 200..299) throw IOException("The list gallery said $responseCode"); inputStream.bufferedReader().use { JsonPull(it).value() } } finally { disconnect() }
    }

    /** Skyrim Special Edition lists in Wabbajack's gallery, smallest first. */
    suspend fun gallery(): List<MjEntry> = withContext(Dispatchers.IO) {
        val sources = json("$LISTS/repositories.json") as Map<*, *>
        coroutineScope {
            val featured = async { runCatching { (json("$LISTS/featured_lists.json") as List<*>).map { (it as String).lowercase() }.toSet() }.getOrDefault(emptySet()) }
            val lost = java.util.Collections.synchronizedList(ArrayList<String>())
            sources.map { (name, url) -> async {
                fun get() = runCatching { json(url as String) as List<*> }
                val lists = get().getOrNull() ?: get().getOrNull()   // one more try: a missed part would hide its lists
                if (lists == null) lost += name as String
                lists.orEmpty().mapNotNull { l -> runCatching { MjGallery.entry(name as String, l as Map<*, *>, featured.await()) }.getOrNull() }
            } }.awaitAll().also { missed = lost.toList() }
        }.flatten().sortedBy { it.downloads + it.installed }.also { if (it.isEmpty()) throw IOException("The list gallery can't be reached") }
    }

    /** Parts of the gallery that couldn't be loaded the last time. */
    @Volatile var missed: List<String> = emptyList()
        private set

    /** A list's guide as text, when it's one that can be read here (see [MjGuide.source]). */
    internal suspend fun guide(readme: String): List<MjGuide.Block> = withContext(Dispatchers.IO) {
        val from = MjGuide.source(readme) ?: throw IOException("it's a web page")
        (URL(from.replace(" ", "%20")).openConnection() as HttpURLConnection).run {
            connectTimeout = 15_000; readTimeout = 30_000
            try { if (responseCode != 200) throw IOException("GitHub said $responseCode"); MjGuide.blocks(inputStream.bufferedReader().use { r -> val b = CharArray(400_000); var n = 0; while (n < b.size) { val k = r.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n) }) } finally { disconnect() }
        }
    }

    /** What Wabbajack's own check of a list says: the Skyrim it's made for, files that can't be downloaded now, and everything in it. */
    class Report(val madeFor: String?, val failed: List<String>, val mods: List<MjMod>)
    suspend fun report(e: MjEntry): Report? = if (e.id.isEmpty()) null else withContext(Dispatchers.IO) {
        runCatching {
            val failed = ArrayList<String>(); val mods = ArrayList<MjMod>(); var version: String? = null
            for (a in (json("$LISTS/reports/${e.id}/status.json") as Map<*, *>)["Archives"] as List<*>) {
                val original = (a as Map<*, *>)["Original"] as? Map<*, *> ?: continue
                val state = original["State"] as? Map<*, *> ?: continue
                val name = (state["Name"] as? String)?.takeIf { it.isNotBlank() } ?: original["Name"] as? String ?: continue
                if (MjList.type(state).startsWith("GameFileSource")) { if (state["Game"].toString().equals("SkyrimSpecialEdition", true)) version = version ?: state["GameVersion"] as? String }
                else { mods += MjMod(name.trim().trimEnd('-').trim(), MjList.long(original["Size"].toString()), (state["Description"] as? String).orEmpty().replace(Regex("<[^>]*>|\\[[^]]*]|\\s+"), " ").trim().take(200)); if (a["Status"] == "InValid") failed += name }
            }
            Report(version, failed, MjMod.together(mods))
        }.onFailure { Timber.w(it, "ModJack: no report for ${e.id}") }.getOrNull()
    }

    /** Names of the lists that have a mod with [words] in its name. Wabbajack's index of that is 12 MB, so it's kept for a day. */
    suspend fun listsWith(words: String): Set<String> = withContext(Dispatchers.IO) {
        val index = File(app.cacheDir, "modjack-mods.json")
        if (System.currentTimeMillis() - index.lastModified() > 24 * 3600_000L) {
            val tmp = File(index.path + ".tmp")
            (URL("$LISTS/reports/searchIndex.json").openConnection() as HttpURLConnection).run {
                connectTimeout = 15_000; readTimeout = 60_000
                try { if (responseCode != 200) throw IOException("The mod index said $responseCode"); inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } } } finally { disconnect() }
            }
            if (!tmp.renameTo(index)) throw IOException("Couldn't save the mod index")
        }
        val want = words.lowercase().split(' ').filter { it.isNotBlank() }
        val found = HashSet<String>()
        index.bufferedReader().use { r -> JsonPull(r).let { j -> j.obj { top ->
            if (top != "ModsPerList") j.skip() else j.obj { list -> j.arr { val mod = j.str().orEmpty().lowercase(); if (want.all { it in mod }) found += list.lowercase() } }
        } } }
        found
    }

    // ---------------------------------------------------------------- .wabbajack files and links

    /** .wabbajack files on the device: in Download, and where lists' downloads go. */
    fun filesHere(context: Context): List<File> = (listOf(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)) + places(context).map { it.folder })
        .flatMap { it.listFiles().orEmpty().toList() }.filter { it.isFile && it.name.endsWith(".wabbajack", true) }.distinctBy { it.path }.sortedByDescending { it.lastModified() }

    /** Reads a .wabbajack file, with the Skyrim version it's made for. */
    suspend fun read(file: File): Pair<MjEntry, Report> = withContext(Dispatchers.IO) {
        val l = MjList(file)
        if (!l.gameType.equals("SkyrimSpecialEdition", true)) throw IOException("That list is for another game (${l.gameType})")
        val get = l.archives.values.filter { !it.isGameFile }
        MjEntry("", l.name.ifBlank { file.nameWithoutExtension }, l.author, l.version, l.description, l.adult, file.path, XxHash64.text(hashes.of(file)), file.length(),
            get.sumOf { it.size }, l.files.sumOf { it.size }, readme = web(l.readme), website = web(l.website), discord = web(l.community)) to Report(l.madeFor, emptyList(), MjMod.together(get.map { MjMod(it.name, it.size) }))
    }
    private fun web(s: String) = s.takeIf { it.startsWith("http") }.orEmpty()

    private val _asked = MutableStateFlow<String?>(null)
    /** The gallery list a wabbajack:// link asked for, until it's shown. */
    val asked: StateFlow<String?> = _asked
    fun shown() { _asked.value = null }
    /** Opened from a wabbajack:// link. Returns what to tell the player. */
    fun open(link: String): String {
        val (list, file) = MjGallery.link(link)
        if (list == null && file == null) return "That link isn't for a list"
        _asked.value = list ?: file
        return "Open MODJACK in the Mod Manager to see the list"
    }

    private val _askedCollection = MutableStateFlow<Pair<String, Int>?>(null)
    /** The collection a link asked for, and its revision, until it's shown. */
    val askedCollection: StateFlow<Pair<String, Int>?> = _askedCollection
    fun collectionShown() { _askedCollection.value = null }
    /** Opened from "Add collection" on Nexus. Returns what to tell the player. */
    fun openCollection(slug: String, revision: Int): String { _askedCollection.value = slug to revision; return "Open MODJACK in the Mod Manager to see the collection" }

    // ---------------------------------------------------------------- installed lists

    /** What's known about a list installed here. Null for one brought in from a folder. */
    class Installed(private val p: Properties) {
        private fun t(k: String) = p.getProperty(k).orEmpty()
        val title = t("title"); val version = t("version"); val id = t("id"); val readme = t("readme"); val website = t("website"); val discord = t("discord"); val hash = t("hash"); val folder = File(MjFolder.now(t("folder")))
        val author = t("author"); val image = t("image"); val description = t("description"); val downloads = t("downloads").toLongOrNull() ?: 0; val installed = t("installed").toLongOrNull() ?: 0
        internal fun properties() = Properties().also { it.putAll(p) }
        /** The Nexus collection's short name; null for Wabbajack lists. */
        val collection = id.takeIf { it.startsWith(NEXUS) }?.removePrefix(NEXUS)
        /** Also has the mods the list ships switched off. */
        val everything = t("off") == "too"
        val optional = t("optional").split('\n').filter { it.isNotEmpty() }.toSet()
    }
    private const val ABOUT = "modjack-list.properties"
    /** The list that's being installed. */
    fun current(): Installed? = job()?.let { Installed(it.about) }
    fun about(store: File): Installed? = File(store, ABOUT).takeIf { it.isFile }?.let { f -> runCatching { Installed(Properties().apply { f.reader().use(::load) }) }.getOrNull() }

    private val _updates = MutableStateFlow<Map<String, MjEntry>>(emptyMap())
    /** Newer versions found by [findUpdates], by the stored list's folder name. */
    val updates: StateFlow<Map<String, MjEntry>> = _updates
    fun findUpdates(gallery: List<MjEntry>) {
        _updates.value = LinkedList.stored(app.filesDir).mapNotNull { s ->
            val a = about(s) ?: return@mapNotNull null
            gallery.firstOrNull { if (a.id.isEmpty()) it.title.equals(a.title, true) else it.id.equals(a.id, true) }?.takeIf { MjGallery.newer(it.version, a.version) }?.let { s.name to it }
        }.toMap()
    }

    /** What a collection's author and its install had to say. */
    fun notes(store: File): List<String> = File(store, NOTES).takeIf { it.isFile }?.readLines().orEmpty()

    private fun adult() = LauncherSettings.get(LauncherSettings.adultMods) == "Shown"
    suspend fun collection(slug: String, revision: Int = 0) = withContext(Dispatchers.IO) { NexusApi.collectionRevision(slug, revision, adult(), ModManager.apiKey()) }
    suspend fun collections(search: String, sort: NexusApi.CollectionSort, offset: Int) = NexusApi.collections(search, sort, offset, adult = adult(), key = ModManager.apiKey())

    /** Looks up whether an installed list or collection has a newer version. */
    suspend fun lookForUpdate(store: File) {
        val slug = about(store)?.collection ?: return findUpdates(gallery())
        val r = collection(slug)
        if (MjGallery.newer("${r.revision}", about(store)?.version.orEmpty())) _updates.value = _updates.value + (store.name to entry(r))
    }
    fun entry(r: NexusApi.CollectionRevision) = r.about.let { a -> MjEntry(NEXUS + a.slug, a.name, a.author, "${r.revision}", a.summary, a.adult, NEXUS + a.slug, "", 0, a.size, a.size,
        website = "https://www.nexusmods.com/games/skyrimspecialedition/collections/${a.slug}", image = a.image) }

    /** Installs or changes a collection with these [optional] mods. */
    fun startCollection(context: Context, r: NexusApi.CollectionRevision, folder: File, optional: Set<String>) = start(context, entry(r), folder, mapOf("optional" to optional.joinToString("\n")))

    /** Installs the same list over itself: only what's missing or damaged is put back. */
    fun repair(context: Context, store: File) {
        init(context)
        val a = about(store) ?: return
        if (working || job() != null) return
        jobFile().parentFile?.mkdirs()
        jobFile().writer().use { a.properties().store(it, null) }
        resume(context)
    }

    /** Adds the mods a Wabbajack list ships switched off, so they can be switched on. */
    fun addTheRest(context: Context, store: File) {
        init(context)
        val p = about(store)?.properties() ?: return
        if (working || job() != null) return
        p.setProperty("off", "too")
        jobFile().parentFile?.mkdirs(); jobFile().writer().use { p.store(it, null) }
        resume(context)
    }

    /** Changes an installed list into the newer version [to], with its downloads in the same folder as before. */
    fun update(context: Context, store: File, to: MjEntry) {
        init(context)
        val p = about(store)?.properties() ?: return
        // Under the name it has here: a list that was renamed in the gallery is still the same one.
        if (working || job() != null) return
        start(context, to.copy(title = p.getProperty("title")), File(MjFolder.now(p.getProperty("folder"))), mapOf("optional" to p.getProperty("optional").orEmpty(), "off" to p.getProperty("off").orEmpty()))
    }

    /** Logs mods such as Crash Logger wrote, newest first. */
    fun crashLogs(context: Context): List<File> =
        File(ContainerRootLocator.root(context), ".wine/drive_c/users/xuser/Documents/My Games/Skyrim Special Edition/SKSE").walkTopDown().maxDepth(2)
            .filter { it.isFile && it.name.startsWith("crash", true) && it.extension.lowercase() in setOf("log", "txt") }.sortedByDescending { it.lastModified() }.take(30).toList()

    /** Reads every file of an installed list again. */
    @Synchronized fun check(context: Context, store: File) {
        init(context)
        if (working || _state.value?.phase == Phase.WORKING) return
        working = true; stop = false
        fun say(title: String, detail: String = "", progress: Float = -1f) { _state.value = State(store.name, Phase.WORKING, title, detail, progress) }
        say("CHECKING FILES")
        startService()
        scope.launch {
            _state.value = try {
                val r = MjCheck.run(store, ::halted) { n, all, bytes -> say("CHECKING FILES", "$n of $all  ·  ${gb(bytes)} GB", n.toFloat() / all) }
                when {
                    !ModManager.hasSkse() && LinkedList.lacksSkse(store, GameFolder.dir.value?.let(::File)) -> State(store.name, Phase.CHECKED, "THE SCRIPT EXTENDER IS MISSING", "The list needs SKSE. REPAIR puts it back, and downloads it only if it isn't in your downloads any more.", store = store)
                    r == null -> State(store.name, Phase.CHECKED, "CAN'T BE CHECKED", "Only lists installed by this app can be.")
                    r.ok -> State(store.name, Phase.CHECKED, "ALL ${r.checked} FILES ARE FINE", if (r.changed > 0) "${r.changed} settings files were changed since, which is normal." else "")
                    else -> State(store.name, Phase.CHECKED, "${r.bad.size} DAMAGED, ${r.missing} MISSING", "REPAIR puts them back. It may have to download some files again.", store = store, lines = r.bad)
                }
            } catch (e: MjInstaller.Stopped) { null } catch (e: Throwable) { Timber.w(e, "ModJack: check stopped"); State(store.name, Phase.CHECKED, "THE CHECK STOPPED", e.message ?: e.toString()) } finally { working = false }
        }
    }

    /** Storage the downloads can go to: the Thor's own, and any card. */
    fun places(context: Context): List<Place> {
        if (_state.value == null) renameFolders()
        return roots(context).mapIndexed { i, root -> Place(if (i == 0) "INTERNAL STORAGE" else "SD CARD", MjFolder.of(root), root.usableSpace) }
    }
    private fun roots(context: Context) = context.getExternalFilesDirs(null).filterNotNull().map { File(it.path.substringBefore("/Android/")) }
    /** Only while no job uses them. */
    private fun renameFolders() { if (!working) runCatching { roots(app).forEach(MjFolder::rename) }.onFailure { Timber.w(it, "ModJack: download folder not renamed") } }

    // ---------------------------------------------------------------- the job

    private class Job(val about: Properties) {
        private fun t(k: String) = about.getProperty(k) ?: throw IOException("No $k")
        val title = t("title"); val url = MjFolder.now(t("url")); val hash = t("hash"); val size = t("size").toLong(); val folder = File(MjFolder.now(t("folder")))
        val name = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().trimStart('.').ifEmpty { "List" }
    }
    private fun job(): Job? = jobFile().takeIf { it.isFile }?.let { f -> runCatching { Job(Properties().apply { f.reader().use(::load) }) }.getOrNull() }

    fun start(context: Context, e: MjEntry, folder: File, more: Map<String, String> = emptyMap()) {
        init(context)
        if (working) return
        _log.value = emptyList(); stage = ""
        jobFile().parentFile?.mkdirs()
        val p = Properties()
        mapOf("title" to e.title, "url" to e.url, "hash" to e.hash, "size" to "${e.size}", "folder" to folder.path, "id" to e.id, "version" to e.version, "readme" to e.readme, "website" to e.website, "discord" to e.discord,
            "author" to e.author, "image" to e.image, "description" to e.description, "downloads" to "${e.downloads}", "installed" to "${e.installed}")
            .plus(more).forEach { (k, v) -> p.setProperty(k, v) }
        jobFile().writer().use { p.store(it, null) }
        resume(context)
    }

    private fun startService() { runCatching { app.startForegroundService(Intent(app, ModJackService::class.java)) }.onFailure { Timber.w(it, "ModJack: no background service") } }

    /** Starts or carries on the remembered job. */
    @Synchronized fun resume(context: Context) {
        init(context)
        val job = job() ?: return
        if (working) return
        working = true; stop = false
        note("${job.title} ${job.about.getProperty("version").orEmpty()}, downloads go to ${job.folder.path}")
        show(job, "STARTING")
        startService()
        scope.launch {
            try { if (job.url.startsWith(NEXUS)) runCollection(job) else run(job) } catch (e: Throwable) {
                Timber.w(e, "ModJack: ${job.title} stopped")
                val why = if (e is MjInstaller.Stopped) (if (ModManager.gameRunning()) "Skyrim is running. Carry on when it's closed." else "") else if (e is OutOfMemoryError) "Not enough memory. Close other apps and carry on." else e.message ?: e.toString()
                note(if (e is MjInstaller.Stopped) "Paused. $why".trim() else "Stopped: $why")
                (e as? Trouble)?.lines?.take(40)?.forEach { note("  $it") }
                _live.value = null
                _state.value = State(job.title, Phase.STOPPED, if (e is MjInstaller.Stopped) "PAUSED" else "STOPPED", why, lines = (e as? Trouble)?.lines.orEmpty())
            } finally {
                working = false   // ModJackService notices and ends itself: stopping it before it has started would crash the app
                if (_state.value?.phase == Phase.BY_HAND) watch(job.folder)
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
    fun done() { if (_state.value?.phase.let { it == Phase.READY || it == Phase.CHECKED }) _state.value = null }

    private fun show(j: Job, title: String, detail: String = "", progress: Float = -1f, live: Live? = null) {
        val s = title.takeWhile { !it.isDigit() }.trim()
        if (s != stage) { stage = s; note(s.lowercase().replaceFirstChar { it.uppercase() }) }
        _live.value = live
        _state.value = State(j.title, Phase.WORKING, title, detail, progress)
    }
    /** Progress of an install, with the time that's left. Every new [what] goes in the log. */
    private class Building(private val job: Job) {
        private val meter = MjMeter(); private val since = System.currentTimeMillis(); private var last = -1L; private var name = ""
        fun at(title: String, what: String, done: Long, total: Long) {
            if (last >= 0) meter.add(done - last)
            last = done
            if (what != name) { name = what; if (what.isNotEmpty()) note("Installing $what") }
            val left = if (total > 0) meter.left(total - done) else -1
            show(job, title, what + if (left >= 0) "  ·  ${MjMeter.time(left)} left" else "", if (total > 0) done.toFloat() / total else -1f, Live(0, left, since))
        }
    }
    private fun halted() = stop || ModManager.gameRunning()
    private fun gb(b: Long) = "%.1f".format(b / 1e9)

    private fun run(job: Job) {
        val game = GameFolder.dir.value?.let(::File) ?: throw IOException("Choose your Skyrim folder first")
        if (!job.folder.isDirectory && !job.folder.mkdirs()) throw IOException("Can't make the download folder. Is the card in?")
        val download = downloader()

        val local = job.url.startsWith("/")
        val listFile = if (local) File(job.url) else File(job.folder, "${job.name}.wabbajack")
        if (local && !listFile.isFile) throw IOException("${listFile.name} isn't in ${listFile.parentFile?.name} any more. Put it back and carry on.")
        val self = MjArchive(XxHash64.parse(job.hash), listFile.name, job.size, MjSource(if (onWabbajack(job.url)) "WabbajackCDN" else "Http", mapOf("Url" to listAddress(job.url))))
        if (local && !hashes.matches(listFile, self)) throw IOException("${listFile.name} was changed since. Give up on this list and choose it again.")
        if (!hashes.matches(listFile, self)) hashes.put(listFile, download.fetch(self, listFile) { show(job, "GETTING THE LIST", "${gb(it)} of ${gb(job.size)} GB", it.toFloat() / job.size) }.also { LinkedList.settle(listFile) })
        show(job, "READING THE LIST")
        val list = MjList(listFile, job.about.getProperty("off") == "too")
        if (!list.gameType.equals("SkyrimSpecialEdition", true)) throw IOException("This list is for another game (${list.gameType})")

        list.madeFor?.let { v -> if (v != GameFolder.SUPPORTED_VERSION && !v.startsWith(GameFolder.SUPPORTED_VERSION + ".")) throw IOException("This list is made for Skyrim $v. This app plays ${GameFolder.SUPPORTED_VERSION}.") }
        val bans = runCatching { MjGallery.bans(URL(BANS).openConnection().run { connectTimeout = 15_000; readTimeout = 15_000; getInputStream().bufferedReader().use { it.readText() } }) }.getOrDefault(emptyList())
        list.archives.values.filter { a -> listOfNotNull(a.source.text("Url"), MjDownload.page(a)).any { MjGallery.banned(it, bans) != null } }.takeIf { it.isNotEmpty() }
            ?.let { l -> throw Trouble("This list uses files from a site Wabbajack has banned, so it isn't installed.", l.map { it.name }) }

        // An installed older version, or a damaged copy of this one: only the difference is needed.
        val store = LinkedList.storeNamed(app.filesDir, job.name)
        val usable = LinkedList.keeps(app.filesDir, job.name, job.hash)
        val update = usable && File(store, MjRecord.NAME).isFile
        val plan = MjPlan(list, store, usable)

        show(job, "CHECKING YOUR SKYRIM")
        val gameFiles = list.archives.values.filter { it.isGameFile }
        val wrong = list.ownFiles.filter { File(game, it.gamePath).length() != it.size } + gameFiles.filter { if (halted()) throw MjInstaller.Stopped(); !hashes.matches(File(game, it.gamePath), it) }
        if (wrong.isNotEmpty()) throw Trouble("${wrong.size} of your Skyrim files are missing or differ from what this list needs: an unmodded Skyrim ${GameFolder.SUPPORTED_VERSION} with the content it lists, often the Anniversary Edition. " +
            "Verify the game's files where you installed it, or get the missing Creations in the game, and copy it again.", wrong.map { it.gamePath })

        val found = ConcurrentHashMap<Long, File>()
        gameFiles.forEach { found[it.hash] = File(game, it.gamePath) }
        val wanted = list.archives.values.filter { !it.isGameFile }
        val names = wanted.associateWith { File(job.folder, MjDownload.fileName(it, wanted)) }
        show(job, "CHECKING DOWNLOADS")
        // Files the player fetched can also be in the system's Download folder or among the app's own downloads.
        val others = listOf(job.folder, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), File(game, "SkyrimAYN/downloads"))
            .flatMap { it.listFiles().orEmpty().toList() }.filter { it.isFile }.groupBy { it.length() }
        for ((i, a) in wanted.withIndex()) {
            if (halted()) throw MjInstaller.Stopped()
            (listOf(names.getValue(a)) + others[a.size].orEmpty()).firstOrNull { hashes.matches(it, a) }?.let { found[a.hash] = it }
            if (i % 20 == 0) show(job, "CHECKING DOWNLOADS", "$i of ${wanted.size}", i.toFloat() / wanted.size)
        }

        val building = Building(job)
        val limit = Dds.limit(job.about.getProperty("textures").orEmpty())
        if (limit > 0) note("Textures over ${limit / 1024}K are made smaller")
        val installer = MjInstaller(list, store, game, job.folder.path, MjUnpack(LibArchive), { found[it.hash] }, ::halted, plan.paths, { done, total, what -> building.at("INSTALLING  ${gb(done)} OF ${gb(total)} GB", what, done, total) }, limit)
        val missing = wanted.filter { !found.containsKey(it.hash) }
        missing.filter { it.source.type in NOWHERE }.takeIf { it.isNotEmpty() }
            ?.let { l -> throw Trouble("${l.size} files can't be downloaded from anywhere. Creation Club content has to be bought and downloaded in the game first.", l.map { it.name }) }
        val toGet = missing.sumOf { it.size - minOf(it.size, File(names.getValue(it).path + ".part").length()) }
        val have = store.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val toBuild = plan.keptBytes + installer.peakBytes() / 20 * 21 + (3L shl 30) - have
        val same = LinkedList.sameVolume(job.folder, app.filesDir)
        space("The download folder", toGet + (1L shl 30) + if (same) toBuild else 0, job.folder.usableSpace)
        if (!same) space("The Thor's internal storage", toBuild, app.filesDir.usableSpace)

        val byHand = get(job, download, missing, names, found)
        if (byHand.isNotEmpty()) { _state.value = State(job.title, Phase.BY_HAND, "${byHand.size} FILES NEED YOU", byHand = byHand); return }

        // Only now: until every file is here, an older version of this list stays playable.
        show(job, "INSTALLING")
        LinkedList.begin(app.filesDir, job.name, job.hash, update)
        plan.removeOld()
        installer.run { show(job, "WRITING DOWN WHAT'S INSTALLED"); plan.record(::halted, limit > 0) }
        File(store, ABOUT).writer().use { job.about.store(it, null) }
        runCatching { ListFixes.update(app.filesDir, URL(ListFixes.MANIFEST).openConnection().run { connectTimeout = 15_000; readTimeout = 15_000; getInputStream().bufferedReader().use { it.readText() } }) }
        _updates.value = _updates.value - job.name
        LinkedList.finish(app.filesDir, job.name)
        jobFile().delete()
        note("Ready to play")
        _state.value = State(job.title, Phase.READY, "READY", store = store)
    }

    private const val NEXUS = "nexus/"
    private const val NOTES = "collection-notes.txt"
    private const val SKSE = 30379
    private const val ADDRESS_LIBRARY = 32444

    /** The same job for a Nexus collection: its own file, the mods' downloads, then [NxInstaller]. */
    private fun runCollection(job: Job) {
        val game = GameFolder.dir.value?.let(::File) ?: throw IOException("Choose your Skyrim folder first")
        GameFolder.otherVersion(game)?.let { throw IOException("Your Skyrim is $it. This app plays ${GameFolder.SUPPORTED_VERSION}.") }
        if (!job.folder.isDirectory && !job.folder.mkdirs()) throw IOException("Can't make the download folder. Is the card in?")
        val key = ModManager.apiKey() ?: throw IOException("Sign in to Nexus Mods first (GET MODS)")
        val slug = job.url.removePrefix(NEXUS); val revision = job.about.getProperty("version")
        val download = downloader()
        val unpack = MjUnpack(LibArchive)

        val parts = File(home(), "collection/$slug-$revision"); val complete = File(parts, ".complete")
        if (!complete.isFile) {
            show(job, "GETTING THE COLLECTION")
            val file = File(job.folder, "${job.name} revision $revision.collection")
            if (!file.isFile) {
                val link = NexusApi.collectionLink(key, NexusApi.collectionRevision(slug, revision.toInt(), true, key).link)
                download.fetch(MjArchive(0, file.name, 0, MjSource("Http", mapOf("Url" to link)), md5 = ""), file) { show(job, "GETTING THE COLLECTION", "${gb(it)} GB") }
                LinkedList.settle(file)
            }
            File(home(), "collection").deleteRecursively()
            val work = File(parts, ".work").apply { mkdirs() }
            try {
                unpack.extract(file, work, { true }) { n, f ->
                    if (halted()) throw MjInstaller.Stopped()
                    if (n.split('/').any { it == ".." }) throw IOException("unsafe path in the collection")
                    File(parts, n).let { to -> to.parentFile?.mkdirs(); if (!f.renameTo(to)) f.copyTo(to, overwrite = true) }
                }
            } catch (e: MjInstaller.Stopped) { throw e } catch (e: Exception) { file.delete(); throw IOException("The collection's file is damaged. Carry on to get it again. (${e.message})", e) }
            work.deleteRecursively(); complete.writeText("")
        }
        show(job, "READING THE COLLECTION")
        val c = File(parts, "collection.json").takeIf { it.isFile }?.reader()?.use(::NxCollection) ?: throw IOException("The collection's file has no mod list in it")
        if (c.domain.isNotEmpty() && !c.domain.equals(NexusApi.GAME_DOMAIN, true)) throw IOException("This collection is for another game (${c.domain})")

        // SKSE and Address Library only work with the Skyrim they're made for, so this Skyrim's are used, whatever the author had.
        val skse = runBlocking { NexusApi.files(SKSE) }.let(ModManager::skseFile)
        if (skse != null) c.mods.firstOrNull { it.modId == SKSE.toLong() }?.let { if (it.fileId != skse.fileId.toLong()) it.replace(skse.fileId.toLong(), skse.sizeBytes) } ?: c.add("Skyrim Script Extender", SKSE, skse.fileId, skse.sizeBytes)
        val fits = c.madeFor.any { it.startsWith(GameFolder.SUPPORTED_VERSION) }
        if (!fits) c.mods.filter { it.modId == ADDRESS_LIBRARY.toLong() }.forEach { m -> runBlocking { NexusApi.files(ADDRESS_LIBRARY) }.let(GameVersionFit::bestFile)?.let { if (it.fileId.toLong() != m.fileId) m.replace(it.fileId.toLong(), it.sizeBytes) } }

        val optional = job.about.getProperty("optional").orEmpty().split('\n').toSet()
        val skipped = job.about.getProperty("skip").orEmpty().split(' ').toSet()
        val archives = c.mods.associateWith { it.archive() }
        fun id(m: NxMod) = java.lang.Long.toHexString(archives.getValue(m).hash)
        val selected = c.mods.filter { (!it.optional || it.key in optional) && id(it) !in skipped }
        val found = ConcurrentHashMap<Long, File>()
        val store = LinkedList.storeNamed(app.filesDir, job.name)
        val building = Building(job)
        val installer = NxInstaller(c, selected, store, game, parts, unpack, ModManager::mapArchive, { found[archives.getValue(it).hash] }, ::halted) { i, n, name -> building.at("INSTALLING MOD ${i + 1} OF $n", name, i.toLong(), n.toLong()) }
        val todo = installer.todo()

        val wanted = todo.filter { it.from != "bundle" }.map { archives.getValue(it) }.distinctBy { it.hash }
        val names = wanted.associateWith { File(job.folder, MjDownload.fileName(it, wanted)) }
        val others = listOf(job.folder, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), File(game, "SkyrimAYN/downloads"))
            .flatMap { it.listFiles().orEmpty().toList() }.filter { it.isFile }.groupBy { it.length() }
        for ((i, a) in wanted.withIndex()) {
            if (halted()) throw MjInstaller.Stopped()
            // Only an MD5 can tell that a file of another name is the right one.
            (listOf(names.getValue(a), File(job.folder, java.lang.Long.toHexString(a.hash) + "-" + names.getValue(a).name)) + if (a.md5.isNullOrEmpty()) emptyList() else others[a.size].orEmpty()).firstOrNull { hashes.matches(it, a) }?.let { found[a.hash] = it }
            if (i % 20 == 0) show(job, "CHECKING DOWNLOADS", "$i of ${wanted.size}", i.toFloat() / wanted.size)
        }
        val missing = wanted.filter { !found.containsKey(it.hash) }
        val toGet = missing.sumOf { (it.size - File(names.getValue(it).path + ".part").length()).coerceAtLeast(0) }
        // A collection doesn't say how big its mods are unpacked: about 1.7 times as much, and one mod is there twice while it's installed.
        val toBuild = todo.sumOf { it.size } / 10 * 17 + (todo.maxOfOrNull { it.size } ?: 0) * 2 + (1L shl 30)
        val same = LinkedList.sameVolume(job.folder, app.filesDir)
        space("The download folder", toGet + (1L shl 30) + if (same) toBuild else 0, job.folder.usableSpace)
        if (!same) space("The Thor's internal storage", toBuild, app.filesDir.usableSpace)

        val byHand = get(job, download, missing, names, found)
        if (byHand.isNotEmpty()) {
            val about = todo.associateBy { archives.getValue(it).hash }
            _state.value = State(job.title, Phase.BY_HAND, "${byHand.size} FILES NEED YOU", byHand = byHand.map { h -> h.copy(note = about[h.hash]?.instructions.orEmpty(), page = h.page.ifEmpty { job.about.getProperty("website").orEmpty() }) }, canSkip = true)
            return
        }

        show(job, "INSTALLING")
        LinkedList.begin(app.filesDir, job.name, "collection", update = true)
        installer.run()
        val old = File(store, "mods").walkTopDown().filter { it.isFile && it.name.endsWith(".dll", true) && it.parentFile?.name.equals("plugins", true) && SksePlugins.isOldBuild(it) }.map { it.name }.distinct().toList()
        val notes = ArrayList<String>()
        if (old.isNotEmpty()) notes += "Made for an older Skyrim, so switched off while you play: ${old.joinToString()}"
        val left = c.mods.filter { id(it) in skipped }
        if (left.isNotEmpty()) notes += "Left out by you: ${left.joinToString { it.name }}"
        notes += installer.notes
        val said = listOf(NexusApi.bbcodeToText(c.instructions)) + selected.filter { it.instructions.isNotBlank() }.map { "${it.name}: ${it.instructions}" }
        File(store, NOTES).writeText((said.flatMap { it.lines() } + notes).filter { it.isNotBlank() }.joinToString("\n"))
        File(store, ABOUT).writer().use { job.about.store(it, null) }
        runCatching { ListFixes.update(app.filesDir, URL(ListFixes.MANIFEST).openConnection().run { connectTimeout = 15_000; readTimeout = 15_000; getInputStream().bufferedReader().use { it.readText() } }) }
        _updates.value = _updates.value - job.name
        LinkedList.finish(app.filesDir, job.name)
        jobFile().delete()
        File(home(), "collection").deleteRecursively()
        note("Ready to play")
        _state.value = State(job.title, Phase.READY, "READY", store = store, lines = notes)
    }

    /** Goes on without the files that are still waiting for the player (collections only: a Wabbajack list needs every file). */
    fun skipWaiting(context: Context) {
        val s = _state.value ?: return; val p = job()?.about ?: return
        if (working || s.phase != Phase.BY_HAND || !s.canSkip) return
        p.setProperty("skip", (p.getProperty("skip").orEmpty().split(' ') + s.byHand.map { java.lang.Long.toHexString(it.hash) }).filter { it.isNotEmpty() }.distinct().joinToString(" "))
        jobFile().writer().use { p.store(it, null) }
        ModManager.cancelFreeConfirm()
        resume(context)
    }

    private fun space(where: String, need: Long, free: Long) { if (free < need) throw IOException("$where needs ${gb(need)} GB free and has ${gb(free)} GB") }

    private const val BANS = "https://raw.githubusercontent.com/wabbajack-tools/opt-out-lists/master/Bans.yml"
    /** Sites that are gone, or content only the game itself can download. */
    private val NOWHERE = setOf("Bethesda", "TESAlliance", "DeprecatedLoversLab")

    /** Downloads a few at a time. Returns what the player has to fetch. */
    private fun get(job: Job, download: MjDownload, missing: List<MjArchive>, names: Map<MjArchive, File>, found: MutableMap<Long, File>): List<Hand> {
        if (missing.isEmpty()) return emptyList()
        val total = missing.sumOf { it.size }
        val bytes = ConcurrentHashMap<Long, Long>()
        val count = AtomicInteger()
        val hand = java.util.Collections.synchronizedList(ArrayList<Hand>())
        val failed = java.util.Collections.synchronizedList(ArrayList<String>())
        val inARow = AtomicInteger()
        val began = System.currentTimeMillis()
        val meter = MjMeter()
        val active = ConcurrentHashMap<Long, MjArchive>()
        note("${missing.size} files to download, ${gb(total)} GB, ${LauncherSettings.get(LauncherSettings.listDownloads)} at once")
        var shown = 0L
        fun report() {
            val now = System.currentTimeMillis()
            if (now - shown < 500) return
            shown = now
            val got = bytes.values.sum()
            val left = meter.left(total - got)
            val limit = LauncherSettings.get(LauncherSettings.listSpeed).takeIf { it[0].isDigit() }
            val live = Live(meter.speed(), left, began, active.values.map { Active(it.name, bytes[it.hash] ?: 0, it.size) }.sortedBy { it.name.lowercase() }, count.get(), missing.size, failed.size, limit)
            show(job, "DOWNLOADING  ${gb(got)} OF ${gb(total)} GB", "${count.get()} of ${missing.size} files  ·  ${"%.1f".format(live.speed / 1e6)} MB/s" + (if (limit != null) " (your limit: $limit)" else "") + if (left >= 0) "  ·  ${MjMeter.time(left)} left" else "", got.toFloat() / total, live)
        }
        val pool = Executors.newFixedThreadPool(LauncherSettings.get(LauncherSettings.listDownloads).toIntOrNull() ?: 3)
        try {
            val jobs = missing.map { a ->
                pool.submit {
                    val to = names.getValue(a)
                    val start = System.currentTimeMillis()
                    active[a.hash] = a
                    try {
                        var fresh = 0L
                        val hash = download.fetch(a, to) { n -> bytes.put(a.hash, n)?.let { old -> if (n > old) { fresh += n - old; meter.add(n - old) } }; report() }
                        LinkedList.settle(to)
                        hashes.put(to, hash)
                        found[a.hash] = to
                        bytes[a.hash] = a.size; count.incrementAndGet(); inARow.set(0)
                        val s = (System.currentTimeMillis() - start).coerceAtLeast(1)
                        note("Downloaded ${a.name}, ${"%.1f".format(a.size / 1e6)} MB in ${"%.1f".format(s / 1000.0)} s (${"%.1f".format(fresh / 1000.0 / s)} MB/s)")
                    } catch (e: MjDownload.ByHand) { hand += byHand(a, e.page); note("${a.name} has to be downloaded by you") } catch (e: MjInstaller.Stopped) { throw e } catch (e: MjDownload.Final) { throw IOException("${a.name}: ${e.message}", e) } catch (e: Exception) {
                        if (Thread.currentThread().isInterrupted || e is InterruptedException) throw MjInstaller.Stopped()
                        // One bad file shouldn't stop a night's downloads; a dead connection should.
                        Timber.w(e, "ModJack: ${a.name}")
                        failed += "${a.name}: ${e.message}"
                        note("Failed: ${a.name}: ${e.message}")
                        if (inARow.incrementAndGet() >= 10) throw IOException("Downloads keep failing (${e.message}). Check the connection, then carry on.", e)
                    } finally { active.remove(a.hash) }
                }
            }
            // Looked at every second, so the numbers also move when nothing arrives.
            for (j in jobs) while (true) try { j.get(1, TimeUnit.SECONDS); break } catch (e: java.util.concurrent.TimeoutException) { report() }
        } catch (e: ExecutionException) { throw e.cause ?: e } finally { pool.shutdownNow(); pool.awaitTermination(2, TimeUnit.MINUTES) }
        if (failed.isNotEmpty()) throw Trouble("${failed.size} of ${missing.size} files couldn't be downloaded. CARRY ON tries them again.", failed.toList())
        return hand.toList()
    }

    private fun byHand(a: MjArchive, page: String) = a.source.run { if (type == "Nexus") Hand(a.hash, a.name, a.size, page, MjDownload.domain(text("GameName").ifEmpty { text("Game") }), long("ModID"), long("FileID"), a.md5)
        else Hand(a.hash, a.name, a.size, page, null, 0, 0, a.md5) }

    private fun onWabbajack(url: String) = "authored-files.wabbajack.org" in url || ".b-cdn.net" in url || "build.wabbajack.org/authored_files/download/" in url
    private fun listAddress(url: String) = url.replace("https://build.wabbajack.org/authored_files/download/", "https://authored-files.wabbajack.org/")

    private fun downloader(link: String? = null) = MjDownload({ domain, mod, file ->
        val key = ModManager.apiKey() ?: throw MjDownload.Final("Sign in to Nexus Mods first (GET MODS)")
        when {
            link != null -> link
            ModManager.account.value?.premium != true -> null   // Nexus gives free accounts links only through its page
            else -> try { NexusApi.link(key, domain, mod, file) } catch (e: IOException) {
                when (e.message) { "PREMIUM_ONLY" -> null; "Nexus said 429" -> throw MjDownload.Http(429, 60_000); "Nexus said 404" -> throw MjDownload.Http(404, 0); "That API key wasn't accepted" -> throw MjDownload.Final(e.message!!); else -> throw e }
            }
        }
    }, ::halted, pace = pace::took, said = ::note)
    private val pace = MjPace { (LauncherSettings.get(LauncherSettings.listSpeed).substringBefore(' ').toLongOrNull() ?: 0) * 1_000_000 }

    /** Looks for files the player downloads with a browser, so CHECK AGAIN isn't needed. */
    private fun watch(folder: File) {
        scope.launch {
            val seen = HashMap<String, Long>()
            while (!working && _state.value?.phase == Phase.BY_HAND) {
                delay(4000)
                val waiting = _state.value?.byHand.orEmpty().associateBy { it.size }
                for (f in listOf(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), folder).flatMap { it.listFiles().orEmpty().toList() }) {
                    val h = waiting[f.length()] ?: continue
                    val key = "${f.path}|${f.lastModified()}"
                    if (!f.isFile || seen.put(key, f.length()) != null || runCatching { hashes.matches(f, MjArchive(h.hash, h.name, h.size, MjSource("", emptyMap()), h.md5?.ifEmpty { null })) }.getOrDefault(false).not()) continue
                    _state.update { s -> if (s?.phase != Phase.BY_HAND || h !in s.byHand) s else s.copy(byHand = s.byHand - h, title = "${s.byHand.size - 1} FILES NEED YOU") }
                }
                if (running.get() == 0 && _state.value?.let { it.phase == Phase.BY_HAND && it.byHand.isEmpty() } == true) { resume(app); return@launch }
            }
        }
    }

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
        _state.update { s -> s?.copy(byHand = s.byHand - h, title = "${s.byHand.size - 1} FILES NEED YOU") }
        running.incrementAndGet()
        if (!askNext()) ModManager.cancelFreeConfirm()
        scope.launch {
            try {
                val a = MjArchive(h.hash, h.name, h.size, MjSource("Nexus", mapOf("GameName" to h.domain, "ModID" to "$mod", "FileID" to "$file")), h.md5)
                val to = File(job.folder, java.lang.Long.toHexString(h.hash) + "-" + MjDownload.fileName(a, listOf(a)))
                hashes.put(to, downloader(link()).fetch(a, to).also { LinkedList.settle(to) })
            } catch (e: Exception) {
                ModManager.postNotice("${h.name}: ${e.message}")
                _state.update { s -> s?.copy(byHand = s.byHand + h, title = "${s.byHand.size + 1} FILES NEED YOU") }
            }
            if (running.decrementAndGet() == 0 && _state.value?.let { it.phase == Phase.BY_HAND && it.byHand.isEmpty() } == true) resume(app)
        }
        return true
    }
}

/** 7z, RAR (4 and 5) and zips Java can't read. */
private object LibArchive : MjExtractor {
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
                val name = MjList.norm(ArchiveEntry.pathnameUtf8(entry)?.takeIf { it.isNotBlank() } ?: ArchiveEntry.pathname(entry)?.toString(Charsets.ISO_8859_1) ?: continue)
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
