package com.skyrimayn

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import timber.log.Timber
import java.io.File

/**
 * Errors the app didn't expect, said in plain words instead of the app closing:
 *  - background work (mod installs, Steam, the companion link...) runs in [scope]: an error there is logged and
 *    shown with SEND REPORT, and the app stays open;
 *  - after a real crash, the next start says what happened and what to do ([reportLastCrash]).
 */
object AppErrors {
    private const val PREFS = "app_errors"
    private const val KEY_CRASH_SEEN = "crash_seen"

    /** A background scope whose failures are reported, not fatal. [name] says what it does ("mod manager"). */
    fun scope(name: String, dispatcher: CoroutineDispatcher): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, e -> report(name, e) })

    fun report(where: String, e: Throwable) {
        Timber.e(e, "SkyrimAYN: unexpected error in $where")
        val message = explain(e)
        Problems.record("Error in $where", message + "\n\n" + e.stackTraceToString().take(4000))
        SkyrimEngine.launchNotice.value = message
    }

    /** What happened and what to do, for the player. */
    internal fun explain(e: Throwable): String = explain(chain(e).map { it.javaClass.name }, chain(e).joinToString("\n") { it.message.orEmpty() })

    internal fun explain(types: List<String>, messages: String): String = when {
        SkyrimEngine.isDiskFull(Exception(messages)) ->
            "The Thor ran out of space. Free some (videos, other games, old downloads), then try again."
        types.any { it.endsWith("OutOfMemoryError") } ->
            "The Thor ran out of memory. Close other apps, then try again."
        types.any { it.endsWith("SecurityException") || it.endsWith("AccessDeniedException") } ||
            messages.contains("EACCES") || messages.contains("Permission denied", ignoreCase = true) ->
            "The app couldn't open a file it needs. Check that \"All files access\" is still on for it in Android settings, then try again."
        else -> "Something went wrong (${types.firstOrNull()?.substringAfterLast('.') ?: "error"}). " +
            "Try again; if it keeps happening, tap SEND REPORT."
    }

    private fun chain(e: Throwable): List<Throwable> = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(10).toList()

    /** The crash reports the engine's crash handler writes (newest last). */
    fun crashFiles(ctx: Context): List<File> =
        File(ctx.getExternalFilesDir(null), "crash_logs").listFiles { f -> f.isFile && f.name.endsWith(".txt") }.orEmpty().sortedBy { it.lastModified() }

    /** After the app crashed: once, on the next start, say why and offer SEND REPORT (the report includes the crash file). */
    fun reportLastCrash(ctx: Context) = runCatching {
        val last = crashFiles(ctx).lastOrNull() ?: return@runCatching
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        // Not news after an update or a long break: only a crash from the last day.
        if (last.lastModified() <= prefs.getLong(KEY_CRASH_SEEN, 0) || System.currentTimeMillis() - last.lastModified() > 24 * 3600_000L) return@runCatching
        prefs.edit().putLong(KEY_CRASH_SEEN, last.lastModified()).apply()
        val lines = last.readLines().take(40)
        fun field(name: String) = lines.firstOrNull { it.startsWith("$name: ") }?.substringAfter(": ").orEmpty()
        val type = field("Exception")
        val stack = lines.dropWhile { !it.startsWith("---------- Stack Trace") }.drop(1).take(12)
        val types = listOf(type) + stack.filter { it.startsWith("Caused by: ") }.map { it.removePrefix("Caused by: ").substringBefore(':') }
        val message = "The app closed unexpectedly last time. " + explain(types, field("Message") + "\n" + stack.joinToString("\n"))
        Problems.record("App crashed", message + "\n\n" + field("Timestamp") + " " + type + ": " + field("Message") + "\n" + stack.joinToString("\n"))
        SkyrimEngine.launchNotice.value = message
    }.onFailure { Timber.w(it, "SkyrimAYN: couldn't read the last crash report") }
}
