// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Fallen
import app.bleep.Hub
import app.bleep.data.Here
import app.bleep.data.Home
import app.bleep.data.Reach
import app.bleep.data.Row as Chat
import app.bleep.data.Source
import app.bleep.data.Tabs
import app.bleep.nav.Place
import app.bleep.nav.Places
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

val LocalHub = staticCompositionLocalOf<Hub> { error("no hub") }
val hub: Hub @Composable get() = LocalHub.current

/** What the pages and the frame around them tell each other. */
@Stable
class Frame {
    val menu = Slide()

    /** The person reads: the bar slides away. */
    var reading by mutableStateOf(false)

    /** Something is being written, so what belongs to a message shows around the box. */
    var writing by mutableStateOf(false)

    /** The large name of a page: 0 in full, 1 gone into the header because the page was moved up. */
    var shrunk by mutableFloatStateOf(0f)

    /** How much of a page's end lies under the box and the bar. */
    var covered by mutableIntStateOf(0)

    /** Asks the message box for the keyboard. */
    var write by mutableIntStateOf(0)
}

val LocalFrame = staticCompositionLocalOf { Frame() }

private val AWAY = MutableStateFlow(Reach.AWAY)

/** Every chat there is, on the computer in use and on this phone. */
@Composable
fun homeNow(): Home = hub.home.collectAsStateWithLifecycle().value

/** How the computer in use can be reached. */
@Composable
fun reachNow(): Reach {
    val remote by hub.remote.collectAsStateWithLifecycle()
    return (remote?.reach ?: AWAY).collectAsStateWithLifecycle().value
}

/** What the computer in use says when it answers and still does not let this phone in. */
@Composable
fun troubleNow(): String {
    val remote by hub.remote.collectAsStateWithLifecycle()
    return remote?.trouble?.collectAsStateWithLifecycle()?.value.orEmpty()
}

/** The same for wherever the chat [thread] lives. */
@Composable
fun reachOf(thread: String): Reach = if (Place.isHere(thread)) Reach.HERE else reachNow()

/** Where the chat [thread] lives. */
@Composable
fun sourceNow(thread: String): Source? {
    val remote by hub.remote.collectAsStateWithLifecycle()
    return if (Place.isHere(thread)) hub.here else remote
}

/** Where the chat at this place lives, or where one begun there would. */
@Composable
fun sourceNow(place: Place): Source? {
    val app = hub
    if (place.kind == Place.CHAT) return sourceNow(place.id)
    val remote by app.remote.collectAsStateWithLifecycle()
    return if (place.kind == Place.START && place.tab == Tabs.CHAT && startsHereNow()) app.here else remote
}

/** Whether the next new chat lives on this phone. */
@Composable
private fun startsHereNow(): Boolean {
    val app = hub
    val remote by app.remote.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    if (remote != null && !Here.owns(settings.model)) return false
    val models by app.here.models.collectAsStateWithLifecycle()
    return remember(remote, settings.model, models) { app.startsHere() }
}

/** Nothing can answer yet: no computer is linked, and there is neither a model on this phone nor a key. */
@Composable
private fun nothingYet(): Boolean {
    val app = hub
    val remote by app.remote.collectAsStateWithLifecycle()
    return remote == null && app.here.models.collectAsStateWithLifecycle().value.models.isEmpty()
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
        if (linked) Tabs.usable(settings.tabs) else Tabs.ALONE
    }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val fall = app.fallen.last ?: return@LaunchedEffect
        app.stage.say("Bleep closed by itself. Sorry.", "Copy why") { copyText(context, Fallen.report(fall)) }
        delay(Fallen.SOON_MS)
        app.fallen.forget()
    }
    val arrivals by app.arrivals.collectAsStateWithLifecycle()
    LaunchedEffect(arrivals) { if (frame.menu.open) frame.menu.set(false) }
    LaunchedEffect(places.now) {
        frame.reading = false
        // Going somewhere is for looking around; a tap on the box brings the keyboard back.
        focus.clearFocus()
        frame.shrunk = 0f
        // A call belongs to the chat it is in, and nobody should be heard after walking away from it.
        Call.now?.let { if (!it.place.sameAs(places.now)) it.finish() }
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
                    if (right == frame.menu.open) return false
                    keyboard?.hide()
                    frame.menu.grab()
                    return true
                }

                override fun moves(by: Float) {
                    val to = frame.menu.move(by / menuPx)
                    scope.launch { frame.menu.at.snapTo(to) }
                }

                override fun ends(speed: Float) {
                    val at = frame.menu.held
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
                        val large = largeName(app, places.now, home, linked, remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()).takeIf { !isFlat }
                        // Between a keyboard and a header nothing is left of a phone held sideways.
                        val density = LocalDensity.current
                        val typing = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
                        AnimatedVisibility(!(isFlat && typing), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Header(app, places, tabs, home, large, onMenu = toggle) }
                        LargeName(large, frame)
                        Box(
                            Modifier.fillMaxSize().then(if (large != null) Modifier.nestedScroll(shrinking(frame)) else Modifier)
                                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(look.page),
                        ) {
                            Pages(app, places, enabled = !app.stage.covered && open == 0f) { place -> PageBody(app, place, home) }
                            Bottom(app, places.now, tabs, home, Modifier.align(Alignment.BottomCenter))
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
        place.tab == Tabs.MODELS -> ModelsPage(app)
        place.tab == Tabs.CHAT && nothingYet() -> FirstPage(app)
        place.tab != Tabs.CHAT && !linked -> LinkPage(app)
        place.tab == Tabs.CODE -> CodePage(app, home, place)
        place.tab == Tabs.IMAGES -> ImagesPage(app)
        place.tab == Tabs.FILES -> FilesPage(app)
        place.tab == Tabs.TASKS -> TasksPage(app)
        else -> if (place.private) PrivateStart(app, place) else ChatStart()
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

/** The mascot keeps quiet, and what a private chat is in two sentences. */
@Composable
private fun PrivateStart(app: Hub, place: Place) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    val choice = choiceFor(app, place, talkOf(app, place.id))
    val room = maxHeight - under
    Column(
        Modifier.fillMaxWidth().height(room.coerceAtLeast(0.dp)).verticalScroll(rememberScrollState()).padding(horizontal = 36.dp, vertical = 20.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        if (room > 300.dp) Mascot("hush", 85.dp, Modifier.padding(bottom = 22.dp), restAfterMs = 20_000, after = "hushed")
        Words("Private chat", Modifier.uncovered().semantics { heading() }, Type.head, align = TextAlign.Center)
        Words("Nothing of it is written down${if (linked) ", on this phone or on your computer" else ""}. It is gone when you close it, or after half an hour away.", Modifier.padding(top = 8.dp), Type.small, look.soft, align = TextAlign.Center)
        // The one thing private can't mean here, said before anything is typed.
        if (choice.away) Words("${choice.name} runs on a company's computers. They still get what you write.", Modifier.padding(top = 12.dp), Type.small, look.amber, align = TextAlign.Center)
    }
}

// --- The header --------------------------------------------------------------------------------------

/** Pages that are a place of their own say their name in large letters over the page. A chat has its own name in the header. */
private fun largeName(app: Hub, place: Place, home: Home, linked: Boolean, computer: String): String? = when {
    place.kind == Place.SETTINGS -> settingsTitle(app, place.id) ?: "Settings"
    place.kind == Place.PROJECT -> home.projects.firstOrNull { it.id == place.id }?.name ?: place.title.ifBlank { "Project" }
    place.kind != Place.START || place.tab == Tabs.CHAT || !linked && place.tab != Tabs.MODELS -> null
    // This page is about one computer, so it bears its name.
    place.tab == Tabs.COMPUTER -> computer.ifBlank { tabName(place.tab) }
    else -> tabName(place.tab)
}

private val LARGE = 54.dp

@Composable
private fun LargeName(name: String?, frame: Frame) {
    var last by remember { mutableStateOf(name) }
    if (name != null) last = name
    val there by animateFloatAsState(if (name != null) 1f else 0f, spring(0.95f, 600f), label = "large")
    val grown = LARGE * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(
        Modifier.fillMaxWidth().clipToBounds().layout { item, room ->
            val placed = item.measure(room)
            val tall = grown.toPx() * there * (1f - frame.shrunk)
            layout(placed.width, tall.roundToInt()) { placed.place(0, (tall - grown.toPx()).roundToInt()) }
        }.height(grown).graphicsLayer { alpha = (there * (1f - frame.shrunk * 1.6f)).coerceIn(0f, 1f) }.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        Alignment.BottomStart,
    ) { Words(last.orEmpty(), Modifier.semantics { heading() }, Type.big, lines = 1) }
}

/** Moving the page up first takes the large name away; it comes back at the very top. */
@Composable
private fun shrinking(frame: Frame): NestedScrollConnection {
    val tall = with(LocalDensity.current) { LARGE.toPx() }
    return remember(frame, tall) {
        object : NestedScrollConnection {
            fun move(by: Float): Offset {
                val before = frame.shrunk
                val next = (before - by / tall).coerceIn(0f, 1f)
                if (next == before) return Offset.Zero
                frame.shrunk = next
                return Offset(0f, (before - next) * tall)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0) move(available.y) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0) move(available.y) else Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val at = frame.shrunk
                if (at > 0f && at < 1f) animate(at, if (at > 0.5f) 1f else 0f, animationSpec = spring(1f, 500f)) { now, _ -> frame.shrunk = now }
                return Velocity.Zero
            }
        }
    }
}

@Composable
private fun Header(app: Hub, places: Places, tabs: List<String>, home: Home, large: String?, onMenu: () -> Unit) = Box(Modifier.fillMaxWidth().height(headerHeight())) {
    LaunchedEffect(places.now) { chosenChats.clear() }
    val here = rememberAnchor()
    var again by remember { mutableStateOf<Again?>(null) }
    LaunchedEffect(again) {
        delay(AGAIN)
        again = null
    }
    if (chosenChats.isNotEmpty()) return@Box ChoosingHeader(app, home)
    Row(Modifier.fillMaxSize().anchor(here).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        // A main page has the menu, and what is opened out of one has the way back. A chat has both:
        // the menu is where the other chats are, as the list is for a session.
        val inside = places.now.kind != Place.START || places.now.tab !in tabs
        val chat = places.now.kind == Place.CHAT && places.now.tab == Tabs.CHAT
        Pill(Modifier) {
            Sliding(!inside || chat) { IconButton(Icons.Menu, "Menu", onMenu, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 23.dp) }
            Sliding(inside && (!chat || places.canGoBack)) { Arrow(app, places, forward = false) { again = it } }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { HeaderTitle(app, places.now, home, large) }
        Pill(Modifier.padding(start = 8.dp)) {
            Sliding(places.canGoForward) { Arrow(app, places, forward = true) { again = it } }
            HeaderActions(app, places.now, home)
        }
    }
    // On the next page something else may stand under the thumb. A quick second tap still means the same.
    again?.let { last ->
        val density = LocalDensity.current
        Box(
            Modifier.offset { IntOffset((last.spot.left - here.bounds.left).roundToInt(), (last.spot.top - here.bounds.top).roundToInt()) }
                .size(with(density) { DpSize(last.spot.width.toDp(), last.spot.height.toDp()) })
                .pointerInput(last) {
                    detectTapGestures {
                        val now = app.places.value
                        again = Again(last.forward, last.spot)
                        if (last.forward && now.canGoForward) app.forward() else if (!last.forward && now.canGoBack) app.back()
                    }
                },
        )
    }
}

/** The arrow that was just tapped, and where it stood. Every tap is a new one, so that the wait starts over. */
private class Again(val forward: Boolean, val spot: Rect)

private const val AGAIN = 600L

/** Buttons that belong together stand in one piece, round only at its two ends, whichever of them are there. */
@Composable
private fun Pill(modifier: Modifier, buttons: @Composable () -> Unit) = Layout(buttons, modifier.clip(joined(first = true, last = true))) { parts, limits ->
    val gap = 2.dp.roundToPx()
    val all = parts.map { it.measure(limits.copy(minWidth = 0, minHeight = 0)) }.filter { it.width > 0 }
    var wide = 0
    val starts = all.map { part -> wide.also { wide += part.width + minOf(gap, part.width) } }
    if (all.isNotEmpty()) wide -= minOf(gap, all.last().width)
    val high = all.maxOfOrNull { it.height } ?: 0
    layout(wide, high) { all.forEachIndexed { i, part -> part.placeRelative(starts[i], (high - part.height) / 2) } }
}

@Composable
private fun Sliding(there: Boolean, button: @Composable () -> Unit) =
    AnimatedVisibility(there, enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(), exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()) { button() }

/** How high the buttons in the header are. */
val KEY = 46.dp

/** Back or forward. Held, it shows the places that lie that way. */
@Composable
private fun Arrow(app: Hub, places: Places, forward: Boolean, onTap: (Again) -> Unit) {
    val feel = touch
    val at = rememberAnchor()
    IconButton(
        if (forward) Icons.ArrowRight else Icons.ArrowLeft, if (forward) "Forward" else "Back",
        { onTap(Again(forward, at.bounds)); if (forward) app.forward() else app.out() },
        Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 23.dp,
        onHold = {
            feel.hold()
            if (forward || places.canGoBack) app.stage.open { layer -> PlacesWindow(app, layer, at, forward) }
        },
    )
}

@Composable
private fun PlacesWindow(app: Hub, layer: Layer, at: Anchor, forward: Boolean) {
    val places by app.places.collectAsStateWithLifecycle()
    val list = if (forward) places.ahead else places.behind
    Window(layer, at.bounds, 272.dp, "Places") {
        // A page one came by several times is listed once, where it lies nearest.
        list.withIndex().distinctBy { (_, place) -> Triple(place.tab.takeIf { place.kind != Place.SETTINGS }, place.kind, place.id) }.take(10).forEach { (i, place) ->
            WindowRow(placeName(app, place), {
                layer.close()
                if (forward) app.forward(i + 1) else app.back(i + 1)
            }, if (place.kind == Place.SETTINGS) Icons.Settings else tabIcon(place.tab))
        }
    }
}

private fun placeName(app: Hub, place: Place) = when (place.kind) {
    Place.SETTINGS -> settingsTitle(app, place.id) ?: "Settings"
    Place.START -> if (place.tab == Tabs.CHAT) "New chat" else tabName(place.tab)
    else -> place.title.ifBlank { tabName(place.tab) }
}

fun tabName(tab: String) = when (tab) {
    Tabs.CODE -> "Code"
    Tabs.IMAGES -> "Images"
    Tabs.FILES -> "Files"
    Tabs.TASKS -> "Scheduled"
    Tabs.COMPUTER -> "Computer"
    Tabs.MODELS -> "Models"
    else -> "Chat"
}

fun tabIcon(tab: String): ImageVector = when (tab) {
    Tabs.CODE -> Icons.Code
    Tabs.IMAGES -> Icons.Images
    Tabs.FILES -> Icons.Files
    Tabs.TASKS -> Icons.Clock
    Tabs.COMPUTER -> Icons.Computer
    Tabs.MODELS -> Icons.Box
    else -> Icons.Chat
}

/** Two lines fit in it at any size of letters. */
@Composable
private fun headerHeight(): Dp = with(LocalDensity.current) { maxOf(66.dp, Type.title.lineHeight.toDp() + Type.note.lineHeight.toDp() + 12.dp) }

@Composable
private fun HeaderTitle(app: Hub, place: Place, home: Home, large: String?) {
    val frame = LocalFrame.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val name = remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()
    val model = remote?.me?.collectAsStateWithLifecycle()?.value?.model
    val state = when (reach) {
        Reach.LOOKING -> "Connecting"
        Reach.HERE -> model?.name?.let { "${modelName(it)} is running" } ?: model?.id?.let { "${modelName(it)} is running" } ?: "Connected"
        Reach.AWAY -> "Can't be reached"
        Reach.REFUSED -> "Doesn't let this phone in"
        Reach.UNLINKED -> "No longer linked"
    }
    val open: () -> Unit = { app.stage.open { layer -> ComputersSheet(app, layer) } }
    when {
        // How the computer stands is only worth a word when something is not right.
        large != null && reach != Reach.HERE && remote != null && place.kind != Place.SETTINGS && place.tab != Tabs.MODELS -> TwoLines(name, state, reach, open)
        large != null -> Box(Modifier.graphicsLayer { alpha = ((frame.shrunk - 0.5f) * 2f).coerceIn(0f, 1f) }) { TwoLines(large, null) }
        place.kind == Place.SETTINGS -> TwoLines("Settings", settingsTitle(app, place.id))
        place.kind == Place.CHAT -> ChatTitle(app, place, home, if (reachOf(place.id) == Reach.HERE) null else state)
        place.kind == Place.PROJECT -> TwoLines(place.title.ifBlank { "Project" }, home.projects.firstOrNull { it.id == place.id }?.branch ?: name)
        remote == null -> TwoLines(if (place.tab == Tabs.COMPUTER) "Computer" else "", null)
        // The next chat does not need the computer, so it does not matter how that one is.
        place.tab == Tabs.CHAT && sourceNow(place) === app.here -> {}
        place.tab == Tabs.FILES -> TwoLines("Files", if (reach == Reach.HERE) name else state)
        place.tab == Tabs.CHAT -> if (reach != Reach.HERE) TwoLines(name, state, reach)
        else -> TwoLines(if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) name else tabName(place.tab), state, if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) reach else null, open)
    }
}

@Composable
fun reachColor(reach: Reach) = when (reach) {
    Reach.HERE -> look.green
    Reach.LOOKING, Reach.REFUSED -> look.amber
    else -> look.faint
}

@Composable
fun TwoLines(title: String, detail: String?, reach: Reach? = null, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().clip(SmallBox).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 3.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (reach != null) {
            StateSquare(reachColor(reach), reach == Reach.LOOKING)
            Spacer(Modifier.width(7.dp))
        }
        Words(title, Modifier.semantics { heading() }, Type.title, lines = 1)
    }
    if (!detail.isNullOrBlank()) Words(detail, style = Type.note, color = look.soft, lines = 1)
}

@Composable
private fun HeaderActions(app: Hub, place: Place, home: Home) {
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    when {
        place.kind == Place.CHAT -> ChatActions(app, place, home)
        place.kind == Place.SETTINGS -> {}
        place.tab == Tabs.MODELS -> ModelsActions(app)
        if (place.tab == Tabs.CHAT) nothingYet() else !linked -> {}
        place.tab == Tabs.CODE -> CodeActions(app)
        place.tab == Tabs.CHAT -> {
            IconButton(Icons.Search, "Search", { openSearch(app) }, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
            val inside = place.private
            IconButton(
                if (inside) Icons.Cross else Icons.Private, if (inside) "Leave the private chat" else "Private chat",
                { if (inside) app.endPrivate(place.id) else app.go(Place(Tabs.CHAT, id = Place.PRIVATE)) },
                fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp,
            )
        }
        place.tab == Tabs.IMAGES -> ImagesActions(app)
        place.tab == Tabs.TASKS -> TasksActions(app)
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
    val flat = isFlat
    val call = Call.now?.takeIf { it.place.sameAs(place) }
    val light = callLight(call)
    val barWanted = place.kind != Place.SETTINGS && call == null && !typing && !(frame.reading && place.kind == Place.CHAT) &&
        // Held sideways a phone has little height, and all of it is for reading.
        !((settings.roomyChats || flat) && place.kind == Place.CHAT)
    val bar by animateFloatAsState(if (barWanted) 1f else 0f, spring(0.95f, 700f), label = "bar")
    val page = look.page
    val glow = look.glow
    Column(
        modifier.fillMaxWidth().onSizeChanged { if (!frame.reading) frame.covered = it.height }
            .drawWithContent {
                // The page fades away under the box instead of ending at an edge.
                drawRect(Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.6f to page.copy(alpha = 0.9f), 1f to page, startY = 0f, endY = 30.dp.toPx()))
                if (light > 0.005f) drawRect(Brush.verticalGradient(0f to glow.copy(alpha = 0f), 0.45f to glow.copy(alpha = 0.22f * light), 1f to glow.copy(alpha = 0.75f * light)))
                drawContent()
            }
            .padding(bottom = with(density) { maxOf(nav, ime).toDp() }),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        val chats = place.kind == Place.CHAT || (place.kind == Place.START && (place.tab == Tabs.CHAT || place.tab == Tabs.CODE)) || place.kind == Place.PROJECT
        val images = linked && place.kind == Place.START && place.tab == Tabs.IMAGES
        val box = if (place.kind == Place.START && place.tab == Tabs.CHAT) chats && !nothingYet() else chats && sourceNow(place) != null
        if (flat) {
            // Held sideways there is width to spare and no height: the tabs stand beside the box.
            Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), Arrangement.Center, Alignment.Bottom) {
                val room = 68.dp * tabs.size
                if (bar > 0f) TabBar(app, tabs, place, Modifier.padding(bottom = 5.dp).width(room * bar).graphicsLayer { alpha = bar })
                if (box || images) Column(Modifier.padding(start = 12.dp * bar).weight(1f, fill = false).widthIn(max = 720.dp)) {
                    NeedsYou(app, place, home)
                    if (box) ChatBox(app, place, home) else ImageBox(app)
                }
            }
        } else Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 12.dp)) {
            NeedsYou(app, place, home)
            when {
                box -> ChatBox(app, place, home)
                images -> ImageBox(app)
            }
        }
        if (!flat) Box(Modifier.fillMaxWidth().height(66.dp * bar + 10.dp * (1f - bar)).graphicsLayer { alpha = bar }) {
            if (bar > 0f) TabBar(app, tabs, place, Modifier.align(Alignment.TopCenter).widthIn(max = 480.dp).padding(start = 28.dp, end = 28.dp, top = 14.dp).offset { IntOffset(0, ((1f - bar) * 24.dp.toPx()).roundToInt()) })
        }
    }
}

/** A phone held sideways: wide, and hardly any height. */
val isFlat: Boolean @Composable get() = LocalConfiguration.current.screenHeightDp < 480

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
private fun TabBar(app: Hub, tabs: List<String>, place: Place, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().height(46.dp)) {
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
        Modifier.offset { IntOffset((box.value * slot + (slot - 68.dp.toPx()) / 2).roundToInt(), 0) }
            .size(68.dp, 46.dp).clip(Box14).background(look.raised),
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
                // The sign fills as the box arrives. While a finger slides along the bar, the name stands above it.
                TabSign(tab, close)
                if (i == near && lift > 0.02f) Words(
                    name, Modifier.graphicsLayer {
                        translationX = (box.value - i) * slot
                        translationY = -lift * with(density) { 50.dp.toPx() }
                        alpha = lift.coerceIn(0f, 1f)
                    }, Type.tab,
                )
            }
        }
    }
}

@Composable
private fun TabSign(tab: String, chosen: Float) = Box(Modifier.size(24.dp)) {
    if (chosen < 1f) Sign(tabIcon(tab), Modifier.graphicsLayer { alpha = 1f - chosen }, look.soft, 24.dp)
    if (chosen > 0f) {
        val (whole, cut) = when (tab) {
            Tabs.CODE -> Icons.CodeOn to Icons.CodeCut
            Tabs.IMAGES -> Icons.ImagesOn to Icons.ImagesCut
            Tabs.FILES -> Icons.FilesOn to Icons.FilesCut
            Tabs.TASKS -> Icons.ClockOn to Icons.ClockCut
            Tabs.COMPUTER -> Icons.ComputerOn to Icons.ComputerCut
            Tabs.MODELS -> Icons.BoxOn to Icons.BoxCut
            else -> Icons.ChatOn to Icons.ChatCut
        }
        Box(Modifier.graphicsLayer { alpha = chosen }) {
            Sign(whole, size = 24.dp)
            Sign(cut, color = look.raised, size = 24.dp)
        }
    }
}
