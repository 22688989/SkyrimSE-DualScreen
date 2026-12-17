package com.skyrimayn

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

data class PluginEntry(
    val name: String,
    val active: Boolean,
    /** Base game, DLC and Creation Club files: always loaded, in a fixed order. */
    val locked: Boolean,
    val light: Boolean,
    /** Masters this plugin needs that aren't installed: the game would crash on load. */
    val missingMasters: List<String> = emptyList(),
)

/**
 * Skyrim SE load order.
 * - Implicit plugins (Skyrim.esm, Update.esm, the DLC, and everything listed in Skyrim.ccc) always load first.
 * - Everything else follows plugins.txt order; "*" marks active.
 * SkyrimSE-DualScreen keeps its own copy (files/skyrimayn/plugins.txt) and writes it into the game's prefix on every Play.
 */
object LoadOrder {
    private val IMPLICIT = listOf("Skyrim.esm", "Update.esm", "Dawnguard.esm", "HearthFires.esm", "Dragonborn.esm")

    private val _plugins = MutableStateFlow<List<PluginEntry>>(emptyList())
    val plugins: StateFlow<List<PluginEntry>> = _plugins
    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty

    /** A Wabbajack list's order was made by its author: [autoSort] only checks for missing masters. */
    @Volatile private var keepOrder = false

    /** A Wabbajack list in use has its own file, so switching it off leaves the app's own order as it was. */
    private fun ours(ctx: Context) = LinkedList.active(ctx.filesDir)?.let { LinkedList.pluginsFile(ctx.filesDir, it) } ?: File(ctx.filesDir, "skyrimayn/plugins.txt")
    /** Where older versions kept an imported list's order until its mods arrived; merged into ours on load. */
    private fun legacyImported(ctx: Context) = File(ctx.filesDir, "skyrimayn/imported-plugins.txt")

    /**
     * Applies an imported mod list's load order (MO2 profile or Nexus mod list) straight away: its order and
     * which plugins are active go into our plugins.txt, and plugins it doesn't mention follow it. Plugins whose
     * mods haven't arrived yet keep their spot in the file (see [save]) and take it when they do.
     */
    suspend fun applyImported(ctx: Context, plugins: List<Pair<String, Boolean>>, gameDir: String?) = withContext(Dispatchers.IO) {
        writeSaved(ctx, merge(plugins, parse(ours(ctx))))
        if (gameDir != null) { load(ctx, gameDir); autoSort(gameDir); save(ctx) }
    }

    /** [first] in its own order, then whatever [rest] has that [first] doesn't mention (names ignore case). */
    internal fun merge(first: List<Pair<String, Boolean>>, rest: List<Pair<String, Boolean>>): List<Pair<String, Boolean>> {
        val seen = HashSet<String>()
        return (first + rest).filter { seen.add(it.first.lowercase()) }
    }

    /** A removed mod's plugins leave the saved order (unless another mod still provides the file). */
    suspend fun forget(ctx: Context, gameDir: String, plugins: List<String>) = withContext(Dispatchers.IO) {
        val gone = plugins.filter { !File(gameDir, "Data/$it").exists() }.map { it.lowercase() }.toSet()
        if (gone.isNotEmpty()) writeSaved(ctx, parse(ours(ctx)).filter { it.first.lowercase() !in gone })
    }

    private fun writeSaved(ctx: Context, list: List<Pair<String, Boolean>>) {
        ours(ctx).apply { parentFile?.mkdirs() }.writeText(render(list))
    }

    /** The game prefix's copy: AppData\Local\Skyrim Special Edition\plugins.txt */
    fun prefixFile(containerRoot: File): File {
        // The game writes "Plugins.txt"; app storage is case-sensitive, so reuse whatever spelling exists.
        val dir = File(containerRoot, ".wine/drive_c/users/xuser/AppData/Local/Skyrim Special Edition")
        return dir.listFiles()?.firstOrNull { it.name.equals("plugins.txt", true) } ?: File(dir, "Plugins.txt")
    }

    private fun isPlugin(f: File) = f.isFile && f.name.lowercase().let { it.endsWith(".esm") || it.endsWith(".esp") || it.endsWith(".esl") }

    suspend fun load(ctx: Context, gameDir: String) = withContext(Dispatchers.IO) {
        val data = File(gameDir, "Data")
        val present = data.listFiles()?.filter(::isPlugin)?.map { it.name } ?: emptyList()
        val presentLower = present.associateBy { it.lowercase() }

        // Implicit: base + DLC, then Creation Club in Skyrim.ccc order.
        val ccc = File(gameDir, "Skyrim.ccc").takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val implicit = (IMPLICIT + ccc).mapNotNull { presentLower[it.lowercase()] }.distinct()
        val implicitLower = implicit.map { it.lowercase() }.toSet()

        keepOrder = LinkedList.active(ctx.filesDir) != null
        // Not into a list's own file: the old imported order belongs to the app's own mods.
        if (!keepOrder) legacyImported(ctx).takeIf { it.isFile }?.let { f ->
            writeSaved(ctx, merge(parse(f), parse(ours(ctx)))); f.delete()
        }
        // Saved order: ours, else the prefix's (first run after the game made one).
        val saved = parse(ours(ctx)).ifEmpty {
            runCatching { prefixFile(ContainerRootLocator.root(ctx)) }.getOrNull()?.let(::parse).orEmpty()
        }
        val seen = HashSet<String>()
        val ordered = ArrayList<PluginEntry>()
        for ((name, active) in saved) {
            val real = presentLower[name.lowercase()] ?: continue
            if (real.lowercase() in implicitLower || !seen.add(real.lowercase())) continue
            ordered += PluginEntry(real, active, locked = false, light = real.endsWith(".esl", true))
        }
        // New plugins (just installed) go at the end, enabled. Masters before plugins among the new ones.
        present.filter { it.lowercase() !in implicitLower && it.lowercase() !in seen }
            .sortedWith(compareBy({ !isMasterFile(it) }, { it.lowercase() }))
            // A list names every plugin it wants: one it doesn't name stays off, as in Mod Organizer.
            .forEach { ordered += PluginEntry(it, active = !keepOrder, locked = false, light = it.endsWith(".esl", true)) }

        _plugins.value = implicit.map { PluginEntry(it, true, locked = true, light = it.endsWith(".esl", true)) } + ordered
        _dirty.value = false
    }

    /** Header facts read from a plugin file: master flag, light flag, and its masters. */
    private data class Header(val master: Boolean, val light: Boolean, val masters: List<String>)

    private fun readHeader(f: File): Header? = runCatching {
        java.io.RandomAccessFile(f, "r").use { raf ->
            val head = ByteArray(24); raf.readFully(head)
            if (String(head, 0, 4, Charsets.US_ASCII) != "TES4") return null
            val bb = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val size = bb.getInt(4).coerceIn(0, 1 shl 20)
            val flags = bb.getInt(8)
            val data = ByteArray(size); raf.readFully(data)
            val d = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val masters = ArrayList<String>()
            var o = 0
            while (o + 6 <= size) {
                val tag = String(data, o, 4, Charsets.US_ASCII)
                val n = d.getShort(o + 4).toInt() and 0xFFFF
                if (tag == "MAST" && o + 6 + n <= size) masters += String(data, o + 6, n, Charsets.ISO_8859_1).trimEnd('\u0000')
                o += 6 + n
            }
            Header(flags and 0x1 != 0, flags and 0x200 != 0, masters)
        }
    }.getOrNull()

    /**
     * Sorts the player's plugins the way the game needs them: master files first, every plugin after the
     * masters it depends on, otherwise keeping the current order. Also records missing masters.
     */
    suspend fun autoSort(gameDir: String) = withContext(Dispatchers.IO) {
        val data = File(gameDir, "Data")
        val all = _plugins.value
        val locked = all.filter { it.locked }
        val free = all.filter { !it.locked }
        val present = all.map { it.name.lowercase() }.toSet()
        val headers = free.associate { it.name to readHeader(File(data, it.name)) }
        if (keepOrder) {
            _plugins.value = locked + free.map { p ->
                val h = headers[p.name]
                p.copy(light = p.light || h?.light == true, missingMasters = h?.masters.orEmpty().filter { it.lowercase() !in present })
            }
            return@withContext
        }
        val index = free.withIndex().associate { it.value.name.lowercase() to it.index }
        val placed = LinkedHashSet<String>()
        val result = ArrayList<PluginEntry>()
        val lockedLower = locked.map { it.name.lowercase() }.toSet()
        fun ready(p: PluginEntry) = headers[p.name]?.masters.orEmpty().all { m ->
            val k = m.lowercase(); k in lockedLower || k in placed || k !in index
        }
        val remaining = free.toMutableList()
        while (remaining.isNotEmpty()) {
            val next = remaining.filter(::ready).minWithOrNull(compareBy({ if (headers[it.name]?.master == true || isMasterFile(it.name)) 0 else 1 }, { index[it.name.lowercase()] ?: 0 }))
                ?: remaining.minBy { index[it.name.lowercase()] ?: 0 }     // a dependency cycle: keep order
            remaining.remove(next)
            placed += next.name.lowercase()
            val missing = headers[next.name]?.masters.orEmpty().filter { it.lowercase() !in present }
            result += next.copy(light = next.light || headers[next.name]?.light == true, missingMasters = missing)
        }
        val newList = locked + result
        if (newList != all) { _plugins.value = newList; _dirty.value = true }
    }

    fun toggle(name: String) = edit { list -> list.map { if (it.name == name && !it.locked) it.copy(active = !it.active) else it } }

    fun move(name: String, delta: Int) = edit { list ->
        val i = list.indexOfFirst { it.name == name }
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size || list[i].locked || list[j].locked) list
        else list.toMutableList().apply { add(j, removeAt(i)) }
    }

    private fun edit(f: (List<PluginEntry>) -> List<PluginEntry>) {
        val next = f(_plugins.value)
        if (next != _plugins.value) { _plugins.value = next; _dirty.value = true }
    }

    suspend fun save(ctx: Context) = withContext(Dispatchers.IO) {
        val current = _plugins.value.filter { !it.locked }.map { it.name to it.active }
        writeSaved(ctx, keepAbsent(current, parse(ours(ctx)), _plugins.value.map { it.name.lowercase() }.toSet()))
        _dirty.value = false
    }

    /**
     * [current] (the plugins installed now) plus the saved entries whose files aren't installed right now, each
     * kept right after the saved entry before it that still is. A mod list's plugins keep their place while their
     * mods are still downloading.
     */
    internal fun keepAbsent(current: List<Pair<String, Boolean>>, saved: List<Pair<String, Boolean>>, installed: Set<String>): List<Pair<String, Boolean>> {
        val listed = current.map { it.first.lowercase() }.toSet()
        val after = HashMap<String?, MutableList<Pair<String, Boolean>>>()
        var anchor: String? = null
        for (e in saved) {
            val k = e.first.lowercase()
            if (k in installed) { if (k in listed) anchor = k; continue }
            after.getOrPut(anchor) { ArrayList() } += e
        }
        return merge(after[null].orEmpty() + current.flatMap { listOf(it) + after[it.first.lowercase()].orEmpty() }, emptyList())
    }

    /** Called before every launch: put our load order where the game reads it. */
    fun writeToPrefix(ctx: Context, containerRoot: File) {
        val src = ours(ctx)
        if (!src.isFile) return
        val dst = prefixFile(containerRoot).apply { parentFile?.mkdirs() }
        // Remove stray copies in other cases (an older build wrote "plugins.txt" next to the game's "Plugins.txt").
        dst.parentFile?.listFiles()?.filter { it.name.equals("plugins.txt", true) && it.name != dst.name }?.forEach { it.delete() }
        // Mods disabled (launcher): same order, nothing active. The way back in if a mod stops the game starting.
        val text = src.readText()
        dst.writeText(if (LauncherSettings.get(LauncherSettings.mods) == "Disabled") text.lines().joinToString("\r\n") { it.removePrefix("*") } else text)
        Timber.i("SkyrimAYN: wrote load order (${_plugins.value.count { !it.locked }} plugins) to ${dst.path}")
    }

    /** Skyrim SE plugins.txt: implicit plugins aren't listed; "*" = active. CRLF like the game writes. */
    private fun render(list: List<Pair<String, Boolean>>): String = buildString {
        append("# This file is used by Skyrim to keep track of your downloaded content.\r\n")
        append("# Please do not modify this file.\r\n")
        for ((name, active) in list) append(if (active) "*" else "").append(name).append("\r\n")
    }

    /** .esm and .esl files always load as masters, whatever their header says. */
    internal fun isMasterFile(name: String) = name.endsWith(".esm", true) || name.endsWith(".esl", true)

    private fun parse(f: File): List<Pair<String, Boolean>> =
        if (!f.isFile) emptyList() else f.readLines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { if (it.startsWith("*")) it.substring(1) to true else it to false }
}

/** Finds Skyrim's container root without creating it (so the Mod Manager works before the first launch). */
internal object ContainerRootLocator {
    fun root(ctx: Context): File = File(ctx.filesDir, "imagefs/home/xuser-${SkyrimEngine.CONTAINER_ID}")
}
