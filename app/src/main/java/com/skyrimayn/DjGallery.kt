package com.skyrimayn

/** A list in Wabbajack's gallery, or one read from a .wabbajack file ([id] is empty then). */
data class DjEntry(
    val id: String, val title: String, val author: String, val version: String, val description: String, val adult: Boolean,
    val url: String, val hash: String, val size: Long, val downloads: Long, val installed: Long,
    val tags: List<String> = emptyList(), val featured: Boolean = false, val updated: String = "",
    val image: String = "", val readme: String = "", val website: String = "", val discord: String = "",
)

/** Choosing from the gallery. Plain Kotlin, so it can be tested off the device. */
internal object DjGallery {
    enum class Sort(val label: String) { SMALLEST("SMALLEST"), NEWEST("LATEST UPDATE"), NAME("NAME") }

    /** Wabbajack's own names for tags that mean the same. */
    private val SAME = mapOf("vanilla plus" to "Vanilla+", "near vanilla" to "Vanilla+", "lite" to "Vanilla+", "requiem" to "Hardcore", "safe for work" to "SFW", "nevernude" to "SFW", "never nude" to "SFW",
        "ae dlc" to "DLC Required", "anniversary edition" to "DLC Required", "high-fantasy" to "High Fantasy", "dark-fantasy" to "Dark Fantasy")
    private val SKIP = setOf("official", "nsfw", "steam")

    fun entry(repository: String, m: Map<*, *>, featured: Set<String>): DjEntry? {
        fun text(k: String) = m[k] as? String ?: ""
        val about = m["download_metadata"] as? Map<*, *> ?: return null
        val links = m["links"] as? Map<*, *> ?: return null
        fun link(k: String) = (links[k] as? String).orEmpty().takeIf { it.startsWith("http") }.orEmpty()
        if (!text("game").equals("skyrimspecialedition", true) || m["force_down"].toString() == "true" || m["utility_list"].toString() == "true") return null
        val id = "$repository/${links["machineURL"]}"
        return DjEntry(id, text("title"), text("author"), text("version"), text("description"), m["nsfw"].toString() == "true", links["download"] as? String ?: return null,
            about["Hash"] as? String ?: return null, DjList.long(about["Size"].toString()), DjList.long(about["SizeOfArchives"].toString()), DjList.long(about["SizeOfInstalledFiles"].toString()),
            (m["tags"] as? List<*>).orEmpty().mapNotNull { it as? String }.map { SAME[it.lowercase()] ?: it }.filter { it.lowercase() !in SKIP }.distinctBy { it.lowercase() },
            id.lowercase() in featured, text("dateUpdated").take(10), link("image"), link("readme"), link("websiteURL"), link("discordURL"))
    }

    /** Tags that at least two lists have, most used first. */
    fun tags(all: List<DjEntry>) = all.flatMap { it.tags }.groupBy { it.lowercase() }.values.filter { it.size > 1 }.sortedByDescending { it.size }.map { it.first() }

    /** [withMod]: names (the id's last part) of lists that have a mod the player looked for. */
    fun choose(all: List<DjEntry>, search: String = "", tag: String? = null, featured: Boolean = false, fits: Long? = null, adult: Boolean = false, sort: Sort = Sort.SMALLEST, withMod: Set<String>? = null): List<DjEntry> {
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
