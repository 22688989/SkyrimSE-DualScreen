package com.skyrimayn

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * An imported mod list's load order and active plugins reach plugins.txt (Plus-Cloud's LoadOrder.applyImported),
 * later changes are the player's, and a Wabbajack list in use keeps its author's order in its own file.
 * The cases follow catmona's tests for the same behavior.
 */
@RunWith(RobolectricTestRunner::class)
class LoadOrderImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var ctx: Context
    private lateinit var game: File

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        File(ctx.filesDir, "skyrimayn").deleteRecursively()
        File(ctx.filesDir, "mo2link").deleteRecursively()
        game = tmp.newFolder("game")
        File(game, "Data").mkdirs()
    }

    /** A plugin file with just a TES4 header. */
    private fun plugin(name: String) {
        val head = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        head.put("TES4".toByteArray()).putInt(0).putInt(0)
        File(game, "Data/$name").writeBytes(head.array())
    }

    /** What a mod's deploy does: its plugins appear, then the load order is loaded, sorted and saved. */
    private suspend fun deploy(vararg names: String) {
        names.forEach(::plugin)
        LoadOrder.load(ctx, game.path)
        LoadOrder.autoSort(game.path)
        LoadOrder.save(ctx)
    }

    private fun lines(f: File) = f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
    private fun ours() = lines(File(ctx.filesDir, "skyrimayn/plugins.txt"))
    private fun order() = LoadOrder.plugins.value.filter { !it.locked }.map { it.name to it.active }

    @Test fun importedOrderAndActiveFlagsReachPlugins() = runBlocking {
        deploy("Skyrim.esm", "Update.esm", "Alpha.esp", "Beta.esp", "Gamma.esp", "Zulu.esp")
        assertEquals(listOf("*Alpha.esp", "*Beta.esp", "*Gamma.esp", "*Zulu.esp"), ours())

        LoadOrder.applyImported(ctx, listOf("Zulu.esp" to true, "Gamma.esp" to false, "Alpha.esp" to true, "Beta.esp" to true), game.path)

        assertEquals(listOf("*Zulu.esp", "Gamma.esp", "*Alpha.esp", "*Beta.esp"), ours())
        // And it stays that way on the next load (the Mods screen, or Play).
        LoadOrder.load(ctx, game.path)
        assertEquals(listOf("Zulu.esp" to true, "Gamma.esp" to false, "Alpha.esp" to true, "Beta.esp" to true), order())
    }

    /** Plugins the list doesn't name follow the ones it does, in their old order. */
    @Test fun pluginsTheListDoesntNameFollowIt() = runBlocking {
        deploy("Skyrim.esm", "A.esp", "B.esp", "C.esp", "D.esp")
        LoadOrder.applyImported(ctx, listOf("D.esp" to true, "B.esp" to false), game.path)
        assertEquals(listOf("*D.esp", "B.esp", "*A.esp", "*C.esp"), ours())
    }

    /** A Nexus list's missing mods download after its order is applied, and take their place from it. */
    @Test fun pluginsStillToArriveTakeTheirPlaceFromTheList() = runBlocking {
        deploy("Skyrim.esm", "Alpha.esp", "Delta.esp")
        LoadOrder.applyImported(ctx, listOf("Delta.esp" to true, "Beta.esp" to false, "Alpha.esp" to true, "Gamma.esp" to true), game.path)
        assertEquals(listOf("*Delta.esp", "Beta.esp", "*Alpha.esp", "*Gamma.esp"), ours())
        assertEquals(listOf("Delta.esp" to true, "Alpha.esp" to true), order())

        deploy("Beta.esp")
        assertEquals(listOf("Delta.esp" to true, "Beta.esp" to false, "Alpha.esp" to true), order())
        deploy("Gamma.esp", "Extra.esp")
        assertEquals(listOf("*Delta.esp", "Beta.esp", "*Alpha.esp", "*Gamma.esp", "*Extra.esp"), ours())
    }

    /** An MO2 list names plugins that may arrive later (Creation Club files): they keep their place at the top. */
    @Test fun aPluginTheListPutsFirstStaysFirstWhenItArrives() = runBlocking {
        deploy("Skyrim.esm", "Alpha.esp", "Beta.esp")
        LoadOrder.applyImported(ctx, listOf("ccBGSSSE001-Fish.esm" to true, "Beta.esp" to true, "Alpha.esp" to false), game.path)
        assertEquals(listOf("*ccBGSSSE001-Fish.esm", "*Beta.esp", "Alpha.esp"), ours())

        deploy("ccBGSSSE001-Fish.esm")
        assertEquals(listOf("*ccBGSSSE001-Fish.esm", "*Beta.esp", "Alpha.esp"), ours())
    }

    /** Masters keep the list's order among themselves; auto sort only keeps them ahead of plugins. */
    @Test fun mastersKeepTheListsOrder() = runBlocking {
        deploy("Skyrim.esm", "Alpha.esm", "Beta.esm", "Zulu.esp")
        LoadOrder.applyImported(ctx, listOf("Beta.esm" to true, "Zulu.esp" to true, "Alpha.esm" to true), game.path)
        assertEquals(listOf("*Beta.esm", "*Alpha.esm", "*Zulu.esp"), ours())
    }

    @Test fun thePlayersChangesStandWhileTheListWaitsForMods() = runBlocking {
        deploy("Skyrim.esm", "Alpha.esp", "Beta.esp")
        LoadOrder.applyImported(ctx, listOf("Alpha.esp" to true, "Beta.esp" to true, "Later.esp" to true), game.path)
        LoadOrder.move("Beta.esp", -1)
        LoadOrder.toggle("Alpha.esp")
        LoadOrder.save(ctx)

        LoadOrder.load(ctx, game.path)
        assertEquals(listOf("Beta.esp" to true, "Alpha.esp" to false), order())
        // Later.esp keeps its place after Beta.esp, the plugin the list had before it.
        assertEquals(listOf("*Beta.esp", "*Later.esp", "Alpha.esp"), ours())
    }

    /** ModJack: a Wabbajack list in use has its own plugins.txt, its author's order isn't sorted, and plugins it doesn't name stay off. */
    @Test fun aWabbajackListKeepsItsOwnOrder() = runBlocking {
        deploy("Skyrim.esm", "Mine.esp")
        val setup = LinkedList.Setup(tmp.newFolder("A List"), "Default")
        LinkedList.activate(ctx.filesDir, setup)
        val listFile = LinkedList.pluginsFile(ctx.filesDir, setup).apply { parentFile?.mkdirs() }
        listFile.writeText("*Zulu.esp\r\n*Master.esm\r\nAlpha.esp\r\n")
        listOf("Zulu.esp", "Master.esm", "Alpha.esp", "New.esp").forEach(::plugin)

        LoadOrder.load(ctx, game.path)
        LoadOrder.autoSort(game.path)
        LoadOrder.save(ctx)

        assertEquals(listOf("Zulu.esp" to true, "Master.esm" to true, "Alpha.esp" to false, "Mine.esp" to false, "New.esp" to false), order())
        assertEquals(listOf("*Zulu.esp", "*Master.esm", "Alpha.esp", "Mine.esp", "New.esp"), lines(listFile))
        // The app's own order is left as it was.
        assertEquals(listOf("*Mine.esp"), ours())

        LinkedList.deactivate(ctx.filesDir)
        LoadOrder.load(ctx, game.path)
        assertEquals("Mine.esp" to true, order().first { it.first == "Mine.esp" })
    }
}
