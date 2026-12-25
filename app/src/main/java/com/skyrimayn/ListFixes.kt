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

    // ---------------------------------------------------------------- Community Shaders' shader compiler

    /**
     * Mozilla's fxc2 build of Microsoft's d3dcompiler_47.dll, as Jackify installs it (tool_config_service.py and
     * native_component_installer.py, same files and SHA-256). Wine's own copy lacks shader models Community Shaders
     * uses, so its shaders fail to compile ("3450 shaders failed to compile"). Downloaded once, never bundled.
     */
    class Dll(val url: String, val sha256: String, val cacheName: String, val folder: String)
    val SHADER_COMPILER = listOf(
        Dll("https://raw.githubusercontent.com/mozilla/fxc2/master/dll/d3dcompiler_47.dll",
            "4432bbd1a390874f3f0a503d45cc48d346abc3a8c0213c289f4b615bf0ee84f3", "d3dcompiler_47_x64.dll", "windows/system32"),
        Dll("https://raw.githubusercontent.com/mozilla/fxc2/master/dll/d3dcompiler_47_32.dll",
            "2ad0d4987fc4624566b190e747c9d95038443956ed816abfd1e2d389b5ec0851", "d3dcompiler_47_x86.dll", "windows/syswow64"),
    )
    /** Its name, for the override that makes Wine load it instead of its own. */
    const val SHADER_COMPILER_DLL = "d3dcompiler_47"

    internal fun sha256(f: File): String = java.security.MessageDigest.getInstance("SHA-256").let { md ->
        f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Puts the shader compiler into the engine's Windows folders under [driveC], downloading it into [cache] first
     * when needed with [fetch] (url, destination). Run before every start, since an engine update can put Wine's
     * own copy back. True when both copies are in place; a failure leaves Wine's own copy and the game still starts.
     */
    fun installShaderCompiler(cache: File, driveC: File, fetch: (String, File) -> Unit): Boolean = SHADER_COMPILER.all { d ->
        runCatching {
            val cached = File(cache, d.cacheName)
            if (!cached.isFile || sha256(cached) != d.sha256) {
                cache.mkdirs()
                val part = File(cache, d.cacheName + ".part")
                fetch(d.url, part)
                val got = sha256(part)
                if (got != d.sha256) { part.delete(); error("${d.cacheName}: SHA-256 $got, expected ${d.sha256}") }
                if (!part.renameTo(cached)) { part.copyTo(cached, overwrite = true); part.delete() }
            }
            val folder = File(driveC, d.folder)
            if (!folder.isDirectory) error("no ${d.folder} in the engine's Windows folder")
            val target = File(folder, "d3dcompiler_47.dll")
            if (!target.isFile || target.length() != cached.length() || sha256(target) != d.sha256) cached.copyTo(target, overwrite = true)
            true
        }.getOrElse { timber.log.Timber.w(it, "SkyrimAYN: shader compiler not installed"); false }
    }

    private fun saved(filesDir: File) = File(filesDir, "modjack/problem_mods.json")

    fun parse(json: String): List<Fix>? = runCatching {
        val all = JsonPull(json.reader()).value() as Map<*, *>
        if (MjList.long(all["manifest_version"]) < 2) return null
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
