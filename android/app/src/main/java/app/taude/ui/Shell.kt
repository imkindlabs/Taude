// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.snap
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Fallen
import app.taude.Hub
import app.taude.data.Here
import app.taude.data.Home
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.Row as Chat
import app.taude.data.Source
import app.taude.data.Tabs
import app.taude.line.NotLinked
import app.taude.line.NotReached
import app.taude.nav.Place
import app.taude.nav.Places
import java.io.IOException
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

    /** The large name of the page that is open. Every page keeps its own, as it keeps how far it was moved. */
    var title by mutableStateOf(Title())

    /** Where the header has room for a name: how far from the left, and how wide. */
    var nameAt by mutableFloatStateOf(0f)
    var nameRoom by mutableIntStateOf(0)

    /** How much of a page's end lies under the box and the bar. */
    var covered by mutableIntStateOf(0)

    /** Goes up with every wish to write. */
    var wishes by mutableIntStateOf(0)
        private set
    private var wishedAt = 0L

    /** Asks the message box for the keyboard. Its page may still be on the way there. */
    fun write() {
        wishedAt = SystemClock.uptimeMillis()
        wishes++
    }

    /** Whether the box that asks this is meant. A page opened later is not, and only one box takes it. */
    fun mayWrite(): Boolean = (SystemClock.uptimeMillis() - wishedAt < 1_500).also { wishedAt = 0 }
}

/** The large name over a page. [shrunk] is 0 in full, and 1 when it went into the header because the page was moved up. */
@Stable
class Title(at: Float = 0f) {
    var shrunk by mutableFloatStateOf(at)

    companion object {
        val Saver = androidx.compose.runtime.saveable.Saver<Title, Float>({ if (it.shrunk > 0.5f) 1f else 0f }, { Title(it) })
    }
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

/** What the pages and everything that opens over them share. It stands around both, or a sheet would talk to nobody. */
@Composable
fun Framed(app: Hub, content: @Composable () -> Unit) {
    val settings by app.settings.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalFrame provides remember { Frame() }, LocalReading provides Reading(settings.wrapCode, settings.codeSize), content = content)
}

@Composable
fun TaudeScreen(app: Hub) {
    val places by app.places.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val frame = LocalFrame.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val home = homeNow()
    KeepTime()

    val linked = remote != null
    val tabs = remember(settings.tabs) { Tabs.usable(settings.tabs) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val fall = app.fallen.last ?: return@LaunchedEffect
        app.stage.say("Taude closed unexpectedly.", "Copy details") { copyText(context, Fallen.report(fall)) }
        delay(Fallen.SOON_MS)
        app.fallen.forget()
    }
    val arrivals by app.arrivals.collectAsStateWithLifecycle()
    LaunchedEffect(arrivals) { if (frame.menu.open) frame.menu.set(false) }
    LaunchedEffect(places.now) {
        frame.reading = false
        // Going somewhere is for looking around; a tap on the box brings the keyboard back.
        focus.clearFocus()
        // A call belongs to the chat it is in, and nobody should be heard after walking away from it.
        Call.now?.let { if (!it.place.sameAs(places.now)) it.finish() }
        if (frame.menu.open) frame.menu.set(false)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(look.ground)) {
        val wide = maxWidth >= 720.dp
        val camera = with(LocalDensity.current) { besides(WindowInsetsSides.Left).getLeft(this, LayoutDirection.Ltr).toDp() }
        val menuWidth = (if (wide) 340.dp else minOf(340.dp, maxWidth - 48.dp)) + camera
        val menuPx = with(LocalDensity.current) { menuWidth.toPx() }
        // Asked for only once when it begins and once when it is over. Where the menu is in between is a matter of drawing.
        val inSight by remember { derivedStateOf { frame.menu.at.value > 0f } }
        // Its rows are made ready before it is wanted, so that it comes at once.
        var made by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(900)
            made = true
        }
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
            // Between a keyboard and a header nothing is left of a phone held sideways.
            val density = LocalDensity.current
            val typing = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
            val head = animateFloatAsState(if (isFlat && typing) 0f else 1f, spring(1f, 700f), label = "head")
            val rail = hasRail
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(besides(WindowInsetsSides.Left)).padding(start = if (rail) RAIL else 0.dp)) {
                val reading = Speaker.reading
                val reads = reading?.view?.collectAsStateWithLifecycle()?.value?.pieces?.isNotEmpty() == true
                var last by remember { mutableStateOf(reading) }
                if (reads) last = reading
                val bar = animateFloatAsState(if (reads) 1f else 0f, spring(1f, 700f), label = "reading")
                Pages(app, places, tabs, enabled = !app.stage.covered && !inSight) { place -> PageFrame(app, place, home, head, bar) }
                val large = largeName(app, places.now, home, linked, remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()).takeIf { !isFlat }
                val headed by remember { derivedStateOf { head.value > 0f } }
                if (headed) Box(Modifier.graphicsLayer { alpha = head.value; translationY = (head.value - 1f) * size.height }) { Header(app, places, tabs, home, large, onMenu = toggle) }
                // Between the header and the page, on the same ground. It goes along to every page.
                val barred by remember { derivedStateOf { bar.value > 0f } }
                if (barred) last?.let { one ->
                    val above = headerHeight()
                    ReadingBar(app, one, Modifier.graphicsLayer {
                        translationY = above.toPx() * head.value - READING.toPx() * (1f - bar.value) * 0.4f
                        alpha = bar.value
                    })
                }
                Bottom(app, places.now, tabs, home, Modifier.align(Alignment.BottomCenter))
            }
            if (rail) Rail(app, tabs, places.now)
            if (inSight) Box(
                Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.55f * frame.menu.at.value) }
                    .pointerInput(Unit) { detectTapGestures { shut() } }
                    .semantics { contentDescription = "Close the menu"; role = Role.Button; onClick { shut(); true } },
            )
            // Comes in over the page, which stays where it is.
            val side = RoundedCornerShape(topEnd = corners.menu, bottomEnd = corners.menu)
            if (made || inSight) Box(
                Modifier.width(menuWidth).fillMaxHeight().layout { item, room ->
                    val sheet = item.measure(room)
                    layout(sheet.width, sheet.height) {
                        // Out of sight it is not there for a screen reader either.
                        if (frame.menu.at.value > 0f) sheet.placeWithLayer(0, 0) { translationX = (frame.menu.at.value - 1f) * sheet.width }
                    }
                }.clip(side).background(look.line).padding(end = 1.dp).clip(side).background(look.page).pointerInput(Unit) { detectTapGestures {} },
            ) { SideMenu(home, places, onClose = shut) }
        }
        BackHandler(frame.menu.open) { shut() }
        BackHandler(app.stage.covered) { app.stage.back() }
    }
}


// --- Pages -------------------------------------------------------------------------------------------

private data class Shown(val place: Place, val at: Int) {
    val key get() = "${place.tab}/${place.kind}/${place.id}"
}

@Composable
private fun Pages(app: Hub, places: Places, tabs: List<String>, enabled: Boolean, page: @Composable AnimatedVisibilityScope.(Place) -> Unit) {
    val now = Shown(places.now.copy(title = ""), places.at)
    val state = remember { SeekableTransitionState(now) }
    val scope = rememberCoroutineScope()
    val kept = rememberSaveableStateHolder()
    val bar by rememberUpdatedState(tabs)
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
        transitionSpec = { move(calm, bar) },
        contentKey = { it.key },
    ) { shown ->
        kept.SaveableStateProvider(shown.key) { page(shown.place) }
    }
}

/**
 * Pages lie on each other in the order they were opened, and only the upper one changes. Two that fade at once
 * would let the dark ground through half way. What is opened out of a page comes from the side; pages next to
 * each other, such as two tabs or two chats, simply change.
 */
private fun AnimatedContentTransitionScope<Shown>.move(calm: Boolean, tabs: List<String>): ContentTransform {
    val from = initialState
    val to = targetState
    val back = to.at < from.at
    val slide = spring<IntOffset>(1f, 480f, IntOffset(1, 1))
    val beside = from.place.tab != to.place.tab && from.place.tab in tabs && to.place.tab in tabs || from.place.kind == to.place.kind && to.place.kind != Place.SETTINGS
    val fade = if (calm) 120 else 170
    val change = when {
        calm || beside -> if (back) EnterTransition.None togetherWith fadeOut(tween(fade)) else fadeIn(tween(fade)) togetherWith fadeOut(snap(fade))
        back -> (slideInHorizontally(slide) { -it / 4 } + fadeIn(tween(200), 0.6f)) togetherWith slideOutHorizontally(slide) { it }
        else -> slideInHorizontally(slide) { it } togetherWith (slideOutHorizontally(slide) { -it / 4 } + fadeOut(tween(200), 0.6f))
    }
    change.targetContentZIndex = to.at.toFloat()
    return change using SizeTransform(clip = false)
}

/**
 * One page with its large name over it. Moving the page up takes the name along into the header. The page is as
 * high as it will ever be from the start: it is only put elsewhere, never measured again on the way.
 */
@Composable
private fun AnimatedVisibilityScope.PageFrame(app: Hub, place: Place, home: Home, head: State<Float>, bar: State<Float>) {
    val frame = LocalFrame.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val name = largeName(app, place, home, remote != null, remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()).takeIf { !isFlat }
    val title = rememberSaveable(saver = Title.Saver) { Title() }
    val chosen = transition.targetState == EnterExitState.Visible
    if (chosen) SideEffect { frame.title = title }
    // With another computer, or none, it is another page: that one begins at its top.
    var whose by rememberSaveable { mutableStateOf(remote?.id) }
    if (whose != remote?.id) SideEffect { whose = remote?.id; title.shrunk = 0f }
    var last by remember { mutableStateOf(name) }
    if (name != null) last = name
    val there = animateFloatAsState(if (name != null) 1f else 0f, spring(1f, 600f), label = "large")
    val tall = LARGE * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val header = headerHeight()
    val pull = remember { Pull() }
    val source = remote.takeIf { place.kind != Place.SETTINGS && place.tab != Tabs.MODELS }
    Layout(
        {
            Box { if (source != null) PullScene(pull, source.computer.collectAsStateWithLifecycle().value.name) }
            // A page with too little on it to scroll can still be pulled.
            val moves = if (name != null) Modifier.nestedScroll(shrinking(title, tall, pull, source)).scrollable(rememberScrollableState { 0f }, Orientation.Vertical) else Modifier
            Box(moves.clip(topped(corners.page)).background(look.page).windowInsetsPadding(besides(WindowInsetsSides.Right)), propagateMinConstraints = true) { PageBody(app, place, home) }
            last?.let { LargeName(it, title, there, chosen, header, bar, tall, inHeader = nameGoesUp(app, place)) }
        },
        Modifier.fillMaxSize().background(look.ground),
    ) { parts, room ->
        val top = (header.toPx() * head.value + READING.toPx() * bar.value).roundToInt()
        val scene = parts[0].measure(Constraints(maxWidth = room.maxWidth))
        val page = parts[1].measure(Constraints.fixed(room.maxWidth, (room.maxHeight - top).coerceAtLeast(0)))
        val words = parts.getOrNull(2)?.measure(room.copy(minWidth = 0, minHeight = 0))
        layout(room.maxWidth, room.maxHeight) {
            val edge = top + (tall.toPx() * there.value * (1f - title.shrunk) + pull.by).roundToInt()
            // It hangs under the header while the page uncovers it.
            scene.placeWithLayer(0, edge - pull.by.roundToInt())
            page.placeWithLayer(0, edge)
            words?.place(0, top)
        }
    }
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
        place.tab == Tabs.IMAGES && paints(app) -> ImagesPage(app)
        place.tab != Tabs.CHAT && !linked -> NeedsComputer(app, place.tab)
        place.tab == Tabs.CODE -> CodePage(app, home, place)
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
        Mascot("idle", 85.dp, Modifier.align(Alignment.TopCenter).offset(y = top), restAfterMs = 20_000, turns = true)
    }
}

/** His evil side sleeps and remembers nothing, and what a private chat is in two sentences. */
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
        if (room > 300.dp) Mascot("nap", 85.dp, Modifier.padding(bottom = 22.dp), evil = true, restAfterMs = 20_000, after = "idle", turns = true)
        Words("Private chat", Modifier.uncovered().semantics { heading() }, Type.head, align = TextAlign.Center)
        Words("Not saved${if (linked) " on this phone or on ${app.worker()}" else ""}. Deleted when you close it or 30 minutes after you leave.", Modifier.padding(top = 8.dp), Type.small, look.soft, align = TextAlign.Center)
        // The one thing private can't mean here, said before anything is typed.
        if (choice.away) Words("${choice.name} runs on the provider's servers, which still receive your messages.", Modifier.padding(top = 12.dp), Type.small, look.amber, align = TextAlign.Center)
    }
}

// --- The header --------------------------------------------------------------------------------------

/** Pages that are a place of their own say their name in large letters over the page. A chat has its own name in the header. */
private fun largeName(app: Hub, place: Place, home: Home, linked: Boolean, computer: String): String? = when {
    place.kind == Place.SETTINGS -> settingsTitle(app, place.id) ?: "Settings"
    place.kind == Place.PROJECT -> home.projects.firstOrNull { it.id == place.id }?.name ?: place.title.ifBlank { "Project" }
    place.kind != Place.START || place.tab == Tabs.CHAT -> null
    // This page is about one computer, so it bears its name.
    place.tab == Tabs.COMPUTER -> computer.ifBlank { tabName(place.tab) }
    else -> tabName(place.tab)
}

private val LARGE = 54.dp

/** Whether the header has room for the page's name. How a computer stands is worth more when something is not right. */
@Composable
private fun nameGoesUp(app: Hub, place: Place) =
    place.kind == Place.SETTINGS || place.tab == Tabs.MODELS || app.remote.collectAsStateWithLifecycle().value == null || reachNow() == Reach.HERE

/**
 * One and the same word all the way: large over the page, and on its way up it gets smaller and goes to its place
 * beside the buttons. Letters that are set for moving keep their shape and distance at every size in between.
 */
@Composable
private fun LargeName(name: String, title: Title, there: State<Float>, chosen: Boolean, header: Dp, bar: State<Float>, tall: Dp, inHeader: Boolean) {
    val frame = LocalFrame.current
    val small = Type.title.fontSize.value / Type.big.fontSize.value
    // In the header there is only one name at a time, also while pages change.
    val alone = animateFloatAsState(if (chosen) 1f else 0f, tween(if (chosen) 160 else 80), label = "alone")
    val room = with(LocalDensity.current) { if (inHeader && frame.nameRoom > 0) (frame.nameRoom / small).toDp() else Dp.Infinity }
    Words(
        name,
        Modifier.semantics { heading() }.graphicsLayer {
            val up = title.shrunk
            transformOrigin = TransformOrigin(0f, 0.5f)
            if (inHeader) {
                // Sideways it hurries, to be past the button before it is as high as that.
                val aside = 1f - (1f - up) * (1f - up)
                val size = 1f + (small - 1f) * up
                scaleX = size
                scaleY = size
                translationX = 20.dp.toPx() + (frame.nameAt - 20.dp.toPx()) * aside
                alpha = there.value * (1f + (alone.value - 1f) * up)
            } else {
                translationX = 20.dp.toPx()
                alpha = there.value * (1f - up * 1.6f).coerceIn(0f, 1f)
            }
            // Its middle goes from the middle of its own line to that of the header.
            val low = tall.toPx() - 10.dp.toPx() - Type.big.lineHeight.toPx() / 2
            translationY = low + (-header.toPx() / 2 - READING.toPx() * bar.value - low) * up - this.size.height / 2
        }.padding(end = 40.dp).widthIn(max = room),
        Type.big.copy(textMotion = TextMotion.Animated), lines = 1,
    )
}

/** What is wrong with [computer] right now, or nothing. What is open is fetched anew. */
private suspend fun askAgain(app: Hub, computer: Remote): String? {
    val name = computer.computer.value.name
    app.nudge()
    return try {
        computer.refreshMe()
        // The other pages look by themselves every few seconds.
        Filed.asked++
        runCatching { computer.refreshModels() }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        null
    } catch (_: NotReached) {
        "$name isn't responding"
    } catch (_: NotLinked) {
        "This phone is no longer linked to $name"
    } catch (_: IOException) {
        "$name rejected this phone"
    }
}

/** Moving the page up first takes the large name away; it comes back at the very top. Further down asks the computer [of] this page again. */
@Composable
private fun shrinking(title: Title, high: Dp, pull: Pull, of: Remote?): NestedScrollConnection {
    val tall = with(LocalDensity.current) { high.toPx() }
    val room = with(LocalDensity.current) { PULL.toPx() }
    val scope = rememberCoroutineScope()
    val app = hub
    val touch = touch
    return remember(title, tall, room, of, touch) {
        object : NestedScrollConnection {
            fun move(by: Float): Offset {
                val before = title.shrunk
                val next = (before - by / tall).coerceIn(0f, 1f)
                if (next == before) return Offset.Zero
                title.shrunk = next
                return Offset(0f, (before - next) * tall)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0) return Offset.Zero
                val back = pull.drag(available.y, room) {}
                return Offset(0f, back) + move(available.y - back)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0) return Offset.Zero
                val moved = move(available.y)
                val left = available.y - moved.y
                return if (left <= 0 || of == null || source != NestedScrollSource.UserInput) moved else moved + Offset(0f, pull.drag(left, room, touch::tick))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (of == null || pull.by == 0f || pull.now != Pull.Now.FREE) return Velocity.Zero
                pull.release(room, scope) { askAgain(app, of) }
                return available
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val at = title.shrunk
                if (at > 0f && at < 1f) animate(at, if (at > 0.5f) 1f else 0f, animationSpec = spring(1f, 500f, 0.001f)) { now, _ -> title.shrunk = now }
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
    Row(Modifier.fillMaxSize().anchor(here).windowInsetsPadding(besides(WindowInsetsSides.Right)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        // A main page has the menu, and what is opened out of one has the way back. A chat has both:
        // the menu is where the other chats are, as the list is for a session.
        val inside = places.now.kind != Place.START || places.now.tab !in tabs
        val chat = places.now.kind == Place.CHAT && places.now.tab == Tabs.CHAT
        Pill(Modifier) {
            Sliding(!inside || chat) { IconButton(Icons.Menu, "Menu", onMenu, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 23.dp) }
            Sliding(inside && (!chat || places.canGoBack)) { Arrow(app, places, forward = false) { again = it } }
        }
        Spacer(Modifier.width(12.dp))
        val frame = LocalFrame.current
        val calm = still
        // What stands there changes with the page: it comes up quickly instead of jumping.
        val fresh = remember(places.now.copy(title = "")) { Animatable(if (calm) 1f else 0f) }
        LaunchedEffect(fresh) { fresh.animateTo(1f, tween(180)) }
        Box(
            Modifier.weight(1f).onPlaced {
                frame.nameAt = it.positionInRoot().x
                frame.nameRoom = it.size.width
            }.graphicsLayer { alpha = fresh.value },
        ) { HeaderTitle(app, places.now, home, large) }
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
    Window(layer, at.bounds, 272.dp, "Recent pages") {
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
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val name = remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()
    val model = remote?.me?.collectAsStateWithLifecycle()?.value?.model
    val state = when (reach) {
        Reach.HERE -> (model?.name ?: model?.id)?.let { "${modelName(it)} loaded" } ?: reachWords(reach)
        else -> reachWords(reach)
    }
    val open: () -> Unit = { app.stage.open { layer -> ComputersSheet(app, layer) } }
    when {
        large != null && !nameGoesUp(app, place) -> TwoLines(name, state, reach, open)
        // The page's own name comes up here.
        large != null -> {}
        place.kind == Place.SETTINGS -> TwoLines("Settings", settingsTitle(app, place.id))
        place.kind == Place.CHAT -> ChatTitle(app, place, home, if (reachOf(place.id) == Reach.HERE) null else state)
        place.kind == Place.PROJECT -> TwoLines(place.title.ifBlank { "Project" }, home.projects.firstOrNull { it.id == place.id }?.branch ?: name)
        remote == null -> TwoLines(if (place.tab == Tabs.CHAT) "" else tabName(place.tab), null)
        // The next chat does not need the computer, so it does not matter how that one is.
        place.tab == Tabs.CHAT && sourceNow(place) === app.here -> {}
        place.tab == Tabs.FILES -> TwoLines("Files", if (reach == Reach.HERE) name else state)
        place.tab == Tabs.CHAT -> if (reach != Reach.HERE) TwoLines(name, state, reach)
        else -> TwoLines(if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) name else tabName(place.tab), state, if (place.tab == Tabs.CODE || place.tab == Tabs.COMPUTER) reach else null, open)
    }
}

fun reachWords(reach: Reach) = when (reach) {
    Reach.LOOKING -> "Connecting"
    Reach.HERE -> "Connected"
    Reach.AWAY -> "Can't be reached"
    Reach.REFUSED -> "Rejected this phone"
    Reach.UNLINKED -> "No longer linked"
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
    val rail = hasRail
    val call = Call.now?.takeIf { it.place.sameAs(place) }
    val light = callLight(call)
    val barWanted = !rail && place.kind != Place.SETTINGS && call == null && !typing && !(frame.reading && place.kind == Place.CHAT) &&
        // Held sideways a phone has little height, and all of it is for reading.
        !((settings.roomyChats || flat) && place.kind == Place.CHAT)
    val bar = animateFloatAsState(if (barWanted) 1f else 0f, spring(1f, 700f), label = "bar")
    val barThere by remember { derivedStateOf { bar.value > 0f } }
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
            .windowInsetsPadding(besides(WindowInsetsSides.Right)).padding(bottom = with(density) { maxOf(nav, ime).toDp() }),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        val chats = place.kind == Place.CHAT || (place.kind == Place.START && (place.tab == Tabs.CHAT || place.tab == Tabs.CODE)) || place.kind == Place.PROJECT
        val images = place.kind == Place.START && place.tab == Tabs.IMAGES && paints(app)
        val box = if (place.kind == Place.START && place.tab == Tabs.CHAT) chats && !nothingYet() else chats && sourceNow(place) != null
        Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 12.dp)) {
            NeedsYou(app, place, home)
            when {
                box -> ChatBox(app, place, home)
                images -> ImageBox(app)
            }
        }
        Box(
            Modifier.fillMaxWidth().layout { item, room ->
                val row = item.measure(room.copy(minHeight = 0))
                layout(row.width, (10.dp.toPx() + 56.dp.toPx() * bar.value).roundToInt()) {
                    row.placeWithLayer(0, 0) { alpha = bar.value; translationY = (1f - bar.value) * 24.dp.toPx() }
                }
            },
        ) { if (barThere) TabBar(app, tabs, place, Modifier.align(Alignment.TopCenter).widthIn(max = 480.dp).padding(start = 28.dp, end = 28.dp, top = 14.dp).fillMaxWidth().height(46.dp)) }
    }
}

/** A phone held sideways: wide, and hardly any height. */
val isFlat: Boolean @Composable get() = LocalConfiguration.current.screenHeightDp < 480

/** Then the tabs stand on the left, where there is room to spare. Half a screen that is as narrow as it is low has none. */
val hasRail: Boolean @Composable get() = isFlat && LocalConfiguration.current.screenWidthDp >= 560

private val RAIL = 76.dp

/** What the camera or the phone's own buttons take away on one side when it is held sideways. */
@Composable
fun besides(side: WindowInsetsSides) = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(side)

/** The left edge of a phone held sideways: something new on top, the tabs, and the settings under them. */
@Composable
private fun Rail(app: Hub, tabs: List<String>, place: Place) = Column(
    Modifier.windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(besides(WindowInsetsSides.Left)).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        .width(RAIL).fillMaxHeight().padding(bottom = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val frame = LocalFrame.current
    val code = place.tab == Tabs.CODE
    val fresh = Place(if (code) Tabs.CODE else Tabs.CHAT)
    Box(Modifier.height(headerHeight()), Alignment.Center) {
        RailButton(NEW_SIGN, if (code) "New session" else "New chat", look.inkOnInk, look.ink) { if (place.sameAs(fresh)) frame.write() else app.go(fresh) }
    }
    Box(Modifier.weight(1f).padding(vertical = 4.dp)) { TabBar(app, tabs, place, Modifier.width(56.dp).height(52.dp * tabs.size), down = true) }
    val set = place.kind == Place.SETTINGS
    RailButton(SETTINGS_SIGN, "Settings", if (set) look.ink else look.soft, if (set) look.raised else Color.Transparent) { if (!set) app.go(Place(place.tab, Place.SETTINGS)) }
}

@Composable
private fun RailButton(sign: String, name: String, color: Color, fill: Color, onClick: () -> Unit) {
    val touched = remember { MutableInteractionSource() }
    val held by touched.collectIsPressedAsState()
    var played by remember { mutableIntStateOf(0) }
    Box(
        Modifier.size(56.dp, KEY).clip(orRound(16.dp)).background(fill).clickable(touched, null, role = Role.Button) { played++; onClick() }
            .semantics { contentDescription = name },
        Alignment.Center,
    ) { MovingSign(sign, held, played, { 0f }, fill, line = color, high = false) }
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
 * The bar at the bottom, or [down] the left edge. A finger can slide along it: the box follows, the name comes
 * out beside it, and the tab under the finger opens on letting go. Moving far off the bar changes nothing.
 */
@Composable
private fun TabBar(app: Hub, tabs: List<String>, place: Place, modifier: Modifier, down: Boolean = false) = BoxWithConstraints(modifier) {
    val feel = touch
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val frame = LocalFrame.current
    val slot = (if (down) constraints.maxHeight else constraints.maxWidth).toFloat() / tabs.size
    val across = if (down) maxWidth else maxHeight
    val long = with(density) { minOf(slot.toDp(), if (down) 46.dp else 68.dp) }
    fun along(by: Float) = if (down) IntOffset(0, by.roundToInt()) else IntOffset(by.roundToInt(), 0)
    // A page that is not in the bar lights nothing up in it.
    val there = place.tab in tabs && place.kind != Place.SETTINGS
    val chosen = tabs.indexOf(place.tab).coerceAtLeast(0)
    val box = remember { Animatable(chosen.toFloat()) }
    var held by remember { mutableStateOf(false) }
    // The tab under the finger, and the one that was opened last with how often that happened: both move their sign.
    var finger by remember { mutableIntStateOf(-1) }
    var opened by remember { mutableStateOf(chosen to 0) }
    LaunchedEffect(chosen) { if (opened.first != chosen) opened = chosen to opened.second + 1 }
    val lift = animateFloatAsState(if (held) 1f else 0f, spring(0.8f, 600f), label = "lift")
    val lit = animateFloatAsState(if (there || held) 1f else 0f, tween(140), label = "lit")
    val lifted by remember { derivedStateOf { lift.value > 0.02f } }
    LaunchedEffect(chosen, tabs.size, held) { if (!held) box.animateTo(chosen.toFloat(), spring(0.78f, 420f)) }
    val near by remember(tabs.size) { derivedStateOf { box.value.roundToInt().coerceIn(tabs.indices) } }
    val choose by rememberUpdatedState { i: Int ->
        val tab = tabs[i]
        if (tab == place.tab && place.kind == Place.START) frame.write() else app.openTab(tab)
    }
    Box(
        Modifier.offset { along(box.value * slot + (slot - long.toPx()) / 2) }
            .graphicsLayer { alpha = lit.value }.size(if (down) across else long, if (down) long else across).clip(orRound(16.dp)).background(look.raised),
    )
    Box(
        Modifier.fillMaxSize().pointerInput(tabs, slot) {
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                // How far along the bar the finger is, and how far off it.
                fun Offset.along() = if (down) y else x
                fun Offset.across() = if (down) x else y
                var at = first.position
                var sliding = false
                var under = (at.along() / slot).toInt().coerceIn(tabs.indices)
                finger = under
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    at += change.positionChange()
                    if (!sliding && abs((at - first.position).along()) > viewConfiguration.touchSlop) {
                        sliding = true
                        held = true
                    }
                    change.consume()
                    val now = (at.along() / slot).toInt().coerceIn(tabs.indices)
                    if (now != under) {
                        under = now
                        finger = now
                        if (sliding) feel.tick()
                    }
                    if (sliding) scope.launch { box.snapTo((at.along() / slot - 0.5f).coerceIn(0f, tabs.lastIndex.toFloat())) }
                    if (!change.pressed) break
                }
                held = false
                finger = -1
                val kept = at.across() > -56.dp.toPx() && at.across() < (if (down) size.width else size.height) + 56.dp.toPx()
                if (kept) {
                    if (!sliding) feel.tick()
                    opened = under to opened.second + 1
                    choose(under)
                }
            }
        },
    ) {
        tabs.forEachIndexed { i, tab ->
            val name = tabName(tab)
            Box(
                Modifier.offset { along(i * slot) }.size(if (down) across else with(density) { slot.toDp() }, if (down) with(density) { slot.toDp() } else across).semantics {
                    role = Role.Tab
                    selected = there && i == chosen
                    contentDescription = name
                    onClick { choose(i); true }
                },
                Alignment.Center,
            ) {
                // The sign fills as the box arrives. While a finger slides along the bar, the name stands beside it.
                MovingSign(tab, i == finger, if (opened.first == i) opened.second else 0, { (1f - abs(box.value - i)).coerceIn(0f, 1f) * lit.value }, look.raised)
                if (i == near && lifted) Words(
                    name, Modifier.wrapContentWidth(if (down) Alignment.Start else Alignment.CenterHorizontally, unbounded = true).graphicsLayer {
                        val gone = (box.value - i) * slot
                        translationX = if (down) lift.value * (across + 6.dp).toPx() else gone
                        translationY = if (down) gone else -lift.value * 50.dp.toPx()
                        alpha = lift.value.coerceIn(0f, 1f)
                    }.then(if (down) Modifier.boxed(look.window, look.line, Pill).padding(horizontal = 12.dp + corners.ends / 2, vertical = 8.dp) else Modifier), Type.tab, lines = 1,
                )
            }
        }
    }
}
