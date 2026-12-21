package com.skyrimayn

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * What was installed for a list, file by file: what the list asked for, what's really on disk, its size and date.
 * Lets an update fetch and install only what changed, and lets a list be checked. Paths are kept as hashes: lists can
 * have half a million files.
 */
internal class MjRecord(private val file: File) {
    class Row(val asked: Long, val onDisk: Long, val size: Long, val date: Long)
    val rows = HashMap<Long, Row>()

    init {
        if (file.isFile) try {
            DataInputStream(file.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readInt() == FORMAT) repeat(i.readInt()) { rows[i.readLong()] = Row(i.readLong(), i.readLong(), i.readLong(), i.readLong()) }
            }
        } catch (e: IOException) { rows.clear() }   // damaged: as if there was none
    }

    fun save() {
        val tmp = File(file.path + ".tmp")
        java.io.FileOutputStream(tmp).use { f ->
            val o = DataOutputStream(f.buffered(1 shl 16))
            o.writeInt(FORMAT); o.writeInt(rows.size)
            for ((k, r) in rows) { o.writeLong(k); o.writeLong(r.asked); o.writeLong(r.onDisk); o.writeLong(r.size); o.writeLong(r.date) }
            o.flush(); f.fd.sync()
        }
        if (!tmp.renameTo(file)) throw IOException("Couldn't save what was installed")
    }

    /** True when [f] is still what was installed for [asked], or a settings file the player or a mod changed since. */
    fun intact(f: File, to: String, asked: Long): Boolean {
        val r = rows[key(to)] ?: return false
        return r.asked == asked && f.isFile && (f.length() == r.size && f.lastModified() == r.date || isSettings(to))
    }

    companion object {
        private const val FORMAT = 1
        const val NAME = "modjack-files.bin"
        fun of(store: File) = MjRecord(File(store, NAME))
        fun key(path: String) = XxHash64.of(MjList.norm(path).toByteArray())
        private val SETTINGS = setOf("ini", "json", "toml", "txt", "yaml", "yml", "xml", "cfg", "log")
        fun isSettings(path: String) = path.substringAfterLast('.', "").lowercase() in SETTINGS
    }
}

/**
 * Compares a list with what's installed in [store] and cuts it down to what's missing or changed, so only the archives
 * for that are downloaded. Make it before MjInstaller, which then only sees the rest.
 */
internal class MjPlan(private val list: MjList, private val store: File, usable: Boolean) {
    val paths = MjPaths(list)
    private val before = if (usable) MjRecord.of(store) else null
    private val after = MjRecord.of(File(store, "none"))
    /** Every file the list installs, by its exact path. */
    private val all = HashSet<Long>()
    var keptBytes = 0L; private set
    var keptFiles = 0; private set

    init {
        fun exact(to: String) = XxHash64.of(paths.dest(store, to).relativeTo(store).invariantSeparatorsPath.toByteArray())
        fun keep(to: String, hash: Long): Boolean {
            all += exact(to)
            val f = paths.dest(store, to)
            if (before?.intact(f, to, hash) != true) return false
            val k = MjRecord.key(to)
            after.rows[k] = before.rows.getValue(k)
            keptBytes += f.length(); keptFiles++
            return true
        }
        val done = HashSet<String>()
        list.bsas.removeAll { b -> (b.hash != 0L && keep(b.to, b.hash)).also { if (it) done += b.id.lowercase() else all += exact(b.to) } }
        list.merges.removeAll { keep(it.to, it.hash) }
        list.files.removeAll { f ->
            val low = MjList.norm(f.to)
            if (low.startsWith(MjList.TEMP + "/")) low.split('/')[1] in done
            else if (f.kind == MjKind.REMAPPED || fresh(low)) { all += exact(f.to); false }
            else keep(f.to, f.hash)
        }
        val need = list.files.mapTo(HashSet()) { it.archive }
        list.archives.keys.retainAll(need)
    }

    /** Files the list's own version always wins for: what's in a profile, and Mod Organizer's settings. */
    private fun fresh(low: String) = low.startsWith("profiles/") || low == "modorganizer.ini"

    /** Deletes what an older version installed and this one doesn't have. What wasn't installed by us (saves, what mods wrote) stays. */
    fun removeOld() {
        val old = before ?: return
        if (old.rows.isEmpty()) return
        store.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(store).invariantSeparatorsPath
            if (MjRecord.key(rel) in old.rows && XxHash64.of(rel.toByteArray()) !in all) f.delete()
        }
        File(store, "mods").walkBottomUp().filter { it.isDirectory && it.list()?.isEmpty() == true }.forEach { it.delete() }
    }

    /** Writes down what's installed now. Call it when everything is. */
    /** [shrunk]: TEXTURE SIZE was on, so textures are read from disk like the ones made here. */
    fun record(stopped: () -> Boolean = { false }, shrunk: Boolean = false) {
        fun row(to: String, asked: Long, onDisk: Long?) {
            if (stopped()) throw MjInstaller.Stopped()
            val f = paths.dest(store, to)
            after.rows[MjRecord.key(to)] = MjRecord.Row(asked, onDisk ?: XxHash64.of(f), f.length(), f.lastModified())
        }
        for (f in list.files) {
            val low = MjList.norm(f.to)
            if (low.startsWith(MjList.TEMP + "/") || f.kind == MjKind.REMAPPED || fresh(low)) continue
            row(f.to, f.hash, if (f.kind == MjKind.TEXTURE || shrunk && low.endsWith(".dds")) null else f.hash)   // textures are made here, so they differ from the list's
        }
        for (b in list.bsas) row(b.to, b.hash, null)
        for (m in list.merges) row(m.to, m.hash, m.hash)
        val real = MjRecord.of(store)
        real.rows.clear(); real.rows.putAll(after.rows)
        real.save()
    }
}

/** Reads every installed file again and compares it with what was written down. */
internal object MjCheck {
    /** [bad]: damaged files. [missing]: how many are gone. [changed]: settings files that were edited, which is normal. */
    class Result(val checked: Int, val bad: List<String>, val missing: Int, val changed: Int) { val ok get() = bad.isEmpty() && missing == 0 }

    /** Forgets what's wrong, so installing the same list again puts just that back. Null when nothing was written down for the list. */
    fun run(store: File, stopped: () -> Boolean = { false }, onProgress: (Int, Int, Long) -> Unit = { _, _, _ -> }): Result? {
        val record = MjRecord.of(store)
        if (record.rows.isEmpty()) return null
        val left = HashSet(record.rows.keys)
        val bad = ArrayList<String>()
        var changed = 0; var n = 0; var bytes = 0L
        val total = record.rows.size
        store.walkTopDown().filter { it.isFile }.forEach { f ->
            if (stopped()) throw MjInstaller.Stopped()
            val rel = f.relativeTo(store).invariantSeparatorsPath
            val k = MjRecord.key(rel)
            val r = record.rows[k] ?: return@forEach
            if (!left.remove(k)) return@forEach
            val good = f.length() == r.size && XxHash64.of(f) == r.onDisk
            bytes += f.length()
            if (++n % 50 == 0) onProgress(n, total, bytes)
            when {
                good -> if (f.lastModified() != r.date) record.rows[k] = MjRecord.Row(r.asked, r.onDisk, r.size, f.lastModified())
                MjRecord.isSettings(rel) -> changed++
                else -> { bad += rel; record.rows.remove(k) }
            }
        }
        left.forEach { record.rows.remove(it) }
        record.save()
        return Result(total, bad, left.size, changed)
    }
}
