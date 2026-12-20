package com.skyrimayn

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Properties

/**
 * Plays a Mod Organizer 2 / Wabbajack list without running Mod Organizer.
 *
 * Wabbajack, or Jackify on Linux, installs the list. [bringIn] moves or copies the finished folder into the app's own
 * storage, because Skyrim reads thousands of loose files very slowly from shared storage (see ModOverlay). [build]
 * then makes what Mod Organizer would have shown the game: one game folder, made of links, with the profile's mods
 * stacked in the profile's order. Changing profile only rebuilds the links.
 *
 * Layout in the app's storage:
 *  - mo2lists/<list>/                    the list itself: ModOrganizer.ini, mods/, profiles/, overwrite/, its game folder
 *  - mo2lists/.incoming-<list>           there while a list is being brought in, so an interrupted one can carry on
 *  - mo2link/<list>/<game folder name>/  the merged game folder Wine is pointed at
 *  - mo2link/<list>/generated/           files the game wrote into Data, kept when the folder is rebuilt
 *  - mo2link/<list>/plugins.txt          this list's load order (the app's own mods keep theirs)
 *  - mo2link/active.properties           the list in use; absent when none is
 *
 * This is a world of its own: the app's mod manager and its mirror (ModOverlay) aren't touched by it. Plain Java
 * file calls only, so it can be tested off the device.
 */
object LinkedList {
    data class Setup(val source: File, val profile: String) {
        val name: String get() = source.name
        val profileDir: File get() = File(source, "profiles/$profile")
    }

    /** Raised when the linked layout changes, so a folder built by an older version is rebuilt. */
    private const val FORMAT = 3

    /**
     * Never taken from a list for the game's main folder: the game itself and its Steam DLL (the player's own copy is
     * used), our companion loader, and ENB/ReShade, which would replace DXVK.
     */
    internal val SKIP_ROOT = setOf("skyrimse.exe", "skyrimselauncher.exe", "steam_api64.dll", "dinput8.dll", "d3d11.dll", "dxgi.dll", "skyrimayn")
    /** Where Wabbajack puts files the player would copy next to SkyrimSE.exe (SKSE, for example), lowercased. */
    private val GAME_FOLDER_FILES = setOf("game folder files", "files requiring manual install", "game root files", "root files", "root folder files")
    internal const val SKSE_LOADER = "skse64_loader.exe"
    /** Folders with something else in them. */
    private val OTHER = setOf("mods", "profiles", "overwrite", "downloads")

    /**
     * Which folders of a list hold files for next to SkyrimSE.exe, out of all its [paths] (lowercased, with "/"). Authors
     * name them as they like ("Files Requiring Manual Install"), so the Script Extender's loader tells. [stock]: the
     * list's own game folder, which is used as a whole.
     */
    internal fun gameFolders(paths: Sequence<String>, stock: String?): Set<String> {
        val named = HashSet<String>(); val loader = HashSet<String>()
        for (p in paths) {
            val top = p.substringBefore('/', "")
            if (top.isEmpty() || top in OTHER || stock != null && p.startsWith("$stock/")) continue
            if (top in GAME_FOLDER_FILES) named += top
            if (p.endsWith("/$SKSE_LOADER") && p.count { it == '/' } <= 3) loader += p.substringBeforeLast('/')
        }
        // "Game Folder Files/Skyrim Root/skse64_loader.exe": the inner folder is the one to copy from.
        return loader + named.filter { n -> loader.none { it.startsWith("$n/") } }
    }
    private fun gameFolderFiles(source: File): List<File> {
        val stock = stockGame(source)
        val tops = source.listFiles().orEmpty().filter { it.isDirectory && it.name.lowercase() !in OTHER }
        val byPath = HashMap<String, File>()
        fun path(f: File) = f.relativeTo(source).invariantSeparatorsPath.lowercase().also { byPath[it] = f }
        val files = tops.asSequence().flatMap { t -> t.walkTopDown().maxDepth(3).onEnter { it != stock }.filter { it.isFile } }.map { f -> generateSequence(f.parentFile) { it.parentFile }.takeWhile { it != source }.forEach(::path); path(f) }.toList()
        return gameFolders(files.asSequence(), null).mapNotNull { byPath[it] }
    }

    /** The list has Script Extender plugins, but the Script Extender itself is nowhere: hardly any of it would work. */
    fun lacksSkse(source: File, game: File?): Boolean {
        val mods = File(source, "mods").listFiles().orEmpty().filter { it.isDirectory }
        return mods.any { m -> m.has("SKSE")?.has("Plugins")?.listFiles()?.any { it.name.endsWith(".dll", true) } == true } && !hasSkse(source, game, mods)
    }
    private fun File.has(name: String) = listFiles()?.firstOrNull { it.name.equals(name, true) }
    private fun hasSkse(source: File, game: File?, mods: List<File>) =
        (listOfNotNull(game, stockGame(source)) + gameFolderFiles(source) + mods.mapNotNull { it.has("Root") }).any { it.has(SKSE_LOADER) != null }

    /** The companion's own plugin: the app copies it in before every launch. */
    private const val COMPANION = "data/skse/plugins/skyrimayn.dll"
    /** Folders that are always real, never one link: the app, SKSE and its plugins write here. */
    private val REAL_DIRS = setOf("data", "data/skse", "data/skse/plugins")

    private fun home(filesDir: File) = File(filesDir, "mo2link")
    private fun stateFile(filesDir: File) = File(home(filesDir), "active.properties")
    private fun listHome(filesDir: File, s: Setup) = File(home(filesDir), s.name)
    fun rootFor(filesDir: File, s: Setup, game: File) = File(listHome(filesDir, s), game.name)
    fun pluginsFile(filesDir: File, s: Setup) = File(listHome(filesDir, s), "plugins.txt")
    private fun generated(filesDir: File, s: Setup) = File(listHome(filesDir, s), "generated")
    private fun stamp(filesDir: File, s: Setup) = File(listHome(filesDir, s), "built.txt")

    // ---------------------------------------------------------------- which list is in use

    fun active(filesDir: File): Setup? {
        val f = stateFile(filesDir)
        if (!f.isFile) return null
        val p = Properties().apply { f.reader().use(::load) }
        return Setup(File(p.getProperty("source") ?: return null), p.getProperty("profile") ?: return null)
    }

    fun activate(filesDir: File, s: Setup) {
        val f = stateFile(filesDir).apply { parentFile?.mkdirs() }
        Properties().apply { setProperty("source", s.source.path); setProperty("profile", s.profile) }
            .let { p -> f.writer().use { p.store(it, null) } }
    }

    /** Goes back to the app's own mods. The list's folder and what the game generated for it are kept. */
    fun deactivate(filesDir: File) { stateFile(filesDir).delete() }

    // ---------------------------------------------------------------- reading the setup

    /** The folder's profiles that have a mod list, A to Z. Throws with a message for the player. */
    fun profiles(source: File): List<String> {
        if (!File(source, "mods").isDirectory) throw IOException("No mods folder there. Pick the list's install folder (the one with ModOrganizer.ini).")
        return File(source, "profiles").listFiles { f -> File(f, "modlist.txt").isFile }?.map { it.name }?.sortedBy { it.lowercase() }
            ?.takeIf { it.isNotEmpty() } ?: throw IOException("That folder has no Mod Organizer profiles.")
    }

    /** The profile Mod Organizer would open (selected_profile), when it's one of [profiles]. */
    fun selectedProfile(source: File, profiles: List<String>): String? =
        iniValue(source, "selected_profile")?.let { want -> profiles.firstOrNull { it.equals(want, true) } }

    /**
     * The list's own copy of the game ("Stock Game", "Game Root", ...), if it has one. gamePath is an absolute
     * path on the PC, so its end is looked up inside the list's folder: the game can be a folder or two down.
     */
    fun stockGame(source: File): File? {
        val parts = iniValue(source, "gamePath")?.replace('\\', '/')?.split('/')?.filter { it.isNotEmpty() } ?: return null
        for (n in minOf(3, parts.size) downTo 1) {
            var at: File? = source
            for (p in parts.takeLast(n)) at = at?.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(p, true) }
            if (at != null && File(at, "Data").isDirectory) return at
        }
        return null
    }

    /** One value from ModOrganizer.ini. Qt writes byte strings as @ByteArray(...), with backslashes doubled. */
    private fun iniValue(source: File, key: String): String? =
        File(source, "ModOrganizer.ini").takeIf { it.isFile }?.useLines { lines ->
            lines.firstOrNull { it.trimStart().startsWith("$key=", true) }
        }?.substringAfter('=')?.trim()?.removeSurrounding("@ByteArray(", ")")?.replace("\\\\", "\\")?.takeIf { it.isNotEmpty() }

    /** Enabled mods, lowest priority first. modlist.txt is written highest first; "_separator" rows are headings. */
    fun enabledMods(modlist: List<String>): List<String> =
        modlist.map { it.trim() }.filter { it.startsWith("+") }.map { it.drop(1) }.filterNot { it.endsWith("_separator", true) }.reversed()

    fun disabledMods(modlist: List<String>): List<String> =
        modlist.map { it.trim() }.filter { it.startsWith("-") }.map { it.drop(1) }.filterNot { it.endsWith("_separator", true) }.reversed()

    /** The profile's mods that are in the app's storage and whether they're on, the one that wins a conflict first. */
    fun mods(s: Setup): List<Pair<String, Boolean>> {
        val here = File(s.source, "mods").list().orEmpty().map { it.lowercase() }.toSet()
        return File(s.profileDir, "modlist.txt").readLines().map { it.trim() }.filter { (it.startsWith("+") || it.startsWith("-")) && !it.endsWith("_separator", true) && it.drop(1).lowercase() in here }.map { it.drop(1) to it.startsWith("+") }
    }

    /** Switches mods of the profile on or off. Plugins of a mod that goes on join the end of the load order, as in Mod Organizer. Needs a [build]. */
    fun setMods(s: Setup, on: Map<String, Boolean>) {
        val want = on.mapKeys { it.key.lowercase() }
        val list = File(s.profileDir, "modlist.txt"); val text = list.readText()
        val now = mods(s).associate { it.first.lowercase() to it.second }
        list.writeText(text.split("\n").joinToString("\n") { l -> val t = l.trim(); if (t.isNotEmpty() && t[0] in "+-") want[t.drop(1).lowercase()]?.let { (if (it) "+" else "-") + l.trimStart().drop(1) } ?: l else l })
        val new = want.filter { (n, y) -> y && now[n] == false }.keys
        val added = File(s.source, "mods").listFiles().orEmpty().filter { it.name.lowercase() in new }.flatMap { it.list().orEmpty().toList() }.filter { it.substringAfterLast('.').lowercase() in setOf("esp", "esm", "esl") }
        val plugins = File(s.profileDir, "plugins.txt"); val lines = if (plugins.isFile) plugins.readLines().filter { it.isNotBlank() } else emptyList()
        val names = added.map { it.lowercase() }.toSet()
        val known = lines.map { it.trim().removePrefix("*").lowercase() }.toSet()
        if (added.isNotEmpty()) plugins.writeText((lines.map { l -> if (l.trim().lowercase() in names) "*" + l.trim() else l } + added.filter { it.lowercase() !in known }.map { "*$it" }).joinToString("\r\n", postfix = "\r\n"))
    }

    /**
     * Which of the player's own Data files a list with its own game folder uses. They aren't stored with the list; and
     * the player's other Data files (Creations the list doesn't have) must not reach the game, as in Mod Organizer.
     */
    private fun ownFiles(store: File) = File(store, "own-game-files.txt")
    internal fun writeOwnFiles(store: File, gamePaths: List<String>) = ownFiles(store).writeText(gamePaths.joinToString("\n") { it.replace('\\', '/').lowercase() })
    /** Says which files of the player's game folder to leave out, by path; nothing when the list has no say in it. */
    private fun leftOut(source: File): (String) -> Boolean {
        val f = ownFiles(source)
        if (!f.isFile || stockGame(source) == null) return { false }
        val used = f.readLines().filter { it.isNotEmpty() }.flatMap { p -> p.indices.filter { p[it] == '/' }.map { p.substring(0, it) } + p }.toHashSet()
        return { it.startsWith("data/") && it !in used }
    }

    // ---------------------------------------------------------------- bringing a list into the app's storage

    private fun lists(filesDir: File) = File(filesDir, "mo2lists")
    fun storeFor(filesDir: File, source: File) = File(lists(filesDir), source.name)
    private fun marker(filesDir: File, name: String) = File(lists(filesDir), ".incoming-$name")

    /** Lists that are completely in the app's storage, A to Z. */
    fun stored(filesDir: File): List<File> = lists(filesDir).listFiles { f -> f.isDirectory && !marker(filesDir, f.name).exists() }
        ?.sortedBy { it.name.lowercase() }.orEmpty()

    /** Space left free on top of what a list needs. */
    private const val SPARE = 1L shl 30

    /** Free space needed: moving within one volume only ever holds one file twice; anything else needs room for all of it. */
    internal fun spaceNeeded(sizes: List<Long>, move: Boolean, sameVolume: Boolean): Long =
        SPARE + if (move && sameVolume) sizes.maxOrNull() ?: 0L else sizes.sum()

    /**
     * Moves or copies the list in [source] into the app's storage and returns it there. Takes the mods that any
     * profile uses, the profiles, overwrite and the list's own game folder; downloads and tools stay behind.
     * A moved file is only deleted from [source] once its copy is complete and on disk. Interrupted? Call it again
     * with the same folder. A newer version of a stored list replaces it.
     */
    @Synchronized fun bringIn(filesDir: File, source: File, game: File, move: Boolean, onFile: (Long, Long, String) -> Unit = { _, _, _ -> }): File {
        val store = storeFor(filesDir, source)
        val modlists = profiles(source).associateWith { File(source, "profiles/$it/modlist.txt").readLines() }
        val used = modlists.values.flatMap(::enabledMods).map { it.lowercase() }.toSet()
        fun modFolders(base: File) = File(base, "mods").listFiles().orEmpty().filter { it.isDirectory && it.name.lowercase() in used }
        val here = modFolders(source)

        val version = modlists.toSortedMap().toString().hashCode().toString()
        val mark = marker(filesDir, source.name)
        val carryOn = mark.isFile && mark.readText() == version
        if (!carryOn && store.exists()) {
            // Replacing what's stored: never with a folder whose mods were already moved out of it.
            val names = here.map { it.name.lowercase() }.toSet()
            if (modFolders(store).any { it.name.lowercase() !in names }) throw IOException("This folder is missing mods that ${source.name} in the app has. Was it already moved in?")
        }
        if (!carryOn && !store.exists() && here.isEmpty()) throw IOException("None of the list's mods are in its mods folder. Copy the whole folder again.")

        // What to bring, as source file to path in the store.
        val plan = ArrayList<Pair<File, String>>()
        fun plan(dir: File, skip: (String) -> Boolean = { false }) {
            dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".mohidden", true) }.forEach { f ->
                if (!skip(f.relativeTo(dir).invariantSeparatorsPath)) plan += f to f.relativeTo(source).invariantSeparatorsPath
            }
        }
        here.forEach { plan(it) }
        File(source, "overwrite").takeIf { it.isDirectory }?.let { plan(it) }
        gameFolderFiles(source).forEach { plan(it) }
        val stock = stockGame(source)
        // The stock game's big archives are normally the player's own, byte for byte: don't store them twice.
        val ownArchives = File(game, "Data").listFiles().orEmpty().filter { it.name.endsWith(".bsa", true) }.associate { "data/${it.name.lowercase()}" to it.length() }
        val own = ArrayList<String>()
        stock?.let { s -> plan(s) { rel -> (ownArchives[rel.lowercase()]?.let { it == File(s, rel).length() } == true).also { if (it) own += rel } } }

        val old = if (carryOn) 0L else if (store.exists()) store.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
        val todo = plan.filter { (f, rel) -> File(store, rel).let { !carryOn || !it.isFile || it.length() != f.length() } }
        val total = plan.sumOf { it.first.length() }
        val sameVolume = sameVolume(source, filesDir)
        val need = spaceNeeded(todo.map { it.first.length() }, move, sameVolume)
        val free = filesDir.usableSpace + old
        if (free < need) throw IOException("Needs ${need / 1_000_000_000 + 1} GB free, there is ${free / 1_000_000_000} GB")

        lists(filesDir).mkdirs()
        // From here on the stored list is incomplete: it isn't offered, and can't be played, until this finishes.
        mark.writeText(version)
        if (active(filesDir)?.source == store) deactivate(filesDir)
        if (!carryOn) removeTree(store)
        store.mkdirs()
        // Small, and needed to carry on, so always copied.
        File(source, "ModOrganizer.ini").takeIf { it.isFile }?.copyTo(File(store, "ModOrganizer.ini"), overwrite = true)
        File(source, "profiles").copyRecursively(File(store, "profiles"), overwrite = true)
        File(store, "mods").mkdirs()
        stock?.let { File(store, "${it.relativeTo(source).path}/Data").mkdirs(); writeOwnFiles(store, own) }

        var done = 0L
        for ((from, rel) in plan) {
            val to = File(store, rel)
            val size = from.length()
            onFile(done, total, rel.split('/').let { if (it[0] == "mods") it[1] else it[0] })
            if (!(to.isFile && to.length() == size)) bring(from, to, size, move)
            if (move && !from.delete()) throw IOException("Couldn't remove ${from.name} after moving it")
            done += size
        }
        if (move) (here + listOfNotNull(stock)).forEach(::removeEmptyFolders)
        mark.delete()
        return store
    }

    /**
     * For a list that is installed straight into the app's storage (see ModJack): its folder there, kept from an
     * earlier try at the same [version] and emptied otherwise; with [update], a finished older version is also kept, to
     * be changed into the new one. Not offered or playable until [finish].
     */
    @Synchronized fun begin(filesDir: File, name: String, version: String, update: Boolean = false): File {
        val store = File(lists(filesDir), name).apply { parentFile?.mkdirs() }
        val mark = marker(filesDir, name)
        val keep = keeps(filesDir, name, version) && (update || mark.isFile)
        mark.writeText(version)
        if (active(filesDir)?.source == store) deactivate(filesDir)
        if (!keep) removeTree(store)
        store.mkdirs()
        return store
    }
    /** Whether what's stored can be built on: a finished list, or one that stopped halfway to this same [version]. */
    fun keeps(filesDir: File, name: String, version: String) = marker(filesDir, name).let { !it.isFile || it.readText() == version }
    fun finish(filesDir: File, name: String) { marker(filesDir, name).delete() }
    fun unfinished(filesDir: File, name: String) = marker(filesDir, name).isFile
    fun storeNamed(filesDir: File, name: String) = File(lists(filesDir), name)

    /** Whether two folders share their free space. The shared view of a disk and the disk itself can differ slightly. */
    fun sameVolume(a: File, b: File) = kotlin.math.abs(a.totalSpace - b.totalSpace) <= b.totalSpace / 100

    /** Cards round file dates when they're next mounted: set one that survives, so the file is still recognized. */
    fun settle(f: File) { f.setLastModified(f.lastModified() / 2000 * 2000) }

    private fun bring(from: File, to: File, size: Long, sync: Boolean) {
        to.parentFile?.mkdirs()
        val tmp = File(to.path + ".incoming")
        from.inputStream().use { i ->
            java.io.FileOutputStream(tmp).use { o ->
                i.copyTo(o, 1 shl 20)
                if (sync) o.fd.sync()   // the original is deleted next
            }
        }
        if (tmp.length() != size) { tmp.delete(); throw IOException("${from.name} wasn't copied completely") }
        tmp.setLastModified(from.lastModified())
        if (!tmp.renameTo(to)) throw IOException("Couldn't write ${to.name}")
    }

    private fun removeEmptyFolders(dir: File) {
        dir.walkBottomUp().filter { it.isDirectory && it.list()?.isEmpty() == true }.forEach { it.delete() }
    }

    /** Deletes a stored list and everything made for it. */
    @Synchronized fun delete(filesDir: File, store: File) {
        require(store.parentFile == lists(filesDir)) { "Not a stored list: $store" }
        if (active(filesDir)?.source == store) deactivate(filesDir)
        marker(filesDir, store.name).writeText("")   // half deleted is never offered
        removeTree(File(home(filesDir), store.name))
        removeTree(store)
        marker(filesDir, store.name).delete()
    }

    // ---------------------------------------------------------------- building

    /** Mods known not to work outside Windows, one lowercased name per line (see ListFixes). They're left out of every list. */
    private fun offFile(home: File) = File(home, "mods-that-dont-work.txt")
    fun switchOff(filesDir: File, mods: Collection<String>) { offFile(home(filesDir)).apply { parentFile?.mkdirs() }.writeText(mods.map { it.lowercase() }.sorted().joinToString("\n")) }
    private fun switchedOff(filesDir: File) = offFile(home(filesDir)).takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }?.toSet().orEmpty()

    /** Enabled mods the last [build] found no folder for: usually a list that wasn't copied completely. */
    @Volatile var lastMissing: List<String> = emptyList()
        private set

    /** Changes whenever a rebuild is needed for a reason we can see cheaply. */
    private fun signature(s: Setup, game: File, skse: Map<String, File>): String {
        val list = File(s.profileDir, "modlist.txt").readText().hashCode()
        val gameFiles = (game.list().orEmpty().toList() + File(game, "Data").list().orEmpty()).map { it.lowercase() }.sorted().hashCode()
        return "$FORMAT|${s.source.path}|${s.profile}|${game.path}|$list|$gameFiles|${offFile(home(s.source.parentFile!!.parentFile!!)).let { if (it.isFile) it.readText().hashCode() else 0 }}|${skse.size}"
    }

    fun isBuilt(filesDir: File, s: Setup, game: File, skse: Map<String, File> = emptyMap()): Boolean =
        rootFor(filesDir, s, game).isDirectory && stamp(filesDir, s).let { it.isFile && it.readText() == signature(s, game, skse) }

    /**
     * Builds (or rebuilds) the merged game folder and returns it. Nothing in [game] or in the list's folder is
     * changed, apart from making sure the app's own SkyrimAYN folder exists in [game]. [onMod] reports each mod folder as it is read.
     * [skse]: the app's own Script Extender, by its path in the game folder, for a list that doesn't bring one.
     */
    @Synchronized fun build(filesDir: File, s: Setup, game: File, skse: Map<String, File> = emptyMap(), onMod: (Int, Int, String) -> Unit = { _, _, _ -> }): File {
        if (!File(game, "SkyrimSE.exe").isFile) throw IOException("Skyrim folder not found: $game")
        // Must exist before it's linked, or the game would make its own inside the merged folder (see ModOverlay, #13).
        File(game, "SkyrimAYN").mkdirs()
        val modlist = File(s.profileDir, "modlist.txt")
        if (!modlist.isFile) throw IOException("Can't find the list's folder any more: ${s.source}")
        val off = switchedOff(filesDir)
        val names = enabledMods(modlist.readLines()).filterNot { n -> n.lowercase() in off || n.replace(Regex("^\\[.*?]\\s*"), "").lowercase() in off }
        val folders = File(s.source, "mods").listFiles().orEmpty().filter { it.isDirectory }.associateBy { it.name.lowercase() }
        val missing = names.filter { it.lowercase() !in folders }
        // Every mod missing means the wrong folder. Some missing can be normal (Mod Organizer skips them too), so report it.
        if (names.isNotEmpty() && missing.size == names.size) throw IOException("None of the list's mods are in its mods folder. Copy the whole folder again.")
        lastMissing = missing

        val root = rootFor(filesDir, s, game)
        keepGenerated(root, generated(filesDir, s))
        stamp(filesDir, s).delete()
        removeTree(root)
        val top = Node()
        add(top, game, "", fromGame = true, skip = leftOut(s.source))
        stockGame(s.source)?.let { add(top, it, "") }
        gameFolderFiles(s.source).forEach { add(top, it, "") }
        // Before the mods: a list may replace some of its scripts.
        if (skse.isNotEmpty() && !hasSkse(s.source, game, names.mapNotNull { folders[it.lowercase()] })) for ((path, f) in skse) {
            var at = top.also { it.mixed() }
            for (part in path.split('/')) at = at.child(part).also { it.mixed() }
            at.children.clear(); at.file = f
        }
        val data = top.child("Data")
        names.forEachIndexed { i, n ->
            onMod(i + 1, names.size, n)
            folders[n.lowercase()]?.let { addMod(top, data, it) }
        }
        File(s.source, "overwrite").takeIf { it.isDirectory }?.let { addMod(top, data, it) }
        generated(filesDir, s).takeIf { it.isDirectory }?.let { add(data, it, "data") }
        data.child("SKSE").child("Plugins")
        write(top, root, "")
        File(s.profileDir, "plugins.txt").takeIf { it.isFile }?.copyTo(pluginsFile(filesDir, s), overwrite = true)
        stamp(filesDir, s).writeText(signature(s, game, skse))
        return root
    }

    /** The engine only starts a game whose folder has this file. A rebuild takes it away, and a link to it can lead nowhere. */
    internal const val INSTALLED = ".download_complete"
    fun markInstalled(root: File): Boolean {
        val f = File(root, INSTALLED)
        if (f.exists()) return true
        return runCatching { Files.deleteIfExists(f.toPath()); f.createNewFile() }.getOrDefault(false)
    }

    /** One path in the merged folder: a file from its winning source, or a folder of children. */
    private class Node {
        /** Lowercased name to (spelling, node): Skyrim doesn't care about case, the app's storage does. */
        val children = LinkedHashMap<String, Pair<String, Node>>()
        var file: File? = null
        /** Set while exactly one source folder supplies this whole folder, unfiltered: it can be a single link. */
        var only: File? = null
        private var sources = 0

        fun child(name: String): Node = children.getOrPut(name.lowercase()) { name to Node() }.second
        fun from(dir: File) { only = if (++sources == 1) dir else null }
        /** It also has files that come from nowhere else, so it can never be one link. */
        fun mixed() { sources++; only = null }
    }

    /** Returns false if something below [dir] was left out, so no folder above it may be a single link. */
    private fun add(node: Node, dir: File, rel: String, fromGame: Boolean = false, skip: (String) -> Boolean = { false }): Boolean {
        node.file = null
        node.from(dir)
        var whole = true
        for (f in dir.listFiles().orEmpty()) {
            val lower = f.name.lowercase()
            val path = if (rel.isEmpty()) lower else "$rel/$lower"
            val out = when {
                lower.endsWith(".mohidden") || path == COMPANION || skip(path) -> true
                // An older launch may have left our loader there; a link to it would be written through.
                fromGame -> path == "dinput8.dll"
                else -> rel.isEmpty() && lower in SKIP_ROOT
            }
            if (out) { whole = false; continue }
            val c = node.child(f.name)
            if (f.isDirectory) { if (!add(c, f, path, fromGame, skip)) whole = false }
            else { c.children.clear(); c.only = null; c.file = f }
        }
        if (!whole) node.only = null
        return whole
    }

    /** A mod folder is Data content, except "Root" (Root Builder's convention), which belongs next to SkyrimSE.exe. */
    private fun addMod(top: Node, data: Node, mod: File) {
        add(data, mod, "data") { it == "data/root" || it == "data/meta.ini" || it == "data/fomod" }
        mod.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("Root", true) }?.let { add(top, it, "") }
    }

    private fun write(node: Node, at: File, rel: String) {
        at.mkdirs()
        for ((lower, entry) in node.children) {
            val (name, c) = entry
            val path = if (rel.isEmpty()) lower else "$rel/$lower"
            // Exact spelling for the folders the app itself writes to.
            val dst = File(at, when (path) { "data" -> "Data"; "data/skse" -> "SKSE"; "data/skse/plugins" -> "Plugins"; else -> name })
            val whole = c.only
            when {
                c.file != null -> Files.createSymbolicLink(dst.toPath(), c.file!!.toPath())
                whole != null && path !in REAL_DIRS -> Files.createSymbolicLink(dst.toPath(), whole.toPath())
                else -> write(c, dst, path)
            }
        }
    }

    /** Real files in the merged Data folder were written by the game or SKSE plugins: move them out of harm's way. */
    private fun keepGenerated(root: File, into: File) {
        val data = File(root, "Data")
        fun walk(dir: File) {
            for (f in dir.listFiles().orEmpty()) {
                if (Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) { walk(f); continue }
                val rel = f.relativeTo(data).invariantSeparatorsPath
                if ("data/${rel.lowercase()}" == COMPANION) continue
                val to = File(into, rel)
                to.parentFile?.mkdirs()
                to.delete()
                if (!f.renameTo(to)) f.copyTo(to, overwrite = true)
            }
        }
        if (data.isDirectory && !Files.isSymbolicLink(data.toPath())) walk(data)
    }

    /** Deletes a folder of links. Links are removed themselves, never followed. */
    private fun removeTree(f: File) {
        if (Files.isSymbolicLink(f.toPath())) { Files.delete(f.toPath()); return }
        if (f.isDirectory) f.listFiles()?.forEach(::removeTree)
        f.delete()
    }

    // ---------------------------------------------------------------- INI files

    private val INIS = listOf("Skyrim.ini", "SkyrimCustom.ini")

    /**
     * Puts the profile's Skyrim.ini and SkyrimCustom.ini where the game reads them, keeping the player's own aside;
     * with [s] null, puts the player's own back. SkyrimPrefs.ini is left to the launcher's Graphics setting.
     */
    fun applyInis(myGames: File, s: Setup?) {
        for (name in INIS) {
            val live = myGames.listFiles()?.firstOrNull { it.name.equals(name, true) } ?: File(myGames, name)
            val kept = File(myGames, "$name.before-linked-list")
            val none = File(myGames, "$name.none-before-linked-list")
            if (kept.isFile) { kept.copyTo(live, overwrite = true); kept.delete() }
            if (none.isFile) { live.delete(); none.delete() }
            val theirs = s?.profileDir?.listFiles()?.firstOrNull { it.isFile && it.name.equals(name, true) } ?: continue
            myGames.mkdirs()
            if (live.isFile) live.copyTo(kept, overwrite = true) else none.writeText("")
            theirs.copyTo(live, overwrite = true)
        }
    }
}
