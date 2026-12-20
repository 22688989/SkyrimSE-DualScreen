package app.gamenative.externaldisplay

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import com.winlator.xserver.XKeycode
import com.winlator.xserver.XServer
import timber.log.Timber
import java.util.concurrent.Executors

/**
 * Invisible view that receives IME (soft keyboard) input from Android system keyboard
 * and forwards it to XServer as keyboard events for the game.
 * 
 * This is needed when the system keyboard is pinned to the external display
 */
class IMEInputReceiver(
    context: Context,
    private val xServer: XServer,
    private val displayContext: Context = context,
) : FrameLayout(context) {

    companion object {
        private const val SHIFT_MS = 35L
        /** One at a time, so letters and backspaces reach the game in the order they were typed. */
        private val typing = Executors.newSingleThreadExecutor { r -> Thread(r, "ime-typing").apply { isDaemon = true } }
        private val SHIFTED_SYMBOLS = setOf(
            ')', '!', '@', '#', '$', '%', '^', '&', '*', '(',
            '_', '+', '{', '}', '|', ':', '"', '<', '>', '?', '~',
        )

        /** Presses [char]'s key, held for [hold] ms, and waits for it. False when no key types it. */
        fun press(xServer: XServer, char: Char, hold: Long = 0): Boolean {
            val key = charToKeyDispatch(char) ?: return false
            // Shift is a key of its own to the game: Keyboard.onKeyEvent ignores an event's meta state. It's held a moment
            // on both sides of the letter, or a game that looks at the keys once a frame would miss it.
            if (key.requiresShift) { xServer.injectKeyPress(XKeycode.KEY_SHIFT_L); Thread.sleep(SHIFT_MS) }
            try {
                xServer.keyboard.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key.keyCode))
                Thread.sleep(if (key.requiresShift) maxOf(hold, SHIFT_MS) else hold)
                xServer.keyboard.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key.keyCode))
            } finally {
                if (key.requiresShift) { Thread.sleep(SHIFT_MS); xServer.injectKeyRelease(XKeycode.KEY_SHIFT_L) }
            }
            return true
        }

        private data class KeyDispatch(
            val keyCode: Int,
            val requiresShift: Boolean,
        )

        private fun charToKeyDispatch(char: Char): KeyDispatch? {
            val isUppercaseLetter = char in 'A'..'Z'
            val normalizedChar = if (isUppercaseLetter) char.lowercaseChar() else char

            val keyCode = when (normalizedChar) {
                'a' -> KeyEvent.KEYCODE_A
                'b' -> KeyEvent.KEYCODE_B
                'c' -> KeyEvent.KEYCODE_C
                'd' -> KeyEvent.KEYCODE_D
                'e' -> KeyEvent.KEYCODE_E
                'f' -> KeyEvent.KEYCODE_F
                'g' -> KeyEvent.KEYCODE_G
                'h' -> KeyEvent.KEYCODE_H
                'i' -> KeyEvent.KEYCODE_I
                'j' -> KeyEvent.KEYCODE_J
                'k' -> KeyEvent.KEYCODE_K
                'l' -> KeyEvent.KEYCODE_L
                'm' -> KeyEvent.KEYCODE_M
                'n' -> KeyEvent.KEYCODE_N
                'o' -> KeyEvent.KEYCODE_O
                'p' -> KeyEvent.KEYCODE_P
                'q' -> KeyEvent.KEYCODE_Q
                'r' -> KeyEvent.KEYCODE_R
                's' -> KeyEvent.KEYCODE_S
                't' -> KeyEvent.KEYCODE_T
                'u' -> KeyEvent.KEYCODE_U
                'v' -> KeyEvent.KEYCODE_V
                'w' -> KeyEvent.KEYCODE_W
                'x' -> KeyEvent.KEYCODE_X
                'y' -> KeyEvent.KEYCODE_Y
                'z' -> KeyEvent.KEYCODE_Z
                '0', ')' -> KeyEvent.KEYCODE_0
                '1', '!' -> KeyEvent.KEYCODE_1
                '2', '@' -> KeyEvent.KEYCODE_2
                '3', '#' -> KeyEvent.KEYCODE_3
                '4', '$' -> KeyEvent.KEYCODE_4
                '5', '%' -> KeyEvent.KEYCODE_5
                '6', '^' -> KeyEvent.KEYCODE_6
                '7', '&' -> KeyEvent.KEYCODE_7
                '8', '*' -> KeyEvent.KEYCODE_8
                '9', '(' -> KeyEvent.KEYCODE_9
                ' ' -> KeyEvent.KEYCODE_SPACE
                '\n' -> KeyEvent.KEYCODE_ENTER
                '-', '_' -> KeyEvent.KEYCODE_MINUS
                '=', '+' -> KeyEvent.KEYCODE_EQUALS
                '[', '{' -> KeyEvent.KEYCODE_LEFT_BRACKET
                ']', '}' -> KeyEvent.KEYCODE_RIGHT_BRACKET
                '\\', '|' -> KeyEvent.KEYCODE_BACKSLASH
                ';', ':' -> KeyEvent.KEYCODE_SEMICOLON
                '\'', '"' -> KeyEvent.KEYCODE_APOSTROPHE
                ',', '<' -> KeyEvent.KEYCODE_COMMA
                '.', '>' -> KeyEvent.KEYCODE_PERIOD
                '/', '?' -> KeyEvent.KEYCODE_SLASH
                '`', '~' -> KeyEvent.KEYCODE_GRAVE
                else -> null
            } ?: return null

            val requiresShift = isUppercaseLetter || char in SHIFTED_SYMBOLS

            return KeyDispatch(keyCode = keyCode, requiresShift = requiresShift)
        }
    }

    private var imeSessionActive = false

    init {
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun onCheckIsTextEditor(): Boolean {
        val isEditor = imeSessionActive && hasFocus()
        Timber.d("IMEInputReceiver: onCheckIsTextEditor called - returning $isEditor")
        return isEditor
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        if (!imeSessionActive || !hasFocus()) {
            Timber.d(
                "IMEInputReceiver: onCreateInputConnection ignored (active=$imeSessionActive, hasFocus=${hasFocus()})",
            )
            return BaseInputConnection(this, false)
        }

        Timber.d("IMEInputReceiver: onCreateInputConnection called!")
        // Disable autocomplete/suggestions so each key commits immediately
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT or 
                             EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                             EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or 
                              EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                              EditorInfo.IME_ACTION_NONE
        
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                Timber.d("IMEInputReceiver: commitText called with: '$text'")
                text?.forEach { char ->
                    sendCharacterToGame(char)
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                Timber.d("IMEInputReceiver: deleteSurroundingText called")
                if (beforeLength > 0) {
                    typing.execute {
                        repeat(beforeLength) {
                            xServer.injectKeyPress(XKeycode.KEY_BKSP, 0)
                            xServer.injectKeyRelease(XKeycode.KEY_BKSP)
                        }
                    }
                    Timber.v("IMEInputReceiver: Sent backspace x$beforeLength")
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DEL) {
                    typing.execute {
                        xServer.injectKeyPress(XKeycode.KEY_BKSP, 0)
                        xServer.injectKeyRelease(XKeycode.KEY_BKSP)
                    }
                    Timber.v("IMEInputReceiver: Sent backspace from sendKeyEvent")
                    return true
                }
                return super.sendKeyEvent(event)
            }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        Timber.d("IMEInputReceiver: onWindowFocusChanged: $hasWindowFocus")
        if (hasWindowFocus && imeSessionActive && !hasFocus()) {
            post { requestFocus() }
        }
    }

    private fun sendCharacterToGame(char: Char) {
        val keyDispatch = charToKeyDispatch(char)
        if (keyDispatch != null) {
            typing.execute { press(xServer, char) }

            Timber.v(
                "IMEInputReceiver: Sent char '$char' as keyCode ${keyDispatch.keyCode} (shift=${keyDispatch.requiresShift})",
            )
        } else {
            Timber.w("IMEInputReceiver: Could not map character '$char' to keyCode")
        }
    }

    fun showKeyboard() {
        post {
            imeSessionActive = true
            isFocusable = true
            isFocusableInTouchMode = true
            requestFocus()
            val imm = displayContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
            Timber.d("IMEInputReceiver: Requested to show keyboard")
        }
    }

    fun hideKeyboard() {
        post {
            val imm = displayContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(windowToken, 0)
            clearFocus()
            imeSessionActive = false
            isFocusable = false
            isFocusableInTouchMode = false
            Timber.d("IMEInputReceiver: Requested to hide keyboard")
        }
    }
}
