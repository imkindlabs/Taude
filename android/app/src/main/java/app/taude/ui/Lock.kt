// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.app.ActivityManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key as keyOf
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Finger
import app.taude.Hub
import app.taude.TaudeApp
import app.taude.data.Guard
import app.taude.data.Lock
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The app while it is locked: still there, but not drawn, not read out, and closed to fingers and keys. */
@Composable
fun Shut(locked: Boolean, content: @Composable () -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(locked) {
        if (!locked) return@LaunchedEffect
        focus.clearFocus(true)
        keyboard?.hide()
    }
    Box(
        Modifier.fillMaxSize().then(if (locked) Modifier.clearAndSetSemantics {} else Modifier)
            .drawWithContent { if (!locked) drawContent() }
            .focusProperties { onEnter = { if (locked) cancelFocusChange() } }.focusGroup(),
    ) { content() }
}

/** Lies over everything while the app is locked, and clears away once it knows who it is. */
@Composable
fun LockPage(guard: Guard, onBack: () -> Unit) {
    val locked = guard.locked
    val shown = remember { Animatable(if (locked) 1f else 0f) }
    var there by remember { mutableStateOf(locked) }
    if (locked) there = true
    val calm = still
    LaunchedEffect(locked) {
        // At once: what is behind it must not be seen first.
        if (locked) shown.snapTo(1f) else {
            shown.animateTo(0f, tween(if (calm) 120 else 240))
            there = false
        }
    }
    if (!there) return
    val lock = guard.lock.collectAsStateWithLifecycle().value
    val own = remember { Stage() }
    BackHandler(locked) { if (!own.back()) onBack() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = if (locked) 1f else shown.value }.background(look.page).then(
            if (locked) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() } } } else Modifier,
        ),
    ) {
        Staged(own) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = (1f - (if (locked) 1f else shown.value)) * -24.dp.toPx() }.safeDrawingPadding(), Alignment.Center) {
                Box(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) { if (lock != null) Prove(guard, lock, "Taude is locked", locked && !guard.byHand, guard.returns, guard::open) }
            }
        }
    }
}

/** Asks for what opens the app, whatever that is. With [atOnce] the phone asks by itself, and again with every [round]. */
@Composable
fun Prove(guard: Guard, lock: Lock, title: String, atOnce: Boolean, round: Int, onPass: () -> Unit) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    val stage = stage
    val pin = lock.kind == Lock.Kind.PIN
    val screen = lock.kind == Lock.Kind.SCREEN
    val word = if (pin) "PIN" else "password"
    val biometric = remember { Finger.name(context) }
    // Looked at again with every return: a finger may have been added meanwhile.
    val can = remember(round, lock.finger) { lock.finger && Finger.can(context) }
    val holds = remember(round, lock.finger) { can && Finger.holds() }
    fun ask() {
        when {
            !screen -> if (holds) Finger.ask(activity, "Unlock Taude", "Use $word", onPass)
            Finger.hasScreenLock(context) -> Finger.askScreen(activity, "Unlock Taude", onPass)
            else -> {
                // Taking the phone's own lock away already asked for its code; now there is none left to ask for.
                guard.remove()
                (context.applicationContext as TaudeApp).hub.stage.say("Your phone no longer has a screen lock, so Taude's app lock is off")
            }
        }
    }
    LaunchedEffect(atOnce, round) { if (atOnce) ask() }

    var problem by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val wait by produceState(guard.waitMs(), lock.wrong, checking) {
        // The try that is being checked already counts, but nobody waits before it has failed.
        while (!checking) {
            value = guard.waitMs()
            if (value == 0L) break
            delay(250)
        }
    }
    val scope = rememberCoroutineScope()
    val feel = touch
    fun enter(code: String, onWrong: () -> Unit) {
        if (checking || wait > 0) return
        checking = true
        problem = null
        scope.launch {
            val right = guard.isRight(code)
            checking = false
            if (right) {
                // Whoever knows the code may use the new fingerprints from now on.
                if (can && !holds) Finger.make()
                onPass()
            } else {
                feel.no()
                problem = "Incorrect $word"
                onWrong()
            }
        }
    }
    val forgot = @Composable {
        Words("Forgot $word?", Modifier.padding(top = 12.dp).clip(SmallBox).clickable(role = Role.Button) {
            stage.open {
                Question(
                    it, "Forgot your $word?", "It can't be recovered. You can erase Taude on this phone and start again. This permanently deletes the chats, downloaded models, API keys and linked devices on this phone. Chats on your computer are kept.",
                    "Erase Taude", { context.getSystemService(ActivityManager::class.java).clearApplicationUserData() }, warn = true,
                )
            }
        }.padding(14.dp, 12.dp), Type.small, look.soft)
    }
    val note = when {
        wait > 0 -> "Too many attempts. Try again in ${clock(wait)}."
        problem != null -> problem
        can && !holds -> "The ${if (biometric == "face") "face data" else "fingerprints"} on this phone changed. Enter your $word to use ${biometric} unlock again."
        screen -> null
        else -> "Enter your $word"
    }
    val bad = wait > 0 || problem != null
    val heading = @Composable {
        Words(title, Modifier.padding(top = 18.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
        if (note != null) Words(note, Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Type.small, if (bad) look.warn else look.soft, align = TextAlign.Center)
    }
    when (lock.kind) {
        Lock.Kind.SCREEN -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Mascot("sleep", 85.dp)
            heading()
            WideButton("Unlock", { ask() }, Modifier.padding(top = 20.dp))
        }
        Lock.Kind.PIN -> PinPad(
            lock.digits, { code, onWrong -> enter(code, onWrong) }, enabled = wait == 0L && !checking, working = checking,
            corner = if (holds) Corner(if (biometric == "face") Icons.Face else Icons.Finger, "Use $biometric", { ask() }) else null,
            onType = { problem = null }, bat = true, above = heading, below = forgot,
        )
        Lock.Kind.PASSWORD -> Column(Modifier.widthIn(max = 360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val text = rememberTextFieldState()
            val focus = remember { FocusRequester() }
            fun go() { if (text.text.isNotEmpty()) enter(text.text.toString()) { text.clearText() } }
            LaunchedEffect(Unit) { if (!atOnce || !holds) focus.requestFocus() }
            LaunchedEffect(text.text.isEmpty()) { if (text.text.isNotEmpty()) problem = null }
            if (roomy()) Mascot("sleep", 85.dp)
            heading()
            Row(Modifier.padding(top = 18.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Field(text, "Password", Modifier.weight(1f).focusRequester(focus), secret = true, options = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), onDone = { go() })
                if (holds) IconButton(if (biometric == "face") Icons.Face else Icons.Finger, "Use $biometric", { ask() }, fill = look.raised, size = 48.dp)
            }
            WideButton("Unlock", { go() }, Modifier.padding(top = 8.dp).fillMaxWidth(), Look3.MAIN, text.text.isNotEmpty() && wait == 0L && !checking)
            forgot()
        }
    }
}

private fun clock(ms: Long): String = ((ms + 999) / 1000).let { "%d:%02d".format(Locale.ROOT, it / 60, it % 60) }

/** A phone on its side has no room for the bat. */
@Composable
private fun roomy(): Boolean = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } > 620.dp

/** The key beside the zero. */
class Corner(val icon: ImageVector, val name: String, val onClick: () -> Unit)

/** Keys to enter a PIN with. The last digit sends it; [onCode] says through its second argument when it was wrong. */
@Composable
fun PinPad(
    digits: Int,
    onCode: (String, onWrong: () -> Unit) -> Unit,
    enabled: Boolean = true,
    working: Boolean = false,
    corner: Corner? = null,
    onType: () -> Unit = {},
    bat: Boolean = false,
    above: @Composable () -> Unit,
    below: @Composable () -> Unit = {},
) {
    var typed by remember(digits) { mutableStateOf("") }
    val feel = touch
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    val calm = still
    fun type(digit: Char) {
        if (!enabled || typed.length >= digits) return
        feel.tick()
        onType()
        typed += digit
        if (typed.length == digits) onCode(typed) {
            scope.launch {
                if (!calm) shake.animateTo(0f, keyframes { durationMillis = 320; -10f at 50; 9f at 120; -6f at 190; 3f at 260 })
                typed = ""
            }
        }
    }
    fun erase() { if (typed.isNotEmpty() && enabled) { feel.tick(); typed = typed.dropLast(1) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val head = @Composable { modifier: Modifier ->
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            if (bat && roomy()) Mascot("sleep", 85.dp)
            above()
            Row(
                Modifier.padding(top = 20.dp).graphicsLayer { translationX = shake.value.dp.toPx() }
                    .clearAndSetSemantics { contentDescription = "${typed.length} of $digits digits entered" },
                Arrangement.spacedBy(12.dp),
            ) {
                repeat(digits) { at ->
                    val fill by animateColorAsState(if (at < typed.length) look.ink else look.pressed, tween(90), label = "digit")
                    Box(Modifier.size(14.dp).graphicsLayer { alpha = if (working) 0.5f else 1f }.clip(RoundedCornerShape(4.dp)).background(fill))
                }
            }
        }
    }
    val keys = @Composable { modifier: Modifier ->
        Column(modifier.widthIn(max = 300.dp).dim(enabled || working, 0.4f), Arrangement.spacedBy(8.dp)) {
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        val place = Modifier.weight(1f).height(if (roomy()) 60.dp else 52.dp)
                        when (key) {
                            ' ' -> if (corner != null) PadKey(place, corner.name, corner.onClick, plain = true) { Sign(corner.icon, size = 26.dp) } else Box(place)
                            '<' -> PadKey(place, "Delete", { erase() }, plain = true) { Sign(Icons.Backspace, size = 24.dp) }
                            else -> PadKey(place, null, { type(key) }) { Words(key.toString(), style = Type.head.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium)) }
                        }
                    }
                }
            }
        }
    }
    val real = Modifier.focusRequester(focus).onPreviewKeyEvent { event ->
        // A phone can have a real keyboard, too.
        val digit = event.nativeKeyEvent.let { it.number.takeIf { number -> number in '0'..'9' } ?: it.displayLabel.takeIf { label -> label in '0'..'9' } }
        when {
            digit == null && event.keyOf != Key.Backspace -> false
            event.type != KeyEventType.KeyDown -> true
            digit != null -> { type(digit); true }
            else -> { erase(); true }
        }
    }.focusable()
    if (roomy()) Column(real, horizontalAlignment = Alignment.CenterHorizontally) {
        head(Modifier)
        keys(Modifier.padding(top = 28.dp))
        below()
    } else Row(real, Arrangement.spacedBy(40.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f, fill = false).widthIn(max = 320.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            head(Modifier)
            below()
        }
        keys(Modifier.width(280.dp))
    }
}

@Composable
private fun PadKey(modifier: Modifier, name: String?, onClick: () -> Unit, plain: Boolean = false, content: @Composable () -> Unit) = Box(
    modifier.clip(SmallBox).background(if (plain) Color.Transparent else look.raised).clickable(role = Role.Button, onClick = onClick)
        .then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier),
    Alignment.Center,
) { content() }

/** Chooses a new PIN or password. It is asked for twice, as nobody can look it up later. */
@Composable
fun NewCode(app: Hub, layer: Layer, kind: Lock.Kind) {
    val context = LocalContext.current
    val guard = app.guard
    val feel = touch
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    fun done(code: String) {
        val before = guard.lock.value
        scope.launch {
            // On by itself, where the phone can: it is the quicker way in, and has its switch beside this.
            val finger = Finger.can(context) && (before == null || before.kind == Lock.Kind.SCREEN || before.finger) && Finger.make()
            guard.set(kind, code, finger)
            feel.catch()
            layer.close()
            val word = if (kind == Lock.Kind.PIN) "PIN" else "password"
            app.stage.say(if (before == null) "App lock is on" else if (before.kind == kind) "${word.replaceFirstChar(Char::uppercase)} changed" else "Taude now unlocks with a $word")
        }
    }
    if (kind == Lock.Kind.PIN) {
        var digits by remember { mutableIntStateOf(guard.lock.value?.digits?.takeIf { it > 0 } ?: 4) }
        var first by remember { mutableStateOf<String?>(null) }
        var saving by remember { mutableStateOf(false) }
        layer.onBack = { (first != null).also { if (it) first = null } }
        Sheet(layer, "App lock", onBack = if (first != null) ({ first = null }) else null) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).fillMaxWidth().padding(24.dp, 4.dp, 24.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                key(first == null) {
                    PinPad(
                        digits, { code, _ ->
                            when (first) {
                                null -> { first = code; problem = null }
                                code -> { saving = true; done(code) }
                                else -> { feel.no(); first = null; problem = "The PINs don't match. Try again." }
                            }
                        },
                        enabled = !saving, working = saving, onType = { problem = null },
                        above = {
                            Words(if (first == null) "Create a PIN" else "Confirm your PIN", Modifier.padding(top = 14.dp).semantics { heading() }, Type.head)
                            Words(problem ?: if (first == null) "You will need it to open Taude" else "Enter the same PIN again", Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Type.small, if (problem != null) look.warn else look.soft, align = TextAlign.Center)
                        },
                        below = {
                            if (first == null) Words("Use ${if (digits == 4) 6 else 4} digits", Modifier.padding(top = 12.dp).clip(SmallBox).clickable(role = Role.Button) { digits = if (digits == 4) 6 else 4 }.padding(14.dp, 12.dp), Type.button, look.blue)
                        },
                    )
                }
            }
            SheetEnd()
        }
        return
    }
    val one = rememberTextFieldState()
    val two = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    fun go() {
        when {
            one.text.length < Lock.SHORTEST_PASSWORD -> problem = "Use at least ${Lock.SHORTEST_PASSWORD} characters."
            !one.text.contentEquals(two.text) -> { feel.no(); problem = "The passwords don't match." }
            else -> done(one.text.toString())
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(one.text.toString(), two.text.toString()) { problem = null }
    Sheet(layer, "App lock") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
            Words("Create a password", Modifier.padding(top = 8.dp).semantics { heading() }, Type.head)
            Words(problem ?: "At least ${Lock.SHORTEST_PASSWORD} characters. You will need it to open Taude.", Modifier.padding(bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Type.small, if (problem != null) look.warn else look.soft)
            fun keys(action: ImeAction) = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = action)
            Field(one, "New password", Modifier.fillMaxWidth().focusRequester(focus), secret = true, options = keys(ImeAction.Next), onDone = { next.requestFocus() })
            Field(two, "Repeat password", Modifier.fillMaxWidth().focusRequester(next), secret = true, options = keys(ImeAction.Done), onDone = { go() })
            WideButton("Save", { go() }, Modifier.fillMaxWidth(), Look3.MAIN, one.text.isNotEmpty() && two.text.isNotEmpty())
        }
        SheetEnd()
    }
}

private fun kindName(kind: Lock.Kind) = when (kind) {
    Lock.Kind.SCREEN -> "Screen lock"
    Lock.Kind.PIN -> "PIN"
    Lock.Kind.PASSWORD -> "Password"
}

/** What the settings say about it. */
@Composable
fun lockWords(app: Hub): String = app.guard.lock.collectAsStateWithLifecycle().value?.let { kindName(it.kind) } ?: "Off"

private val AFTER = listOf(0 to "Immediately", 60 to "After 1 minute", 300 to "After 5 minutes", 3600 to "After 1 hour", 18_000 to "After 5 hours", Lock.NEVER to "Off")

@Composable
fun AppLockPage(app: Hub) {
    val context = LocalContext.current
    val guard = app.guard
    val feel = touch
    val lock = guard.lock.collectAsStateWithLifecycle().value
    // Nobody takes the lock away from an app that was handed to them open.
    var proven by remember { mutableStateOf(lock == null) }
    if (lock != null && !proven) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) { Prove(guard, lock, "Confirm it's you", !guard.locked, 0) { proven = true } }
        return
    }
    fun choose() = app.stage.open { layer ->
        Sheet(layer, "Unlock with") {
            Column(Modifier.padding(horizontal = 12.dp)) {
                Group {
                    val can = remember { Finger.hasScreenLock(context) }
                    fun pick(kind: Lock.Kind) { layer.close(); app.stage.open { NewCode(app, it, kind) } }
                    val tick = @Composable { kind: Lock.Kind -> if (lock?.kind == kind) Sign(Icons.Tick, Modifier.semantics { contentDescription = "Selected" }, look.blue, 18.dp) else Sign(Icons.ChevronRight, color = look.faint, size = 18.dp) }
                    Line("PIN", detail = "4 or 6 digits, only for Taude", icon = Icons.Keypad, onClick = { pick(Lock.Kind.PIN) }, end = { tick(Lock.Kind.PIN) })
                    Line("Password", detail = "Letters, numbers and symbols, only for Taude", icon = Icons.Key, onClick = { pick(Lock.Kind.PASSWORD) }, end = { tick(Lock.Kind.PASSWORD) })
                    Line("Screen lock", detail = if (can) "The same fingerprint, face or PIN that unlocks your phone" else "Set a screen lock on your phone first", icon = Icons.Phone, enabled = can, onClick = {
                        layer.close()
                        // It has to work before it is relied on.
                        if (lock?.kind != Lock.Kind.SCREEN) Finger.askScreen(context as FragmentActivity, "Confirm your screen lock") { guard.setScreen(); app.stage.say(if (lock == null) "App lock is on" else "Taude now unlocks with your screen lock") }
                    }, end = { tick(Lock.Kind.SCREEN) })
                }
            }
            SheetEnd()
        }
    }
    Group(note = if (lock == null) "Asks for a PIN, a password or your fingerprint when you open Taude." else "Notifications hide their content while app lock is on.") {
        SwitchLine("App lock", lock != null, { on -> if (on) choose() else guard.remove() }, icon = Icons.Lock)
        if (lock != null) Line("Unlock with", icon = Icons.Keypad, value = kindName(lock.kind), onClick = { choose() })
    }
    if (lock == null) return
    if (lock.kind != Lock.Kind.SCREEN) {
        val biometric = remember { Finger.name(context) }
        val can = remember { Finger.can(context) }
        Group {
            SwitchLine(
                if (biometric == "face") "Face unlock" else "Fingerprint", lock.finger && can,
                { on -> if (!on || Finger.make()) guard.change { it.copy(finger = on) } else app.stage.say("Your phone couldn't set this up. Try again.") },
                if (can) "Use it instead of your ${if (lock.kind == Lock.Kind.PIN) "PIN" else "password"}" else "Not set up on this phone", Icons.Finger, can,
            )
            Line(if (lock.kind == Lock.Kind.PIN) "Change PIN" else "Change password", icon = Icons.Pencil, onClick = { app.stage.open { NewCode(app, it, lock.kind) } })
        }
    }
    Group {
        val box = rememberAnchor()
        Line("Auto-lock", detail = "When you leave Taude", icon = Icons.Clock, value = AFTER.firstOrNull { it.first == lock.after }?.second ?: "After ${lock.after / 60} minutes", modifier = Modifier.anchor(box), onClick = {
            app.stage.open { layer ->
                Window(layer, box.bounds, 220.dp, "Auto-lock") {
                    AFTER.forEach { (after, name) -> WindowRow(name, { feel.tick(); guard.change { it.copy(after = after) }; layer.close() }, chosen = lock.after == after) }
                }
            }
        })
        SwitchLine("Hide in recent apps", lock.hide, { on -> guard.change { it.copy(hide = on) } }, if (Build.VERSION.SDK_INT >= 33) "Shows an empty preview of Taude there" else "Shows an empty preview of Taude there and blocks screenshots", Icons.Square)
    }
    Group { Line("Lock now", icon = Icons.Lock, value = "", onClick = { guard.shut() }) }
}
