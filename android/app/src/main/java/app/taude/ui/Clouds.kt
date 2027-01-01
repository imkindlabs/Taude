// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.BuildConfig
import app.taude.Hub
import app.taude.cloud.Found
import app.taude.cloud.Join
import app.taude.cloud.KeyFile
import app.taude.cloud.Snag
import app.taude.cloud.Spot
import app.taude.data.Model
import app.taude.data.Remote
import app.taude.nav.Place
import app.taude.data.Tabs
import app.taude.phone.Access
import app.taude.data.Here
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Adding a machine that somebody rents somewhere: Taude works there, with the phone put away and no computer at home.

private val PLAIN = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go)

@Composable
fun CloudSheet(app: Hub, layer: Layer, /** One that has Taude already, and should get a newer one. */ renew: Spot? = null, /** Shows how the last one went. */ asItIs: Boolean = false) {
    val joining = app.joining
    val now by joining.now.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (renew != null) joining.renew(renew) else if (!asItIs || now !is Join.Done) joining.begin() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        joining.watched = true
        onDispose {
            joining.watched = false
            joining.close()
        }
    }
    val feel = touch
    LaunchedEffect(now::class) {
        if (now is Join.Done) {
            feel.catch()
            // What led here has done its work.
            app.stage.layers.forEach { if (it !== layer) it.close() }
        } else if (now is Join.Broken) feel.no()
    }
    // The way back leads to the question where the machine is, which nobody asks here.
    val back: (() -> Unit)? = if (renew == null && (now is Join.Who || now is Join.Ready || now is Join.Broken || now is Join.Knocking)) ({ joining.back() }) else null
    layer.onBack = { if (back != null) { back(); true } else false }
    Sheet(layer, "Cloud machine", full = true, onBack = back) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (val at = now) {
                    is Join.Where -> WherePage(app, at)
                    is Join.Knocking -> Says("think", "Checking ${at.spot.host}", "This takes a few seconds.")
                    is Join.Who -> WhoPage(app, at)
                    is Join.Ready -> ReadyPage(app, at)
                    is Join.Working -> WorkingPage(at)
                    is Join.Broken -> BrokenPage(app, at)
                    is Join.Done -> DonePage(app, layer, at)
                }
            }
        }
        SheetEnd()
    }
}

@Composable
private fun Says(pose: String, title: String, note: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Mascot(pose, 85.dp, Modifier.padding(top = 48.dp))
    Words(title, Modifier.padding(top = 24.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, Type.head, align = TextAlign.Center)
    Words(note, Modifier.padding(top = 8.dp).widthIn(max = 340.dp), Type.small, look.soft, align = TextAlign.Center)
}

/** A title over a page with something to fill in. */
@Composable
private fun Top(title: String, note: String) = Column(Modifier.padding(top = 14.dp, bottom = 18.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Words(title, Modifier.semantics { heading() }, Type.head, align = TextAlign.Center)
    Words(note, Modifier.padding(top = 8.dp).widthIn(max = 350.dp), Type.small, look.soft, align = TextAlign.Center)
}

@Composable
private fun Trouble(words: String?) {
    if (words != null) Words(words, Modifier.padding(top = 12.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Type.small, look.warn)
}

@Composable
private fun WherePage(app: Hub, at: Join.Where) {
    val place = remember(at.text) { TextFieldState(at.text) }
    RackScene(Modifier.padding(top = 10.dp))
    Top("Code without a computer", "Run Taude on a rented Linux machine from any provider. It works on your projects and with GitHub, even while your phone is locked.")
    fun go() { if (place.text.isNotBlank()) app.joining.where(place.text.toString()) }
    Field(place, "Its address, such as root@203.0.113.9", Modifier.fillMaxWidth(), options = PLAIN, onDone = { go() })
    Trouble(
        when (at.problem) {
            "address" -> "Enter an address such as 203.0.113.9 or name@machine.example.com."
            "nobody" -> "${at.text} isn't responding. Check the address and that the machine is running. A new one can take a minute to start."
            else -> null
        },
    )
    WideButton("Next", { go() }, Modifier.padding(top = 12.dp).fillMaxWidth(), Look3.MAIN, place.text.isNotBlank())
    Group(Modifier.padding(top = 26.dp), title = "Recommended setup") {
        Fact(Icons.Box, "Ubuntu or Debian", "2 GB of memory recommended, 1 GB minimum. 4 GB of free disk space")
        KeyLine(app, "Add this phone's SSH key", "Signs in without a password. Tap to copy.")
    }
}

/** Something to know, not to press. */
@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, note: String?, color: androidx.compose.ui.graphics.Color = look.ink) = Line(title, detail = note, icon = icon, color = color)

@Composable
private fun KeyLine(app: Hub, title: String, note: String) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Line(title, detail = if (copied) "Copied. This is the public key (ecdsa-sha2) and safe to share." else note, icon = Icons.Key, onClick = {
        app.scope.launch {
            // Made the first time somebody asks for it, which takes a moment.
            val line = withContext(Dispatchers.Default) { app.signer.line }
            copyText(context, "$line taude-phone")
            copied = true
        }
    }, end = { Sign(if (copied) Icons.Tick else Icons.Copy, color = if (copied) look.green else look.soft, size = 18.dp) })
}

@Composable
private fun WhoPage(app: Hub, at: Join.Who) {
    val word = remember { TextFieldState() }
    var file by remember { mutableStateOf<ByteArray?>(null) }
    val context = LocalContext.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) app.scope.launch(Dispatchers.IO) {
            // A key is a few lines. Whatever is longer is something else.
            file = runCatching { context.contentResolver.openInputStream(from)!!.use { it.readNBytesOf(64 * 1024) } }.getOrNull()
        }
    }
    val key = file
    val ready = !at.busy && (key != null || word.text.isNotEmpty())
    fun go() {
        if (!ready) return
        if (key != null) app.joining.file(KeyFile(key, word.text.toString())) else app.joining.password(word.text.toString())
    }
    Top("Sign in to ${at.spot.host}", if (key != null) "With the key file, as ${at.spot.user}." else "With the password of ${at.spot.user}, as given by your provider.")
    Field(word, if (key != null) "Key passphrase, if set" else "Password", Modifier.fillMaxWidth(), icon = Icons.Key, secret = true, options = KeyboardOptions(imeAction = ImeAction.Go), onDone = { go() })
    Trouble(
        when (at.problem) {
            "denied" -> if (key != null) "The machine rejected that key." else if (at.spot.user == "root") "Sign-in as root failed. Check the password. Many providers use a different username, such as ubuntu or debian. If so, go back and add it to the address, like ubuntu@${at.spot.host}."
            else "Incorrect password for ${at.spot.user}."
            "keys_only" -> "This machine doesn't accept passwords. Copy this phone's key below and add it there, or open a key file."
            "second_step" -> "This machine requires two-step sign-in, which isn't supported here. Add this phone's key there, then try again."
            "key_file" -> "That file isn't a valid key, or the passphrase is wrong."
            else -> null
        },
    )
    WideButton(if (at.busy) "Signing in" else "Sign in", { go() }, Modifier.padding(top = 12.dp).fillMaxWidth(), Look3.MAIN, ready)
    Words("Used once and never saved. Afterwards this phone signs in with its own key.", Modifier.padding(top = 10.dp).fillMaxWidth(), Type.note, look.soft)
    Group(Modifier.padding(top = 24.dp), title = "Other sign-in options") {
        if (key == null) Line("Open a key file", detail = "From your provider", icon = Icons.File, enabled = !at.busy, onClick = { open.launch(arrayOf("*/*")) })
        else Line("Use the password instead", icon = Icons.Key, enabled = !at.busy, onClick = { file = null })
        KeyLine(app, "Copy this phone's key", "Add it on your provider's website or to authorized_keys")
        Line("I added the key", detail = "Sign in with this key", icon = Icons.Phone, enabled = !at.busy, onClick = { app.joining.again() })
    }
    if (at.first) Column(Modifier.padding(top = 22.dp).fillMaxWidth()) {
        Words("Verify this machine", Modifier.padding(start = 12.dp, bottom = 6.dp), Type.section, look.soft)
        Words("Compare this fingerprint with the one on your provider's website, if available. This phone will only connect to a machine with this fingerprint.", Modifier.padding(horizontal = 12.dp), Type.note, look.soft)
        SelectionContainer { Words(Spot.print(at.spot.mark), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Type.note.copy(fontFamily = Mono)) }
    }
}

private fun java.io.InputStream.readNBytesOf(most: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (out.size() < most) out.write(buffer, 0, read(buffer).takeIf { it >= 0 } ?: break)
    return out.toByteArray()
}

private fun gigabytes(kb: Long) = kb / 1024.0 / 1024.0

@Composable
private fun ReadyPage(app: Hub, at: Join.Ready) {
    val there = at.there
    val older = there.python.isNotEmpty()
    RackScene(Modifier.padding(top = 10.dp))
    Top(if (older) "Taude needs an update there" else "${at.spot.host} is ready for Taude", if (older) (if (there.phones) "Chats and projects are kept. Work in progress is interrupted." else "It must be updated before this phone can use it. Chats and projects are kept.") else "Takes a few minutes. You can close this screen or lock your phone; setup continues.")
    Group(title = "Machine") {
        Fact(Icons.Server, there.label.ifBlank { "Linux" }, listOfNotNull(
            there.memoryKb.takeIf { it > 0 }?.let { "${sold(gigabytes(it))} GB memory" }, there.freeKb.takeIf { it > 0 }?.let { "%.0f GB free".format(gigabytes(it)) }, there.gpu.ifBlank { null },
        ).joinToString(" · "))
        if (there.memoryKb in 1 until 900_000) Fact(Icons.Alert, "Low memory", "Taude may run slowly or stop. 2 GB recommended.", look.warn)
    }
    Group(Modifier.padding(top = 20.dp), title = "Included in the setup", note = "Taude installs into a single folder of ${at.spot.user} and starts with the machine. Delete the folder to remove it.") {
        Fact(Icons.Download, if (older) "Taude ${BuildConfig.VERSION_NAME}, replaces the old version" else "Taude and its own Python", if (older) "Only new components are downloaded" else "About 1 GB of disk space")
        val tools = listOfNotNull("Git".takeIf { !there.git }, "bubblewrap".takeIf { !there.lock })
        if (tools.isNotEmpty()) {
            if (there.admin) Fact(Icons.Tools, tools.joinToString(" and "), if (there.lock) "For change history and GitHub" else "Restricts the model to your project's folder")
            else Fact(Icons.Alert, "${tools.joinToString(" and ")} missing", "${at.spot.user} doesn't have permission to install them. Taude works, but ${listOfNotNull("models can't run commands".takeIf { !there.lock }, "there is no history of changes".takeIf { !there.git }).joinToString(" and ")} until they are installed.", look.warn)
        }
    }
    WideButton(if (older) "Update" else "Set up", { app.joining.setUp() }, Modifier.padding(top = 22.dp).fillMaxWidth(), Look3.MAIN)
}

val STEP_NAMES = listOf(
    "send" to "Uploading Taude from this phone", "tools" to "Git and the folder lock", "python" to "Python", "taude" to "Taude", "parts" to "Components",
    "engine" to "Model engine", "start" to "Starting",
)

@Composable
private fun WorkingPage(at: Join.Working) {
    // It takes minutes, and nobody wants to look at it all the time.
    val context = LocalContext.current
    val tell = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) tell.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val now = STEP_NAMES.indexOfFirst { it.first == at.now.step }
    val away = now > 0
    Mascot(if (at.waiting) "sleep" else "work", 85.dp, Modifier.padding(top = 26.dp))
    Words(if (at.waiting) "Waiting for the connection" else (if (at.there.python.isEmpty()) "Setting up " else "Updating ") + at.spot.host, Modifier.padding(top = 20.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
    Words(
        if (!away) "Keep this open for a moment. Once the upload finishes, setup continues on the machine." else "Setup continues on the machine. You can close this screen; Taude notifies you when it's ready.",
        Modifier.padding(top = 8.dp).widthIn(max = 340.dp), Type.small, look.soft, align = TextAlign.Center,
    )
    Column(Modifier.padding(top = 22.dp).fillMaxWidth().clip(Box14).background(look.card).padding(vertical = 8.dp)) {
        STEP_NAMES.forEachIndexed { i, (step, name) ->
            if (step == "engine" && at.there.gpu.isEmpty()) return@forEachIndexed
            val done = i < now
            val here = i == now
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp).semantics { stateDescription = if (done) "Done" else if (here) "Now" else "Later" }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp), Alignment.Center) {
                    if (done) Sign(Icons.Tick, color = look.green, size = 18.dp) else if (here) Working(name = "") else StateSquare(look.pressed)
                }
                Words(name, Modifier.weight(1f).padding(start = 14.dp), Type.small, if (done || here) look.ink else look.faint)
                at.now.part?.takeIf { here }?.let { Words("${(it * 100).toInt()} %", style = Type.note.copy(fontFeatureSettings = "tnum"), color = look.soft) }
            }
        }
    }
    Words(at.now.detail.ifEmpty { " " }, Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp).fillMaxWidth(), Type.tiny.copy(fontFamily = Mono), look.faint, 1)
}

fun because(why: String, there: Found?): Pair<String, String> = when (why) {
    "no_shell" -> "Commands aren't accepted" to "The sign-in worked, but the machine didn't respond like a Linux system. Some require a password change first: sign in once with another SSH app."
    "other_system" -> "This machine isn't supported" to "It has ${there?.label?.ifBlank { null } ?: "another system"}. Taude needs Linux with glibc on x86 or ARM, such as Ubuntu or Debian."
    "old_system" -> "The operating system is too old" to "${there?.label?.ifBlank { null } ?: "It"} isn't supported. Use Ubuntu 22.04 or later, or a similar system."
    "no_room" -> "Not enough disk space" to "Setup requires about 3 GB of free disk space."
    "no_internet" -> "The machine has no internet" to "Taude's components couldn't be downloaded. Check the firewall and DNS, then try again."
    "no_curl" -> "Downloads aren't possible" to "curl, wget and Python are missing, and this user doesn't have permission to install them."
    "damaged" -> "The upload was corrupted" to "The uploaded files didn't match. Try again."
    "stopped" -> "Setup was interrupted" to "The machine was turned off or ran out of memory. Try again to resume."
    "no_key" -> "The key couldn't be saved" to "The machine doesn't allow adding this phone's key, which is needed to sign in without the password."
    "no_pack" -> "Not available in this build" to "This build of Taude doesn't include cloud machine support."
    "other_machine" -> "The machine's identity changed" to "Its key differs from last time. If you reinstalled it, remove it from your computers and add it again. Otherwise, don't continue."
    "nobody" -> "The machine stopped responding" to "The connection was lost. Try again."
    "not_started" -> "Taude didn't start there" to "Taude is installed, but reported:"
    else -> "Something went wrong" to "Message from the machine:"
}

@Composable
private fun BrokenPage(app: Hub, at: Join.Broken) {
    val (title, note) = because(at.why, at.there)
    Mascot("oops", 85.dp, Modifier.padding(top = 44.dp), after = "idle")
    Words(title, Modifier.padding(top = 22.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, Type.head, align = TextAlign.Center)
    Words(note, Modifier.padding(top = 8.dp).widthIn(max = 350.dp), Type.small, look.soft, align = TextAlign.Center)
    if (at.said.isNotBlank()) SelectionContainer(Modifier.padding(top = 18.dp).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().clip(SmallBox).background(look.code).heightIn(max = 220.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Words(at.said.trim(), style = Type.tiny.copy(fontFamily = Mono), color = look.soft)
        }
    }
    WideButton("Try again", { app.joining.setUp() }, Modifier.padding(top = 22.dp).fillMaxWidth(), Look3.MAIN)
    WideButton("Use another machine", { app.joining.back() }, Modifier.padding(top = 8.dp).fillMaxWidth())
}

@Composable
private fun DonePage(app: Hub, layer: Layer, at: Join.Done) {
    if (at.renewed) Says("done", "${at.computer.name} is up to date", "It now runs the version included with this app.")
    else Says("done", "${at.computer.name} is linked", if (at.made) "Taude is running. Chats and projects on it continue while this phone is off." else "Taude was already installed. Loading your chats.")
    val notes = at.notes.mapNotNull {
        when (it) {
            "no_git" -> "Git is missing there" to "Change history and GitHub are unavailable without it."
            "no_lock" -> "Commands don't run there yet" to "Commands require the folder lock, which depends on bubblewrap. Models can still edit files. Ask one to run a command to see what needs to be installed."
            "no_engine" -> "The model engine is missing" to "Models with an API key still work. Taude will offer to download it again."
            else -> null
        }
    }
    if (notes.isNotEmpty()) Group(Modifier.padding(top = 22.dp)) { notes.forEach { (title, note) -> Fact(Icons.Alert, title, note) } }
    val source = remember(at.computer.id) { app.remoteOf(at.computer) }
    val models by source.models.collectAsStateWithLifecycle()
    LaunchedEffect(source) { runCatching { source.refreshModels() } }
    val able = models.models.isNotEmpty()
    if (!able) Group(Modifier.padding(top = 24.dp), title = "Add a model") { KeyLines(app, source) }
    if (at.notes.none { it == "no_git" }) Group(Modifier.padding(top = 20.dp), title = "Your repositories") { GitHubLine(app, source, enabled = true) }
    val frame = LocalFrame.current
    WideButton(if (able) "Start coding" else "Later", {
        layer.close()
        app.go(Place(Tabs.CODE))
        if (able) app.scope.launch { app.stage.clear(); frame.write() }
    }, Modifier.padding(top = 24.dp).fillMaxWidth(), if (able) Look3.MAIN else Look3.PLAIN)
}

// --- Its models ----------------------------------------------------------------------------------------

/** The keys of this phone that a machine far away could use. One for a server at home would lead nowhere from there. */
@Composable
private fun usable(app: Hub) = app.phone.keys.all.collectAsStateWithLifecycle().value.filter { !it.near && it.models.isNotEmpty() }

@Composable
private fun KeyLines(app: Hub, source: Remote, enabled: Boolean = true) {
    val keys = usable(app)
    fun give(access: Access) = app.stage.open { GiveSheet(app, it, source, access) }
    keys.forEach { access -> Line(access.name, detail = "Use this phone's key there", start = { KeyLogo(access) }, enabled = enabled, onClick = { give(access) }) }
    Line("Add an API key", detail = if (keys.isEmpty()) "OpenRouter, Anthropic, OpenAI, Google and others" else null, icon = Icons.Plus, value = "", enabled = enabled, onClick = { app.stage.open { AddKeySheet(app, it, then = ::give) } })
}

/** The same where a model is picked and there is none yet. */
@Composable
fun KeyRows(app: Hub, layer: Layer, source: Remote) {
    val keys = usable(app)
    fun give(access: Access) = app.stage.open { GiveSheet(app, it, source, access) }
    WindowTitle("No models on ${source.computer.collectAsStateWithLifecycle().value.name}")
    keys.forEach { access -> WindowRow(access.name, { layer.close(); give(access) }, detail = "Use this phone's key there", start = { KeyLogo(access) }) }
    WindowRow("Add an API key", { layer.close(); app.stage.open { AddKeySheet(app, it, then = ::give) } }, Icons.Plus, if (keys.isEmpty()) "OpenRouter, Anthropic, OpenAI, Google and others" else null)
}

/** What a cloud machine's models come from, on its page. */
@Composable
fun CloudKeys(app: Hub, source: Remote, models: List<Model>, enabled: Boolean) {
    if (models.isNotEmpty()) Group(title = "Connected with an API key") {
        models.groupBy { it.connection }.forEach { (id, all) ->
            val name = all.first().from.orEmpty()
            Line(name, detail = all.take(4).joinToString(", ") { modelName(it.name) }, start = { Logo(connectionMaker(all.first().kind) ?: makerOf(name), name, size = 30.dp) }, enabled = enabled, onClick = { app.stage.open { CloudKeySheet(app, it, source, id, name, all) } })
        }
    }
    Group(title = if (models.isEmpty()) "Add a model" else "Add another key", note = if (models.isEmpty()) "This machine has no graphics card for local models. It uses a provider's models with your API key." else null) { KeyLines(app, source, enabled) }
}

/** Whose key it is and what a model is called there, as in "external::openrouter-1::qwen%2Fqwen4". */
private val Model.connection get() = id.substringAfter("::").substringBefore("::")
private val Model.called get() = java.net.URLDecoder.decode(id.substringAfter("::").substringAfter("::").replace("+", "%2B"), "UTF-8")

@Composable
private fun CloudKeySheet(app: Hub, layer: Layer, source: Remote, id: String, name: String, models: List<Model>) {
    val machine = source.computer.value.name
    val mine = app.phone.keys.all.collectAsStateWithLifecycle().value.firstOrNull { it.kind == models.first().kind && it.name == name }
    Sheet(layer, name) {
        Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
            if (mine != null) Line("Select models", detail = if (models.size == 1) modelName(models[0].name) else "${models.size} selected", icon = Icons.Chat, onClick = { layer.close(); app.stage.open { GiveSheet(app, it, source, mine) } })
            Line("Delete the key on $machine", icon = Icons.Bin, color = look.warn, onClick = {
                app.stage.open { Question(it, "Delete the key on $machine?", "Chats there can no longer use $name. To revoke the key completely, delete it on the provider's website as well.", "Delete", { layer.close(); app.act { app.takeKey(source, id) } }, warn = true) }
            })
        }
        SheetEnd()
    }
}

/** Which models of a key a cloud machine may use. Nothing leaves the phone before the button is pressed. */
@Composable
private fun GiveSheet(app: Hub, layer: Layer, source: Remote, access: Access) {
    val machine = source.computer.value.name
    val there = source.models.collectAsStateWithLifecycle().value.models
    val chosen = remember {
        val before = there.filter { it.kind == access.kind && it.from == access.name }.map { it.called }
        // What this person talks to anyway is the best guess.
        val lately = app.settings.value.lately.map { it.removePrefix(Here.BEHIND) }.filter { it.substringBefore("::") == access.id }.map { it.substringAfter("::") }
        val known = access.models.map { it.id }.toSet()
        mutableStateListOf<String>().apply { addAll(before.ifEmpty { lately.take(1) }.ifEmpty { access.models.singleOrNull()?.let { listOf(it.id) }.orEmpty() }.filter { it in known }) }
    }
    val first = remember { chosen.toList() }
    val words = remember { TextFieldState() }
    val typed = words.text.toString().trim().lowercase().split(' ').filter { it.isNotEmpty() }
    // Those chosen already stand on top, and stay where they are while one ticks.
    val some = remember(typed) { access.models.sortedByDescending { it.id in first }.filter { one -> typed.all { it in one.name.lowercase() || it in one.id.lowercase() } } }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun give() {
        busy = true
        problem = null
        app.scope.launch {
            try {
                val now = app.handOver(source, access, chosen.toList())
                val best = now.models.firstOrNull { it.kind == access.kind && it.from == access.name && it.called == chosen.first() }
                if (best != null) pickModel(app, Place(Tabs.CODE), best)
                app.stage.closeAll()
                app.go(Place(Tabs.CODE))
                app.stage.say("${access.name} added to $machine")
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                problem = (no as? Snag)?.said?.ifBlank { null } ?: no.message ?: "Something went wrong."
            } finally {
                busy = false
            }
        }
    }
    val many = access.models.size > 8
    Sheet(layer, "Models for $machine", full = many) {
        if (many) SearchField(words, "Search ${access.models.size} models", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f, fill = many), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(some, { it.id }) { one ->
                val on = one.id in chosen
                val name = modelName(one.name.ifBlank { one.id })
                WindowRow(name, { if (on) chosen.remove(one.id) else chosen.add(one.id) }, chosen = on, enabled = !busy, detail = one.context?.let { "${count(it)} context" }, start = { Logo(makerOf(one.id), name) })
            }
            if (some.isEmpty()) item { Words("No results.", Modifier.padding(20.dp), Type.small, look.soft) }
        }
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp)) {
            Words("Your key is sent to $machine over an encrypted connection and stored there, so work continues without this phone. Anyone with access to that machine could read it. A separate key is safest.", style = Type.note, color = look.soft)
            Trouble(problem)
            WideButton(
                if (busy) "Transferring" else if (chosen.size > 1) "Use ${chosen.size} models" else "Add to this machine", { give() },
                Modifier.padding(top = 12.dp).fillMaxWidth(), Look3.MAIN, !busy && chosen.isNotEmpty(),
            )
        }
        SheetEnd()
    }
}
