// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint as Brush
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Album
import app.bleep.data.DraftPicture
import app.bleep.data.FileKind
import app.bleep.data.Here
import app.bleep.data.Part
import app.bleep.data.Picture
import app.bleep.data.Tabs
import app.bleep.nav.Place
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pictures the computer has. Seen once they stay on the phone, so a chat reads the same without it. */
object Seen {
    private val near = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount / 1024
    }

    fun ready(key: String): ImageBitmap? = near[key]

    suspend fun picture(app: Hub, src: String, longest: Int): ImageBitmap = withContext(Dispatchers.IO) {
        near["$src@$longest"]?.let { return@withContext it }
        val raw = bytes(app, src)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, size)
        val fit = generateSequence(1) { it * 2 }.first { maxOf(size.outWidth, size.outHeight) / it <= longest * 1.5f }
        val made = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = fit })?.asImageBitmap()
            ?: throw java.io.IOException("This picture can't be shown.")
        near.put("$src@$longest", made)
        made
    }

    /** Whether [src] is a picture of this app's own, on the computer or on this phone, and not one from the web. */
    fun knows(src: String) = src.startsWith("/api/") || Here.has(src) || Album.has(src)

    suspend fun bytes(app: Hub, src: String): ByteArray = withContext(Dispatchers.IO) {
        if (Here.has(src)) return@withContext app.here.picture(src)
        if (Album.has(src)) return@withContext app.album.read(src)
        val remote = app.remote.value ?: throw java.io.IOException("This picture is on your computer.")
        val name = MessageDigest.getInstance("SHA-256").digest("${remote.id}$src".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        // Of a private chat nothing is kept, not even for a moment.
        if ("/threads/${Place.PRIVATE}-" in src) return@withContext remote.picture(src)
        val file = File(File(app.app.cacheDir, "seen").apply { mkdirs() }, name)
        if (file.exists()) return@withContext file.readBytes().also { file.setLastModified(System.currentTimeMillis()) }
        remote.picture(src).also { raw ->
            file.writeBytes(raw)
            trim(file.parentFile!!)
        }
    }

    private fun trim(folder: File) {
        val all = folder.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var sum = 0L
        all.forEach { sum += it.length(); if (sum > 200L * 1024 * 1024) it.delete() }
    }
}

@Composable
fun RemotePicture(app: Hub, src: String, title: String, modifier: Modifier = Modifier, longest: Int = 900, crop: Boolean = false) {
    val remote by app.remote.collectAsStateWithLifecycle()
    var failed by remember(src) { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    val picture by produceState(Seen.ready("$src@$longest"), src, remote, tries) {
        if (value != null || !Seen.knows(src)) { failed = value == null; return@produceState }
        failed = false
        value = try { Seen.picture(app, src, longest) } catch (gone: CancellationException) { throw gone } catch (_: Exception) { null }
        failed = value == null
    }
    val made = picture
    if (made != null) Image(made, title.ifBlank { "Picture" }, modifier, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
    else Box(modifier.background(look.card).then(if (crop) Modifier else Modifier.size(200.dp, 140.dp)).clickable(enabled = failed) { tries++ }, Alignment.Center) {
        if (failed) Words("Not loaded. Tap to try again.", Modifier.padding(12.dp), Type.note, look.soft)
    }
}

/** A picture over the whole screen: two fingers make it bigger, two taps too. */
@Composable
fun PictureSheet(app: Hub, layer: Layer, pictures: List<Picture>, first: Int, name: ((Int) -> String)? = null, foot: @Composable (Int) -> Unit = {}) {
    val context = LocalContext.current
    val pages = rememberPagerState(first) { pictures.size }
    val now = pictures[pages.currentPage.coerceIn(pictures.indices)]
    Sheet(layer, name?.invoke(pages.currentPage.coerceIn(pictures.indices)) ?: now.title.ifBlank { if (pictures.size > 1) "${pages.currentPage + 1} of ${pictures.size}" else "Picture" }, full = true, actions = {
        IconButton(Icons.Download, "Save to this phone", { app.act { savePicture(context, Seen.bytes(app, now.src), now.title); app.stage.say("Saved to your photos") } })
        IconButton(Icons.Share, "Share", { app.act { sharePicture(context, Seen.bytes(app, now.src)) } })
    }) {
        HorizontalPager(pages, Modifier.weight(1f).fillMaxWidth()) { i -> Zoomed { RemotePicture(app, pictures[i].src, pictures[i].title, Modifier.fillMaxSize(), longest = 2400) } }
        foot(pages.currentPage.coerceIn(pictures.indices))
        SheetEnd()
    }
}

@Composable
fun Zoomed(content: @Composable () -> Unit) {
    var zoom by remember { mutableStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val wide = constraints.maxWidth
        val tall = constraints.maxHeight
        fun kept(at: Offset) = Offset(at.x.coerceIn(-wide * (zoom - 1) / 2, wide * (zoom - 1) / 2), at.y.coerceIn(-tall * (zoom - 1) / 2, tall * (zoom - 1) / 2))
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val by = event.calculateZoom()
                        if (event.changes.size > 1 || zoom > 1.01f) {
                            zoom = (zoom * by).coerceIn(1f, 6f)
                            move = kept(move + event.calculatePan())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }.pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; move = Offset.Zero } else zoom = 2.5f })
            }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = move.x; translationY = move.y },
        ) { content() }
    }
}

suspend fun savePicture(context: Context, raw: ByteArray, title: String) = withContext(Dispatchers.IO) {
    val type = if (raw.size > 3 && raw[0] == 0x89.toByte()) "image/png" else if (raw.size > 12 && raw.decodeToString(8, 12) == "WEBP") "image/webp" else "image/jpeg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "${title.take(40).ifBlank { "Bleep" }.replace(Regex("[^\\w -]"), "")}-${System.currentTimeMillis()}")
        put(MediaStore.Images.Media.MIME_TYPE, type)
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Bleep")
    }
    val at = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException("The picture could not be saved.")
    context.contentResolver.openOutputStream(at)?.use { it.write(raw) }
}

suspend fun sharePicture(context: Context, raw: ByteArray) {
    val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "picture.png")
    withContext(Dispatchers.IO) { file.writeBytes(raw) }
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/*").putExtra(android.content.Intent.EXTRA_STREAM, uri)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

// --- Things an answer made -----------------------------------------------------------------------------

@Composable
fun MadeCard(app: Hub, place: Place, bit: Bit.Made) {
    val part = bit.part
    val page = part.name == "render_html"
    val title = (if (page) part.arg("title") else part.name).orEmpty().ifBlank { if (page) "A page" else part.title.ifBlank { "File" } }
    val file = if (page) null else Filed.of(place.id).firstOrNull { it.fileName == part.name || it.name == part.name }
    val note = if (page) "Page · tap to open" else listOfNotNull(part.kind.ifBlank { null }, part.size?.let(::bytes)).joinToString(" · ")
    Card(title, note, Modifier.padding(vertical = 8.dp), {
        if (page) Box(Modifier.size(40.dp).clip(SmallBox).background(look.raised), Alignment.Center) { Sign(Icons.Globe, color = look.soft) } else Stamp(title, FileKind.of(title, part.kind))
    }, when {
        page -> { { app.stage.open { WebSheet(app, it, place, bit.message, part, title) } } }
        file != null -> { { app.stage.open { FileView(app, it, remember { wanted(file) }) } } }
        else -> null
    })
}

@Composable
private fun Card(title: String, note: String, modifier: Modifier, mark: @Composable () -> Unit, onClick: (() -> Unit)?) = Row(
    modifier.fillMaxWidth().boxed(look.card, look.line).clickable(onClick != null, role = Role.Button) { onClick?.invoke() }.padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    mark()
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Words(title, style = Type.label, lines = 1)
        if (note.isNotEmpty()) Words(note, style = Type.note, color = look.soft, lines = 1)
    }
    if (onClick != null) Sign(Icons.ChevronRight, color = look.faint, size = 18.dp)
}

private const val FEW = 3
private val IN_CHANGES = setOf(FileKind.CODE, FileKind.WEB, FileKind.WRITING, FileKind.OTHER)

/** What a step wrote, each to be opened. In Code the changes show the code already, so only the rest is here. */
@Composable
fun FilesMade(app: Hub, place: Place, bit: Bit.Files) {
    val files = remember(bit, place.tab) { if (place.tab == Tabs.CODE) bit.files.filter { FileKind.of(it.title) !in IN_CHANGES } else bit.files }
    var all by rememberSaveable(bit.key) { mutableStateOf(false) }
    if (files.isNotEmpty()) Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
        files.take(if (all || files.size == FEW + 1) files.size else FEW).forEach { file ->
            val size = file.size?.let(::bytes).orEmpty()
            Card(file.title, size, Modifier, { Stamp(file.title, FileKind.of(file.title)) }) {
                app.stage.open { FileView(app, it, remember { Wanted(file.title, file.src, size = file.size, note = size) }) }
            }
        }
        if (!all && files.size > FEW + 1) Tap("Show all ${files.size} files") { all = true }
    }
}

/** A page a model wrote. It runs alone: no internet, no files, nothing of the app within its reach. */
@Composable
private fun WebSheet(app: Hub, layer: Layer, place: Place, message: String, part: Part, title: String) {
    val name = listOf("html", "code", "content").firstOrNull { part.arg(it) != null } ?: "html"
    val html by produceState(if (part.cut) null else part.arg(name), part) {
        if (value == null) value = runCatching { app.sourceOf(place.id)?.whole(place.id, message, part.id)?.args?.get(name)?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } }.getOrNull()
    }
    var code by remember { mutableStateOf(false) }
    Sheet(layer, title, full = true, actions = { IconButton(Icons.Code, if (code) "Show the page" else "Show the code", { code = !code }, color = if (code) look.blue else look.ink) }) {
        val text = html
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.White)) {
            when {
                text == null -> Words("Loading the page", Modifier.align(Alignment.Center), Type.small, Color.Gray)
                code -> Box(Modifier.fillMaxSize().background(look.page).padding(12.dp)) { CodeBox(text, "html") }
                else -> Page(text, Modifier.fillMaxSize())
            }
        }
    }
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
fun Page(html: String, modifier: Modifier) = AndroidView({ context ->
    WebView(context).apply {
        // Without this a page takes the window to have no height, and what is as tall as the window is gone.
        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.scheme == "data" || request.url.scheme == "about" || request.url.scheme == "blob") null
                else WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
    }
}, modifier, onRelease = { it.destroy() }) { it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }

// --- Drawing on a picture before it is sent --------------------------------------------------------------

enum class Mark(val label: String) { PEN("Pen"), BOX("Box"), ARROW("Arrow"), COVER("Cover"), PIXELS("Pixels"), BLUR("Blur") }

class Stroke(val mark: Mark, val color: Int, val points: List<Offset>, val seed: Long = 1)

private val INKS = listOf(0xFFFF1420, 0xFFFFC53D, 0xFF4CBF73, 0xFF3B7FE0, 0xFFFFFFFF, 0xFF0F1114).map { it.toInt() }

/** What hides something is burnt into the picture that is sent; nothing under it goes along. */
object Marking {
    fun draw(base: Bitmap, strokes: List<Stroke>): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(out)
        val unit = maxOf(out.width, out.height) / 100f
        for (stroke in strokes) paint(canvas, out, stroke, unit)
        return out
    }

    private fun paint(canvas: android.graphics.Canvas, whole: Bitmap, stroke: Stroke, unit: Float) {
        val points = stroke.points
        if (points.isEmpty()) return
        val brush = Brush(Brush.ANTI_ALIAS_FLAG).apply { color = stroke.color; style = Brush.Style.STROKE; strokeWidth = unit * 0.7f; strokeCap = Brush.Cap.ROUND; strokeJoin = Brush.Join.ROUND }
        val a = points.first()
        val b = points.last()
        val area = android.graphics.Rect(minOf(a.x, b.x).toInt().coerceIn(0, whole.width), minOf(a.y, b.y).toInt().coerceIn(0, whole.height), maxOf(a.x, b.x).toInt().coerceIn(0, whole.width), maxOf(a.y, b.y).toInt().coerceIn(0, whole.height))
        when (stroke.mark) {
            Mark.PEN -> {
                val path = android.graphics.Path().apply { moveTo(a.x, a.y); for (i in 1 until points.size) { val p = points[i - 1]; val q = points[i]; quadTo(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2) }; lineTo(b.x, b.y) }
                canvas.drawPath(path, brush)
            }
            Mark.BOX -> canvas.drawRect(area, brush)
            Mark.ARROW -> {
                canvas.drawLine(a.x, a.y, b.x, b.y, brush)
                val turn = kotlin.math.atan2(b.y - a.y, b.x - a.x)
                for (side in listOf(-0.5f, 0.5f)) canvas.drawLine(b.x, b.y, b.x - unit * 3.4f * kotlin.math.cos(turn + side), b.y - unit * 3.4f * kotlin.math.sin(turn + side), brush)
            }
            Mark.COVER -> canvas.drawRect(area, Brush().apply { color = stroke.color })
            Mark.PIXELS, Mark.BLUR -> if (area.width() > 2 && area.height() > 2) {
                val tones = Hiding.tones(area.left, area.top, area.right, area.bottom, whole.width, whole.height, whole::getPixel)
                val cells = Hiding.cells(area.width(), area.height(), tones, stroke.seed)
                // First in one solid colour: whatever comes on top, nothing shows through.
                canvas.drawRect(area, Brush().apply { color = tones.first })
                val small = Bitmap.createBitmap(cells.colors, cells.columns, cells.rows, Bitmap.Config.ARGB_8888)
                canvas.drawBitmap(small, null, area, Brush().apply { isFilterBitmap = stroke.mark == Mark.BLUR })
            }
        }
    }
}

@Composable
fun PictureEditor(app: Hub, layer: Layer, key: String, picture: DraftPicture) {
    val base by produceState<Bitmap?>(null, picture.file) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(picture.file) } }
    val strokes = remember { mutableStateListOf<Stroke>() }
    val undone = remember { mutableStateListOf<Stroke>() }
    var mark by remember { mutableStateOf(Mark.PEN) }
    // A cover starts black, and choosing it leaves the pen's colour alone.
    var pen by remember { mutableStateOf(INKS[0]) }
    var cover by remember { mutableStateOf(INKS.last()) }
    val ink = if (mark == Mark.COVER) cover else pen
    var now by remember { mutableStateOf<Stroke?>(null) }
    val feel = touch
    fun keep() {
        val picked = base ?: return
        val done = strokes.toList()
        layer.close()
        if (done.isEmpty()) return
        app.act {
            val next = withContext(Dispatchers.Default) { app.keepPicture(Marking.draw(picked, done), picture.name.substringBeforeLast('.')) }
            app.draft(key) { d -> d.copy(pictures = d.pictures.map { if (it.id == picture.id) next else it }) }
            File(picture.file).delete()
        }
    }
    Sheet(layer, "Draw on it", full = true, actions = {
        IconButton(Icons.Undo, "Undo", { strokes.removeLastOrNull()?.let { undone += it } }, enabled = strokes.isNotEmpty())
        IconButton(Icons.Redo, "Redo", { undone.removeLastOrNull()?.let { strokes += it } }, enabled = undone.isNotEmpty())
        WideButton("Done", { keep() }, kind = Look3.MAIN, height = 40.dp)
    }) {
        val whole = base
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            if (whole != null) {
                val fit = minOf(constraints.maxWidth / whole.width.toFloat(), constraints.maxHeight / whole.height.toFloat())
                val drawn = remember(strokes.size, now, whole) { (Marking.draw(whole, strokes + listOfNotNull(now))).asImageBitmap() }
                val density = androidx.compose.ui.platform.LocalDensity.current
                Canvas(
                    with(density) { Modifier.size((whole.width * fit).toDp(), (whole.height * fit).toDp()) }.clip(SmallBox)
                        .semantics { contentDescription = "Your picture. Draw with a finger." }
                        .pointerInput(whole, mark, ink) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                val points = arrayListOf(down.position / fit)
                                val seed = java.security.SecureRandom().nextLong()
                                do {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    points += change.position / fit
                                    now = Stroke(mark, ink, points.toList(), seed)
                                } while (change.pressed)
                                now?.let { strokes += it; undone.clear() }
                                now = null
                                feel.tick()
                            }
                        },
                ) { drawImage(drawn, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())) }
            }
        }
        Row(Modifier.fillMaxWidth().keepsDrag().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            Mark.entries.forEach { one ->
                val icon = when (one) { Mark.PEN -> Icons.Pen; Mark.BOX -> Icons.Square; Mark.ARROW -> Icons.ArrowUp; Mark.COVER -> Icons.Square; Mark.PIXELS -> Icons.Pixel; Mark.BLUR -> Icons.Blur }
                Row(
                    Modifier.clip(SmallBox).background(if (mark == one) look.blueWash else look.card).clickable(role = Role.RadioButton) { mark = one }.heightIn(min = 44.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tint = if (mark == one) look.blue else look.soft
                    // The box is empty and the cover is full, as they come out on the picture.
                    if (one == Mark.COVER) Box(Modifier.size(18.dp).padding(1.5.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(tint)) else Sign(icon, color = tint, size = 18.dp)
                    Words(one.label, Modifier.padding(start = 7.dp), Type.small, if (mark == one) look.blue else look.ink)
                }
            }
        }
        if (mark != Mark.PIXELS && mark != Mark.BLUR) Row(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
            INKS.forEach { one ->
                Box(Modifier.size(40.dp).clip(SmallBox).background(if (ink == one) look.blueWash else Color.Transparent).clickable(role = Role.RadioButton) { if (mark == Mark.COVER) cover = one else pen = one }, Alignment.Center) {
                    Box(Modifier.size(24.dp).boxed(Color(one), look.line, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)))
                }
            }
        } else Words("What is under it can't be brought back.", Modifier.padding(16.dp), Type.note, look.soft)
        SheetEnd()
    }
}
