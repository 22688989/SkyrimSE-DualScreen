package com.skyrimayn

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.service.SteamService
import app.gamenative.service.download.SteamDownloadMode
import app.gamenative.utils.ContainerUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/**
 * Downloads Skyrim Special Edition from the player's own Steam account, for players without a PC (1.1).
 *
 * The engine we're built on still carries GameNative's Steam depot downloader, so this only picks where the game
 * goes, starts it, follows it, and hands the finished folder to [GameFolder]. The game goes into a folder of its
 * own on shared storage ("SkyrimSE-DualScreen" on the Thor or the SD card), not the app's private storage, so
 * reinstalling the app doesn't mean another 15 GB download. Owned DLC (the Anniversary Upgrade) comes along, since
 * Steam Cloud saves made with it need it.
 */
object SkyrimDownload {
    private const val APP = SkyrimEngine.STEAM_APP_ID
    private const val PREFS = "skyrim_download"
    private const val KEY_ROOT = "root"
    const val FOLDER = "SkyrimSE-DualScreen"
    /** Room kept free on top of the game: Android, shaders, saves, mods' first downloads. */
    private const val SPARE = 2L * 1024 * 1024 * 1024
    /** Used for the free-space line before Steam has told us the exact size. */
    const val ESTIMATE = 16L * 1024 * 1024 * 1024

    data class Place(val name: String, val root: String, val free: Long)

    sealed interface State {
        data object Idle : State
        data class Starting(val step: String) : State
        data class Running(val progress: Float, val done: Long, val total: Long, val etaMs: Long?, val status: String) : State
        /** Stopped part-way (app closed, Wi-Fi lost, Cancel): Resume carries on from where it was. */
        data class Paused(val done: Long, val total: Long) : State
        data class Failed(val message: String) : State
        data object Done : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var follow: Job? = null
    private var ctx: Context? = null

    fun init(context: Context) {
        if (ctx != null) return
        ctx = context.applicationContext
        _chosen.value = chosenRoot
    }

    /** Where the player chose to download to, kept so the download screen comes back after the app is closed. */
    val chosenRoot: String? get() = ctx?.getSharedPreferences(PREFS, 0)?.getString(KEY_ROOT, null)

    private fun choose(root: String?) {
        ctx?.getSharedPreferences(PREFS, 0)?.edit()?.apply { if (root == null) remove(KEY_ROOT) else putString(KEY_ROOT, root) }?.apply()
        _chosen.value = root
    }
    private val _chosen = MutableStateFlow<String?>(null)
    /** Non-null while the player is on the download path (a place is picked). */
    val chosen: StateFlow<String?> = _chosen

    /** The player picked where to download to: sign-in (if needed) and the download screen come next. */
    fun pick(root: String) {
        _state.value = State.Idle
        choose(root)
    }

    /** The Thor's own storage, then any SD card, with free space. */
    fun places(context: Context): List<Place> {
        val roots = context.getExternalFilesDirs(null).filterNotNull().mapNotNull { dir ->
            dir.absolutePath.substringBefore("/Android/data/", "").takeIf { it.isNotEmpty() }
        }.distinct()
        return roots.mapIndexed { i, root ->
            val free = runCatching { android.os.StatFs(root).availableBytes }.getOrDefault(0L)
            Place(if (i == 0 || root == "/storage/emulated/0") "On the Thor" else "SD card", root, free)
        }
    }

    /** Where the game ends up for [root]: <root>/SkyrimSE-DualScreen/Steam/steamapps/common/Skyrim Special Edition. */
    fun installRoot(root: String) = File(root, FOLDER)

    /** Steam's language name for the app's language: the depot (text and voices) to download. Steam falls back
     *  to English when Skyrim doesn't come in that language. */
    internal fun steamLanguage(code: String) = when (code.substringBefore('-')) {
        "de" -> "german"; "es" -> "spanish"; "fr" -> "french"; "it" -> "italian"; "pl" -> "polish"
        "pt" -> "brazilian"; "ru" -> "russian"; "ja" -> "japanese"; "ko" -> "koreana"
        "zh" -> if (code.endsWith("Hant")) "tchinese" else "schinese"
        else -> "english"
    }

    /** Space Steam says the download takes (base game + owned DLC), or null before Steam's app info is in. */
    fun size(): Long? = runCatching {
        val owned = SteamService.getOwnedDlcAppIdsOf(APP).toSet()
        val depots = SteamService.getDownloadableDepots(APP, steamLanguage(I18n.code))
            .filter { (_, d) -> d.dlcAppId == SteamService.INVALID_APP_ID || d.dlcAppId in owned }
        depots.values.sumOf { (it.manifests["public"] ?: it.encryptedManifests["public"])?.size ?: 0L }.takeIf { it > 0 }
    }.getOrNull()

    /** Starts (or resumes) the download to [root]. */
    fun start(context: Context, root: String) {
        init(context)
        if (_state.value is State.Running || _state.value is State.Starting) return
        choose(root)
        follow?.cancel()
        follow = scope.launch { runCatching { run(context.applicationContext, root) }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Timber.e(it, "SkyrimAYN: Skyrim download failed")
            Problems.record("Skyrim download failed", it.message ?: it.javaClass.simpleName)
            _state.value = State.Failed("The download stopped: ${it.message ?: "unknown error"}. Tap Resume to try again.")
        } }
    }

    private suspend fun run(context: Context, root: String) {
        _state.value = State.Starting("Checking your Steam account")
        // Right after sign-in, Steam's list of what the account owns can take a moment to arrive.
        val app = withContext(Dispatchers.IO) {
            var a = SteamService.getAppInfoOf(APP)
            repeat(30) { if (a == null) { delay(2000); a = SteamService.getAppInfoOf(APP) } }
            a
        }
        if (app == null) { _state.value = State.Failed("Steam hasn't sent Skyrim's details yet. Check Wi-Fi, then tap Resume."); return }
        if (!withContext(Dispatchers.IO) { SteamService.isAppLicensed(app.packageId) }) {
            _state.value = State.Failed("This Steam account doesn't own Skyrim Special Edition. Sign in with the account that owns it, or tap Pick a folder to use a copy you have.")
            return
        }
        val target = installRoot(root)
        withContext(Dispatchers.IO) {
            if (!target.isDirectory && !target.mkdirs()) throw IllegalStateException("can't create ${target.path}")
            // Keeps the game's textures and videos out of the Thor's gallery.
            runCatching { File(target, ".nomedia").createNewFile() }
            // The engine's downloader installs under <externalStoragePath>/Steam/steamapps/common.
            PrefManager.useExternalStorage = true // (clears the path, so set it after)
            PrefManager.externalStoragePath = target.path
            // A folder registered earlier (moved or deleted since) would be taken as the install path: forget it.
            SteamService.getInstalledApp(APP)?.takeIf { it.customInstallPath.isNotBlank() }?.let {
                Timber.i("SkyrimAYN: forgetting the old folder ${it.customInstallPath} before downloading")
                SteamService.instance?.appInfoDao?.deleteApp(APP)
            }
            // Text and voices in the app's language when Skyrim has it.
            ContainerUtils.getOrCreateContainer(context, SkyrimEngine.CONTAINER_ID).apply {
                setLanguage(steamLanguage(I18n.code)); saveData()
            }
        }
        _state.value = State.Starting("Asking Steam for the game files")
        val info = withContext(Dispatchers.IO) {
            SteamService.getAppDownloadInfo(APP)
                ?: if (SteamService.getDownloadingAppInfoOf(APP) != null) SteamService.downloadApp(APP, SteamService.resumeModeFor(APP))
                else SteamService.downloadApp(APP, SteamService.getOwnedDlcAppIdsOf(APP).toList(), "public", SteamDownloadMode.INSTALL)
        }
        if (info == null) {
            _state.value = State.Failed(
                if (PrefManager.downloadOnWifiOnly) "Downloads are set to Wi-Fi only. Connect to Wi-Fi, then tap Resume."
                else "Steam didn't start the download. Check Wi-Fi, then tap Resume.")
            return
        }
        Timber.i("SkyrimAYN: downloading Skyrim SE to ${SteamService.getAppDirPath(APP)}")

        // Room for what's still to come, checked once Steam has given the exact size.
        val total = info.getTotalExpectedBytes()
        val left = (total - info.getBytesDownloaded()).coerceAtLeast(0)
        val free = runCatching { android.os.StatFs(target.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (total > 0 && free < left + SPARE) {
            info.cancel("Not enough space")
            _state.value = State.Failed(spaceMessage(left + SPARE, free))
            return
        }

        val locks = Awake(context)
        try {
            while (SteamService.getAppDownloadInfo(APP) != null) {
                val (done, all) = info.getBytesProgress()
                _state.value = State.Running(info.getProgress().coerceIn(0f, 1f), done, all, info.getEstimatedTimeRemaining(), info.getCurrentStatusMessage())
                delay(500)
            }
        } finally {
            locks.release()
        }
        finish(info.getBytesProgress(), target)
    }

    private suspend fun finish(bytes: Pair<Long, Long>, target: File) {
        if (!withContext(Dispatchers.IO) { SteamService.isAppInstalled(APP) }) {
            // Stopped part-way. Out of space is the one cause the player has to fix before Resume helps.
            val free = runCatching { android.os.StatFs(target.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
            val left = (bytes.second - bytes.first).coerceAtLeast(0)
            _state.value = if (bytes.second > 0 && free < 256L * 1024 * 1024) State.Failed(spaceMessage(left + SPARE, free))
                else State.Paused(bytes.first, bytes.second)
            return
        }
        val path = withContext(Dispatchers.IO) { SteamService.getAppDirPath(APP) }
        val check = GameFolder.check(path)
        if (!check.ok) {
            // Steam always serves the newest Skyrim; a Bethesda patch past the supported version lands here.
            Timber.w("SkyrimAYN: downloaded Skyrim isn't usable: ${check.problem}")
            _state.value = State.Failed(check.problem ?: "The downloaded game couldn't be read.")
            return
        }
        Timber.i("SkyrimAYN: Skyrim SE downloaded to $path (${check.exeVersion})")
        choose(null)
        _state.value = State.Done
        GameFolder.save(path)
    }

    private fun gb(b: Long) = String.format(java.util.Locale.US, "%.1f", b / (1024.0 * 1024 * 1024))

    internal fun spaceMessage(need: Long, free: Long) =
        "Not enough space to download Skyrim: it needs ${gb(need)} GB and ${gb(free)} GB is free here. " +
            "Free up some space (videos, other games, old downloads), then tap Resume. Or tap Pick a folder and download to the SD card instead."

    /** Pauses the download; Resume carries on from there. */
    fun pause() {
        SteamService.getAppDownloadInfo(APP)?.cancel("Paused")
    }

    /**
     * Leaves the download path for "choose a folder" instead: stops the download and deletes what came down so
     * far (only our own SkyrimSE-DualScreen folder, never anything the player picked).
     */
    fun abandon() {
        val root = chosenRoot
        choose(null)
        follow?.cancel()
        _state.value = State.Idle
        scope.launch(Dispatchers.IO) {
            SteamService.getAppDownloadInfo(APP)?.let { it.cancel("Cancelled"); runCatching { it.awaitCompletion(10_000) } }
            SteamService.instance?.downloadingAppInfoDao?.deleteApp(APP)
            PrefManager.clearSteamDownloadMode(APP)
            if (SteamService.getInstalledApp(APP)?.customInstallPath.isNullOrBlank()) SteamService.instance?.appInfoDao?.deleteApp(APP)
            PrefManager.useExternalStorage = false
            root?.let { runCatching { installRoot(it).deleteRecursively() } }
        }
    }

    /** On a fresh start of the app: a download left part-way shows as Paused, with Resume. */
    fun restore(context: Context) {
        init(context)
        if (chosenRoot == null || _state.value != State.Idle) return
        val running = SteamService.getAppDownloadInfo(APP)
        if (running != null) { start(context, chosenRoot!!); return }
        if (SteamService.getDownloadingAppInfoOf(APP) != null) {
            val persisted = runCatching { app.gamenative.data.DownloadInfo(1, APP, java.util.concurrent.CopyOnWriteArrayList())
                .loadPersistedBytesDownloaded(SteamService.getAppDirPath(APP)) }.getOrDefault(0L)
            _state.value = State.Paused(persisted, size() ?: 0L)
        }
    }
}

/**
 * A 15 GB download takes a while: the Thor's screen may go off, and Android would then slow the CPU and drop Wi-Fi
 * to power saving. Held only while the download runs (as OMORI-DS does).
 */
private class Awake(context: Context) {
    private val wake = runCatching {
        context.getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "SkyrimAYN:download")
            .apply { setReferenceCounted(false); acquire(8 * 60 * 60 * 1000L) }
    }.getOrNull()
    @Suppress("DEPRECATION")
    private val wifi = runCatching {
        context.getSystemService(android.net.wifi.WifiManager::class.java)
            ?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SkyrimAYN:download")
            ?.apply { setReferenceCounted(false); acquire() }
    }.getOrNull()

    fun release() {
        runCatching { if (wake?.isHeld == true) wake.release() }
        runCatching { if (wifi?.isHeld == true) wifi.release() }
    }
}
