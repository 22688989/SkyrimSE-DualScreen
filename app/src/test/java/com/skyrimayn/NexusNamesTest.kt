package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusNamesTest {
    private val id = "7d/ee/b7/7deeb793-fe96-4123-8fe9-97a8cc9460d2"

    @Test fun storageIdsGetARealName() {
        assertEquals("Skyrim Script Extender (SKSE64) 2.3.1-30379-2-3-1-1790000000.archive", NexusNames.archive(id, "Skyrim Script Extender (SKSE64) 2.3.1", 30379, "2.3.1", 1790000000))
        assertEquals("A_B 5 2-12-0.7z", NexusNames.archive("$id.7z", "A/B-5-2", 12, "beta", 0))
        assertTrue(NexusNames.isStored(id)); assertTrue(NexusNames.isStored(id.replace('/', '_')))
    }
    @Test fun realNamesStay() {
        for (n in listOf("SkyUI_5_2_SE-12604-5-2SE-1573000000.7z", "Unofficial Skyrim Special Edition Patch 266 4.3.9c 2026-09-05T22-22Z lNkz9LChN.7z", "skse64_2_03_01.7z")) {
            assertEquals(n, NexusNames.archive(n, "x", 1, "1", 1573000000)); assertFalse(NexusNames.isStored(n))
        }
    }
    @Test fun knowsTheScriptExtenderByItsFiles() {
        assertEquals("2.3.1", NexusNames.skseVersion(listOf("<root>/skse64_loader.exe", "<root>/skse64_1_7_104.dll", "Scripts/Form.pex")))
        assertEquals("", NexusNames.skseVersion(listOf("<root>/SKSE64_loader.exe", "<root>/skse64_1_6_1170.dll")))
        assertNull(NexusNames.skseVersion(listOf("SKSE/Plugins/a.dll")))
    }
    @Test fun theModManagerReadsThemBack() {
        assertEquals(Triple("Skyrim Script Extender (SKSE64) 2.3.1", "2.3.1", 30379),
            ModManager.parseNexusName(NexusNames.archive(id, "Skyrim Script Extender (SKSE64) 2.3.1", 30379, "2.3.1", 1790000000)))
        assertEquals(0, ModManager.parseNexusName(id.replace('/', '_')).third)
        assertEquals(Triple("SkyUI 5 2 SE", "5.2SE", 12604), ModManager.parseNexusName("SkyUI_5_2_SE-12604-5-2SE-1573000000.7z"))
    }
}
