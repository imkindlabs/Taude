// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Found
import app.bleep.data.Home
import app.bleep.data.Reach
import app.bleep.data.Row as Chat
import app.bleep.data.Tabs
import app.bleep.nav.Place
import app.bleep.nav.Places
import app.bleep.text.Markdown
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
        Question(it, "Archive while it works?", "The work goes on, on your computer. You find the chat again under archived.", "Archive", { archive(app, listOf(chat)) })
    }
}

fun askDelete(app: Hub, chats: List<Pair<String, String>>, then: () -> Unit = {}) = app.stage.open {
    Question(
        it, if (chats.size == 1) "Delete this chat?" else "Delete ${chats.size} chats?",
        if (chats.size == 1) "“${chats[0].second.ifBlank { "New chat" }}” is deleted on your computer too. This can't be undone." else "They are deleted on your computer too. This can't be undone.",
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
    Question(layer, "Rename", null, "Keep", { app.edit(id, "title", name.text.toString().trim()) }, enabled = name.text.isNotBlank()) {
        Field(name, "Name", Modifier.padding(top = 14.dp).fillMaxWidth().focusRequester(focus), onDone = { if (name.text.isNotBlank()) { layer.close(); app.edit(id, "title", name.text.toString().trim()) } })
    }
}

/** Everything about the open chat in one sheet. */
@Composable
fun ChatMenu(app: Hub, layer: Layer, place: Place) {
    val home = homeNow()
    val remote by app.remote.collectAsStateWithLifecycle()
    val talk = talkOf(remote, place.id)
    val row = rowOf(home, place.id)
    val title = talk.head?.title ?: row?.title ?: place.title
    val may = remote?.mayWrite == true
    Sheet(layer, title.ifBlank { "New chat" }) {
        Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp)) {
            talk.head?.project?.let { project ->
                Group {
                    Line("Changed files", detail = listOfNotNull(project.name, project.branch?.takeIf(String::isNotBlank)).joinToString(" · "), icon = Icons.Commit, onClick = { layer.close(); app.stage.open { ChangesSheet(app, it, project.id, project.name) } })
                    Line("Files of the project", icon = Icons.Folder, onClick = { layer.close(); app.stage.open { ProjectFilesSheet(app, it, project.id, project.name) } })
                }
            }
            if (may) Group {
                Line("Rename", icon = Icons.Pencil, value = "", onClick = { layer.close(); app.stage.open { RenameChat(app, it, place.id, title) } })
                val pinned = row?.pinned == true
                Line(if (pinned) "Unpin" else "Pin", icon = if (pinned) Icons.Unpin else Icons.Pin, value = "", onClick = { layer.close(); app.edit(place.id, "pinned", !pinned) })
                Line("Archive", icon = Icons.Archive, value = "", onClick = { layer.close(); if (row != null) archiveAsking(app, row) else app.edit(place.id, "archived", true) })
                Line("Delete", icon = Icons.Bin, color = look.warn, onClick = { layer.close(); askDelete(app, listOf(place.id to title)) { app.forgetPlace(place.id) } })
            }
            val model = talk.head?.model
            if (!model.isNullOrBlank()) Words("Answered by ${modelName(model)}", Modifier.padding(horizontal = 8.dp), Type.note, look.soft)
        }
        SheetEnd()
    }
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

@Composable
fun ChatSign(chat: Chat, modifier: Modifier = Modifier) = when (chat.state) {
    Chat.ASK -> StateSquare(look.blue, modifier = modifier)
    Chat.WORK -> StateSquare(look.ink, breathing = true, modifier = modifier)
    Chat.FAILED -> StateSquare(look.warn, modifier = modifier)
    else -> Box(Modifier.size(8.dp))
}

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
    val chosen = chat.id in chosenChats
    val shut = { scope.launch { pulled.animateTo(0f, spring(0.9f, 500f)) } }

    val pull = object : Sideways {
        override fun begins(right: Boolean) = may && chosenChats.isEmpty() && (!right || pulled.value < -1f)
        override fun moves(by: Float) {
            val next = (pulled.value + by).coerceIn(if (working) -open * 1.15f else -wide.toFloat(), 0f)
            val far = !working && next < -wide * 0.6f
            if (far != caught) {
                caught = far
                feel.catch()
            }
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
                } else pulled.animateTo(if (pulled.value + speed * 0.08f < -open * 0.5f) -open else 0f, spring(0.9f, 500f))
            }
        }
    }
    Box(modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).onSizeChanged { wide = it.width }) {
        if (pulled.value < 0f) Row(Modifier.fillMaxSize().padding(vertical = 4.dp), Arrangement.spacedBy(4.dp, Alignment.End)) {
            if (!caught) SwipeBox(if (chat.pinned) Icons.Unpin else Icons.Pin, if (chat.pinned) "Unpin" else "Pin", look.raised) { shut(); app.edit(chat.id, "pinned", !chat.pinned) }
            SwipeBox(Icons.Archive, "Archive", if (caught) look.blueFill else look.line, if (caught) Modifier.weight(1f) else Modifier) { shut(); archiveAsking(app, chat) }
        }
        Row(
            Modifier.offset { IntOffset(pulled.value.roundToInt(), 0) }.fillMaxWidth().clip(SmallBox).background(if (chosen) look.blueWash else look.page)
                .then(if (swipes) Modifier.sideways(pull) else Modifier)
                .combinedClickable(
                    onLongClickLabel = "What to do with it", onLongClick = { if (may) { feel.hold(); if (chosenChats.isEmpty()) app.stage.open { RowMenu(app, it, chat) } else chosenChats += chat.id } },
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
            Column(Modifier.weight(1f)) {
                Words(chat.title, style = Type.row, lines = 1)
                val active = chat.state == Chat.ASK || chat.state == Chat.WORK
                val second = when {
                    active -> doing(chat)
                    chat.state == Chat.FAILED -> listOfNotNull(project, "Failed").joinToString(" · ")
                    else -> listOfNotNull(project, remember(chat.line) { Markdown.plain(chat.line).replace(Regex("\\s+"), " ").trim() }.takeIf { it.isNotEmpty() }).joinToString(" · ")
                }
                val waits = if (chat.waiting > 0) " · ${chat.waiting} waiting" else ""
                if (second.isNotBlank() || waits.isNotEmpty()) Words((second + waits).removePrefix(" · "), Modifier.padding(top = 2.dp), Type.small, if (chat.state == Chat.ASK) look.ink else look.soft, 1)
            }
            Box(Modifier.padding(start = 14.dp).widthIn(min = 20.dp), Alignment.CenterEnd) {
                when {
                    chosenChats.isNotEmpty() -> ChosenBox(chosen)
                    chat.state == Chat.ASK || chat.state == Chat.WORK || chat.state == Chat.FAILED -> ChatSign(chat)
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        if (chat.pinned) Sign(Icons.Pin, Modifier.padding(end = 6.dp), look.faint, 14.dp)
                        Words(agoShort(chat.at), style = Type.note, color = look.faint)
                    }
                }
            }
        }
    }
}

/** A box that is ticked for what is chosen. */
@Composable
fun ChosenBox(on: Boolean) = Box(
    Modifier.size(22.dp).boxed(if (on) look.blueFill else androidx.compose.ui.graphics.Color.Transparent, if (on) look.blueFill else look.faint, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
    Alignment.Center,
) { if (on) Sign(Icons.Tick, color = androidx.compose.ui.graphics.Color.White, size = 15.dp) }

@Composable
private fun SwipeBox(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, fill: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(
    modifier.width(72.dp).fillMaxHeight().clip(SmallBox).background(fill).clickable(role = Role.Button, onClick = onClick),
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

@Composable
fun CodePage(app: Hub, home: Home, place: Place) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val inside = place.kind == Place.PROJECT
    val names = remember(home.projects) { home.projects.associate { it.id to it.name } }
    val put by produceState<List<Chat>>(emptyList(), archivedShown, remote, home.threads.size) {
        value = if (archivedShown) runCatching { remote?.ask<Home>("GET", "/api/linked/home?archived=true")?.threads }.getOrNull() ?: emptyList() else emptyList()
    }
    val all = (if (archivedShown) put else home.threads).filter { if (inside) it.project == place.id else it.code }
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val reach = reachNow()
    if (all.isEmpty()) return Box(Modifier.fillMaxSize().padding(bottom = under), Alignment.Center) {
        when {
            archivedShown -> Empty(Icons.Archive, "Nothing is archived", "Chats you put away show up here.") { WideButton("Back to all", { archivedShown = false }) }
            home.projects.none { it.code } -> Empty(Icons.FolderOpen, "No project yet", "Open a folder in Bleep on your computer. Then you can start work in it from here.")
            else -> Empty(Icons.Code, "Nothing here yet", "Write below what should be done. The work happens on your computer and goes on when you put the phone away.")
        }
    }
    val groups: List<Pair<String, List<Chat>>> = remember(all, settings.groupByProject, archivedShown) {
        val needs = all.filter { it.state == Chat.ASK }
        val work = all.filter { it.state == Chat.WORK }
        val pinned = all.filter { it.pinned && it !in needs && it !in work }
        val rest = all.filter { it !in needs && it !in work && it !in pinned }
        val byKind = if (settings.groupByProject && !inside) rest.groupBy { names[it.project] ?: "Other" }.toList() else rest.groupBy { dayName(it.at) }.toList()
        listOf("Needs you" to needs, "Working" to work, "Pinned" to pinned).filter { it.second.isNotEmpty() } + byKind
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = under)) {
        if (!inside && !archivedShown) item("computer") { ComputerRow(app) }
        if (reach == Reach.AWAY || reach == Reach.UNLINKED) item("away") { AwayNote(app) }
        if (archivedShown) item("archived") { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Words("Archived", Modifier.weight(1f), Type.head); Tap("Back to all") { archivedShown = false } } }
        groups.forEach { (name, rows) ->
            item("h-$name", "heading") { Heading(name, Modifier.animateItem()) }
            items(rows, { it.id }, { "chat" }) { chat ->
                if (archivedShown) ArchivedRow(app, chat) else ChatRow(app, chat, if (inside || settings.groupByProject) null else names[chat.project], Modifier.animateItem())
            }
        }
    }
    if (chosenChats.isNotEmpty()) ChosenBar(app, all)
}

/** The computer the work happens on. A tap chooses another one. */
@Composable
private fun ComputerRow(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val computer = remote?.computer?.collectAsStateWithLifecycle()?.value ?: return
    val reach = reachNow()
    Column {
        Heading("Computer")
        Row(
            Modifier.fillMaxWidth().clip(SmallBox).clickable(role = Role.Button) { app.stage.open { ComputersSheet(app, it) } }.heightIn(min = 52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Sign(Icons.Computer, size = 24.dp)
                Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp).size(9.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(reachColor(reach)))
            }
            Words(computer.name, Modifier.weight(1f).padding(horizontal = 14.dp), Type.row, lines = 1)
            Sign(Icons.Unfold, size = 21.dp)
        }
    }
}

@Composable
private fun ArchivedRow(app: Hub, chat: Chat) = Row(Modifier.fillMaxWidth().clip(SmallBox).clickable { app.openChat(chat) }.heightIn(min = 60.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(chat.title, Modifier.weight(1f), Type.row, lines = 1)
    Tap("Bring back") { app.edit(chat.id, "archived", false); app.stage.say("It is back in the list") }
}

/** What to do with the chosen chats, over the list. */
@Composable
private fun ChosenBar(app: Hub, all: List<Chat>) {
    val rows = all.filter { it.id in chosenChats }
    androidx.activity.compose.BackHandler { chosenChats.clear() }
    Row(Modifier.fillMaxWidth().padding(12.dp).boxed(look.raised, look.line).padding(horizontal = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Icons.Cross, "Stop choosing", { chosenChats.clear() })
        Words("${rows.size} chosen", Modifier.weight(1f).padding(start = 8.dp), Type.label)
        IconButton(Icons.Archive, "Archive them", { archive(app, rows); chosenChats.clear() })
        IconButton(Icons.Bin, "Delete them", { askDelete(app, rows.map { it.id to it.title }) { chosenChats.clear() } }, color = look.warn)
    }
}

@Composable
fun AwayNote(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val computer = remote?.computer?.collectAsStateWithLifecycle()?.value ?: return
    val reach = reachNow()
    if (reach == Reach.UNLINKED) return Column(Modifier.fillMaxWidth().padding(4.dp).boxed(look.warnWash, look.warnWash).padding(14.dp)) {
        Words("${computer.name} no longer knows this phone", style = Type.label, color = look.warn)
        Words("The link was removed there. What this phone has kept can still be read.", Modifier.padding(top = 4.dp), Type.small)
        WideButton("Link again", { app.stage.open { LinkSheet(app, it) } }, Modifier.padding(top = 12.dp), height = 44.dp)
    }
    if (reach != Reach.AWAY) return
    Row(Modifier.fillMaxWidth().padding(4.dp).boxed(look.card, look.line).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(Icons.WifiOff, color = look.soft, size = 18.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Words("${computer.name} can't be reached", style = Type.small)
            Words(if (computer.seenAt > 0) "Last seen ${ago(computer.seenAt)}. Is it on, with Bleep open?" else "Is it on, with Bleep open?", style = Type.note, color = look.soft)
        }
        Tap("Try again") { app.nudge() }
    }
}

@Composable
fun CodeActions(app: Hub) {
    val at = rememberAnchor()
    Row {
        IconButton(Icons.Search, "Search", { openSearch(app) }, fill = look.knob, shape = joined(first = true, last = false), size = KEY, iconSize = 22.dp)
        Spacer(Modifier.width(2.dp))
        IconButton(Icons.More, "List options", { app.stage.open { ListWindow(app, it, at) } }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = true), size = KEY, iconSize = 22.dp)
    }
}

@Composable
private fun ListWindow(app: Hub, layer: Layer, at: Anchor) {
    val settings by app.settings.collectAsStateWithLifecycle()
    Window(layer, at.bounds, 240.dp, "List options") {
        WindowRow("By date", { app.set { it.copy(groupByProject = false) }; layer.close() }, Icons.Clock, chosen = !settings.groupByProject)
        WindowRow("By project", { app.set { it.copy(groupByProject = true) }; layer.close() }, Icons.Folder, chosen = settings.groupByProject)
        WindowLine()
        WindowRow("Archived", { archivedShown = !archivedShown; layer.close() }, Icons.Archive, chosen = archivedShown)
    }
}

// --- Searching -----------------------------------------------------------------------------------------

fun openSearch(app: Hub) = app.stage.open { SearchSheet(app, it) }

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun SearchSheet(app: Hub, layer: Layer) {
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
            // Without the computer the titles on this phone are still there.
            found = runCatching { app.remote.value?.search(text) }.getOrNull()
                ?: home.threads.filter { text.lowercase() in it.title.lowercase() }.map { Found(it.id, it.title, it.at) }
            looking = false
        }
    }
    Sheet(layer, "Search", full = true) {
        Field(words, "Titles and everything written", Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus), icon = Icons.Search)
        val rows = found ?: home.threads.take(12).map { Found(it.id, it.title, it.at) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            item { Heading(if (found == null) "Lately" else if (rows.isEmpty() && !looking) "Nothing found" else "Found") }
            items(rows, { it.id }) { hit ->
                val row = rowOf(home, hit.id)
                Row(
                    Modifier.fillMaxWidth().animateItem().clip(SmallBox).clickable {
                        layer.close()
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
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 8.dp, end = 8.dp, top = 10.dp)) {
        // Chats and code live apart, as on the desktop.
        if (linked) TwoWay("Chats", "Code", code, { code = it }, Modifier.padding(horizontal = 6.dp))
        val rows = home.threads.filter { it.code == code }
        val pinned = rows.filter { it.pinned }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (rows.isEmpty()) item { Words(if (!linked) "Your chats show up here once a computer is linked." else if (code) "No code work yet." else "No chats yet.", Modifier.padding(16.dp, 20.dp), Type.small, look.soft) }
            section("Pinned", pinned, now) { open(Place(if (it.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, it.id, it.title)) }
            rows.filter { !it.pinned }.groupBy { dayName(it.at) }.forEach { (day, list) ->
                section(day, list, now) { open(Place(if (it.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, it.id, it.title)) }
            }
            // A page that is not in the bar can still be found.
            val hidden = if (linked) Tabs.ALL.filter { it !in tabs } else emptyList()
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconButton(Icons.Settings, "Settings", { open(Place(now.tab, Place.SETTINGS)) }, fill = look.knob, size = KEY, iconSize = 23.dp, shape = joined(first = true, last = true))
            Row(
                Modifier.weight(1f).heightIn(min = KEY).clip(joined(first = true, last = true)).background(look.knob)
                    .clickable(enabled = linked, role = Role.Button) { onClose(); openSearch(app) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Words("Search", style = Type.row, color = look.soft, lines = 1) }
            IconButton(Icons.NewChat, if (code) "New session" else "New chat", { open(Place(if (code) Tabs.CODE else Tabs.CHAT)) }, color = look.inkOnInk, fill = look.ink, size = KEY, iconSize = 23.dp, shape = joined(first = true, last = true))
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
            if (chat.state == Chat.ASK || chat.state == Chat.WORK || chat.state == Chat.FAILED) ChatSign(chat, Modifier.padding(start = 12.dp))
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
    Box(Modifier.offset(x = at).width(half).fillMaxHeight().clip(androidx.compose.foundation.shape.RoundedCornerShape(11.dp)).background(look.pressed))
    Row(Modifier.fillMaxSize()) {
        listOf(first to false, second to true).forEach { (name, side) ->
            Box(Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = null, indication = null, role = Role.Tab) { if (side != right) { feel.tick(); onChange(side) } }, Alignment.Center) {
                Words(name, style = Type.button.copy(fontSize = Type.small.fontSize), color = if (side == right) look.ink else look.soft)
            }
        }
    }
}
