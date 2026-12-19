package com.skyrimayn

/** A list in Wabbajack's gallery, or one read from a .wabbajack file ([id] is empty then). */
data class MjEntry(
    val id: String, val title: String, val author: String, val version: String, val description: String, val adult: Boolean,
    val url: String, val hash: String, val size: Long, val downloads: Long, val installed: Long,
    val tags: List<String> = emptyList(), val featured: Boolean = false, val updated: String = "",
    val image: String = "", val readme: String = "", val website: String = "", val discord: String = "",
)

/** Choosing from the gallery. Plain Kotlin, so it can be tested off the device. */
internal object MjGallery {
    enum class Sort(val label: String) { SMALLEST("SMALLEST"), NEWEST("LATEST UPDATE"), NAME("NAME") }

    /** Wabbajack's own names for tags that mean the same. */
    private val SAME = mapOf("vanilla plus" to "Vanilla+", "near vanilla" to "Vanilla+", "lite" to "Vanilla+", "requiem" to "Hardcore", "safe for work" to "SFW", "nevernude" to "SFW", "never nude" to "SFW",
        "ae dlc" to "DLC Required", "anniversary edition" to "DLC Required", "high-fantasy" to "High Fantasy", "dark-fantasy" to "Dark Fantasy")
    private val SKIP = setOf("official", "nsfw", "steam")

    fun entry(repository: String, m: Map<*, *>, featured: Set<String>): MjEntry? {
        fun text(k: String) = m[k] as? String ?: ""
        val about = m["download_metadata"] as? Map<*, *> ?: return null
        val links = m["links"] as? Map<*, *> ?: return null
        fun link(k: String) = (links[k] as? String).orEmpty().takeIf { it.startsWith("http") }.orEmpty()
        if (!text("game").equals("skyrimspecialedition", true) || m["force_down"].toString() == "true" || m["utility_list"].toString() == "true") return null
        val id = "$repository/${links["machineURL"]}"
        return MjEntry(id, text("title"), text("author"), text("version"), text("description"), m["nsfw"].toString() == "true", links["download"] as? String ?: return null,
            about["Hash"] as? String ?: return null, MjList.long(about["Size"].toString()), MjList.long(about["SizeOfArchives"].toString()), MjList.long(about["SizeOfInstalledFiles"].toString()),
            (m["tags"] as? List<*>).orEmpty().mapNotNull { it as? String }.map { SAME[it.lowercase()] ?: it }.filter { it.lowercase() !in SKIP }.distinctBy { it.lowercase() },
            id.lowercase() in featured, text("dateUpdated").take(10), link("image"), link("readme"), link("websiteURL"), link("discordURL"))
    }

    /** Tags that at least two lists have, most used first. */
    fun tags(all: List<MjEntry>) = all.flatMap { it.tags }.groupBy { it.lowercase() }.values.filter { it.size > 1 }.sortedByDescending { it.size }.map { it.first() }

    /** [withMod]: names (the id's last part) of lists that have a mod the player looked for. */
    fun choose(all: List<MjEntry>, search: String = "", tag: String? = null, featured: Boolean = false, fits: Long? = null, adult: Boolean = false, sort: Sort = Sort.SMALLEST, withMod: Set<String>? = null): List<MjEntry> {
        val words = search.lowercase().split(' ').filter { it.isNotBlank() }
        return all.filter { e ->
            (adult || !e.adult) && (!featured || e.featured) && (tag == null || e.tags.any { it.equals(tag, true) }) && (fits == null || e.installed <= fits) && (withMod == null || e.id.substringAfter('/').lowercase() in withMod) &&
                "${e.title} ${e.author} ${e.description} ${e.tags.joinToString(" ")}".lowercase().let { t -> words.all { it in t } }
        }.let { l -> when (sort) { Sort.SMALLEST -> l.sortedBy { it.downloads + it.installed }; Sort.NEWEST -> l.sortedByDescending { it.updated }; Sort.NAME -> l.sortedBy { it.title.lowercase() } } }
    }

    /** Whether version [a] comes after [b]. Anything that isn't numbers with dots can't be told apart, so it isn't newer. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String): List<Long>? = v.trim().trimStart('v', 'V').split('.').map { it.toLongOrNull() ?: return null }
        val x = parts(a) ?: return false; val y = parts(b) ?: return false
        for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0L }).compareTo(y.getOrElse(i) { 0L }); if (d != 0) return d > 0 }
        return false
    }

    /** What a wabbajack:// link asks for: a gallery list ("repository/name" or "name"), or the address of a .wabbajack file. */
    fun link(uri: String): Pair<String?, String?> {
        var s = uri.substringAfter("wabbajack://", "").trim().trim('/')
        s = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
        for (p in listOf("https", "http")) if (s.startsWith("$p//", true)) s = "$p://" + s.substring(p.length + 2)
        return when {
            s.isEmpty() || s.startsWith("nexus-collection/", true) -> null to null
            s.startsWith("https://", true) || s.startsWith("http://", true) -> null to s
            else -> s to null
        }
    }

    /** Hosts Wabbajack refuses, from its Bans.yml. */
    fun bans(yml: String) = yml.lines().map { it.trim() }.filter { it.startsWith("- ") }
        .map { it.drop(2).substringBefore(" #").trim().trim('"', '\'').lowercase().substringAfter("://").substringBefore('/').removePrefix("*.").removePrefix("www.").trim('.') }.filter { it.isNotEmpty() }
    fun banned(url: String, bans: List<String>): String? {
        val host = runCatching { java.net.URI(url.replace(" ", "%20")).host }.getOrNull()?.lowercase()?.trimEnd('.') ?: return null
        return bans.firstOrNull { host == it || host.endsWith(".$it") }
    }
}

/** A mod in a list or collection, as the player reads about it. */
data class MjMod(val name: String, val size: Long = 0, val about: String = "") {
    companion object {
        /** One entry per name: a mod's files are added up. */
        fun together(all: List<MjMod>) = all.groupBy { it.name.lowercase() }.values
            .map { l -> MjMod(l.first().name, l.sumOf { it.size }, l.firstOrNull { it.about.isNotEmpty() }?.about.orEmpty()) }.sortedBy { it.name.lowercase() }
    }
}

/** A list's guide as plain text. Most are Markdown files on GitHub. */
internal object MjGuide {
    /** [heading]: 1 to 6, or 0 for ordinary text. */
    data class Block(val heading: Int, val text: String)

    private val BLOB = Regex("https?://github\\.com/([^/]+/[^/]+)/(?:blob|raw)/(.+)", RegexOption.IGNORE_CASE)
    private val REPOSITORY = Regex("https?://github\\.com/([^/]+/[^/]+?)(?:\\.git)?/?", RegexOption.IGNORE_CASE)

    /** Where the text itself is, or null when it's an ordinary web page. */
    fun source(url: String): String? {
        val u = url.substringBefore('#').substringBefore('?').trim()
        BLOB.matchEntire(u)?.let { m -> return if (u.endsWith(".md", true)) "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}" else null }
        REPOSITORY.matchEntire(u)?.let { return "https://raw.githubusercontent.com/${it.groupValues[1]}/HEAD/README.md" }
        return u.takeIf { it.startsWith("https://raw.githubusercontent.com/", true) && it.endsWith(".md", true) }
    }

    private val LIST = Regex("^(?:[-*+]|\\d+[.)])\\s+.*")
    private val ENTITIES = listOf("&nbsp;" to " ", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&amp;" to "&")

    private fun line(s: String): String {
        var t = s.replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "").replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1").replace(Regex("\\[([^]]*)]\\[[^]]*]"), "$1")
            .replace(Regex("</?[a-zA-Z][^>]*>"), "").replace(Regex("(\\*\\*|__|~~|`)"), "").replace(Regex("(?<![\\w*])\\*(?=\\S)|(?<=\\S)\\*(?![\\w*])"), "")
        for ((a, b) in ENTITIES) t = t.replace(a, b)
        return t.trim()
    }

    fun blocks(markdown: String, most: Int = 800): List<Block> {
        val out = ArrayList<Block>(); val open = StringBuilder()
        fun end() { if (open.isNotBlank()) out += Block(0, open.toString().trim()); open.clear() }
        var code = false
        val text = markdown.replace("\r\n", "\n").replace(Regex("(?s)<!--.*?-->"), "").replace(Regex("(?i)<br\\s*/?>|</(?:p|div|li|tr|summary|h[1-6])>"), "\n").replace(Regex("(?i)<li[^>]*>"), "- ")
        for (raw in text.lineSequence()) {
            if (out.size >= most) break
            val s = raw.trim().trimStart('>').trim()
            when {
                s.startsWith("```") || s.startsWith("~~~") -> { end(); code = !code }
                code -> { if (s.isNotEmpty()) out += Block(0, s) }
                s.isEmpty() || s.matches(Regex("[-*_=\\s]{3,}")) || s.matches(Regex("[|:\\-\\s]+")) || s.matches(Regex("\\[[^]]+]:.*")) -> end()
                s.matches(Regex("#{1,6}\\s+.*")) -> { end(); line(s.trimStart('#').trim().trimEnd('#')).takeIf { it.isNotEmpty() }?.let { out += Block(s.takeWhile { it == '#' }.length, it) } }
                s.startsWith("|") -> { end(); line(s.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("  ·  ")).takeIf { it.isNotEmpty() }?.let { out += Block(0, it) } }
                LIST.matches(s) -> { end(); val t = line(if (s[0].isDigit()) s else s.drop(1).trim()); if (t.isNotEmpty()) open.append(if (s[0].isDigit()) t else "•  $t") }
                else -> { val t = line(s); if (t.isNotEmpty()) { if (open.isNotEmpty()) open.append(' '); open.append(t) } }
            }
        }
        end()
        return out
    }
}
