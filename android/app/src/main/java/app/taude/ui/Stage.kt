// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** Something that lies over the page: a window, a sheet or a question. Back closes the top one. */
@Stable
class Layer(val content: @Composable (Layer) -> Unit) {
    var open by mutableStateOf(true)
        private set

    /** Lets a sheet with pages go back one page first. True when it did. */
    var onBack: (() -> Boolean)? = null

    fun close() {
        open = false
    }
}

@Stable
class Notice(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** Everything that can lie over the pages. One for the whole app. */
@Stable
class Stage {
    val layers = mutableStateListOf<Layer>()
    var notice by mutableStateOf<Notice?>(null)
        private set

    val covered get() = layers.any { it.open }

    fun open(content: @Composable (Layer) -> Unit) = Layer(content).also { layers += it }

    fun back(): Boolean {
        val top = layers.lastOrNull { it.open } ?: return false
        if (top.onBack?.invoke() != true) top.close()
        return true
    }

    fun closeAll() = layers.forEach { it.close() }

    /** Waits until everything over the page has gone. Before that no field on the page gets the keyboard. */
    suspend fun clear() { snapshotFlow { layers.isEmpty() }.first { it } }
    internal fun remove(layer: Layer) = layers.remove(layer)

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        notice = Notice(text, action, onAction)
    }

    fun hush(which: Notice? = notice) {
        if (notice === which) notice = null
    }
}

private val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
val stage: Stage @Composable get() = LocalStage.current

@Composable
fun Staged(on: Stage, content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalStage provides on) {
    Box(Modifier.fillMaxSize()) {
        // A real keyboard stays with what lies on top and never reaches the page under it.
        Box(Modifier.fillMaxSize().focusProperties { onEnter = { if (on.covered) cancelFocusChange() } }.focusGroup()) { content() }
        on.layers.toList().forEach { layer -> key(layer) { layer.content(layer) } }
        NoticeBox(on, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun NoticeBox(on: Stage, modifier: Modifier) {
    var last by remember { mutableStateOf<Notice?>(null) }
    val now = on.notice
    if (now != null) last = now
    val shown by animateFloatAsState(if (now != null) 1f else 0f, spring(0.85f, 500f), label = "notice")
    LaunchedEffect(now) {
        if (now != null) {
            delay(if (now.action != null) 5_500 else 3_200)
            on.hush(now)
        }
    }
    val notice = last ?: return
    if (shown < 0.01f && now == null) return
    Row(
        modifier.windowInsetsPadding(WindowInsets.statusBars).padding(12.dp)
            .graphicsLayer { alpha = shown.coerceIn(0f, 1f); translationY = (shown - 1f) * 60.dp.toPx() }
            .widthIn(max = 480.dp).fillMaxWidth().boxed(look.raised, look.line)
            .padding(start = 16.dp, end = 6.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Words(notice.text, Modifier.weight(1f).padding(vertical = 10.dp), Type.small)
        if (notice.action != null) {
            Box(
                Modifier.clip(SmallBox).clickable(role = Role.Button) { notice.onAction(); on.hush(notice) }.padding(12.dp, 10.dp),
            ) { Words(notice.action, style = Type.button, color = look.blue) }
        } else Spacer(Modifier.width(10.dp))
    }
}

/** Remembers where a button is, so a window can open from it. */
@Stable
class Anchor {
    var bounds by mutableStateOf(Rect.Zero)
}

@Composable
fun rememberAnchor() = remember { Anchor() }
fun Modifier.anchor(anchor: Anchor) = onGloballyPositioned { anchor.bounds = it.boundsInRoot() }

private val WindowBox = RoundedCornerShape(18.dp)

/** A small window that grows out of the button it belongs to. The page behind stays as it is. */
@Composable
fun Window(layer: Layer, from: Rect, width: Dp = 0.dp, name: String = "Menu", content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val shown = remember { Animatable(0f) }
    val stage = stage
    LaunchedEffect(layer.open) {
        if (layer.open) shown.animateTo(1f, spring(0.82f, 700f)) else {
            shown.animateTo(0f, tween(110))
            stage.remove(layer)
        }
    }
    Box(Modifier.fillMaxSize().then(if (layer.open) Modifier.pointerInput(layer) { detectTapGestures { layer.close() } } else Modifier)) {
        val gap = with(density) { 8.dp.toPx() }
        val edge = with(density) { 12.dp.toPx() }
        val safeTop = WindowInsets.statusBars.getTop(density)
        val safeBottom = WindowInsets.navigationBars.union(WindowInsets.ime).getBottom(density)
        var origin by remember { mutableStateOf(TransformOrigin.Center) }
        Layout(
            content = {
                Column(
                    Modifier.graphicsLayer {
                        val at = shown.value
                        alpha = (at * 1.6f).coerceIn(0f, 1f)
                        scaleX = 0.86f + 0.14f * at
                        scaleY = 0.86f + 0.14f * at
                        transformOrigin = origin
                    }.shadow(24.dp, WindowBox).boxed(look.window, look.line, WindowBox)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .semantics { paneTitle = name }
                        .then(if (width > 0.dp) Modifier.width(width) else Modifier.widthIn(min = 200.dp, max = 320.dp))
                        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    content = content,
                )
            },
        ) { items, room ->
            val spaceAbove = from.top - gap - safeTop - edge
            val spaceBelow = room.maxHeight - safeBottom - edge - from.bottom - gap
            val up = spaceAbove > spaceBelow
            val most = maxOf(spaceAbove, spaceBelow).toInt().coerceAtLeast(1)
            val placed = items.first().measure(Constraints(maxWidth = (room.maxWidth - 2 * edge).toInt(), maxHeight = most))
            val fromRight = from.center.x > room.maxWidth / 2
            val x = (if (fromRight) from.right - placed.width else from.left).coerceIn(edge, (room.maxWidth - edge - placed.width).coerceAtLeast(edge))
            val y = if (up) from.top - gap - placed.height else from.bottom + gap
            origin = TransformOrigin(((from.center.x - x) / placed.width).coerceIn(0f, 1f), if (up) 1f else 0f)
            layout(room.maxWidth, room.maxHeight) { placed.place(x.roundToInt(), y.roundToInt()) }
        }
    }
}

@Composable
fun WindowRow(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    detail: String? = null,
    detailLines: Int = Int.MAX_VALUE,
    chosen: Boolean = false,
    warn: Boolean = false,
    enabled: Boolean = true,
    start: (@Composable () -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
) {
    val color = when {
        warn -> look.warn
        chosen -> look.blue
        else -> look.ink
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(SmallBox).background(if (chosen) look.blueWash else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 50.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (start != null) {
            start()
            Spacer(Modifier.width(12.dp))
        } else if (icon != null) {
            Sign(icon, color = color, size = 20.dp)
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Words(text, style = Type.row, color = color)
            if (detail != null) Words(detail, style = Type.note, color = look.soft, lines = detailLines)
        }
        if (end != null) end() else if (chosen) Sign(Icons.Tick, Modifier.padding(start = 10.dp), look.blue, 18.dp)
    }
}

@Composable
fun WindowLine() = Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).height(1.dp).background(look.pressed))

@Composable
fun WindowTitle(text: String) = Words(text, Modifier.padding(start = 18.dp, top = 8.dp, bottom = 4.dp, end = 18.dp).semantics { heading() }, Type.section, look.soft)

/**
 * A sheet from the bottom. It opens as high as its content, at most half the screen, and can be pulled to
 * full height or down to close. The hand can let go anywhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Sheet(
    layer: Layer,
    title: String,
    full: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val stage = stage
    val scope = rememberCoroutineScope()
    val feel = touch
    // What is typed from here on is not for the page under the sheet.
    val keys = LocalFocusManager.current
    // At once, so a field in the sheet that asks for the keyboard still gets it.
    DisposableEffect(Unit) { keys.clearFocus(); onDispose { } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = constraints.maxHeight.toFloat()
        val top = with(density) { 14.dp.toPx() } + WindowInsets.statusBars.getTop(density)
        val whole = screen - top
        var tall by remember { mutableFloatStateOf(0f) }
        // How much of the sheet shows, in pixels.
        val shown = remember { Animatable(0f) }
        // The keyboard comes on top of that, or it would lie over the buttons at the end.
        val keyboard = WindowInsets.imeAnimationTarget.getBottom(density)
        // One that is only a little taller opens all the way: its last button would lie on the edge of the screen.
        val rest = if (full) whole else minOf(tall, screen * (if (tall - keyboard > screen * 0.68f) 0.58f else 0.68f) + keyboard, whole)
        LaunchedEffect(layer.open, rest, whole, tall) {
            if (!layer.open) {
                shown.animateTo(0f, spring(1f, 900f))
                stage.remove(layer)
            } else if (tall > 0f && (shown.value < rest || shown.targetValue <= rest)) shown.animateTo(rest, spring(0.9f, 420f))
            // What is in it got shorter: nothing may show through below it.
            else if (tall > 0f && !full && shown.value > tall) shown.animateTo(tall, spring(0.9f, 420f))
        }
        fun drag(by: Float): Float {
            val before = shown.value
            val limit = if (tall >= whole - 1 || full) whole else tall
            val next = (before - by).coerceIn(0f, maxOf(limit, rest))
            scope.launch { shown.snapTo(next) }
            return before - next
        }
        fun settle(speed: Float) {
            val limit = maxOf(if (tall >= whole - 1) whole else tall, rest)
            val aim = shown.value - speed * 0.12f
            val to = when {
                aim < rest * 0.6f -> 0f
                aim < (rest + limit) / 2 -> rest
                else -> limit
            }
            if (to == 0f) {
                feel.tick()
                layer.close()
            } else scope.launch { shown.animateTo(to, spring(0.85f, 420f), -speed) }
        }
        val nested = remember(rest, whole, tall) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val limit = maxOf(if (tall >= whole - 1) whole else tall, rest)
                    return if (available.y < 0 && shown.value < limit && source == NestedScrollSource.UserInput) Offset(0f, drag(available.y)) else Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                    if (available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, drag(available.y)) else Offset.Zero

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val limit = maxOf(if (tall >= whole - 1) whole else tall, rest)
                    if (shown.value > 1f && shown.value < limit - 1f && shown.value != rest) {
                        settle(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = (shown.value / rest.coerceAtLeast(1f)).coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.5f)).pointerInput(layer) { detectTapGestures { layer.close() } },
        )
        Column(
            Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (screen - shown.value).roundToInt()) }
                .widthIn(max = 640.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(look.page)
                .pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = title }
                .heightIn(max = with(density) { whole.toDp() })
                .then(if (full) Modifier.height(with(density) { whole.toDp() }) else Modifier)
                .onSizeChanged { tall = it.height.toFloat() }
                .nestedScroll(nested)
                .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { settle(it) }),
        ) {
            Box(Modifier.fillMaxWidth().height(10.dp), Alignment.BottomCenter) { Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(look.pressed)) }
            // The name stands in the middle, whatever is beside it.
            Layout(
                content = {
                    Box { if (onBack != null) IconButton(Icons.ArrowLeft, "Back", onBack, size = 44.dp, iconSize = 23.dp) else IconButton(Icons.Cross, "Close", { layer.close() }, size = 44.dp, iconSize = 23.dp) }
                    Words(title, Modifier.semantics { heading() }, Type.title, lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
                    Row(verticalAlignment = Alignment.CenterVertically) { actions() }
                },
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            ) { items, room ->
                val free = room.copy(minWidth = 0, minHeight = 0)
                val first = items[0].measure(free)
                val last = items[2].measure(free)
                val side = maxOf(first.width, last.width) + 8.dp.roundToPx()
                val even = room.maxWidth - 2 * side
                // A long name next to several buttons takes the room it can get instead.
                val centred = even > room.maxWidth / 3
                val name = items[1].measure(free.copy(maxWidth = (if (centred) even else room.maxWidth - first.width - last.width - 16.dp.roundToPx()).coerceAtLeast(0)))
                val high = maxOf(first.height, last.height, name.height)
                layout(room.maxWidth, high) {
                    first.place(0, (high - first.height) / 2)
                    name.place(if (centred) (room.maxWidth - name.width) / 2 else first.width + 8.dp.roundToPx(), (high - name.height) / 2)
                    last.place(room.maxWidth - last.width, (high - last.height) / 2)
                }
            }
            content()
        }
    }
}

/** Room at the end of a sheet, over the phone's own bar and keyboard. */
@Composable
fun SheetEnd() = Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).height(12.dp))

/** A question in the middle: it says what happens, and what happens is on the button. */
@Composable
fun Question(
    layer: Layer,
    title: String,
    note: String?,
    yes: String,
    onYes: () -> Unit,
    warn: Boolean = false,
    enabled: Boolean = true,
    no: String = "Cancel",
    /** Touched beside it, or went back. Without this that is the same as [no]. */
    onLeave: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val shown = remember { Animatable(0f) }
    val stage = stage
    if (onLeave != null) layer.onBack = { onLeave(); false }
    LaunchedEffect(layer.open) {
        if (layer.open) shown.animateTo(1f, spring(0.85f, 600f)) else {
            shown.animateTo(0f, tween(110))
            stage.remove(layer)
        }
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(layer) { detectTapGestures { if (layer.open) onLeave?.invoke(); layer.close() } }
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth()
                .graphicsLayer { scaleX = 0.94f + 0.06f * shown.value; scaleY = scaleX }
                .boxed(look.card, look.line, RoundedCornerShape(20.dp)).pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = title }.padding(20.dp),
        ) {
            Words(title, Modifier.semantics { heading() }, Type.head)
            if (note != null) Words(note, Modifier.padding(top = 8.dp), Type.small, look.soft)
            content()
            Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
                WideButton(no, { layer.close() }, Modifier.weight(1f))
                WideButton(yes, { layer.close(); onYes() }, Modifier.weight(1f), if (warn) Look3.WARN else Look3.MAIN, enabled)
            }
        }
    }
}
