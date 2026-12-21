package com.skyrimayn

/**
 * The rules behind the bottom screen's keyboard and mouse ([KeysAndMousePanel]), kept apart from the screen so
 * they can be tested without Android.
 */

/** Shift, Ctrl and Alt: one tap holds it for the next key, a second tap keeps it down, a third lets go. */
internal class StickyKeys<K> {
    enum class State { OFF, NEXT, LOCKED }

    private val states = LinkedHashMap<K, State>()

    fun state(key: K): State = states[key] ?: State.OFF

    /** A tap on a modifier. True if it is down afterwards, false if it was let go. */
    fun tap(key: K): Boolean {
        val next = when (state(key)) { State.OFF -> State.NEXT; State.NEXT -> State.LOCKED; State.LOCKED -> State.OFF }
        if (next == State.OFF) states.remove(key) else states[key] = next
        return next != State.OFF
    }

    /** After an ordinary key: the modifiers that were held for that key only, now let go. */
    fun afterKey(): List<K> {
        val done: List<K> = states.filterValues { it == State.NEXT }.keys.toList()
        done.forEach { states.remove(it) }
        return done
    }

    /** Lets go of every modifier, for closing the panel. Returns those that were down. */
    fun clear(): List<K> {
        val down: List<K> = states.keys.toList()
        states.clear()
        return down
    }
}

/** Finger movement on the touchpad into whole pointer steps, keeping the fractions so slow movement still moves. */
internal class PadMotion(private val speed: Float) {
    private var restX = 0f
    private var restY = 0f

    fun move(dx: Float, dy: Float): Pair<Int, Int> {
        restX += dx * speed
        restY += dy * speed
        val x = restX.toInt()
        val y = restY.toInt()
        restX -= x
        restY -= y
        return Pair(x, y)
    }

    fun reset() { restX = 0f; restY = 0f }
}

/** The scroll strip: one wheel step for every [step] pixels dragged. Positive is down. */
internal class PadScroll(private val step: Float) {
    private var rest = 0f

    fun drag(dy: Float): Int {
        rest += dy
        val steps = (rest / step).toInt()
        rest -= steps * step
        return steps
    }

    fun reset() { rest = 0f }
}

/** A touch on the touchpad counts as a click if the finger barely moved and was lifted quickly. */
internal fun isPadTap(moved: Float, heldMs: Long, slop: Float): Boolean = moved <= slop && heldMs <= 250
