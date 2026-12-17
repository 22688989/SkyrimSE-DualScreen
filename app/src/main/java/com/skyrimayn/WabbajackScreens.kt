package com.skyrimayn

import android.app.ActivityOptions
import android.content.Intent
import android.net.Uri
import android.view.Display
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

@Composable
private fun Note(text: String, lines: Int = 4) = SkyText(text, 14.sp, Sky.Dim, 0.5.sp, light = true, maxLines = lines, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))

private fun gb(b: Long) = if (b < 1_000_000_000) "${b / 1_000_000} MB" else "%.0f GB".format(b / 1e9)

/**
 * Getting a list from Wabbajack's gallery: the list, then where its downloads go, then progress. Draws nothing but its
 * first row until it's opened. Returns true while it needs the space to itself. [onReady] gets the finished list.
 */
@Composable
internal fun WabbajackGet(onReady: (File) -> Unit): Boolean {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Wabbajack.init(context) }
    val state by Wabbajack.state.collectAsState()
    var browsing by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf<List<Wabbajack.Entry>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Wabbajack.Entry?>(null) }
    var madeFor by remember { mutableStateOf<String?>(null) }
    var checked by remember { mutableStateOf(false) }
    val values by LauncherSettings.values.collectAsState()
    val entry = picked
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val folder = uri?.let(GameFolder::pathFromTreeUri)
        if (folder != null && entry != null) { picked = null; browsing = false; Wabbajack.start(context, entry, File(folder)) }
    }
    LaunchedEffect(browsing) {
        if (browsing && lists == null) { problem = null; runCatching { Wabbajack.gallery() }.onSuccess { lists = it }.onFailure { problem = it.message } }
    }
    LaunchedEffect(entry) { checked = false; madeFor = null; if (entry != null) { madeFor = Wabbajack.madeFor(entry); checked = true } }

    val s = state
    if (s != null) { Progress(s, onReady); return s.phase != Wabbajack.Phase.READY }
    if (!browsing) { EntryRow("GET A LIST", "DOWNLOADS ON THIS DEVICE") { browsing = true }; return false }
    if (entry == null) {
        EntryRow("‹ BACK") { browsing = false }
        val shown = lists?.filter { !it.adult || values[LauncherSettings.adultMods.key] == "Shown" }
        if (shown == null) Note(problem ?: "Getting the list gallery…") else {
            Note("Smallest first: download + installed size. Not every list suits a handheld.")
            shown.forEach { e -> EntryRow(e.title, "${gb(e.downloads)} + ${gb(e.installed)}") { picked = e } }
        }
        return true
    }
    EntryRow("‹ BACK TO THE LISTS") { picked = null }
    SkyText("${entry.title}  ${entry.version}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
    Note("by ${entry.author}. ${entry.description}", 5)
    val wrong = madeFor?.let { !it.startsWith(GameFolder.SUPPORTED_VERSION + ".") && it != GameFolder.SUPPORTED_VERSION } == true
    when {
        !checked -> Note("Checking which Skyrim it's made for…")
        wrong -> Note("Made for Skyrim $madeFor. This app plays ${GameFolder.SUPPORTED_VERSION}, so it can't be used.")
        else -> {
            Note((if (madeFor == null) "It doesn't say which Skyrim it's made for. " else "Made for your Skyrim version. ") +
                "Mods install to internal storage (about ${gb(entry.installed)} or less). Where should the downloads go (up to ${gb(entry.downloads)})? They can be deleted once the list works.", 6)
            Wabbajack.places(context).forEach { p -> EntryRow(p.label, "${gb(p.free)} FREE") { picked = null; browsing = false; Wabbajack.start(context, entry, p.folder) } }
            EntryRow("ANOTHER FOLDER", "CHOOSE") { folderPicker.launch(null) }
            val account by ModManager.account.collectAsState()
            if (account?.premium != true) Note("Without Nexus Premium, Nexus asks you to press SLOW DOWNLOAD for each file: hundreds of times for most lists.")
        }
    }
    return true
}

@Composable
private fun Progress(s: Wabbajack.State, onReady: (File) -> Unit) {
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        SkyText(s.list, 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        SkyText(s.title, 15.sp, Sky.Body, 2.sp, modifier = Modifier.padding(horizontal = 4.dp))
        if (s.detail.isNotEmpty()) Note(s.detail, 6)
        when (s.phase) {
            Wabbajack.Phase.WORKING -> {
                val bar = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(3.dp)
                if (s.progress >= 0f) LinearProgressIndicator(progress = { s.progress }, color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
                else LinearProgressIndicator(color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
                EntryRow("PAUSE", "CARRIES ON WHERE IT STOPPED") { Wabbajack.pause() }
            }
            Wabbajack.Phase.STOPPED -> {
                EntryRow("CARRY ON") { Wabbajack.resume(context) }
                if (!sure) EntryRow("GIVE UP ON THIS LIST") { sure = true }
                else { EntryRow("YES, REMOVE IT", "DOWNLOADS ARE KEPT") { sure = false; Wabbajack.cancel() }; EntryRow("NO") { sure = false } }
            }
            Wabbajack.Phase.BY_HAND -> {
                if (s.byHand.any { it.domain != null }) {
                    Note("Press SLOW DOWNLOAD on the top screen for each file. The next one opens by itself.")
                    EntryRow("OPEN NEXUS", "${s.byHand.count { it.domain != null }} FILES") { if (Wabbajack.askNext()) NexusActivity.open(context) }
                }
                val web = s.byHand.filter { it.domain == null }
                if (web.isNotEmpty()) Note("Download these from their pages with your browser, then choose CHECK AGAIN.")
                web.forEach { h ->
                    EntryRow(h.name, gb(h.size)) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()) }
                            .onFailure { ModManager.postNotice("No browser to open ${h.page}") }
                    }
                }
                EntryRow("CHECK AGAIN") { Wabbajack.resume(context) }
                if (!sure) EntryRow("GIVE UP ON THIS LIST") { sure = true }
                else { EntryRow("YES, REMOVE IT", "DOWNLOADS ARE KEPT") { sure = false; Wabbajack.cancel() }; EntryRow("NO") { sure = false } }
            }
            Wabbajack.Phase.READY -> s.store?.let { store -> EntryRow("PLAY THIS LIST", "CHOOSE A PROFILE") { Wabbajack.done(); onReady(store) } }
        }
    }
}
