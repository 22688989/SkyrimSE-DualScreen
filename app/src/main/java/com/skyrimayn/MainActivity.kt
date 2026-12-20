package com.skyrimayn

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Top screen. First boot: allow file access, then pick the Skyrim SE folder.
 * After that: title and Play only. The launcher lives on the bottom screen.
 */
class MainActivity : ComponentActivity() {

    private var hasFileAccess by mutableStateOf(false)
    private var playHint by mutableStateOf<String?>(null)
    /** Bumped on every resume, so the title re-reads the latest save after a game session. */
    private var resumes by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Link.start(this)
        SkyrimEngine.start(this)
        AppErrors.reportLastCrash(this)    // crashed last time: say why, once, with SEND REPORT
        SkyrimEngine.prepareEngine(this)   // first install: download the engine while the player sets up
        LauncherSettings.init(this)
        GameFolder.init(this)
        SkyrimDownload.init(this)
        ModManager.init(this)
        ModJack.init(this)
        askForNotifications()
        skseAsked = getSharedPreferences("modjack", MODE_PRIVATE).getBoolean("skse_asked", false)
        hasFileAccess = Environment.isExternalStorageManager()
        BottomScreenHost.init(application)
        hideSystemBars()
        // Back on the launcher leaves the app like any other: both screens go to the background together
        // (on its own, Back moved only this screen). An open warning closes first.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    modWarning != null -> modWarning = null
                    saveWarning != null -> saveWarning = null
                    Showcase.card.value != null -> Showcase.close()
                    launching -> Unit
                    else -> BottomScreenHost.leaveApp()
                }
            }
        })

        setContent {
            SkyrimAynTheme {
                val gameDir by GameFolder.dir.collectAsState()
                val steam by SkyrimEngine.steam.collectAsState()
                // The folder can go away after setup: moved out of Downloads, or an SD card not mounted. Asked again
                // (checked on every return to the app) instead of failing at Play.
                val folderThere = remember(gameDir, resumes) { gameDir?.let { java.io.File(it, "SkyrimSE.exe").isFile } == true }
                // Asked once, and only when it isn't there yet. Offline it waits for the next time.
                val needsSkse by androidx.compose.runtime.produceState(false, folderThere, steam, resumes, skseAsked) {
                    value = folderThere && !skseAsked && steam == SteamState.LOGGED_IN && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ModManager.load(); !ModManager.hasSkse() }
                }
                val setup = !hasFileAccess || !folderThere || (steam != SteamState.LOGGED_IN && steam != SteamState.OFFLINE)
                // Downloading Skyrim from Steam instead of picking a folder: sign in first, then the download.
                val downloadTo by SkyrimDownload.chosen.collectAsState()
                Box(Modifier.fillMaxSize()) {
                when {
                    !hasFileAccess -> FileAccessStep(onAllow = ::requestAllFilesAccess)
                    !folderThere && downloadTo != null && steam != SteamState.LOGGED_IN -> SteamStep(steam)
                    !folderThere && downloadTo != null -> DownloadStep(downloadTo!!)
                    !folderThere -> FolderStep(movedFrom = gameDir)
                    steam != SteamState.LOGGED_IN && steam != SteamState.OFFLINE -> SteamStep(steam)
                    needsSkse && !launching -> SkseStep(onInstall = { NexusActivity.open(this@MainActivity, getSkse = true) }, onSkip = { skipSkse() })
                    else -> {
                        // Updating from 1.0.2 or older: installed mods move into the app's storage once (see ModOverlay).
                        val moving by ModOverlay.moving.collectAsState()
                        val details by Showcase.card.collectAsState()
                        val card = details?.takeIf { !launching && modWarning == null && saveWarning == null }
                        if (card != null) TopDetails(card) { GoldButton("Play", ::play) }
                        else TitleScreen(onPlay = ::play, refresh = resumes, busy = launching || moving != null,
                            hint = moving?.let { (done, all) -> "Setting up your mod files (one time)… $done of $all" } ?: playHint)
                        modWarning?.let { broken ->
                            ModWarning(broken,
                                onPlayAnyway = { modWarning = null; play(checkMods = false, checkSave = true) },
                                onWithoutMods = { modWarning = null; LauncherSettings.set(LauncherSettings.mods, "Disabled"); play(checkMods = false, checkSave = true) },
                                onCancel = { modWarning = null })
                        }
                        saveWarning?.let { problem ->
                            SaveWarning(problem,
                                onPlayAnyway = { saveWarning = null; SaveGames.acknowledge(this@MainActivity, problem); play(checkMods = false) },
                                onCancel = { saveWarning = null })
                        }
                    }
                }
                // First run: the language can be changed before anything else (English until chosen).
                if (setup) SetupLanguage(Modifier.align(Alignment.TopEnd).padding(24.dp))
                // The title screen shows it itself; during setup a problem (out of space, last crash) still needs saying.
                if (setup) NoticeBox()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasFileAccess = Environment.isExternalStorageManager()
        SkyrimEngine.ensureSteam(this)
        resumes++
        Updater.resumeIfPermitted(this)    // back from "allow installs": continue the update
        SkyrimEngine.prepareEngine(this)   // resumes after a failed/offline attempt; no-op once prepared
        // Back from a game session: the launch is over.
        if (!launching && playHint == "Starting Skyrim…") playHint = null
        if (SkyrimEngine.autoRetry) { SkyrimEngine.autoRetry = false; window.decorView.postDelayed({ play(checkMods = false) }, 1500) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private var skseAsked by mutableStateOf(false)
    private fun skipSkse() { skseAsked = true; getSharedPreferences("modjack", MODE_PRIVATE).edit().putBoolean("skse_asked", true).apply() }

    override fun onStart() { super.onStart(); Showcase.onTop.value = true }
    override fun onStop() { Showcase.onTop.value = false; super.onStop() }

    /** While a list's details are up, the pad reads them: up and down scroll, L1 and R1 change the page. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val card = Showcase.card.value?.takeIf { !launching && modWarning == null && saveWarning == null } ?: return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (down) Showcase.scroll.tryEmit(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) Showcase.scroll.tryEmit(1)
            KeyEvent.KEYCODE_BUTTON_L1 -> if (down && event.repeatCount == 0) Showcase.step(-1)
            KeyEvent.KEYCODE_BUTTON_R1 -> if (down && event.repeatCount == 0) Showcase.step(1)
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_START -> if (card.play) return super.dispatchKeyEvent(event)
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Asked once, when the first list starts: without it Android hides the download's progress outside the app. */
    private fun askForNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val asked = getSharedPreferences("modjack", MODE_PRIVATE)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                ModJack.state.collect { s ->
                    if (s?.phase != ModJack.Phase.WORKING || asked.getBoolean("notifications", false)) return@collect
                    if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return@collect
                    asked.edit().putBoolean("notifications", true).apply()
                    notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (GameFolder.dir.value != null && hasFileAccess &&
            (keyCode == KeyEvent.KEYCODE_BUTTON_A || keyCode == KeyEvent.KEYCODE_BUTTON_START)
        ) {
            play(); return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private var launching by mutableStateOf(false)

    /** Prepares the game folder and container, then hands over to the built-in engine. */
    /** Plugins that need masters you don't have: the game would crash on load. Shown before Play. */
    private var modWarning by mutableStateOf<List<PluginEntry>?>(null)

    /** The newest save may not load with the current mods: shown before Play. */
    private var saveWarning by mutableStateOf<SaveGames.Problem?>(null)

    private fun play() = play(checkMods = true)

    private fun play(checkMods: Boolean, checkSave: Boolean = checkMods) {
        SkyrimEngine.launchNotice.value = null
        if (launching) return
        val dir = GameFolder.modded() ?: return
        if (checkMods || checkSave) {
            lifecycleScope.launch {
                val withMods = LauncherSettings.get(LauncherSettings.mods) == "Enabled"
                LoadOrder.load(this@MainActivity, dir)
                if (checkMods && withMods) {
                    LoadOrder.autoSort(dir)
                    val broken = LoadOrder.plugins.value.filter { it.active && it.missingMasters.isNotEmpty() }
                    if (broken.isNotEmpty()) { modWarning = broken; return@launch }
                }
                if (checkSave) {
                    val active = LoadOrder.plugins.value.filter { it.locked || (withMods && it.active) }.map { it.name.lowercase() }.toSet()
                    SaveGames.check(this@MainActivity, active)?.let { saveWarning = it; return@launch }
                }
                play(checkMods = false)
            }
            return
        }
        launching = true
        lifecycleScope.launch {
            try {
                // The player's folder, not the mods mirror: SkyrimSE.exe lives there.
                GameFolder.dir.value?.let { GameFolder.wrongVersion(it) }?.let {
                    playHint = it; Problems.record("Wrong Skyrim version", it); return@launch
                }
                // Still preparing the engine (first install): wait, showing where it's at.
                val prepJob = SkyrimEngine.prepareEngine(this@MainActivity)
                if (!prepJob.isCompleted) {
                    val show = launch { SkyrimEngine.prep.collect { p -> if (p != null) playHint = p.step + "…" + if (p.progress >= 0f) " ${(p.progress * 100).toInt()}%" else "" } }
                    prepJob.await()
                    show.cancel()
                }
                // Out of space: starting anyway made the engine retry the install in a loop. The notice says what to free.
                if (!prepJob.await() && SkyrimEngine.outOfSpace) {
                    playHint = null
                    Problems.record("Not enough free space", SkyrimEngine.launchNotice.value.orEmpty())
                    return@launch
                }
                SkyrimEngine.freeBytes(this@MainActivity).let { free ->
                    if (free < SkyrimEngine.PLAY_SPACE) {
                        playHint = null
                        SkyrimEngine.launchNotice.value = "Only ${free / (1024 * 1024)} MB free on the Thor. Skyrim needs at least " +
                            "${SkyrimEngine.PLAY_SPACE / (1024 * 1024)} MB for saves and shader caches: free some space, then press Play."
                        Problems.record("Not enough free space", "$free bytes free")
                        return@launch
                    }
                }
                playHint = "Preparing the companion…"
                SkyrimEngine.installSkse(this@MainActivity, dir)
                playHint = "Installing graphics drivers…"
                SkyrimEngine.installDrivers(this@MainActivity)
                playHint = "Linking your Skyrim to Steam…"
                if (!SkyrimEngine.registerGame(dir)) {
                    playHint = "Couldn't link this folder to Skyrim SE on your Steam account. Is the folder named \"Skyrim Special Edition\" and do you own the game?"
                    return@launch
                }
                playHint = "Preparing the game…"
                SkyrimEngine.configureContainer(this@MainActivity)
                playHint = "Starting Skyrim…"
                SkyrimEngine.launch(this@MainActivity)
            } catch (e: Exception) {
                playHint = null
                AppErrors.report("starting Skyrim", e)   // what happened in plain words, with SEND REPORT
            } finally {
                launching = false
            }
        }
    }

    private fun requestAllFilesAccess() {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(intent) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

}

// ---------------------------------------------------------------- shared look

@Composable
internal fun Backdrop(content: @Composable () -> Unit) {
    // Slow drifting mist behind the title, like the game's main menu smoke.
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "mist")
    val t by drift.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(90_000, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF26252A), Color(0xFF0B0B0D)), radius = 1400f))
            .drawBehind {
                val tile = size.height * 1.6f
                listOf(0.07f to 1f, 0.05f to -0.6f).forEach { (alpha, speed) ->
                    val off = ((t * speed * tile) % tile + tile) % tile - tile
                    var x = off
                    while (x < size.width) {
                        drawImage(WorldMaps.clouds, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(256, 256),
                            dstOffset = androidx.compose.ui.unit.IntOffset(x.toInt(), (size.height - tile).toInt() / 2),
                            dstSize = androidx.compose.ui.unit.IntSize(tile.toInt() + 1, tile.toInt()), alpha = alpha)
                        x += tile
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
        // First install: the engine downloads in the background while you set up. A quiet line at the bottom.
        val prep by SkyrimEngine.prep.collectAsState()
        // Only when there's real work: the quick re-check on later opens shouldn't flash a progress line.
        var showPrep by remember { mutableStateOf(false) }
        LaunchedEffect(prep != null) { showPrep = false; if (prep != null) { delay(1500); showPrep = true } }
        if (showPrep) prep?.let { p ->
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).width(420.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                SkyText(p.step.uppercase() + if (p.progress >= 0f) "  ·  ${(p.progress * 100).toInt()}%" else "…",
                    10.sp, Sky.Dim, 3.sp, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0x22FFFFFF))) {
                    if (p.progress >= 0f) Box(Modifier.fillMaxWidth(p.progress.coerceIn(0.02f, 1f)).height(2.dp).background(Palette.Gold.copy(alpha = 0.7f)))
                }
            }
        }
    }
}

@Composable
private fun GoldButton(label: String, onClick: () -> Unit, autoFocus: Boolean = true, wide: Boolean = false,
                       width: androidx.compose.ui.unit.Dp? = null, sub: String? = null) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (autoFocus) LaunchedEffect(label) { delay(300); runCatching { focus.requestFocus() } }
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(2.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, Palette.Gold.copy(alpha = if (focused) 1f else 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) Palette.Gold.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = Palette.Text,
        ),
        modifier = Modifier
            .width(width ?: if (wide) 420.dp else 280.dp)
            .height(if (sub != null) 80.dp else 64.dp)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused },
    ) {
        if (sub == null) Text(label.uppercase(), fontFamily = FontFamily.Serif, fontSize = 22.sp, letterSpacing = 6.sp)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label.uppercase(), fontFamily = FontFamily.Serif, fontSize = 22.sp, letterSpacing = 6.sp)
            Text(sub, color = Palette.Muted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SkyrimLogo(compact: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "SKYRIM",
            color = Color(0xFFEDEAE3), fontFamily = FontFamily.Serif,
            fontSize = if (compact) 56.sp else 96.sp, letterSpacing = if (compact) 12.sp else 18.sp,
        )
        Box(
            Modifier.padding(top = 6.dp).width(if (compact) 260.dp else 420.dp).height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Palette.Gold, Color.Transparent))),
        )
        Spacer(Modifier.size(if (compact) 8.dp else 12.dp))
        Text(
            "SPECIAL EDITION", color = Palette.Gold, fontFamily = FontFamily.Serif,
            fontSize = if (compact) 13.sp else 18.sp, letterSpacing = if (compact) 7.sp else 10.sp,
        )
    }
}

@Composable
private fun StepText(title: String, body: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 760.dp)) {
        Text(title, color = Palette.Text, fontFamily = FontFamily.Serif, fontSize = 30.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(body, color = Palette.Muted, fontSize = 17.sp, textAlign = TextAlign.Center, lineHeight = 24.sp)
    }
}

// ---------------------------------------------------------------- first boot

/** "STEP 2 OF 4  ·  YOUR GAME": where you are in first-time setup. */
@Composable
private fun StepLabel(n: Int, what: String) {
    SkyText("STEP $n OF 4  ·  $what", 12.sp, Sky.Dim, 4.sp, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
internal fun FileAccessStep(onAllow: () -> Unit) = Backdrop {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SkyrimLogo(compact = true)
        Spacer(Modifier.height(40.dp))
        StepLabel(1, "FILES")
        StepText(
            "Welcome",
            "To play, this app needs to read your copy of Skyrim from your device's storage. " +
                "Allow file access on the next screen. It's only used for your Skyrim folder, its saves and the mods you install.",
        )
        Spacer(Modifier.height(36.dp))
        GoldButton("Allow access", onAllow, wide = true)
    }
}

@Composable
internal fun FolderStep(movedFrom: String? = null, places: List<SkyrimDownload.Place>? = null) = Backdrop {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var choosingPlace by remember { mutableStateOf(places != null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = GameFolder.pathFromTreeUri(uri)
        if (path == null) { problem = "Couldn't read that location. Try a folder on internal storage or the SD card."; return@rememberLauncherForActivityResult }
        checking = true
        scope.launch {
            val result = GameFolder.check(path)
            checking = false
            if (result.ok) GameFolder.save(result.path) else problem = result.problem
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SkyrimLogo(compact = true)
        Spacer(Modifier.height(40.dp))
        StepLabel(2, "YOUR GAME")
        if (choosingPlace) StepText("Download Skyrim from Steam",
            "About ${gb(SkyrimDownload.ESTIMATE)} GB from your own Steam account. Choose where it goes: it's kept in a SkyrimSE-DualScreen folder there.")
        else StepText(
            if (movedFrom != null) "Where's your Skyrim folder now?" else "Select your Skyrim folder",
            if (movedFrom != null) "Skyrim isn't in ${movedFrom.removePrefix("/storage/emulated/0/")} any more. If you moved the folder, choose where it is now; " +
                "your mods and settings come with it. If it's on an SD card, put the card back in."
            else "Choose your \"Skyrim Special Edition\" folder: the one with SkyrimSE.exe and the Data folder. " +
                "Copy it from your PC's Steam library (steamapps/common), or pick a copy downloaded with an app such as GameNative or GameHub. " +
                "No PC? Download it from Steam here instead. Either way, you play the copy you own.",
        )
        Spacer(Modifier.height(36.dp))
        if (choosingPlace) {
            // Where the download goes: the Thor's storage or the SD card, with the room each has.
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val places = remember { places ?: SkyrimDownload.places(ctx) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                places.forEachIndexed { i, p ->
                    val short = p.free < SkyrimDownload.ESTIMATE
                    GoldButton(p.name, { if (short) problem = "Not enough space there: Skyrim needs about ${gb(SkyrimDownload.ESTIMATE)} GB and ${gb(p.free)} GB is free. Free up some space, or pick the other place." else SkyrimDownload.pick(p.root) },
                        autoFocus = i == 0, width = 300.dp, sub = "${gb(p.free)} GB free" + if (short) " · not enough" else "")
                    Spacer(Modifier.width(16.dp))
                }
                GoldButton("Back", { problem = null; choosingPlace = false }, autoFocus = false, width = 180.dp)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GoldButton(if (checking) "Checking…" else "Select folder", { if (!checking) { problem = null; picker.launch(null) } }, width = 340.dp)
                Spacer(Modifier.width(20.dp))
                GoldButton("Download from Steam", { problem = null; choosingPlace = true }, autoFocus = false, width = 440.dp)
            }
        }
        Spacer(Modifier.height(20.dp))
        AnimatedVisibility(visible = problem != null, enter = fadeIn(), exit = fadeOut()) {
            Text(problem ?: "", color = Palette.Bad, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 760.dp))
        }
    }
}

private fun gb(bytes: Long) = String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024 * 1024))

/** Skyrim downloading from the player's Steam account (no PC needed). Carries on if they leave the app. */
@Composable
internal fun DownloadStep(root: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by SkyrimDownload.state.collectAsState()
    LaunchedEffect(root) {
        SkyrimDownload.restore(ctx)
        if (SkyrimDownload.state.value == SkyrimDownload.State.Idle) SkyrimDownload.start(ctx, root)
    }
    DownloadPage(root, state)
}

/** The download screen for a given state (split out so it can be rendered in tests). */
@Composable
internal fun DownloadPage(root: String, state: SkyrimDownload.State) = Backdrop {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val where = I18n.tr(if (root == "/storage/emulated/0") "Internal storage" else "SD card") + " › " + SkyrimDownload.FOLDER
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SkyrimLogo(compact = true)
        Spacer(Modifier.height(40.dp))
        StepLabel(2, "YOUR GAME")
        val s = state
        StepText(
            when (s) {
                is SkyrimDownload.State.Paused -> "Download paused"
                is SkyrimDownload.State.Failed -> "Download stopped"
                is SkyrimDownload.State.Done -> "Skyrim is ready"
                else -> "Downloading Skyrim from Steam"
            },
            "From your Steam account to $where. Keep the Thor on Wi-Fi and charging. " +
                "You can leave the app; the download carries on.",
        )
        Spacer(Modifier.height(32.dp))
        when (s) {
            is SkyrimDownload.State.Running -> {
                Box(Modifier.width(620.dp).height(4.dp).background(Color(0x22FFFFFF))) {
                    Box(Modifier.fillMaxWidth(s.progress.coerceIn(0.01f, 1f)).height(4.dp).background(Palette.Gold.copy(alpha = 0.85f)))
                }
                Spacer(Modifier.height(12.dp))
                val eta = s.etaMs?.let { ms -> val min = (ms / 60_000).coerceAtLeast(1); if (min >= 60) "  ·  about ${min / 60} h ${min % 60} min left" else "  ·  about $min min left" }.orEmpty()
                Text(if (s.total > 0) "${gb(s.done)} of ${gb(s.total)} GB$eta" else s.status.ifEmpty { "Starting…" },
                    color = Palette.Muted, fontSize = 17.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
                GoldButton("Pause", { SkyrimDownload.pause() }, autoFocus = false, wide = true)
            }
            is SkyrimDownload.State.Starting -> Text(s.step + "…", color = Palette.Muted, fontSize = 17.sp)
            is SkyrimDownload.State.Paused, is SkyrimDownload.State.Failed -> {
                if (s is SkyrimDownload.State.Failed) Text(s.message, color = Palette.Bad, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 760.dp))
                if (s is SkyrimDownload.State.Paused && s.total > 0) Text("${gb(s.done)} of ${gb(s.total)} GB downloaded", color = Palette.Muted, fontSize = 17.sp)
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoldButton("Resume", { SkyrimDownload.start(ctx, root) }, width = 300.dp)
                    Spacer(Modifier.width(20.dp))
                    GoldButton("Pick a folder", { SkyrimDownload.abandon() }, autoFocus = false, width = 300.dp)
                }
            }
            else -> {}
        }
    }
}

/** Optional: the Script Extender, which most mods and nearly all lists need. */
@Composable
internal fun SkseStep(onInstall: () -> Unit, onSkip: () -> Unit) = Backdrop {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        SkyrimLogo(compact = true)
        Spacer(Modifier.height(32.dp))
        StepLabel(4, "MODS (OPTIONAL)")
        StepText(
            "Install the Script Extender?",
            "Most mods and nearly all mod lists need the Skyrim Script Extender (SKSE). The app gets the version for your Skyrim from Nexus Mods, " +
                "where you need a free or Premium account. Playing without mods works without it, and you can install it later from the bottom screen.",
        )
        Spacer(Modifier.height(28.dp))
        GoldButton("Install SKSE", onInstall, wide = true)
        Spacer(Modifier.height(14.dp))
        GoldButton("Not now", onSkip, autoFocus = false, wide = true)
    }
}

// ---------------------------------------------------------------- title

@Composable
private fun SteamStep(state: SteamState) = Backdrop {
    if (state == SteamState.NO_INTERNET) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SkyrimLogo(compact = true)
            Spacer(Modifier.height(48.dp))
            StepText("No internet connection", "The first sign-in to Steam needs Wi-Fi. After that you can play offline too. Turn on Wi-Fi and this continues by itself.")
        }
        return@Backdrop
    }
    // With a saved session, a moment of "signed out" is just Steam reconnecting (after a game, or Wi-Fi back):
    // keep saying "Connecting…" for a while rather than flashing the sign-in form.
    var graceOver by remember { mutableStateOf(!SkyrimEngine.canPlayOffline()) }
    LaunchedEffect(Unit) { delay(20_000); graceOver = true }
    if (state == SteamState.STARTING || !graceOver) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SkyrimLogo(compact = true)
            Spacer(Modifier.height(48.dp))
            var waited by remember { mutableStateOf(0) }
            LaunchedEffect(Unit) { while (true) { delay(1000); waited++ } }
            StepText("Connecting to Steam…", if (waited < 12) "Signing you in with your saved Steam session." else "This is taking longer than usual. Check that Wi-Fi is on. SkyrimSE-DualScreen keeps retrying.")
            if (waited >= 12) {
                Spacer(Modifier.height(24.dp))
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoldButton("Try again", { waited = 0; SkyrimEngine.reconnectSteam(ctx) }, autoFocus = true)
                    if (SkyrimEngine.canPlayOffline()) {
                        Spacer(Modifier.width(20.dp))
                        GoldButton("Play offline", { SkyrimEngine.playOffline = true })
                    }
                }
            }
        }
        return@Backdrop
    }
    LaunchedEffect(Unit) { SteamLogin.startQr() }
    val ui by SteamLogin.ui.collectAsState()
    SteamSignInPage(ui)
}

/** The Steam sign-in page (split out so it can be rendered in tests). */
@Composable
internal fun SteamSignInPage(ui: LoginUi) {
    // Scrolls when it doesn't fit (the on-screen keyboard takes half the screen), and stays clear of the keyboard.
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()
        .imePadding().verticalScroll(androidx.compose.foundation.rememberScrollState())
        .padding(horizontal = 48.dp, vertical = 16.dp)) {
        StepLabel(3, "STEAM")
        Text("Sign in to Steam", color = Palette.Text, fontFamily = FontFamily.Serif, fontSize = 30.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Skyrim checks with Steam that you own it, just like on PC. Sign in once and it signs in by itself after that, even offline. " +
                "Your password goes straight to Steam and is never stored.",
            color = Palette.Muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp),
        )
        Spacer(Modifier.height(18.dp))
        when (val s = ui) {
            is LoginUi.Ready -> SignInForms(s)
            is LoginUi.Working -> StepText(s.message, "")
            is LoginUi.Approve -> StepText("Check your phone", "Approve this sign-in in the Steam Mobile app.")
            is LoginUi.NeedCode -> CodeForm(s)
        }
    }
}

@Composable
private fun SignInForms(s: LoginUi.Ready) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.Top) {
        // QR: scan with the Steam Mobile app (Steam Guard tab → scan icon).
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(240.dp)) {
            Box(
                Modifier.size(200.dp).background(Color.White, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val url = s.qrUrl
                if (url == null) {
                    androidx.compose.material3.CircularProgressIndicator(color = Palette.Gold)
                } else {
                    val bmp = remember(url) { SteamLogin.qrBitmap(url, 480).asImageBitmap() }
                    androidx.compose.foundation.Image(bmp, contentDescription = "Steam sign-in QR code", modifier = Modifier.size(184.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Scan with the Steam app", color = Palette.Text, fontSize = 16.sp)
            Text("Steam Guard → scan icon", color = Palette.Muted, fontSize = 13.sp)
        }

        Box(Modifier.padding(horizontal = 28.dp).width(1.dp).height(200.dp).background(Palette.SurfaceHigh))

        Column(modifier = Modifier.width(360.dp)) {
            Text("Or use your account name", color = Palette.Muted, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            SkyrimField(user, { user = it }, "Steam account name")
            Spacer(Modifier.height(8.dp))
            SkyrimField(pass, { pass = it }, "Password", password = true)
            Spacer(Modifier.height(14.dp))
            GoldButton("Sign in", { SteamLogin.signIn(user, pass) }, autoFocus = false, wide = true)
            s.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Palette.Bad, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun CodeForm(s: LoginUi.NeedCode) {
    var code by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(520.dp)) {
        Text(
            if (s.email == null) "Enter the Steam Guard code from your Steam app" else "Enter the code Steam sent to ${s.email}",
            color = Palette.Text, fontSize = 18.sp, textAlign = TextAlign.Center,
        )
        if (s.wrongCode) {
            Spacer(Modifier.height(6.dp))
            Text("That code didn't work. Try the new one.", color = Palette.Bad, fontSize = 14.sp)
        }
        Spacer(Modifier.height(16.dp))
        SkyrimField(code, { code = it.take(8) }, "Code")
        Spacer(Modifier.height(20.dp))
        GoldButton("Continue", { SteamLogin.submitCode(code) }, autoFocus = false, wide = true)
    }
}

@Composable
internal fun SkyrimField(value: String, onChange: (String) -> Unit, label: String, password: Boolean = false) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (password) androidx.compose.ui.text.input.KeyboardType.Password
            else androidx.compose.ui.text.input.KeyboardType.Ascii,
            autoCorrectEnabled = false,
        ),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Gold,
            unfocusedBorderColor = Palette.Muted,
            focusedLabelColor = Palette.Gold,
            cursorColor = Palette.Gold,
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TitleScreen(onPlay: () -> Unit, hint: String?, busy: Boolean, refresh: Int = 0) = Backdrop {
    val context = androidx.compose.ui.platform.LocalContext.current
    var save by remember { mutableStateOf<SaveGames.Save?>(null) }
    // Re-read on every return to the launcher (a game session just saved), and once more a moment later
    // in case the game was still finishing the file.
    LaunchedEffect(refresh) { save = SaveGames.latest(context); kotlinx.coroutines.delay(4000); save = SaveGames.latest(context) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SkyrimLogo()
            Spacer(Modifier.height(36.dp))
            GoldButton(if (busy) "Starting…" else "Play", onPlay)
            // The last save, right under Play, like the game's Continue: its screenshot, who, where.
            save?.let { s -> Spacer(Modifier.height(18.dp)); ContinueCard(s, Modifier) }
            Spacer(Modifier.height(12.dp))
            AnimatedVisibility(visible = hint != null, enter = fadeIn(), exit = fadeOut()) {
                Text(hint ?: "", color = Palette.Muted, fontSize = 14.sp)
            }
        }
        val update by Updater.state.collectAsState()
        LaunchedEffect(Unit) { Updater.check(context) }
        when (val u = update) {
            is Updater.State.Available -> SkyText("UPDATE ${u.release.version} AVAILABLE  ·  TAP TO INSTALL", 11.sp, Sky.Text, 3.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp).clickable { Updater.install(context, u.release) }
                    .background(Color(0x99000000)).border(1.dp, Color(0x55FFFFFF)).padding(horizontal = 14.dp, vertical = 6.dp))
            is Updater.State.Downloading -> SkyText("DOWNLOADING UPDATE ${u.release.version}  ·  ${(u.progress * 100).toInt()}%", 11.sp, Sky.Dim, 3.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 6.dp))
            else -> {}
        }
        NoticeBox()
        val steamState by SkyrimEngine.steam.collectAsState()
        if (steamState == SteamState.OFFLINE)
            SkyText("OFFLINE  ·  STEAM RECONNECTS WHEN WI-FI IS BACK", 11.sp, Sky.Dim, 3.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(24.dp).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 6.dp))
        ModJackStrip(Modifier.align(Alignment.BottomStart).padding(24.dp).width(420.dp))
        val plugins by LoadOrder.plugins.collectAsState()
        val modsOn = LauncherSettings.get(LauncherSettings.mods) == "Enabled"
        val mods by ModManager.mods.collectAsState()
        val inUse by ModManager.linked.collectAsState()
        LaunchedEffect(Unit) { ModManager.refreshLinked(); ModManager.load(); GameFolder.modded()?.let { LoadOrder.load(context, it) } }
        // Mods, not plugins: SKSE plugins and frameworks have no plugin file but are just as active.
        val active = mods.size.takeIf { it > 0 } ?: plugins.count { !it.locked && it.active }
        Column(Modifier.align(Alignment.BottomEnd).padding(28.dp), horizontalAlignment = Alignment.End) {
            SkyText(if (!modsOn) "MODS OFF" else if (inUse != null) "PLAYING ${inUse?.name?.uppercase()}" else if (active == 0) "NO MODS" else "$active MOD${if (active == 1) "" else "S"} ACTIVE", 11.sp, Sky.Dim, 3.sp)
            SkyText("SKYRIM SE  ·  DUAL SCREEN", 11.sp, Sky.Faint, 4.sp)
        }
    }
}

/** The launcher's message box (setup problems, launch failures, last crash), with SEND REPORT when it's a problem. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.NoticeBox() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notice by SkyrimEngine.launchNotice.collectAsState()
    val problem by Problems.last.collectAsState()
    val reportScope = rememberCoroutineScope()
    var reporting by remember { mutableStateOf(false) }
    notice?.let { n ->
        // Something went wrong (not just "starting again…"): one tap builds the report and opens a filled-in issue.
        val canReport = problem?.detail?.startsWith(n) == true
        Column(Modifier.align(Alignment.TopCenter).padding(top = 28.dp).widthIn(max = 900.dp).background(Color(0xCC000000))
            .border(1.dp, Color(0x55FFFFFF)).clickable { SkyrimEngine.launchNotice.value = null }.padding(horizontal = 18.dp, vertical = 10.dp)) {
            SkyText(n, 14.sp, Sky.Text, 0.5.sp, maxLines = 3)
            if (canReport) {
                SkyText(if (reporting) "TYPE ON THE BOTTOM SCREEN…" else "SEND REPORT  ›", 12.sp, Sky.Text, 3.sp,
                    modifier = Modifier.padding(top = 8.dp).border(1.dp, Color(0x88FFFFFF)).clickable {
                        reporting = true
                        BugReport.askAndShare(context, reportScope) { SkyrimEngine.launchNotice.value = it; reporting = false }
                    }.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun ContinueCard(s: SaveGames.Save, modifier: Modifier) {
    // One quiet strip the width of the Play button: no box competing with it.
    // Sized to its content (no fill), so the title column centres it under Play.
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        s.shot?.let {
            androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.width(78.dp).height(44.dp).border(1.dp, Color(0x44FFFFFF)))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.widthIn(max = 280.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkyFitText(s.name.uppercase(), 14.sp, 10.sp, Sky.Text, 2.5.sp, modifier = Modifier.weight(1f, fill = false))
                SkyText("  ·  LEVEL ${s.level}", 11.sp, Sky.Body, 1.5.sp)
            }
            SkyFitText(listOfNotNull(s.race.takeIf { it.isNotBlank() }, s.location.takeIf { it.isNotBlank() }).joinToString("  ·  ").uppercase(),
                10.sp, 8.sp, Sky.Dim, 1.5.sp, modifier = Modifier.widthIn(max = 280.dp))
            SkyText("LAST SAVED " + android.text.format.DateUtils.getRelativeTimeSpanString(s.modified).toString().uppercase(), 9.sp, Sky.Faint, 1.5.sp)
        }
    }
}

/** The newest save is damaged, or was made with mods that are now off: say so before it crashes on load. */
@Composable
private fun SaveWarning(problem: SaveGames.Problem, onPlayAnyway: () -> Unit, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xE6000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(620.dp).background(Color(0xFF0B0B0B)).border(1.dp, Color(0x55FFFFFF)).padding(24.dp)) {
            when (problem) {
                is SaveGames.Problem.Damaged -> {
                    SkyText("YOUR LATEST SAVE LOOKS DAMAGED", 20.sp, Sky.Text, 4.sp)
                    Rule(Modifier.padding(vertical = 10.dp), color = Sky.Faint)
                    SkyText("Loading ${problem.save.nameWithoutExtension.take(40)} will probably crash Skyrim. Load an older save from the game's menu instead.",
                        14.sp, Sky.Body, 0.3.sp, light = true, maxLines = 3)
                }
                is SaveGames.Problem.MissingMods -> {
                    SkyText("YOUR LATEST SAVE USES MODS THAT ARE OFF", 20.sp, Sky.Text, 3.sp)
                    Rule(Modifier.padding(vertical = 10.dp), color = Sky.Faint)
                    problem.mods.take(6).forEach { SkyText(it, 15.sp, Sky.Body, 0.3.sp, modifier = Modifier.padding(vertical = 2.dp)) }
                    if (problem.mods.size > 6) SkyText("…and ${problem.mods.size - 6} more", 13.sp, Sky.Dim, 0.5.sp)
                    SkyText("Loading this save can crash Skyrim. Install or turn those mods back on, or start a new game or load another save from the game's menu.",
                        13.sp, Sky.Dim, 0.3.sp, light = true, maxLines = 3, modifier = Modifier.padding(top = 10.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyText("PLAY ANYWAY ›", 15.sp, Sky.Text, 3.sp, modifier = Modifier.clickable(onClick = onPlayAnyway)
                    .border(1.dp, Color(0x99FFFFFF)).padding(horizontal = 14.dp, vertical = 9.dp))
                Spacer(Modifier.weight(1f))
                SkyText("BACK", 13.sp, Sky.Dim, 2.sp, modifier = Modifier.clickable(onClick = onCancel).padding(9.dp))
            }
        }
    }
}

/** "These mods need files you don't have": play anyway, play without mods, or go back. */
@Composable
private fun ModWarning(broken: List<PluginEntry>, onPlayAnyway: () -> Unit, onWithoutMods: () -> Unit, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xE6000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(620.dp).background(Color(0xFF0B0B0B)).border(1.dp, Color(0x55FFFFFF)).padding(24.dp)) {
            SkyText("SOME MODS ARE MISSING FILES", 20.sp, Sky.Text, 4.sp)
            Rule(Modifier.padding(vertical = 10.dp), color = Sky.Faint)
            broken.take(6).forEach { p ->
                SkyText("${p.name}  needs  ${p.missingMasters.joinToString(", ")}", 15.sp, Sky.Body, 0.3.sp, maxLines = 2,
                    modifier = Modifier.padding(vertical = 3.dp))
            }
            if (broken.size > 6) SkyText("…and ${broken.size - 6} more", 13.sp, Sky.Dim, 0.5.sp)
            SkyText("Skyrim usually crashes on load like this. Get the missing mods in the Mod Manager, or turn these plugins off.",
                13.sp, Sky.Dim, 0.3.sp, light = true, maxLines = 3, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyText("PLAY WITHOUT MODS ›", 15.sp, Sky.Text, 3.sp, modifier = Modifier.clickable(onClick = onWithoutMods)
                    .border(1.dp, Color(0x99FFFFFF)).padding(horizontal = 14.dp, vertical = 9.dp))
                Spacer(Modifier.width(18.dp))
                SkyText("PLAY ANYWAY", 13.sp, Sky.Body, 2.sp, modifier = Modifier.clickable(onClick = onPlayAnyway).padding(9.dp))
                Spacer(Modifier.weight(1f))
                SkyText("BACK", 13.sp, Sky.Dim, 2.sp, modifier = Modifier.clickable(onClick = onCancel).padding(9.dp))
            }
        }
    }
}

/** First-run language choice, top right of the setup screens. */
@Composable
private fun SetupLanguage(modifier: Modifier) {
    val values by LauncherSettings.values.collectAsState()
    val current = values[LauncherSettings.language.key] ?: LauncherSettings.language.default
    var open by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.End) {
        SkyText("LANGUAGE  ·  ${current.uppercase()}  ${if (open) "▴" else "▾"}", 13.sp, Sky.Dim, 2.sp,
            modifier = Modifier.clickable { open = !open }.padding(horizontal = 12.dp, vertical = 8.dp))
        if (open) Column(
            Modifier.background(Color(0xEE141414)).border(1.dp, Sky.Line).padding(vertical = 6.dp)
                .height(360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalAlignment = Alignment.End,
        ) {
            LauncherSettings.language.options.filter { it != "System" }.forEach { name ->
                SkyText(name, 16.sp, if (name == current) Sky.Text else Sky.Body, 0.5.sp,
                    modifier = Modifier.clickable { LauncherSettings.set(LauncherSettings.language, name); open = false }
                        .padding(horizontal = 18.dp, vertical = 7.dp))
            }
        }
    }
}
