// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import kotlinx.serialization.json.put
import app.taude.data.body
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.allCaps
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taude.BuildConfig
import app.taude.Hub
import app.taude.data.Age
import app.taude.data.Clips
import app.taude.data.Machine
import app.taude.data.Model
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.ageOf
import app.taude.data.machine
import app.taude.line.LinkCode
import app.taude.line.NearComputer
import app.taude.line.NotLinked
import app.taude.line.NotLinkedNear
import app.taude.line.NotReached
import app.taude.line.Refused
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a phone may do on a computer, in words. */
fun levelWords(level: String) = when (level) {
    "watch" -> "View only"
    "full" -> "Chat, load models and edit projects"
    else -> "Chat and answer questions"
}

// --- The Computer page ---------------------------------------------------------------------------------

@Composable
fun ComputerPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = remote ?: return LinkPage(app)
    val computer by source.computer.collectAsStateWithLifecycle()
    val models by source.models.collectAsStateWithLifecycle()
    val me by source.me.collectAsStateWithLifecycle()
    val starting by app.starting.collectAsStateWithLifecycle()
    val reach = reachNow()
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    var machine by remember(source) { mutableStateOf(source.lastMachine) }
    var fresh by remember(source) { mutableStateOf(false) }
    // Whether the list of models has come from the computer yet, and is not just empty.
    var listed by remember(source) { mutableStateOf(false) }
    val life = LocalLifecycleOwner.current
    LaunchedEffect(source, reach) {
        if (reach != Reach.HERE) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            listed = runCatching { source.refreshModels() }.isSuccess || listed
            var turn = 0
            while (true) {
                // A server of one's own may be started or stopped meanwhile.
                if (++turn % 4 == 0) runCatching { source.refreshModels() }
                runCatching { source.machine() }.getOrNull()?.let {
                    machine = it
                    if (!fresh) source.keepMachine(it)
                    fresh = true
                }
                delay(3000)
            }
        }
    }
    // Each computer's page is read from its top.
    val scroll = remember(source) { ScrollState(0) }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = under + 8.dp),
        Arrangement.spacedBy(20.dp),
    ) {
        AwayNote(app)
        me?.takeIf { reach == Reach.HERE }?.let { now ->
            // Nobody sits at a rented machine. This app brings its Taude along.
            AgeNote(computer.name, ageOf(now.version, BuildConfig.VERSION_NAME), source.way?.let { way -> { app.stage.open { CloudSheet(app, it, renew = way.berth.spot) } } })
        }
        val running = me?.model ?: models.now
        // A server of one's own runs beside Taude and not inside it.
        val own = if (running?.id != null) null else models.models.filter { it.near }.let { near -> near.firstOrNull { it.state == "on" } ?: near.firstOrNull { it.state == "starting" } }
        Group(title = "Current model") {
            Row(Modifier.fillMaxWidth().background(look.card).heightIn(min = 72.dp).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val load = starting
                Mascot(if (load != null || reach == Reach.HERE && own?.state == "starting") "work" else if ((running?.id != null || own != null) && reach == Reach.HERE) "idle" else "sleep", 40.dp, moving = reach == Reach.HERE, restAfterMs = 30_000)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Words(
                        when {
                            load != null -> "Loading ${modelName(load.name.ifBlank { load.id })}"
                            running?.id != null -> modelName(running.name ?: running.id)
                            reach == Reach.LOOKING -> "Connecting"
                            reach == Reach.REFUSED -> "Rejected this phone"
                            reach != Reach.HERE -> "Can't be reached"
                            own != null -> (if (own.state == "starting") "Loading " else "") + modelName(own.name)
                            else -> "No model loaded"
                        },
                        style = Type.row, lines = 2,
                    )
                    val context = (running?.context ?: own?.context?.takeIf { reach == Reach.HERE && own.state == "on" })?.takeIf { load == null }
                    val detail = when {
                        load != null -> "This can take a minute"
                        context != null -> "${thousands(context)} token context"
                        running?.id != null -> "Ready"
                        reach != Reach.HERE -> null
                        own != null -> if (own.state == "starting") "This can take a minute" else "Ready"
                        models.models.any { it.from == null } -> if (source.mayAll) "Select a model below to load it" else "Load a model on your computer"
                        source.way != null -> if (models.models.isEmpty()) "Add a model with an API key below" else "Uses models with an API key"
                        listed -> "Download a model on your computer to load it from here"
                        else -> null
                    }
                    if (detail != null) Words(detail, style = Type.note, color = look.soft)
                }
                if (running?.id != null && source.mayAll && load == null) WideButton("Unload", {
                    app.stage.open { Question(it, "Unload the model?", "Frees memory on the computer. Active responses are stopped.", "Unload", { app.act { source.unload() } }) }
                }, height = 40.dp, enabled = reach == Reach.HERE)
            }
        }
        ClipGroup(app, source, computer.name, enabled = reach == Reach.HERE)
        val sites = sitesNow(app, on = reach == Reach.HERE, everyMs = 6_000).orEmpty()
        if (sites.isNotEmpty()) Group(title = "Websites") {
            val home = homeNow()
            sites.forEach { SiteRow(app, it, home) }
        }
        machine?.takeIf { reach == Reach.HERE || reach == Reach.LOOKING }?.let { now ->
            Group(Modifier.dim(fresh, 0.5f), title = "Status") {
                now.cards.forEach { card ->
                    Gauge(card.name.removePrefix("NVIDIA "), card.used ?: 0.0, card.total, listOfNotNull(card.busy?.let { "${it.roundToInt()} % usage" }, card.heat?.let { "${it.roundToInt()} °C" }).joinToString(" · ").ifBlank { null })
                }
                Gauge("Memory", now.memory.used, now.memory.total, now.app?.let { "Taude uses %.1f GB".format(it) })
                now.disk?.let { Gauge("Disk", it.total - it.free, it.total, "%.0f GB free".format(it.free)) }
            }
        }
        // What ran there when it was last seen says nothing about now.
        val known = Modifier.dim(reach == Reach.HERE, 0.5f)
        val here = models.models.filter { it.from == null }
        if (here.isNotEmpty()) Group(known, title = "Models", note = if (source.mayAll) null else "This phone doesn't have permission to load models. You can change this on the computer in Settings > Linked devices.") {
            here.forEach { model ->
                Line(modelName(model.name.ifBlank { model.id }), detail = listOfNotNull(model.quant, if (model.sees) "image input" else null).joinToString(" · ").ifBlank { null },
                    onClick = if (!model.loaded && source.mayAll && starting == null && reach == Reach.HERE) ({ app.stage.open { StartModel(app, it, model) } }) else null,
                    start = { Logo(makerOf(model), modelName(model.name.ifBlank { model.id }), size = 30.dp) },
                    end = { if (model.loaded) Words("Loaded", style = Type.note, color = look.green) else if (starting?.id == model.id) Words("Loading", style = Type.note, color = look.soft) else if (source.mayAll) Words("Load", Modifier.dim(starting == null, 0.4f), style = Type.button.copy(fontSize = Type.small.fontSize), color = look.blue) })
            }
        }
        val (near, far) = models.models.filter { it.from != null }.partition { it.near }
        ConnectionList("Custom servers", near, known)
        if (source.way == null) ConnectionList("Connected with an API key", far, known) else {
            CloudKeys(app, source, far, enabled = reach == Reach.HERE)
            Group(title = "Your repositories") { GitHubLine(app, source, enabled = reach == Reach.HERE) }
        }
        Group(title = "Connection") {
            Line(me?.device?.name?.ifBlank { null } ?: "This phone", detail = levelWords(computer.level), icon = Icons.Phone, onClick = { app.stage.open { RenamePhone(it, source, me?.device?.name.orEmpty(), app) } })
            Line("Other computers", icon = Icons.Computer, onClick = { app.stage.open { ComputersSheet(app, it) } })
            Line("Remove link", icon = Icons.Link, color = look.warn, onClick = { askUnlink(app, source) })
        }
    }
}

/** Copied text, to the computer and back. Nothing is shown for a machine without a clipboard. */
@Composable
private fun ClipGroup(app: Hub, source: Remote, name: String, enabled: Boolean) {
    val clip by source.clip.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val there = clip ?: return
    if (!there.on) return Group(title = "Clipboard", note = "To share copied text, turn on clipboard sharing on the computer in Settings > Linked devices.") {
        Line("Clipboard sharing", icon = Icons.Copy, value = "Off")
    }
    Group(title = "Clipboard") {
        Line("Send to $name", detail = "Copies this phone's clipboard to the computer", icon = Icons.ArrowUp, enabled = enabled, value = "", onClick = { app.act { app.clips.send(source); app.stage.say("Sent to $name") } })
        Line("Get from $name", detail = "Copies the computer's clipboard to this phone", icon = Icons.ArrowDown, enabled = enabled, value = "", onClick = { app.act { app.clips.get(source); app.stage.say("Copied from $name") } })
        // Not every system tells when something was copied.
        if (there.mark != null) Several(
            "Sync", listOf(Clips.BY_HAND to "Manual", Clips.ASK to "Ask", Clips.ALONE to "Automatic"), settings.clip,
            when (settings.clip) {
                Clips.ASK -> "Offers new text from the computer while Taude is open on this phone."
                Clips.ALONE -> "Copies new text in both directions while Taude is open on this phone. If both have new text, you choose."
                else -> "Text is only copied when you use the buttons above."
            },
        ) { way -> app.clips.begin(); app.set { it.copy(clip = way) } }
    }
}

/** Two that are not equally new understand each other, but not in everything. */
@Composable
private fun AgeNote(computer: String, age: Age, update: (() -> Unit)?) {
    if (age == Age.SAME) return
    Row(Modifier.fillMaxWidth().padding(4.dp).boxed(look.card, look.line).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(Icons.Again, color = look.soft, size = 18.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Words(if (age == Age.OLDER) "$computer runs an older version of Taude" else "This app is older than Taude on $computer", style = Type.small)
            Words(if (age == Age.OLDER) (if (update != null) "Some features may not work until it is updated." else "Some features may not work until you update it there.") else "Some features may not work until you update the app.", style = Type.note, color = look.soft)
        }
        if (age == Age.OLDER && update != null) Tap("Update", onClick = update)
    }
}

@Composable
private fun ConnectionList(title: String, models: List<Model>, modifier: Modifier) {
    if (models.isEmpty()) return
    Group(modifier, title = title) {
        models.groupBy { it.from.orEmpty() }.forEach { (name, all) ->
            Line(name, detail = all.take(4).joinToString(", ") { modelName(it.name) }, start = { Logo(connectionMaker(all.first().kind) ?: makerOf(name), name, size = 30.dp) }, end = {
                when (all.first().state) {
                    "on" -> Words("Running", style = Type.note, color = look.green)
                    "starting" -> Words("Starting", style = Type.note, color = look.soft)
                    "off" -> Words("Off", style = Type.note, color = look.soft)
                }
            })
        }
    }
}

fun askUnlink(app: Hub, source: Remote) = app.stage.open {
    Question(
        it, "Remove the link to ${source.computer.value.name}?",
        if (source.way != null) "Removes this phone's key from the machine. Taude, your chats, projects and API keys stay there until you delete the machine." else "Your chats stay on the computer. Copies on this phone are deleted.",
        "Remove",
        { app.act { app.forget(source.computer.value, tellIt = true) } }, warn = true,
    )
}

@Composable
private fun RenamePhone(layer: Layer, source: Remote, now: String, app: Hub) {
    val name = remember { TextFieldState(now) }
    Question(layer, "Device name", "Shown in your computer's list of linked devices.", "Save", {
        app.act {
            source.call("PUT", "/api/linked/me", body { put("name", name.text.toString().trim()) })
            source.refreshMe()
        }
    }, enabled = name.text.isNotBlank()) { Field(name, "Name", Modifier.padding(top = 14.dp).fillMaxWidth()) }
}

/** As it says on the box: a machine of 2 GB shows a little less by itself. */
internal fun sold(gigabytes: Double): String = if (gigabytes < 4) "%s".format((gigabytes * 2).roundToInt() / 2.0).removeSuffix(".0") else "%.0f".format(gigabytes)

@Composable
private fun Gauge(name: String, used: Double, total: Double, note: String?) = Column(Modifier.fillMaxWidth().background(look.card).padding(16.dp, 12.dp)) {
    val share = if (total > 0) (used / total).toFloat() else 0f
    Row(Modifier.padding(bottom = 8.dp)) {
        Words(name, Modifier.weight(1f), Type.small, lines = 1)
        Words("%.1f of %s GB".format(used, sold(total)), style = Type.small, color = look.soft)
    }
    val shown by androidx.compose.animation.core.animateFloatAsState(share, androidx.compose.animation.core.tween(500), label = "gauge")
    Meter(shown, color = if (share > 0.95f) look.warn else look.blueFill)
    if (note != null) Words(note, Modifier.padding(top = 6.dp), Type.tiny, look.soft)
}

@Composable
fun ComputersSheet(app: Hub, layer: Layer) {
    val all by app.computers.collectAsStateWithLifecycle()
    val now by app.remote.collectAsStateWithLifecycle()
    val reach = now?.reach?.collectAsStateWithLifecycle()?.value
    Sheet(layer, "Computers") {
        Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(16.dp)) {
            Group {
                all.forEach { computer ->
                    val here = computer.id == now?.id
                    Line(computer.name, detail = if (here && reach == Reach.HERE) "Connected" else if (computer.seenAt > 0) "Last seen ${ago(computer.seenAt)}" else null, icon = if (computer.berth != null) Icons.Server else Icons.Computer, color = if (here) look.blue else look.ink,
                        onClick = { app.use(computer); layer.close() }, end = { if (here) Sign(Icons.Tick, color = look.blue, size = 18.dp) })
                }
                Line("Add device", icon = Icons.Plus, value = "", onClick = { layer.close(); app.stage.open { LinkSheet(app, it) } })
            }
        }
        SheetEnd()
    }
}

// --- The first minute ----------------------------------------------------------------------------------

/** The Computer page while none is linked. */
@Composable
fun LinkPage(app: Hub) {
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = under + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Finding(app, Modifier.padding(top = 18.dp)) { way, near -> app.stage.open { LinkSheet(app, it, way, near) } }
    }
}

/** How the two come together. */
enum class LinkWay { NEAR, SCAN, TYPE }

private fun platformName(platform: String) = when (platform) {
    "windows" -> "Windows"
    "mac" -> "Mac"
    "linux" -> "Linux"
    else -> null
}

/** Shows what to do on the computer, and the computer itself as soon as that is done. */
@Composable
private fun Finding(app: Hub, modifier: Modifier = Modifier, onWay: (LinkWay, NearComputer?) -> Unit) = Column(modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    val around by remember { app.nearby.watch() }.collectAsStateWithLifecycle(null)
    val known by app.computers.collectAsStateWithLifecycle()
    WindowScene()
    Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
    Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Words("Connect your computer", Modifier.padding(top = 22.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
        Words("In Taude on your computer, open Settings > Linked devices and turn on Allow device connections.", Modifier.padding(top = 8.dp).widthIn(max = 340.dp), Type.small, look.soft, align = TextAlign.Center)
        val found = around?.computers.orEmpty()
        Column(Modifier.padding(top = if (found.isEmpty()) 14.dp else 20.dp).fillMaxWidth().clip(Box14).animateContentSize(), Arrangement.spacedBy(2.dp)) {
            found.forEach { one ->
                Line(
                    one.name, detail = if (known.any { it.name == one.name && one.address in it.addresses }) "Already linked" else platformName(one.platform), icon = Icons.Computer,
                    onClick = { onWay(LinkWay.NEAR, one) }, end = { Words("Connect", style = Type.button.copy(fontSize = Type.small.fontSize), color = look.blue) },
                )
            }
            if (found.isEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                if (around?.network == false) Sign(Icons.WifiOff, color = look.soft, size = 16.dp) else Working(name = "")
                Words(if (around?.network == false) "Connect this phone to the same Wi-Fi as your computer." else "Searching this Wi-Fi network", Modifier.padding(start = 10.dp), Type.note, look.soft)
            }
        }
        Row(Modifier.padding(top = if (found.isEmpty()) 16.dp else 8.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            WideButton("Scan a code", { onWay(LinkWay.SCAN, null) }, Modifier.weight(1f), icon = Icons.Qr)
            WideButton("Enter code", { onWay(LinkWay.TYPE, null) }, Modifier.weight(1f), icon = Icons.Key)
        }
        // In sight without pulling the sheet up: who is far from their computer needs exactly this.
        Column(Modifier.padding(top = 8.dp).clip(Box14)) {
            Line("Use a cloud machine", detail = "Rent a machine and work on it from here", icon = Icons.Server, onClick = { app.stage.open { CloudSheet(app, it) } })
        }
    }
}

private sealed interface Linking {
    data object No : Linking
    /** The code came from a link somebody else made: whose computer it is has to be looked at first. */
    data class Sure(val code: LinkCode) : Linking
    data class Going(val words: String) : Linking
    /** Both screens show [number]. [allowed] is what was said over there, [same] what was said here. */
    data class Numbers(val name: String, val number: String = "", val allowed: Boolean = false, val same: Boolean = false) : Linking
    data class Failed(val words: String) : Linking
    data class Done(val name: String) : Linking
}

private fun whyNot(problem: Throwable, name: String = ""): String = when (problem) {
    is NotLinkedNear -> when (problem.why) {
        "refused" -> "$name declined the request."
        "busy" -> "$name is linking with another device. Try again in a moment."
        "wrong" -> "Secure pairing failed. Try again."
        else -> "$name stopped responding. Make sure Linked devices is still open there."
    }
    is NotReached -> "Your computer can't be reached. Make sure both are on the same Wi-Fi and linking is turned on there."
    is NotLinked -> "The code is incorrect or has expired. Show a new one on your computer."
    is Refused -> problem.message ?: "Your computer declined the request."
    else -> problem.message ?: "Something went wrong."
}

@Composable
fun LinkSheet(app: Hub, layer: Layer, start: LinkWay = LinkWay.NEAR, near: NearComputer? = null, scanned: LinkCode? = null) {
    var way by remember { mutableStateOf(start) }
    var state by remember { mutableStateOf<Linking>(if (scanned != null) Linking.Sure(scanned) else Linking.No) }
    var asking by remember { mutableStateOf<Job?>(null) }
    var same by remember { mutableStateOf(CompletableDeferred<Unit>()) }
    val feel = touch
    fun link(name: String, first: Linking, work: suspend () -> String): Job {
        state = first
        return app.scope.launch {
            state = try {
                val done = work()
                feel.catch()
                Linking.Done(done)
            } catch (gone: CancellationException) {
                throw gone
            } catch (problem: Exception) {
                feel.no()
                Linking.Failed(whyNot(problem, name))
            }
        }
    }
    fun link(code: LinkCode) {
        if (state is Linking.Going) return
        link(code.computer, Linking.Going("Reading the code")) { app.link(code) { words -> app.scope.launch { if (state is Linking.Going) state = Linking.Going(words) } }.name }
    }
    fun link(one: NearComputer) {
        val word = CompletableDeferred<Unit>().also { same = it }
        fun now(change: (Linking.Numbers) -> Linking.Numbers) = app.scope.launch { (state as? Linking.Numbers)?.let { state = change(it) } }
        asking = link(one.name, Linking.Numbers(one.name)) {
            app.link(one, { number -> now { it.copy(number = number) } }, { now { it.copy(allowed = true) } }, word).name
        }
    }
    fun stop() {
        asking?.cancel()
        state = Linking.No
    }
    LaunchedEffect(Unit) { if (near != null) link(near) }
    // Whoever walks away has not said yes.
    DisposableEffect(Unit) { onDispose { if (state is Linking.Numbers) asking?.cancel() } }
    LaunchedEffect(state) {
        if (state is Linking.Done) {
            delay(1400)
            layer.close()
        }
    }
    val title = when {
        scanned != null || state !is Linking.No -> "Connect a computer"
        way == LinkWay.TYPE -> "Enter the code"
        way == LinkWay.SCAN -> "Scan the code"
        else -> "Add a device"
    }
    val looking = state == Linking.No && way == LinkWay.NEAR
    Sheet(layer, title, full = !looking) {
        if (looking) {
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Finding(app) { next, one -> if (one != null) link(one) else way = next }
            }
        } else Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            when (val now = state) {
                is Linking.Going -> Told("fly", now.words, "The connection is end-to-end encrypted. Only this phone and your computer hold the key.")
                is Linking.Numbers -> Numbers(now, { state = now.copy(same = true); same.complete(Unit) }, ::stop)
                is Linking.Done -> Told("done", "Linked with ${now.name}", "Loading your chats.")
                is Linking.Failed -> {
                    Told("oops", "Not linked", now.words)
                    WideButton("Try again", { state = Linking.No }, Modifier.padding(top = 20.dp).fillMaxWidth(), Look3.MAIN)
                }
                is Linking.Sure -> {
                    Told("idle", "Link with ${now.code.computer.ifBlank { "this computer" }}?", "Continue only if this is your own computer. Your messages are sent to it.")
                    WideButton("Link", { link(now.code) }, Modifier.padding(top = 24.dp).fillMaxWidth(), Look3.MAIN)
                    WideButton("Cancel", { layer.close() }, Modifier.padding(top = 8.dp).fillMaxWidth())
                }
                Linking.No -> if (way == LinkWay.TYPE) ByHand { link(it) } else Scanner { link(it) }
            }
            if (state == Linking.No) Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                WideButton("Search nearby", { way = LinkWay.NEAR }, Modifier.weight(1f), icon = Icons.Wifi)
                WideButton(if (way == LinkWay.TYPE) "Scan code" else "Enter code", { way = if (way == LinkWay.TYPE) LinkWay.SCAN else LinkWay.TYPE }, Modifier.weight(1f), icon = if (way == LinkWay.TYPE) Icons.Qr else Icons.Key)
            }
        }
        SheetEnd()
    }
}

/** The number both screens show. Somebody in between could pass on the words, but not make these match. */
@Composable
private fun Numbers(now: Linking.Numbers, onSame: () -> Unit, onStop: () -> Unit) {
    Mascot("idle", 85.dp, Modifier.padding(top = 36.dp))
    if (now.number.isEmpty()) {
        Words("Connecting to ${now.name}", Modifier.padding(top = 24.dp), Type.head, align = TextAlign.Center)
    } else {
        Words(
            "${now.number.take(3)} ${now.number.drop(3)}",
            Modifier.padding(top = 26.dp).semantics { contentDescription = now.number.toList().joinToString(" "); liveRegion = LiveRegionMode.Polite },
            Type.big.copy(fontSize = Type.big.fontSize * 1.6f, lineHeight = Type.big.lineHeight * 1.5f, fontFeatureSettings = "tnum", letterSpacing = 0.06.em), align = TextAlign.Center,
        )
        Words("Does ${now.name} show the same number?", Modifier.padding(top = 14.dp), Type.head, align = TextAlign.Center)
        Words(
            when {
                now.same -> "Now press Allow on ${now.name}."
                now.allowed -> "${now.name} approved the request. Continue if the numbers match."
                else -> "If it doesn't, press Cancel. The connection may be intercepted."
            },
            Modifier.padding(top = 8.dp), Type.small, look.soft, align = TextAlign.Center,
        )
        WideButton(if (now.same) "Waiting for ${now.name}" else "The numbers match", onSame, Modifier.padding(top = 24.dp).fillMaxWidth(), Look3.MAIN, enabled = !now.same)
    }
    WideButton("Cancel", onStop, Modifier.padding(top = 8.dp).fillMaxWidth())
}

@Composable
private fun Told(pose: String, title: String, note: String) = Column(Modifier.padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Mascot(pose, 85.dp)
    Words(title, Modifier.padding(top = 24.dp), Type.head, align = TextAlign.Center)
    Words(note, Modifier.padding(top = 8.dp), Type.small, look.soft, align = TextAlign.Center)
}

@Composable
private fun ByHand(onCode: (LinkCode) -> Unit) {
    val code = remember { TextFieldState() }
    val place = remember { TextFieldState() }
    var asked by remember { mutableStateOf(false) }
    fun clean() = LinkCode.clean(code.text.toString())
    val ready = clean().length == LinkCode.CODE_LENGTH
    // Reads what is typed now. A value from outside would be the one from when the page opened: two references
    // to a function count as the same to Compose, so a field keeps the first one it was given.
    fun go() {
        val clean = clean()
        if (clean.length == LinkCode.CODE_LENGTH) onCode(LinkCode(clean, listOfNotNull(LinkCode.address(place.text.toString())), "")) else asked = true
    }
    Words("The 16 characters below the QR code on your computer.", Modifier.padding(vertical = 14.dp), Type.small, look.soft)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Field(
        code, "XXXX XXXX XXXX XXXX", Modifier.focusRequester(focus).fillMaxWidth(), Type.head.copy(fontFamily = Mono, fontSize = Type.title.fontSize * 1.2f),
        options = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        change = InputTransformation.allCaps(Locale.current), onDone = { go() },
    )
    if (asked && !ready) Words("${clean().length} of 16 characters", Modifier.padding(top = 8.dp), Type.note, look.warn)
    Words("Taude finds the computer automatically on this Wi-Fi. On another network, enter its address as well.", Modifier.padding(top = 18.dp, bottom = 8.dp), Type.small, look.soft)
    Field(place, "Address, only if needed", Modifier.fillMaxWidth(), options = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false), onDone = { go() })
    WideButton("Link", { go() }, Modifier.padding(top = 18.dp).fillMaxWidth(), Look3.MAIN, ready)
}

@Composable
private fun Scanner(onCode: (LinkCode) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var may by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { may = it; refused = !it }
    LaunchedEffect(Unit) { if (!may) ask.launch(Manifest.permission.CAMERA) }
    var wrong by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).background(look.code), Alignment.Center) {
        if (may) {
            val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
            DisposableEffect(owner) {
                val work = Executors.newSingleThreadExecutor()
                val waiting = ProcessCameraProvider.getInstance(context)
                var camera: ProcessCameraProvider? = null
                var done = false
                waiting.addListener({
                    val found = runCatching { waiting.get() }.getOrNull() ?: return@addListener
                    if (done) return@addListener
                    camera = found
                    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val look = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    val reader = CodeReader()
                    look.setAnalyzer(work) { image ->
                        val text = image.use { reader.read(it) }
                        if (text != null && !done) view.post {
                            val code = LinkCode.read(text)
                            if (code == null) wrong = true else if (!done) {
                                done = true
                                onCode(code)
                            }
                        }
                    }
                    runCatching {
                        found.unbindAll()
                        found.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, look)
                    }
                }, context.mainExecutor)
                onDispose {
                    done = true
                    camera?.unbindAll()
                    work.shutdown()
                }
            }
            AndroidView({ view }, Modifier.fillMaxSize())
            Corners(Modifier.fillMaxSize().padding(44.dp))
        } else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Sign(Icons.Camera, color = look.soft, size = 28.dp)
            Words(if (refused) "Taude doesn't have camera access. You can enter the code instead." else "The camera is only used to scan the code.", Modifier.padding(top = 12.dp), Type.small, look.soft, align = TextAlign.Center)
        }
    }
    Words(if (wrong) "This isn't a Taude code. Use the one shown in Taude on your computer." else "On your computer: Settings > Linked devices > Show a code.", Modifier.padding(vertical = 14.dp), Type.small, if (wrong) look.warn else look.soft, align = TextAlign.Center)
}

/** Four corners to aim with. */
@Composable
private fun Corners(modifier: Modifier) = Canvas(modifier) {
    val long = 34.dp.toPx()
    val thick = 4.dp.toPx()
    for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
        val sx = if (x == 0f) 1 else -1
        val sy = if (y == 0f) 1 else -1
        drawRect(Color.White, Offset(if (sx > 0) x else x - long, if (sy > 0) y else y - thick), Size(long, thick))
        drawRect(Color.White, Offset(if (sx > 0) x else x - thick, if (sy > 0) y else y - long), Size(thick, long))
    }
}

/** Reads a square code from what the camera sees, on the phone itself. */
private class CodeReader {
    private val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }

    fun read(image: androidx.camera.core.ImageProxy): String? {
        val plane = image.planes[0]
        val raw = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
        val rows = raw.size / plane.rowStride
        val source = PlanarYUVLuminanceSource(raw, plane.rowStride, rows, 0, 0, minOf(image.width, plane.rowStride), minOf(image.height, rows), false)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: com.google.zxing.NotFoundException) {
            null
        } finally {
            reader.reset()
        }
    }
}
