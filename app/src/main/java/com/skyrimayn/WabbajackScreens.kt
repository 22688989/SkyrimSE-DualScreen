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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun Note(text: String, lines: Int = 4) = SkyText(text, 14.sp, Sky.Dim, 0.5.sp, light = true, maxLines = lines, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))

internal fun gb(b: Long) = if (b < 1_000_000_000) "${b / 1_000_000} MB" else "%.0f GB".format(b / 1e9)

/** Opened by a wabbajack:// link: remembers the list, then shows the launcher. */
class WabbajackLinkActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.toString()?.let { ModManager.postNotice(Wabbajack.open(it)) }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

internal fun browse(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()) }
        .onFailure { ModManager.postNotice("No browser to open $url") }
}

@Composable
private fun Links(readme: String, website: String, discord: String) {
    val context = LocalContext.current
    if (readme.isNotEmpty()) EntryRow("READ ITS GUIDE", "IN THE BROWSER") { browse(context, readme) }
    if (website.isNotEmpty()) EntryRow("WEBSITE") { browse(context, website) }
    if (discord.isNotEmpty()) EntryRow("HELP AND COMMUNITY") { browse(context, discord) }
}

internal fun <T> next(all: List<T>, now: T): T = all[(all.indexOf(now) + 1) % all.size]

/**
 * Getting a list from Wabbajack's gallery or a .wabbajack file: the list, then where its downloads go, then progress.
 * Draws nothing but its first rows until it's opened. Returns true while it needs the space to itself. [onReady] gets
 * the finished list.
 */
@Composable
internal fun WabbajackGet(onReady: (File) -> Unit): Boolean {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Wabbajack.init(context) }
    val state by Wabbajack.state.collectAsState()
    val asked by Wabbajack.asked.collectAsState()
    var browsing by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<File>?>(null) }
    var lists by remember { mutableStateOf<List<WjEntry>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<WjEntry?>(null) }
    var report by remember { mutableStateOf<Wabbajack.Report?>(null) }
    var checked by remember { mutableStateOf(false) }
    var contents by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var modSearch by remember { mutableStateOf("") }
    var withMod by remember { mutableStateOf<Set<String>?>(null) }
    var tag by remember { mutableStateOf<String?>(null) }
    var featured by remember { mutableStateOf(false) }
    var fits by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(WjGallery.Sort.SMALLEST) }
    var typing by remember { mutableStateOf<String?>(null) }
    val values by LauncherSettings.values.collectAsState()
    var rest by remember { mutableStateOf(false) }
    val entry = picked
    fun begin(e: WjEntry, folder: File) { picked = null; browsing = false; files = null; Wabbajack.start(context, e, folder, mapOf("off" to if (rest) "too" else "")) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val folder = uri?.let(GameFolder::pathFromTreeUri)
        if (folder != null && entry != null) begin(entry, File(folder))
    }
    LaunchedEffect(browsing) {
        if (browsing && lists == null) { problem = null; runCatching { Wabbajack.gallery() }.onSuccess { lists = it; Wabbajack.findUpdates(it) }.onFailure { problem = it.message } }
    }
    LaunchedEffect(asked) { if (asked != null) browsing = true }
    val askedCollection by Wabbajack.askedCollection.collectAsState()
    var collections by remember { mutableStateOf(false) }
    LaunchedEffect(askedCollection) { if (askedCollection != null) collections = true }
    LaunchedEffect(asked, lists) {
        val want = asked; val all = lists
        if (want == null || all == null) return@LaunchedEffect
        picked = all.firstOrNull { it.id.equals(want, true) || it.id.substringAfter('/').equals(want, true) || it.url.equals(want, true) }
        if (picked == null) problem = if (want.startsWith("http")) "That list isn't in the gallery. Download its file with the browser, then choose FROM A FILE." else "That list isn't in the gallery for this game."
        Wabbajack.shown()
    }
    LaunchedEffect(entry) { contents = false; if (entry != null && entry.id.isNotEmpty()) { checked = false; report = null; report = Wabbajack.report(entry); checked = true } }

    val s = state
    if (s != null) { Progress(s, onReady); return s.phase != Wabbajack.Phase.READY }
    if (collections) { CollectionGet { collections = false }; return true }
    if (entry != null) {
        EntryRow(if (contents) "‹ BACK TO THE LIST" else "‹ BACK TO THE LISTS") { if (contents) contents = false else picked = null }
        SkyText("${entry.title}  ${entry.version}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        val r = report
        if (contents && r != null) {
            r.contents.take(MOST).forEach { SkyText(it, 13.sp, Sky.Dim, 0.5.sp, light = true, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) }
            if (r.contents.size > MOST) Note("And ${r.contents.size - MOST} more.")
            return true
        }
        if (entry.image.isNotEmpty()) CoilImage(imageModel = { entry.image }, imageOptions = ImageOptions(contentScale = ContentScale.Fit), modifier = Modifier.fillMaxWidth().height(130.dp).padding(vertical = 6.dp))
        Note("by ${entry.author}. ${entry.description}", 6)
        if (entry.tags.isNotEmpty()) Note(entry.tags.joinToString("  ·  "), 2)
        val madeFor = r?.madeFor
        val wrong = madeFor != null && !madeFor.startsWith(GameFolder.SUPPORTED_VERSION + ".") && madeFor != GameFolder.SUPPORTED_VERSION
        when {
            !checked -> Note("Checking which Skyrim it's made for…")
            wrong -> Note("Made for Skyrim $madeFor. This app plays ${GameFolder.SUPPORTED_VERSION}, so it can't be used.")
            else -> {
                if (r != null && r.failed.isNotEmpty()) Note("Wabbajack says ${r.failed.size} of its files can't be downloaded at the moment (${r.failed.take(2).joinToString()}). You may have to find those yourself, or wait for the list's next version.", 5)
                Note((if (madeFor == null) "It doesn't say which Skyrim it's made for. " else "Made for your Skyrim version. ") +
                    "Mods install to internal storage (about ${gb(entry.installed)} or less). Where should the downloads go (up to ${gb(entry.downloads)})? They can be deleted once the list works.", 6)
                EntryRow("MODS THE LIST HAS OFF", if (rest) "INSTALL TOO" else "LEAVE OUT") { rest = !rest }
                Wabbajack.places(context).forEach { p -> EntryRow(p.label, "${gb(p.free)} FREE") { begin(entry, p.folder) } }
                EntryRow("ANOTHER FOLDER", "CHOOSE") { folderPicker.launch(null) }
                for (c in listOf(LauncherSettings.listDownloads, LauncherSettings.listSpeed)) (values[c.key] ?: c.default).let { v -> EntryRow(c.label.uppercase(), v) { LauncherSettings.set(c, next(c.options, v)) } }
                val account by ModManager.account.collectAsState()
                if (account?.premium != true) Note("Without Nexus Premium, Nexus asks you to press SLOW DOWNLOAD for each file: hundreds of times for most lists.")
            }
        }
        if (r != null && r.contents.isNotEmpty()) EntryRow("WHAT'S IN IT", "${r.contents.size} FILES") { contents = true }
        Links(entry.readme, entry.website, entry.discord)
        return true
    }
    val found = files
    if (found != null) {
        EntryRow("‹ BACK") { files = null; problem = null }
        Note(problem ?: if (found.isEmpty()) "Put the .wabbajack file in your Download folder, or in \"Wabbajack downloads\" on either storage." else "Choose a .wabbajack file:")
        found.forEach { f -> EntryRow(f.name, gb(f.length())) {
            problem = "Reading ${f.name}…"
            scope.launch { runCatching { Wabbajack.read(f) }.onSuccess { (e, about) -> problem = null; report = about; checked = true; picked = e }.onFailure { problem = "${f.name}: ${it.message}" } }
        } }
        return true
    }
    if (!browsing) {
        EntryRow("GET A WABBAJACK LIST", "DOWNLOADS ON THIS DEVICE") { browsing = true }
        EntryRow("GET A NEXUS COLLECTION", "DOWNLOADS ON THIS DEVICE") { collections = true }
        EntryRow("FROM A FILE", ".WABBAJACK") { problem = null; files = Wabbajack.filesHere(context) }
        return false
    }
    EntryRow("‹ BACK") { browsing = false; typing = null }
    val all = lists
    if (all == null) { Note(problem ?: "Getting the list gallery…"); return true }
    problem?.let { Note(it) }
    fun lookForMod() { withMod = null; if (modSearch.isNotBlank()) { problem = "Looking through every list's mods…"; scope.launch { runCatching { Wabbajack.listsWith(modSearch) }.onSuccess { withMod = it; problem = null }.onFailure { problem = it.message } } } }
    // Typed on the bottom screen when there is one; otherwise in a box right here.
    fun type(label: String, now: String, change: (String) -> Unit, done: () -> Unit) { if (!BottomScreenHost.editText(label = label, initial = now, onChange = change, onDone = done)) typing = label }
    EntryRow("SEARCH", search.ifEmpty { "NAME, AUTHOR, TAG" }) { type("Search lists", search, { search = it }, {}) }
    if (typing == "Search lists") SkyrimField(search, { search = it }, "Search lists")
    EntryRow("HAS THE MOD", modSearch.ifEmpty { "ANY" }) { type("Name of a mod", modSearch, { modSearch = it }, ::lookForMod) }
    if (typing == "Name of a mod") { SkyrimField(modSearch, { modSearch = it }, "Name of a mod"); EntryRow("LOOK FOR IT") { typing = null; lookForMod() } }
    EntryRow("TAG", tag?.uppercase() ?: "ANY") { tag = next(listOf(null) + WjGallery.tags(all), tag) }
    EntryRow("SHOW", if (featured) "FEATURED BY WABBAJACK" else "ALL") { featured = !featured }
    EntryRow("SIZE", if (fits) "FITS ON THIS DEVICE" else "ANY") { fits = !fits }
    EntryRow("ORDER", sort.label) { sort = next(WjGallery.Sort.entries.toList(), sort) }
    val shown = WjGallery.choose(all, search, tag, featured, if (fits) context.filesDir.usableSpace else null, values[LauncherSettings.adultMods.key] == "Shown", sort, withMod)
    Note("${shown.size} lists: download + installed size. Not every list suits a handheld.")
    shown.forEach { e -> EntryRow(e.title, "${gb(e.downloads)} + ${gb(e.installed)}") { problem = null; picked = e } }
    return true
}
private const val MOST = 400

/** Everything about one installed list. [onPlay] chooses a profile. */
@Composable
internal fun WabbajackList(store: File, inUse: String?, onPlay: () -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val about = remember(store) { Wabbajack.about(store) }
    val updates by Wabbajack.updates.collectAsState()
    var looking by remember { mutableStateOf<String?>(null) }
    var crashes by remember { mutableStateOf<List<File>?>(null) }
    var crash by remember { mutableStateOf<File?>(null) }
    val notes = remember(store) { Wabbajack.notes(store) }
    var reading by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<NexusApi.CollectionRevision?>(null) }
    var switching by remember { mutableStateOf(false) }
    if (switching && inUse != null) {
        val setup = LinkedList.Setup(store, inUse)
        val all = remember(store, inUse) { runCatching { LinkedList.mods(setup) }.getOrDefault(emptyList()) }
        var changed by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
        EntryRow("‹ BACK WITHOUT CHANGES") { switching = false }
        EntryRow("USE THESE", "${changed.size} CHANGED") { switching = false; if (changed.isNotEmpty()) runCatching { LinkedList.setMods(setup, changed) }.onSuccess { ModManager.linkList(setup) }.onFailure { ModManager.postNotice(it.message ?: "Couldn't change it") } }
        if (about != null && about.collection == null && !about.everything) EntryRow("ADD THE MODS THE LIST HAS OFF", "MAY DOWNLOAD MORE") { switching = false; Wabbajack.addTheRest(context, store) }
        Note("The one that wins a conflict is first. Switch a mod on only if the list's guide says so. An update puts back the list's own choices.")
        all.forEach { (n, was) -> val on = changed[n] ?: was; EntryRow(n, if (on) "ON" else "OFF") { changed = if (!on == was) changed - n else changed + (n to !on) } }
        return
    }
    val change = changing
    if (reading) { EntryRow("‹ BACK") { reading = false }; notes.forEach { Note(it, 20) }; return }
    if (change != null && about != null) {
        OptionalMods(change, about.optional, onBack = { changing = null }) { on -> changing = null; Wabbajack.startCollection(context, change.copy(about = change.about.copy(name = about.title)), about.folder, on) }
        return
    }
    val open = crash
    if (open != null) {
        EntryRow("‹ BACK") { crash = null }
        EntryRow("SAVE TO DOWNLOAD") {
            runCatching { open.copyTo(File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), open.name), overwrite = true) }
                .onSuccess { ModManager.postNotice("Saved to Download") }.onFailure { ModManager.postNotice("Couldn't save it: ${it.message}") }
        }
        remember(open) { runCatching { open.useLines { it.take(120).toList() } }.getOrDefault(emptyList()) }.forEach { SkyText(it, 11.sp, Sky.Dim, 0.sp, light = true, maxLines = 3) }
        return
    }
    val logs = crashes
    if (logs != null) {
        EntryRow("‹ BACK") { crashes = null }
        Note(if (logs.isEmpty()) "No crash logs. They're written by mods such as Crash Logger, which most lists have." else "Newest first:")
        logs.forEach { f -> EntryRow(f.name, android.text.format.DateUtils.getRelativeTimeSpanString(f.lastModified()).toString()) { crash = f } }
        return
    }
    EntryRow("‹ BACK", onTap = onBack)
    SkyText("${store.name}  ${about?.version.orEmpty()}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
    EntryRow(if (inUse != null) "CHANGE PROFILE" else "PLAY THIS LIST", inUse ?: "CHOOSE A PROFILE", onPlay)
    if (inUse != null) EntryRow("SWITCH MODS ON OR OFF") { switching = true }
    if (inUse != null) EntryRow("PUT THE LOAD ORDER BACK", "AS THE LIST CAME") { ModManager.linkList(LinkedList.Setup(store, inUse)) }
    if (about != null) {
        val new = updates[store.name]
        if (new != null) EntryRow("UPDATE TO ${new.version}", "ONLY WHAT CHANGED") { Wabbajack.update(context, store, new) }
        else EntryRow("LOOK FOR AN UPDATE", looking) {
            looking = "LOOKING…"
            scope.launch { runCatching { Wabbajack.lookForUpdate(store) }.onSuccess { looking = if (store.name in Wabbajack.updates.value) null else "IT'S THE NEWEST" }.onFailure { looking = "NO CONNECTION" } }
        }
        if (new != null) Note("Check in its guide whether your saves still work with the new version.")
        about.collection?.let { slug -> EntryRow("CHOOSE OPTIONAL MODS", "${about.optional.size} IN USE") {
            scope.launch { runCatching { Wabbajack.collection(slug, about.version.toIntOrNull() ?: 0) }.onSuccess { changing = it }.onFailure { ModManager.postNotice(it.message ?: "Nexus can't be reached") } }
        } }
        EntryRow("CHECK ITS FILES", "TAKES A FEW MINUTES") { Wabbajack.check(context, store) }
    }
    if (notes.isNotEmpty()) EntryRow("NOTES", "FROM ITS AUTHOR AND THE INSTALL") { reading = true }
    EntryRow("CRASH LOGS") { crashes = Wabbajack.crashLogs(context) }
    about?.let { Links(it.readme, it.website, it.discord) }
    EntryRow("DELETE THIS LIST", onTap = onDelete)
}

@Composable
private fun Progress(s: Wabbajack.State, onReady: (File) -> Unit) {
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        SkyText(s.list, 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        SkyText(s.title, 15.sp, Sky.Body, 2.sp, modifier = Modifier.padding(horizontal = 4.dp))
        if (s.detail.isNotEmpty()) Note(s.detail, 8)
        s.lines.take(30).forEach { SkyText(it, 12.sp, Sky.Dim, 0.sp, light = true, maxLines = 2, modifier = Modifier.padding(horizontal = 4.dp)) }
        if (s.lines.size > 30) Note("And ${s.lines.size - 30} more.")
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
                if (web.isNotEmpty()) Note("Download these from their pages with your browser. Each one is picked up from your Download folder by itself.")
                web.forEach { h ->
                    EntryRow(h.name, if (h.page.isEmpty()) null else gb(h.size)) { if (h.page.isNotEmpty()) browse(context, h.page) }
                    if (h.note.isNotEmpty()) Note(h.note, 6)
                }
                if (s.canSkip) EntryRow("GO ON WITHOUT THESE", "MODS THAT NEED THEM MAY NOT WORK") { Wabbajack.skipWaiting(context) }
                EntryRow("CHECK AGAIN") { Wabbajack.resume(context) }
                if (!sure) EntryRow("GIVE UP ON THIS LIST") { sure = true }
                else { EntryRow("YES, REMOVE IT", "DOWNLOADS ARE KEPT") { sure = false; Wabbajack.cancel() }; EntryRow("NO") { sure = false } }
            }
            Wabbajack.Phase.READY -> s.store?.let { store ->
                val about = remember(store) { Wabbajack.about(store) }
                val notes = remember(store) { Wabbajack.notes(store) }
                notes.filter { it !in s.lines }.take(40).forEach { Note(it, 6) }
                if (!about?.readme.isNullOrEmpty()) Note("Read its guide first: some lists need a few steps in the game.")
                about?.let { Links(it.readme, "", "") }
                EntryRow("PLAY THIS LIST", "CHOOSE A PROFILE") { Wabbajack.done(); onReady(store) }
            }
            Wabbajack.Phase.CHECKED -> {
                s.store?.let { store -> EntryRow("REPAIR") { Wabbajack.done(); Wabbajack.repair(context, store) } }
                EntryRow("‹ BACK") { Wabbajack.done() }
            }
        }
    }
}
