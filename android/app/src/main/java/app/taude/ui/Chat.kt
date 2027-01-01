// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taude.Hub
import app.taude.data.Draft
import app.taude.data.Home
import app.taude.data.Message
import app.taude.data.Part
import app.taude.data.Picture
import app.taude.data.Quoted
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.Tabs
import app.taude.data.Talk
import app.taude.data.ThreadProject
import app.taude.line.NotReached
import app.taude.nav.Place
import app.taude.text.Markdown
import app.taude.text.ReadOut
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** How far the end of the list lies under the last thing that can be seen, or null when it is not in sight. */
private fun LazyListState.toEnd(): Float? {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index < info.totalItemsCount - 1) return null
    return (last.offset + last.size - (info.viewportEndOffset - info.afterContentPadding)).toFloat()
}

/** Where in [rows] the message of the person stands whose beginning went out of sight last at the top, or -1. [head] rows come before them. */
private fun LazyListState.saidBefore(rows: List<Bit>, head: Int): Int {
    val seen = layoutInfo.visibleItemsInfo
    val top = seen.firstOrNull { it.offset >= -8 }?.index ?: ((seen.lastOrNull()?.index ?: -1) + 1)
    return (minOf(top - head, rows.size) - 1 downTo 0).firstOrNull { rows[it] is Bit.Mine } ?: -1
}

@Composable
fun ChatPage(app: Hub, place: Place) {
    val thread = place.id
    val source = sourceNow(thread)
    val outgoing by app.outgoing.collectAsStateWithLifecycle()
    val mine = outgoing.filter { it.thread == thread }
    val talk = talkOf(app, thread)
    val frame = LocalFrame.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val feel = touch

    // The computer makes a new chat with its first message, so there is nothing to follow before that.
    val made = mine.none { it.turn.threadId == null && !it.sent }
    val life = LocalLifecycleOwner.current
    LaunchedEffect(source, thread, made) {
        if (made && source != null) life.repeatOnLifecycle(Lifecycle.State.STARTED) { runCatching { app.watch(source, thread) } }
    }
    LaunchedEffect(talk.head?.title) { talk.head?.title?.let { if (it.isNotBlank()) app.rename(thread, it) } }
    // What it was given and has made is known before its menu opens or a file in it is tapped.
    if (source is Remote && !place.private) LaunchedEffect(source, thread, talk.run == null) { delay(900); if (source.reach.value == Reach.HERE) Filed.look(source) }

    val maker = remember(thread) { Bits() }
    val latest by rememberUpdatedState(talk to mine)
    var bits by remember(thread) { mutableStateOf<List<Bit>?>(null) }
    LaunchedEffect(thread) {
        snapshotFlow { latest }.conflate().collect { (now, going) -> bits = withContext(Dispatchers.Default) { maker.of(now, going) } }
    }

    val list = rememberLazyListState()
    var follow by rememberSaveable(thread) { mutableStateOf(true) }
    var placed by remember(thread) { mutableStateOf(false) }
    var fresh by remember(thread) { mutableStateOf(false) }
    val shown = bits
    val aim by app.aim.collectAsStateWithLifecycle()
    var lit by remember(thread) { mutableStateOf<String?>(null) }
    LaunchedEffect(thread, shown?.isNotEmpty(), aim) {
        if (shown.isNullOrEmpty()) return@LaunchedEffect
        val at = aim?.takeIf { it.thread == thread }
        if (at != null) {
            follow = false
            // Far back in a long chat it has to be fetched first. The end is shown meanwhile.
            val meanwhile = launch { delay(600); if (!placed) { list.scrollToItem(shown.lastIndex, 1_000_000); placed = true } }
            val row = withTimeoutOrNull(10_000) {
                while (true) {
                    val rows = bits.orEmpty()
                    val found = at.rowIn(rows)
                    if (found >= 0) return@withTimeoutOrNull rows[found].key to found
                    if (latest.first.more) runCatching { source?.older(thread) }
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") null
            }
            meanwhile.cancel()
            if (row != null) {
                list.scrollToItem(row.second + if (latest.first.more) 1 else 0, -with(density) { 96.dp.roundToPx() })
                lit = row.first
            } else follow = true
            placed = true
            app.aim.value = null
            return@LaunchedEffect
        }
        if (follow) list.scrollToItem(shown.lastIndex, 1_000_000)
        placed = true
    }
    LaunchedEffect(lit) { if (lit != null) { delay(1_800); lit = null } }
    // Glides after what is written; as soon as the person moves the page, it is theirs.
    LaunchedEffect(thread, follow, placed) {
        if (!follow || !placed) return@LaunchedEffect
        while (true) {
            snapshotFlow { list.layoutInfo }.first { list.toEnd().let { it == null || it > 1f } && !list.isScrollInProgress }
            withFrameNanos { }
            val rest = list.toEnd()
            if (rest == null) list.requestScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0), 1_000_000)
            else if (rest > 1f) list.dispatchRawDelta(maxOf(1f, rest * 0.24f))
        }
    }
    LaunchedEffect(mine.lastOrNull()?.turn?.messageId) { if (mine.isNotEmpty()) follow = true }
    val back = talk.rewound
    LaunchedEffect(back) { if (back != null) follow = true }
    // Left behind, a chat that is gone is not found again with an arrow.
    val gone by rememberUpdatedState(talk.deleted)
    DisposableEffect(thread) { onDispose { if (gone && app.places.value.now.id != thread) app.forgetPlace(thread) } }
    val words = talk.messages.lastOrNull()?.let { it.id to it.parts.size }
    LaunchedEffect(words) { if (!follow && placed) fresh = true }
    val away by remember { derivedStateOf { list.toEnd().let { it == null || it > 240 } } }
    LaunchedEffect(away) { if (!away) fresh = false }
    // Whoever reads upwards is looking for something, and most often for what they said.
    var rising by remember(thread) { mutableStateOf(false) }
    val calm = still
    val before by remember(thread) { derivedStateOf { rising && !follow && placed && (latest.first.more || list.saidBefore(bits.orEmpty(), 0) >= 0) } }
    fun toBefore() {
        feel.tick()
        frame.reading = false
        scope.launch {
            // Far back in a long chat it has to be fetched first.
            val row = withTimeoutOrNull(10_000) {
                while (true) {
                    val head = if (latest.first.more) 1 else 0
                    val found = list.saidBefore(bits.orEmpty(), head)
                    if (found >= 0) return@withTimeoutOrNull found + head
                    if (!latest.first.more) return@withTimeoutOrNull 0
                    runCatching { source?.older(thread) }
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") 0
            } ?: return@launch
            // Below the button, which stays for the one before that.
            val room = -with(density) { 46.dp.roundToPx() }
            if (calm) list.scrollToItem(row, room) else list.animateScrollToItem(row, room)
        }
    }

    val touchy = remember(thread) {
        object : NestedScrollConnection {
            private var down = 0f
            val far = with(density) { 24.dp.toPx() }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y > 0.5f) follow = false
                if (consumed.y * down < 0) down = 0f
                down += consumed.y
                if (down < -far && (list.toEnd() ?: 999f) > far) frame.reading = true
                if (down > far) frame.reading = false
                if (down > far) rising = true else if (down < -far) rising = false
                if ((list.toEnd() ?: 999f) < 4f) {
                    follow = true
                    frame.reading = false
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if ((list.toEnd() ?: 999f) < 4f) {
                    follow = true
                    frame.reading = false
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    val project = talk.head?.project?.takeIf { it.code }
    val work = workOf(app, thread, project, talk.run != null || mine.isNotEmpty())
    val page = look.page
    val under = with(density) { frame.covered.toDp() }
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
        val widest = minOf(maxWidth, 720.dp)
        if (shown != null && shown.isEmpty() && back == null) ChatEmpty(app, thread, talk.deleted, talk.head == null && mine.isEmpty())
        // Not both: an empty list on top would hide the words from a screen reader.
        else LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize().blackedOutAtTheEnd().nestedScroll(touchy).dim(placed, 0f),
            list, PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = under + 4.dp),
        ) {
            if (talk.more) item("older") {
                var loading by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    // Reaching the top is asking for more.
                    snapshotFlow { list.firstVisibleItemIndex == 0 && placed && !follow }.first { it }
                    loading = true
                    runCatching { source?.older(thread) }
                    loading = false
                }
                Box(Modifier.fillMaxWidth().height(44.dp), Alignment.Center) { Words(if (loading) "Loading earlier messages" else "Earlier messages available", style = Type.note, color = look.soft) }
            }
            items(shown ?: emptyList(), key = { it.key }, contentType = { it::class }) { bit ->
                val glow by animateColorAsState(if (bit.key == lit) look.blueWash else look.blueWash.copy(alpha = 0f), tween(500), label = "found")
                val corner = corners.found
                Box(Modifier.fillMaxWidth().drawBehind {
                    if (glow.alpha > 0f) drawRoundRect(glow, Offset(-10.dp.toPx(), 0f), Size(size.width + 20.dp.toPx(), size.height), CornerRadius(corner.toPx()))
                }) { BitView(app, place, bit, talk.head?.mode, talk.head?.pins.orEmpty(), widest) }
            }
            if (back != null && mine.isEmpty()) item("rewound", "rewound") { RewoundLine(app, thread, back) }
            if (work != null && project != null && !shown.isNullOrEmpty()) item("work", "work") { WorkChip(app, thread, project, work) }
        }
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(14.dp).background(Brush.verticalGradient(listOf(page, page.copy(alpha = 0f)))))
        AnimatedVisibility(
            before, Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
            enter = fadeIn(tween(120)) + slideInVertically(tween(160)) { -it / 2 }, exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 2 },
        ) {
            Row(Modifier.height(42.dp).boxed(look.window, look.line, Pill).clickable(role = Role.Button) { toBefore() }.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Sign(Icons.ArrowUp, size = 18.dp)
                Words("Previous message", Modifier.padding(start = 9.dp), Type.label, lines = 1)
            }
        }
        AnimatedVisibility(
            away && placed && !shown.isNullOrEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = (under - 8.dp).coerceAtLeast(0.dp)),
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.8f), exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f),
        ) {
            Box {
                Box(Modifier.size(42.dp).boxed(look.window, look.line, Pill).clickable(role = Role.Button) {
                    feel.tick()
                    frame.reading = false
                    scope.launch {
                        if (list.toEnd() == null) list.scrollToItem((list.layoutInfo.totalItemsCount - 2).coerceAtLeast(0))
                        follow = true
                    }
                }.semantics { contentDescription = "Scroll to the bottom" }, Alignment.Center) { Sign(Icons.ArrowDown) }
                if (fresh) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(7.dp).clip(orRound(2.dp)).background(look.blue))
            }
        }
    }
}

@Composable
private fun ChatEmpty(app: Hub, thread: String, deleted: Boolean, loading: Boolean) {
    val reach = reachOf(thread)
    Box(Modifier.fillMaxSize().padding(bottom = 160.dp), Alignment.Center) {
        when {
            deleted -> Empty(Icons.Bin, "This chat was deleted", if (Place.isHere(thread)) "It was deleted." else "It was deleted on ${app.worker()} or on another device.") {
                val tab = app.places.value.now.tab
                WideButton(if (tab == Tabs.CODE) "New session" else "New chat", { app.go(Place(tab)) })
            }
            loading && reach == Reach.UNLINKED -> Empty(Icons.Link, "Not on this phone", "${app.worker(true)} is no longer linked to this phone. Link it again to read this chat.") { WideButton("Link again", { app.stage.open { LinkSheet(app, it) } }) }
            loading && reach == Reach.REFUSED -> Empty(Icons.WifiOff, "${app.worker(true)} rejected this phone", troubleNow().ifBlank { "Updating Taude there often helps." }) { WideButton("Try again", { app.nudge() }) }
            loading && reach != Reach.HERE && reach != Reach.LOOKING -> Empty(Icons.WifiOff, "Not downloaded yet", "Available once ${app.worker()} can be reached.") { WideButton("Try again", { app.nudge() }) }
            loading -> Words("Opening the chat", style = Type.small, color = look.soft)
        }
    }
}

@Composable
private fun BitView(app: Hub, place: Place, bit: Bit, mode: String?, pins: List<String>, wide: androidx.compose.ui.unit.Dp) = when (bit) {
    is Bit.Mine -> MineView(app, place, bit, wide)
    is Bit.Going -> GoingView(app, bit, wide)
    is Bit.Prose -> {
        val feel = touch
        androidx.compose.runtime.CompositionLocalProvider(LocalSaying provides sayingOf(bit.message)) {
            BlockView(
                bit.block,
                Modifier.fillMaxWidth().combinedClickable(interactionSource = null, indication = null, onLongClickLabel = "Actions", onLongClick = { feel.hold(); app.stage.open { MessageSheet(app, it, place, bit.message) } }) {}
                    .padding(vertical = 6.dp),
                bit.growing,
            )
        }
    }
    is Bit.Steps -> StepsLine(app, place, bit)
    is Bit.Pictures -> PictureRow(app, bit.parts)
    is Bit.Looked -> SmallPictures(app, bit.parts, 20.dp)
    is Bit.Files -> FilesMade(app, place, bit)
    is Bit.Made -> MadeCard(app, place, bit)
    is Bit.Choice -> ChoiceView(app, place, bit)
    is Bit.Plan -> PlanCard(bit)
    is Bit.Now -> NowLine(bit, reachOf(place.id))
    is Bit.Edge -> EdgeLine()
    is Bit.End -> EndLine(app, place, bit, mode, bit.question in pins)
    is Bit.Wrong -> WrongCard(app, place, bit)
    is Bit.Open -> OpenLine(app, place, bit)
}

// --- What the person wrote ---------------------------------------------------------------------------

@Composable
private fun Bubble(app: Hub, text: String, quotes: List<Quoted>, wide: androidx.compose.ui.unit.Dp, pictures: @Composable () -> Unit, onHold: () -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }
    val feel = touch
    Column(Modifier.widthIn(max = (wide - 40.dp) * 0.82f), Arrangement.spacedBy(6.dp), Alignment.End) {
        pictures()
        if (text.isNotBlank() || quotes.isNotEmpty()) Column(
            Modifier.clip(corners.bubble).background(look.bubble).combinedClickable(onLongClick = { feel.hold(); onHold() }, onClick = { if (long) all = !all })
                .animateContentSize(spring(0.95f, 600f)).padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            quotes.forEach { quote ->
                Row(Modifier.padding(bottom = 8.dp)) {
                    Sign(Icons.Quote, Modifier.padding(top = 2.dp), look.blue, 15.dp)
                    Column(Modifier.padding(start = 8.dp)) {
                        Words(remember(quote.text) { Markdown.plain(quote.text) }, style = Type.note, color = look.soft, lines = 3)
                        if (quote.note.isNotBlank()) Words(quote.note, style = Type.small)
                    }
                }
            }
            val answers = remember(text) { Answers.read(text) }
            if (answers != null) AnswerRows(answers)
            else if (text.isNotBlank()) BasicText(
                text, style = Type.body.copy(color = look.ink), maxLines = if (all) Int.MAX_VALUE else 9,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) long = true },
            )
            if (long) Words(if (all) "Show less" else "Show more", Modifier.padding(top = 4.dp), Type.note, look.blue)
        }
    }
}

fun quotesOf(message: Message): List<Quoted> = message.quotes.mapNotNull {
    val quote = it as? JsonObject ?: return@mapNotNull null
    fun word(vararg names: String) = names.firstNotNullOfOrNull { name -> (quote[name] as? JsonPrimitive)?.contentOrNull }.orEmpty()
    Quoted(word("text", "quote"), word("note", "comment")).takeIf { q -> q.text.isNotBlank() }
}

@Composable
private fun MineView(app: Hub, place: Place, bit: Bit.Mine, wide: androidx.compose.ui.unit.Dp) = Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalAlignment = Alignment.End) {
    val context = LocalContext.current
    val message = bit.message
    val pictures = message.parts.filter { it.t == Part.IMAGE }.map { Picture(it.src, it.title) }
    val files = message.parts.filter { it.t == Part.FILE }
    val may = sourceNow(place)?.mayWrite == true
    Bubble(app, message.text, quotesOf(message), wide, {
        if (pictures.isNotEmpty()) PictureRow(app, pictures, end = true)
        files.forEach { FileChip(app, place.id, it) }
    }) { app.stage.open { MessageSheet(app, it, place, message.id) } }
    if (message.auto == "checks") Words("Sent automatically because the checks failed", Modifier.padding(top = 6.dp), Type.note, look.faint, 1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        // It was said in a call and not written.
        if (message.spoken) Sign(Icons.Talk, Modifier.padding(end = 6.dp).semantics { contentDescription = "Dictated" }, look.faint, 17.dp)
        When(message.at, Modifier.padding(end = 2.dp))
        // The last drawn sign ends where the bubble does, not its larger touch area.
        Row(Modifier.offset(x = 8.dp)) {
            if (place.tab == Tabs.CODE) {
                if (may) Small(Icons.Fork, "New chat from here") { fork(app, place, message.id) }
                if (may) Small(Icons.Rewind, "Rewind to here") { rewind(app, place, message, bit.parent) }
            } else if (may) Small(Icons.Pencil, "Edit and resend") { app.stage.open { EditSheet(app, it, place, bit) } }
            Small(Icons.Copy, "Copy") { copyText(context, message.text); app.stage.say("Copied") }
        }
    }
}

@Composable
private fun FileChip(app: Hub, thread: String, part: Part) {
    val name = part.name.ifBlank { part.title.ifBlank { "File" } }
    val file = Filed.of(thread).firstOrNull { it.fileName == name || it.name == name }
    Row(
        Modifier.boxed(look.card, look.line, SmallBox).clickable(file != null, "Open", Role.Button) { app.stage.open { FileView(app, it, remember { wanted(file!!) }) } }.padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Sign(Icons.File, color = look.soft, size = 18.dp)
        Words(name, Modifier.padding(start = 9.dp), Type.small, lines = 1)
    }
}

@Composable
private fun GoingView(app: Hub, bit: Bit.Going, wide: androidx.compose.ui.unit.Dp) = Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalAlignment = Alignment.End) {
    val out = bit.out
    Column(Modifier.dim(out.problem != null, 0.75f)) {
        Bubble(app, out.draft.text.trim(), out.draft.quotes, wide, {
            if (out.draft.pictures.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                out.draft.pictures.take(4).forEach { picture ->
                    loaded(picture.file)?.let { androidx.compose.foundation.Image(it, null, Modifier.size(96.dp).clip(PictureCorner), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                }
            }
        }) {}
    }
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            out.problem != null -> {
                Words(out.problem, Modifier.weight(1f, fill = false).padding(end = 8.dp), Type.note, look.warn)
                Tap("Cancel") { app.takeBack(out.turn.messageId) }
                Tap("Try again") { app.sendAgain(out.turn.messageId) }
            }
            out.waiting -> {
                Words("Sends when ${app.worker()} is back online", Modifier.weight(1f, fill = false).padding(end = 8.dp), Type.note, look.soft)
                Tap("Cancel") { app.takeBack(out.turn.messageId) }
            }
            // A private chat has nowhere on the computer to wait, so it waits here.
            Place.isPrivate(out.thread) && talkOf(app, out.thread).run != null -> Words("Sends after the current response", style = Type.note, color = look.soft)
            else -> Words("Sending", style = Type.note, color = look.soft)
        }
    }
}

@Composable
fun Tap(text: String, color: androidx.compose.ui.graphics.Color = look.blue, onClick: () -> Unit) =
    Box(Modifier.clip(Pill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp + corners.ends, vertical = 10.dp)) { Words(text, style = Type.button.copy(fontSize = Type.small.fontSize), color = color, lines = 1) }

@Composable
fun Small(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, color: androidx.compose.ui.graphics.Color = look.soft, onClick: () -> Unit) =
    IconButton(icon, name, onClick, color = color, size = 40.dp, wide = 34.dp, iconSize = 17.dp)

@Composable
private fun When(at: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val time = remember(at) { android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at)) }
    Words(stamp(time, at), modifier, Type.note.copy(fontFeatureSettings = "tnum"), look.faint, 1)
}

private fun fork(app: Hub, place: Place, message: String) = app.act {
    val made = app.sourceOf(place.id)?.fork(place.id, message) ?: return@act
    app.go(Place(place.tab, Place.CHAT, made.threadId, made.title))
}

/** Sends a message again in other words; what came after it stays in the older version on the computer. */
@Composable
private fun EditSheet(app: Hub, layer: Layer, place: Place, bit: Bit.Mine) {
    val id = bit.message.id
    val text = remember { TextFieldState(app.halfChanged[id] ?: bit.message.text) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(Unit) { snapshotFlow { text.text.toString() }.collect { if (it == bit.message.text) app.halfChanged -= id else app.halfChanged[id] = it } }
    Sheet(layer, "Edit and resend") {
        Field(text, "Your message", Modifier.weight(1f, fill = false).focusRequester(focus).fillMaxWidth().padding(horizontal = 16.dp), Type.body, single = false, minLines = 3, maxLines = 12)
        val along = bit.message.quotes.isNotEmpty() || bit.message.parts.any { it.t == Part.IMAGE || it.t == Part.FILE }
        Words((if (along) "Attachments are included. " else "") + if (Place.isHere(place.id)) "The chat continues from here and later messages are removed." else "The chat continues from here. The previous version is kept on your computer.", Modifier.padding(16.dp, 10.dp), Type.note, look.soft)
        WideButton("Send", {
            layer.close()
            app.halfChanged -= id
            val rest = app.draft(place.id)
            app.draft(place.id) { Draft(text.text.toString()) }
            app.send(place) { it.copy(parentId = bit.parent, replaces = id, wait = false) }
            if (!rest.empty) app.draft(place.id) { rest }
        }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), Look3.MAIN, text.text.isNotBlank())
        SheetEnd()
    }
}

// --- The answer --------------------------------------------------------------------------------------

/** What happens now: the mascot, words, and how long it has been going. The only thing that moves. */
@Composable
fun NowLine(bit: Bit.Now, reach: Reach) {
    when (reach) {
        Reach.AWAY, Reach.REFUSED -> return Waiting()
        Reach.UNLINKED -> return
        else -> {}
    }
    val step = bit.step
    val doing = bit.message.doing
    val began = remember(bit.message.id) { maxOf(bit.message.at.takeIf { it > 0 } ?: System.currentTimeMillis(), 0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    // The first of the words while there is nothing more exact to say.
    val turn = remember { BUSY.indices.random() - System.currentTimeMillis() / BUSY_FOR }
    val pose = when {
        step?.t == Part.TOOL || bit.writing -> "work"
        else -> "think"
    }
    val words = when {
        step?.t == Part.TOOL -> stepTitle(step)
        step?.t == Part.THINK -> "Thinking"
        bit.writing -> "Writing"
        doing?.what == "sum" -> "Summarizing older messages"
        doing?.what == "read" || doing?.what == "look" -> when {
            bit.message.parts.lastOrNull()?.name == "web_search" -> "Reading the results"
            doing.what == "look" -> "Reading the image"
            else -> "Reading the chat"
        }
        doing?.what == "start" -> "Loading the model"
        doing?.what == "turn" -> "Waiting for another chat to finish"
        else -> BUSY[(turn + now / BUSY_FOR).mod(BUSY.size)]
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Mascot(pose, 28.dp, Modifier.padding(end = 10.dp), perSecond = 12, restAfterMs = 60_000)
        AnimatedContent(words, Modifier.weight(1f, fill = false), transitionSpec = { (fadeIn(tween(140, 80)) togetherWith fadeOut(tween(80))).using(SizeTransform(clip = false)) }, label = "now") {
            Words(it, Modifier.glint(), Type.small, look.soft, 1)
        }
        val seconds = now - began
        val share = doing?.share?.takeIf { step == null && !bit.writing }
        if (share != null) Words(" · $share %", style = Type.small.copy(fontFeatureSettings = "tnum"), color = look.soft, lines = 1)
        if (seconds > 2000) Words(" · ${lasted(seconds)}", style = Type.small.copy(fontFeatureSettings = "tnum"), color = look.faint, lines = 1)
    }
}

private val BUSY = listOf(
    "Thinking", "Analyzing", "Reasoning", "Considering", "Evaluating", "Working through it",
    "Connecting the dots", "Synthesizing", "Deliberating", "Refining", "Structuring", "Reviewing",
)
private const val BUSY_FOR = 5000L

/** A light passes over the words now and then: this is what runs. In steps and with rests, so an hour of work costs little. */
@Composable
private fun Modifier.glint(): Modifier {
    if (still) return this
    val at = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            for (step in 0..GLINT_STEPS) {
                at.floatValue = step / GLINT_STEPS.toFloat()
                delay(33)
            }
            delay(1200)
        }
    }
    val light = look.ink
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (at.floatValue < 1f) {
            val reach = 44.dp.toPx()
            val x = at.floatValue * (size.width + 2 * reach) - reach
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, light, Color.Transparent), x - reach, x + reach), blendMode = BlendMode.SrcAtop)
        }
    }
}
private const val GLINT_STEPS = 36

@Composable
private fun EndLine(app: Hub, place: Place, bit: Bit.End, mode: String?, pinned: Boolean) {
    val context = LocalContext.current
    val message = bit.message
    val may = sourceNow(place)?.mayWrite == true
    Column(Modifier.fillMaxWidth()) {
        if (bit.sources.isNotEmpty()) Row(Modifier.padding(vertical = 4.dp)) {
            Chip(Icons.Globe, if (bit.sources.size == 1) "1 source" else "${bit.sources.size} sources", { app.stage.open { SourcesSheet(it, bit.sources) } })
        }
        if (message.info?.incomplete != null) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(incomplete(message.info.incomplete), Modifier.weight(1f, fill = false), Type.note, look.soft)
            if (bit.last && may) Tap("Continue") { say(app, place, "Continue where you stopped.") }
        }
        if (bit.last && mode == "plan" && place.tab == Tabs.CODE && may) Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
            WideButton("Approve plan", {
                app.act {
                    app.sourceOf(place.id)?.change(place.id, kotlinx.serialization.json.buildJsonObject { put("mode", "auto") })
                    say(app, place, "Go ahead with this plan.")
                }
            }, kind = Look3.MAIN, height = 44.dp)
            WideButton("Revise", { app.draft(place.id) { it.copy(text = "Change the plan: ") } }, height = 44.dp)
        }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            // The drawn signs line up with the text, not their larger touch areas.
            Row(Modifier.offset(x = (-8).dp)) {
                Small(Icons.Copy, "Copy") { copyText(context, message.text); app.stage.say("Copied") }
                if (may && place.tab == Tabs.CODE) Small(Icons.Fork, "New chat from here") { fork(app, place, message.id) }
                if (may && bit.question != null && !place.private) {
                    Small(if (pinned) Icons.Pinned else Icons.Pin, if (pinned) "Unpin response" else "Pin response", if (pinned) look.blue else look.soft) { app.act { app.sourceOf(place.id)?.pin(place.id, bit.question, !pinned) } }
                }
                val speaking = Speaker.now == message.id
                val paused = speaking && Speaker.reading?.view?.collectAsStateWithLifecycle()?.value?.phase == ReadOut.Phase.PAUSED
                Small(if (paused) Icons.Play else if (speaking) Icons.Pause else Icons.Speaker, if (paused) "Resume reading" else if (speaking) "Pause reading" else "Read aloud", if (speaking) look.ink else look.soft) { Speaker.toggle(app, context, message.id, message.said) }
                if (may && bit.question != null) Small(Icons.Again, "Try again") { again(app, place, bit.question) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                message.info?.tps?.takeIf { it > 0 }?.let {
                    Words(if (it >= 100) "${it.toInt()} tok/s" else "%.1f tok/s".format(Locale.US, it), Modifier.padding(end = 8.dp), Type.note.copy(fontFeatureSettings = "tnum"), look.faint, 1)
                }
                When(message.at + (message.info?.ms?.toLong() ?: 0))
            }
        }
    }
}

fun incomplete(why: String) = when (why) {
    "length", "max_tokens" -> "Response stopped at the length limit."
    "stopped", "cancelled", "user" -> "Response stopped."
    "interrupted" -> "Response interrupted."
    else -> "The response is incomplete."
}

fun again(app: Hub, place: Place, question: String) = app.act {
    val pick = app.picks.value[place.id]
    Speaker.stop()
    val before = app.sourceOf(place.id)?.talk(place.id)?.value?.messages.orEmpty().map { it.id }.toSet()
    app.sourceOf(place.id)?.retry(place.id, question, Hub.freshId(), pick, null)
    app.readAloud(place.id, question, before)
    // The chat goes on from this answer now, so there is nothing left to go back to.
    app.rewound.update { it - place.id }
}

/** Sends [words] without touching what stands in the box. */
fun say(app: Hub, place: Place, words: String) = app.sendDraft(place.id, Draft(words))

/** From here on the model still sees the chat; everything above is only for reading. */
@Composable
private fun EdgeLine() = Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Box(Modifier.weight(1f).height(1.dp).background(look.line))
    Words("Messages above are outside the context window", style = Type.note, color = look.soft)
    Box(Modifier.weight(1f).height(1.dp).background(look.line))
}

/** While the computer can't be reached nobody here knows how far it is. It goes on without the phone. */
@Composable
private fun Waiting() = Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
    Mascot("sleep", 28.dp, Modifier.padding(end = 10.dp), perSecond = 12, restAfterMs = 60_000)
    Words("No connection. The response resumes when you're back online.", style = Type.small, color = look.soft)
}

/** Comes a moment late: between a message and its answer the chat looks like this too. */
@Composable
private fun OpenLine(app: Hub, place: Place, bit: Bit.Open) {
    val source = sourceNow(place)
    val reach = reachOf(place.id)
    var late by remember { mutableStateOf(false) }
    // Right after a lost line comes back, the chat may still be a moment behind.
    LaunchedEffect(reach) { late = false; delay(1_500); late = true }
    if (reach == Reach.UNLINKED) return
    if (reach != Reach.HERE) return Waiting()
    AnimatedVisibility(late && source?.mayWrite == true, enter = fadeIn(tween(200)), exit = fadeOut(tween(100))) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Words("No response yet", Modifier.weight(1f, fill = false), Type.small, look.soft)
            Tap("Generate response") { again(app, place, bit.question) }
        }
    }
}

@Composable
private fun WrongCard(app: Hub, place: Place, bit: Bit.Wrong) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).boxed(look.warnWash, look.warnWash).padding(14.dp)) {
    val may = sourceNow(place)?.mayWrite == true
    Row(verticalAlignment = Alignment.CenterVertically) {
        Sign(Icons.Alert, color = look.warn, size = 18.dp)
        Words("Response failed", Modifier.padding(start = 10.dp), Type.label, look.warn)
    }
    Words(bit.text, Modifier.padding(top = 6.dp), Type.small, lines = 8)
    if (bit.question != null && may) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        // What it already wrote or did stays in the chat, so it can pick up from there.
        if (bit.last && bit.message.parts.any { it.t == Part.TEXT && it.x.isNotBlank() || it.t == Part.TOOL }) WideButton("Continue", { say(app, place, "Continue where you stopped.") }, kind = Look3.MAIN, height = 44.dp)
        WideButton("Try again", { again(app, place, bit.question) }, height = 44.dp)
    }
}

/** What the model set out to do in its own words, then the steps as they get done. */
@Composable
private fun PlanCard(bit: Bit.Plan) {
    val done = bit.items.count { it.state == "completed" }
    val finished = done == bit.items.size
    // What was left undone is worth seeing; a list that is done has nothing more to say.
    var open by rememberSaveable(bit.running, finished) { mutableStateOf(bit.running || !finished) }
    val far = "$done of ${bit.items.size} done"
    if (finished && !open) return Row(
        Modifier.clip(SmallBox).clickable(onClickLabel = "Show steps") { open = true }.heightIn(min = 44.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        StepSign("completed", false, look.page)
        Words(far, Modifier.padding(start = 10.dp, end = 4.dp), Type.small, look.soft, 1)
        Sign(Icons.ChevronRight, color = look.faint, size = 16.dp)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).boxed(look.card, look.line).animateContentSize(spring(0.95f, 600f))) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide steps" else "Show steps") { open = !open }.heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        ) {
            Words(bit.goal ?: "To-dos", Modifier.weight(1f).padding(end = 12.dp), Type.small, if (bit.goal == null) look.soft else look.ink, if (open) 6 else 1)
            Words(far, style = Type.note.copy(fontFeatureSettings = "tnum"), color = look.soft, lines = 1)
            Sign(if (open) Icons.ChevronDown else Icons.ChevronRight, Modifier.padding(start = 4.dp, top = 1.dp), look.faint, 16.dp)
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
            bit.items.forEach { item ->
                Row {
                    StepSign(item.state, bit.running, look.card, Modifier.padding(top = 1.dp))
                    Words(item.text, Modifier.padding(start = 12.dp), Type.small, if (item.state == "in_progress") look.ink else look.soft)
                }
            }
        }
    }
}

/** A box to tick: dashed while it waits, a light running round it at work, quiet and filled once it is done. */
@Composable
private fun StepSign(state: String, running: Boolean, ground: Color, modifier: Modifier = Modifier) {
    val (soft, blue) = look.soft to look.blue
    val most = corners.orFull(4.5.dp)
    val goes = state == "in_progress" && running && !still
    val step by produceState(0, goes) {
        while (goes) {
            delay(60)
            value = (value + 1) % 24
        }
    }
    val full by animateFloatAsState(if (state == "completed") 1f else 0f, spring(0.55f, 700f), label = "done")
    Canvas(modifier.size(18.dp).semantics { contentDescription = when (state) { "completed" -> "Done"; "in_progress" -> "In progress"; else -> "Not started" } }) {
        val line = 1.6.dp.toPx()
        val edge = size.width - 2 * line
        val corner = CornerRadius(minOf(most.toPx(), edge / 2))
        val around = 4 * (edge - 2 * corner.x) + 2 * Math.PI.toFloat() * corner.x
        fun box(color: Color, dash: PathEffect? = null) = drawRoundRect(color, Offset(line, line), Size(edge, edge), corner, Stroke(line, cap = StrokeCap.Round, pathEffect = dash))
        when (state) {
            "completed" -> {
                scale(0.6f + 0.4f * full) { drawRoundRect(soft, Offset(line / 2, line / 2), Size(edge + line, edge + line), corner) }
                val tick = Path().apply { moveTo(size.width * 0.3f, size.height * 0.52f); lineTo(size.width * 0.44f, size.height * 0.66f); lineTo(size.width * 0.71f, size.height * 0.36f) }
                drawPath(tick, ground, full.coerceIn(0f, 1f), Stroke(line * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            "in_progress" -> if (running) {
                box(blue.copy(alpha = 0.28f))
                box(blue, PathEffect.dashPathEffect(floatArrayOf(around * 0.28f, around * 0.72f), -around * step / 24))
            } else {
                box(soft)
                for (x in listOf(0.4f, 0.6f)) drawLine(soft, Offset(size.width * x, size.height * 0.37f), Offset(size.width * x, size.height * 0.63f), line, StrokeCap.Round)
            }
            else -> box(soft.copy(alpha = 0.75f), PathEffect.dashPathEffect(floatArrayOf(around * 0.05f, around * 0.075f)))
        }
    }
}

// --- Doing things with a message -----------------------------------------------------------------------

@Composable
private fun MessageSheet(app: Hub, layer: Layer, place: Place, id: String) {
    val context = LocalContext.current
    val may = sourceNow(place)?.mayWrite == true
    val talk = talkOf(app, place.id)
    val message = talk.messages.firstOrNull { it.id == id } ?: return
    var selecting by remember { mutableStateOf(false) }
    layer.onBack = { if (selecting) { selecting = false; true } else false }
    val text = remember(message.text) { TextFieldState(message.text, androidx.compose.ui.text.TextRange.Zero) }
    if (selecting) Sheet(layer, "Select text", full = true, onBack = { selecting = false }) {
        val chosen by remember { derivedStateOf { text.text.substring(text.selection.min, text.selection.max) } }
        BasicTextField(
            text, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), readOnly = true, textStyle = Type.body.copy(color = look.ink),
            cursorBrush = SolidColor(look.blue), lineLimits = TextFieldLineLimits.MultiLine(),
        )
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
            WideButton("Copy", { copyText(context, chosen); layer.close(); app.stage.say("Copied") }, Modifier.weight(1f), enabled = chosen.isNotEmpty())
            WideButton("Ask about this", { quote(app, layer, place, chosen) }, Modifier.weight(1f), Look3.MAIN, chosen.isNotBlank() && may)
        }
        SheetEnd()
    } else Sheet(layer, if (message.mine) "Your message" else "Response") {
        Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
            Line("Copy", icon = Icons.Copy, onClick = { copyText(context, message.text); layer.close(); app.stage.say("Copied") }, value = "")
            Line("Select text", icon = Icons.Select, onClick = { selecting = true })
            if (may) Line("Ask about this", icon = Icons.Quote, onClick = { quote(app, layer, place, message.text) }, value = "")
            Line("Share", icon = Icons.Share, onClick = { layer.close(); shareText(context, message.text) }, value = "")
            Line("Read aloud", icon = Icons.Speaker, onClick = { layer.close(); Speaker.toggle(app, context, message.id, message.said) }, value = "")
            if (may && !place.private) Line("New chat from here", icon = Icons.Fork, value = "", onClick = { layer.close(); fork(app, place, message.id) })
        }
        SheetEnd()
    }
}

private fun quote(app: Hub, layer: Layer, place: Place, words: String) {
    layer.close()
    val at = app.draft(place.id).quotes.size
    val quote = Quoted(words.trim().take(2000))
    app.draft(place.id) { it.copy(quotes = it.quotes + quote) }
    app.stage.open { QuoteNote(app, it, place.id, at, quote) }
}

private fun shortened(text: String, most: Int): String =
    text.replace(Regex("\\s+"), " ").trim().let { if (it.length > most) it.take(most).substringBeforeLast(' ') + "…" else it }

/** The answers somebody pinned in this chat. A tap goes to it. */
@Composable
fun PinsSheet(app: Hub, layer: Layer, place: Place) {
    val talk = talkOf(app, place.id)
    val pins = talk.head?.pins.orEmpty()
    LaunchedEffect(pins.isEmpty()) { if (pins.isEmpty()) layer.close() }
    Sheet(layer, "Pinned responses") {
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp).clip(Box14), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(pins, { it }) { id ->
                val at = talk.messages.indexOfFirst { it.id == id }
                val asked = talk.messages.getOrNull(at)
                // One from far back is not on this phone yet; the chat fetches it on the way there.
                val said = remember(at, talk.messages.size) { talk.messages.drop(at + 1).takeIf { at >= 0 }?.firstOrNull { !it.mine }?.parts?.lastOrNull { it.t == Part.TEXT && it.x.isNotBlank() }?.let { shortened(Markdown.plain(it.x), 90) } }
                Line(
                    asked?.text?.trim()?.ifEmpty { null } ?: "Earlier in this chat", Modifier.animateItem(), detail = said, icon = Icons.Pinned, value = "",
                    onClick = { layer.close(); app.aim.value = Aim(place.id, id, emptyList()) },
                    end = { IconButton(Icons.Unpin, "Unpin", { app.act { app.sourceOf(place.id)?.pin(place.id, id, false) } }, color = look.soft) },
                )
            }
        }
        SheetEnd()
    }
}

@Composable
private fun SourcesSheet(layer: Layer, sources: List<Part>) {
    val context = LocalContext.current
    Sheet(layer, "Sources") {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(sources) { source ->
                Line(source.title.ifBlank { source.url }, detail = runCatching { android.net.Uri.parse(source.url).host }.getOrNull(), icon = Icons.Globe, onClick = { openLink(context, source.url) }, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        SheetEnd()
    }
}

// --- The header of a chat ------------------------------------------------------------------------------

@Composable
fun ChatTitle(app: Hub, place: Place, home: Home, trouble: String?) {
    val at = rememberAnchor()
    if (place.private) return TwoLines("Private chat", trouble ?: "Not saved", onClick = { app.stage.open { ChatMenu(app, it, place, at) } }, modifier = Modifier.anchor(at))
    val head = talkOf(app, place.id).head
    val row = rowOf(home, place.id)
    val title = head?.title ?: row?.title ?: place.title
    // The list hears of a new branch also between two answers.
    val project = home.projects.firstOrNull { it.id == (head?.project?.id ?: row?.project) }?.let { ThreadProject(it.id, it.name, it.code, branch = it.branch) } ?: head?.project
    val detail = trouble ?: project?.let { listOfNotNull(it.name, it.branch?.takeIf(String::isNotBlank)).joinToString(" · ") }
    TwoLines(title.ifBlank { "New chat" }, detail, onClick = { app.stage.open { ChatMenu(app, it, place, at) } }, modifier = Modifier.anchor(at))
}

@Composable
fun ChatActions(app: Hub, place: Place, home: Home) {
    val at = rememberAnchor()
    if (place.private) {
        IconButton(Icons.More, "More", { app.stage.open { ChatMenu(app, it, place, at) } }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
        return IconButton(Icons.Cross, "End the private chat", { endAsking(app, place.id) }, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
    }
    val talk = talkOf(app, place.id)
    val full = fullnessOf(app, place, talk)
    if (full != null) {
        val (used, size) = full
        val share = (used / size.toFloat()).coerceIn(0f, 1f)
        val color = if (share >= 0.9f) look.warn else look.blueFill
        val rest = look.pressed
        Box(Modifier.size(KEY).clip(joined(first = false, last = false)).background(look.knob).clickable(role = Role.Button) { app.stage.open { ContextSheet(it, used, size, Place.isHere(place.id)) } }.semantics { contentDescription = "Context ${(share * 100).toInt()} percent full" }, Alignment.Center) {
            Canvas(Modifier.size(30.dp)) {
                val wide = Stroke(3.dp.toPx(), cap = StrokeCap.Butt)
                val inset = 1.5.dp.toPx()
                val area = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
                drawArc(rest, 0f, 360f, false, Offset(inset, inset), area, style = wide)
                drawArc(color, -90f, 360f * share, false, Offset(inset, inset), area, style = wide)
            }
            Words("${(share * 100).roundToInt()}", style = Type.tiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), lines = 1)
        }
    }
    IconButton(Icons.More, "More", { app.stage.open { ChatMenu(app, it, place, at) } }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
}

/** How many tokens the chat takes, and how many the model holds. Null when either is unknown. */
@Composable
fun fullnessOf(app: Hub, place: Place, talk: Talk): Pair<Long, Long>? {
    val source = sourceNow(place)
    val choice = choiceFor(app, place, talk)
    val used = talk.messages.lastOrNull { it.info?.used != null }?.info?.used ?: return null
    val models = source?.models?.collectAsStateWithLifecycle()?.value
    val size = models?.models?.firstOrNull { it.id == choice.id }?.context ?: models?.now?.context ?: return null
    return if (size > 0) used to size else null
}

@Composable
private fun EndQuestion(app: Hub, layer: Layer, id: String) =
    Question(layer, "End this private chat?", "The chat is deleted permanently${if (Place.isHere(id)) "" else " from this phone and ${app.worker()}"}. To keep it, save it as a regular chat first.", "End chat", { Blackout.then { app.endPrivate(id) } }, warn = true)

private fun endAsking(app: Hub, id: String) = app.stage.open { EndQuestion(app, it, id) }

@Composable
fun ContextSheet(layer: Layer, used: Long, size: Long, here: Boolean) = Sheet(layer, "Context") {
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(Modifier.padding(bottom = 10.dp)) {
            Words("${thousands(used)} of ${thousands(size)}", Modifier.weight(1f), Type.head)
            Words("${used * 100 / size} %", style = Type.head, color = look.soft)
        }
        Meter(used / size.toFloat(), color = if (used * 10 >= size * 9) look.warn else look.blueFill)
        Words("The context window is how much of the chat the model can process at once, measured in tokens. " + if (here) "When it's full, the oldest messages are no longer sent to the model. They stay in the chat." else "When it's full, the oldest messages are summarized automatically.", Modifier.padding(top = 14.dp), Type.small, look.soft)
    }
    SheetEnd()
}

fun thousands(n: Long): String = if (n >= 1000) "%.1fk".format(Locale.US, n / 1000.0).replace(".0k", "k") else "$n"

@Composable
fun PictureRow(app: Hub, pictures: List<Picture>, end: Boolean = false) = Row(
    Modifier.padding(vertical = 6.dp).then(if (pictures.size > 1) Modifier.keepsDrag().horizontalScroll(rememberScrollState()) else Modifier), Arrangement.spacedBy(6.dp),
) {
    pictures.forEach { picture -> RemotePicture(app, picture.src, picture.title, Modifier.heightIn(max = if (pictures.size == 1) 320.dp else 160.dp).clip(Box14).clickable { app.stage.open { PictureSheet(app, it, pictures, pictures.indexOf(picture)) } }) }
}

/** Squares side by side that run out of both edges of the page, [edge] away on each side. */
@Composable
fun SmallPictures(app: Hub, pictures: List<Picture>, edge: androidx.compose.ui.unit.Dp) = LazyRow(
    Modifier.padding(vertical = 6.dp).toTheEdges(edge).keepsDrag(), contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    itemsIndexed(pictures) { i, picture ->
        RemotePicture(app, picture.small, picture.title, Modifier.size(96.dp).boxed(look.card, look.line, PictureCorner).clickable(role = Role.Button) { app.stage.open { PictureSheet(app, it, pictures, i) } }, longest = 480, crop = true)
    }
}
