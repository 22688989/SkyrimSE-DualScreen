package com.skyrimayn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.externaldisplay.IMEInputReceiver
import com.winlator.winhandler.MouseEventFlags
import com.winlator.winhandler.WinHandler
import com.winlator.xserver.Pointer
import com.winlator.xserver.XKeycode
import com.winlator.xserver.XServer
import kotlinx.coroutines.delay
import timber.log.Timber
import kotlin.math.abs

/**
 * Keys and mouse for the game, sent through the engine's X server like a real keyboard and mouse. For mod windows
 * that want them, such as Community Shaders' menu or Open Animation Replacer's editor. In order, on one thread of
 * its own, so touch handling never waits on the engine.
 */
internal object KeysAndMouse {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "keys-and-mouse").apply { isDaemon = true } }

    private fun server(): XServer? = app.gamenative.PluviaApp.xServerView?.getxServer()

    /** The game's screen is up, so keys and mouse reach it. */
    fun ready(): Boolean = server() != null

    private fun send(block: (XServer) -> Unit) {
        worker.execute {
            val xs = server()
            if (xs != null) runCatching { block(xs) }.onFailure { Timber.w(it, "SkyrimAYN: keys and mouse") }
        }
    }

    fun keyDown(key: XKeycode) = send { it.injectKeyPress(key) }
    fun keyUp(key: XKeycode) = send { it.injectKeyRelease(key) }
    /**
     * The mouse goes through the engine's Windows-side handler (winhandler.exe, Windows' own SendInput), the way
     * GameNative's on-screen mouse does it (TouchMouse). The X server only when that handler isn't there.
     */
    private fun windows(xs: XServer): WinHandler? = xs.winHandler?.takeIf { xs.inputEventSink == null }

    fun move(dx: Int, dy: Int) = send { xs ->
        val h = windows(xs)
        if (h != null) h.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0) else xs.injectPointerMoveDelta(dx, dy)
    }
    fun button(button: Pointer.Button, down: Boolean) = send { press(it, button, down) }
    fun click(button: Pointer.Button) = send { press(it, button, true); Thread.sleep(50); press(it, button, false) }

    private fun press(xs: XServer, button: Pointer.Button, down: Boolean) {
        val h = windows(xs)
        if (h != null) {
            val flags = when (button) {
                Pointer.Button.BUTTON_LEFT -> if (down) MouseEventFlags.LEFTDOWN else MouseEventFlags.LEFTUP
                Pointer.Button.BUTTON_RIGHT -> if (down) MouseEventFlags.RIGHTDOWN else MouseEventFlags.RIGHTUP
                else -> 0
            }
            if (flags != 0) h.mouseEvent(flags, 0, 0, 0)
        } else if (down) xs.injectPointerButtonPress(button) else xs.injectPointerButtonRelease(button)
    }

    /** Wheel steps: positive scrolls down. */
    fun scroll(steps: Int) {
        if (steps == 0) return
        send { xs ->
            val h = windows(xs)
            if (h != null) h.mouseEvent(MouseEventFlags.WHEEL, 0, 0, -120 * steps)
            else {
                val wheel = if (steps > 0) Pointer.Button.BUTTON_SCROLL_DOWN else Pointer.Button.BUTTON_SCROLL_UP
                repeat(abs(steps)) { xs.injectPointerButtonPress(wheel); Thread.sleep(15); xs.injectPointerButtonRelease(wheel); Thread.sleep(15) }
            }
        }
    }

    /** For bug reports: which way the mouse goes, and where the engine thinks the pointer is. */
    fun logState(why: String) = send { xs ->
        Timber.i("SkyrimAYN: keys and mouse ($why): windows side=${windows(xs) != null}, relative=${xs.isRelativeMouseMovement}, " +
            "sink=${xs.inputEventSink != null}, pointer=${xs.pointer.x},${xs.pointer.y}")
    }

    /** Types text the way the bottom keyboard does for the game, capitals and symbols included. */
    fun type(text: String) = send { xs -> for (c in text) { IMEInputReceiver.press(xs, c, 30); Thread.sleep(25) } }
}

private class Cap(val label: String, val key: XKeycode, val weight: Float = 1f)

private val functionRow = listOf(
    Cap("ESC", XKeycode.KEY_ESC, 1.2f), Cap("F1", XKeycode.KEY_F1), Cap("F2", XKeycode.KEY_F2), Cap("F3", XKeycode.KEY_F3),
    Cap("F4", XKeycode.KEY_F4), Cap("F5", XKeycode.KEY_F5), Cap("F6", XKeycode.KEY_F6), Cap("F7", XKeycode.KEY_F7), Cap("F8", XKeycode.KEY_F8),
    Cap("F9", XKeycode.KEY_F9), Cap("F10", XKeycode.KEY_F10), Cap("F11", XKeycode.KEY_F11), Cap("F12", XKeycode.KEY_F12),
)
private val editRow = listOf(
    Cap("`", XKeycode.KEY_GRAVE), Cap("TAB", XKeycode.KEY_TAB, 1.2f), Cap("INS", XKeycode.KEY_INSERT), Cap("HOME", XKeycode.KEY_HOME, 1.2f),
    Cap("PG UP", XKeycode.KEY_PRIOR, 1.3f), Cap("DEL", XKeycode.KEY_DEL), Cap("END", XKeycode.KEY_END), Cap("PG DN", XKeycode.KEY_NEXT, 1.3f),
    Cap("BACK", XKeycode.KEY_BKSP, 1.3f),
)
private val modifierKeys = listOf(Cap("SHIFT", XKeycode.KEY_SHIFT_L, 1.3f), Cap("CTRL", XKeycode.KEY_CTRL_L, 1.2f), Cap("ALT", XKeycode.KEY_ALT_L))
private val lastRow = listOf(
    Cap("SPACE", XKeycode.KEY_SPACE, 1.6f), Cap("ENTER", XKeycode.KEY_ENTER, 1.4f), Cap("NUM *", XKeycode.KEY_KP_MULTIPLY, 1.2f),
    Cap("←", XKeycode.KEY_LEFT), Cap("↑", XKeycode.KEY_UP), Cap("↓", XKeycode.KEY_DOWN), Cap("→", XKeycode.KEY_RIGHT),
)

/** A small keyboard drawn in the tab strip's colours, for the button that opens [KeysAndMousePanel]. */
@Composable
internal fun KeysIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 20.dp, height = 14.dp)) {
        val line = 1.3.dp.toPx()
        drawRoundRect(color, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(2.dp.toPx()), style = Stroke(line))
        val dot = 1.6.dp.toPx()
        for (row in 0..1) for (col in 0..4) {
            drawRect(color, Offset(size.width * (0.17f + col * 0.15f) - dot / 2, size.height * (0.3f + row * 0.22f) - dot / 2), Size(dot, dot))
        }
        drawRect(color, Offset(size.width * 0.3f, size.height * 0.72f - dot / 2), Size(size.width * 0.4f, dot))
    }
}

/** The number keys above the letters, and the numpad, as the NUMBERS tab shows them. */
private val numberRow = listOf(
    Cap("1", XKeycode.KEY_1), Cap("2", XKeycode.KEY_2), Cap("3", XKeycode.KEY_3), Cap("4", XKeycode.KEY_4), Cap("5", XKeycode.KEY_5),
    Cap("6", XKeycode.KEY_6), Cap("7", XKeycode.KEY_7), Cap("8", XKeycode.KEY_8), Cap("9", XKeycode.KEY_9), Cap("0", XKeycode.KEY_0),
    Cap("-", XKeycode.KEY_MINUS), Cap("=", XKeycode.KEY_EQUAL),
)
private val numpad = listOf(
    listOf(Cap("NUM LOCK", XKeycode.KEY_NUM_LOCK, 1.4f), Cap("NUM /", XKeycode.KEY_KP_DIVIDE), Cap("NUM *", XKeycode.KEY_KP_MULTIPLY), Cap("NUM -", XKeycode.KEY_KP_SUBTRACT)),
    listOf(Cap("NUM 7", XKeycode.KEY_KP_7), Cap("NUM 8", XKeycode.KEY_KP_8), Cap("NUM 9", XKeycode.KEY_KP_9), Cap("NUM +", XKeycode.KEY_KP_ADD)),
    listOf(Cap("NUM 4", XKeycode.KEY_KP_4), Cap("NUM 5", XKeycode.KEY_KP_5), Cap("NUM 6", XKeycode.KEY_KP_6), Cap("NUM ENTER", XKeycode.KEY_KP_ENTER, 1.4f)),
    listOf(Cap("NUM 1", XKeycode.KEY_KP_1), Cap("NUM 2", XKeycode.KEY_KP_2), Cap("NUM 3", XKeycode.KEY_KP_3), Cap("NUM 0", XKeycode.KEY_KP_0), Cap("NUM .", XKeycode.KEY_KP_DEL)),
)

/** What the panel shows at once: everything when it fits, otherwise one tab at a time. */
private enum class PadPage(val label: String) { ALL("KEYS AND MOUSE"), KEYS("KEYS"), MOUSE("MOUSE"), NUMBERS("NUMBERS") }

/**
 * KEYBOARD AND MOUSE over the companion: keys a mod's window may ask for, a touchpad for the pointer, and the
 * mouse buttons. The game keeps running underneath. Everything held is let go when it closes. It measures the
 * space it gets: when the keys and a usable touchpad fit together they share one page, otherwise KEYS, MOUSE and
 * NUMBERS are tabs of their own. Narrow screens get the F keys on two rows.
 */
@Composable
internal fun KeysAndMousePanel(onClose: () -> Unit) {
    val sticky = remember { StickyKeys<XKeycode>() }
    var shown by remember { mutableIntStateOf(0) }   // redraws the modifier keys after a change
    var ready by remember { mutableStateOf(KeysAndMouse.ready()) }
    var chosen by remember { mutableStateOf<PadPage?>(null) }
    LaunchedEffect(Unit) { KeysAndMouse.logState("opened"); while (true) { ready = KeysAndMouse.ready(); delay(1000) } }
    DisposableEffect(Unit) {
        onDispose {
            // Keys and buttons under a finger let go by themselves; Shift, Ctrl and Alt are let go here.
            sticky.clear().forEach { KeysAndMouse.keyUp(it) }
        }
    }
    fun ordinary(c: Cap) = Pair<() -> Unit, () -> Unit>(
        { KeysAndMouse.keyDown(c.key) },
        { KeysAndMouse.keyUp(c.key); sticky.afterKey().forEach { KeysAndMouse.keyUp(it) }; shown++ },
    )
    fun type() {
        var typed = ""
        val below = BottomScreenHost.editText("Type into the game", "", onChange = { typed = it }, onDone = { if (typed.isNotEmpty()) KeysAndMouse.type(typed) })
        if (!below) SkyrimEngine.showKeyboard()
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF070707)).clickable(enabled = false) {}) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)) {
            val narrow = maxWidth < 420.dp
            val keyRows = if (narrow) 5 else 4
            // Header and tabs, the key rows, a touchpad of at least 150 dp, the mouse buttons and the note.
            val together = maxHeight >= 70.dp + 38.dp * keyRows + 150.dp + 54.dp + 30.dp
            val pages: List<PadPage> = if (together) listOf(PadPage.ALL, PadPage.NUMBERS) else listOf(PadPage.KEYS, PadPage.MOUSE, PadPage.NUMBERS)
            val page = chosen?.takeIf { it in pages } ?: pages.first()
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkyText("‹", 26.sp, Sky.Text, 0.sp, modifier = Modifier.clickable(onClick = onClose).padding(end = 10.dp))
                    pages.forEach { pg ->
                        val sel = pg == page
                        SkyFitText(pg.label, if (sel) 14.sp else 12.sp, 8.sp, if (sel) Sky.Text else Sky.Dim, 1.5.sp,
                            modifier = Modifier.weight(1f).clickable { chosen = pg }.padding(vertical = 8.dp, horizontal = 4.dp))
                    }
                    SkyText("DONE", 13.sp, Sky.Text, 2.sp, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
                }
                Rule()
                if (!ready) SkyText("Works once the game is on the top screen.", 11.sp, Sky.Health, 0.5.sp, light = true, modifier = Modifier.padding(top = 4.dp))
                val modifiers: @Composable ColumnScope.() -> Unit = {
                    Row(Modifier.fillMaxWidth()) {
                        modifierKeys.forEach { c ->
                            val state = shown.let { sticky.state(c.key) }
                            KeyCap(c.label, Modifier.weight(c.weight), lit = state != StickyKeys.State.OFF, locked = state == StickyKeys.State.LOCKED, onDown = {}) {
                                val wasOff = sticky.state(c.key) == StickyKeys.State.OFF
                                val down = sticky.tap(c.key)
                                if (down && wasOff) KeysAndMouse.keyDown(c.key)
                                if (!down) KeysAndMouse.keyUp(c.key)
                                shown++
                            }
                        }
                        KeyCap("TYPE", Modifier.weight(1.3f), onDown = {}) { type() }
                    }
                }
                val keys: @Composable ColumnScope.() -> Unit = {
                    if (narrow) {
                        KeyRow(functionRow.take(7)) { ordinary(it) }
                        KeyRow(functionRow.drop(7)) { ordinary(it) }
                    } else KeyRow(functionRow) { ordinary(it) }
                    KeyRow(editRow) { ordinary(it) }
                    modifiers()
                    KeyRow(lastRow) { ordinary(it) }
                }
                val mouse: @Composable ColumnScope.() -> Unit = {
                    Row(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                        Touchpad(Modifier.weight(1f).fillMaxHeight())
                        ScrollStrip(Modifier.width(46.dp).fillMaxHeight().padding(start = 6.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MouseButton("LEFT CLICK", Pointer.Button.BUTTON_LEFT, Modifier.weight(1f))
                        MouseButton("RIGHT CLICK", Pointer.Button.BUTTON_RIGHT, Modifier.weight(1f))
                    }
                }
                when (page) {
                    PadPage.ALL -> { keys(); mouse() }
                    PadPage.KEYS -> { keys(); Box(Modifier.weight(1f)) }
                    PadPage.MOUSE -> { modifiers(); mouse() }
                    PadPage.NUMBERS -> {
                        if (narrow) {
                            KeyRow(numberRow.take(6)) { ordinary(it) }
                            KeyRow(numberRow.drop(6)) { ordinary(it) }
                        } else KeyRow(numberRow) { ordinary(it) }
                        Box(Modifier.height(8.dp))
                        numpad.forEach { row -> KeyRow(row) { ordinary(it) } }
                        modifiers()
                        Box(Modifier.weight(1f))
                    }
                }
                val note = when (page) {
                    PadPage.NUMBERS -> "NUM keys are the numpad, which some mods use. Turn NUM LOCK on if they type nothing."
                    PadPage.KEYS -> "SHIFT, CTRL, ALT: one tap holds it for the next key, two taps keep it down, a third lets go. MOUSE has the touchpad."
                    else -> "Drag on the pad to move the pointer, tap it to click. Hold LEFT CLICK while dragging to drag. SHIFT, CTRL, ALT: one tap holds it for the next key, two taps keep it down."
                }
                SkyText(note, 10.sp, Sky.Dim, 0.3.sp, light = true, maxLines = 3, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun KeyRow(caps: List<Cap>, actions: (Cap) -> Pair<() -> Unit, () -> Unit>) {
    Row(Modifier.fillMaxWidth()) {
        caps.forEach { c ->
            val (down, up) = actions(c)
            KeyCap(c.label, Modifier.weight(c.weight), onDown = down, onUp = up)
        }
    }
}

/** A key that is down while the finger is on it, so holding an arrow or BACK works like a real key. */
@Composable
private fun KeyCap(label: String, modifier: Modifier, lit: Boolean = false, locked: Boolean = false, onDown: () -> Unit, onUp: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val fill = when { pressed || locked -> Color(0x66FFFFFF); lit -> Color(0x33FFFFFF); else -> Color(0x14FFFFFF) }
    Box(
        modifier.height(38.dp).padding(2.dp).background(fill).border(1.dp, if (lit) Sky.Text else Sky.Line)
            .pointerInput(label) {
                detectTapGestures(onPress = {
                    pressed = true
                    onDown()
                    try { tryAwaitRelease() } finally { pressed = false; onUp() }
                })
            },
        contentAlignment = Alignment.Center,
    ) { SkyFitText(label, 12.sp, 7.sp, Sky.Text, 0.5.sp) }
}

@Composable
private fun Touchpad(modifier: Modifier) {
    val motion = remember { PadMotion(1.4f) }
    Box(
        modifier.background(Color(0x0FFFFFFF)).border(1.dp, Sky.Line)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    val id = first.id
                    val started = first.uptimeMillis
                    var moved = 0f
                    var lifted = false
                    motion.reset()
                    KeysAndMouse.logState("touchpad")
                    while (!lifted) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
                        if (change == null) {
                            lifted = true
                        } else if (!change.pressed) {
                            lifted = true
                            if (isPadTap(moved, change.uptimeMillis - started, viewConfiguration.touchSlop)) KeysAndMouse.click(Pointer.Button.BUTTON_LEFT)
                        } else {
                            val d = change.positionChange()
                            moved += d.getDistance()
                            val (x, y) = motion.move(d.x, d.y)
                            if (x != 0 || y != 0) KeysAndMouse.move(x, y)
                            change.consume()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { SkyText("TOUCHPAD", 11.sp, Sky.Faint, 3.sp) }
}

@Composable
private fun ScrollStrip(modifier: Modifier) {
    val scroll = remember { PadScroll(36f) }
    Box(
        modifier.background(Color(0x0FFFFFFF)).border(1.dp, Sky.Line)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val id = awaitFirstDown().id
                    var lifted = false
                    scroll.reset()
                    while (!lifted) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
                        if (change == null || !change.pressed) {
                            lifted = true
                        } else {
                            KeysAndMouse.scroll(scroll.drag(change.positionChange().y))
                            change.consume()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { SkyText("SCROLL", 8.sp, Sky.Faint, 1.sp) }
}

@Composable
private fun MouseButton(label: String, button: Pointer.Button, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier.height(48.dp).background(if (pressed) Color(0x66FFFFFF) else Color(0x14FFFFFF)).border(1.dp, Sky.Line)
            .pointerInput(button) {
                detectTapGestures(onPress = {
                    pressed = true
                    KeysAndMouse.button(button, true)
                    try { tryAwaitRelease() } finally { pressed = false; KeysAndMouse.button(button, false) }
                })
            },
        contentAlignment = Alignment.Center,
    ) { SkyText(label, 13.sp, Sky.Text, 2.sp) }
}
