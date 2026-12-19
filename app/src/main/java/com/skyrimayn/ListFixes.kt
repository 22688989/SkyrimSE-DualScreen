package com.skyrimayn

import java.io.File

/**
 * What Jackify does to a list after installing it, as far as it applies here: folders some mods need but can't make
 * under Wine, mods known not to work there, and the display settings of SSE Display Tweaks. Jackify's own list of such
 * mods is used (manifests/problem_mods.json, GPL-3.0), with the copy below for when it can't be reached.
 * Plain Java calls only, so it can be tested off the device.
 */
internal object ListFixes {
    const val MANIFEST = "https://raw.githubusercontent.com/Omni-guides/Jackify/main/manifests/problem_mods.json"
    class Fix(val mod: String, val disable: Boolean, val folders: List<String>)

    /** Version 2 of Jackify's list, for Skyrim Special Edition. */
    private val BUILT_IN = listOf(
        Fix("Dialogue History", false, listOf("users/steamuser/Documents/My Games/Skyrim Special Edition/Saves/DialogueHistory")),
        Fix("DovahKit", false, listOf("options", "scripts", "script-packages", "options/worldinput-control-schemes").map { "users/steamuser/AppData/Local/DovahKit/userdata/$it" }),
    )

    private fun saved(filesDir: File) = File(filesDir, "droidjack/problem_mods.json")

    fun parse(json: String): List<Fix>? = runCatching {
        val all = JsonPull(json.reader()).value() as Map<*, *>
        if (DjList.long(all["manifest_version"]) < 2) return null
        ((all["SkyrimSE"] as Map<*, *>)["mod_fixes"] as List<*>).map { it as Map<*, *> }
            .map { m -> Fix(m["mod"] as String, m["disable"].toString() == "true", (m["create_dirs"] as? List<*>).orEmpty().map { it as String }) }
    }.getOrNull()

    /** Keeps a newer copy of Jackify's list. Returns false when [json] isn't one. */
    fun update(filesDir: File, json: String): Boolean {
        val fixes = parse(json) ?: return false
        saved(filesDir).apply { parentFile?.mkdirs() }.writeText(json)
        LinkedList.switchOff(filesDir, fixes.filter { it.disable }.map { it.mod })
        return true
    }

    private fun fixes(filesDir: File) = saved(filesDir).takeIf { it.isFile }?.readText()?.let(::parse) ?: BUILT_IN

    /** The mods' folders in Wine's C: drive, for the mods [s] uses. Jackify's user is called "steamuser", this app's "xuser". */
    fun makeFolders(filesDir: File, s: LinkedList.Setup, driveC: File): List<String> {
        val used = LinkedList.enabledMods(File(s.profileDir, "modlist.txt").readLines()).flatMap { listOf(it.lowercase(), it.replace(Regex("^\\[.*?]\\s*"), "").lowercase()) }.toSet()
        return fixes(filesDir).filter { it.mod.lowercase() in used }.flatMap { it.folders }.map { it.replace("users/steamuser/", "users/xuser/") }
            .filter { ".." !in it && !it.startsWith("/") && File(driveC, it).mkdirs() }
    }

    /** Sets the size the game is drawn at in SSEDisplayTweaks.ini, which otherwise overrules the launcher. Every other byte stays. */
    fun displayTweaks(gameData: File, width: Int, height: Int): Boolean {
        val f = File(gameData, "SKSE/Plugins").listFiles()?.firstOrNull { it.name.equals("SSEDisplayTweaks.ini", true) && it.isFile } ?: return false
        val text = f.readText(Charsets.ISO_8859_1)
        val new = setValues(text, mapOf("Resolution" to "${width}x$height", "Fullscreen" to "false", "Borderless" to "true"))
        if (new != text) f.writeText(new, Charsets.ISO_8859_1)
        return new != text
    }

    /** Changes these keys where the file has them, commented out ("#Resolution=") or not. */
    internal fun setValues(text: String, values: Map<String, String>): String = values.entries.fold(text) { t, (k, v) ->
        val live = Regex("(?im)^([ \\t]*$k[ \\t]*=[ \\t]*)([^\\r\\n]*)")
        if (live.containsMatchIn(t)) live.replace(t) { it.groupValues[1] + v }
        else Regex("(?im)^[ \\t]*#[ \\t]*($k[ \\t]*=[ \\t]*)([^\\r\\n]*)").find(t)?.let { t.replaceRange(it.range, it.groupValues[1] + v) } ?: t
    }
}
