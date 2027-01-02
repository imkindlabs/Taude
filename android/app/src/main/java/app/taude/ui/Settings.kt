// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.BuildConfig
import app.taude.Hub
import app.taude.data.NaturalVoice
import app.taude.data.Settings
import app.taude.data.Tabs
import app.taude.nav.Place
import app.taude.phone.Net
import app.taude.phone.Shelf
import app.taude.phone.Talker
import java.io.IOException

private val PAGES = mapOf("look" to "Appearance", "tabs" to "Tabs", "chats" to "Messages and voice", "tell" to "Notifications", "you" to "Instructions and memory", "web" to "Web search", "safe" to "Privacy", "lock" to "App lock", "about" to "About Taude")

/** What a page is called. The memory is the computer's, so without one there are only instructions. */
fun settingsTitle(app: Hub, page: String): String? = if (page == "you" && app.remote.value?.computer?.value?.level != "full") "Instructions" else PAGES[page]

@Composable
fun SettingsPage(app: Hub, page: String) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    fun open(to: String) = app.go(Place(app.places.value.now.tab, Place.SETTINGS, to))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).padding(12.dp, 16.dp), Arrangement.spacedBy(20.dp)) {
            when (page) {
                "look" -> LookPage(app, settings)
                "tabs" -> TabsPage(app, settings)
                "chats" -> ChatsPage(app, settings)
                "tell" -> TellPage(app, settings)
                "safe" -> SafePage(app)
                "lock" -> AppLockPage(app)
                "you" -> YouPage(app)
                "web" -> SearchingPage(app, settings)
                "about" -> AboutPage(app)
                else -> {
                    val computer = remote?.computer?.collectAsStateWithLifecycle()?.value
                    Group {
                        Line(computer?.name ?: "Link your computer", detail = if (computer != null) levelWords(computer.level) else "Use its models, projects and tools from here", icon = Icons.Computer, onClick = {
                            app.stage.open { if (computer != null) ComputersSheet(app, it) else LinkSheet(app, it) }
                        })
                        Line("Models and API keys", detail = modelsWords(app), icon = Icons.Box, onClick = { app.go(Place(Tabs.MODELS)) })
                    }
                    Group {
                        Line(PAGES.getValue("look"), detail = "Theme, corners, vibration and code font size", icon = Icons.Palette, onClick = { open("look") })
                        Line(PAGES.getValue("tabs"), detail = if (computer != null) "Choose and reorder tabs" else "Start tab", icon = Icons.Tabs, onClick = { open("tabs") })
                        Line(settingsTitle(app, "you").orEmpty(), detail = "What the model should know about you", icon = Icons.Brain, onClick = { open("you") })
                        Line(PAGES.getValue("web"), detail = "Search service and defaults", icon = Icons.Globe, onClick = { open("web") })
                        Line(PAGES.getValue("chats"), detail = "Queue or send directly, reading aloud", icon = Icons.Text, onClick = { open("chats") })
                    }
                    Group {
                        Line(PAGES.getValue("tell"), detail = "Completed responses and approvals", icon = Icons.Bell, onClick = { open("tell") })
                        Line(PAGES.getValue("safe"), detail = "App lock and stored data", icon = Icons.Finger, onClick = { open("safe") })
                    }
                    val newer = newerUnseen(app)
                    Group { Line(PAGES.getValue("about"), detail = if (newer) "Update available" else null, icon = Icons.Info, onClick = { open("about") }, end = if (newer) ({ NewerDot() }) else null) }
                }
            }
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(8.dp))
        }
    }
}

/** What is on this phone, in a few words. */
@Composable
private fun modelsWords(app: Hub): String {
    val own = app.phone.shelf.own.collectAsStateWithLifecycle().value.size
    val keys = app.phone.keys.all.collectAsStateWithLifecycle().value.size
    return listOfNotNull(
        if (own == 1) "1 model on this phone" else if (own > 1) "$own models on this phone" else null,
        if (keys == 1) "1 key" else if (keys > 1) "$keys keys" else null,
    ).joinToString(", ").ifEmpty { "Run locally or use a provider" }
}

/** One of a few, all in sight. */
@Composable
fun <T> Several(title: String, all: List<Pair<T, String>>, now: T, detail: String? = null, onPick: (T) -> Unit) = Column(Modifier.fillMaxWidth().background(look.card).padding(16.dp, 12.dp)) {
    val feel = touch
    Words(title, style = Type.row)
    if (detail != null) Words(detail, style = Type.note, color = look.soft)
    val style = Type.button.copy(fontSize = Type.small.fontSize)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.padding(top = 10.dp).fillMaxWidth()) {
        // No word is ever broken: with large letters they stand two and two.
        val widest = with(LocalDensity.current) { all.flatMap { it.second.split(' ') }.maxOf { measurer.measure(it, style).size.width }.toDp() + 14.dp }
        val across = if ((widest + 6.dp) * all.size - 6.dp <= maxWidth) all.size else 2
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(6.dp)) {
            all.chunked(across).forEach { line ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(6.dp)) {
                    line.forEach { (value, name) ->
                        val on = value == now
                        Box(
                            Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(Soft).background(if (on) look.blueWash else look.raised)
                                .selectable(on, role = Role.RadioButton) { if (!on) { feel.tick(); onPick(value) } }.padding(6.dp),
                            Alignment.Center,
                        ) {
                            Words(name, style = style, color = if (on) look.blue else look.ink, align = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

/** The corner of a message, a button, the message box and its own button in the drawing. */
private class Drawn(val value: String, val name: String, val message: Int, val button: Int, val box: Int, val send: Int)

private val DRAWN = listOf(Drawn("boxy", "Boxy", 2, 2, 3, 2), Drawn("mixed", "Mixed", 5, 9, 3, 2), Drawn("round", "Round", 6, 9, 9, 9))

@Composable
private fun CornersRow(now: String, onPick: (String) -> Unit) = Column(Modifier.fillMaxWidth().background(look.card).padding(16.dp, 12.dp)) {
    val feel = touch
    Words("Corners", style = Type.row)
    Words("How round buttons, cards and boxes are", style = Type.note, color = look.soft)
    Row(Modifier.padding(top = 10.dp).fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
        DRAWN.forEach { one ->
            val on = Corners.of(one.value) === Corners.of(now)
            Column(
                Modifier.weight(1f).clip(SmallBox).selectable(on, role = Role.RadioButton) { if (!on) { feel.tick(); onPick(one.value) } }.padding(bottom = 6.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                Column(Modifier.fillMaxWidth().boxed(look.page, if (on) look.blueFill else look.line, SmallBox).padding(10.dp), Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.align(Alignment.End).size(44.dp, 14.dp).clip(RoundedCornerShape(one.message.dp)).background(look.raised))
                    Box(Modifier.size(32.dp, 12.dp).clip(RoundedCornerShape(one.button.dp)).background(look.faint))
                    Box(Modifier.fillMaxWidth().height(18.dp).boxed(look.raised, look.line, RoundedCornerShape(one.box.dp)).padding(3.dp), Alignment.CenterEnd) {
                        Box(Modifier.size(12.dp).clip(RoundedCornerShape(one.send.dp)).background(look.ink))
                    }
                }
                Words(one.name, style = Type.button.copy(fontSize = Type.small.fontSize), color = if (on) look.blue else look.ink, lines = 1)
            }
        }
    }
}

@Composable
private fun LookPage(app: Hub, settings: Settings) {
    Group {
        Several("Theme", listOf("system" to "System", "dark" to "Dark", "light" to "Light"), settings.look) { value -> app.set { it.copy(look = value) } }
        CornersRow(settings.corners) { value -> app.set { it.copy(corners = value) } }
        SwitchLine("Vibration", settings.haptics, { on -> app.set { it.copy(haptics = on) } }, "Haptic feedback for actions", Icons.Vibrate)
    }
    Group(title = "Code") {
        SwitchLine("Wrap long lines", settings.wrapCode, { on -> app.set { it.copy(wrapCode = on) } }, "When off, code scrolls horizontally", Icons.Wrap)
        Several("Font size", listOf(11 to "Small", 13 to "Normal", 15 to "Large", 18 to "Larger"), settings.codeSize) { value -> app.set { it.copy(codeSize = value) } }
    }
    Box(Modifier.fillMaxWidth()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalReading provides Reading(settings.wrapCode, settings.codeSize)) {
            CodeBox("fun hello(name: String) {\n    // It looks like this.\n    println(\"Hello, \$name! There are \${name.length} letters in your name.\")\n}", "kotlin")
        }
    }
}

@Composable
private fun TabsPage(app: Hub, settings: Settings) {
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    val chosen = Tabs.usable(settings.tabs)
    val rest = Tabs.ALL.filter { it !in chosen }
    val feel = touch
    fun keep(tabs: List<String>) = app.set { it.copy(tabs = tabs) }
    Group(title = "Visible tabs", note = "Keep at least two. Swipe along the tab bar to switch.", modifier = Modifier.animateContentSize()) {
        chosen.forEachIndexed { i, tab ->
            Line(tabName(tab), icon = tabIcon(tab), end = {
                IconButton(Icons.ArrowUp, "Move ${tabName(tab)} forward", { feel.tick(); keep(chosen.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0, color = look.soft)
                IconButton(Icons.ArrowDown, "Move ${tabName(tab)} back", { feel.tick(); keep(chosen.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < chosen.lastIndex, color = look.soft)
                IconButton(Icons.Cross, "Remove ${tabName(tab)}", { feel.tick(); keep(chosen - tab) }, enabled = chosen.size > Tabs.FEWEST, color = look.soft)
            })
        }
    }
    if (rest.isNotEmpty()) Group(title = "Hidden tabs") {
        rest.forEach { tab -> Line(tabName(tab), icon = tabIcon(tab), value = "", onClick = { feel.tick(); keep(chosen + tab) }, end = { Sign(Icons.Plus, color = look.blue) }) }
    }
    Group(title = "On startup") {
        val box = rememberAnchor()
        Line("Start tab", value = settings.first?.let(::tabName) ?: "Last opened tab", modifier = Modifier.anchor(box), onClick = {
            app.stage.open { layer ->
                Window(layer, box.bounds, 220.dp, "Start tab") {
                    (listOf(null) + if (linked) Tabs.ALL else Tabs.ALONE).forEach { tab ->
                        WindowRow(tab?.let(::tabName) ?: "Last opened tab", { feel.tick(); app.set { it.copy(first = tab) }; layer.close() }, icon = tab?.let(::tabIcon) ?: Icons.Clock, chosen = settings.first == tab)
                    }
                }
            }
        })
    }
    Group { SwitchLine("Hide the tab bar in chats", settings.roomyChats, { on -> app.set { it.copy(roomyChats = on) } }, "More space for the chat. Back and the menu still work.", Icons.Expand) }
}

@Composable
private fun ChatsPage(app: Hub, settings: Settings) {
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val linked = remote != null
    Group(title = "Messages sent during a response") {
        Several(
            "Default action", listOf(false to "Queue", true to "Send directly"), settings.sendAtOnce,
            (if (settings.sendAtOnce) "Interrupts the response and sends your message." else "Holds your message until the response finishes.") + " Hold Send to use the other option once.",
        ) { value -> app.set { it.copy(sendAtOnce = value) } }
    }
    if (linked) Group(title = "Rewind") {
        Several("File changes", listOf("ask" to "Ask", "undo" to "Undo", "keep" to "Keep"), settings.rewindFiles, "Rewind is available below your messages in Code.") { value -> app.set { it.copy(rewindFiles = value) } }
    }
    Group(title = "After a response") {
        SwitchLine("Suggest replies", settings.suggest, { on -> app.set { it.copy(suggest = on) } }, "Shows a one-tap reply when a response ends with an offer", Icons.Spark)
    }
    Group(title = "Read aloud") {
        SwitchLine("Read responses aloud", settings.aloud, { on -> readAlways(app, on) }, "New responses are read as they're written", Icons.Speaker)
    }
    val shelf = app.phone.shelf
    val natural by shelf.voice.collectAsStateWithLifecycle()
    val coming = shelf.fetches.collectAsStateWithLifecycle().value.firstOrNull { it.id == Shelf.VOICE_ID }
    val able = app.phone.talker.able
    val far = linked && settings.mouth == "computer"
    if (linked || able) Group(title = "Voice", note = "Without the natural voice, responses are read by the voice built into Android.".takeIf { able && !natural && coming == null && !far }) {
        if (linked) Several("Voice source", listOf("computer" to "${app.worker(true)}", "phone" to "This phone"), settings.mouth, "${app.worker(true)}'s natural voice, with this phone's voice as a fallback.") { value -> app.set { it.copy(mouth = value) } }
        if (far || natural && able) Line("Voice", detail = "Preview and choose a voice", icon = Icons.Speaker, enabled = !far || remote?.mayWrite == true, onClick = { app.stage.open { VoicesSheet(app, it, far) } })
        if (coming != null) FetchRow(app, coming)
        else if (natural && able) Line("Natural voice on this phone", detail = if (app.phone.talker.slow) "This phone is currently too slow for it, so Android's voice is used." else "Works offline, 31 languages, ${Shelf.gigabytes(Shelf.VOICE.size)}", icon = Icons.Download, end = {
            IconButton(Icons.Bin, "Delete the natural voice", { app.stage.open { Question(it, "Delete the natural voice?", "You can download it again at any time.", "Delete", { Speaker.stop(); shelf.removeVoice() }, warn = true) } }, color = look.soft, iconSize = 18.dp)
        })
        else if (able) Line("Natural voice", detail = "Runs on this phone, works offline, 31 languages", icon = Icons.Download, value = Shelf.gigabytes(Shelf.VOICE.size), onClick = { bringVoice(app) })
    }
    val phoneCan = remember { Build.VERSION.SDK_INT >= 31 && android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
    // Where the phone can't do it without sending speech to somebody, there is nothing to choose.
    if (!linked) Group(title = "Voice input") {
        Line(if (phoneCan) "Speech recognition on this phone" else "Speech recognition unavailable", detail = if (phoneCan) "Processed on this phone only." else "Only online recognition is available, which Taude doesn't use. Use a linked computer instead.", icon = if (phoneCan) Icons.Mic else Icons.MicOff)
    } else if (phoneCan) Group(title = "Voice input") {
        Several("Recognized by", listOf("computer" to "${app.worker(true)}", "phone" to "This phone"), settings.ears, "Audio never leaves your own devices.") { value -> app.set { it.copy(ears = value) } }
    } else Group(title = "Voice input") {
        Line("Speech recognition on ${app.worker()}", detail = "Audio is sent there encrypted and nowhere else.", icon = Icons.Mic)
    }
}

/** The natural voices on the computer. Each one can be heard first; none ever starts by itself. */
@Composable
private fun VoicesSheet(app: Hub, layer: Layer, far: Boolean) {
    val context = LocalContext.current
    val settings by app.settings.collectAsStateWithLifecycle()
    var voices by remember { mutableStateOf<List<NaturalVoice>?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            voices = if (far) app.remote.value?.voices(fresh = true).orEmpty() else Talker.VOICES
        } catch (no: IOException) {
            wrong = no.message
        }
    }
    DisposableEffect(Unit) { onDispose { if (Speaker.now?.startsWith(SAMPLE) == true) Speaker.stop() } }
    Sheet(layer, "Voice") {
        val there = voices
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(20.dp)) {
            when {
                wrong != null -> Words(wrong.orEmpty(), Modifier.padding(8.dp), Type.small, look.soft)
                there == null -> Words("Loading voices", Modifier.padding(8.dp), Type.small, look.soft)
                there.isEmpty() -> Words("Your computer has no natural voice yet. Download one there in Settings > Voice. Until then, this phone's voice is used.", Modifier.padding(8.dp), Type.small, look.soft)
                else -> {
                    val now = if (far) there.firstOrNull { it.id == settings.voice } ?: there.first() else Talker.pick(settings.voice)
                    there.groupBy { it.english }.forEach { (english, some) ->
                        Group(title = if (english) "English" else "31 languages, including English") {
                            some.forEach { voice ->
                                val sample = SAMPLE + voice.id
                                val playing = Speaker.now == sample
                                Line(voice.name, detail = if (voice.woman) "Female" else "Male", onClick = { app.set { it.copy(voice = voice.id) } }, end = {
                                    if (voice == now) Sign(Icons.Tick, Modifier.semantics { contentDescription = "Selected" }, look.blue, 18.dp)
                                    IconButton(if (playing) Icons.Pause else Icons.Play, if (playing) "Stop" else "Preview ${voice.name}", {
                                        Speaker.toggle(app, context, sample, "The tests pass now, and the total is right again. What should we do next?", voice.id)
                                    }, color = if (playing) look.blue else look.soft)
                                })
                            }
                        }
                    }
                }
            }
        }
        SheetEnd()
    }
}

private const val SAMPLE = "voice-"

/** Downloads the natural voice. It waits for Wi-Fi, unless it may use mobile data. */
fun bringVoice(app: Hub) {
    val phone = app.phone
    phone.shelf.getVoice()
    if (phone.network.value == Net.COSTLY) app.stage.say("Waiting for Wi-Fi", "Use mobile data") { phone.shelf.getVoice(anyNet = true) }
    else app.stage.say("The natural voice is downloading")
}

@Composable
private fun TellPage(app: Hub, settings: Settings) {
    val context = LocalContext.current
    var may by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        may = it
        if (!it) context.startActivity(Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, context.packageName))
    }
    // It may have been changed in the phone's own settings meanwhile.
    LifecycleResumeEffect(Unit) {
        may = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    if (!may) Column(Modifier.fillMaxWidth().boxed(look.card, look.line).padding(14.dp)) {
        Words("Notifications are turned off for Taude.", style = Type.small)
        WideButton("Allow", { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.padding(top = 12.dp), Look3.MAIN, height = 44.dp)
    }
    Group(note = if (linked) "Taude stays connected only while something is running. Notifications don't pass through any third-party server." else null) {
        if (linked) SwitchLine("Approval requests", settings.tellAsk, { on -> app.set { it.copy(tellAsk = on) } }, "When a step needs your approval", Icons.Shield, may)
        SwitchLine("Completed responses", settings.tellDone, { on -> app.set { it.copy(tellDone = on) } }, "Only when Taude is not open", Icons.Tick, may)
        if (linked) SwitchLine("Stay connected", settings.stayConnected, { on -> app.set { it.copy(stayConnected = on) } }, "Also notifies you about work started on the computer. Uses more battery.", Icons.Wifi, may)
    }
}

@Composable
private fun SafePage(app: Hub) {
    Group { Line(PAGES.getValue("lock"), detail = "PIN, password or fingerprint", icon = Icons.Finger, value = lockWords(app), onClick = { app.go(Place(app.places.value.now.tab, Place.SETTINGS, "lock")) }) }
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    val own = app.here.home.collectAsStateWithLifecycle().value.threads.size
    if (own > 0) Group(note = "These chats are stored only on this phone and aren't backed up.") {
        Line("Delete the chats on this phone", icon = Icons.Bin, value = "$own", color = look.warn, onClick = {
            app.stage.open { Question(it, "Delete every chat on this phone?", "Including archived chats. " + (if (linked) "Those on ${app.worker()} are kept. " else "") + "This can't be undone.", "Delete all", { app.act { app.here.clear(); app.stage.say("Deleted") } }, warn = true) }
        })
    }
    if (linked) Group(note = "Chats with ${app.worker()} stay there. Only the copies on this phone are cleared.") {
        Line("Delete copies on this phone", icon = Icons.Eraser, value = "", onClick = {
            app.stage.open { Question(it, "Delete the copies?", "Chats and images are downloaded again when you open them.", "Delete", { app.act { app.clearCopies() } }, warn = true) }
        })
    }
    Words((if (linked) "Everything between this phone and ${app.worker()} is end-to-end encrypted. " else "") + "Chats with models on this phone stay on it, except for web searches you allow. API keys and drafts are stored encrypted and never backed up.", Modifier.padding(horizontal = 8.dp), Type.small, look.soft)
}

@Composable
private fun AboutPage(app: Hub) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Mascot("idle", 85.dp, restAfterMs = 30_000)
        Words("Taude", Modifier.padding(top = 14.dp), Type.big)
        Words("Version ${BuildConfig.VERSION_NAME}", style = Type.small, color = look.soft)
    }
    NewerLines(app)
    Group {
        Line("Source code", detail = "github.com/imkindlabs/Taude, under the AGPL-3.0 licence", icon = Icons.Code, onClick = { openLink(context, "https://github.com/imkindlabs/Taude") })
        Line("Report a problem", detail = "Opens the issues on GitHub", icon = Icons.Pencil, onClick = { openLink(context, "https://github.com/imkindlabs/Taude/issues/new/choose") })
        Line("Built on Unsloth", detail = "The desktop app is based on Unsloth Desktop by the Unsloth team.", icon = Icons.Fork, onClick = { openLink(context, "https://github.com/unslothai/unsloth") })
    }
    fun licence(vararg names: String): () -> Unit = {
        app.stage.open { layer ->
            val words = remember { names.joinToString("\n\n\n") { name -> context.assets.open("licences/$name.txt").bufferedReader().use { it.readText().trim() } } }
            Sheet(layer, "Licence", full = true) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) { Words(words, style = Type.small, color = look.soft) }
                SheetEnd()
            }
        }
    }
    Group(title = "Third-party software") {
        app.phone.engineIs?.let { Line("llama.cpp", detail = "Runs the models on this phone, under the MIT licence. Version $it", icon = Icons.Chip, onClick = licence("llama")) }
        if (app.phone.talker.able) Line("audio.cpp", detail = "Runs the natural voice, Supertonic from Supertone, on this phone. Under the Apache Licence 2.0", icon = Icons.Speaker, onClick = licence("voice"))
        Line("Fonts", detail = "Geist and Fira Code, under the SIL Open Font Licence 1.1", icon = Icons.Text, onClick = licence("geist", "fira_code"))
        Line("Icons", detail = "Hugeicons, under the MIT licence", icon = Icons.Palette, onClick = licence("hugeicons"))
        Line("Cloud machine connection", detail = "JSch, under a BSD licence, and Bouncy Castle, under the MIT licence", icon = Icons.Server, onClick = licence("ssh"))
        Line("Direct connection", detail = "iroh from n0, under the MIT licence", icon = Icons.Link, onClick = licence("iroh"))
        Line("Libraries", detail = "Kotlin, Jetpack Compose, OkHttp, ZXing and JNA, under the Apache Licence 2.0", icon = Icons.Box, onClick = licence("apache"))
    }
}
