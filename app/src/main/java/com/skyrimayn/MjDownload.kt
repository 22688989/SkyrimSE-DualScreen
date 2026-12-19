package com.skyrimayn

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Keeps all downloads together below [limit] bytes a second (0: no limit). */
internal class MjPace(private val sleep: (Long) -> Unit = { Thread.sleep(it) }, private val now: () -> Long = { System.nanoTime() / 1_000_000 }, private val limit: () -> Long) {
    private var free = 0L
    fun took(bytes: Int) {
        val l = limit(); if (l <= 0) return
        val wait = synchronized(this) { val t = now(); free = maxOf(free, t) + bytes * 1000L / l; free - t }
        if (wait > 20) sleep(wait)
    }
}

/**
 * Fetches a list's archives. A file downloads to "<name>.part" and only gets its name once its hash is right; a .part
 * left by a stop is carried on. Nexus links come from [nexusLink] (Premium members only; null otherwise).
 */
internal class MjDownload(
    private val nexusLink: (domain: String, mod: Long, file: Long) -> String?,
    private val stopped: () -> Boolean = { false },
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    /** Called with the size of every piece that arrived; waits when that's faster than the player wants. */
    private val pace: (Int) -> Unit = {},
    /** Told when something goes wrong and is tried again. */
    private val said: (String) -> Unit = {},
) {
    /** This file has to be downloaded by the player, at [page]. */
    class ByHand(val page: String) : IOException("Has to be downloaded by hand")
    /** Trying again won't help. */
    class Final(message: String) : IOException(message)
    /** The right address, but not the file the list was made with. */
    class Wrong : IOException("Downloaded, but it isn't the file the list expects")
    class Http(val code: Int, val wait: Long) : IOException(if (code == 429) "The site asked to slow down" else "The site said $code")

    fun fetch(a: MjArchive, to: File, onBytes: (Long) -> Unit = {}): Long {
        val part = File(to.path + ".part")
        var tries = 0
        var wrong = 0
        while (true) {
            if (stopped()) throw MjInstaller.Stopped()
            try {
                val s = a.source
                val hash = when (s.type) {
                    "Nexus" -> file(nexusLink(domain(s.text("GameName").ifEmpty { s.text("Game") }), s.long("ModID"), s.long("FileID")) ?: throw ByHand(page(a)!!), part, a.size, emptyMap(), onBytes)
                    "HTTP", "Http" -> file(s.text("Url"), part, a.size, s.list("Headers").mapNotNull { h -> h.split(Regex("[:=]"), 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }.toMap(), onBytes)
                    "WabbajackCDN" -> cdn(s.text("Url"), part, onBytes)
                    "GoogleDrive" -> file("https://drive.usercontent.google.com/download?id=${s.text("Id")}&export=download&confirm=t", part, a.size, emptyMap(), onBytes)
                    "MediaFire" -> file(mediaFire(s.text("Url")) ?: throw ByHand(s.text("Url")), part, a.size, emptyMap(), onBytes)
                    "Bethesda" -> throw Final("Creation Club content: get it in the game first")
                    else -> throw page(a)?.let(::ByHand) ?: Final("Can't be downloaded here (${s.type})")
                }
                val right = when { a.md5 == null -> hash == a.hash; a.md5.isEmpty() -> true; else -> NxInstaller.md5(part) == a.md5 }
                if (!right) { part.delete(); throw if (s.type in WEB) ByHand(page(a)!!) else Wrong() }
                to.delete()
                if (!part.renameTo(to)) throw Final("Couldn't save ${to.name}")
                return hash
            } catch (e: Exception) {
                val text = e.message.orEmpty()
                when {
                    e is ByHand || e is Final || e is MjInstaller.Stopped || e is InterruptedException -> throw e
                    "ENOSPC" in text || "No space left" in text -> throw Final("The download folder is full")
                    "EFBIG" in text || "File too large" in text -> { part.delete(); throw Final("This card can't hold files over 4 GB. Format it as exFAT and try again.") }
                    "EROFS" in text || "EACCES" in text || "Permission denied" in text -> throw Final("Can't write to the download folder")
                    e is Http && e.code == 429 -> if (tries >= 60) throw e   // up to an hour: Nexus limits requests per hour
                    e is Http && e.code in setOf(403, 404, 410) && tries >= 1 -> throw page(a)?.let(::ByHand) ?: e
                    e is Wrong && ++wrong >= 2 -> throw e   // once can be a damaged start that was carried on
                    tries >= 5 -> throw e
                }
                val wait = if (e is Http && e.code == 429) maxOf(e.wait, 60_000) else 1000L shl minOf(tries, 5)
                tries++
                said("${a.name}: ${text.ifEmpty { e.javaClass.simpleName }}. Trying again in ${wait / 1000} s.")
                pause(wait)
            }
        }
    }

    private fun open(url: String, from: Long = 0, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        val c = URL(url.replace(" ", "%20")).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "SkyrimSE-DualScreen/1.0"); c.setRequestProperty("Accept-Encoding", "identity")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        if (c.responseCode !in 200..299) { val code = c.responseCode; val wait = (c.getHeaderField("Retry-After")?.toLongOrNull() ?: 0) * 1000; c.disconnect(); throw Http(code, wait) }
        return c
    }

    /** [expected] is 0 when the size isn't known; then the site's word is taken. */
    private fun file(url: String, part: File, expected: Long, headers: Map<String, String>, onBytes: (Long) -> Unit): Long {
        var size = expected
        var at = part.length().takeIf { it < size } ?: 0L
        val c = try { open(url, at, headers) } catch (e: Http) { if (e.code == 416) part.delete(); throw e }
        try {
            if (at > 0 && c.responseCode != 206) at = 0   // the site can't carry on: start over
            if (c.contentType.orEmpty().startsWith("text/html")) throw IOException("The site sent a web page instead of the file")
            if (size <= 0) size = c.contentLengthLong.takeIf { it > 0 } ?: Long.MAX_VALUE
            val hash = XxHash64()
            RandomAccessFile(part, "rw").use { f ->
                if (at > 0) { val b = ioBuffer(); var left = at; while (left > 0) { val n = f.read(b, 0, minOf(left, b.size.toLong()).toInt()); hash.update(b, 0, n); left -= n } }
                f.setLength(at); f.seek(at)
                onBytes(at)
                c.inputStream.use { s ->
                    val b = ioBuffer()
                    while (true) {
                        if (stopped()) throw MjInstaller.Stopped()
                        val n = s.read(b); if (n < 0) break
                        f.write(b, 0, n); hash.update(b, 0, n); at += n; onBytes(at); pace(n)
                        if (at > size) { f.setLength(0); throw IOException("The site sent a different file") }
                    }
                }
            }
            if (at < size && size != Long.MAX_VALUE) throw IOException("The connection was lost")
            return hash.digest()
        } finally { c.disconnect() }
    }

    /** Wabbajack's own file server: a description and numbered parts, each with its hash. */
    private fun cdn(url: String, part: File, onBytes: (Long) -> Unit): Long {
        var base = url.trimEnd('/')
        for ((old, new) in MOVED) base = base.replace("://$old/", "://$new/")
        val about = open("$base/definition.json.gz").let { c -> try { GZIPInputStream(c.inputStream).bufferedReader().use { JsonPull(it).value() } } finally { c.disconnect() } } as Map<*, *>
        @Suppress("UNCHECKED_CAST") val parts = (about["Parts"] as List<Map<*, *>>).sortedBy { MjList.long(it["Offset"]) }
        val whole = XxHash64()
        RandomAccessFile(part, "rw").use { f ->
            for (p in parts) {
                val size = MjList.long(p["Size"]).toInt(); val offset = MjList.long(p["Offset"]); val want = MjList.hash(p["Hash"])
                if (f.length() >= offset + size) {   // from an earlier try
                    val b = ByteArray(size); f.seek(offset); f.readFully(b)
                    if (XxHash64.of(b) == want) { whole.update(b, 0, size); onBytes(offset + size); continue }
                }
                var tries = 0
                while (true) {
                    if (stopped()) throw MjInstaller.Stopped()
                    try {
                        val b = open("$base/parts/${p["Index"]}").let { c -> try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() } }
                        if (b.size != size || XxHash64.of(b) != want) throw IOException("Part ${p["Index"]} arrived damaged")
                        f.seek(offset); f.write(b); whole.update(b, 0, size); onBytes(offset + size); pace(size)
                        break
                    } catch (e: IOException) {
                        if (++tries > 5 || e is MjInstaller.Stopped || "ENOSPC" in e.message.orEmpty() || "EFBIG" in e.message.orEmpty()) throw e
                        pause(1000L shl tries)
                    }
                }
            }
            f.setLength(MjList.long(about["Size"]))
        }
        return whole.digest()
    }

    private fun mediaFire(page: String): String? = open(page).let { c -> try {
        if (!c.contentType.orEmpty().startsWith("text/html")) page
        else Regex("href=\"(https://download[^\"]+)\"").find(c.inputStream.bufferedReader().use { it.readText() })?.groupValues?.get(1)
    } finally { c.disconnect() } }

    companion object {
        private val WEB = setOf("GoogleDrive", "MediaFire")
        private val MOVED = mapOf("wabbajack.b-cdn.net" to "authored-files.wabbajack.org", "wabbajack-mirror.b-cdn.net" to "mirror.wabbajack.org",
            "wabbajack-patches.b-cdn.net" to "patches.wabbajack.org", "wabbajacktest.b-cdn.net" to "test-files.wabbajack.org")

        fun domain(game: String) = when (game) { "ModdingTools" -> "site"; "SkyrimVR" -> "skyrimspecialedition"; else -> game.lowercase() }

        /** The web page to get [a] from, or null when there is none. */
        fun page(a: MjArchive): String? = a.source.run { when (type) {
            "Nexus" -> "https://www.nexusmods.com/${domain(text("GameName").ifEmpty { text("Game") })}/mods/${long("ModID")}?tab=files&file_id=${long("FileID")}"
            "GoogleDrive" -> "https://drive.google.com/uc?id=${text("Id")}&export=download"
            "LoversLabOAuth", "LoversLab" -> "https://www.loverslab.com/files/file/${long("IPS4Mod")}/"
            "VectorPlexusOAuth", "VectorPlexus" -> "https://vectorplexis.com/files/file/${long("IPS4Mod")}/"
            "WabbajackCDN" -> null
            "Manual" -> text("Url").takeIf { it.startsWith("http") } ?: ""
            else -> text("Url").takeIf { it.startsWith("http") }
        } }

        /** A name safe on SD cards, and unique in the list. */
        fun fileName(a: MjArchive, all: Collection<MjArchive>): String {
            val safe = a.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').ifEmpty { "file" }.let { if (it.length > 180) it.take(90) + "~" + it.takeLast(80) else it }
            if (all.count { it.name.equals(a.name, true) } < 2) return safe
            return java.lang.Long.toHexString(a.hash) + "-" + safe
        }
    }
}

/** How fast something goes lately, and how long the rest will take. Only what's added counts, not what was there already. */
internal class MjMeter(private val window: Long = 30_000, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val samples = ArrayDeque<Pair<Long, Long>>()
    private var sum = 0L
    @Synchronized fun add(amount: Long) { sum += amount.coerceAtLeast(0); tick() }
    @Synchronized private fun tick() {
        val t = now()
        if (samples.isEmpty() || t - samples.last().first >= 500) samples.addLast(t to sum)
        while (samples.size > 2 && t - samples[1].first >= window) samples.removeFirst()
    }
    /** A second, over the last half minute. */
    @Synchronized fun speed(): Long { tick(); val (t, s) = samples.first(); val ms = now() - t; return if (ms < 1000) 0 else (sum - s) * 1000 / ms }
    /** Seconds for [rest], or -1 when there's nothing to go by yet. */
    fun left(rest: Long): Long { val v = speed(); return if (v <= 0) -1 else rest / v }

    companion object {
        fun time(seconds: Long) = when {
            seconds < 0 -> "…"
            seconds < 60 -> "less than a minute"
            seconds < 3600 -> "${seconds / 60} min"
            else -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
        }
    }
}
