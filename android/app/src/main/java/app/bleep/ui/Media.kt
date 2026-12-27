// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bleep.Hub
import app.bleep.data.FileEntry
import app.bleep.data.ImageJob
import app.bleep.data.ImageState
import app.bleep.data.LibraryItem
import app.bleep.data.MadeImage
import app.bleep.data.Picture
import app.bleep.data.Reach
import app.bleep.data.Tabs
import app.bleep.data.fileText
import app.bleep.data.files
import app.bleep.data.findFiles
import app.bleep.data.gallery
import app.bleep.data.imageJobs
import app.bleep.data.imageState
import app.bleep.data.library
import app.bleep.data.makeImage
import app.bleep.line.Refused
import app.bleep.nav.Place
import app.bleep.text.Markdown
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// --- Images --------------------------------------------------------------------------------------------

/** What the Images page and the box under it both need. */
private object Painting {
    var state by mutableStateOf<ImageState?>(null)
    var jobs by mutableStateOf<List<ImageJob>>(emptyList())
    var pictures by mutableStateOf<List<MadeImage>>(emptyList())
    var more by mutableStateOf(false)
    var shape by mutableIntStateOf(0)
    var asked by mutableIntStateOf(0)
    val words = TextFieldState()
}

private val SHAPES = listOf(Triple("Square", 1024, 1024), Triple("Tall", 832, 1216), Triple("Wide", 1216, 832))

@Composable
fun ImagesPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val life = LocalLifecycleOwner.current
    LaunchedEffect(remote, reach, Painting.asked) {
        val source = remote ?: return@LaunchedEffect
        if (reach != Reach.HERE) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var done = -1
            while (true) {
                runCatching {
                    Painting.state = source.imageState()
                    Painting.jobs = source.imageJobs().jobs
                    val finished = Painting.jobs.count { it.status == "done" }
                    if (finished != done) {
                        done = finished
                        source.gallery(0).let { Painting.pictures = it.images; Painting.more = it.more }
                    }
                }
                // Nothing going on is worth no more than a look now and then.
                delay(if (Painting.jobs.any { it.status == "running" || it.status == "queued" }) 1500 else 12_000)
            }
        }
    }
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val going = Painting.jobs.filter { it.status == "running" || it.status == "queued" }
    val failed = Painting.jobs.firstOrNull()?.takeIf { it.status == "failed" }
    if (Painting.pictures.isEmpty() && going.isEmpty()) return Box(Modifier.fillMaxSize().padding(bottom = under), Alignment.Center) {
        Empty(Icons.Images, "No pictures yet", if (Painting.state?.loaded == true) "Describe one below. Your computer makes it." else "Start an image model in Bleep on your computer, then describe a picture here.")
    }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = under), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (failed != null) item(span = { GridItemSpan(maxLineSpan) }) { Words(failed.error ?: "The last picture could not be made.", Modifier.boxed(look.warnWash, look.warnWash).padding(14.dp), Type.small, look.warn) }
        items(going, { "job-${it.id}" }) { job ->
            Column(Modifier.animateItem().aspectRatio(1f).boxed(look.card, look.line).padding(14.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Mascot(if (job.status == "running") "uncensor" else "idle", 48.dp, moving = job.status == "running")
                Words(if (job.status == "running") "Painting" else "Next", Modifier.padding(top = 10.dp), Type.note, look.soft)
                Words(job.prompt, Modifier.padding(top = 4.dp), Type.tiny, look.faint, 2)
            }
        }
        items(Painting.pictures, { it.id }) { made ->
            RemotePicture(app, "/api/inference/images/gallery/${made.id}/file?thumb=512", made.prompt, Modifier.animateItem().aspectRatio(1f).clip(Box14).clickable {
                app.stage.open { PictureSheet(app, it, Painting.pictures.map { one -> Picture("/api/inference/images/gallery/${one.id}/file", one.prompt) }, Painting.pictures.indexOf(made).coerceAtLeast(0)) }
            }, longest = 512, crop = true)
        }
        if (Painting.more) item(span = { GridItemSpan(maxLineSpan) }) {
            LaunchedEffect(Painting.pictures.size) {
                runCatching { remote?.gallery(Painting.pictures.size) }.getOrNull()?.let { page ->
                    val known = Painting.pictures.mapTo(HashSet()) { it.id }
                    Painting.pictures += page.images.filter { it.id !in known }
                    Painting.more = page.more && page.images.isNotEmpty()
                }
            }
            Words("Loading more", Modifier.padding(14.dp), Type.note, look.soft)
        }
    }
}

@Composable
fun ImagesActions(app: Hub) {}

@Composable
fun ImageBox(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val colors = look
    val feel = touch
    val loaded = Painting.state?.loaded == true
    val may = remote?.mayWrite == true
    val ready = Painting.words.text.isNotBlank() && loaded && may
    fun make() {
        val prompt = Painting.words.text.toString().trim()
        val (_, wide, tall) = SHAPES[Painting.shape]
        feel.catch()
        Painting.words.clearText()
        app.act {
            try {
                remote?.makeImage(prompt, wide, tall, Painting.state?.defaults)
                Painting.asked++
            } catch (no: java.io.IOException) {
                Painting.words.edit { if (length == 0) append(prompt) }
                throw no
            }
        }
    }
    val field = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth().boxed(colors.card, colors.line).writesInto(field, may).padding(4.dp)) {
        BasicTextField(
            Painting.words, Modifier.focusRequester(field).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp).semantics { contentDescription = "Describe a picture" },
            enabled = may, textStyle = Type.body.copy(color = colors.ink), cursorBrush = SolidColor(colors.blue), lineLimits = TextFieldLineLimits.MultiLine(1, 6),
            decorator = TextFieldDecorator { inner -> Box { if (Painting.words.text.isEmpty()) Words(if (loaded) "Describe a picture" else "No image model is running", color = colors.soft); inner() } },
        )
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(start = 4.dp), Arrangement.spacedBy(4.dp)) {
                SHAPES.forEachIndexed { i, (name, wide, tall) ->
                    val on = Painting.shape == i
                    Box(Modifier.size(40.dp).clip(SmallBox).background(if (on) colors.blueWash else Color.Transparent).clickable(role = Role.RadioButton) { feel.tick(); Painting.shape = i }.semantics { contentDescription = name }, Alignment.Center) {
                        val most = 18f
                        Box(Modifier.size((most * wide / 1216).dp, (most * tall / 1216).dp).boxed(Color.Transparent, if (on) colors.blue else colors.soft, androidx.compose.foundation.shape.RoundedCornerShape(3.dp)))
                    }
                }
                Words(Painting.state?.name?.let(::modelName) ?: Painting.state?.repo?.let(::modelName).orEmpty(), Modifier.align(Alignment.CenterVertically).padding(start = 6.dp), Type.small, colors.soft, 1)
            }
            Box(Modifier.size(48.dp), Alignment.Center) {
                Box(Modifier.size(40.dp).clip(SmallBox).background(if (ready) colors.send else colors.send.copy(alpha = 0.35f)).clickable(enabled = ready, role = Role.Button, onClick = { make() }).semantics { contentDescription = "Make it" }, Alignment.Center) { Sign(Icons.ArrowUp, color = Color.White) }
            }
        }
    }
}

// --- Files ---------------------------------------------------------------------------------------------

/** Everything the chats made or were given, and the folders of the projects. */
@Composable
fun FilesPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val home = homeNow()
    val reach = reachNow()
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val items by produceState<List<LibraryItem>?>(null, remote, reach) {
        if (reach == Reach.HERE) value = runCatching { remote?.library()?.items?.filter { !it.archived && !it.source.startsWith("model") } }.getOrNull()
    }
    val folders = home.projects.filter { it.code }.sortedByDescending { it.at }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = under)) {
        if (reach == Reach.AWAY || reach == Reach.UNLINKED) item { AwayNote(app) }
        if (folders.isNotEmpty()) item { Heading("Projects") }
        items(folders, { "p-${it.id}" }) { project ->
            FileRow(Icons.Folder, project.name, project.branch ?: project.folder) { app.stage.open { ProjectFilesSheet(app, it, project.id, project.name) } }
        }
        val list = items
        if (list != null) {
            item { Heading("From your chats") }
            if (list.isEmpty()) item { Words("Files that chats make or get show up here.", Modifier.padding(12.dp), Type.small, look.soft) }
            items(list, { it.id }) { item ->
                val picture = item.contentType.startsWith("image/")
                FileRow(if (picture) Icons.Images else Icons.File, item.name.ifBlank { item.fileName }, listOfNotNull(item.threadTitle, item.sizeBytes?.let(::bytes), ago(item.updatedAt)).joinToString(" · ")) {
                    if (picture) app.stage.open { PictureSheet(app, it, listOf(Picture(item.fileUrl, item.name)), 0) }
                    else if (item.threadId != null) app.go(Place(if (rowOf(home, item.threadId)?.code == true) Tabs.CODE else Tabs.CHAT, Place.CHAT, item.threadId, item.threadTitle.orEmpty()))
                    else app.stage.say("Open this one on your computer.")
                }
            }
        } else if (reach == Reach.HERE) item { Words("Looking", Modifier.padding(12.dp), Type.small, look.soft) }
    }
}

@Composable
private fun FileRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, detail: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(SmallBox).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Sign(icon, color = look.soft)
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        Words(name, style = Type.label, lines = 1)
        if (!detail.isNullOrBlank()) Words(detail, style = Type.note, color = look.soft, lines = 1)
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
        Field(words, "Find a file", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = Icons.Search)
        if (path.isNotEmpty() && hits == null) Words(path, Modifier.padding(start = 20.dp, top = 10.dp), Type.tiny.copy(fontFamily = Mono), look.soft, 1)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            val shown = hits ?: entries?.sortedWith(compareBy({ it.kind != "dir" }, { it.name.lowercase() }))
            if (shown == null) item { Words("Looking", Modifier.padding(12.dp), Type.small, look.soft) }
            else if (shown.isEmpty()) item { Words(problem ?: if (hits != null) "No file is called that." else "This folder is empty.", Modifier.padding(12.dp), Type.small, look.soft) }
            else items(shown) { entry ->
                val folder = entry.kind == "dir"
                FileRow(if (folder) Icons.Folder else Icons.File, entry.name, entry.size?.let(::bytes)) {
                    val whole = if (hits != null || path.isEmpty()) entry.name else "$path/${entry.name}"
                    if (folder) path = whole else open = whole
                }
            }
        }
        SheetEnd()
    }
}

private val PICTURES = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

@Composable
fun FileSheet(app: Hub, layer: Layer, project: String, path: String, onBack: (() -> Unit)?) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val kind = path.substringAfterLast('.', "").lowercase()
    var problem by remember(path) { mutableStateOf<String?>(null) }
    var plain by rememberSaveable(path) { mutableStateOf(false) }
    val raw by produceState<ByteArray?>(null, path, remote) {
        value = try { remote?.fileText(project, path)?.body } catch (gone: CancellationException) { throw gone } catch (no: java.io.IOException) { problem = if (no is Refused && no.status == 413) "This file is too large to show here." else no.message ?: "It can't be shown."; null }
    }
    val text = remember(raw) { raw?.takeIf { bytes -> bytes.take(4000).none { it == 0.toByte() } }?.decodeToString() }
    val written = kind == "md" || kind == "markdown"
    Sheet(layer, path.substringAfterLast('/'), full = true, onBack = onBack, actions = {
        if (written) IconButton(Icons.Code, if (plain) "Show it laid out" else "Show the plain text", { plain = !plain }, color = if (plain) look.blue else look.ink)
        if (text != null) {
            IconButton(Icons.Copy, "Copy all of it", { copyText(context, text); app.stage.say("Copied") })
            IconButton(Icons.Share, "Share", { shareText(context, text) })
        }
    }) {
        Words(path, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), Type.tiny.copy(fontFamily = Mono), look.soft)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                problem != null -> Words(problem.orEmpty(), Modifier.padding(20.dp), Type.small, look.soft)
                raw == null -> Words("Loading", Modifier.padding(20.dp), Type.small, look.soft)
                kind in PICTURES -> {
                    val picture = remember(raw) { android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw!!.size) }
                    if (picture != null) Zoomed { androidx.compose.foundation.Image(picture.asImageBitmap(), path, Modifier.fillMaxSize()) }
                }
                text == null -> Words("This is not a text file.", Modifier.padding(20.dp), Type.small, look.soft)
                written && !plain -> LazyColumn(contentPadding = PaddingValues(20.dp, 8.dp)) { items(Markdown.read(text)) { BlockView(it, Modifier.padding(vertical = 6.dp)) } }
                else -> CodeLines(text, kind)
            }
        }
        SheetEnd()
    }
}

/** A long file line by line, so only what is on screen is drawn. */
@Composable
fun CodeLines(text: String, language: String) {
    val colors = look
    val lines = remember(text, colors) {
        val all = coloured(text, language, colors)
        var at = 0
        text.split("\n").map { line -> all.subSequence(at, at + line.length).also { at += line.length + 1 } }
    }
    val size = LocalReading.current.codeSize
    val style = Type.code.copy(color = colors.ink, fontSize = androidx.compose.ui.unit.TextUnit(size.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp))
    val gutter = (lines.size.toString().length * 8 + 14).dp
    val wrap = LocalReading.current.wrap
    val across = androidx.compose.foundation.rememberScrollState()
    androidx.compose.foundation.text.selection.SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().background(colors.code).keepsDrag(), contentPadding = PaddingValues(vertical = 10.dp)) {
            items(lines.size) { i ->
                Row(Modifier.fillMaxWidth()) {
                    androidx.compose.foundation.text.selection.DisableSelection { Words("${i + 1}", Modifier.padding(end = 10.dp).then(Modifier.size(gutter, 20.dp)), Type.code, colors.faint, 1, androidx.compose.ui.text.style.TextAlign.End) }
                    androidx.compose.foundation.text.BasicText(lines[i], if (wrap) Modifier.padding(end = 12.dp) else Modifier.horizontalScroll(across), style, softWrap = wrap)
                }
            }
        }
    }
}
