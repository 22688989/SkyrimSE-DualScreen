package com.skyrimayn

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.externaldisplay.IMEInputReceiver
import com.winlator.xserver.XKeycode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Skyrim's own console, worked the way a player would: its key, the command, Enter, and its key again. The game
 * doesn't tell the app whether the console is open, so [open] is what the app's own key presses add up to.
 */
internal object SkyrimConsole {
    /** [ask]: it can't simply be switched back, so it needs a second tap. */
    class Command(val label: String, val text: String, val ask: Boolean = false)

    val groups: List<Pair<String, List<Command>>> = listOf(
        "ON / OFF" to listOf(
            Command("God mode", "tgm"), Command("Can't die", "tim"), Command("Walk through walls", "tcl"), Command("Crimes unseen", "tdetect"),
            Command("Enemies don't fight", "tcai"), Command("Everyone stands still", "tai"), Command("Free camera", "tfc"), Command("Hide game menus", "tm"),
        ),
        "GO TO" to listOf(
            Command("Test room", "coc qasmoke", ask = true), Command("Riverwood", "coc riverwood", ask = true), Command("Dragonsreach", "coc whiterundragonsreach", ask = true),
        ),
        "CHARACTER" to listOf(
            Command("1,000 gold", "player.additem f 1000"), Command("50 lockpicks", "player.additem a 50"), Command("One level up", "player.advlevel", ask = true), Command("Carry 1,000", "player.setav carryweight 1000"),
            Command("Run faster", "player.setav speedmult 150"), Command("Normal speed", "player.setav speedmult 100"), Command("All spells", "psb", ask = true), Command("Change looks and name", "showracemenu", ask = true),
        ),
        "WORLD" to listOf(
            Command("Make it noon", "set gamehour to 12"), Command("Clear sky", "fw 81a"), Command("Show all map places", "tmm 1", ask = true), Command("Map fog", "tfow"),
        ),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open
    private val _running = MutableStateFlow<String?>(null)
    val running: StateFlow<String?> = _running

    /** What can be typed into the console, on one line. Its own key is left out: it would close it halfway. */
    fun clean(text: String) = text.lines().joinToString(" ").filter { it in ' '..'}' && it != '`' }.trim().take(200)
    /** The game loads another place and puts the console away itself. */
    internal fun leaves(text: String) = text.substringBefore(' ').lowercase().let { it == "coc" || it == "cow" || it == "coe" }

    private suspend fun tap(key: XKeycode) {
        val xs = app.gamenative.PluviaApp.xServerView?.getxServer() ?: return
        xs.injectKeyPress(key); try { delay(60) } finally { xs.injectKeyRelease(key) }
    }

    fun toggle() { scope.launch { turn.withLock { tap(XKeycode.KEY_GRAVE); _open.value = !_open.value } } }
    /** A game that just started has its console closed. */
    fun reset() { _open.value = false }

    fun run(command: String) {
        val text = clean(command)
        if (text.isEmpty()) return
        scope.launch {
            turn.withLock {
                val xs = app.gamenative.PluviaApp.xServerView?.getxServer() ?: return@withLock
                _running.value = text
                try {
                    Timber.i("SkyrimAYN: console command: $text")
                    val mine = !_open.value
                    if (mine) { tap(XKeycode.KEY_GRAVE); delay(500) }   // it slides in
                    for (c in text) { IMEInputReceiver.press(xs, c, 30); delay(25) }
                    delay(100)
                    tap(XKeycode.KEY_ENTER)
                    if (leaves(text)) _open.value = false
                    else if (mine) { delay(300); tap(XKeycode.KEY_GRAVE) }
                    delay(200)
                } finally { _running.value = null }
            }
        }
    }

    // Commands the player typed, newest first.
    private const val KEY = "console_recent"
    fun recent(context: Context) = context.getSharedPreferences("companion", 0).getString(KEY, "").orEmpty().lines().filter { it.isNotEmpty() }
    fun remember(context: Context, command: String): List<String> =
        (listOf(clean(command)) + recent(context)).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(6)
            .also { context.getSharedPreferences("companion", 0).edit().putString(KEY, it.joinToString("\n")).apply() }
}

/** The companion's optional CONSOLE tab (CONSOLE TAB in its settings). */
@Composable
internal fun ConsoleTab(onNotice: (String) -> Unit) {
    val context = LocalContext.current
    val open by SkyrimConsole.open.collectAsState()
    val running by SkyrimConsole.running.collectAsState()
    var recent by remember { mutableStateOf(SkyrimConsole.recent(context)) }
    var asking by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(asking) { if (asking != null) { delay(3000); asking = null } }
    fun run(text: String) { if (running == null) { SkyrimConsole.run(text); onNotice(text) } }
    fun type() {
        var typed = ""
        val below = BottomScreenHost.editText("Console command", "", onChange = { typed = it }, onDone = {
            if (SkyrimConsole.clean(typed).isNotEmpty()) { recent = SkyrimConsole.remember(context, typed); run(typed) }
        })
        // One screen: straight into the game's console.
        if (!below) { if (!open) SkyrimConsole.toggle(); SkyrimEngine.showKeyboard() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConsoleButton("TYPE A COMMAND", "opens the keyboard", Modifier.weight(1f)) { type() }
            ConsoleButton(if (open) "CLOSE CONSOLE" else "OPEN CONSOLE", "on the top screen", Modifier.weight(1f)) { SkyrimConsole.toggle() }
        }
        SkyText(running?.let { "Typing $it …" } ?: "Save first: some commands can't be undone.", 12.sp, Sky.Dim, 0.5.sp, light = true, modifier = Modifier.padding(vertical = 6.dp))
        if (recent.isNotEmpty()) {
            SectionHeader("RECENT")
            ConsoleGrid(recent) { c, m -> ConsoleButton(c, null, m) { run(c) } }
        }
        SkyrimConsole.groups.forEach { (title, commands) ->
            SectionHeader(title)
            ConsoleGrid(commands) { c, m ->
                ConsoleButton(if (asking == c.text) "TAP AGAIN" else c.label.uppercase(), c.text, m) {
                    if (c.ask && asking != c.text) asking = c.text else { asking = null; run(c.text) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun <T> ConsoleGrid(all: List<T>, cell: @Composable (T, Modifier) -> Unit) {
    all.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { cell(it, Modifier.weight(1f)) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ConsoleButton(label: String, command: String?, modifier: Modifier, onTap: () -> Unit) {
    Column(modifier.clickable(onClick = onTap).background(Color(0x14FFFFFF)).border(1.dp, Sky.Line).padding(horizontal = 12.dp, vertical = 9.dp)) {
        SkyFitText(label, 15.sp, 10.sp, Sky.Text, 1.sp)
        if (command != null) SkyText(command, 12.sp, Sky.Dim, 0.5.sp, light = true)
    }
}
