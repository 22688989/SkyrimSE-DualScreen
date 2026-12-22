package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GameLanguageTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A minimal v105 BSA with folder names and file names, one folder ("strings") holding [names]. */
    private fun bsa(dir: File, names: List<String>, version: Int = 105): File {
        val folder = "strings"
        val nameBlock = names.joinToString("") { "$it\u0000" }.toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream()
        fun le(n: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array())
        out.write("BSA\u0000".toByteArray()); le(version); le(36); le(3) // dir + file names
        le(1); le(names.size); le(folder.length + 1); le(nameBlock.size); le(0)
        out.write(ByteArray(if (version >= 105) 24 else 16))            // folder record
        out.write(folder.length + 1); out.write(folder.toByteArray()); out.write(0)
        out.write(ByteArray(16 * names.size))                             // file records
        out.write(nameBlock)
        out.write(ByteArray(64))                                          // file data
        return File(dir, "Data/Skyrim - Interface.bsa").apply { parentFile!!.mkdirs(); writeBytes(out.toByteArray()) }
    }

    @Test fun readsFileNamesFromSpecialEditionAndLegendaryArchives() {
        val names = listOf("skyrim_spanish.strings", "skyrim_spanish.dlstrings")
        assertEquals(names, GameLanguage.bsaFileNames(bsa(tmp.newFolder(), names)))
        assertEquals(names, GameLanguage.bsaFileNames(bsa(tmp.newFolder(), names, version = 104)))
    }

    @Test fun spanishCopyIsSpanish() {
        val game = tmp.newFolder()
        bsa(game, listOf("skyrim_spanish.strings", "dawnguard_spanish.strings", "translate_spanish.txt"))
        assertEquals("spanish", GameLanguage.detect(game))
    }

    @Test fun englishPlusOneOtherPicksTheOther() {
        val game = tmp.newFolder()
        bsa(game, listOf("skyrim_english.strings", "skyrim_german.strings"))
        assertEquals("german", GameLanguage.detect(game))
    }

    @Test fun looseStringsCount() {
        val game = tmp.newFolder()
        File(game, "Data/Strings").mkdirs()
        File(game, "Data/Strings/Skyrim_French.STRINGS").writeText("")
        assertEquals("french", GameLanguage.detect(game))
    }

    @Test fun englishOnlyIsEnglish() {
        val game = tmp.newFolder()
        bsa(game, listOf("skyrim_english.strings"))
        assertEquals("english", GameLanguage.detect(game))
    }

    @Test fun severalLanguagesFallBackToTheDefaultIni() {
        val game = tmp.newFolder()
        bsa(game, listOf("skyrim_english.strings", "skyrim_spanish.strings", "skyrim_italian.strings"))
        assertNull(GameLanguage.detect(game))
        File(game, "Skyrim_Default.ini").writeText("[General]\nsLanguage=ITALIAN\n")
        assertEquals("italian", GameLanguage.detect(game))
    }

    @Test fun nothingToGoOn() {
        assertNull(GameLanguage.detect(tmp.newFolder()))
        val game = tmp.newFolder()
        File(game, "Data").mkdirs()
        File(game, "Data/Skyrim - Interface.bsa").writeBytes(ByteArray(10))
        assertNull(GameLanguage.detect(game))
    }

    @Test fun chineseUsesSteamsName() = assertEquals("schinese", GameLanguage.steamName("chinese"))
}
