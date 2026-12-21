package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysPadTest {
    @Test fun modifierHeldForOneKey() {
        val keys = StickyKeys<String>()
        assertTrue(keys.tap("SHIFT"))
        assertEquals(StickyKeys.State.NEXT, keys.state("SHIFT"))
        assertEquals(listOf("SHIFT"), keys.afterKey())
        assertEquals(StickyKeys.State.OFF, keys.state("SHIFT"))
        assertEquals(emptyList<String>(), keys.afterKey())
    }

    @Test fun secondTapKeepsItDown() {
        val keys = StickyKeys<String>()
        keys.tap("CTRL")
        assertTrue(keys.tap("CTRL"))
        assertEquals(emptyList<String>(), keys.afterKey())
        assertEquals(StickyKeys.State.LOCKED, keys.state("CTRL"))
        assertFalse(keys.tap("CTRL"))
        assertEquals(StickyKeys.State.OFF, keys.state("CTRL"))
    }

    @Test fun onlyOneKeyModifiersAreLetGo() {
        val keys = StickyKeys<String>()
        keys.tap("CTRL"); keys.tap("CTRL")
        keys.tap("SHIFT")
        assertEquals(listOf("SHIFT"), keys.afterKey())
        assertEquals(StickyKeys.State.LOCKED, keys.state("CTRL"))
        assertEquals(listOf("CTRL"), keys.clear())
        assertEquals(StickyKeys.State.OFF, keys.state("CTRL"))
    }

    @Test fun slowMovementAddsUp() {
        val motion = PadMotion(1f)
        assertEquals(Pair(0, 0), motion.move(0.4f, -0.4f))
        assertEquals(Pair(0, 0), motion.move(0.4f, -0.4f))
        assertEquals(Pair(1, -1), motion.move(0.4f, -0.4f))
        assertEquals(Pair(15, 0), PadMotion(1.5f).move(10f, 0f))
    }

    @Test fun scrollSteps() {
        val scroll = PadScroll(40f)
        assertEquals(0, scroll.drag(30f))
        assertEquals(1, scroll.drag(30f))
        assertEquals(-2, scroll.drag(-100f))
    }

    @Test fun tapOrDrag() {
        assertTrue(isPadTap(3f, 120, 10f))
        assertFalse(isPadTap(30f, 120, 10f))
        assertFalse(isPadTap(3f, 600, 10f))
    }
}
