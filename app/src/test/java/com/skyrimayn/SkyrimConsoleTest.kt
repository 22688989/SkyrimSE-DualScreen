package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyrimConsoleTest {
    @Test fun cleansWhatIsTyped() {
        assertEquals("player.additem f 100", SkyrimConsole.clean("  player.additem f 100\n"))
        assertEquals("help \"iron sword\" 4", SkyrimConsole.clean("help \"iron sword\" 4"))
        assertEquals("tgm", SkyrimConsole.clean("`t\u00e9gm~"))
        assertEquals(200, SkyrimConsole.clean("a".repeat(500)).length)
    }
    @Test fun knowsWhichCommandsLoadAnotherPlace() {
        assertTrue(SkyrimConsole.leaves("COC qasmoke")); assertTrue(SkyrimConsole.leaves("cow tamriel 1 1"))
        assertFalse(SkyrimConsole.leaves("tcl")); assertFalse(SkyrimConsole.leaves("player.additem f 1"))
    }
    @Test fun itsButtonsCanBeTyped() {
        val all = SkyrimConsole.groups.flatMap { it.second }
        all.forEach { assertEquals(it.text, SkyrimConsole.clean(it.text)) }
        assertEquals(all.size, all.map { it.text }.toSet().size)
    }
}
