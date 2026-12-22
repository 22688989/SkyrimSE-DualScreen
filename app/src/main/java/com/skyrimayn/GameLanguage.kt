package com.skyrimayn

import timber.log.Timber
import java.io.File
import java.io.RandomAccessFile

/**
 * The language of the player's Skyrim copy (#18). Steam installs one language's text into the game folder, and
 * Skyrim asks Steam which language to show. The engine always told it "english", so a Spanish copy came up in
 * English. We read the language from the game's own files and hand it to Steam and Skyrim.ini.
 *
 * Returns Steam's name for the language ("spanish", "german", …), or null when the files don't say.
 */
object GameLanguage {

    private val STRINGS = Regex("""(?i)(?:^|[\\/])skyrim_([a-z]+)\.strings$""")

    fun detect(gameDir: File): String? {
        val found = linkedSetOf<String>()
        // Loose strings (some copies and translation mods), then the ones inside the game's Interface archive.
        File(gameDir, "Data/Strings").listFiles()?.forEach { f -> STRINGS.find(f.name)?.let { found += it.groupValues[1].lowercase() } }
        File(gameDir, "Data").listFiles { f -> f.name.equals("Skyrim - Interface.bsa", true) }?.firstOrNull()?.let { bsa ->
            runCatching { bsaFileNames(bsa) }.onFailure { Timber.w(it, "SkyrimAYN: couldn't read ${bsa.name}") }
                .getOrDefault(emptyList())
                .forEach { n -> STRINGS.find(n)?.let { found += it.groupValues[1].lowercase() } }
        }
        val other = found - "english"
        val lang = when {
            other.size == 1 -> other.first()
            other.isEmpty() && "english" in found -> "english"
            // Several languages present: Skyrim_Default.ini (written per language by Steam) settles it.
            else -> defaultIniLanguage(gameDir)?.takeIf { it in found || found.isEmpty() }
        }
        Timber.i("SkyrimAYN: game language ${lang ?: "unknown"} (strings: ${found.joinToString().ifEmpty { "none" }})")
        return lang?.let(::steamName)
    }

    private fun defaultIniLanguage(gameDir: File): String? = runCatching {
        File(gameDir, "Skyrim_Default.ini").takeIf { it.isFile }?.readLines()
            ?.firstNotNullOfOrNull { Regex("""(?i)^\s*sLanguage\s*=\s*([a-z]+)""").find(it)?.groupValues?.get(1)?.lowercase() }
    }.getOrNull()

    /** Skyrim's strings suffix to Steam's language name: the same word, except Chinese. */
    internal fun steamName(suffix: String) = when (suffix) {
        "chinese" -> "schinese"
        else -> suffix
    }

    /** File names stored in a Skyrim BSA (v104 Skyrim, v105 Special Edition), without reading the files. */
    internal fun bsaFileNames(bsa: File): List<String> = RandomAccessFile(bsa, "r").use { f ->
        val h = ByteArray(36).also { f.readFully(it) }
        fun int(o: Int) = (h[o].toInt() and 0xFF) or ((h[o + 1].toInt() and 0xFF) shl 8) or
            ((h[o + 2].toInt() and 0xFF) shl 16) or ((h[o + 3].toInt() and 0xFF) shl 24)
        if (String(h, 0, 3, Charsets.US_ASCII) != "BSA") return emptyList()
        val version = int(4); val flags = int(12)
        val folders = int(16).toLong(); val files = int(20).toLong()
        val folderNames = int(24).toLong(); val fileNames = int(28)
        if (flags and 2 == 0 || fileNames <= 0 || fileNames > 64 shl 20) return emptyList()
        val folderRecord = if (version >= 105) 24 else 16
        // Header, folder records, then per folder its name (length byte + name with its null) and 16-byte file
        // records; the file-name block follows.
        val at = 36 + folders * folderRecord + (if (flags and 1 != 0) folderNames + folders else 0) + files * 16
        if (at + fileNames > f.length()) return emptyList()
        f.seek(at)
        val block = ByteArray(fileNames).also { f.readFully(it) }
        String(block, Charsets.ISO_8859_1).split('\u0000').filter { it.isNotEmpty() }
    }
}
