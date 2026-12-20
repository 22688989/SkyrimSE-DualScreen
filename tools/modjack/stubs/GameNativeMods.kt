package app.gamenative.mods
import java.io.File
internal fun normalizeArchiveDisplayPath(path: String): String = path.trim().replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." }.joinToString("/")
object BethesdaPluginManager { fun readPluginMasters(f: File): List<String> = emptyList() }
object ModTargetResolver { fun resolveWithin(r: File, p: String): File? = File(r, p) }
