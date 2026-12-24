package com.skyrimayn

import android.app.ActivityOptions
import android.content.Intent
import android.net.Uri
import android.view.Display
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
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

internal fun mjSize(b: Long) = if (b < 1_000_000_000) "${b / 1_000_000} MB" else "%.0f GB".format(b / 1e9)

/** Opened by a wabbajack:// link: remembers the list, then shows the launcher. */
class ModJackLinkActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.toString()?.let { ModManager.postNotice(ModJack.open(it)) }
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

/**
 * Puts a new [page] at its top: a row tapped far down would otherwise leave the next page, such as a download's progress,
 * scrolled out of sight. Pages in [keep] come back where they were left.
 */
@Composable
internal fun StartAtTop(scroll: ScrollState, page: String, keep: Set<String>) {
    val kept = remember { HashMap<String, Int>() }
    LaunchedEffect(page) {
        repeat(2) { withFrameNanos { } }   // laid out first, or the place to go back to isn't there yet
        scroll.scrollTo(if (page in keep) kept[page] ?: 0 else 0)
        snapshotFlow { scroll.value }.collect { kept[page] = it }
    }
}

/** A storage to choose, with a diamond on the chosen one. */
@Composable
private fun PlaceRow(label: String, value: String, chosen: Boolean, where: String, onTap: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onTap).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(24.dp)) { DiamondMark(chosen, if (chosen) Sky.Text else Sky.Dim) }
        Column(Modifier.weight(1f)) {
            SkyText(label, 17.sp, if (chosen) Sky.Text else Sky.Body, 1.5.sp)
            SkyText(where, 12.sp, Sky.Dim, 0.5.sp, light = true, maxLines = 2)
        }
        SkyText(value, 15.sp, Sky.Dim, 0.5.sp)
    }
}

/** Choosing where the downloads go, and then starting. Nothing is downloaded before START. */
@Composable
internal fun DownloadTo(downloads: Long, installed: Long, textures: Boolean = false, onStart: (File) -> Unit) {
    val context = LocalContext.current
    val values by LauncherSettings.values.collectAsState()
    var chosen by remember { mutableStateOf<File?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(GameFolder::pathFromTreeUri)?.let { chosen = File(it) } }
    val places = remember { ModJack.places(context) }
    SectionHeader("WHERE THE DOWNLOADS GO")
    places.forEach { p -> PlaceRow(p.label, "${mjSize(p.free)} FREE", p.folder == chosen, "Saves to the folder ${p.folder.name}" + if (p.label == "SD CARD") " on the card" else "") { chosen = p.folder } }
    val other = chosen?.takeIf { c -> places.none { it.folder == c } }
    PlaceRow("ANOTHER FOLDER", other?.name ?: "CHOOSE", other != null, other?.path ?: "You pick the folder") { picker.launch(null) }
    for (c in listOf(LauncherSettings.listDownloads, LauncherSettings.listSpeed)) (values[c.key] ?: c.default).let { v -> EntryRow(c.label.uppercase(), v) { LauncherSettings.set(c, next(c.options, v)) } }
    if (textures) {
        val c = LauncherSettings.textureSize
        val v = values[c.key] ?: c.default
        EntryRow(c.label.uppercase(), v.uppercase()) { LauncherSettings.set(c, next(c.options, v)) }
        Note(if (v == "Full") "Textures are installed at the size the list has. 2K saves memory and storage, and on the Thor's screen looks much the same."
            else "Textures larger than $v are made smaller while the list installs. To change it later, delete the list and install it again: the downloads are kept.")
    }
    val to = chosen
    val free = places.firstOrNull { it.folder == to }?.free ?: to?.usableSpace ?: Long.MAX_VALUE
    if (free < downloads) Note("The downloads are up to ${mjSize(downloads)} and there's ${mjSize(free)} free. What you already have isn't downloaded again, so it may still fit: it's checked before downloading.")
    if (remember { context.filesDir.usableSpace } < installed) Note("The installed mods are up to ${mjSize(installed)} and internal storage has ${mjSize(context.filesDir.usableSpace)} free. Make room first if you can.")
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).border(1.dp, if (to != null) Sky.Text else Sky.Faint).clickable(enabled = to != null) { to?.let(onStart) }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        SkyText(if (to != null) "START DOWNLOAD" else "CHOOSE A STORAGE FIRST", 18.sp, if (to != null) Sky.Text else Sky.Dim, 3.sp)
    }
}

/** What the top screen says about a list from the gallery or a file. */
private fun card(e: MjEntry, r: ModJack.Report?, checked: Boolean): Showcase.Card {
    val notes = ArrayList<String>()
    val made = r?.madeFor
    when {
        !checked -> notes += "Checking which Skyrim it's made for…"
        made == null -> notes += "It doesn't say which Skyrim it's made for."
        !suits(made) -> notes += "Made for Skyrim $made. This app plays ${GameFolder.SUPPORTED_VERSION}, so it can't be used."
    }
    if (r != null && r.failed.isNotEmpty()) notes += "${r.failed.size} of its files can't be downloaded at the moment: ${r.failed.take(5).joinToString()}"
    return Showcase.Card(e.title, e.author, e.image, e.description, listOfNotNull(
        "VERSION" to e.version, e.updated.takeIf { it.isNotEmpty() }?.let { "UPDATED" to it }, made?.let { "MADE FOR SKYRIM" to it }, "DOWNLOAD" to mjSize(e.downloads), "INSTALLED" to mjSize(e.installed),
        r?.mods?.size?.takeIf { it > 0 }?.let { "MODS" to "$it" }, "FEATURED BY WABBAJACK".takeIf { e.featured }?.let { it to "YES" }), e.tags, notes, r?.mods.orEmpty(), e.readme)
}
private fun suits(v: String) = v.startsWith(GameFolder.SUPPORTED_VERSION + ".") || v == GameFolder.SUPPORTED_VERSION

/** The same about one that's installed, or on its way. */
private fun card(name: String, a: ModJack.Installed?, job: Boolean = false, play: Boolean = false, more: List<Pair<String, String>> = emptyList(), notes: List<String> = emptyList()) = if (a == null) Showcase.Card(name, job = job, play = play, facts = more, notes = notes) else
    Showcase.Card(a.title, a.author, a.image, a.description, more + listOfNotNull("VERSION" to a.version, a.downloads.takeIf { it > 0 }?.let { "DOWNLOAD" to mjSize(it) }, a.installed.takeIf { it > 0 }?.let { "INSTALLED" to mjSize(it) }, "DOWNLOADS ARE IN" to (if (a.folder.path.startsWith("/storage/emulated")) "INTERNAL STORAGE" else "SD CARD")),
        notes = notes, guide = a.readme, job = job, play = play)

internal fun <T> next(all: List<T>, now: T): T = all[(all.indexOf(now) + 1) % all.size]

/**
 * Getting a list from Wabbajack's gallery or a .wabbajack file: the list, then where its downloads go, then progress.
 * Draws nothing but its first rows until it's opened. Returns true while it needs the space to itself. [onReady] gets
 * the finished list.
 */
@Composable
internal fun ModJackGet(scroll: ScrollState, onReady: (File) -> Unit): Boolean {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { ModJack.init(context) }
    val state by ModJack.state.collectAsState()
    val asked by ModJack.asked.collectAsState()
    var browsing by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<File>?>(null) }
    var lists by remember { mutableStateOf<List<MjEntry>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<MjEntry?>(null) }
    var report by remember { mutableStateOf<ModJack.Report?>(null) }
    var checked by remember { mutableStateOf(false) }
    var contents by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var modSearch by remember { mutableStateOf("") }
    var withMod by remember { mutableStateOf<Set<String>?>(null) }
    var tag by remember { mutableStateOf<String?>(null) }
    var featured by remember { mutableStateOf(false) }
    var fits by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(MjGallery.Sort.SMALLEST) }
    var typing by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf(0) }
    val values by LauncherSettings.values.collectAsState()
    var rest by remember { mutableStateOf(false) }
    val entry = picked
    fun begin(e: MjEntry, folder: File) { picked = null; browsing = false; files = null; ModJack.start(context, e, folder, mapOf("off" to if (rest) "too" else "", "textures" to LauncherSettings.get(LauncherSettings.textureSize))) }
    LaunchedEffect(browsing, again) {
        if (browsing && lists == null) { problem = null; runCatching { ModJack.gallery() }.onSuccess { lists = it; ModJack.findUpdates(it) }.onFailure { problem = it.message } }
    }
    LaunchedEffect(asked) { if (asked != null) browsing = true }
    val askedCollection by ModJack.askedCollection.collectAsState()
    var collections by remember { mutableStateOf(false) }
    LaunchedEffect(askedCollection) { if (askedCollection != null) collections = true }
    LaunchedEffect(asked, lists) {
        val want = asked; val all = lists
        if (want == null || all == null) return@LaunchedEffect
        picked = all.firstOrNull { it.id.equals(want, true) || it.id.substringAfter('/').equals(want, true) || it.url.equals(want, true) }
        if (picked == null) problem = if (want.startsWith("http")) "That list isn't in the gallery. Download its file with the browser, then choose FROM A FILE." else "That list isn't in the gallery for this game."
        ModJack.shown()
    }
    LaunchedEffect(entry) { contents = false; if (entry != null && entry.id.isNotEmpty()) { checked = false; report = null; report = ModJack.report(entry); checked = true } }

    val s = state
    StartAtTop(scroll, when { s != null -> "job ${s.phase}"; collections -> "collections"; entry != null -> "entry $contents"; files != null -> "files"; browsing -> "lists"; else -> "home" }, setOf("lists"))
    if (s != null) {
        val store = s.store
        OnTop(remember(s.list, store, s.phase) { card(s.list, store?.let(ModJack::about) ?: ModJack.current(), job = true) })
        Progress(s, onReady); return s.phase != ModJack.Phase.READY
    }
    if (collections) { CollectionGet(scroll) { collections = false }; return true }
    if (entry != null) {
        OnTop(remember(entry, report, checked) { card(entry, report, checked) })
        val onTop by Showcase.onTop.collectAsState()
        EntryRow(if (contents) "‹ BACK TO THE LIST" else "‹ BACK TO THE LISTS") { if (contents) contents = false else picked = null }
        SkyText("${entry.title}  ${entry.version}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        val r = report
        if (contents && r != null) {
            r.mods.take(MOST).forEach { SkyText(it.name, 13.sp, Sky.Dim, 0.5.sp, light = true, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) }
            if (r.mods.size > MOST) Note("And ${r.mods.size - MOST} more.")
            return true
        }
        if (onTop) { Note("by ${entry.author}", 1); TopScreenRow() }
        if (!onTop && entry.image.isNotEmpty()) CoilImage(imageModel = { entry.image }, imageOptions = ImageOptions(contentScale = ContentScale.Fit), modifier = Modifier.fillMaxWidth().height(130.dp).padding(vertical = 6.dp))
        if (!onTop) Note("by ${entry.author}. ${entry.description}", 6)
        if (!onTop && entry.tags.isNotEmpty()) Note(entry.tags.joinToString("  ·  "), 2)
        val madeFor = r?.madeFor
        val wrong = madeFor != null && !suits(madeFor)
        when {
            !checked -> Note("Checking which Skyrim it's made for…")
            wrong -> Note("Made for Skyrim $madeFor. This app plays ${GameFolder.SUPPORTED_VERSION}, so it can't be used.")
            else -> {
                if (r != null && r.failed.isNotEmpty()) Note("Wabbajack says ${r.failed.size} of its files can't be downloaded at the moment (${r.failed.take(2).joinToString()}). You may have to find those yourself, or wait for the list's next version.", 5)
                Note((if (madeFor == null) "It doesn't say which Skyrim it's made for. " else "Made for your Skyrim version. ") +
                    "Up to ${mjSize(entry.downloads)} to download, which can be deleted once the list works. The mods themselves go to internal storage (about ${mjSize(entry.installed)} or less).", 6)
                EntryRow("MODS THE LIST HAS OFF", if (rest) "INSTALL TOO" else "LEAVE OUT") { rest = !rest }
                val account by ModManager.account.collectAsState()
                if (account?.premium != true) Note("Without Nexus Premium, Nexus asks you to press SLOW DOWNLOAD for each file: hundreds of times for most lists.")
                DownloadTo(entry.downloads, entry.installed, textures = true) { begin(entry, it) }
            }
        }
        if (r != null && r.mods.isNotEmpty()) EntryRow("WHAT'S IN IT", "${r.mods.size} MODS AND FILES") { contents = true }
        Links(entry.readme, entry.website, entry.discord)
        return true
    }
    val found = files
    if (found != null) {
        EntryRow("‹ BACK") { files = null; problem = null }
        Note(problem ?: if (found.isEmpty()) "Put the .wabbajack file in your Download folder, or in \"${MjFolder.NAME}\" on either storage." else "Choose a .wabbajack file:")
        found.forEach { f -> EntryRow(f.name, mjSize(f.length())) {
            problem = "Reading ${f.name}…"
            scope.launch { runCatching { ModJack.read(f) }.onSuccess { (e, about) -> problem = null; report = about; checked = true; picked = e }.onFailure { problem = "${f.name}: ${it.message}" } }
        } }
        return true
    }
    if (!browsing) {
        EntryRow("GET A WABBAJACK LIST", "DOWNLOADS ON THIS DEVICE") { browsing = true }
        EntryRow("GET A NEXUS COLLECTION", "DOWNLOADS ON THIS DEVICE") { collections = true }
        EntryRow("FROM A FILE", ".WABBAJACK") { problem = null; files = ModJack.filesHere(context) }
        return false
    }
    EntryRow("‹ BACK") { browsing = false; typing = null }
    val all = lists
    if (all == null) { Note(problem ?: "Getting the list gallery…"); return true }
    problem?.let { Note(it) }
    if (ModJack.missed.isNotEmpty()) EntryRow("SOME LISTS ARE MISSING: ${ModJack.missed.size} PARTS OF THE GALLERY DIDN'T LOAD", "TRY AGAIN") { lists = null; again++ }
    fun lookForMod() { withMod = null; if (modSearch.isNotBlank()) { problem = "Looking through every list's mods…"; scope.launch { runCatching { ModJack.listsWith(modSearch) }.onSuccess { withMod = it; problem = null }.onFailure { problem = it.message } } } }
    // Typed on the bottom screen when there is one; otherwise in a box right here.
    fun type(label: String, now: String, change: (String) -> Unit, done: () -> Unit) { if (!BottomScreenHost.editText(label = label, initial = now, onChange = change, onDone = done)) typing = label }
    EntryRow("SEARCH", search.ifEmpty { "NAME, AUTHOR, TAG" }) { type("Search lists", search, { search = it }, {}) }
    if (typing == "Search lists") SkyrimField(search, { search = it }, "Search lists")
    EntryRow("HAS THE MOD", modSearch.ifEmpty { "ANY" }) { type("Name of a mod", modSearch, { modSearch = it }, ::lookForMod) }
    if (typing == "Name of a mod") { SkyrimField(modSearch, { modSearch = it }, "Name of a mod"); EntryRow("LOOK FOR IT") { typing = null; lookForMod() } }
    EntryRow("TAG", tag?.uppercase() ?: "ANY") { tag = next(listOf(null) + MjGallery.tags(all), tag) }
    EntryRow("SHOW", if (featured) "FEATURED BY WABBAJACK" else "ALL") { featured = !featured }
    EntryRow("SIZE", if (fits) "FITS ON THIS DEVICE" else "ANY") { fits = !fits }
    EntryRow("ORDER", sort.label) { sort = next(MjGallery.Sort.entries.toList(), sort) }
    val shown = MjGallery.choose(all, search, tag, featured, if (fits) context.filesDir.usableSpace else null, values[LauncherSettings.adultMods.key] == "Shown", sort, withMod)
    Note("${shown.size} lists: download + installed size. Not every list suits a handheld.")
    shown.forEach { e -> EntryRow(e.title, "${mjSize(e.downloads)} + ${mjSize(e.installed)}") { problem = null; picked = e } }
    return true
}
private const val MOST = 400

/** Everything about one installed list. [onPlay] chooses a profile. */
@Composable
internal fun ModJackList(store: File, inUse: String?, onPlay: () -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val about = remember(store) { ModJack.about(store) }
    val updates by ModJack.updates.collectAsState()
    var looking by remember { mutableStateOf<String?>(null) }
    var crashes by remember { mutableStateOf<List<File>?>(null) }
    var crash by remember { mutableStateOf<File?>(null) }
    val notes = remember(store) { ModJack.notes(store) }
    var reading by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<NexusApi.CollectionRevision?>(null) }
    var switching by remember { mutableStateOf(false) }
    if (switching && inUse != null) {
        val setup = LinkedList.Setup(store, inUse)
        val all = remember(store, inUse) { runCatching { LinkedList.mods(setup) }.getOrDefault(emptyList()) }
        var changed by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
        EntryRow("‹ BACK WITHOUT CHANGES") { switching = false }
        EntryRow("USE THESE", "${changed.size} CHANGED") { switching = false; if (changed.isNotEmpty()) runCatching { LinkedList.setMods(setup, changed) }.onSuccess { ModManager.linkList(setup) }.onFailure { ModManager.postNotice(it.message ?: "Couldn't change it") } }
        if (about != null && about.collection == null && !about.everything) EntryRow("ADD THE MODS THE LIST HAS OFF", "MAY DOWNLOAD MORE") { switching = false; ModJack.addTheRest(context, store) }
        Note("The one that wins a conflict is first. Switch a mod on only if the list's guide says so. An update puts back the list's own choices.")
        all.forEach { (n, was) -> val on = changed[n] ?: was; EntryRow(n, if (on) "ON" else "OFF") { changed = if (!on == was) changed - n else changed + (n to !on) } }
        return
    }
    val change = changing
    if (reading) { EntryRow("‹ BACK") { reading = false }; notes.forEach { Note(it, 20) }; return }
    if (change != null && about != null) {
        OptionalMods(change, about.optional, onBack = { changing = null }) { on -> changing = null; ModJack.startCollection(context, change.copy(about = change.about.copy(name = about.title)), about.folder, on) }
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
    OnTop(remember(store, inUse, notes) { card(store.name, about, play = inUse != null, more = listOfNotNull(inUse?.let { "PROFILE" to it }), notes = notes.take(20)) })
    EntryRow("‹ BACK", onTap = onBack)
    SkyText("${store.name}  ${about?.version.orEmpty()}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
    val lacking by androidx.compose.runtime.produceState(false, store) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { LinkedList.lacksSkse(store, GameFolder.dir.value?.let(::File)) }.getOrDefault(false) } }
    if (lacking && about != null) {
        Note("The Script Extender (SKSE) this list needs isn't installed, so its mods can't work. REPAIR adds it from your downloads, or downloads it again.", 4)
        EntryRow("REPAIR", "ADDS ONLY WHAT'S MISSING") { ModJack.repair(context, store) }
        if (!ModManager.hasSkse()) EntryRow("INSTALL SKSE INSTEAD", "FOR LISTS WITHOUT IT") { NexusActivity.open(context, getSkse = true) }
    }
    EntryRow(if (inUse != null) "CHANGE PROFILE" else "PLAY THIS LIST", inUse ?: "CHOOSE A PROFILE", onPlay)
    TopScreenRow()
    if (inUse != null) EntryRow("SWITCH MODS ON OR OFF") { switching = true }
    if (inUse != null) EntryRow("PUT THE LOAD ORDER BACK", "AS THE LIST CAME") { ModManager.linkList(LinkedList.Setup(store, inUse)) }
    if (about != null) {
        val new = updates[store.name]
        if (new != null) EntryRow("UPDATE TO ${new.version}", "ONLY WHAT CHANGED") { ModJack.update(context, store, new) }
        else EntryRow("LOOK FOR AN UPDATE", looking) {
            looking = "LOOKING…"
            scope.launch { runCatching { ModJack.lookForUpdate(store) }.onSuccess { looking = if (store.name in ModJack.updates.value) null else "IT'S THE NEWEST" }.onFailure { looking = "NO CONNECTION" } }
        }
        if (new != null) Note("Check in its guide whether your saves still work with the new version.")
        about.collection?.let { slug -> EntryRow("CHOOSE OPTIONAL MODS", "${about.optional.size} IN USE") {
            scope.launch { runCatching { ModJack.collection(slug, about.version.toIntOrNull() ?: 0) }.onSuccess { changing = it }.onFailure { ModManager.postNotice(it.message ?: "Nexus can't be reached") } }
        } }
        EntryRow("CHECK ITS FILES", "TAKES A FEW MINUTES") { ModJack.check(context, store) }
    }
    if (notes.isNotEmpty()) EntryRow("NOTES", "FROM ITS AUTHOR AND THE INSTALL") { reading = true }
    EntryRow("CRASH LOGS") { crashes = ModJack.crashLogs(context) }
    about?.let { Links(it.readme, it.website, it.discord) }
    EntryRow("DELETE THIS LIST", onTap = onDelete)
}

@Composable
private fun Progress(s: ModJack.State, onReady: (File) -> Unit) {
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        SkyText(s.list, 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        SkyText(s.title, 15.sp, Sky.Body, 2.sp, modifier = Modifier.padding(horizontal = 4.dp))
        if (s.detail.isNotEmpty()) Note(s.detail, 8)
        s.lines.take(30).forEach { SkyText(it, 12.sp, Sky.Dim, 0.sp, light = true, maxLines = 2, modifier = Modifier.padding(horizontal = 4.dp)) }
        if (s.lines.size > 30) Note("And ${s.lines.size - 30} more.")
        when (s.phase) {
            ModJack.Phase.WORKING -> {
                val bar = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(3.dp)
                if (s.progress >= 0f) LinearProgressIndicator(progress = { s.progress }, color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
                else LinearProgressIndicator(color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
                EntryRow("PAUSE", "CARRIES ON WHERE IT STOPPED") { ModJack.pause() }
                TopScreenRow()
                val values by LauncherSettings.values.collectAsState()
                LauncherSettings.listSpeed.let { c -> (values[c.key] ?: c.default).let { v -> EntryRow(c.label.uppercase(), v) { LauncherSettings.set(c, next(c.options, v)) } } }
            }
            ModJack.Phase.STOPPED -> {
                EntryRow("CARRY ON") { ModJack.resume(context) }
                if (!sure) EntryRow("GIVE UP ON THIS LIST") { sure = true }
                else { EntryRow("YES, REMOVE IT", "DOWNLOADS ARE KEPT") { sure = false; ModJack.cancel() }; EntryRow("NO") { sure = false } }
            }
            ModJack.Phase.BY_HAND -> {
                if (s.byHand.any { it.domain != null }) {
                    Note("Press SLOW DOWNLOAD on the top screen for each file. The next one opens by itself.")
                    EntryRow("OPEN NEXUS", "${s.byHand.count { it.domain != null }} FILES") { if (ModJack.askNext()) NexusActivity.open(context) }
                }
                val web = s.byHand.filter { it.domain == null }
                if (web.isNotEmpty()) Note("Download these from their pages with your browser. Each one is picked up from your Download folder by itself.")
                web.forEach { h ->
                    EntryRow(h.name, if (h.page.isEmpty()) null else mjSize(h.size)) { if (h.page.isNotEmpty()) browse(context, h.page) }
                    if (h.note.isNotEmpty()) Note(h.note, 6)
                }
                if (s.canSkip) EntryRow("GO ON WITHOUT THESE", "MODS THAT NEED THEM MAY NOT WORK") { ModJack.skipWaiting(context) }
                EntryRow("CHECK AGAIN") { ModJack.resume(context) }
                if (!sure) EntryRow("GIVE UP ON THIS LIST") { sure = true }
                else { EntryRow("YES, REMOVE IT", "DOWNLOADS ARE KEPT") { sure = false; ModJack.cancel() }; EntryRow("NO") { sure = false } }
            }
            ModJack.Phase.READY -> s.store?.let { store ->
                val about = remember(store) { ModJack.about(store) }
                val notes = remember(store) { ModJack.notes(store) }
                notes.filter { it !in s.lines }.take(40).forEach { Note(it, 6) }
                if (!about?.readme.isNullOrEmpty()) Note("Read its guide first: some lists need a few steps in the game.")
                about?.let { Links(it.readme, "", "") }
                EntryRow("PLAY THIS LIST", "CHOOSE A PROFILE") { ModJack.done(); onReady(store) }
            }
            ModJack.Phase.CHECKED -> {
                s.store?.let { store -> EntryRow("REPAIR") { ModJack.done(); ModJack.repair(context, store) } }
                EntryRow("‹ BACK") { ModJack.done() }
            }
        }
    }
}
