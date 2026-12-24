package com.skyrimayn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** What the top screen tells about the list or collection that's open on the bottom screen. */
internal object Showcase {
    enum class Tab(val label: String) { LOG("PROGRESS"), ABOUT("ABOUT"), GUIDE("GUIDE"), MODS("MODS") }

    /** [job]: it's being installed, so its progress is shown. [play]: it's in use, so Play is shown. [guide]: its readme's address. */
    data class Card(
        val title: String, val by: String = "", val image: String = "", val about: String = "", val facts: List<Pair<String, String>> = emptyList(),
        val tags: List<String> = emptyList(), val notes: List<String> = emptyList(), val mods: List<MjMod> = emptyList(), val guide: String = "",
        val job: Boolean = false, val play: Boolean = false,
    ) { val tabs = listOfNotNull(Tab.LOG.takeIf { job }, Tab.ABOUT, Tab.GUIDE.takeIf { MjGuide.source(guide) != null }, Tab.MODS.takeIf { mods.isNotEmpty() }) }

    val card = MutableStateFlow<Card?>(null)
    val tab = MutableStateFlow(Tab.ABOUT)
    /** The launcher is on the top screen, so details can go there. */
    val onTop = MutableStateFlow(false)
    /** The pad's up (-1) and down (1). */
    val scroll = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    fun close() { card.value = null }
    fun step(d: Int) { val t = card.value?.tabs ?: return; tab.value = t[(t.indexOf(tab.value).coerceAtLeast(0) + d + t.size) % t.size] }
}

/** Shows [card] on the top screen for as long as this is on the bottom one. */
@Composable
internal fun OnTop(card: Showcase.Card) {
    LaunchedEffect(card.title, card.job) { Showcase.tab.value = card.tabs.first() }
    LaunchedEffect(card) { Showcase.card.value = card }
    DisposableEffect(Unit) { onDispose { Showcase.close() } }
}

/** Chooses, from the bottom screen, what the top one shows. */
@Composable
internal fun TopScreenRow() {
    val card by Showcase.card.collectAsState()
    val tab by Showcase.tab.collectAsState()
    val tabs = card?.tabs.orEmpty()
    if (tabs.size > 1) SelectorRow("TOP SCREEN SHOWS", tabs, tab, { it.label }) { Showcase.tab.value = it }
}

/** Text from outside the app: drawn as it is, never looked up for translation. */
@Composable
private fun Plain(text: String, size: TextUnit, color: Color, light: Boolean = true, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontFamily = if (light) Sky.FontLight else Sky.Font, fontSize = size, color = color, letterSpacing = 0.3.sp, lineHeight = size * 1.35f))

/** The top screen while a list is open below. [play] draws the Play button of a list that's in use. */
@Composable
internal fun TopDetails(card: Showcase.Card, play: @Composable () -> Unit) {
    val wanted by Showcase.tab.collectAsState()
    val tab = wanted.takeIf { it in card.tabs } ?: card.tabs.first()
    val list = remember(card.title, tab) { LazyListState() }
    LaunchedEffect(list) { Showcase.scroll.collect { list.animateScrollBy(it * 320f) } }
    var guide by remember(card.guide) { mutableStateOf<List<MjGuide.Block>?>(null) }
    var guideProblem by remember(card.guide) { mutableStateOf<String?>(null) }
    LaunchedEffect(card.guide, tab) {
        if (tab == Showcase.Tab.GUIDE && guide == null) { guideProblem = null; runCatching { ModJack.guide(card.guide) }.onSuccess { guide = it }.onFailure { guideProblem = "The guide can't be loaded (${it.message}). READ ITS GUIDE on the bottom screen opens it in the browser." } }
    }
    val log by ModJack.log.collectAsState()
    val live by ModJack.live.collectAsState()
    val clock = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT) }
    Row(Modifier.fillMaxSize().background(Color(0xFF0B0B0D)).padding(horizontal = 28.dp, vertical = 20.dp)) {
        Column(Modifier.weight(0.38f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 24.dp)) {
            if (card.image.isNotEmpty()) CoilImage(imageModel = { card.image }, imageOptions = ImageOptions(contentScale = ContentScale.Fit), modifier = Modifier.fillMaxWidth().height(150.dp).padding(bottom = 10.dp))
            Plain(card.title, 24.sp, Sky.Text, light = false, maxLines = 2)
            if (card.by.isNotEmpty()) Plain("by ${card.by}", 14.sp, Sky.Dim, maxLines = 2)
            if (card.play) Box(Modifier.padding(top = 10.dp)) { play() }
            Rule(Modifier.padding(vertical = 8.dp), color = Sky.Faint)
            card.facts.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    SkyText(k, 13.sp, Sky.Dim, 1.5.sp, modifier = Modifier.weight(1f))
                    Plain(v, 14.sp, Sky.Text, light = false, maxLines = 1)
                }
            }
            if (card.tags.isNotEmpty()) Plain(card.tags.joinToString("  ·  "), 13.sp, Sky.Dim, modifier = Modifier.padding(top = 8.dp))
            SkyText(if (card.play) "‹ BACK TO THE TITLE" else "‹ BACK TO PLAY", 12.sp, Sky.Dim, 2.sp, modifier = Modifier.padding(top = 12.dp).clickable { Showcase.close() }.padding(vertical = 6.dp))
        }
        Column(Modifier.weight(0.62f).fillMaxHeight()) {
            if (card.job) JobProgress()
            if (card.tabs.size > 1) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                card.tabs.forEach { t ->
                    val sel = t == tab
                    SkyText(if (t == Showcase.Tab.MODS) "${t.label}  ${card.mods.size}" else t.label, 15.sp, if (sel) Sky.Text else Sky.Dim, 2.sp,
                        modifier = Modifier.padding(end = 10.dp).border(1.dp, if (sel) Color(0x88FFFFFF) else Color.Transparent).clickable { Showcase.tab.value = t }.padding(horizontal = 12.dp, vertical = 5.dp))
                }
                Spacer(Modifier.weight(1f))
                SkyText("L1  R1", 11.sp, Sky.Faint, 2.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Rule(color = Sky.Faint)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp), state = list) {
                when (tab) {
                    Showcase.Tab.LOG -> {
                        val now = live?.active.orEmpty()
                        if (now.isNotEmpty()) { item { SectionHeader("DOWNLOADING NOW") }; items(now) { ActiveRow(it) } }
                        item { SectionHeader("LOG") }
                        items(log.asReversed()) { l ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Plain(clock.format(java.util.Date(l.at)), 12.sp, Sky.Faint, modifier = Modifier.padding(end = 10.dp))
                                Plain(l.text, 13.sp, Sky.Body, maxLines = 3, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Showcase.Tab.ABOUT -> {
                        items(card.notes) { SkyText(it, 15.sp, Sky.Text, 0.5.sp, maxLines = 8, modifier = Modifier.padding(bottom = 10.dp)) }
                        if (card.about.isNotBlank()) item { Plain(card.about.trim(), 16.sp, Sky.Body) }
                        if (card.mods.isNotEmpty()) {
                            item { SectionHeader("BIGGEST MODS") }
                            items(card.mods.sortedByDescending { it.size }.take(15)) { ModRow(it) }
                        }
                    }
                    Showcase.Tab.GUIDE -> {
                        val g = guide
                        if (g == null) item { SkyText(guideProblem ?: "Getting the guide…", 15.sp, Sky.Dim, 0.5.sp, light = true, maxLines = 4) }
                        else {
                            item { SkyText("This guide is written for a PC. Skip its steps about installing Wabbajack, Mod Organizer or Steam: ModJack does those.", 13.sp, Sky.Dim, 0.5.sp, light = true, maxLines = 3, modifier = Modifier.padding(bottom = 8.dp)) }
                            items(g) { b -> if (b.heading > 0) Plain(b.text, if (b.heading <= 2) 20.sp else 17.sp, Sky.Text, light = false, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) else Plain(b.text, 15.sp, Sky.Body, modifier = Modifier.padding(bottom = 7.dp)) }
                        }
                    }
                    Showcase.Tab.MODS -> items(card.mods) { ModRow(it) }
                }
            }
        }
    }
}

@Composable
private fun ModRow(m: MjMod) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Plain(m.name, 15.sp, Sky.Text, light = false, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 10.dp))
            if (m.size > 0) Plain(mjSize(m.size), 13.sp, Sky.Dim, maxLines = 1)
        }
        if (m.about.isNotEmpty()) Plain(m.about, 13.sp, Sky.Dim, maxLines = 2)
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier) {
    Column(modifier) { SkyText(label, 10.sp, Sky.Dim, 1.5.sp); SkyFitText(value, 18.sp, 11.sp, Sky.Text, 0.5.sp) }
}

@Composable
private fun ActiveRow(a: ModJack.Active) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Plain(a.name, 14.sp, Sky.Text, light = false, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 10.dp))
            Plain(if (a.size > 0) "${mjSize(a.got)} of ${mjSize(a.size)}  ·  ${a.got * 100 / a.size}%" else mjSize(a.got), 13.sp, Sky.Dim, maxLines = 1)
        }
        if (a.size > 0) LinearProgressIndicator(progress = { (a.got.toFloat() / a.size).coerceIn(0f, 1f) }, color = Sky.Body, trackColor = Sky.Faint, modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(2.dp))
    }
}

@Composable
private fun JobProgress() {
    val state by ModJack.state.collectAsState()
    val live by ModJack.live.collectAsState()
    val s = state ?: return
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        SkyText(s.title, 20.sp, Sky.Text, 2.sp)
        if (s.detail.isNotEmpty()) SkyText(s.detail, 15.sp, Sky.Body, 0.5.sp, light = true, maxLines = 4)
        JobBar(s)
        live?.let { l ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Figure("TIME LEFT", MjMeter.time(l.left), Modifier.weight(1.3f))
                if (l.all > 0) { Figure("SPEED", "%.1f MB/s".format(l.speed / 1e6), Modifier.weight(1f)); Figure("FILES", "${l.done} OF ${l.all}", Modifier.weight(1f)) }
                Figure("RUNNING FOR", MjMeter.time((System.currentTimeMillis() - l.since) / 1000), Modifier.weight(1.3f))
            }
            if (l.limit != null) SkyText("You limited the speed to ${l.limit}. DOWNLOAD SPEED on the bottom screen changes it.", 14.sp, Sky.Text, 0.5.sp, maxLines = 2)
            if (l.failed > 0) SkyText("${l.failed} files failed so far. They're tried again with CARRY ON.", 14.sp, Sky.Health, 0.5.sp, maxLines = 2)
        }
        when (s.phase) {
            ModJack.Phase.WORKING -> SkyText("Pause it on the bottom screen. It also goes on while you use other apps.", 12.sp, Sky.Dim, 0.5.sp, light = true, maxLines = 2)
            ModJack.Phase.READY -> SkyText("Press PLAY THIS LIST on the bottom screen.", 14.sp, Sky.Body, 0.5.sp, light = true)
            else -> SkyText("It's waiting for you on the bottom screen.", 14.sp, Sky.Body, 0.5.sp, light = true)
        }
    }
}

@Composable
internal fun JobBar(s: ModJack.State) {
    if (s.phase != ModJack.Phase.WORKING) return
    val bar = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(3.dp)
    if (s.progress >= 0f) LinearProgressIndicator(progress = { s.progress }, color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
    else LinearProgressIndicator(color = Sky.Text, trackColor = Sky.Faint, modifier = bar)
}

/** One line about the running or waiting install, for screens that are about something else. */
@Composable
internal fun ModJackStrip(modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val state by ModJack.state.collectAsState()
    val s = state ?: return
    Column(modifier.let { if (onOpen != null) it.clickable(onClick = onOpen) else it }.padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            SkyText("${s.list}  ·  ${s.title}" + if (s.progress >= 0f && s.phase == ModJack.Phase.WORKING) "  ·  ${(s.progress * 100).toInt()}%" else "", 14.sp, Sky.Text, 1.sp, modifier = Modifier.weight(1f))
            if (onOpen != null) { Spacer(Modifier.width(8.dp)); SkyText("MODJACK ›", 13.sp, Sky.Dim, 1.5.sp) }
        }
        if (s.phase == ModJack.Phase.WORKING && s.detail.isNotEmpty()) SkyText(s.detail, 12.sp, Sky.Dim, 0.5.sp, light = true)
        JobBar(s)
    }
}
