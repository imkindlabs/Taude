// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Home
import app.bleep.data.Reach
import app.bleep.data.Row as Chat
import app.bleep.data.Tabs
import app.bleep.nav.Place
import app.bleep.nav.Places
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

val LocalHub = staticCompositionLocalOf<Hub> { error("no hub") }
val hub: Hub @Composable get() = LocalHub.current

/** What the pages and the frame around them tell each other. */
@Stable
class Frame {
    val menu = Slide()

    /** The person reads: the bar slides away and the message box folds to one row. */
    var reading by mutableStateOf(false)

    /** How much of a page's end lies under the box and the bar. */
    var covered by mutableIntStateOf(0)

    /** Asks the message box for the keyboard. */
    var write by mutableIntStateOf(0)
}

val LocalFrame = staticCompositionLocalOf { Frame() }

private val NO_HOME = MutableStateFlow(Home())
private val AWAY = MutableStateFlow(Reach.AWAY)

@Composable
fun homeNow(): Home {
    val remote by hub.remote.collectAsStateWithLifecycle()
    return (remote?.home ?: NO_HOME).collectAsStateWithLifecycle().value
}

@Composable
fun reachNow(): Reach {
    val remote by hub.remote.collectAsStateWithLifecycle()
    return (remote?.reach ?: AWAY).collectAsStateWithLifecycle().value
}

@Composable
fun BleepScreen(app: Hub) {
    val places by app.places.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val frame = remember { Frame() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val home = homeNow()
    KeepTime()

    val linked = remote != null
    val tabs = remember(settings.tabs, linked) {
        if (linked) Tabs.usable(settings.tabs) else listOf(Tabs.CHAT, Tabs.COMPUTER)
    }
    LaunchedEffect(places.now) {
        frame.reading = false
        // Going somewhere is for looking around; a tap on the box brings the keyboard back.
        focus.clearFocus()
        if (frame.menu.open) frame.menu.set(false)
    }

    CompositionLocalProvider(LocalFrame provides frame, LocalReading provides Reading(settings.wrapCode, settings.codeSize)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(look.ground)) {
            val wide = maxWidth >= 720.dp
            val menuWidth = if (wide) 340.dp else minOf(340.dp, maxWidth - 48.dp)
            val menuPx = with(LocalDensity.current) { menuWidth.toPx() }
            val open = frame.menu.at.value
            val shut: () -> Unit = { scope.launch { frame.menu.set(false) } }
            val toggle: () -> Unit = {
                keyboard?.hide()
                focus.clearFocus()
                scope.launch { frame.menu.set(!frame.menu.open) }
            }

            val drag = object : Sideways {
                override fun begins(right: Boolean): Boolean {
                    if (app.stage.covered) return false
                    if (!right && !frame.menu.open) return places.now.kind == Place.CHAT && places.now.tab == Tabs.CODE && remote != null && run {
                        openChanges(app, places.now)
                        false
                    }
                    keyboard?.hide()
                    return right != frame.menu.open
                }

                override fun moves(by: Float) {
                    scope.launch { frame.menu.move(by / menuPx) }
                }

                override fun ends(speed: Float) {
                    val at = frame.menu.at.value
                    val to = if (abs(speed) > 700) speed > 0 else if (frame.menu.open) at > 0.65f else at > 0.35f
                    scope.launch { frame.menu.set(to, speed / menuPx) }
                }
            }
            // Around both: what lies in front would otherwise take every touch meant for the menu.
            Box(Modifier.fillMaxSize().sideways(drag)) {
                if (open > 0f) {
                    Box(Modifier.width(menuWidth).fillMaxHeight().graphicsLayer { translationX = (open - 1f) * 48.dp.toPx(); alpha = 0.4f + 0.6f * open }) {
                        SideMenu(home, places, onClose = shut)
                    }
                }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationX = open * menuPx
                        val small = 1f - 0.07f * open
                        scaleX = small
                        scaleY = small
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        clip = open > 0f
                        shape = RoundedCornerShape((20 * open).dp)
                    }.background(look.ground),
                ) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                        Header(app, places, home, onMenu = toggle)
                        Box(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(look.page),
                        ) {
                            Pages(app, places, enabled = !app.stage.covered && open == 0f) { place -> PageBody(app, place, home) }
                            Bottom(app, places.now, tabs, home, Modifier.align(Alignment.BottomCenter))
                            Hairline()
                        }
                    }
                    if (open > 0f) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f * open))
                                .pointerInput(Unit) { detectTapGestures { shut() } }
                                .semantics { contentDescription = "Close the menu"; role = Role.Button; onClick { shut(); true } },
                        )
                    }
                }
            }
            BackHandler(frame.menu.open) { shut() }
            BackHandler(app.stage.covered) { app.stage.back() }
        }
    }
}

// --- Pages -------------------------------------------------------------------------------------------

private data class Shown(val place: Place, val at: Int) {
    val key get() = "${place.tab}/${place.kind}/${place.id}"
}

@Composable
private fun Pages(app: Hub, places: Places, enabled: Boolean, page: @Composable (Place) -> Unit) {
    val now = Shown(places.now.copy(title = ""), places.at)
    val state = remember { SeekableTransitionState(now) }
    val scope = rememberCoroutineScope()
    val kept = rememberSaveableStateHolder()
    val order by rememberUpdatedState(app.settings.value.tabs)
    LaunchedEffect(now) { if (state.targetState != now || state.currentState != now) state.animateTo(now) }
    PredictiveBackHandler(enabled && places.canGoBack) { moves ->
        val back = Shown(places.list[places.at - 1].copy(title = ""), places.at - 1)
        try {
            // Follows the finger only part of the way; letting go finishes it.
            moves.collect { state.seekTo((it.progress * 0.3f).coerceIn(0f, 1f), back) }
            app.back()
        } catch (gone: CancellationException) {
            scope.launch { state.animateTo(now) }
            throw gone
        }
    }
    val calm = still
    rememberTransition(state, "pages").AnimatedContent(
        Modifier.fillMaxSize(),
        transitionSpec = { move(calm, order) },
        contentKey = { it.key },
    ) { shown ->
        kept.SaveableStateProvider(shown.key) {
            Box(Modifier.fillMaxSize().background(look.page)) { page(shown.place) }
        }
    }
}

private fun AnimatedContentTransitionScope<Shown>.move(calm: Boolean, tabs: List<String>): ContentTransform {
    val from = initialState
    val to = targetState
    val slide = spring<IntOffset>(0.95f, 520f)
    val plain = fadeIn(tween(120)) togetherWith fadeOut(tween(90))
    val change = when {
        calm -> plain
        from.place.kind == Place.START && to.place.kind == Place.START -> {
            val side = if (tabs.indexOf(to.place.tab) >= tabs.indexOf(from.place.tab)) 1 else -1
            (slideInHorizontally(slide) { side * it / 8 } + fadeIn(tween(160))) togetherWith (slideOutHorizontally(slide) { -side * it / 8 } + fadeOut(tween(90)))
        }
        to.at < from.at -> ((slideInHorizontally(slide) { -it / 4 } + fadeIn(tween(200), 0.6f)) togetherWith slideOutHorizontally(slide) { it }).apply { targetContentZIndex = -1f }
        else -> slideInHorizontally(slide) { it } togetherWith (slideOutHorizontally(slide) { -it / 4 } + fadeOut(tween(200), 0.6f))
    }
    return change using SizeTransform(clip = false)
}

@Composable
private fun PageBody(app: Hub, place: Place, home: Home) {
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    when {
        place.kind == Place.SETTINGS -> SettingsPage(app, place.id)
        place.kind == Place.CHAT -> ChatPage(app, place)
        place.tab == Tabs.COMPUTER -> ComputerPage(app)
        !linked -> FirstPage(app)
        place.tab == Tabs.CODE -> CodePage(app, home, place)
        place.tab == Tabs.IMAGES -> ImagesPage(app)
        place.tab == Tabs.FILES -> FilesPage(app)
        else -> ChatStart()
    }
}

/** Nothing but the mascot, who leaves when there is no room for him. */
@Composable
private fun ChatStart() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val free = maxHeight - under
    if (free > 160.dp) {
        val top by androidx.compose.animation.core.animateDpAsState(free * 0.45f - 43.dp, spring(0.9f, 300f), label = "mascot")
        Mascot("idle", 85.dp, Modifier.align(Alignment.TopCenter).offset(y = top), restAfterMs = 20_000)
    }
}

// --- The header --------------------------------------------------------------------------------------

@Composable
private fun Header(app: Hub, places: Places, home: Home, onMenu: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().height(headerHeight())) {
    val roomy = maxWidth >= 380.dp
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val outerLeft = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 4.dp, bottomEnd = 4.dp)
        val inner = RoundedCornerShape(4.dp)
        val outerRight = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
        val ahead = roomy || places.canGoForward
        Row(Modifier.animateContentSize(spring(0.9f, 600f)), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Menu, "Menu", onMenu, fill = look.card, shape = outerLeft)
            Spacer(Modifier.width(2.dp))
            Arrow(app, places, forward = false, if (ahead) inner else outerRight)
            if (ahead) {
                Spacer(Modifier.width(2.dp))
                Arrow(app, places, forward = true, outerRight)
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) { HeaderTitle(app, places.now, home) }
        Row(Modifier.padding(start = 6.dp)) { HeaderActions(app, places.now, home) }
    }
}

@Composable
private fun Arrow(app: Hub, places: Places, forward: Boolean, shape: RoundedCornerShape) {
    val can = if (forward) places.canGoForward else places.canGoBack
    val feel = touch
    val at = rememberAnchor()
    IconButton(
        if (forward) Icons.ChevronRight else Icons.ChevronLeft, if (forward) "Forward" else "Back",
        { if (forward) app.forward() else app.back() },
        Modifier.anchor(at), fill = look.card, shape = shape, enabled = can,
        onHold = {
            feel.hold()
            app.stage.open { layer -> PlacesWindow(app, layer, at, forward) }
        },
    )
}

@Composable
private fun PlacesWindow(app: Hub, layer: Layer, at: Anchor, forward: Boolean) {
    val places by app.places.collectAsStateWithLifecycle()
    val list = if (forward) places.ahead else places.behind
    Window(layer, at.bounds, 272.dp, "Places") {
        list.take(10).forEachIndexed { i, place ->
            WindowRow(placeName(place), {
                layer.close()
                if (forward) app.forward(i + 1) else app.back(i + 1)
            }, tabIcon(place.tab))
        }
    }
}

private fun placeName(place: Place) = when (place.kind) {
    Place.SETTINGS -> "Settings"
    Place.START -> if (place.tab == Tabs.CHAT) "New chat" else tabName(place.tab)
    else -> place.title.ifBlank { tabName(place.tab) }
}

fun tabName(tab: String) = when (tab) {
    Tabs.CODE -> "Code"
    Tabs.IMAGES -> "Images"
    Tabs.FILES -> "Files"
    Tabs.COMPUTER -> "Computer"
    else -> "Chat"
}

fun tabIcon(tab: String): ImageVector = when (tab) {
    Tabs.CODE -> Icons.Code
    Tabs.IMAGES -> Icons.Images
    Tabs.FILES -> Icons.Files
    Tabs.COMPUTER -> Icons.Computer
    else -> Icons.Chat
}

/** Two lines fit in it at any size of letters. */
@Composable
private fun headerHeight(): Dp = with(LocalDensity.current) { maxOf(56.dp, Type.title.lineHeight.toDp() + Type.tiny.lineHeight.toDp() + 8.dp) }

@Composable
private fun HeaderTitle(app: Hub, place: Place, home: Home) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val name = remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()
    val model = remote?.me?.collectAsStateWithLifecycle()?.value?.model
    val state = when (reach) {
        Reach.LOOKING -> "Connecting"
        Reach.HERE -> model?.name?.let { "${modelName(it)} is running" } ?: model?.id?.let { "${modelName(it)} is running" } ?: "Connected"
        Reach.AWAY -> "Can't be reached"
        Reach.UNLINKED -> "No longer linked"
    }
    when {
        place.kind == Place.SETTINGS -> TwoLines("Settings", settingsTitle(place.id))
        place.kind == Place.CHAT -> ChatTitle(app, place, home, if (reach == Reach.HERE) null else state)
        place.kind == Place.PROJECT -> TwoLines(place.title.ifBlank { "Project" }, home.projects.firstOrNull { it.id == place.id }?.branch ?: name)
        remote == null -> TwoLines(if (place.tab == Tabs.COMPUTER) "Computer" else "", null)
        place.tab == Tabs.FILES -> TwoLines("Files", if (reach == Reach.HERE) name else state)
        place.tab == Tabs.CHAT -> if (reach != Reach.HERE) TwoLines(name, state, reach)
        else -> TwoLines(if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) name else tabName(place.tab), state, if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) reach else null) {
            app.stage.open { layer -> ComputersSheet(app, layer) }
        }
    }
}

@Composable
fun reachColor(reach: Reach) = when (reach) {
    Reach.HERE -> look.green
    Reach.LOOKING -> look.amber
    else -> look.faint
}

@Composable
fun TwoLines(title: String, detail: String?, reach: Reach? = null, onClick: (() -> Unit)? = null) = Column(
    Modifier.fillMaxWidth().clip(SmallBox).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 3.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (reach != null) {
            StateSquare(reachColor(reach), reach == Reach.LOOKING)
            Spacer(Modifier.width(7.dp))
        }
        Words(title, Modifier.semantics { heading() }, Type.title, lines = 1)
    }
    if (!detail.isNullOrBlank()) Words(detail, style = Type.tiny, color = look.soft, lines = 1)
}

@Composable
private fun HeaderActions(app: Hub, place: Place, home: Home) {
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    when {
        place.kind == Place.CHAT -> ChatActions(app, place, home)
        !linked || place.kind == Place.SETTINGS -> {}
        place.tab == Tabs.CODE -> CodeActions(app)
        place.tab == Tabs.CHAT -> IconButton(Icons.Search, "Search", { openSearch(app) }, fill = look.card)
        place.tab == Tabs.IMAGES -> ImagesActions(app)
    }
}

// --- The bottom --------------------------------------------------------------------------------------

@Composable
private fun Bottom(app: Hub, place: Place, tabs: List<String>, home: Home, modifier: Modifier) {
    val frame = LocalFrame.current
    val density = LocalDensity.current
    val settings by app.settings.collectAsStateWithLifecycle()
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    val nav = WindowInsets.navigationBars.getBottom(density)
    val ime = WindowInsets.ime.getBottom(density)
    val typing = ime > nav
    val barWanted = place.kind != Place.SETTINGS && !typing && !(frame.reading && place.kind == Place.CHAT) &&
        // Held sideways a phone has little height, and all of it is for reading.
        !((settings.roomyChats || LocalConfiguration.current.screenHeightDp < 480) && place.kind == Place.CHAT)
    val bar by animateFloatAsState(if (barWanted) 1f else 0f, spring(0.95f, 700f), label = "bar")
    val page = look.page
    Column(
        modifier.fillMaxWidth().onSizeChanged { if (!frame.reading) frame.covered = it.height }
            .drawWithContent {
                // The page fades away under the box instead of ending at an edge.
                drawRect(Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.18f to page.copy(alpha = 0.92f), 0.4f to page, startY = 0f, endY = size.height))
                drawContent()
            }
            .padding(bottom = with(density) { maxOf(nav, ime).toDp() }),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 12.dp)) {
            NeedsYou(app, place, home)
            when {
                !linked -> {}
                place.kind == Place.CHAT || (place.kind == Place.START && (place.tab == Tabs.CHAT || place.tab == Tabs.CODE)) || place.kind == Place.PROJECT ->
                    ChatBox(app, place, home)
                place.kind == Place.START && place.tab == Tabs.IMAGES -> ImageBox(app)
            }
        }
        Box(Modifier.fillMaxWidth().height(64.dp * bar + 8.dp * (1f - bar)).graphicsLayer { alpha = bar }) {
            if (bar > 0f) TabBar(app, tabs, place, Modifier.align(Alignment.TopCenter).widthIn(max = 480.dp).offset { IntOffset(0, ((1f - bar) * 24.dp.toPx()).roundToInt()) })
        }
    }
}

/** One quiet line when something waits for the person, the same on every tab. */
@Composable
private fun NeedsYou(app: Hub, place: Place, home: Home) {
    val asking = home.threads.filter { it.ask != null && it.id != place.id }.sortedBy { it.at }
    val reach = reachNow()
    val first = asking.firstOrNull().takeIf { reach == Reach.HERE }
    var last by remember { mutableStateOf<Chat?>(null) }
    if (first != null) last = first
    val shown by animateFloatAsState(if (first != null) 1f else 0f, spring(0.9f, 500f), label = "needs")
    val row = last ?: return
    if (shown == 0f) return
    Row(
        Modifier.fillMaxWidth().layout { measurable, room ->
            // As high as its words need, opening from nothing.
            val whole = measurable.measure(room)
            layout(whole.width, (whole.height * shown).roundToInt()) { whole.place(0, 0) }
        }.graphicsLayer { alpha = shown }.padding(bottom = 6.dp).boxed(look.card, look.line).clickable { app.stage.open { ReviewSheet(app, it) } }
            .heightIn(min = 52.dp).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Words(row.title, style = Type.small, lines = 1)
            Words(if (asking.size > 1) "${doing(row)} · and ${asking.size - 1} more" else doing(row), style = Type.tiny, color = look.soft, lines = 1)
        }
        WideButton("Review", { app.stage.open { ReviewSheet(app, it) } }, Modifier.widthIn(min = 84.dp), height = 36.dp)
    }
}

/**
 * The bar at the bottom. A finger can slide along it: the box follows, the name lifts above it, and the
 * tab under the finger opens on letting go. Lifting far above the bar changes nothing.
 */
@Composable
private fun TabBar(app: Hub, tabs: List<String>, place: Place, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 12.dp).height(56.dp)) {
    val feel = touch
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val frame = LocalFrame.current
    val slot = constraints.maxWidth.toFloat() / tabs.size
    val chosen = tabs.indexOf(place.tab).coerceAtLeast(0)
    val box = remember { Animatable(chosen.toFloat()) }
    var held by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (held) 1f else 0f, spring(0.8f, 600f), label = "lift")
    LaunchedEffect(chosen, tabs.size, held) { if (!held) box.animateTo(chosen.toFloat(), spring(0.78f, 420f)) }
    val near = box.value.roundToInt().coerceIn(tabs.indices)
    val choose by rememberUpdatedState { i: Int ->
        val tab = tabs[i]
        if (tab == place.tab && place.kind == Place.START) frame.write++ else app.openTab(tab)
    }
    Box(
        Modifier.offset { IntOffset((box.value * slot + (slot - 72.dp.toPx()) / 2).roundToInt(), 4.dp.roundToPx()) }
            .size(72.dp, 48.dp).clip(Box14).background(look.raised),
    )
    Row(
        Modifier.fillMaxSize().pointerInput(tabs, slot) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var x = down.position.x
                var y = down.position.y
                var sliding = false
                var under = (x / slot).toInt().coerceIn(tabs.indices)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    x += change.positionChange().x
                    y += change.positionChange().y
                    if (!sliding && abs(x - down.position.x) > viewConfiguration.touchSlop) {
                        sliding = true
                        held = true
                    }
                    change.consume()
                    val now = (x / slot).toInt().coerceIn(tabs.indices)
                    if (now != under) {
                        under = now
                        if (sliding) feel.tick()
                    }
                    if (sliding) scope.launch { box.snapTo((x / slot - 0.5f).coerceIn(0f, tabs.lastIndex.toFloat())) }
                    if (!change.pressed) break
                }
                held = false
                val kept = y > -56.dp.toPx() && y < size.height + 56.dp.toPx()
                if (kept) {
                    if (!sliding) feel.tick()
                    choose(under)
                }
            }
        },
    ) {
        tabs.forEachIndexed { i, tab ->
            val close = (1f - abs(box.value - i)).coerceIn(0f, 1f)
            val name = tabName(tab)
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics {
                    role = Role.Tab
                    selected = i == chosen
                    contentDescription = name
                    onClick { choose(i); true }
                },
                Alignment.Center,
            ) {
                // The name takes its place under the icon as the box arrives.
                Sign(tabIcon(tab), Modifier.offset(y = (-8).dp * close * (1f - lift)), lerp(look.soft, look.ink, close), 22.dp - 2.dp * close)
                if (i == near) Words(
                    name, Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).graphicsLayer {
                        translationX = (box.value - i) * slot * lift
                        translationY = -lift * with(density) { 56.dp.toPx() }
                        alpha = (if (lift > 0.02f) 1f else ((close - 0.5f) * 2f)).coerceIn(0f, 1f)
                    }, Type.tab,
                )
            }
        }
    }
}
