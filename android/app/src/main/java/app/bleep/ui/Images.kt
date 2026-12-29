// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bleep.Hub
import app.bleep.data.Album
import app.bleep.data.Draft
import app.bleep.data.DraftPicture
import app.bleep.data.ImageJob
import app.bleep.data.ImageLoad
import app.bleep.data.ImageModel
import app.bleep.data.ImageState
import app.bleep.data.ImageSteps
import app.bleep.data.MadeImage
import app.bleep.data.Making
import app.bleep.data.Picture
import app.bleep.data.Reach
import app.bleep.data.Remote
import app.bleep.data.Tabs
import app.bleep.data.deleteImage
import app.bleep.data.dropImageJob
import app.bleep.data.gallery
import app.bleep.data.imageJobs
import app.bleep.data.imageLoad
import app.bleep.data.imageModels
import app.bleep.data.imageState
import app.bleep.data.imageSteps
import app.bleep.data.makeImage
import app.bleep.data.startImages
import app.bleep.data.starts
import app.bleep.data.stopImages
import app.bleep.phone.Access
import app.bleep.phone.House
import app.bleep.phone.Known
import app.bleep.phone.Look
import app.bleep.phone.Shape
import app.bleep.phone.Style
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// --- What the page and the box under it both need ----------------------------------------------------------

/** What the computer said last about its pictures. */
private object Painting {
    var of: String? = null
    var state by mutableStateOf<ImageState?>(null)
    var models by mutableStateOf<List<ImageModel>?>(null)
    var jobs by mutableStateOf<List<ImageJob>>(emptyList())
    var steps by mutableStateOf(ImageSteps())
    var load by mutableStateOf(ImageLoad())
    var pictures by mutableStateOf<List<MadeImage>>(emptyList())
    var more by mutableStateOf(false)
    /** The model somebody started from here. */
    var starting by mutableStateOf<ImageModel?>(null)
    /** Goes up when something was asked for, so nobody waits for the next look. */
    var asked by mutableIntStateOf(0)
    /** Pictures that went wrong and were cleared away. */
    val gone = mutableStateListOf<String>()
    var count by mutableIntStateOf(1)
    var style by mutableStateOf<Style?>(null)

    val going get() = jobs.filter { it.status == "running" || it.status == "queued" }
    val name get() = state?.takeIf { it.loaded }?.let { modelName(it.name ?: it.repo.orEmpty()) }

    fun clear(next: String?) {
        if (of == next) return
        of = next
        state = null; models = null; jobs = emptyList(); steps = ImageSteps(); load = ImageLoad(); pictures = emptyList(); more = false; starting = null
        gone.clear()
    }
}

/** Who makes the next picture: the computer when [access] is null, or a model behind a key. */
@Immutable
private class PaintBy(val access: Access?, val model: Known?, val name: String, val ready: Boolean, val starts: Boolean) {
    val far get() = access == null
}

fun painterId(access: Access, model: Known) = "${access.id}::${model.id}"

/** Whether there is anything on this phone or linked to it that may make pictures. */
@Composable
fun paints(app: Hub): Boolean {
    val remote by app.remote.collectAsStateWithLifecycle()
    return remote != null || app.phone.keys.all.collectAsStateWithLifecycle().value.any { it.painters.isNotEmpty() }
}

/** What stands at the bottom of the box. Null while nobody was chosen. */
@Composable
private fun painterNow(app: Hub): PaintBy? {
    val remote by app.remote.collectAsStateWithLifecycle()
    val keys by app.phone.keys.all.collectAsStateWithLifecycle()
    val wanted = app.settings.collectAsStateWithLifecycle().value.painter
    if (wanted != null && "::" in wanted) {
        val access = keys.firstOrNull { it.id == wanted.substringBefore("::") }
        val model = access?.painters?.firstOrNull { it.id == wanted.substringAfter("::") }
        // Nobody says whether it takes a picture: then it may try.
        if (access != null && model != null) return PaintBy(access, model, modelName(model.name.ifBlank { model.id }), true, model.sees != false)
    }
    if (remote == null) return null
    val state = Painting.state ?: return null
    if (!state.loaded) return null
    return PaintBy(null, null, Painting.name.orEmpty(), true, state.starts != null)
}

/** About a million dots in the outline of [wide] to [tall], in the steps image models take. */
internal fun sized(wide: Int, tall: Int): Pair<Int, Int> {
    if (wide <= 0 || tall <= 0) return 1024 to 1024
    val scale = sqrt(1024.0 * 1024 / (wide.toDouble() * tall))
    fun step(n: Int) = ((n * scale / 16).roundToInt() * 16).coerceIn(256, 2048)
    return step(wide) to step(tall)
}

/**
 * How many pictures stand side by side, row after row. The ones in a row are equally tall and fill it from edge
 * to edge, so there are no holes. [room] is how wide a row is, and [aim] how tall one looks best.
 */
internal fun rowsOf(ratios: List<Float>, room: Float, gap: Float, aim: Float): List<Int> {
    // How far from [aim] the rows are with the first n pictures, and how many of those stand in the last row.
    val off = FloatArray(ratios.size + 1) { if (it == 0) 0f else Float.MAX_VALUE }
    val last = IntArray(ratios.size + 1)
    for (end in 1..ratios.size) {
        var sum = 0f
        for (count in 1..end) {
            sum += ratios[end - count]
            val tall = (room - gap * (count - 1)) / sum
            if (count > 1 && tall < aim * 0.5f) break
            val now = off[end - count] + ln(tall / aim).let { it * it }
            if (now < off[end]) { off[end] = now; last[end] = count }
        }
    }
    return generateSequence(ratios.size) { it - last[it] }.takeWhile { it > 0 }.map { last[it] }.toList().asReversed()
}

/** Has [words] painted. Whatever goes wrong before it is on its way is said, and [back] gets the words again. */
private fun paint(app: Hub, by: PaintBy, words: String, wide: Int, tall: Int, shape: Shape, from: DraftPicture?, count: Int = 1, back: () -> Unit = {}) {
    val remote = app.remote.value
    val state = Painting.state
    app.act {
        try {
            val access = by.access
            val raw = from?.let { withContext(Dispatchers.IO) { File(it.file).readBytes() } }
            if (access != null) repeat(count) { app.album.make(access.id, access.name, by.model!!.id, by.name, words, shape, raw?.let { bytes -> Look(from.type, bytes) }) }
            else {
                val size = if (raw == null) wide to tall else BitmapFactory.Options().apply { inJustDecodeBounds = true }.let { BitmapFactory.decodeByteArray(raw, 0, raw.size, it); sized(it.outWidth, it.outHeight) }
                val data = raw?.let { "data:${from.type};base64,${Base64.encodeToString(it, Base64.NO_WRAP)}" }
                repeat(count) { remote?.makeImage(words, size.first, size.second, state?.defaults, data, state?.starts) }
                Painting.asked++
            }
        } catch (no: java.io.IOException) {
            back()
            throw no
        }
    }
}

/** Looks after what the computer paints, often while something happens and seldom otherwise. */
@Composable
private fun Watching(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val life = LocalLifecycleOwner.current
    LaunchedEffect(remote, reach) {
        val source = remote
        Painting.clear(source?.id)
        if (source == null || reach != Reach.HERE) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var done: Set<String>? = null
            while (true) {
                val before = Painting.asked
                try {
                    if (Painting.models == null) Painting.models = source.imageModels()
                    done = look(app, source, done)
                } catch (gone: CancellationException) {
                    throw gone
                } catch (_: Exception) {
                    // An older Bleep there knows nothing of this, or it was cut off. The next look may do better.
                    if (Painting.models == null) Painting.models = emptyList()
                }
                val busy = Painting.starting != null || Painting.load.going || Painting.jobs.any { it.status == "running" || it.status == "queued" }
                withTimeoutOrNull(if (busy) 1000 else 12_000) { snapshotFlow { Painting.asked }.first { it != before } }
            }
        }
    }
}

/** One look. [done] are the pictures that were finished at the last one; their change means the list changed too. */
private suspend fun look(app: Hub, source: Remote, done: Set<String>?): Set<String> {
    val state = source.imageState()
    Painting.load = if (!state.loaded || Painting.starting != null) source.imageLoad() else ImageLoad()
    Painting.state = state
    val jobs = source.imageJobs().jobs
    Painting.steps = if (jobs.any { it.status == "running" }) source.imageSteps() else ImageSteps()
    val finished = jobs.filter { it.status == "done" }.mapTo(HashSet()) { it.id }
    if (finished != done) {
        val page = source.gallery(0)
        val ids = page.images.mapTo(HashSet()) { it.id }
        val oldest = page.images.lastOrNull()?.at ?: 0.0
        // What was loaded further down stays, and what was deleted there goes.
        Painting.pictures = page.images + Painting.pictures.filter { it.id !in ids && it.at < oldest }
        if (Painting.pictures.size == page.images.size) Painting.more = page.more
    }
    // Only now, so a finished picture takes the place of its frame and never leaves a gap.
    Painting.jobs = jobs
    val starting = Painting.starting
    if (starting != null) {
        val load = Painting.load
        if (load.phase == "error") {
            Painting.starting = null
            app.stage.say(load.error ?: "${modelName(starting.name)} could not be started.")
        } else if (!load.going) {
            val models = source.imageModels().also { Painting.models = it }
            if (models.any { it.id == starting.id && it.loaded }) {
                Painting.starting = null
                app.stage.say("${modelName(starting.name)} is ready to paint")
            }
        }
    }
    return finished
}

// --- The page ----------------------------------------------------------------------------------------------

/** A picture that is done, from the computer or from this phone. */
@Immutable
private class Painted(
    val id: String, val far: Boolean, val src: String, val small: String, val words: String, val model: String, val by: String?,
    val wide: Int, val tall: Int, val at: Long, val seed: Long? = null, val seconds: Double? = null,
) {
    val ratio get() = if (wide > 0 && tall > 0) (wide.toFloat() / tall).coerceIn(0.45f, 2.4f) else 1f
}

private fun everything(far: List<MadeImage>, more: Boolean, own: List<app.bleep.data.Shot>): List<Painted> {
    val there = far.map { Painted(it.id, true, "/api/inference/images/gallery/${it.id}/file", "/api/inference/images/gallery/${it.id}/file?thumb=512", it.prompt, modelName(it.model), null, it.width, it.height, (it.at * 1000).toLong(), it.seed, it.seconds) }
    // Older ones of this phone wait until the computer's list has come down to them.
    val until = if (more) there.lastOrNull()?.at ?: 0L else 0L
    val here = own.filter { it.at >= until }.map { Painted(it.id, false, Album.MARK + it.id, Album.MARK + it.id, it.words, it.model, it.by, it.wide, it.tall, it.at) }
    return (there + here).sortedByDescending { it.at }
}

@Composable
fun ImagesPage(app: Hub) {
    Watching(app)
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val own by app.album.all.collectAsStateWithLifecycle()
    val making by app.album.making.collectAsStateWithLifecycle()
    val pictures = remember(Painting.pictures, Painting.more, own) { everything(Painting.pictures, Painting.more, own) }
    val days = remember(pictures, clock / 3_600_000) { pictures.groupBy { dayName(it.at) } }
    val going = Painting.going
    val failed = Painting.jobs.filter { it.status == "failed" && it.id !in Painting.gone && (it.finished ?: 0.0) * 1000 > System.currentTimeMillis() - 30 * 60_000 }
    val away = remote != null && reach != Reach.HERE && reach != Reach.LOOKING
    val by = painterNow(app)
    if (pictures.isEmpty() && going.isEmpty() && making.isEmpty() && failed.isEmpty()) return PaintStart(app, by, away)
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val list = rememberLazyListState()
    // The list stays with the picture that was at its top, so whatever comes in above it would come in unseen.
    val news = remember(making, going, failed) { making.map { it.id to (it.problem == null) } + going.map { it.id to true } + failed.map { it.id to false } }
    var known by remember { mutableStateOf(news) }
    LaunchedEffect(news) {
        val fresh = news - known.toSet()
        known = news
        // What was asked for just now is worth going to from anywhere, bad news only where the eyes already are.
        if (fresh.any { it.second } || (fresh.isNotEmpty() && list.firstVisibleItemIndex <= 2)) list.animateScrollToItem(0)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxWidth - 24.dp
        val aim = if (room > 560.dp) 230.dp else 190.dp
        // What is being made stands where it will be when it is done.
        val rows = remember(days, making, going, room) {
            val now = making.filter { it.problem == null }.map { Tile(it.id, it.shape.wide.toFloat() / it.shape.tall, making = it) } +
                going.map { Tile("job-${it.id}", if (it.width > 0 && it.height > 0) (it.width.toFloat() / it.height).coerceIn(0.45f, 2.4f) else 1f, job = it) }
            (if (now.isNotEmpty() && TODAY !in days) listOf(TODAY) + days.keys else days.keys).map { day ->
                val tiles = (if (day == TODAY) now else emptyList()) + days[day].orEmpty().map { Tile(it.id, it.ratio, done = it) }
                var from = 0
                day to rowsOf(tiles.map { it.ratio }, room.value, GAP.value, aim.value).map { count -> tiles.subList(from, from + count).also { from += count } }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = under + 8.dp), verticalArrangement = Arrangement.spacedBy(GAP)) {
            if (away) item("away") { AwayNote(app) }
            making.filter { it.problem != null }.forEach { one ->
                item("bad-${one.id}") { WentWrong(one.words, one.problem.orEmpty(), Modifier.animateItem(), { app.album.again(one.id) }) { app.album.drop(one.id) } }
            }
            failed.forEach { job ->
                item("bad-${job.id}") {
                    // The words are kept there, and a picture it began with is not.
                    val again: (() -> Unit)? = if (by?.far == true && job.workflow == null) ({ Painting.gone += job.id; paint(app, by, job.prompt, job.width, job.height, Shape.SQUARE, null) }) else null
                    WentWrong(job.prompt, job.error ?: "${app.worker(true)} could not make it.", Modifier.animateItem(), again) { Painting.gone += job.id }
                }
            }
            rows.forEach { (day, all) ->
                item("d-$day") { Words(day, Modifier.animateItem().padding(start = 6.dp, top = 12.dp, bottom = 6.dp).semantics { heading() }, Type.section, look.soft) }
                items(all, { it.first().id }, { "row" }) { row ->
                    // One alone would be as wide as the screen, and a tall one taller than it.
                    val tall = minOf((room - GAP * (row.size - 1)) / row.sumOf { it.ratio.toDouble() }.toFloat(), aim * 1.6f)
                    Row(Modifier.animateItem().height(tall), Arrangement.spacedBy(GAP)) {
                        row.forEach { tile -> key(tile.id) { TileBox(app, tile, Modifier.width(tall * tile.ratio).fillMaxHeight(), pictures) } }
                    }
                }
            }
            if (Painting.more) item("more") {
                LaunchedEffect(Painting.pictures.size) {
                    val page = try { remote?.gallery(Painting.pictures.size) } catch (_: java.io.IOException) { null } ?: return@LaunchedEffect
                    val known = Painting.pictures.mapTo(HashSet()) { it.id }
                    Painting.pictures += page.images.filter { it.id !in known }
                    Painting.more = page.more && page.images.isNotEmpty()
                }
                Words("Loading more", Modifier.padding(14.dp), Type.note, look.soft)
            }
        }
    }
}

private val GAP = 6.dp

/** One place in a row: a picture, or one that is on its way. */
@Immutable
private class Tile(val id: String, val ratio: Float, val done: Painted? = null, val making: Making? = null, val job: ImageJob? = null)

@Composable
private fun TileBox(app: Hub, tile: Tile, modifier: Modifier, all: List<Painted>) {
    tile.done?.let { one ->
        RemotePicture(app, one.small, one.words, modifier.clip(Box14).clickable(onClickLabel = "Open") { app.stage.open { PaintedSheet(app, it, all, all.indexOf(one).coerceAtLeast(0)) } }, longest = 512, crop = true)
    }
    tile.making?.let { one ->
        val since by produceState(System.currentTimeMillis() - one.at, one.at) { while (true) { value = System.currentTimeMillis() - one.at; delay(1000) } }
        BeingMade(one.words, lasted(since), null, null, true, modifier) { app.album.drop(one.id) }
    }
    tile.job?.let { job ->
        val runs = job.status == "running"
        val steps = Painting.steps.takeIf { runs && it.active }
        BeingMade(
            job.prompt, if (!runs) "Waits its turn" else if (steps != null && steps.steps > 0) "Step ${steps.step} of ${steps.steps}" else "Getting ready",
            steps?.fraction ?: 0f, steps?.preview, runs, modifier,
        ) { app.act { app.remote.value?.dropImageJob(job.id); Painting.asked++ } }
    }
}

/** As [dayName] calls it. */
private const val TODAY = "Today"

private val IDEAS = listOf(
    "A lighthouse in a storm, thick oil paint", "A fox asleep in autumn leaves, close up",
    "A tiny kitchen seen from above, clay figures", "A poster for a jazz night in two colors",
)

/** Nothing was painted yet: what to write, or who could paint it. */
@Composable
private fun PaintStart(app: Hub, by: PaintBy?, away: Boolean) {
    val frame = LocalFrame.current
    val under = with(LocalDensity.current) { frame.covered.toDp() }
    val at = rememberAnchor()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = under + 20.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            if (away) Box(Modifier.padding(bottom = 20.dp)) { AwayNote(app) }
            PictureScene()
            Words("Say what you want to see", Modifier.padding(top = 26.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
            Words(
                when {
                    by == null -> if (Painting.models?.isEmpty() == true) (if (app.remote.value?.way != null) "A company paints it, with your API key. The pictures are kept on this phone." else "Your computer has no image model yet. Download one in Bleep there, or use an API key.") else "Choose who paints it: a model on ${app.worker()}, or a company with an API key."
                    by.far -> "${app.worker(true)} paints it, and nobody else sees it."
                    else -> "${by.access?.name} paints it. The pictures are kept on this phone."
                },
                Modifier.padding(top = 8.dp).widthIn(max = 330.dp), Type.small, look.soft, align = TextAlign.Center,
            )
            if (by == null) {
                WideButton("Choose a model", { app.stage.open { PainterWindow(app, it, at) } }, Modifier.padding(top = 22.dp).anchor(at), Look3.MAIN)
                // Without anything on the computer the key is the quick way, and nobody should have to look for it.
                WideButton("Use an API key", { app.stage.open { AddKeySheet(app, it, pictures = true) } }, Modifier.padding(top = 8.dp))
            }
            else Column(Modifier.padding(top = 22.dp).widthIn(max = 420.dp).fillMaxWidth().clip(Box14), Arrangement.spacedBy(2.dp)) {
                IDEAS.forEach { idea -> Line(idea, value = "", onClick = { app.draft(Tabs.IMAGES) { it.copy(text = idea) }; frame.write++ }) }
            }
        }
    }
}

/** A frame in the size of the picture to come. It shows what is there so far, or noise that settles. */
@Composable
private fun BeingMade(words: String, note: String, share: Float?, preview: String?, moving: Boolean, modifier: Modifier, onDrop: () -> Unit) =
    Box(modifier.boxed(look.card, look.line).semantics { stateDescription = note }) {
        val seen by produceState<ImageBitmap?>(null, preview) {
            if (preview != null) value = withContext(Dispatchers.Default) {
                runCatching { Base64.decode(preview.substringAfter(','), Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }.getOrNull()
            } ?: value
        }
        val now = seen
        if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Noise(share ?: 0.25f, moving, Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, look.page.copy(alpha = 0.9f)))).padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 10.dp),
        ) {
            Words(words, style = Type.note, lines = 2)
            Words(note, Modifier.padding(top = 2.dp), Type.tiny, look.soft, 1)
            if (share != null && moving) Meter(animateFloatAsState(share, spring(1f, 120f), label = "share").value, Modifier.padding(top = 8.dp))
        }
        IconButton(Icons.Cross, "Stop it", onDrop, Modifier.align(Alignment.TopEnd).padding(4.dp), fill = look.card.copy(alpha = 0.8f), size = 36.dp, iconSize = 16.dp)
    }

private const val ACROSS = 9

@Composable
private fun Noise(share: Float, moving: Boolean, modifier: Modifier) {
    val colors = look
    val calm = still
    val beat = remember { mutableIntStateOf(0) }
    LaunchedEffect(moving, calm) { while (moving && !calm) { delay(160); beat.intValue++ } }
    Canvas(modifier) {
        val step = size.width / ACROSS
        val now = beat.intValue
        for (y in 0..(size.height / step).toInt()) for (x in 0 until ACROSS) {
            val n = abs(sin((y * ACROSS + x) * 12.9898) * 43758.5453 % 1.0).toFloat()
            // Block after block comes to rest while the picture gets clearer.
            val rest = (share * 1.6f - n * 0.6f).coerceIn(0f, 1f)
            val flicker = abs(sin(n * 40 + now * (0.5f + n)))
            drawRect(lerp(lerp(colors.card, colors.pressed, flicker), colors.raised, rest), Offset(x * step, y * step), Size(step + 1, step + 1))
        }
    }
}

@Composable
private fun WentWrong(words: String, why: String, modifier: Modifier, again: (() -> Unit)?, clear: () -> Unit) = Row(modifier.fillMaxWidth().boxed(look.warnWash, look.warnWash).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Words(why, style = Type.small, color = look.warn)
        Words(words, Modifier.padding(top = 2.dp), Type.note, look.soft, 1)
    }
    if (again != null) Tap("Try again") { again() }
    IconButton(Icons.Cross, "Clear it away", clear, color = look.soft, iconSize = 16.dp)
}

// --- One picture ---------------------------------------------------------------------------------------------

@Composable
private fun PaintedSheet(app: Hub, layer: Layer, all: List<Painted>, first: Int) {
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val frame = LocalFrame.current
    val by = painterNow(app)
    PictureSheet(app, layer, remember(all) { all.map { Picture(it.src, it.words) } }, first, { all[it].model.ifBlank { "Picture" } }) { i ->
        val one = all[i]
        var whole by remember(i) { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
            Row(Modifier.heightIn(max = 180.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Words(one.words, Modifier.fillMaxWidth().clickable(onClickLabel = if (whole) "Show less" else "Show all of it") { whole = !whole }, Type.small, lines = if (whole) Int.MAX_VALUE else 2)
                }
                Small(Icons.Copy, "Copy the words") { copyText(context, one.words); app.stage.say("Copied") }
            }
            Words(
                listOfNotNull(
                    one.by, "${one.wide} × ${one.tall}", one.seconds?.let { lasted((it * 1000).toLong().coerceAtLeast(1000)) }, one.seed?.let { "seed $it" },
                    stamp(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(one.at)), one.at),
                ).joinToString(" · "),
                Modifier.padding(top = 4.dp), Type.note, look.soft,
            )
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
                Act(Icons.Again, "Again", by != null, Modifier.weight(1f)) {
                    layer.close()
                    if (by != null) paint(app, by, one.words, one.wide, one.tall, nearest(one.ratio), null)
                }
                // The words with their outline, to change something in them and have it painted anew.
                Act(Icons.Pencil, "Edit words", true, Modifier.weight(1f)) {
                    app.set { it.copy(shape = nearest(one.ratio).name) }
                    app.draft(Tabs.IMAGES) { Draft(text = one.words) }
                    app.stage.closeAll()
                    frame.write++
                }
                Act(Icons.Images, "Edit picture", true, Modifier.weight(1f)) {
                    app.act {
                        val start = app.takeBytes(Seen.bytes(app, one.src))
                        app.draft(Tabs.IMAGES) { Draft(text = "", pictures = listOf(start)) }
                        layer.close()
                        app.stage.clear()
                        frame.write++
                    }
                }
                Act(Icons.Bin, "Delete", !one.far || remote?.mayAll == true, Modifier.weight(1f)) {
                    app.stage.open { ask ->
                        Question(ask, "Delete this picture?", if (one.far) "It is deleted on ${app.worker()} too." else "This phone is the only place that has it.", "Delete", {
                            layer.close()
                            if (!one.far) app.album.delete(one.id)
                            else app.act { remote?.deleteImage(one.id); Painting.pictures = Painting.pictures.filter { it.id != one.id } }
                        }, warn = true)
                    }
                }
            }
        }
    }
}

private fun nearest(ratio: Float) = Shape.entries.minBy { abs(it.wide.toFloat() / it.tall - ratio) }

// --- The box -------------------------------------------------------------------------------------------------

@Composable
fun ImageBox(app: Hub) {
    val colors = look
    val feel = touch
    val frame = LocalFrame.current
    val focusing = LocalFocusManager.current
    val key = Tabs.IMAGES
    val remote by app.remote.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val drafts by app.drafts.collectAsStateWithLifecycle()
    val written by app.written.collectAsStateWithLifecycle()
    val draft = drafts[key] ?: Draft()
    val text = remember(written[key] ?: 0) { TextFieldState(app.draft(key).text) }
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect { now -> app.draft(key, typed = true) { if (it.text == now) it else it.copy(text = now) } } }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val seen = remember { frame.write }
    LaunchedEffect(frame.write) { if (frame.write > seen) runCatching { focus.requestFocus() } }
    val by = painterNow(app)
    val shape = Shape.of(settings.shape)
    val from = draft.pictures.lastOrNull()
    val may = by?.far == false || remote == null || remote?.mayWrite == true
    val wide = focused || !draft.empty
    val grown by animateFloatAsState(if (wide) 1f else 0f, spring(0.92f, 480f), label = "grown")
    LaunchedEffect(wide) { frame.writing = wide }
    val box = rememberAnchor()
    val can = from == null || by == null || by.starts
    val style = Painting.style
    fun make() {
        val said = app.draft(key).text.trim()
        if (said.isEmpty() && (style == null || from == null) || !can) return
        val words = style?.on(said) ?: said
        if (by == null) {
            focusing.clearFocus()
            app.stage.open { PainterWindow(app, it, box) }
            return
        }
        feel.catch()
        val before = app.draft(key)
        app.draft(key) { Draft() }
        focusing.clearFocus()
        paint(app, by, words, shape.wide, shape.tall, shape, from, Painting.count) { if (app.draft(key).empty) { app.draft(key) { before }; Painting.style = style } }
        // Both are a wish for this once: with a key each picture costs something, and a style is easily forgotten.
        Painting.count = 1
        Painting.style = null
    }
    val hint = if (!may) "This phone may only look" else if (from != null) "What should change?" else "Describe a picture"
    Column {
        AnimatedVisibility(wide && may && by != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(Modifier.keepsDrag().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
                Style.entries.forEach { one ->
                    val on = one == style
                    Box(Modifier.height(36.dp).boxed(if (on) colors.blueWash else colors.card, if (on) colors.blueWash else colors.line, SmallBox).clickable(role = Role.RadioButton) { feel.tick(); Painting.style = if (on) null else one }.then(said(on)).padding(horizontal = 12.dp), Alignment.Center) {
                        Words(one.title, style = Type.note, color = if (on) colors.blue else colors.ink, lines = 1)
                    }
                }
            }
        }
        WritingBox(
            grown,
            Modifier.fillMaxWidth().anchor(box).boxed(colors.card, colors.line, MessageBox).writesInto(focus, may),
        ) {
            Column {
                Attachments(app, key, draft)
                if (!can) Words("${by.name} can't start from a picture. Choose a model that can.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), Type.note, colors.warn)
            }
            BasicTextField(
                text, Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = hint },
                enabled = may, textStyle = Type.body.copy(color = colors.ink), cursorBrush = SolidColor(colors.blue), lineLimits = TextFieldLineLimits.MultiLine(1, 7),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorator = TextFieldDecorator { inner -> Box { if (text.text.isEmpty()) Words(hint, color = colors.soft, lines = 1); inner() } },
            )
            IconButton(Icons.Plus, "Start from a picture", { app.stage.open { FromWindow(app, it, box) } }, fill = colors.raised, enabled = may, iconSize = 22.dp)
            Row(
                Modifier.height(40.dp).clip(SmallBox).clickable(role = Role.Button, onClickLabel = "Choose a model") { focusing.clearFocus(); app.stage.open { PainterWindow(app, it, box) } }.padding(horizontal = 6.dp + 7.dp * grown),
                verticalAlignment = Alignment.CenterVertically,
            ) { Words(by?.name ?: startingWords() ?: "Choose a model", Modifier.weight(1f, fill = false), Type.small, lerp(colors.soft, colors.ink, grown), 1) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(wide, enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start), exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start)) {
                    Row {
                        val at = rememberAnchor()
                        // Made out of a picture, it keeps that one's outline.
                        if (from == null && by != null) Box(
                            Modifier.anchor(at).height(40.dp).widthIn(min = 40.dp).clip(SmallBox).background(colors.raised).clickable(role = Role.Button) { app.stage.open { ShapeWindow(app, it, at) } }.padding(horizontal = 10.dp)
                                .semantics { contentDescription = "Shape: ${shape.title}" + if (Painting.count > 1) ", ${Painting.count} pictures" else "" },
                            Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Outline(shape)
                                if (Painting.count > 1) Words("× ${Painting.count}", Modifier.padding(start = 7.dp), Type.note, colors.soft, 1)
                            }
                        }
                        val ready = (draft.text.isNotBlank() || (from != null && style != null)) && may && can
                        Box(
                            Modifier.padding(start = 6.dp).size(40.dp).clip(SmallBox).background(if (ready) colors.send else colors.raised).clickable(enabled = ready, role = Role.Button, onClick = ::make).semantics { contentDescription = "Make it" },
                            Alignment.Center,
                        ) { Sign(Icons.ArrowUp, color = if (ready) Color.White else colors.faint, size = 22.dp) }
                    }
                }
            }
        }
    }
}

private fun startingWords(): String? {
    val load = Painting.load
    if (Painting.starting == null && !load.going) return null
    return "Starting" + if (load.fraction > 0.01f) " · ${(load.fraction * 100).roundToInt()} %" else ""
}

@Composable
private fun Outline(shape: Shape, color: Color = look.soft) {
    val most = 18f / maxOf(shape.wide, shape.tall)
    Box(Modifier.size((shape.wide * most).dp, (shape.tall * most).dp).boxed(Color.Transparent, color, RoundedCornerShape(3.dp)))
}

@Composable
private fun ShapeWindow(app: Hub, layer: Layer, at: Anchor) {
    val chosen = Shape.of(app.settings.collectAsStateWithLifecycle().value.shape)
    val feel = touch
    Window(layer, at.bounds, 288.dp, "Shape") {
        Shape.entries.forEach { one ->
            val on = one == chosen
            WindowRow(one.title, { app.set { it.copy(shape = one.name) }; layer.close() }, chosen = on, start = { Box(Modifier.size(20.dp), Alignment.Center) { Outline(one, if (on) look.blue else look.ink) } }, end = if (on) null else ({ Words(one.note, style = Type.small, color = look.soft) }))
        }
        WindowLine()
        Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Words("How many", Modifier.weight(1f), Type.row, lines = 1)
            (1..4).forEach { n ->
                val on = Painting.count == n
                Box(Modifier.size(34.dp, 40.dp).clip(SmallBox).background(if (on) look.blueWash else Color.Transparent).clickable(role = Role.RadioButton) { feel.tick(); Painting.count = n }.then(said(on)), Alignment.Center) {
                    Words("$n", style = Type.button, color = if (on) look.blue else look.soft)
                }
            }
        }
    }
}

/** Where a picture to begin with comes from. */
@Composable
private fun FromWindow(app: Hub, layer: Layer, box: Anchor) {
    // One at a time: a new one takes the place of the last.
    fun take(picture: DraftPicture) = app.draft(Tabs.IMAGES) { it.copy(pictures = listOf(picture)) }
    val camera = rememberCamera(app, layer, ::take)
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        layer.close()
        if (uri != null) app.act { take(app.takePicture(uri)) }
    }
    Window(layer, box.bounds.copy(right = box.bounds.left + 1f), 280.dp, "Start from a picture") {
        WindowTitle("Start from a picture")
        WindowRow("Camera", camera, Icons.Camera)
        WindowRow("Photos", { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Icons.Images)
    }
}

// --- Who paints ------------------------------------------------------------------------------------------------

@Composable
private fun PainterWindow(app: Hub, layer: Layer, box: Anchor) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val keys by app.phone.keys.all.collectAsStateWithLifecycle()
    val wanted = app.settings.collectAsStateWithLifecycle().value.painter?.takeIf { "::" in it }
    val by = painterNow(app)
    LaunchedEffect(remote) { try { remote?.imageModels()?.let { Painting.models = it } } catch (_: java.io.IOException) { } }
    // Keys from before this phone could paint know nothing of their picture models.
    LaunchedEffect(Unit) { keys.filter { it.house.paints && !it.anthropic && it.painters.isEmpty() }.forEach { try { app.phone.keys.refresh(it.id) } catch (_: java.io.IOException) { } } }
    val able = keys.filter { it.painters.isNotEmpty() }
    Window(layer, box.bounds, with(LocalDensity.current) { minOf(box.bounds.width.toDp().coerceAtLeast(300.dp), 360.dp) }, "Image model") {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            if (remote != null) {
                WindowTitle("On ${app.worker()}")
                val models = Painting.models
                when {
                    models == null -> Words("Looking", Modifier.padding(18.dp, 8.dp), Type.small, look.soft)
                    models.isEmpty() -> Words("There is no image model on it yet. Download one in Bleep there, under Images.", Modifier.padding(18.dp, 8.dp), Type.small, look.soft)
                }
                models?.sortedByDescending { it.loaded }?.forEach { model ->
                    val starts = Painting.starting?.id == model.id
                    WindowRow(modelName(model.name), {
                        when {
                            model.loaded -> { app.set { it.copy(painter = null) }; layer.close() }
                            starts -> layer.close()
                            remote?.mayAll != true -> app.stage.say("This phone may not start models. Allow it on your computer.")
                            else -> { layer.close(); app.stage.open { StartPainter(app, it, model) } }
                        }
                    }, detail = listOfNotNull(if (model.loaded) "Running" else if (starts) "Starting" else "Needs starting", model.quant).joinToString(" · "), chosen = model.loaded && by?.far == true, start = { Logo(makerOf(model.name), modelName(model.name)) },
                        end = if (model.loaded && remote?.mayAll == true) ({ Tap("Stop") { app.act { remote?.stopImages(); remote?.imageModels()?.let { Painting.models = it }; Painting.asked++ } } }) else null)
                }
            }
            able.forEach { access ->
                WindowTitle(access.name)
                val chosen = access.painters.filter { painterId(access, it) == wanted }
                val near = if (access.painters.size <= 6) access.painters else (chosen + access.painters).distinct().take(4)
                near.forEach { model -> PainterRow(app, access, model, painterId(access, model) == wanted) { layer.close() } }
                if (near.size < access.painters.size) WindowRow("All ${access.painters.size} models", { layer.close(); app.stage.open { PaintersSheet(app, it, access.id) } }, Icons.Search)
            }
            if (remote != null || able.isNotEmpty()) WindowLine()
            WindowRow(if (able.isEmpty()) "Use an API key" else "Add another key", { layer.close(); app.stage.open { AddKeySheet(app, it, pictures = true) } }, Icons.Key, if (able.isEmpty()) "Of OpenAI, Google, OpenRouter and others" else null)
        }
    }
}

@Composable
private fun PainterRow(app: Hub, access: Access, model: Known, chosen: Boolean, then: () -> Unit) {
    val name = modelName(model.name.ifBlank { model.id })
    WindowRow(name, { app.set { it.copy(painter = painterId(access, model)) }; then() }, chosen = chosen, detail = if (model.sees == true) "Can start from a picture" else null, start = { Logo(makerOf(model.id) ?: connectionMaker(access.kind.takeIf { access.house != House.OPENROUTER }), name) })
}

/** All image models behind one key. */
@Composable
fun PaintersSheet(app: Hub, layer: Layer, id: String) {
    val access = app.phone.keys.all.collectAsStateWithLifecycle().value.firstOrNull { it.id == id } ?: return LaunchedEffect(Unit) { layer.close() }
    val wanted = app.settings.collectAsStateWithLifecycle().value.painter
    val words = remember { TextFieldState() }
    val typed = words.text.toString().trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val some = access.painters.filter { model -> typed.all { it in model.name.lowercase() || it in model.id.lowercase() } }
    val many = access.painters.size > 8
    Sheet(layer, "Who should paint?", full = many) {
        if (many) SearchField(words, "Search ${access.painters.size} models", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f, fill = many), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(some, { it.id }) { PainterRow(app, access, it, painterId(access, it) == wanted) { layer.close() } }
            if (some.isEmpty()) item { Words("Nothing goes by that name.", Modifier.padding(20.dp), Type.small, look.soft) }
        }
        SheetEnd()
    }
}

@Composable
private fun StartPainter(app: Hub, layer: Layer, model: ImageModel) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val chat = remote?.me?.collectAsStateWithLifecycle()?.value?.model?.takeIf { it.id != null }
    val name = modelName(model.name)
    val stops = chat?.let { modelName(it.name ?: it.id.orEmpty()) } ?: Painting.name
    Question(
        layer, "Start $name?",
        when {
            chat != null -> "${app.worker(true)} needs the room for it, so $stops stops first, also for chats there."
            stops != null -> "$stops stops first."
            else -> "It loads on ${app.worker()}. That can take a minute."
        },
        "Start", {
            Painting.starting = model
            app.set { it.copy(painter = null) }
            app.act {
                try {
                    remote?.startImages(model.id)
                } catch (no: java.io.IOException) {
                    Painting.starting = null
                    throw no
                }
                Painting.asked++
            }
        },
    )
}
