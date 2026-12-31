// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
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
import androidx.biometric.BiometricManager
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
import java.io.IOException

private val PAGES = mapOf("look" to "Look and feel", "tabs" to "Tabs", "chats" to "Writing and reading", "tell" to "Notifications", "you" to "Instructions and memory", "web" to "Web search", "safe" to "Privacy", "about" to "About Taude")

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
                "safe" -> SafePage(app, settings)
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
                        Line(PAGES.getValue("look"), detail = "Light or dark, vibration, letters in code", icon = Icons.Palette, onClick = { open("look") })
                        Line(PAGES.getValue("tabs"), detail = if (computer != null) "Which ones, and in what order" else "Which one opens first", icon = Icons.Tabs, onClick = { open("tabs") })
                        Line(settingsTitle(app, "you").orEmpty(), detail = "What the model should know about you", icon = Icons.Brain, onClick = { open("you") })
                        Line(PAGES.getValue("web"), detail = "Who searches, and in which chats", icon = Icons.Globe, onClick = { open("web") })
                        Line(PAGES.getValue("chats"), detail = "Queue or send directly, reading aloud", icon = Icons.Text, onClick = { open("chats") })
                    }
                    Group {
                        Line(PAGES.getValue("tell"), detail = "When something is done or needs you", icon = Icons.Bell, onClick = { open("tell") })
                        Line(PAGES.getValue("safe"), detail = "Lock the app, delete what is kept here", icon = Icons.Finger, onClick = { open("safe") })
                    }
                    Group { Line(PAGES.getValue("about"), icon = Icons.Info, onClick = { open("about") }) }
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
    ).joinToString(", ").ifEmpty { "Run one on this phone, or use a company's" }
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
                            Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(SmallBox).background(if (on) look.blueWash else look.raised)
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

@Composable
private fun LookPage(app: Hub, settings: Settings) {
    Group {
        Several("Colours", listOf("system" to "Like the phone", "dark" to "Dark", "light" to "Light"), settings.look) { value -> app.set { it.copy(look = value) } }
        SwitchLine("Vibration", settings.haptics, { on -> app.set { it.copy(haptics = on) } }, "Small ticks when something moves or is sent", Icons.Vibrate)
    }
    Group(title = "Code") {
        SwitchLine("Wrap long lines", settings.wrapCode, { on -> app.set { it.copy(wrapCode = on) } }, "Otherwise they move sideways", Icons.Wrap)
        Several("Size of letters", listOf(11 to "Small", 13 to "Normal", 15 to "Large", 18 to "Larger"), settings.codeSize) { value -> app.set { it.copy(codeSize = value) } }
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
    Group(title = "In the bar", note = "At least two stay. Slide along the bar to go through them.", modifier = Modifier.animateContentSize()) {
        chosen.forEachIndexed { i, tab ->
            Line(tabName(tab), icon = tabIcon(tab), end = {
                IconButton(Icons.ArrowUp, "Move ${tabName(tab)} forward", { feel.tick(); keep(chosen.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0, color = look.soft)
                IconButton(Icons.ArrowDown, "Move ${tabName(tab)} back", { feel.tick(); keep(chosen.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < chosen.lastIndex, color = look.soft)
                IconButton(Icons.Cross, "Take ${tabName(tab)} away", { feel.tick(); keep(chosen - tab) }, enabled = chosen.size > Tabs.FEWEST, color = look.soft)
            })
        }
    }
    if (rest.isNotEmpty()) Group(title = "Not in the bar") {
        rest.forEach { tab -> Line(tabName(tab), icon = tabIcon(tab), value = "", onClick = { feel.tick(); keep(chosen + tab) }, end = { Sign(Icons.Plus, color = look.blue) }) }
    }
    Group(title = "When Taude starts") {
        val box = rememberAnchor()
        Line("Open", value = settings.first?.let(::tabName) ?: "Where I left it", modifier = Modifier.anchor(box), onClick = {
            app.stage.open { layer ->
                Window(layer, box.bounds, 220.dp, "What opens first") {
                    (listOf(null) + if (linked) Tabs.ALL else Tabs.ALONE).forEach { tab ->
                        WindowRow(tab?.let(::tabName) ?: "Where I left it", { feel.tick(); app.set { it.copy(first = tab) }; layer.close() }, icon = tab?.let(::tabIcon) ?: Icons.Clock, chosen = settings.first == tab)
                    }
                }
            }
        })
    }
    Group { SwitchLine("Hide the bar in a chat", settings.roomyChats, { on -> app.set { it.copy(roomyChats = on) } }, "More room to read. Back and the menu still work.", Icons.Expand) }
}

@Composable
private fun ChatsPage(app: Hub, settings: Settings) {
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val linked = remote != null
    Group(title = "When the model is still answering") {
        Several(
            "Send a message", listOf(false to "Queue", true to "Send directly"), settings.sendAtOnce,
            (if (settings.sendAtOnce) "The answer stops and your message goes first." else "Your message waits until the answer is finished.") + " Hold Send to do the other one once.",
        ) { value -> app.set { it.copy(sendAtOnce = value) } }
    }
    if (linked) Group(title = "Going back to an earlier message") {
        Several("Files changed since", listOf("ask" to "Ask me", "undo" to "Undo", "keep" to "Keep"), settings.rewindFiles, "Rewind stands under your messages in Code.") { value -> app.set { it.copy(rewindFiles = value) } }
    }
    Group(title = "After an answer") {
        SwitchLine("Offer what to say next", settings.suggest, { on -> app.set { it.copy(suggest = on) } }, "When it ends with an offer, one tap says yes", Icons.Spark)
    }
    if (linked) Group(title = "Reading aloud") {
        Several("Who reads", listOf("computer" to "${app.worker(true)}", "phone" to "This phone"), settings.mouth, "${app.worker(true)}'s voice sounds natural. The phone reads whenever that one can't.") { value -> app.set { it.copy(mouth = value) } }
        if (settings.mouth == "computer") Line("Voice", detail = "Pick one, or listen to them first", icon = Icons.Speaker, enabled = remote?.mayWrite == true, onClick = { app.stage.open { VoicesSheet(app, it) } })
    }
    val phoneCan = remember { Build.VERSION.SDK_INT >= 31 && android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
    // Where the phone can't do it without sending speech to somebody, there is nothing to choose.
    if (!linked) Group(title = "Speaking") {
        Line(if (phoneCan) "This phone listens" else "This phone can't write down speech", detail = if (phoneCan) "By itself. What you say is sent to nobody." else "It could only send it to a company. A linked computer can listen instead.", icon = if (phoneCan) Icons.Mic else Icons.MicOff)
    } else if (phoneCan) Group(title = "Speaking") {
        Several("Who listens", listOf("computer" to "${app.worker(true)}", "phone" to "This phone"), settings.ears, "Either way nothing leaves your own devices.") { value -> app.set { it.copy(ears = value) } }
    } else Group(title = "Speaking") {
        Line("${app.worker(true)} listens", detail = "What you say goes there, sealed, and nowhere else.", icon = Icons.Mic)
    }
}

/** The natural voices on the computer. Each one can be heard first; none ever starts by itself. */
@Composable
private fun VoicesSheet(app: Hub, layer: Layer) {
    val context = LocalContext.current
    val settings by app.settings.collectAsStateWithLifecycle()
    var voices by remember { mutableStateOf<List<NaturalVoice>?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            voices = app.remote.value?.voices(fresh = true).orEmpty()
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
                there == null -> Words("Asking ${app.worker()}", Modifier.padding(8.dp), Type.small, look.soft)
                there.isEmpty() -> Words("Your computer has no natural voice yet. Download one there: Settings, then Voice. Until then this phone reads with its own.", Modifier.padding(8.dp), Type.small, look.soft)
                else -> {
                    val now = there.firstOrNull { it.id == settings.voice } ?: there.first()
                    there.groupBy { it.english }.forEach { (english, some) ->
                        Group(title = if (english) "English" else "31 languages, English too") {
                            some.forEach { voice ->
                                val sample = SAMPLE + voice.id
                                val playing = Speaker.now == sample
                                Line(voice.name, detail = if (voice.woman) "Woman" else "Man", onClick = { app.set { it.copy(voice = voice.id) } }, end = {
                                    if (voice == now) Sign(Icons.Tick, Modifier.semantics { contentDescription = "Chosen" }, look.blue, 18.dp)
                                    IconButton(if (playing) Icons.Pause else Icons.Play, if (playing) "Stop" else "Listen to ${voice.name}", {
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
        Words("Your phone doesn't let Taude notify you yet.", style = Type.small)
        WideButton("Allow", { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.padding(top = 12.dp), Look3.MAIN, height = 44.dp)
    }
    Group(note = if (linked) "Taude stays connected while something runs, and lets go when it is done. Nothing goes through a company's servers." else null) {
        if (linked) SwitchLine("When something needs you", settings.tellAsk, { on -> app.set { it.copy(tellAsk = on) } }, "A question before a risky step", Icons.Shield, may)
        SwitchLine("When an answer is done", settings.tellDone, { on -> app.set { it.copy(tellDone = on) } }, "Only when Taude is not open", Icons.Tick, may)
        if (linked) SwitchLine("Stay connected all the time", settings.stayConnected, { on -> app.set { it.copy(stayConnected = on) } }, "Also hears of work you started on the computer. Uses more battery.", Icons.Wifi, may)
    }
}

@Composable
private fun SafePage(app: Hub, settings: Settings) {
    val context = LocalContext.current
    val can = remember { BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS }
    Group(note = if (can) "While this is on, notifications say that something is waiting, but not what." else "Set a screen lock on your phone first.") {
        SwitchLine("Lock Taude", settings.lock, { on -> app.set { it.copy(lock = on) } }, "Asks for your finger, face or code when you were away for a minute", Icons.Finger, can)
    }
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    val own = app.here.home.collectAsStateWithLifecycle().value.threads.size
    if (own > 0) Group(note = "These chats are kept only on this phone, and they are in no backup.") {
        Line("Delete the chats on this phone", icon = Icons.Bin, value = "$own", color = look.warn, onClick = {
            app.stage.open { Question(it, "Delete every chat on this phone?", "Archived ones too. " + (if (linked) "Those on ${app.worker()} stay. " else "") + "This can't be undone.", "Delete all", { app.act { app.here.clear(); app.stage.say("Deleted") } }, warn = true) }
        })
    }
    if (linked) Group(note = "Chats with ${app.worker()} stay there. This only clears the copies on this phone.") {
        Line("Delete copies on this phone", icon = Icons.Eraser, value = "", onClick = {
            app.stage.open { Question(it, "Delete the copies?", "Chats and pictures you looked at load again the next time.", "Delete", { app.act { app.clearCopies() } }, warn = true) }
        })
    }
    Words((if (linked) "Everything between this phone and ${app.worker()} is sealed with a key only the two of them have. " else "") + "What a model on this phone reads and writes never leaves it, except for what it searches the web for when you let it. API keys and unsent messages are kept in this phone's own safe and never go into a backup.", Modifier.padding(horizontal = 8.dp), Type.small, look.soft)
}

@Composable
private fun AboutPage(app: Hub) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Mascot("idle", 85.dp, restAfterMs = 30_000)
        Words("Taude", Modifier.padding(top = 14.dp), Type.big)
        Words("Version ${BuildConfig.VERSION_NAME}", style = Type.small, color = look.soft)
    }
    Group {
        Line("Free and open", detail = "Anyone may read, change and share the code, under the AGPL 3.0 licence.", icon = Icons.Code)
        Line("Built on Unsloth", detail = "The app on your computer began as Unsloth Desktop, by the Unsloth team.", icon = Icons.Fork, onClick = { openLink(context, "https://github.com/unslothai/unsloth") })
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
    Group(title = "Also in here") {
        app.phone.engineIs?.let { Line("llama.cpp", detail = "Runs the models on this phone, under the MIT licence. Version $it", icon = Icons.Chip, onClick = licence("llama")) }
        Line("Letters", detail = "Geist and Fira Code, under the SIL Open Font Licence 1.1", icon = Icons.Text, onClick = licence("geist", "fira_code"))
        Line("Signs", detail = "Hugeicons, under the MIT licence", icon = Icons.Palette, onClick = licence("hugeicons"))
        Line("Way to cloud machines", detail = "JSch, under a BSD licence, and Bouncy Castle, under the MIT licence", icon = Icons.Server, onClick = licence("ssh"))
        Line("Building blocks", detail = "Kotlin, Jetpack Compose, OkHttp and ZXing, under the Apache Licence 2.0", icon = Icons.Box, onClick = licence("apache"))
    }
}
