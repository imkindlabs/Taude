// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.graphics.pdf.PdfRenderer
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import android.view.TextureView
import android.webkit.MimeTypeMap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.DraftFile
import app.bleep.data.FileKind
import app.bleep.data.Tabs
import app.bleep.data.contentOf
import app.bleep.data.safeName
import app.bleep.line.Refused
import app.bleep.nav.Place
import app.bleep.text.Cells
import app.bleep.text.Markdown
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A file of the computer that somebody wants to see. [path] is where the computer hands it out. With a [version] what
 * was fetched once is good until that changes; without one it is fetched anew every time.
 */
class Wanted(
    val name: String, val path: String, val type: String = "", val size: Long? = null, val version: String? = null,
    val note: String = "", val thread: String? = null, val chat: String = "",
) {
    val kind = FileKind.of(name, type)
    val ending = FileKind.ending(name)
    val mime get() = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending) ?: type.substringBefore(';').ifBlank { null } ?: "application/octet-stream"
}

/** Files that were looked at stay on the phone for a while, under their own name, so other apps can be handed them. */
object Fetched {
    private const val MOST = 400L * 1024 * 1024
    private const val SPARE = 50L * 1024 * 1024

    suspend fun file(app: Hub, one: Wanted, onSize: (Long) -> Unit = {}): File = withContext(Dispatchers.IO) {
        val remote = app.remote.value ?: throw IOException("This file is on your computer.")
        val shared = File(app.app.cacheDir, "shared")
        val mark = MessageDigest.getInstance("SHA-256").digest("${remote.id}${one.path}${one.version}".toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val folder = File(shared, mark).apply { mkdirs() }
        val file = File(folder, safeName(one.name))
        if (one.version != null && file.exists()) return@withContext file.also { folder.setLastModified(System.currentTimeMillis()) }
        if ((one.size ?: 0) > shared.usableSpace - SPARE) throw IOException("There is not enough room on this phone for ${bytes(one.size ?: 0)}.")
        val half = File(folder, ".${UUID.randomUUID()}")
        try {
            remote.fetch(one.path, half, onSize)
            file.delete()
            if (!half.renameTo(file)) throw IOException("The file could not be stored on this phone.")
        } finally {
            half.delete()
        }
        folder.setLastModified(System.currentTimeMillis())
        trim(shared, folder)
        file
    }

    private fun trim(shared: File, last: File) {
        var sum = 0L
        shared.listFiles { it: File -> it.isDirectory }?.sortedByDescending { if (it == last) Long.MAX_VALUE else it.lastModified() }?.forEach { folder ->
            sum += folder.walk().sumOf { it.length() }
            if (sum > MOST && folder != last) folder.deleteRecursively()
        }
    }
}

private fun hand(context: Context, file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

fun shareFile(context: Context, file: File, type: String) {
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, hand(context, file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** False when no app on this phone knows such a file. */
private fun openElsewhere(context: Context, file: File, type: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(hand(context, file), type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Into the phone's own Downloads. Phones before Android 10 want a permission for that, so there it is shared instead. */
private val mayKeep get() = Build.VERSION.SDK_INT >= 29

private suspend fun keep(context: Context, file: File, type: String) = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, file.name)
        put(MediaStore.Downloads.MIME_TYPE, type)
        put(MediaStore.Downloads.RELATIVE_PATH, "Download/Bleep")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val store = context.contentResolver
    val at = store.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("The file could not be saved.")
    try {
        store.openOutputStream(at)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        store.update(at, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    } catch (no: Exception) {
        store.delete(at, null, null)
        throw no
    }
}

// --- What can be done with a file ------------------------------------------------------------------------

@Composable
fun Act(icon: ImageVector, name: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(SmallBox).background(look.raised).clickable(enabled = enabled, role = Role.Button, onClick = onClick).dim(enabled, 0.4f).padding(vertical = 10.dp),
    Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally,
) {
    Sign(icon, size = 19.dp)
    Words(name, style = Type.tiny, lines = 1)
}

/** Where the file came from, and what else can be done with it. [text] is what a model could read of it. */
@Composable
fun FileFoot(app: Hub, layer: Layer, one: Wanted, text: String? = null, fetch: suspend () -> File = { Fetched.file(app, one) }) {
    val context = LocalContext.current
    val frame = LocalFrame.current
    val home = homeNow()
    val places by app.places.collectAsStateWithLifecycle()
    val picture = one.kind == FileKind.PICTURE
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
        if (one.chat.isNotBlank()) Words("From “${one.chat}”", style = Type.small, lines = 1)
        if (one.note.isNotBlank()) Words(one.note, Modifier.padding(top = 2.dp), Type.note, look.soft, 1)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
            Act(Icons.Expand, "Open with", true, Modifier.weight(1f)) {
                app.act { if (!openElsewhere(context, fetch(), one.mime)) app.stage.say("No app on this phone opens this kind of file.") }
            }
            // A picture has its own button for that, and goes to the photos.
            if (mayKeep && !picture) Act(Icons.Download, "Save", true, Modifier.weight(1f)) {
                app.act { keep(context, fetch(), one.mime); app.stage.say("Saved to Downloads") }
            }
            if (picture || text != null && text.length <= Hub.FILE_BYTES) Act(Icons.NewChat, "Ask about it", true, Modifier.weight(1f)) {
                app.act {
                    // Into the chat that is open under this, or into a new one.
                    val now = places.now
                    val to = if (now.kind == Place.CHAT || now.kind == Place.START && (now.tab == Tabs.CODE || now.tab == Tabs.CHAT)) now else Place(Tabs.CHAT)
                    val key = app.draftKey(to)
                    if (picture) {
                        val drawn = app.takeBytes(Seen.bytes(app, one.path))
                        app.draft(key) { it.copy(pictures = it.pictures + drawn.copy(name = one.name)) }
                    } else app.draft(key) { it.copy(files = it.files + DraftFile(UUID.randomUUID().toString(), one.name, text.orEmpty())) }
                    app.stage.closeAll()
                    if (to != now) app.go(to)
                    app.stage.clear()
                    frame.write++
                }
            }
            // Not where one already is.
            if (one.thread != null && places.now.id != one.thread) Act(Icons.Chat, "Go to chat", true, Modifier.weight(1f)) {
                layer.close()
                app.go(Place(if (rowOf(home, one.thread)?.code == true) Tabs.CODE else Tabs.CHAT, Place.CHAT, one.thread, one.chat))
            }
        }
    }
}

// --- Looking at a file -----------------------------------------------------------------------------------

/** More than this is not fetched before somebody says so. */
private const val AT_ONCE = 25L * 1024 * 1024
/** More of a text than anybody reads on a phone. */
private const val MOST_TEXT = 2 * 1024 * 1024

private class Written(val text: String, val cut: Boolean)

/** A file of a project, as it is at this moment. */
@Composable
fun FileSheet(app: Hub, layer: Layer, project: String, path: String, onBack: (() -> Unit)?) =
    FileView(app, layer, remember(project, path) { Wanted(path.substringAfterLast('/'), contentOf(project, path), note = path) }, onBack)

@Composable
fun FileView(app: Hub, layer: Layer, one: Wanted, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    var go by remember(one) { mutableStateOf((one.size ?: 0) <= AT_ONCE) }
    var got by remember(one) { mutableLongStateOf(0L) }
    var fetching by remember(one) { mutableStateOf(false) }
    var tries by remember(one) { mutableIntStateOf(0) }
    var problem by remember(one) { mutableStateOf<String?>(null) }
    var plain by rememberSaveable(one.path) { mutableStateOf(false) }
    val file by produceState<File?>(null, one, go, tries, remote) {
        if (!go || value != null) return@produceState
        problem = null
        value = try { Fetched.file(app, one) { got = it } } catch (gone: CancellationException) { throw gone } catch (no: IOException) {
            problem = if (no is Refused && no.status == 413) "This file is too large to show here." else no.message ?: "It can't be shown."
            null
        }
    }
    // Null while it is read, and empty of text when it is none.
    val written by produceState<Written?>(null, file) {
        val from = file ?: return@produceState
        value = if (one.kind in READ) withContext(Dispatchers.IO) { read(from) } else Written("", false)
    }
    val text = written?.text?.takeIf { it.isNotEmpty() }
    val both = one.kind == FileKind.WEB || one.ending == "md" || one.ending == "markdown"
    Sheet(layer, one.name, full = true, onBack = onBack, actions = {
        if (both && text != null) IconButton(Icons.Code, if (plain) "Show it laid out" else "Show the plain text", { plain = !plain }, color = if (plain) look.blue else look.ink)
        if (text != null) IconButton(Icons.Copy, "Copy all of it", { copyText(context, text); app.stage.say("Copied") })
        file?.let { IconButton(Icons.Share, "Share", { shareFile(context, it, one.mime) }) }
    }) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val ready = file
            when {
                problem != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Words(problem.orEmpty(), style = Type.small, color = look.soft, align = TextAlign.Center)
                    Tap("Try again") { tries++ }
                }
                !go && fetching -> Coming(one, got)
                // Nothing would come of fetching it only to say so.
                !go && one.kind == FileKind.OTHER -> Closed(one, UNKNOWN) {}
                !go -> Closed(one, "This file is large, so it is only fetched when you say so.") { WideButton("Fetch ${bytes(one.size ?: 0)}", { go = true }, kind = Look3.MAIN) }
                ready == null -> Coming(one, got)
                one.kind == FileKind.PICTURE -> Drawn(ready, one)
                one.kind == FileKind.PDF -> PdfView(app, ready, one)
                one.kind == FileKind.SOUND || one.kind == FileKind.VIDEO -> Playing(ready, one)
                written == null -> {}
                text == null -> Closed(one, if (ready.length() == 0L) "This file is empty." else UNKNOWN) {}
                one.kind == FileKind.WEB && !plain -> Box(Modifier.fillMaxSize().background(Color.White)) { Page(if (one.ending == "svg") middle(text) else text, Modifier.fillMaxSize()) }
                one.kind == FileKind.TABLE -> CellsView(text, one.ending)
                both && !plain -> Laid(text)
                one.kind == FileKind.WRITING && !both -> Lines(text)
                else -> CodeLines(text, if (text.length > 300_000) "" else one.ending)
            }
        }
        if (written?.cut == true) Words("Only the beginning is shown. The whole file can be opened with another app.", Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), Type.note, look.soft)
        FileFoot(app, layer, one, text?.takeIf { written?.cut == false }) {
            file ?: try { fetching = true; Fetched.file(app, one) { got = it } } finally { fetching = false }
        }
        SheetEnd()
    }
}

/** A drawing alone on a page sits in the middle of it. */
private fun middle(svg: String) = "<!doctype html><meta name=viewport content='width=device-width'><style>body{margin:0;height:100vh;display:grid;place-items:center}svg{max-width:86vw;max-height:86vh;width:86vw}</style>$svg"

private const val UNKNOWN = "Bleep can't show this kind of file. Another app on this phone may."

private val READ = setOf(FileKind.TABLE, FileKind.WRITING, FileKind.WEB, FileKind.CODE, FileKind.OTHER)

private fun read(file: File): Written {
    val raw = file.inputStream().use { it.readNBytes(MOST_TEXT + 1) }
    if (raw.take(8000).any { it == 0.toByte() }) return Written("", false)
    val cut = raw.size > MOST_TEXT
    return Written((if (cut) raw.copyOf(MOST_TEXT) else raw).decodeToString().replace("\r\n", "\n"), cut)
}

@Composable
private fun Closed(one: Wanted, note: String, extra: @Composable () -> Unit) = Column(Modifier.fillMaxSize().padding(horizontal = 40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Stamp(one.name, one.kind)
    Words(note, Modifier.padding(top = 16.dp, bottom = 16.dp), Type.small, look.soft, align = TextAlign.Center)
    extra()
}

@Composable
private fun Coming(one: Wanted, got: Long) {
    // What is there in a blink needs no words about it.
    val late by produceState(false) { delay(350); value = true }
    if (late) Column(Modifier.fillMaxSize().padding(horizontal = 40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        val whole = one.size ?: 0
        if (whole > 0) Meter((got.toFloat() / whole).coerceIn(0f, 1f), Modifier.widthIn(max = 260.dp).fillMaxWidth()) else Working()
        Words(if (whole > 0) "${bytes(got)} of ${bytes(whole)}" else if (got > 0) bytes(got) else "Fetching it", Modifier.padding(top = 12.dp), Type.note, look.soft)
    }
}

@Composable
private fun Drawn(file: File, one: Wanted) {
    val picture by produceState<Result<Bitmap>?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, size)
                val fit = generateSequence(1) { it * 2 }.first { maxOf(size.outWidth, size.outHeight) / it <= 3600 }
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = fit }) ?: throw IOException()
            }
        }
    }
    val drawn = picture?.getOrNull()
    if (drawn != null) Zoomed { Image(drawn.asImageBitmap(), one.name, Modifier.fillMaxSize()) }
    else if (picture != null) Closed(one, "Bleep can't show this picture. Another app on this phone may.") {}
}

// --- Text ------------------------------------------------------------------------------------------------

/** Words as words: they go over the edge into the next line and have no numbers. */
@Composable
private fun Lines(text: String) = SelectionContainer {
    val lines = remember(text) { text.split('\n') }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp)) { items(lines.size) { i -> Words(lines[i], style = Type.small) } }
}

@Composable
private fun Laid(text: String) = SelectionContainer {
    val blocks = remember(text) { Markdown.read(text) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp)) { items(blocks) { BlockView(it, Modifier.padding(vertical = 6.dp)) } }
}

/** The top row stays in sight, and all of it moves sideways together. */
@Composable
private fun CellsView(text: String, ending: String) {
    val cells by produceState<Result<Cells?>?>(null, text) { value = withContext(Dispatchers.Default) { runCatching { Cells.read(text, ending) } } }
    val table = cells?.getOrNull()
    if (table != null) TableOf(table) else if (cells != null) Lines(text)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TableOf(table: Cells) {
    val line = look.line
    val widths = remember(table) { table.widths.map { (it * 7.4f + 26).dp } }
    @Composable fun Line(row: List<String>, head: Boolean) = Row(Modifier.fillMaxWidth().background(if (head) look.card else Color.Transparent)) {
        widths.forEachIndexed { c, wide ->
            Words(row.getOrElse(c) { "" }, Modifier.width(wide).padding(horizontal = 12.dp, vertical = 9.dp), if (head) Type.note.copy(fontWeight = FontWeight.SemiBold) else Type.note, lines = if (head) 1 else 4, align = if (table.numbers[c]) TextAlign.End else TextAlign.Start)
        }
    }
    SelectionContainer {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The lines go all the way even where the cells don't.
            val wide = maxOf(maxWidth, widths.reduce { a, b -> a + b })
            LazyColumn(Modifier.keepsDrag().horizontalScroll(rememberScrollState()).width(wide).fillMaxHeight(), contentPadding = PaddingValues(bottom = 12.dp)) {
                stickyHeader { Line(table.head, true) }
                itemsIndexed(table.rows) { i, row ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                    Line(row, false)
                }
                if (table.more) item { Words("The first ${Cells.MOST_ROWS} rows", Modifier.padding(12.dp), Type.note, look.soft) }
            }
        }
    }
}

// --- PDF -------------------------------------------------------------------------------------------------

/** The phone's own reader draws one page at a time. */
private class Leaves(file: File) {
    private val held = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val reader = try { PdfRenderer(held) } catch (no: Exception) { held.close(); throw no }
    private val turn = Mutex()
    private var closed = false
    val count = reader.pageCount

    suspend fun page(i: Int, wide: Int): Bitmap? = withContext(Dispatchers.IO) {
        turn.withLock {
            if (closed) return@withLock null
            reader.openPage(i).use { page ->
                val width = wide.coerceIn(1, 4000)
                val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 8000)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }
        }
    }

    suspend fun close() = turn.withLock { if (!closed) { closed = true; reader.close(); held.close() } }
}

@Composable
private fun PdfView(app: Hub, file: File, one: Wanted) {
    val opened by produceState<Result<Leaves>?>(null, file) {
        val made = withContext(Dispatchers.IO) { runCatching { Leaves(file) } }
        value = made
        awaitDispose { made.getOrNull()?.let { app.scope.launch { it.close() } } }
    }
    val now = opened
    val leaves = now?.getOrNull()
    if (leaves != null) PdfPages(app, leaves)
    else if (now != null) Closed(one, if (now.exceptionOrNull() is SecurityException) "This PDF has a password. Another app can open it." else "Bleep can't show this PDF. Another app on this phone may.") {}
}

@Composable
private fun PdfPages(app: Hub, leaves: Leaves) {
    val list = rememberLazyListState()
    var width by remember { mutableIntStateOf(0) }
    // Until it is drawn, a page is taken to be as tall as the last one.
    var ratio by remember { mutableFloatStateOf(0.707f) }
    Box(Modifier.fillMaxSize().background(look.ground).onSizeChanged { width = it.width }) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(leaves.count) { i ->
                val page by produceState<Bitmap?>(null, i, width) { if (width > 0) value = leaves.page(i, width)?.also { ratio = it.width.toFloat() / it.height } }
                val drawn = page
                Box(
                    Modifier.fillMaxWidth().aspectRatio(drawn?.let { it.width.toFloat() / it.height } ?: ratio).background(Color.White)
                        .clickable(enabled = drawn != null, onClickLabel = "Look closer") { app.stage.open { CloserSheet(it, leaves, i) } },
                ) { if (drawn != null) Image(drawn.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth) }
            }
        }
        val now by remember { derivedStateOf { list.layoutInfo.run { visibleItemsInfo.lastOrNull { it.offset < viewportEndOffset / 2 }?.index } ?: list.firstVisibleItemIndex } }
        if (leaves.count > 1) Box(Modifier.align(Alignment.BottomEnd).padding(14.dp).clip(SmallBox).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 10.dp, vertical = 5.dp)) {
            Words("${now + 1} / ${leaves.count}", style = Type.note, color = Color.White, lines = 1)
        }
    }
}

@Composable
private fun CloserSheet(layer: Layer, leaves: Leaves, i: Int) = Sheet(layer, "Page ${i + 1}", full = true) {
    val page by produceState<Bitmap?>(null) { value = leaves.page(i, 2600) }
    Box(Modifier.weight(1f).fillMaxWidth()) { page?.let { Zoomed { Image(it.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize()) } } }
    SheetEnd()
}

// --- Sound and video ---------------------------------------------------------------------------------------

@Composable
private fun Playing(file: File, one: Wanted) {
    val context = LocalContext.current
    val video = one.kind == FileKind.VIDEO
    var ready by remember(file) { mutableStateOf(false) }
    var broken by remember(file) { mutableStateOf(false) }
    var runs by remember(file) { mutableStateOf(false) }
    var at by remember(file) { mutableIntStateOf(0) }
    var whole by remember(file) { mutableIntStateOf(0) }
    var ratio by remember(file) { mutableFloatStateOf(16f / 9) }
    val player = remember(file) { MediaPlayer() }
    val sounds = remember { context.getSystemService(AudioManager::class.java) }
    val focus = remember(player) {
        val use = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(if (video) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC).build()
        player.setAudioAttributes(use)
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(use).setOnAudioFocusChangeListener { if (it < 0 && ready) { player.pause(); runs = false } }.build()
    }
    DisposableEffect(player) {
        player.setOnPreparedListener { whole = it.duration.coerceAtLeast(0); ready = true; if (video) it.seekTo(1) }
        player.setOnCompletionListener { runs = false; at = whole }
        player.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) ratio = w.toFloat() / h }
        player.setOnErrorListener { _, _, _ -> broken = true; true }
        try { player.setDataSource(file.path); player.prepareAsync() } catch (_: Exception) { broken = true }
        onDispose { sounds.abandonAudioFocusRequest(focus); player.release() }
    }
    LaunchedEffect(runs) { while (runs) { at = player.currentPosition; delay(100) } }
    fun turn() {
        if (!ready) return
        if (runs) player.pause() else {
            Speaker.stop()
            sounds.requestAudioFocus(focus)
            if (at >= whole) at = 0.also { player.seekTo(0) }
            player.start()
        }
        runs = !runs
    }
    if (broken) Closed(one, "Bleep can't play this. Another app on this phone may.") {}
    else Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        if (video) Box(Modifier.weight(1f, fill = false).aspectRatio(ratio).clip(SmallBox).background(Color.Black).clickable(onClickLabel = if (runs) "Pause" else "Play") { turn() }, Alignment.Center) {
            AndroidView({ TextureView(it).apply { surfaceTextureListener = Screen(player) } }, Modifier.fillMaxSize())
            if (ready && !runs) Box(Modifier.size(56.dp).clip(Box14).background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) { Sign(Icons.Play, color = Color.White, size = 24.dp) }
        } else Box(Modifier.size(72.dp).clip(Box14).background(look.raised).clickable(role = Role.Button, onClickLabel = if (runs) "Pause" else "Play") { turn() }, Alignment.Center) {
            Sign(if (runs) Icons.Pause else Icons.Play, Modifier.semantics { contentDescription = if (runs) "Pause" else "Play" }, size = 28.dp)
        }
        Seek(if (whole > 0) at.toFloat() / whole else 0f, Modifier.padding(top = 24.dp)) { to -> if (ready) { at = (whole * to).toInt(); player.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST) } }
        Row(Modifier.fillMaxWidth()) {
            Words(clockOf(at), Modifier.weight(1f), Type.note, look.soft)
            Words(if (whole > 0) clockOf(whole) else "", style = Type.note, color = look.soft)
        }
    }
}

private class Screen(private val player: MediaPlayer) : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(on: SurfaceTexture, width: Int, height: Int) { runCatching { player.setSurface(Surface(on)) } }
    override fun onSurfaceTextureSizeChanged(on: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureDestroyed(on: SurfaceTexture): Boolean { runCatching { player.setSurface(null) }; return true }
    override fun onSurfaceTextureUpdated(on: SurfaceTexture) = Unit
}

private fun clockOf(ms: Int): String = (ms / 1000).let { if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%d:%02d".format(it / 60, it % 60) }

@Composable
private fun Seek(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    var wide by remember { mutableIntStateOf(1) }
    Box(
        modifier.fillMaxWidth().height(36.dp).onSizeChanged { wide = it.width.coerceAtLeast(1) }
            .semantics { contentDescription = "Place in it"; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f); setProgress { onChange(it.coerceIn(0f, 1f)); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onChange((down.position.x / wide).coerceIn(0f, 1f))
                    down.consume()
                    horizontalDrag(down.id) { onChange((it.position.x / wide).coerceIn(0f, 1f)); it.consume() }
                }
            },
        Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(SmallBox).background(look.pressed))
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(4.dp).clip(SmallBox).background(look.blueFill))
        val now = value.coerceIn(0f, 1f)
        Box(Modifier.offset { IntOffset(((wide - 10.dp.roundToPx()) * now).toInt(), 0) }.size(10.dp, 20.dp).clip(RoundedCornerShape(3.dp)).background(look.ink))
    }
}

// --- Code ------------------------------------------------------------------------------------------------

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
    val style = Type.code.copy(color = colors.ink, fontSize = TextUnit(size.toFloat(), TextUnitType.Sp))
    val gutter = (lines.size.toString().length * 8 + 14).dp
    val wrap = LocalReading.current.wrap
    val across = rememberScrollState()
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().background(colors.code).keepsDrag(), contentPadding = PaddingValues(vertical = 10.dp)) {
            items(lines.size) { i ->
                Row(Modifier.fillMaxWidth()) {
                    DisableSelection { Words("${i + 1}", Modifier.padding(end = 10.dp).then(Modifier.size(gutter, 20.dp)), Type.code, colors.faint, 1, TextAlign.End) }
                    BasicText(lines[i], if (wrap) Modifier.padding(end = 12.dp) else Modifier.horizontalScroll(across), style, softWrap = wrap)
                }
            }
        }
    }
}
