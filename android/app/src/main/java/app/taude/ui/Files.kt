// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Drawer
import app.taude.data.FileEntry
import app.taude.data.FileKind
import app.taude.data.LibraryItem
import app.taude.data.Picture
import app.taude.data.Project
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.Tabs
import app.taude.data.answers
import app.taude.data.files
import app.taude.data.findFiles
import app.taude.data.fullName
import app.taude.data.handedName
import app.taude.data.kind
import app.taude.data.library
import app.taude.data.workerOf
import app.taude.nav.Place
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.debounce

/** Everything the chats made or were given. What is known of it stays while the person looks elsewhere. */
object Filed {
    var items by mutableStateOf<List<LibraryItem>?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var asked by mutableIntStateOf(0)
    private var of: String? = null

    suspend fun look(remote: Remote) {
        if (of != remote.id) { of = remote.id; items = null }
        problem = null
        try {
            // Models are on the Models page, and what was put away stays away.
            items = remote.library().items.filter { !it.archived && it.model == null }
        } catch (no: java.io.IOException) {
            problem = no.message ?: "${workerOf(remote, true)} can't be reached."
        }
    }

    fun of(thread: String) = items.orEmpty().filter { it.threadId == thread }
}

@Composable
fun FilesPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val home = homeNow()
    val reach = reachNow()
    LaunchedEffect(remote, reach, Filed.asked) { if (reach == Reach.HERE) remote?.let { Filed.look(it) } }
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val words = rememberTextFieldState()
    var drawer by rememberSaveable { mutableStateOf<Drawer?>(null) }
    val asked = words.text.toString().trim()
    val folders = home.projects.filter { it.code && (asked.isEmpty() || it.name.contains(asked, ignoreCase = true)) }.sortedByDescending { it.at }
    val all = Filed.items
    val drawers = remember(all) { Drawer.entries.filter { one -> all.orEmpty().any { one.has(it.kind) } } }
    val shown = remember(all, asked, drawer) { all.orEmpty().filter { (drawer == null || drawer!!.has(it.kind)) && it.answers(asked) } }
    if (all?.isEmpty() == true && home.projects.none { it.code } && reach == Reach.HERE) return Explained(
        "Everything in one place", "Files you send, and everything your models make for you, can be found here.", { FilesScene() },
    ) {}
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val across = (maxWidth / 104.dp).toInt().coerceIn(3, 8)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = under + 8.dp)) {
            if (reach != Reach.HERE && reach != Reach.LOOKING) item("away") { AwayNote(app) }
            item("search") { SearchField(words, "Search your files", Modifier.padding(top = 4.dp), fill = look.card) }
            if (drawers.size > 1) item("drawers") {
                Row(Modifier.toTheEdges(12.dp).padding(top = 8.dp).keepsDrag().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
                    Tag("All", drawer == null) { drawer = null }
                    val films = all.orEmpty().any { it.kind == FileKind.VIDEO }
                    drawers.forEach { one -> Tag(if (one == Drawer.PICTURES && films) "Pictures and videos" else one.title, drawer == one) { drawer = if (drawer == one) null else one } }
                }
            }
            if (folders.isNotEmpty() && drawer == null) {
                item("projects") { Heading("Projects", Modifier.animateItem()) }
                item("folders") {
                    LazyRow(Modifier.toTheEdges(12.dp).animateItem().keepsDrag(), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(folders, { it.id }) { project -> Folder(project) { app.stage.open { ProjectFilesSheet(app, it, project.id, project.name) } } }
                    }
                }
            }
            when {
                all == null && Filed.problem != null && reach == Reach.HERE -> item("problem") {
                    Column(Modifier.padding(16.dp)) {
                        Words(Filed.problem.orEmpty(), style = Type.small, color = look.soft)
                        Tap("Try again") { Filed.asked++ }
                    }
                }
                all != null && shown.isEmpty() && (asked.isNotEmpty() && folders.isEmpty() || drawer != null) -> item("none") {
                    Words(if (asked.isEmpty()) "Nothing here." else "No file is called that.", Modifier.padding(start = 16.dp, top = 28.dp), Type.small, look.soft)
                }
                all?.isEmpty() == true -> item("nothing") {
                    Column(Modifier.fillMaxWidth().padding(top = 44.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        FilesScene()
                        Words("Nothing from your chats yet", Modifier.padding(top = 22.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
                        Words("Files you send, and everything your models make for you, show up here.", Modifier.padding(top = 8.dp).widthIn(max = 330.dp), Type.small, look.soft, align = TextAlign.Center)
                    }
                }
                else -> byDay(app, shown, across, whole = drawer != null || asked.isNotEmpty()) { drawer = Drawer.PICTURES }
            }
        }
    }
}

/** Pictures of a day side by side and the files under them. Not [whole]: a day of many pictures shows some, and [onAll] leads to the rest. */
private fun LazyListScope.byDay(app: Hub, items: List<LibraryItem>, across: Int, whole: Boolean, chat: Boolean = true, onAll: () -> Unit) {
    items.groupBy { dayName(it.updatedAt) }.forEach { (day, some) ->
        item("d-$day", "day") { Heading(day, Modifier.animateItem()) }
        val (seen, rest) = some.partition { it.kind == FileKind.PICTURE || it.kind == FileKind.VIDEO }
        val few = if (whole) seen else seen.take(across * 2)
        few.chunked(across).forEachIndexed { r, row ->
            item("s-${row.first().id}", "seen") {
                Row(Modifier.animateItem().padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { i, one ->
                        // The one the number lies on can't be seen either.
                        val left = if (r * across + i == few.lastIndex && seen.size > few.size) seen.size - few.size + 1 else 0
                        Small(app, one, Modifier.weight(1f), left) { if (left > 0) onAll() else open(app, one, items) }
                    }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        itemsIndexed(rest, { _, one -> one.id }, { _, _ -> "file" }) { i, one ->
            FileCard(one, joinedDown(i == 0, i == rest.lastIndex), Modifier.animateItem().padding(top = if (i == 0) 0.dp else 2.dp), chat) { open(app, one, items) }
        }
    }
}

/** Pictures open together, so that a swipe leads to the next one; everything else opens alone. */
private fun open(app: Hub, one: LibraryItem, among: List<LibraryItem>) {
    if (one.kind != FileKind.PICTURE) {
        app.stage.open { FileView(app, it, remember { wanted(one) }) }
        return
    }
    val pictures = among.filter { it.kind == FileKind.PICTURE }
    app.stage.open { layer ->
        PictureSheet(app, layer, remember { pictures.map { Picture(it.fileUrl, it.name) } }, pictures.indexOf(one).coerceAtLeast(0), { pictures[it].name.ifBlank { "Picture" } }) { FileFoot(app, layer, wanted(pictures[it])) }
    }
}

/** What [item] is called, where it lies and where it came from. */
fun wanted(item: LibraryItem) = Wanted(
    item.handedName, item.fileUrl, if (item.handedName != item.fullName) "text/plain" else item.contentType, item.sizeBytes, "${item.updatedAt}",
    note = listOfNotNull(item.sizeBytes?.let(::bytes), stamp(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.updatedAt)), item.updatedAt)).joinToString(" · "),
    thread = item.threadId, chat = item.threadTitle.orEmpty(),
)

/** As wide as the page although the list around it keeps [by] free on both sides: what moves sideways goes off at the edge of the screen. */
private fun Modifier.toTheEdges(by: Dp) = layout { one, room ->
    val more = by.roundToPx() * 2
    val placed = one.measure(room.copy(minWidth = room.maxWidth + more, maxWidth = room.maxWidth + more))
    layout(room.maxWidth, placed.height) { placed.place(-by.roundToPx(), 0) }
}

@Composable
private fun Tag(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 34.dp).clip(SmallBox).background(if (on) look.blueWash else look.card).clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 13.dp), Alignment.Center,
) { Words(text, style = Type.note.copy(fontWeight = FontWeight.Medium), color = if (on) look.blue else look.soft, lines = 1) }

@Composable
private fun Folder(project: Project, onClick: () -> Unit) = Column(
    Modifier.width(152.dp).clip(Box14).background(look.card).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick).padding(14.dp),
) {
    Sign(Icons.Folder, color = look.soft, size = 20.dp)
    Words(project.name, Modifier.padding(top = 12.dp), Type.label, lines = 1)
    Words(project.branch ?: ago(project.at).ifEmpty { "Folder" }, style = Type.note, color = look.soft, lines = 1)
}

@Composable
private fun Small(app: Hub, one: LibraryItem, modifier: Modifier, left: Int, onClick: () -> Unit) = Box(
    modifier.aspectRatio(1f).clip(SmallBox).background(look.card).clickable(role = Role.Button, onClickLabel = if (left > 0) "Show all pictures" else "Open", onClick = onClick), Alignment.Center,
) {
    RemotePicture(app, one.small, one.name, Modifier.fillMaxSize(), longest = 360, crop = true)
    if (left > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) { Words("+$left", style = Type.head, color = Color.White) }
    else if (one.kind == FileKind.VIDEO) Box(Modifier.size(32.dp).clip(SmallBox).background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) { Sign(Icons.Play, color = Color.White, size = 16.dp) }
}

@Composable
fun FileCard(one: LibraryItem, shape: androidx.compose.ui.graphics.Shape = Box14, modifier: Modifier = Modifier, chat: Boolean = true, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(shape).background(look.card).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Stamp(one.fullName, one.kind)
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Words(one.name.ifBlank { one.fileName }, style = Type.label, lines = 1)
        Words(listOfNotNull(one.threadTitle?.takeIf { chat && it.isNotBlank() }, one.sizeBytes?.let(::bytes), if (chat) null else ago(one.updatedAt)).joinToString(" · "), style = Type.note, color = look.soft, lines = 1)
    }
}

/** The ending of a file as a stamp: it says more than twenty different little signs. */
@Composable
fun Stamp(name: String, kind: FileKind) = Box(Modifier.size(40.dp).clip(SmallBox).background(look.raised).clearAndSetSemantics { }, Alignment.Center) {
    val ending = FileKind.ending(name)
    when {
        kind == FileKind.SOUND -> Sign(Icons.Speaker, color = look.soft, size = 19.dp)
        kind == FileKind.VIDEO -> Sign(Icons.Video, color = look.soft, size = 19.dp)
        kind == FileKind.PICTURE -> Sign(Icons.Images, color = look.soft, size = 19.dp)
        ending.length in 1..4 -> Words(ending.uppercase(), style = Type.tiny.copy(fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = if (ending.length < 4) 12.sp else 10.5.sp), color = look.soft, lines = 1)
        else -> Sign(Icons.File, color = look.soft, size = 19.dp)
    }
}

/** What one chat was given and has made. */
@Composable
fun ChatFilesSheet(app: Hub, layer: Layer, thread: String) = Sheet(layer, "Files of this chat") {
    BoxWithConstraints(Modifier.weight(1f, fill = false)) {
        val across = (maxWidth / 104.dp).toInt().coerceIn(3, 8)
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp)) { byDay(app, Filed.of(thread), across, whole = true, chat = false) { } }
    }
    SheetEnd()
}

// --- The files of a project ----------------------------------------------------------------------------

@Composable
private fun EntryRow(entry: FileEntry, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(SmallBox).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Sign(if (entry.kind == "dir") Icons.Folder else Icons.File, color = look.soft)
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        Words(entry.name, style = Type.label, lines = 1)
        entry.size?.let { Words(bytes(it), style = Type.note, color = look.soft, lines = 1) }
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun ProjectFilesSheet(app: Hub, layer: Layer, project: String, name: String) {
    val remote by app.remote.collectAsStateWithLifecycle()
    var path by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val words = remember { TextFieldState() }
    var wanted by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { snapshotFlow { words.text.toString().trim() }.debounce(220).collect { wanted = it } }
    layer.onBack = {
        when {
            open != null -> { open = null; true }
            wanted.isNotEmpty() -> { words.clearText(); wanted = ""; true }
            path.isNotEmpty() -> { path = path.substringBeforeLast('/', ""); true }
            else -> false
        }
    }
    val file = open
    if (file != null) return FileSheet(app, layer, project, file) { open = null }
    val entries by produceState<List<FileEntry>?>(null, path, remote) {
        value = null
        value = try { remote?.files(project, path)?.entries } catch (gone: CancellationException) { throw gone } catch (no: java.io.IOException) { problem = no.message; emptyList() }
    }
    val hits by produceState<List<FileEntry>?>(null, wanted) { value = if (wanted.length < 2) null else runCatching { remote?.findFiles(project, wanted)?.results?.map { FileEntry(it.path) } }.getOrNull() }
    Sheet(layer, if (path.isEmpty()) name else path.substringAfterLast('/'), full = true, onBack = if (path.isEmpty()) null else ({ path = path.substringBeforeLast('/', "") })) {
        SearchField(words, "Find a file", Modifier.padding(horizontal = 16.dp))
        if (path.isNotEmpty() && hits == null) Words(path, Modifier.padding(start = 20.dp, top = 10.dp), Type.tiny.copy(fontFamily = Mono), look.soft, 1)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            val shown = hits ?: entries?.sortedWith(compareBy({ it.kind != "dir" }, { it.name.lowercase() }))
            if (shown == null) item { Words("Looking", Modifier.padding(12.dp), Type.small, look.soft) }
            else if (shown.isEmpty()) item { Words(problem ?: if (hits != null) "No file is called that." else "This folder is empty.", Modifier.padding(12.dp), Type.small, look.soft) }
            else items(shown) { entry ->
                val folder = entry.kind == "dir"
                EntryRow(entry) {
                    val whole = if (hits != null || path.isEmpty()) entry.name else "$path/${entry.name}"
                    if (folder) path = whole else open = whole
                }
            }
        }
        SheetEnd()
    }
}
