package com.skyrimayn

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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

/** Finding a Nexus collection, choosing its optional mods, and where its downloads go. ModJack does the rest. */
@Composable
internal fun CollectionGet(scroll: androidx.compose.foundation.ScrollState, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val asked by ModJack.askedCollection.collectAsState()
    val account by ModManager.account.collectAsState()
    var search by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(NexusApi.CollectionSort.POPULAR) }
    var found by remember { mutableStateOf<List<NexusApi.Collection>>(emptyList()) }
    var total by remember { mutableStateOf(-1) }
    var problem by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<NexusApi.CollectionRevision?>(null) }
    var optional by remember { mutableStateOf<Set<String>>(emptySet()) }
    var choosing by remember { mutableStateOf(false) }
    val entry = picked

    fun look(more: Boolean) {
        val from = if (more) found.size else 0
        if (!more) { found = emptyList(); total = -1 }
        problem = null
        scope.launch { runCatching { ModJack.collections(search, sort, from) }.onSuccess { (l, n) -> found = (found.take(from) + l).distinctBy { it.slug }; total = n }.onFailure { problem = it.message ?: "Nexus can't be reached" } }
    }
    fun open(slug: String, revision: Int) {
        problem = "Opening the collection…"
        scope.launch { runCatching { ModJack.collection(slug, revision) }.onSuccess { problem = null; optional = emptySet(); choosing = false; picked = it }.onFailure { problem = it.message ?: "Nexus can't be reached" } }
    }
    /** A pasted address opens that collection. */
    fun go() { typing = false; val a = NxCollection.address(search); if (a != null) { search = ""; open(a.first, a.second) } else look(false) }
    LaunchedEffect(Unit) { if (asked == null) look(false) }
    LaunchedEffect(asked) { asked?.let { (slug, revision) -> ModJack.collectionShown(); open(slug, revision) } }

    StartAtTop(scroll, if (entry == null) "collections" else if (choosing) "optional" else "entry", setOf("collections"))

    if (entry != null && choosing) { OptionalMods(entry, optional, onBack = { choosing = false }) { optional = it; choosing = false }; return }
    if (entry != null) {
        val a = entry.about
        OnTop(remember(entry) { Showcase.Card(a.name, a.author, a.image, a.summary, listOfNotNull("REVISION" to "${entry.revision}", entry.madeFor.takeIf { it.isNotEmpty() }?.let { "MADE FOR SKYRIM" to it.joinToString() }, "MODS" to "${entry.mods.size}",
            "OPTIONAL MODS" to "${entry.mods.count { it.optional }}", "DOWNLOAD" to mjSize(entry.mods.sumOf { it.size }), "ENDORSEMENTS" to "%,d".format(a.endorsements), "DOWNLOADED" to "%,d TIMES".format(a.downloads)),
            mods = entry.mods.map { MjMod(it.name, it.size, if (it.optional) "Optional" else "") }.sortedBy { it.name.lowercase() }) })
        val onTop by Showcase.onTop.collectAsState()
        EntryRow("‹ BACK TO THE COLLECTIONS") { picked = null; if (total < 0) look(false) }
        SkyText("${a.name}  revision ${entry.revision}", 20.sp, Sky.Text, 1.sp, modifier = Modifier.padding(4.dp))
        if (onTop) { Note("by ${a.author}", 1); TopScreenRow() }
        if (!onTop && a.image.isNotEmpty()) CoilImage(imageModel = { a.image }, imageOptions = ImageOptions(contentScale = ContentScale.Fit), modifier = Modifier.fillMaxWidth().height(130.dp).padding(vertical = 6.dp))
        if (!onTop) Note("by ${a.author}. ${a.summary}", 6)
        val fits = entry.madeFor.any { it.startsWith(GameFolder.SUPPORTED_VERSION) }
        if (!fits) Note((if (entry.madeFor.isEmpty()) "It doesn't say which Skyrim it's made for. " else "Made for Skyrim ${entry.madeFor.joinToString()}; this app plays ${GameFolder.SUPPORTED_VERSION}. ") +
            "The right SKSE and Address Library are used, but SKSE plugins built for another Skyrim are switched off, so parts of it may not work.", 6)
        val extra = entry.mods.filter { it.optional }
        val size = entry.mods.filter { !it.optional || it.key in optional }.sumOf { it.size }
        if (extra.isNotEmpty()) EntryRow("OPTIONAL MODS", "${optional.size} OF ${extra.size}") { choosing = true }
        if (account == null) Note("Sign in to Nexus Mods first (GET MODS).")
        else {
            Note("${entry.mods.size - extra.size + optional.size} mods. ${mjSize(size)} to download, which can be deleted once the collection works. The mods themselves go to internal storage (roughly ${mjSize(size / 10 * 17)}).", 6)
            if (account?.premium != true) Note("Without Nexus Premium, Nexus asks you to press SLOW DOWNLOAD for each file.")
            DownloadTo(size, size / 10 * 17) { onBack(); ModJack.startCollection(context, entry, it, optional) }
        }
        EntryRow("ITS PAGE", "IN THE BROWSER") { browse(context, "https://www.nexusmods.com/games/skyrimspecialedition/collections/${a.slug}") }
        return
    }
    EntryRow("‹ BACK", onTap = onBack)
    EntryRow("SEARCH OR PASTE A LINK", search.ifEmpty { "ANY" }) { if (!BottomScreenHost.editText(label = "Search collections, or paste a link", initial = search, onChange = { search = it }, onDone = ::go)) typing = true }
    if (typing) { SkyrimField(search, { search = it }, "Search collections, or paste a link"); EntryRow("LOOK FOR IT") { go() } }
    EntryRow("ORDER", sort.label) { sort = next(NexusApi.CollectionSort.entries.toList(), sort); look(false) }
    problem?.let { Note(it, 4) }
    if (total < 0) { if (problem == null) Note("Getting collections…"); return }
    Note("$total collections. Not every one suits a handheld.")
    found.forEach { c -> EntryRow(c.name, "${c.mods} MODS  ·  ${mjSize(c.size)}") { open(c.slug, 0) } }
    if (found.size < total) EntryRow("MORE") { look(true) }
}

/** The mods a collection's author left to the player. */
@Composable
internal fun OptionalMods(r: NexusApi.CollectionRevision, now: Set<String>, onBack: () -> Unit, onDone: (Set<String>) -> Unit) {
    val all = r.mods.filter { it.optional }
    var on by remember { mutableStateOf(now) }
    EntryRow("‹ BACK WITHOUT CHANGES", onTap = onBack)
    EntryRow("USE THESE", "${on.size} OF ${all.size}") { onDone(on) }
    if (all.isEmpty()) Note("This collection has no optional mods.")
    else EntryRow(if (on.size == all.size) "NONE" else "ALL") { on = if (on.size == all.size) emptySet() else all.map { it.key }.toSet() }
    all.forEach { m -> EntryRow(m.name, if (m.key in on) "ON" else "OFF") { on = if (m.key in on) on - m.key else on + m.key } }
}
