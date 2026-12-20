package com.skyrimayn

/**
 * Names for the archives Nexus Mods hands out. Nexus used to give a file's real name ("SkyUI_5_2_SE-12604-5-2SE-1573000000.7z").
 * For newer uploads it gives where the file is stored ("7d/ee/b7/7deeb793-fe96-4123-8fe9-97a8cc9460d2"), which says nothing about the mod.
 */
internal object NexusNames {
    const val SKSE = "Skyrim Script Extender (SKSE64)"
    private val stored = Regex("^(?:[0-9a-f]{2}[/_])+[0-9a-f]{8}-[0-9a-f]{4}-.*", RegexOption.IGNORE_CASE)
    private val unsafe = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /** [file] is a storage id, not a name. */
    fun isStored(file: String) = stored.matches(file)

    /** The name to save a file under: Nexus's own, or for a storage id one in Nexus's older style, which ModManager.parseNexusName reads back. */
    fun archive(given: String, name: String, modId: Int, version: String, date: Long): String {
        if (!isStored(given) && '/' !in given) return given.replace(unsafe, "_")
        // A dash before a digit would read as the start of the mod id.
        val title = name.replace(unsafe, "_").replace(Regex("-(?=\\d)"), " ").trim().take(100).ifEmpty { "mod" }
        val v = version.trim().removePrefix("v").removePrefix("V").replace(Regex("[^0-9A-Za-z]+"), "-").trim('-').takeIf { it.firstOrNull()?.isDigit() == true } ?: "0"
        // The extractor looks inside a file whose extension it doesn't know.
        val ext = given.substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it in setOf("zip", "7z", "rar", "exe") } ?: "archive"
        return "$title-$modId-$v" + (if (date >= 100_000_000) "-$date" else "") + ".$ext"
    }

    /** The Script Extender's version when [files] (as ModManager keeps them) are the Script Extender's, "" if it isn't one we know, else null. */
    fun skseVersion(files: Collection<String>): String? {
        if (files.none { it.equals(ModManager.ROOT + LinkedList.SKSE_LOADER, true) }) return null
        return if (files.any { it.equals(ModManager.ROOT + "skse64_1_7_104.dll", true) }) "2.3.1" else ""
    }
}
