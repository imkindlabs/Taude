// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Message
import app.taude.data.Found
import app.taude.data.Home
import app.taude.data.Pull
import app.taude.data.Reach
import app.taude.data.Row as Chat
import app.taude.data.Tabs
import app.taude.nav.Place
import app.taude.nav.Places
import app.taude.text.Markdown
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Chats chosen by holding one: while there are some, a tap chooses instead of opening. */
val chosenChats = mutableStateSetOf<String>()

// --- What can be done with a chat ----------------------------------------------------------------------

private fun Hub.edit(chat: String, name: String, value: Any?) = act {
    sourceOf(chat)?.change(chat, buildJsonObject { if (value is Boolean) put(name, value) else put(name, value as String?) })
}

fun archive(app: Hub, chats: List<Chat>) {
    chats.forEach { app.edit(it.id, "archived", true) }
    app.stage.say(if (chats.size == 1) "Archived" else "${chats.size} archived", "Undo") { chats.forEach { app.edit(it.id, "archived", false) } }
}

/** A chat that works goes on working when it is out of sight, so that is asked first. */
fun archiveAsking(app: Hub, chat: Chat) {
    if (chat.run == null) archive(app, listOf(chat)) else app.stage.open {
        Question(it, "Archive this active chat?", "${if (Place.isHere(chat.id)) "The response continues in the background" else "The task continues on ${app.worker()}"}. You can find the chat under Archived.", "Archive", { archive(app, listOf(chat)) })
    }
}

fun askDelete(app: Hub, chats: List<Pair<String, String>>, then: () -> Unit = {}) = app.stage.open {
    Question(
        it, if (chats.size == 1) "Delete this chat?" else "Delete ${chats.size} chats?",
        (if (chats.size == 1) "“${chats[0].second.ifBlank { "New chat" }}” will be deleted" else "These chats will be deleted") + (if (chats.all { (id, _) -> Place.isHere(id) }) "" else " on ${app.worker()} too") + ". This can't be undone.",
        "Delete", {
            then()
            app.act { chats.forEach { (id, _) -> app.sourceOf(id)?.delete(id); app.forgetPlace(id) } }
        }, warn = true,
    )
}

@Composable
fun RenameChat(app: Hub, layer: Layer, id: String, now: String) {
    val name = remember { TextFieldState(now) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Question(layer, "Rename", null, "Save", { app.edit(id, "title", name.text.toString().trim()) }, enabled = name.text.isNotBlank()) {
        Field(name, "Name", Modifier.padding(top = 14.dp).fillMaxWidth().focusRequester(focus), onDone = { if (name.text.isNotBlank()) { layer.close(); app.edit(id, "title", name.text.toString().trim()) } })
    }
}

/** Everything about the open chat in one sheet. */
/** The small window of a chat, out of its three dots or its name. */
@Composable
fun ChatMenu(app: Hub, layer: Layer, place: Place, at: Anchor) {
    val home = homeNow()
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val talk = talkOf(app, place.id)
    val row = rowOf(home, place.id)
    val title = talk.head?.title ?: row?.title ?: place.title
    val may = sourceNow(place)?.mayWrite == true
    val model = talk.head?.model
    fun then(open: (Layer) -> @Composable () -> Unit) { layer.close(); app.stage.open { open(it)() } }
    Window(layer, at.bounds, 264.dp, title.ifBlank { "New chat" }) {
        if (place.private) {
            WindowRow("Save chat", { layer.close(); app.keepPrivate(place.id) }, Icons.Download, if (Place.isHere(place.id)) "Moves to your chats" else "Moves to your chats on ${app.worker()}", enabled = talk.run == null && talk.messages.isNotEmpty())
            WindowRow("End chat", { layer.close(); Blackout.then { app.endPrivate(place.id) } }, Icons.Bin, "Deletes the chat", warn = true)
        } else {
            talk.head?.project?.let { project ->
                WindowRow("Changed files", { then { { ChangesSheet(app, it, project.id, project.name) } } }, Icons.Commit)
                WindowRow("Project files", { then { { ProjectFilesSheet(app, it, project.id, project.name) } } }, Icons.Folder)
                if (remote?.mayAll == true) WindowRow("Websites", { then { { SitesSheet(app, it, place.id) } } }, Icons.Globe)
                val behind = talk.head.background
                WindowRow("Background tasks", { then { { BehindSheet(app, it, place.id) } } }, Icons.Terminal, end = { if (behind > 0) Words("$behind", style = Type.small, color = look.blue) })
                WindowLine()
            }
            val files = Filed.of(place.id).size
            if (files > 0) WindowRow("Files", { then { { ChatFilesSheet(app, it, place.id) } } }, Icons.Files, end = { Words("$files", style = Type.small, color = look.blue) })
            val pins = talk.head?.pins.orEmpty()
            if (pins.isNotEmpty()) {
                WindowRow("Pinned responses", { then { { PinsSheet(app, it, place) } } }, Icons.Pinned, end = { Words("${pins.size}", style = Type.small, color = look.blue) })
                WindowLine()
            }
            if (may) {
                val pinned = row?.pinned == true
                WindowRow(if (pinned) "Unpin" else "Pin", { layer.close(); app.edit(place.id, "pinned", !pinned) }, if (pinned) Icons.Unpin else Icons.Pin)
                WindowRow("Rename", { then { { RenameChat(app, it, place.id, title) } } }, Icons.Pencil)
            }
            WindowRow("Share", { layer.close(); shareText(context, asText(title, talk.messages)) }, Icons.Share, enabled = talk.messages.isNotEmpty())
            if (may) {
                WindowLine()
                WindowRow("Archive", { layer.close(); if (row != null) archiveAsking(app, row) else app.edit(place.id, "archived", true) }, Icons.Archive)
                WindowRow("Delete", { layer.close(); askDelete(app, listOf(place.id to title)) { app.forgetPlace(place.id) } }, Icons.Bin, warn = true)
            }
        }
        // A model of this phone has a number for an id, so it goes by the name it answered under.
        val by = if (Place.isHere(place.id)) talk.messages.lastOrNull { it.info?.model != null }?.info?.model else model
        if (!by.isNullOrBlank()) {
            WindowLine()
            Words("Response from ${modelName(by)}", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Type.note, look.soft)
        }
    }
}

/** A chat as plain text to hand on: who said what, without the steps in between. */
fun asText(title: String, messages: List<Message>): String = buildString {
    append(title.ifBlank { "Chat" }).append("\n")
    messages.filter { it.text.isNotBlank() }.forEach { append("\n").append(if (it.mine) "You:" else "Assistant:").append("\n").append(it.text.trim()).append("\n") }
}

@Composable
private fun RowMenu(app: Hub, layer: Layer, chat: Chat) = Sheet(layer, chat.title) {
    Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
        Line("Rename", icon = Icons.Pencil, value = "", onClick = { layer.close(); app.stage.open { RenameChat(app, it, chat.id, chat.title) } })
        Line(if (chat.pinned) "Unpin" else "Pin", icon = if (chat.pinned) Icons.Unpin else Icons.Pin, value = "", onClick = { layer.close(); app.edit(chat.id, "pinned", !chat.pinned) })
        Line("Archive", icon = Icons.Archive, value = "", onClick = { layer.close(); archiveAsking(app, chat) })
        Line("Select", icon = Icons.Select, value = "", onClick = { layer.close(); chosenChats += chat.id })
        Line("Delete", icon = Icons.Bin, color = look.warn, onClick = { layer.close(); askDelete(app, listOf(chat.id to chat.title)) })
    }
    SheetEnd()
}

// --- A row ---------------------------------------------------------------------------------------------

/** How a chat stands, or nothing when there is nothing to know about it. The same signs as on the computer. */
@Composable
fun ChatSign(chat: Chat, unread: Boolean, modifier: Modifier = Modifier) = when {
    chat.state == Chat.ASK -> Box(
        modifier.size(18.dp).clip(orRound(5.dp)).background(look.amber).semantics { contentDescription = "Needs input" }, Alignment.Center,
    ) { Words("?", style = Type.button.copy(fontSize = Type.tiny.fontSize, lineHeight = Type.tiny.lineHeight), color = androidx.compose.ui.graphics.Color.Black) }
    chat.state == Chat.WORK -> Working(modifier)
    chat.state == Chat.FAILED -> Sign(Icons.Alert, modifier.semantics { contentDescription = "Failed" }, look.warn, 18.dp)
    unread -> Sign(Icons.Tick, modifier.semantics { contentDescription = "Unread" }, look.blue, 19.dp)
    else -> {}
}

val Chat.quiet get() = state != Chat.ASK && state != Chat.WORK && state != Chat.FAILED

/** A chat in a list. Pulled to the left it shows Pin and Archive; pulled far it archives at once. */
@Composable
fun ChatRow(app: Hub, chat: Chat, project: String?, modifier: Modifier = Modifier, swipes: Boolean = true) {
    val feel = touch
    val scope = rememberCoroutineScope()
    val remote by app.remote.collectAsStateWithLifecycle()
    val may = remote?.mayWrite == true
    val pulled = remember { Animatable(0f) }
    val density = LocalDensity.current
    val open = with(density) { 152.dp.toPx() }
    var wide by remember { mutableStateOf(0) }
    var caught by remember { mutableStateOf(false) }
    val working = chat.run != null
    val unread = chat.id in app.unread.collectAsStateWithLifecycle().value
    val chosen = chat.id in chosenChats
    val shut = { scope.launch { pulled.animateTo(0f, spring(0.9f, 500f)) } }

    // Where the finger has it; what is on the screen follows a moment later.
    val held = remember { floatArrayOf(0f) }
    val pull = object : Sideways {
        override fun begins(right: Boolean): Boolean {
            held[0] = pulled.value
            return may && chosenChats.isEmpty() && (!right || pulled.value < -1f)
        }

        override fun moves(by: Float) {
            val next = (held[0] + by).coerceIn(if (working) -open * 1.15f else -wide.toFloat(), 0f)
            val far = !working && next < -wide * 0.6f
            if (far != caught) {
                caught = far
                feel.catch()
            }
            held[0] = next
            scope.launch { pulled.snapTo(next) }
        }

        override fun ends(speed: Float) {
            scope.launch {
                if (caught) {
                    pulled.animateTo(-wide.toFloat(), spring(1f, 700f))
                    archive(app, listOf(chat))
                    delay(400)
                    caught = false
                    pulled.snapTo(0f)
                } else pulled.animateTo(if (held[0] + speed * 0.08f < -open * 0.5f) -open else 0f, spring(0.9f, 500f))
            }
        }
    }
    Box(modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).onSizeChanged { wide = it.width }) {
        if (pulled.value < 0f) Row(Modifier.fillMaxSize().padding(vertical = 4.dp), Arrangement.spacedBy(4.dp, Alignment.End)) {
            if (!caught) SwipeBox(if (chat.pinned) Icons.Unpin else Icons.Pin, if (chat.pinned) "Unpin" else "Pin", look.raised) { shut(); app.edit(chat.id, "pinned", !chat.pinned) }
            SwipeBox(Icons.Archive, "Archive", if (caught) look.blueFill else look.line, if (caught) Modifier.weight(1f) else Modifier) { shut(); archiveAsking(app, chat) }
        }
        Row(
            Modifier.offset { IntOffset(pulled.value.roundToInt(), 0) }.fillMaxWidth().clip(SmallBox).background(look.page)
                .then(if (swipes) Modifier.sideways(pull) else Modifier)
                .combinedClickable(
                    onLongClickLabel = "Actions", onLongClick = { if (may) { feel.hold(); if (chosenChats.isEmpty()) app.stage.open { RowMenu(app, it, chat) } else chosenChats += chat.id } },
                ) {
                    when {
                        chosenChats.isNotEmpty() -> if (chosen) chosenChats -= chat.id else chosenChats += chat.id
                        pulled.value < -1f -> shut()
                        else -> app.openChat(chat)
                    }
                }
                .semantics {
                    if (may) customActions = listOf(
                        CustomAccessibilityAction(if (chat.pinned) "Unpin" else "Pin") { app.edit(chat.id, "pinned", !chat.pinned); true },
                        CustomAccessibilityAction("Archive") { archiveAsking(app, chat); true },
                    )
                }
                .heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(chosenChats.isNotEmpty(), enter = expandHorizontally(spring(0.9f, 500f)) + fadeIn(), exit = shrinkHorizontally(spring(0.95f, 600f)) + fadeOut()) { Box(Modifier.padding(end = 14.dp)) { ChosenBox(chosen) } }
            Column(Modifier.weight(1f)) {
                Words(chat.title, style = if (unread) Type.row.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else Type.row, lines = 1)
                val active = chat.state == Chat.ASK || chat.state == Chat.WORK
                val second = when {
                    active -> doing(chat)
                    chat.state == Chat.FAILED -> listOfNotNull(project, "Failed").joinToString(" · ")
                    else -> listOfNotNull(project, remember(chat.line) { Markdown.plain(chat.line).replace(Regex("\\s+"), " ").trim() }.takeIf { it.isNotEmpty() }).joinToString(" · ")
                }
                val waits = if (chat.waiting > 0) " · ${chat.waiting} queued" else ""
                val pull = chat.pull?.takeIf { !active && it.state != Pull.MERGED }
                if (second.isNotBlank() || waits.isNotEmpty() || pull != null) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words((second + waits).removePrefix(" · "), Modifier.weight(1f, fill = false), Type.small, if (chat.state == Chat.ASK) look.ink else look.soft, 1)
                    if (pull != null) Counts(pull.added, pull.removed)
                }
            }
            // How the chat stands, then its pull request, then the time when neither has more to say.
            Row(Modifier.padding(start = 14.dp).widthIn(min = 20.dp), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
                ChatSign(chat, unread)
                chat.pull?.let {
                    if (it.failed) Sign(Icons.Failed, Modifier.semantics { contentDescription = "Checks failed" }, look.warn, 19.dp)
                    Sign(pullSign(it), Modifier.semantics { contentDescription = "Pull request ${it.number}, ${if (it.conflicts) "conflicts" else it.state}" }, pullColor(it, look), 19.dp)
                }
                if (chat.quiet && !unread && chat.pull == null) {
                    if (chat.pinned) Sign(Icons.Pin, color = look.faint, size = 14.dp)
                    Words(agoShort(chat.at), style = Type.note, color = look.faint)
                }
            }
        }
    }
}

/** A box that is ticked for what is chosen. */
@Composable
fun ChosenBox(on: Boolean) = Box(
    Modifier.size(22.dp).boxed(if (on) look.blueFill else androidx.compose.ui.graphics.Color.Transparent, if (on) look.blueFill else look.faint, orRound(6.dp)),
    Alignment.Center,
) { if (on) Sign(Icons.Tick, color = androidx.compose.ui.graphics.Color.White, size = 15.dp) }

@Composable
private fun SwipeBox(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, fill: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(
    modifier.width(72.dp).fillMaxHeight().clip(Chip).background(fill).clickable(role = Role.Button, onClick = onClick),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Sign(icon, size = 18.dp)
    Words(name, Modifier.padding(top = 3.dp), Type.tiny)
}

// --- The Code page -------------------------------------------------------------------------------------

private var archivedShown by mutableStateOf(false)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 16.dp, top = 16.dp, bottom = 8.dp), Alignment.BottomStart) { Words(text, Modifier.semantics { heading() }, Type.section, look.soft) }

/** What needs somebody comes first, however the rest is grouped. */
fun grouped(all: List<Chat>, by: String, projects: Map<String, String>): List<Pair<String, List<Chat>>> {
    val left = all.toMutableList()
    fun take(name: String, which: (Chat) -> Boolean) = name to left.filter(which).also { left -= it.toSet() }
    val first = mutableListOf(take("Needs input") { it.state == Chat.ASK }, take("Working") { it.state == Chat.WORK })
    val rest = when (by) {
        "status" -> listOf(
            take("Failed") { it.state == Chat.FAILED },
            take("Pull request open") { it.pull?.state == Pull.OPEN || it.pull?.state == Pull.DRAFT },
            take("Merged") { it.pull?.state == Pull.MERGED },
            "Done" to left.toList(),
        )
        "project" -> { first += take("Pinned") { it.pinned }; left.groupBy { projects[it.project] ?: "Other" }.toList() }
        "none" -> { first += take("Pinned") { it.pinned }; listOf("Recent" to left.toList()) }
        else -> { first += take("Pinned") { it.pinned }; left.groupBy { dayName(it.at) }.toList() }
    }
    return (first + rest).filter { it.second.isNotEmpty() }
}

@Composable
fun CodePage(app: Hub, home: Home, place: Place) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val inside = place.kind == Place.PROJECT
    val names = remember(home.projects) { home.projects.associate { it.id to it.name } }
    val put by produceState<List<Chat>>(emptyList(), archivedShown, remote, home.threads.size) {
        value = if (archivedShown) app.archived() else emptyList()
    }
    val all = (if (archivedShown) put else home.threads).filter { if (inside) it.project == place.id else it.code }
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val reach = reachNow()
    val away = reach == Reach.REFUSED || reach == Reach.UNLINKED || reach == Reach.AWAY && home.projects.isEmpty()
    if (all.isEmpty() && archivedShown) return Box(Modifier.fillMaxSize().padding(bottom = under), Alignment.Center) {
        Empty(Icons.Archive, "No archived chats", "Archived chats appear here.") { WideButton("Back to all", { archivedShown = false }) }
    }
    if (all.isEmpty()) return Column(Modifier.fillMaxSize()) {
        if (!inside) Box(Modifier.padding(8.dp)) { Devices(app) }
        val project = workIn(home, place, settings)
        Box(Modifier.weight(1f)) {
            // Why nothing is here comes before what could be here.
            if (away) Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = under), Alignment.Center) { AwayNote(app) }
            else if (project == null) FirstProject(app)
            else CodeStart(app, place, project)
        }
    }
    val groups: List<Pair<String, List<Chat>>> = remember(all, settings.group, archivedShown, names) { grouped(all, if (inside && settings.group == "project") "date" else settings.group, names) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = under)) {
        if (!inside && !archivedShown) item("devices") { Devices(app) }
        if (reach != Reach.HERE && reach != Reach.LOOKING) item("away") { Box(Modifier.padding(top = 6.dp)) { AwayNote(app) } }
        if (archivedShown) item("archived") { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Words("Archived", Modifier.weight(1f), Type.head); Tap("Back to all") { archivedShown = false } } }
        groups.forEach { (name, rows) ->
            item("h-$name", "heading") { Heading(name, Modifier.animateItem()) }
            items(rows, { it.id }, { "chat" }) { chat ->
                if (archivedShown) ArchivedRow(app, chat) else ChatRow(app, chat, if (inside || settings.group == "project") null else names[chat.project], Modifier.animateItem())
            }
        }
    }
}

/** The machines work can happen on, side by side. A tap moves the work there; on the one in use it opens that one's page. */
@Composable
private fun Devices(app: Hub) {
    val all by app.computers.collectAsStateWithLifecycle()
    val now by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val feel = touch
    val at = rememberLazyListState(all.indexOfFirst { it.id == now?.id }.coerceAtLeast(0))
    Column {
        Row {
            Heading("Devices", Modifier.weight(1f).alignByBaseline())
            Row(
                Modifier.alignByBaseline().clip(Pill).clickable(role = Role.Button) { app.stage.open { LinkSheet(app, it) } }.heightIn(min = 44.dp).padding(horizontal = 12.dp),
                Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
            ) {
                Sign(Icons.Plus, size = 17.dp)
                Words("Add device", style = Type.small)
            }
        }
        LazyRow(state = at, contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(all, { it.id }) { one ->
                val here = one.id == now?.id
                // One alone and two take the whole width. The third one looks out at the edge.
                val share = when (all.size) { 1 -> 1f; 2 -> 0.488f; else -> 0.44f }
                Row(
                    Modifier.fillParentMaxWidth(share).clip(SmallBox).background(if (here) look.raised else look.card)
                        .clickable(role = Role.Button, onClickLabel = if (here) "Open details" else "Use this computer") {
                            feel.tick()
                            if (here) app.go(Place(Tabs.COMPUTER)) else app.use(one)
                        }
                        .semantics(mergeDescendants = true) { selected = here }
                        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Sign(if (one.berth != null) Icons.Server else Icons.Computer, color = if (here) look.ink else look.soft, size = 22.dp)
                        if (here) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp).size(9.dp).clip(orRound(3.dp)).background(reachColor(reach)))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Words(one.name, style = Type.label, color = if (here) look.ink else look.soft, lines = 1)
                        Words(if (here) reachWords(reach) else if (one.seenAt > 0) "Seen ${ago(one.seenAt)}" else "Never connected", style = Type.note, color = look.soft, lines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchivedRow(app: Hub, chat: Chat) = Row(Modifier.fillMaxWidth().clip(SmallBox).clickable { app.openChat(chat) }.heightIn(min = 60.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(chat.title, Modifier.weight(1f), Type.row, lines = 1)
    Tap("Unarchive") { app.edit(chat.id, "archived", false); app.stage.say("Restored to the list") }
}

/** The header while chats are being chosen. */
@Composable
fun ChoosingHeader(app: Hub, home: Home) {
    val at = rememberAnchor()
    val rows = home.threads.filter { it.id in chosenChats }
    // One that is deleted on the computer meanwhile is no longer chosen.
    LaunchedEffect(rows.size) { if (rows.isEmpty()) chosenChats.clear() else chosenChats.retainAll(rows.map { it.id }.toSet()) }
    BackHandler { chosenChats.clear() }
    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Icons.Cross, "Cancel selection", { chosenChats.clear() }, fill = look.knob, shape = joined(first = true, last = true), size = KEY, iconSize = 23.dp)
        Words("${rows.size} selected", Modifier.weight(1f).padding(horizontal = 14.dp), Type.title.copy(fontSize = Type.head.fontSize, lineHeight = Type.head.lineHeight), lines = 1)
        IconButton(Icons.Archive, "Archive", { archive(app, rows); chosenChats.clear() }, fill = look.knob, shape = joined(first = true, last = false), size = KEY, iconSize = 22.dp)
        Spacer(Modifier.width(2.dp))
        IconButton(Icons.More, "More", {
            app.stage.open { layer ->
                Window(layer, at.bounds, 230.dp, "Selected chats") {
                    val pin = rows.any { !it.pinned }
                    WindowRow("Select all", { layer.close(); chosenChats += home.threads.filter { it.code }.map { it.id } }, Icons.Checklist)
                    WindowRow(if (pin) "Pin" else "Unpin", { layer.close(); rows.forEach { app.edit(it.id, "pinned", pin) }; chosenChats.clear() }, if (pin) Icons.Pin else Icons.Unpin)
                    WindowLine()
                    WindowRow("Delete", { layer.close(); askDelete(app, rows.map { it.id to it.title }) { chosenChats.clear() } }, Icons.Bin, warn = true)
                }
            }
        }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = true), size = KEY, iconSize = 22.dp)
    }
}

@Composable
fun AwayNote(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val computer = remote?.computer?.collectAsStateWithLifecycle()?.value ?: return
    val reach = reachNow()
    if (reach == Reach.UNLINKED) return Column(Modifier.fillMaxWidth().padding(4.dp).boxed(look.warnWash, look.warnWash).padding(14.dp)) {
        Words("${computer.name} is no longer linked to this phone", style = Type.label, color = look.warn)
        Words("The link was removed there. Copies on this phone remain readable.", Modifier.padding(top = 4.dp), Type.small)
        WideButton("Link again", { app.stage.open { LinkSheet(app, it) } }, Modifier.padding(top = 12.dp), height = 44.dp)
    }
    if (reach == Reach.REFUSED) return Column(Modifier.fillMaxWidth().padding(4.dp).boxed(look.card, look.line).padding(14.dp)) {
        Words("${computer.name} is online but rejected this phone", style = Type.label)
        val said = troubleNow()
        // At a cloud machine it is this app that noticed, and it says what to do.
        val why = if (computer.berth != null && said.isNotBlank()) said else (if (said.isBlank()) "" else "Details: $said".trimEnd('.') + ". ") + "Updating Taude there often helps. This phone retries automatically."
        Words(why, Modifier.padding(top = 4.dp), Type.small, look.soft)
        Row(Modifier.padding(top = 8.dp)) {
            Tap("Try again") { app.nudge() }
            remote?.let { source -> Tap("Remove the link") { askUnlink(app, source) } }
        }
    }
    if (reach != Reach.AWAY) return
    Row(Modifier.fillMaxWidth().padding(4.dp).boxed(look.card, look.line).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(Icons.WifiOff, color = look.soft, size = 18.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Words("${computer.name} can't be reached", style = Type.small)
            // On a rented machine Taude is started from here.
            val check = if (computer.berth != null) "Make sure it's on." else "Make sure it's on and Taude is open."
            Words(if (computer.seenAt > 0) "Last seen ${ago(computer.seenAt)}. $check" else check, style = Type.note, color = look.soft)
        }
        Tap("Try again") { app.nudge() }
    }
}

@Composable
fun CodeActions(app: Hub) {
    val at = rememberAnchor()
    IconButton(Icons.Search, "Search", { openSearch(app) }, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
    IconButton(Icons.More, "List options", { app.stage.open { ListWindow(app, it, at) } }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
}

@Composable
private fun ListWindow(app: Hub, layer: Layer, at: Anchor) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val current = LocalFrame.current
    fun group(by: String) { app.set { it.copy(group = by) }; layer.close() }
    Window(layer, at.bounds, 240.dp, "List options") {
        WindowRow("All", { archivedShown = false; layer.close() }, Icons.List, chosen = !archivedShown)
        WindowRow("Archived", { archivedShown = true; current.title.shrunk = 0f; layer.close() }, Icons.Archive, chosen = archivedShown)
        WindowLine()
        WindowTitle("Group by")
        WindowRow("Date", { group("date") }, Icons.Clock, chosen = settings.group == "date")
        WindowRow("Status", { group("status") }, Icons.Checklist, chosen = settings.group == "status")
        WindowRow("Project", { group("project") }, Icons.Folder, chosen = settings.group == "project")
        WindowRow("None", { group("none") }, Icons.List, chosen = settings.group == "none")
    }
}

// --- Searching -----------------------------------------------------------------------------------------

fun openSearch(app: Hub) = app.stage.open { SearchSheet(app, it) }

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun SearchSheet(app: Hub, layer: Layer) {
    var only by rememberSaveable { mutableStateOf("all") }
    val filterAt = rememberAnchor()
    val source by app.remote.collectAsStateWithLifecycle()
    val put by produceState<List<Chat>>(emptyList(), only, source) {
        if (only == "archived") value = app.archived()
    }
    val home = homeNow()
    val words = remember { TextFieldState() }
    val focus = remember { FocusRequester() }
    var found by remember { mutableStateOf<List<Found>?>(null) }
    var looking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        snapshotFlow { words.text.toString().trim() }.debounce(220).collect { text ->
            if (text.length < 2) {
                found = null
                return@collect
            }
            looking = true
            found = app.find(text)
            looking = false
        }
    }
    Sheet(layer, "Search", full = true) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            SearchField(words, "Search titles and messages", Modifier.weight(1f).focusRequester(focus))
            IconButton(Icons.Filter, "Filter", {
                app.stage.open { small ->
                    Window(small, filterAt.bounds, 230.dp, "Show only") {
                        ONLY.forEach { (key, name, icon) ->
                            WindowRow(name, { only = key; small.close() }, icon, chosen = only == key)
                            if (key == "all" || key == "asks") WindowLine()
                        }
                    }
                }
            }, Modifier.anchor(filterAt), color = if (only == "all") look.ink else look.blue, fill = if (only == "all") look.raised else look.blueWash, size = SEARCH, iconSize = 20.dp)
        }
        val typed = words.text.toString().trim().lowercase()
        val rows = if (only == "archived") put.filter { typed.length < 2 || typed in it.title.lowercase() }.map { Found(it.id, it.title, it.at) }
        else (found ?: home.threads.map { Found(it.id, it.title, it.at) }).filter { hit -> only == "all" || rowOf(home, hit.id)?.let { fits(it, only) } == true }.let { if (found == null) it.take(if (only == "all") 12 else 60) else it }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            item { Heading(if (only == "archived" && rows.isNotEmpty()) "Archived" else if (found == null && rows.isNotEmpty()) "Recent" else if (rows.isEmpty() && !looking) "No results" else "Results") }
            items(rows, { it.id }) { hit ->
                val row = rowOf(home, hit.id) ?: put.firstOrNull { it.id == hit.id }
                Row(
                    Modifier.fillMaxWidth().animateItem().clip(SmallBox).clickable {
                        layer.close()
                        app.aim.value = hit.messageId?.let { Aim(hit.id, it, words.text.split(' ').filter(String::isNotBlank)) }
                        app.go(Place(if (row?.code == true) Tabs.CODE else Tabs.CHAT, Place.CHAT, hit.id, hit.title))
                    }.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Sign(if (row?.code == true) Icons.Code else Icons.Chat, color = look.soft, size = 18.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Words(hit.title, style = Type.row, lines = 1)
                        if (hit.line.isNotBlank()) Words(hit.line, style = Type.note, color = look.soft, lines = 2)
                    }
                    Words("(${ago(hit.at)})", style = Type.tiny, color = look.soft)
                }
            }
        }
        SheetEnd()
    }
}

private val ONLY = listOf(
    Triple("all", "All", Icons.List), Triple("pinned", "Pinned", Icons.Pin), Triple("works", "Working", Icons.Clock),
    Triple("asks", "Needs input", Icons.Hand), Triple("archived", "Archived", Icons.Archive),
)

private fun fits(chat: Chat, only: String) = when (only) {
    "pinned" -> chat.pinned
    "works" -> chat.state == Chat.WORK
    "asks" -> chat.state == Chat.ASK
    else -> true
}

// --- The side menu -------------------------------------------------------------------------------------

@Composable
fun SideMenu(home: Home, places: Places, onClose: () -> Unit) {
    val app = hub
    val now = places.now
    var code by rememberSaveable { mutableStateOf(now.tab == Tabs.CODE) }
    LaunchedEffect(now.tab) { if (now.tab == Tabs.CODE) code = true else if (now.tab == Tabs.CHAT) code = false }
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    fun open(place: Place) {
        onClose()
        app.go(place)
    }
    val tabs = app.settings.collectAsStateWithLifecycle().value.tabs
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).windowInsetsPadding(besides(WindowInsetsSides.Left)).padding(start = 8.dp, end = 8.dp, top = 10.dp)) {
        // Chats and code live apart, as on the desktop.
        if (linked) TwoWay("Chats", "Code", code, { code = it }, Modifier.padding(horizontal = 6.dp))
        val besides = Modifier.padding(start = 6.dp, end = 6.dp, top = if (linked) 10.dp else 0.dp, bottom = 4.dp)
        NewsCard(app, besides) { open(Place(Tabs.MODELS)) }
        val rows = home.threads.filter { it.code == code }
        val pinned = rows.filter { it.pinned }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (rows.isEmpty()) item { Words(if (code) "No sessions yet." else "No chats yet.", Modifier.padding(16.dp, 20.dp), Type.small, look.soft) }
            section("Pinned", pinned, now) { open(Place(if (it.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, it.id, it.title)) }
            rows.filter { !it.pinned }.groupBy { dayName(it.at) }.forEach { (day, list) ->
                section(day, list, now) { open(Place(if (it.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, it.id, it.title)) }
            }
            // A page that is not in the bar can still be found.
            val hidden = (if (linked) Tabs.ALL else Tabs.ALONE).filter { it !in tabs }
            if (hidden.isNotEmpty()) {
                item("s-more", "heading") { Heading("More") }
                items(hidden, { "t-$it" }, { "tab" }) { tab ->
                    Row(Modifier.fillMaxWidth().clip(SmallBox).clickable(role = Role.Button) { open(Place(tab)) }.heightIn(min = 50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Sign(tabIcon(tab), size = 22.dp)
                        Words(tabName(tab), Modifier.padding(start = 16.dp), Type.row)
                    }
                }
            }
        }
        // Under the thumb, and no larger than what they are: the list above is what the menu is for.
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val ground = if (look.dark) look.knob else look.raised
            Box {
                val newer = newerUnseen(app)
                IconButton(Icons.Settings, if (newer) "Settings, update available" else "Settings", { open(Place(now.tab, Place.SETTINGS)) }, fill = ground, size = 42.dp, iconSize = 21.dp)
                if (newer) NewerDot(Modifier.align(Alignment.TopEnd).padding(1.dp))
            }
            IconButton(Icons.Search, "Search", { onClose(); openSearch(app) }, fill = ground, size = 42.dp, iconSize = 20.dp)
            if (app.guard.lock.collectAsStateWithLifecycle().value != null) IconButton(Icons.Lock, "Lock Taude", { onClose(); app.guard.shut() }, fill = ground, size = 42.dp, iconSize = 20.dp)
            Spacer(Modifier.weight(1f))
            val fresh = if (code) "New session" else "New chat"
            Row(
                Modifier.height(42.dp).clip(Pill).background(look.ink).clickable(role = Role.Button) { open(Place(if (code) Tabs.CODE else Tabs.CHAT)) }.padding(start = 13.dp, end = 16.dp),
                Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
            ) {
                Sign(Icons.NewChat, color = look.inkOnInk, size = 19.dp)
                Words(fresh, style = Type.button, color = look.inkOnInk, lines = 1)
            }
        }
    }
}

private fun LazyListScope.section(name: String, rows: List<Chat>, now: Place, onOpen: (Chat) -> Unit) {
    if (rows.isEmpty()) return
    item("s-$name", "heading") { Heading(name) }
    items(rows, { it.id }, { "row" }) { chat ->
        val app = hub
        val feel = touch
        val here = now.kind == Place.CHAT && now.id == chat.id
        Row(
            Modifier.fillMaxWidth().animateItem().clip(SmallBox).background(if (here) (if (look.dark) look.raised else look.card) else androidx.compose.ui.graphics.Color.Transparent)
                .combinedClickable(onLongClick = { feel.hold(); app.stage.open { RowMenu(app, it, chat) } }) { onOpen(chat) }
                .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Words(chat.title, Modifier.weight(1f), Type.row, lines = 1)
            // With a computer linked, a chat that lives on the phone says so.
            if (Place.isHere(chat.id) && app.remote.collectAsStateWithLifecycle().value != null) Sign(Icons.Phone, Modifier.padding(start = 10.dp).semantics { contentDescription = "On this phone" }, look.faint, 16.dp)
            ChatSign(chat, chat.id in app.unread.collectAsStateWithLifecycle().value, Modifier.padding(start = 12.dp))
        }
    }
}

/** Two choices side by side, with a box that slides between them. */
@Composable
fun TwoWay(first: String, second: String, right: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = androidx.compose.foundation.layout.BoxWithConstraints(
    modifier.fillMaxWidth().height(44.dp).clip(joined(first = true, last = true)).background(look.card).padding(3.dp),
) {
    val feel = touch
    val half = maxWidth / 2
    val at by androidx.compose.animation.core.animateDpAsState(if (right) half else 0.dp, spring(0.85f, 600f), label = "side")
    Box(Modifier.offset(x = at).width(half).fillMaxHeight().clip(orRound(11.dp)).background(look.pressed))
    Row(Modifier.fillMaxSize()) {
        listOf(first to false, second to true).forEach { (name, side) ->
            Box(Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = null, indication = null, role = Role.Tab) { if (side != right) { feel.tick(); onChange(side) } }, Alignment.Center) {
                Words(name, style = Type.button.copy(fontSize = Type.small.fontSize), color = if (side == right) look.ink else look.soft)
            }
        }
    }
}
