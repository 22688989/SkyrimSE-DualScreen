package app.gamenative.ui.screen.xserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The DXSETUP.exe search finds the redistributable without walking a modded game's Data folder. */
class XAudioDxSetupSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun findsItInASubfolder() {
        val game = tmp.newFolder("game")
        val dx = File(game, "Redist/DirectX/DXSETUP.exe").apply { parentFile!!.mkdirs(); writeText("") }
        assertEquals(dx, XAudioUtils.findDxSetup(game))
    }

    @Test fun skipsTheDataFolder() {
        val game = tmp.newFolder("game")
        File(game, "Data/textures/DXSETUP.exe").apply { parentFile!!.mkdirs(); writeText("") }
        assertNull(XAudioUtils.findDxSetup(game))
    }

    @Test fun stopsAtFiveFolders() {
        val game = tmp.newFolder("game")
        File(game, "a/b/c/d/e/DXSETUP.exe").apply { parentFile!!.mkdirs(); writeText("") }
        assertNull(XAudioUtils.findDxSetup(game))
        val shallow = File(game, "a/b/c/d/DXSETUP.exe").apply { writeText("") }
        assertEquals(shallow, XAudioUtils.findDxSetup(game))
    }
}
