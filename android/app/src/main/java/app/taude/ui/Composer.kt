// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Ask
import app.taude.data.Connectors
import app.taude.data.Draft
import app.taude.data.DraftPicture
import app.taude.data.Here
import app.taude.data.Home
import app.taude.data.Model
import app.taude.data.Part
import app.taude.data.Quoted
import app.taude.data.Reach
import app.taude.data.Settings
import app.taude.data.Tabs
import app.taude.data.Talk
import app.taude.data.ThreadHead
import app.taude.data.Waiting
import app.taude.data.body
import app.taude.data.connectors
import app.taude.data.isConnection
import app.taude.data.onComputer
import app.taude.data.settle
import app.taude.data.standsAt
import app.taude.data.stopped
import app.taude.nav.Place
import app.taude.phone.Engine
import app.taude.phone.Shelf
import app.taude.text.Markdown
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val NO_TALK = MutableStateFlow(Talk())

@Composable
fun talkOf(app: Hub, thread: String): Talk {
    val source = sourceNow(thread)
    val flow = remember(source, thread) { if (source == null || thread.isEmpty()) NO_TALK else source.talk(thread) }
    val back by app.rewound.collectAsStateWithLifecycle()
    val talk = flow.collectAsStateWithLifecycle().value
    val rewound = back[thread] ?: return talk
    return remember(talk, rewound) { talk.upTo(rewound) }
}

/** The step of a chat that waits for a yes or no. */
fun Talk.asking(): Ask? {
    for (message in messages.asReversed()) for (part in message.parts) {
        if (part.t == Part.TOOL && part.state == "ask" && part.ask != null) return Ask(part.ask, part.name, part.args, message.id, part.id, part.cut, part.paths)
    }
    return null
}

/** Everything over the bar in a chat or a new one: the question, what waits, and the box to write in. */
@Composable
fun ChatBox(app: Hub, place: Place, home: Home) {
    val open = place.kind == Place.CHAT
    val source = sourceNow(place)
    val talk = talkOf(app, if (open) place.id else "")
    val ask = talk.asking()
    val waiting = talk.queue
    // Nothing can be said in a chat that is gone.
    if (talk.deleted) {
        if (talk.messages.isNotEmpty()) Row(Modifier.fillMaxWidth().boxed(look.card, look.line).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(if (place.private) "This private chat has ended." else if (source === app.here) "This chat was deleted." else "This chat was deleted on ${app.worker()} or on another device.", Modifier.weight(1f).padding(end = 8.dp), Type.small, look.soft)
            WideButton(if (place.tab == Tabs.CODE) "New session" else "New chat", { app.go(Place(place.tab)) }, height = 40.dp)
        }
        return
    }
    // Nor can anything be asked, answered or stopped without a link. The list of sessions says so at its top.
    if (source !== app.here && reachNow() == Reach.UNLINKED) {
        if (place.tab == Tabs.CHAT || open || place.kind == Place.PROJECT) Row(Modifier.fillMaxWidth().boxed(look.card, look.line).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Words("This phone is no longer linked. Chats are read-only.", Modifier.weight(1f).padding(end = 8.dp), Type.small, look.soft)
            WideButton("Link again", { app.stage.open { LinkSheet(app, it) } }, height = 40.dp)
        }
        return
    }
    var last by remember(place.id) { mutableStateOf<Ask?>(null) }
    if (ask != null) last = ask
    Column {
        AnimatedVisibility(ask == null && open && !LocalFrame.current.reading && waiting.isNotEmpty() || (open && waiting.size > 0), enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(), exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()) {
            QueueBox(app, place.id, waiting, folded = ask != null || LocalFrame.current.reading)
        }
        AnimatedVisibility(ask != null, enter = expandVertically(spring(0.85f, 500f), Alignment.Bottom) + fadeIn(), exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()) {
            last?.let { AskCard(app, it, place.id, talk.head?.project?.name, null, Modifier.padding(bottom = 8.dp)) }
        }
        if (!open && place.tab == Tabs.CODE || place.kind == Place.PROJECT) {
            // Where the work happens belongs to a message, so it comes with writing one.
            AnimatedVisibility(LocalFrame.current.writing, enter = expandVertically(spring(0.9f, 500f), Alignment.Bottom) + fadeIn(), exit = shrinkVertically(spring(0.95f, 600f), Alignment.Bottom) + fadeOut()) { ProjectChips(app, place, home) }
        }
        // Something still runs although the answer is over: easy to forget, so it says so by itself.
        val behind = talk.head?.background ?: 0
        AnimatedVisibility(open && behind > 0 && talk.run == null, enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(), exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()) {
            val site = sitesNow(app, on = behind > 0, everyMs = 10_000)?.firstOrNull { it.thread == place.id }
            Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
                Chip(Icons.Terminal, if (behind == 1) "1 background task" else "$behind background tasks", { app.stage.open { BehindSheet(app, it, place.id) } })
                AnimatedVisibility(site != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                    if (site != null) Chip(Icons.Globe, site.name(), { openSite(app, site, home) }, on = true)
                }
            }
        }
        val call = Call.now?.takeIf { it.place.sameAs(place) }
        if (call != null) {
            val key = app.draftKey(place)
            val drafts by app.drafts.collectAsStateWithLifecycle()
            CallBox(
                app, call, key, drafts[key] ?: Draft(), choiceFor(app, place, talk),
                { at -> app.stage.open { PlusWindow(app, it, at, place, key, talk.head) } }, { at -> app.stage.open { ModelWindow(app, it, at, place) } },
            )
        } else Composer(app, place, talk, ask)
    }
}

/** What goes along with the next thing said. */
@Composable
fun CallAttachments(app: Hub, key: String, draft: Draft) = Attachments(app, key, draft)

// --- What waits --------------------------------------------------------------------------------------

@Composable
private fun QueueBox(app: Hub, thread: String, waiting: List<Waiting>, folded: Boolean) {
    var opened by remember { mutableStateOf(false) }
    // What was there stays while it folds away.
    var shown by remember { mutableStateOf(waiting) }
    if (waiting.isNotEmpty()) shown = waiting
    val held = shown.any { it.held }
    val colors = look
    fun send(ids: List<String>?) = app.act { app.sourceOf(thread)?.sendNow(thread, ids) }
    Column(Modifier.padding(bottom = 6.dp).fillMaxWidth().boxed(colors.queue, colors.line).animateContentSize(spring(0.9f, 600f))) {
        if (shown.size == 1 && !folded) QueueRow(app, thread, shown[0], Modifier.height(48.dp), true) else {
            Row(Modifier.fillMaxWidth().height(40.dp).clickable { opened = !opened }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                val next = shown.firstOrNull()?.let(::waitingWords).orEmpty()
                Words(if (held) "${shown.size} paused · next: $next" else "${shown.size} queued · next: $next", Modifier.weight(1f), Type.note, colors.soft, 1)
                Box(Modifier.clip(Pill).clickable { send(null) }.padding(horizontal = 10.dp + corners.ends / 2, vertical = 10.dp)) { Words(if (shown.size == 1) "Send now" else "Send all", style = Type.button.copy(fontSize = Type.small.fontSize), color = colors.blue) }
                val turn by animateFloatAsState(if (opened) 180f else 0f, label = "arrow")
                IconButton(Icons.ChevronUp, if (opened) "Collapse" else "Show all", { opened = !opened }, Modifier.graphicsLayer { rotationZ = turn }, color = colors.soft, iconSize = 18.dp)
            }
            if (opened && !folded) LazyColumn(Modifier.heightIn(max = 216.dp)) {
                items(shown, key = { it.id }) { QueueRow(app, thread, it, Modifier.height(48.dp).animateItem(), true) }
            }
        }
        val problem = shown.firstNotNullOfOrNull { it.problem }
        if (problem != null) Words(problem, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), Type.note, colors.warn)
        else if (held && shown.size == 1) Words("Paused because the previous response was stopped.", Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), Type.note, colors.soft)
    }
}

private fun waitingWords(item: Waiting): String = item.text.trim().lineSequence().firstOrNull().orEmpty().ifBlank {
    when {
        item.pictures > 0 -> if (item.pictures == 1) "An image" else "${item.pictures} images"
        item.files > 0 -> if (item.files == 1) "A file" else "${item.files} files"
        else -> "A quote"
    }
}

@Composable
private fun QueueRow(app: Hub, thread: String, item: Waiting, modifier: Modifier, buttons: Boolean) = Row(modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    if (item.pictures > 0) Sign(Icons.Images, Modifier.padding(end = 8.dp), look.soft, 16.dp)
    if (item.files > 0) Sign(Icons.File, Modifier.padding(end = 8.dp), look.soft, 16.dp)
    Words(waitingWords(item), Modifier.weight(1f), Type.small, lines = 1)
    if (!buttons) return@Row
    fun back(edit: Boolean) = app.act {
        val source = app.sourceOf(thread) ?: return@act
        val turn = source.takeBack(thread, item.id)
        if (!edit) {
            app.stage.say("Removed from the queue", "Undo") { app.act { source.send(turn.copy(wait = true)) } }
            return@act
        }
        val mine = withContext(Dispatchers.IO) { app.draftOf(turn) }
        // What was in the box goes to wait in its place, so nothing is lost.
        val inBox = app.draft(thread)
        app.draft(thread) { mine }
        if (!inBox.empty) app.sendDraft(thread, inBox)
    }
    IconButton(Icons.Pencil, "Edit", { back(true) }, color = look.soft, iconSize = 17.dp)
    IconButton(Icons.Cross, "Remove", { back(false) }, color = look.soft, iconSize = 17.dp)
    Box(Modifier.clip(Pill).clickable(role = Role.Button) { app.act { app.sourceOf(thread)?.sendNow(thread, listOf(item.id)) } }.padding(horizontal = 8.dp, vertical = 10.dp)) {
        Words("Send now", style = Type.button.copy(fontSize = Type.small.fontSize), color = look.blue)
    }
}

// --- The box -----------------------------------------------------------------------------------------

/** What will answer the next message, and how hard it will think. Without an [id] nothing can answer yet, unless [stopped] is started. */
class Choice(val id: String?, val name: String, val levels: List<String>, val effort: String?, val sees: Boolean, val connection: Boolean, val stopped: Model? = null, val away: Boolean = false)

@Composable
fun choiceFor(app: Hub, place: Place, talk: Talk): Choice {
    if (sourceNow(place) === app.here) return choiceHere(app, place, talk)
    val head = talk.head
    val remote by app.remote.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val picks by app.picks.collectAsStateWithLifecycle()
    val models = remote?.models?.collectAsStateWithLifecycle()?.value
    val running = remote?.me?.collectAsStateWithLifecycle()?.value?.model ?: models?.now
    val open = place.kind == Place.CHAT
    // The list knows a chat's model before the chat itself is here.
    val listed = if (open && head == null) rowOf(homeNow(), place.id)?.model else null
    val wanted = if (open) picks[place.id] ?: (head?.model ?: listed)?.takeIf(::isConnection) else settings.onComputer
    val model = models?.settle(wanted, running, fresh = !open)
    val levels = model?.efforts ?: running?.efforts ?: emptyList()
    val effort = if (open) head?.let { if (it.thinking == false) "off" else it.effort } else settings.effort
    return Choice(
        model?.id ?: running?.id, modelName(model?.let { it.name.ifBlank { it.id } } ?: running?.name ?: running?.id ?: ""), levels,
        standsAt(effort, levels, if (model != null) model.usual else running?.usual),
        model?.sees ?: running?.vision ?: false, model != null && isConnection(model.id), away = model != null && !model.from.isNullOrBlank() && !model.near,
    ).let {
        if (model != null || running?.id != null) return@let it
        if (open && head == null && talk.messages.isEmpty() && !place.private) return@let Choice(null, "", emptyList(), null, false, false)
        val stopped = models?.stopped(wanted, talk.messages.lastOrNull { one -> one.info?.model != null }?.info?.model)
        Choice(null, stopped?.let { one -> modelName(one.name.ifBlank { one.id }) } ?: "Choose a model", emptyList(), null, stopped?.sees ?: false, false, stopped)
    }
}

/** The same for a chat on this phone: its model is on the phone too, or behind one of the phone's own keys. */
@Composable
private fun choiceHere(app: Hub, place: Place, talk: Talk): Choice {
    val settings by app.settings.collectAsStateWithLifecycle()
    val picks by app.picks.collectAsStateWithLifecycle()
    val models = app.here.models.collectAsStateWithLifecycle().value.models
    val open = place.kind == Place.CHAT
    val own = talk.head?.model ?: if (open) rowOf(homeNow(), place.id)?.model else null
    val picked = picks[place.id]?.takeIf { open }
    val wanted = if (open) picked ?: own else remember(models, settings.model) { app.modelHere()?.id }
    val model = models.firstOrNull { it.id == wanted }
        ?: return Choice(null, if (open && own == null) "" else "Choose a model", emptyList(), null, sees = true, connection = false)
    val effort = if (open && (picked == null || picked == own)) talk.head?.effort else settings.efforts[model.id]
    return Choice(model.id, modelName(model.name), model.efforts, standsAt(effort, model.efforts, model.usual), model.sees, false, away = model.from != null && !model.near)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(app: Hub, place: Place, talk: Talk, ask: Ask?) {
    val colors = look
    val feel = touch
    val keys = androidx.compose.ui.platform.LocalFocusManager.current
    val frame = LocalFrame.current
    val density = LocalDensity.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = sourceNow(place)
    val settings by app.settings.collectAsStateWithLifecycle()
    val key = app.draftKey(place)
    val drafts by app.drafts.collectAsStateWithLifecycle()
    val written by app.written.collectAsStateWithLifecycle()
    val draft = drafts[key] ?: Draft()
    val text = remember(key, written[key] ?: 0) { TextFieldState(app.draft(key).text) }
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect { now -> app.draft(key, typed = true) { if (it.text == now) it else it.copy(text = now) } } }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(frame.wishes) { if (frame.mayWrite()) runCatching { focus.requestFocus() } }

    val open = place.kind == Place.CHAT
    val outgoing by app.outgoing.collectAsStateWithLifecycle()
    val run = talk.run
    val working = open && (run != null || outgoing.any { it.thread == place.id && it.problem == null && !it.waiting })
    val choice = choiceFor(app, place, talk)
    val starting by app.starting.collectAsStateWithLifecycle()
    val mayWrite = source?.mayWrite != false
    val ears = rememberEars(app)
    // One line until something is written, then the words get a line of their own.
    val next = remember(talk.messages.lastOrNull(), settings.suggest) { if (settings.suggest) nextFor(talk.messages) else null }
        .takeIf { open && !working && mayWrite && ask == null && draft.empty && !ears.on && talk.queue.isEmpty() }
    val wide = focused || !draft.empty || ask != null || ears.on || ears.heard.isNotEmpty() || next != null
    val grown by animateFloatAsState(if (wide) 1f else 0f, spring(0.92f, 480f), label = "grown")
    LaunchedEffect(focused || !draft.empty || ears.on) { frame.writing = focused || !draft.empty || ears.on }
    val context = LocalContext.current

    val box = rememberAnchor()
    val call = rememberCalling(app, place)
    fun talk() {
        feel.tick()
        keys.clearFocus()
        val stopped = choice.stopped
        when {
            choice.id != null -> call()
            starting != null -> app.stage.say("${modelName(starting!!.name.ifBlank { starting!!.id })} is still loading.")
            stopped == null -> app.stage.open { ModelWindow(app, it, box, place) }
            remote?.mayAll != true -> app.stage.say("No model is loaded on your computer, and this phone doesn't have permission to load one.")
            else -> app.stage.open { layer -> StartModel(app, layer, stopped) { if (app.places.value.now == place) call() } }
        }
    }
    val project = if (open) talk.head?.project?.id else settings.project.takeIf { place.tab == Tabs.CODE }
    val commands = commandsFor(app, place, talk, box, project)
    fun run(command: Command) {
        feel.tick()
        // A sheet that comes up has the room to itself.
        keys.clearFocus()
        text.run(command)
    }
    fun send(other: Boolean = false) {
        if (app.draft(key).empty) return
        commands.calledBy(text.text)?.let { return run(it) }
        val reach = source?.reach?.value
        // Nothing can answer: say so here, before the message leaves the box. Out of reach nobody knows; then it waits to be sent.
        if (choice.id == null && reach == Reach.HERE && !working && (source === app.here || source?.models?.value?.let { it.known || it.models.isNotEmpty() } == true)) {
            val stopped = choice.stopped
            when {
                starting != null -> app.stage.say("${modelName(starting!!.name.ifBlank { starting!!.id })} is still loading.")
                stopped == null -> app.stage.open { ModelWindow(app, it, box, place) }
                remote?.mayAll != true -> app.stage.say("No model is loaded on your computer, and this phone doesn't have permission to load one.")
                else -> app.stage.open { layer ->
                    StartModel(app, layer, stopped, sends = true) {
                        // Whoever went on to something else in the meantime is not pulled back.
                        if (app.places.value.now == place) { app.send(place); keys.clearFocus() } else app.stage.say("${modelName(stopped.name.ifBlank { stopped.id })} is loaded. Your message is saved as a draft.")
                    }
                }
            }
            return
        }
        feel.catch()
        frame.reading = false
        val now = settings.sendAtOnce != other
        if (ask != null) {
            // Saying what to do instead is a no to what was asked.
            app.act { app.sourceOf(place.id)?.answer(ask.id, false) }
            app.send(place, atOnce = true)
        } else app.send(place, atOnce = now)
        // The answer needs the room the keyboard takes.
        keys.clearFocus()
    }

    fun keepWords() {
        feel.tick()
        ears.stop(keep = true) { words -> app.draft(key) { it.copy(text = listOf(it.text.trimEnd(), words).filter(String::isNotBlank).joinToString(" ")) } }
    }
    val hint = when {
        !mayWrite -> "View-only access"
        ears.on -> if (!ears.hears) "Starting" else if (ears.warming) "Listening. Text appears after a moment" else "Listening"
        ask != null -> "Or describe what to do instead"
        working -> if (settings.sendAtOnce) "Send directly" else "Queue a message"
        open -> "Reply"
        // With very large letters the model's name leaves room for one word.
        place.tab == Tabs.CODE -> if (density.fontScale > 1.35f) "Start" else "Start a session"
        else -> if (density.fontScale > 1.35f) "Ask" else "Ask anything"
    }
    SlashList(app, text, focused && mayWrite && ask == null && !ears.on, commands, box, project, ::run)
    WritingBox(
        grown,
        content = {
            // Over the words: what goes with the message.
            Column {
                Attachments(app, key, draft)
                if (choice.connection.not() && !choice.sees && draft.pictures.isNotEmpty()) {
                    Words("${choice.name} doesn't support images. Choose a model that does.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), Type.note, colors.warn)
                }
            }
            Unlearned(place.private) { BasicTextField(
                text,
                Modifier.focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) frame.reading = false }
                    .onPreviewKeyEvent {
                        // Only a real keyboard sends with Enter; on the screen it makes a new line.
                        val real = it.nativeKeyEvent.device?.isVirtual == false
                        if (real && it.key == Key.Enter && !it.isShiftPressed) { if (it.type == KeyEventType.KeyDown) send(); true } else false
                    }
                    .semantics { contentDescription = hint },
                enabled = mayWrite, textStyle = Type.body.copy(color = colors.ink), cursorBrush = SolidColor(colors.blue),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(1, 7),
                decorator = TextFieldDecorator { inner ->
                    Box {
                        // Only its own button takes it: a tap on the words is a wish to write something else.
                        if (text.text.isEmpty() && next != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            Words(next, Modifier.weight(1f, fill = false), color = colors.soft, lines = 2)
                            Box(
                                Modifier.padding(start = 10.dp).size(44.dp, 28.dp).boxed(colors.raised, colors.pressed, orRound(9.dp))
                                    .clickable(onClickLabel = "Use suggestion", role = Role.Button) { feel.tick(); app.draft(key) { it.copy(text = next) }; focus.requestFocus() }
                                    .semantics { contentDescription = "Use suggestion" },
                                Alignment.Center,
                            ) { Sign(Icons.ChevronRight, color = colors.soft, size = 16.dp) }
                        }
                        else if (text.text.isEmpty()) Words(ears.heard.ifEmpty { hint }, color = if (ears.heard.isEmpty()) colors.soft else colors.ink, lines = if (wide) Int.MAX_VALUE else 1)
                        // What is said goes on after what was typed.
                        if (text.text.isNotEmpty() && ears.heard.isNotEmpty()) Column {
                            inner()
                            Words(ears.heard, style = Type.body, color = colors.soft)
                        } else inner()
                    }
                },
            ) }
            if (ears.on) IconButton(Icons.Cross, "Discard", { ears.stop(keep = false) }, fill = colors.raised)
            else IconButton(Icons.Plus, "Add", { app.stage.open { PlusWindow(app, it, box, place, key, talk.head) } }, fill = colors.raised, enabled = mayWrite, iconSize = 22.dp)
            if (ears.on) Wave(ears, Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 6.dp)) else ModelName(app, place, choice, starting?.id, wide, grown, box)
            // They unfold when something changes here. On another page they are simply there: unfolding while the
            // pages change would have the whole box measured again for every picture of it.
            androidx.compose.runtime.key(place.tab, place.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (ears.on) IconButton(Icons.Tick, "Insert text", { keepWords() }, fill = colors.raised)
                    else IconButton(Icons.Mic, "Dictate", { feel.tick(); ears.start() }, fill = colors.raised, enabled = mayWrite)
                    AnimatedVisibility(working, enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start), exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
                        Box(
                            Modifier.padding(start = 6.dp).size(40.dp).clip(Pill).background(colors.raised).clickable(enabled = run != null && mayWrite, role = Role.Button) {
                                feel.catch()
                                app.act { run?.let { app.sourceOf(place.id)?.stop(place.id, it) } }
                            }.semantics { contentDescription = "Stop" },
                            Alignment.Center,
                        ) { Box(Modifier.size(13.dp).clip(RoundedCornerShape(3.dp)).background(if (run != null) colors.ink else colors.faint)) }
                    }
                    val ready = (!draft.empty || ears.on) && mayWrite
                    // Code is read and not listened to, so only a chat can be talked with.
                    val talks = place.tab == Tabs.CHAT && !ready && !working && mayWrite && ask == null && remote != null
                    AnimatedVisibility(talks, enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start), exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
                        IconButton(Icons.Talk, "Voice chat", { talk() }, Modifier.padding(start = 6.dp), color = colors.inkOnInk, fill = colors.ink, iconSize = 21.dp)
                    }
                    AnimatedVisibility(ready || (wide && !working && next == null && !talks), enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start), exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
                        val ground by animateColorAsState(if (ready) colors.send else colors.raised, tween(160), label = "send")
                        Box(
                            Modifier.padding(start = 6.dp).size(40.dp).clip(Pill).background(ground).combinedClickable(
                                enabled = ready, role = Role.Button,
                                onLongClickLabel = if (settings.sendAtOnce) "Queue" else "Send directly",
                                onLongClick = if (working) ({ feel.hold(); send(other = true) }) else null,
                            ) {
                                if (ears.on) ears.stop(keep = true) { words -> app.draft(key) { it.copy(text = listOf(it.text.trimEnd(), words).filter(String::isNotBlank).joinToString(" ")) }; send() } else send()
                            }.semantics { contentDescription = "Send" },
                            Alignment.Center,
                        ) { Sign(Icons.ArrowUp, color = if (ready) Color.White else colors.faint, size = 22.dp) }
                    }
                }
            }
        },
        modifier = Modifier.fillMaxWidth().anchor(box).then(if (place.private) Modifier.clip(MessageBox).background(colors.card).broken(colors.faint, corners.message) else Modifier.boxed(colors.card, colors.line, MessageBox)).writesInto(focus, mayWrite)
            .contentReceiver { content ->
                if (!content.hasMediaType(MediaType.Image)) return@contentReceiver content
                content.consume { item ->
                    val uri = item.uri ?: return@consume false
                    app.act { val picture = app.takePicture(uri); app.draft(key) { it.copy(pictures = it.pictures + picture) } }
                    true
                }
            },
    )
}

/**
 * The box things are written in. At rest it is one line; as [grown] goes to 1 the words get a line of their own.
 * Its parts in this order: what stands over the words, the words, the button on the left, the model's name, the buttons on the right.
 */
@Composable
fun WritingBox(grown: Float, modifier: Modifier, content: @Composable () -> Unit) {
    val begin = corners.words
    Layout(content, modifier) { items, room ->
        fun between(from: Float, to: Float) = from + (to - from) * grown
        val whole = room.maxWidth
        val free = Constraints(maxWidth = whole)
        val pad = 8.dp.roundToPx()
        val line = 56.dp.roundToPx()
        val over = items[0].measure(free)
        val add = items[2].measure(free)
        val tail = items[4].measure(free)
        val left = pad + add.width
        val right = whole - pad - tail.width
        // At rest the name stands behind the words, in a chat with little room for it.
        val name = items[3].measure(Constraints(maxWidth = between(minOf(right - left, whole * 2 / 5).toFloat(), (right - left - 12.dp.roundToPx()).toFloat()).roundToInt().coerceAtLeast(0)))
        val nameAt = between((right - name.width - 4.dp.roundToPx()).toFloat(), (left + 6.dp.roundToPx()).toFloat())
        val edge = begin.roundToPx()
        val restAt = left + 10.dp.roundToPx()
        val words = items[1].measure(
            between((nameAt - restAt - 6.dp.roundToPx()).coerceAtLeast(0f), (whole - 2 * edge).toFloat()).roundToInt().coerceAtLeast(0).let { Constraints(minWidth = it, maxWidth = it) },
        )
        val top = 14.dp.roundToPx()
        val high = between(maxOf(line, words.height + pad).toFloat(), (over.height + top + words.height + 6.dp.roundToPx() + line).toFloat()).roundToInt()
        val row = high - line
        layout(whole, high) {
            over.place(0, 0)
            words.place(between(restAt.toFloat(), edge.toFloat()).roundToInt(), between((high - words.height) / 2f, (over.height + top).toFloat()).roundToInt())
            add.place(pad, row + (line - add.height) / 2)
            name.place(nameAt.roundToInt(), row + (line - name.height) / 2)
            tail.place(right, row + (line - tail.height) / 2)
        }
    }
}

/** A broken line around what is not kept. */
private fun Modifier.broken(color: Color, corner: Dp) = drawWithContent {
    drawContent()
    val wide = 1.dp.toPx()
    drawRoundRect(
        color, Offset(wide / 2, wide / 2), Size(size.width - wide, size.height - wide), CornerRadius(corner.toPx() - wide / 2),
        style = Stroke(wide, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
    )
}

/** Asks the keyboard to learn nothing from what is typed inside. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Unlearned(on: Boolean, content: @Composable () -> Unit) {
    if (!on) return content()
    InterceptPlatformTextInput({ request, next ->
        next.startInputMethod(object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo) = request.createInputConnection(outAttributes).also {
                outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
        })
    }, content)
}

/** The model that answers is always in sight; how hard it thinks joins it while something is written. */
@Composable
private fun ModelName(app: Hub, place: Place, choice: Choice, starting: String?, wide: Boolean, grown: Float, box: Anchor) = Row(
    Modifier.height(40.dp).clip(Chip).background(look.raised.copy(alpha = look.raised.alpha * grown)).clickable(role = Role.Button) {
        app.stage.open { ModelWindow(app, it, box, place) }
    }.padding(horizontal = 6.dp + (7.dp + corners.chipEnds / 2) * grown),
    verticalAlignment = Alignment.CenterVertically,
) {
    Words(choice.name, Modifier.weight(1f, fill = false), Type.small, lerp(look.soft, look.ink, grown), 1)
    AnimatedVisibility(wide, enter = fadeIn() + expandHorizontally(), exit = fadeOut(tween(90)) + shrinkHorizontally()) {
        if (choice.stopped != null) Words(if (starting == choice.stopped.id) "Loading" else "Not loaded", Modifier.padding(start = 6.dp), Type.small, look.soft, 1)
        else if (choice.effort != null) {
            val highest = choice.levels.size > 2 && choice.effort == choice.levels.last()
            Words(effortName(choice.effort, choice.levels), Modifier.padding(start = 6.dp), Type.small, if (highest) look.logo else look.soft, 1)
        }
    }
}

@Composable
fun loaded(file: String): ImageBitmap? = produceState<ImageBitmap?>(null, file) {
    value = withContext(Dispatchers.IO) {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file, size)
        val fit = generateSequence(1) { it * 2 }.first { maxOf(size.outWidth, size.outHeight) / it <= 400 }
        BitmapFactory.decodeFile(file, BitmapFactory.Options().apply { inSampleSize = fit })?.asImageBitmap()
    }
}.value

@Composable
fun Attachments(app: Hub, key: String, draft: Draft) {
    if (draft.pictures.isEmpty() && draft.files.isEmpty() && draft.quotes.isEmpty()) return
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp), Arrangement.spacedBy(6.dp)) {
        draft.quotes.forEachIndexed { i, quote -> QuoteChip(app, key, i, quote) }
        if (draft.pictures.isNotEmpty() || draft.files.isNotEmpty()) Row(Modifier.keepsDrag().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            draft.pictures.forEach { picture -> PictureChip(app, key, picture) }
            draft.files.forEach { file ->
                Row(Modifier.height(PREVIEW).boxed(look.raised, look.line, SmallBox).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sign(Icons.File, color = look.soft)
                    Column(Modifier.padding(start = 10.dp).width(120.dp)) {
                        Words(file.name, style = Type.small, lines = 1)
                        Words(bytes(file.text.length.toLong()), style = Type.tiny, color = look.soft)
                    }
                    IconButton(Icons.Cross, "Remove ${file.name}", { app.takeAway(key, file.name) { d -> d.copy(files = d.files.filter { it.id != file.id }) } }, color = look.soft, iconSize = 16.dp)
                }
            }
        }
    }
}

/** Large enough that the finger's room around the X leaves the middle of the picture alone. */
private val PREVIEW = 84.dp

/** A picture on its way. A tap opens it to draw on or to hide things; the pencil says so. */
@Composable
private fun PictureChip(app: Hub, key: String, picture: DraftPicture) = Box(Modifier.size(PREVIEW).boxed(look.raised, look.line, SmallBox).clickable(onClickLabel = "Draw") {
    app.stage.open { PictureEditor(app, it, key, picture) }
}) {
    loaded(picture.file)?.let { Image(it, picture.name, Modifier.size(PREVIEW), contentScale = ContentScale.Crop) }
    Box(Modifier.align(Alignment.BottomStart).padding(3.dp).size(20.dp).clip(orRound(5.dp)).background(Color(0xB3100F0E)), Alignment.Center) { Sign(Icons.Pencil, color = Color.White, size = 12.dp) }
    Box(
        Modifier.align(Alignment.TopEnd).size(28.dp).clickable(role = Role.Button) { app.takeAway(key, "Image") { d -> d.copy(pictures = d.pictures.filter { it.id != picture.id }) } }
            .semantics { contentDescription = "Remove image" },
        Alignment.Center,
    ) { Box(Modifier.size(20.dp).clip(orRound(5.dp)).background(Color(0xB3100F0E)), Alignment.Center) { Sign(Icons.Cross, color = Color.White, size = 12.dp) } }
}

@Composable
private fun QuoteChip(app: Hub, key: String, at: Int, quote: Quoted) = Row(
    Modifier.fillMaxWidth().boxed(look.raised, look.line, SmallBox).clickable(onClickLabel = "Edit comment") { app.stage.open { QuoteNote(app, it, key, at, quote) } }.padding(start = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Sign(Icons.Quote, color = look.blue, size = 17.dp)
    Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Words(remember(quote.text) { Markdown.plain(quote.text) }, style = Type.note, color = look.soft, lines = 1)
        Words(quote.note.ifBlank { "Add a comment" }, style = Type.small, color = if (quote.note.isBlank()) look.faint else look.ink, lines = 2)
    }
    IconButton(Icons.Cross, "Remove quote", { app.takeAway(key, "Quote") { it.copy(quotes = it.quotes.filterIndexed { i, _ -> i != at }) } }, color = look.soft, iconSize = 16.dp)
}

@Composable
fun QuoteNote(app: Hub, layer: Layer, key: String, at: Int, quote: Quoted) {
    val note = remember { TextFieldState(quote.note) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun keep() {
        val words = note.text.toString().trim()
        app.draft(key) { it.copy(quotes = it.quotes.mapIndexed { i, q -> if (i == at) q.copy(note = words) else q }) }
    }
    // Only Cancel throws away what was typed.
    Question(layer, "Add a comment", remember(quote.text) { Markdown.plain(quote.text) }, "Save", { keep() }, onLeave = { keep() }) { Field(note, "Comment", Modifier.padding(top = 14.dp).fillMaxWidth().focusRequester(focus), single = false, maxLines = 5) }
}

// --- The + window ------------------------------------------------------------------------------------

/** Opens the phone's camera and hands over the photo. The window it was opened from goes away. */
@Composable
fun rememberCamera(app: Hub, layer: Layer, take: (DraftPicture) -> Unit): () -> Unit {
    val context = LocalContext.current
    val shot = remember { File(app.files.pictures, "camera.jpg") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        layer.close()
        if (taken) app.act {
            take(app.takePicture(Uri.fromFile(shot), mine = true))
            shot.delete()
        }
    }
    return {
        runCatching { camera.launch(androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", shot.also { it.parentFile?.mkdirs() })) }
            .onFailure { layer.close(); app.stage.say("There is no camera app.") }
    }
}

@Composable
private fun PlusWindow(app: Hub, layer: Layer, box: Anchor, place: Place, key: String, head: ThreadHead?) {
    // Most of the rest needs tools, and those run on a computer.
    val tools = sourceNow(place) !== app.here
    val context = LocalContext.current
    val settings by app.settings.collectAsStateWithLifecycle()
    val open = place.kind == Place.CHAT
    val search = if (open) head?.search == true else settings.search
    val mode = (if (open) head?.mode else settings.mode) ?: "auto"
    var page by remember { mutableStateOf(PlusPage.MAIN) }
    layer.onBack = { if (page != PlusPage.MAIN) { page = PlusPage.MAIN; true } else false }
    val remote by app.remote.collectAsStateWithLifecycle()
    val frame = LocalFrame.current
    val project = if (open) head?.project?.id else settings.project.takeIf { place.tab == Tabs.CODE }
    val apps by produceState<Connectors?>(null, remote, project) { value = if (tools) runCatching { remote?.connectors(project) }.getOrNull() else null }
    // What was tapped shows at once; the chat's own word on it follows.
    var tapped by remember { mutableStateOf<List<String>?>(null) }
    val used = (tapped ?: (if (open) head?.connectors else settings.connectors) ?: apps?.usual.orEmpty()).filter { id -> apps?.connectors.orEmpty().any { it.id == id && it.on } }
    val code = if (open) head?.project?.code == true else place.tab == Tabs.CODE
    val shown = if (mode == "plan" && !code) "auto" else mode
    val makes = if (open) head?.files != false else settings.files
    fun add(uris: List<Uri>) {
        layer.close()
        if (uris.isNotEmpty()) app.act { app.takeAll(key, uris) }
    }
    val camera = rememberCamera(app, layer) { picture -> app.draft(key) { it.copy(pictures = it.pictures + picture) } }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10), ::add)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::add)
    fun change(what: JsonObject) = app.act { app.sourceOf(place.id)?.change(place.id, what) }
    Window(layer, box.bounds.copy(right = box.bounds.left + 1f), 300.dp, "Add") {
        if (page == PlusPage.APPS) {
            WindowRow("Connectors", { page = PlusPage.MAIN }, Icons.ArrowLeft)
            WindowLine()
            val all = apps?.connectors
            when {
                all == null -> Words("Couldn't load connectors from ${app.worker()}.", Modifier.padding(18.dp, 10.dp), Type.small, look.soft)
                all.isEmpty() -> Words(if (remote?.way != null) "No apps are connected on ${app.worker()}. They can't be added from the phone yet." else "No apps are connected. Connect one on your computer in Settings > Connectors.", Modifier.padding(18.dp, 10.dp), Type.small, look.soft)
                else -> all.sortedByDescending { it.on }.forEach { one ->
                    val on = one.id in used
                    // Switching off is always fine; switching on is for a phone that may do everything.
                    val may = one.on && (on || remote?.mayAll == true)
                    WindowRow(one.name, {
                        val next = if (on) used - one.id else used + one.id
                        tapped = next
                        if (open) change(buildJsonObject { put("connectors", JsonArray(next.map(::JsonPrimitive))) }) else app.set { it.copy(connectors = next) }
                    }, Icons.Plug, detail = if (one.on) null else "Disabled on ${app.worker()}", enabled = may, end = { Switch(on) })
                }
            }
        } else if (page == PlusPage.MODES) {
            WindowRow("Permission", { page = PlusPage.MAIN }, Icons.ArrowLeft)
            WindowLine()
            MODES.filter { code || it.first != "plan" }.forEach { (value, name, note) ->
                WindowRow(name, {
                    if (open) change(buildJsonObject { put("mode", value) }) else app.set { it.copy(mode = value) }
                    layer.close()
                }, detail = note, chosen = shown == value)
            }
            if (head?.full == true) Words("This chat has full access, given on your computer.", Modifier.padding(16.dp, 8.dp), Type.note, look.warn)
        } else {
            WindowRow("Camera", camera, Icons.Camera)
            WindowRow("Photos", { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Icons.Images)
            WindowRow("Files", { files.launch(arrayOf("*/*")) }, Icons.Files)
            WindowLine()
            if (!tools) {
                WindowRow("Search the web", {
                    if (open) change(buildJsonObject { put("search", !search) }) else app.set { it.copy(search = !search) }
                }, Icons.Globe, end = { Switch(search) })
                WindowRow("Read responses aloud", { readAlways(app, !settings.aloud, place.id.takeIf { open }) }, Icons.Speaker, end = { Switch(settings.aloud) })
                return@Window
            }
            WindowRow("Connectors", { page = PlusPage.APPS }, Icons.Plug, end = {
                if (used.isNotEmpty()) Words("${used.size} on", style = Type.small, color = look.soft)
                Sign(Icons.ChevronRight, Modifier.padding(start = 4.dp), look.faint, 16.dp)
            })
            WindowRow("Skills", {
                layer.close()
                app.stage.open { SkillsSheet(app, it, project) { name ->
                    app.draft(key) { draft -> draft.copy(text = withSkill(draft.text, name)) }
                    app.scope.launch { app.stage.clear(); frame.write() }
                } }
            }, Icons.Book)
            WindowRow("Search the web", {
                if (open) change(buildJsonObject { put("search", !search) }) else app.set { it.copy(search = !search) }
            }, Icons.Globe, end = { Switch(search) })
            WindowRow("Read responses aloud", { readAlways(app, !settings.aloud, place.id.takeIf { open }) }, Icons.Speaker, end = { Switch(settings.aloud) })
            if (!code) WindowRow("Create files", {
                if (open) change(buildJsonObject { put("files", !makes) }) else app.set { it.copy(files = !makes) }
            }, Icons.FilePlus, end = { Switch(makes) })
            // Anywhere else the model reaches nothing of the person's own, and the computer goes by "Auto".
            if (code || used.isNotEmpty() || open && head?.project?.folder == true) WindowRow("Permission", { page = PlusPage.MODES }, Icons.Shield, end = {
                Words(MODES.firstOrNull { it.first == shown }?.second.orEmpty(), style = Type.small, color = look.soft)
                Sign(Icons.ChevronRight, Modifier.padding(start = 4.dp), look.faint, 16.dp)
            })
        }
    }
}

private enum class PlusPage { MAIN, MODES, APPS }

val MODES = listOf(
    Triple("ask", "Ask", "Asks before every change and command"),
    Triple("auto", "Auto", "Asks only when a step is risky"),
    Triple("plan", "Plan", "Read-only. Writes a plan"),
)

// --- Model and effort --------------------------------------------------------------------------------

@Composable
fun ModelWindow(app: Hub, layer: Layer, box: Anchor, place: Place) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val open = place.kind == Place.CHAT
    val source = sourceNow(place)
    // An open chat stays where it is, so it has only the models from there. A new one can go anywhere.
    val far = remote.takeIf { source !== app.here || !open }
    val phone = source === app.here || place.tab == Tabs.CHAT && !open
    val choice = choiceFor(app, place, talkOf(app, if (open) place.id else ""))
    val models = far?.models?.collectAsStateWithLifecycle()?.value?.models ?: emptyList()
    val own = if (phone) app.here.models.collectAsStateWithLifecycle().value.models else emptyList()
    LaunchedEffect(far) { runCatching { far?.refreshModels() } }
    LaunchedEffect(phone) { if (phone) app.here.refreshModels() }
    fun pick(model: Model) {
        pickModel(app, place, model)
        // Also when it was chosen already: that is a way to say "this one".
        layer.close()
    }
    @Composable
    fun Keyed(model: Model) = WindowRow(modelName(model.name), { pick(model) }, detail = model.from, chosen = model.id == choice.id, start = { Logo(makerOf(model), modelName(model.name)) })
    Window(layer, box.bounds, with(LocalDensity.current) { minOf(box.bounds.width.toDp(), 360.dp) }, "Model and effort") {
        val here = models.filter { it.from == null || it.near }.sortedByDescending { it.loaded }
        val connected = models.filter { it.from != null && !it.near }
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            // A connection can lead to a program of one's own, here or on another machine in the house.
            if (here.isNotEmpty()) WindowTitle(if (!phone && here.any { it.near }) "Local models" else "On ${app.worker()}")
            here.forEach { model ->
                WindowRow(modelName(model.name.ifBlank { model.id }), {
                    if (model.loaded) pick(model) else if (remote?.mayAll != true) app.stage.say("This phone doesn't have permission to load models. You can change this on your computer.")
                    else layer.close().also { app.stage.open { ask -> StartModel(app, ask, model) { pick(model) } } }
                }, detail = model.from?.let { if (model.state == "off") "$it · Off" else if (model.state == "starting") "$it · Starting" else it } ?: listOfNotNull(if (model.loaded) "Running" else "Not loaded", model.quant).joinToString(" · "), chosen = model.id == choice.id, start = { Logo(makerOf(model), modelName(model.name.ifBlank { model.id })) })
            }
            if (connected.isNotEmpty()) WindowTitle(if (phone) "API keys on ${app.worker()}" else "With an API key")
            connected.forEach { model -> Keyed(model) }
            if (far?.way != null && !phone && models.isEmpty()) KeyRows(app, layer, far)
            else if (far != null && !phone && models.isEmpty()) Words("No models yet. Download one on your computer.", Modifier.padding(16.dp), Type.small, look.soft)
            if (phone) {
                val (keyed, mine) = own.partition { it.from != null }
                WindowTitle("On this phone")
                mine.forEach { model -> WindowRow(modelName(model.name), { pick(model) }, detail = ownDetail(app, model), chosen = model.id == choice.id, start = { Logo(makerOf(model), modelName(model.name)) }) }
                WindowRow(if (mine.isEmpty()) "Download a model" else "Download another", { layer.close(); app.go(Place(Tabs.MODELS)) }, Icons.Download, if (mine.isEmpty()) "Works offline" else null)
                if (keyed.isNotEmpty()) {
                    WindowTitle(if (connected.isNotEmpty()) "API keys on this phone" else "With an API key")
                    val settings by app.settings.collectAsStateWithLifecycle()
                    // A company can have hundreds: in sight are the ones in use, and the rest is one tap away.
                    val near = if (keyed.size <= 6) keyed else (listOfNotNull(choice.id) + settings.lately).distinct().mapNotNull { id -> keyed.firstOrNull { it.id == id } }.take(5)
                    near.forEach { model -> Keyed(model) }
                    if (near.size < keyed.size) WindowRow("All ${keyed.size} models", { layer.close(); app.stage.open { KeyedSheet(app, it, place) } }, Icons.Search)
                }
            }
        }
        if (choice.levels.size > 1) {
            WindowLine()
            EffortBar(choice.levels, choice.effort, { level ->
                val id = choice.id
                if (source === app.here && id != null) app.set { it.copy(efforts = it.efforts + (id to level)) } else app.set { it.copy(effort = level) }
                if (open) app.act { app.sourceOf(place.id)?.change(place.id, buildJsonObject { put("effort", level) }) }
            }, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp))
            if (choice.id?.startsWith(Here.PHONE) == true) Words(
                choice.effort?.takeIf { it != "off" }?.let { "Thinks for up to about ${Engine.seconds(it)} seconds. Uses more battery" } ?: "Faster answers, less battery use",
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), Type.note, look.soft,
            )
        }
    }
}

/** Takes [model] for the next message of the open chat, or for new ones. */
fun pickModel(app: Hub, place: Place, model: Model) {
    if (place.kind == Place.CHAT) app.picks.value += place.id to model.id else app.set { it.copy(model = model.id, far = if (Here.owns(model.id)) it.far else model.id) }
    if (model.id.startsWith(Here.BEHIND)) app.set { it.copy(lately = (listOf(model.id) + it.lately).distinct().take(12)) }
}

/** The size of a model on this phone, and how fast it was here. */
@Composable
private fun ownDetail(app: Hub, model: Model): String {
    val own = app.phone.shelf.own.collectAsStateWithLifecycle().value.firstOrNull { Here.PHONE + it.id == model.id }
    return listOfNotNull(model.quant, own?.let { Shelf.gigabytes(it.size) }, own?.tps?.let { "${pace(it)} tok/s" }).joinToString(" · ")
}

fun pace(tps: Double) = if (tps >= 100) "${tps.toInt()}" else "%.1f".format(java.util.Locale.US, tps)

@Composable
fun StartModel(app: Hub, layer: Layer, model: Model, sends: Boolean = false, then: () -> Unit = {}) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val now = remote?.me?.collectAsStateWithLifecycle()?.value?.model
    Question(
        layer, "Load ${modelName(model.name.ifBlank { model.id })}?",
        if (now?.id != null) "${modelName(now.name ?: now.id)} will be unloaded first, including for chats on ${app.worker()}." else if (sends) "Your message is sent once the model has loaded. This can take a minute." else "The model loads on ${app.worker()}. This can take a minute.",
        "Load", { app.startModel(model, then) },
    )
}

// --- Project chips -----------------------------------------------------------------------------------

/** The project a new session works in: the one the page is about, the last one chosen, or the newest. */
fun workIn(home: Home, place: Place, settings: Settings): app.taude.data.Project? {
    val projects = home.projects.filter { it.code }
    return projects.firstOrNull { it.id == if (place.kind == Place.PROJECT) place.id else settings.project } ?: projects.maxByOrNull { it.at }
}

/** Which folder a new session works in. */
@Composable
private fun ProjectChips(app: Hub, place: Place, home: Home) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val projects = home.projects.filter { it.code }.sortedByDescending { it.at }
    val inside = place.kind == Place.PROJECT
    val more = remote?.mayAll == true
    val chosen = workIn(home, place, settings)
    LaunchedEffect(chosen?.id) { if (chosen != null && chosen.id != settings.project) app.set { it.copy(project = chosen.id) } }
    val at = rememberAnchor()
    Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
        if (chosen == null && more) Chip(Icons.Plus, "New project", { app.stage.open { NewProjectSheet(app, it) } })
        else if (chosen == null) Chip(Icons.Folder, "Open a folder on your computer first", null)
        else {
            Chip(Icons.Folder, chosen.name, if (!inside && (more || projects.size > 1)) ({ app.stage.open { ProjectWindow(app, it, at, projects) } }) else null, Modifier.anchor(at))
            if (!chosen.branch.isNullOrBlank()) Chip(Icons.Branch, chosen.branch, null)
        }
    }
}

@Composable
private fun ProjectWindow(app: Hub, layer: Layer, at: Anchor, projects: List<app.taude.data.Project>) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    Window(layer, at.bounds, 300.dp, "Project") {
        projects.forEach { project ->
            WindowRow(project.name, { app.set { it.copy(project = project.id) }; layer.close() }, Icons.Folder, project.folder, detailLines = 2, chosen = project.id == settings.project)
        }
        remote?.takeIf { it.mayAll }?.let { source ->
            WindowRow("New project", { layer.close(); app.stage.open { NewProjectSheet(app, it) } }, Icons.Plus)
            WindowRow("From GitHub", { layer.close(); app.stage.open { RepositorySheet(app, it, source) } }, Icons.GitHub)
        }
    }
}

@Composable
fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, on: Boolean = false) = Row(
    modifier.height(36.dp).boxed(if (on) look.blueWash else look.card, if (on) look.blueWash else look.line, Pill)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) {
        Sign(icon, color = if (on) look.blue else look.soft, size = 16.dp)
        Spacer(Modifier.width(7.dp))
    }
    Words(text, Modifier.weight(1f, fill = false), Type.note, if (on) look.blue else look.ink, 1)
    if (onClick != null) Sign(Icons.ChevronDown, Modifier.padding(start = 4.dp), look.faint, 14.dp)
}
