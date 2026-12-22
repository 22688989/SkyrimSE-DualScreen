package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An imported load order sticks while its mods arrive, and .esl files sort with the masters (GitHub #16). */
class LoadOrderTest {
    private fun on(vararg names: String) = names.map { it to true }

    @Test fun importedOrderComesFirst_restFollows() {
        val imported = listOf("B.esp" to true, "A.esp" to false)
        val saved = on("a.esp", "C.esp")
        assertEquals(listOf("B.esp" to true, "A.esp" to false, "C.esp" to true), LoadOrder.merge(imported, saved))
    }

    @Test fun pluginsStillDownloading_keepTheirPlace() {
        // The list says A, B, C, D; only A and D are installed so far.
        val saved = on("A.esp", "B.esp", "C.esp", "D.esp")
        val current = on("A.esp", "D.esp")
        val installed = setOf("skyrim.esm", "a.esp", "d.esp")
        assertEquals(on("A.esp", "B.esp", "C.esp", "D.esp"), LoadOrder.keepAbsent(current, saved, installed))
    }

    @Test fun absentAtTheStart_staysAtTheStart() {
        val saved = on("X.esp", "A.esp")
        assertEquals(on("X.esp", "A.esp"), LoadOrder.keepAbsent(on("A.esp"), saved, setOf("a.esp")))
    }

    @Test fun reorderedPlugins_takeTheirAbsentNeighboursAlong() {
        val saved = on("A.esp", "B.esp", "Missing.esp", "C.esp")
        // The player moved B to the end: Missing.esp follows B, its last installed neighbour.
        val current = on("A.esp", "C.esp", "B.esp")
        assertEquals(on("A.esp", "C.esp", "B.esp", "Missing.esp"),
            LoadOrder.keepAbsent(current, saved, setOf("a.esp", "b.esp", "c.esp")))
    }

    @Test fun eslIsAlwaysAMaster() {
        assertTrue(LoadOrder.isMasterFile("ccQDRSSE001-SurvivalMode.ESL"))
        assertTrue(LoadOrder.isMasterFile("Unofficial Skyrim Special Edition Patch.esp".replace(".esp", ".esm")))
        assertFalse(LoadOrder.isMasterFile("SkyUI_SE.esp"))
    }
}
