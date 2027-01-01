// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.taude.Hub
import app.taude.data.Draft
import app.taude.line.Refused
import app.taude.nav.Place
import app.taude.text.Finished
import app.taude.text.LiveWords
import app.taude.text.Sentences
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/**
 * Talking with the model. The computer writes down what is said, the message goes the way every message
 * goes, and the phone reads the answer out while it is written. It listens again once it has finished
 * speaking, so it never hears itself.
 */
@Stable
class Call(private val app: Hub, private val context: Context, start: Place) {
    enum class Phase { LISTEN, THINK, SPEAK }

    /** The chat it is about. A new one gets its place with the first words. */
    var place by mutableStateOf(start)
        private set
    var phase by mutableStateOf(Phase.LISTEN)
        private set
    /** What is being said, as far as it is understood. */
    var words by mutableStateOf("")
        private set
    var loud by mutableFloatStateOf(0f)
        private set
    /** The computer is getting its speech model ready. */
    var warming by mutableStateOf(true)
        private set
    var muted by mutableStateOf(false)
        private set
    /** Answers stay on the screen and are not read out. */
    var silent by mutableStateOf(false)
        private set

    private val began = System.currentTimeMillis()
    private val mouth = Mouth(context, app.scope) { app.readers(it) }
    private var whole: Job? = null
    private var step: Job? = null
    private var away = false
    private var heard = 0

    fun begin() {
        whole = app.scope.launch {
            // The first question to a speech model takes long, so it is asked before anybody speaks.
            launch {
                try {
                    app.remote.value?.hear(wave(ByteArray(RATE)), "audio/wav")
                } catch (no: Refused) {
                    app.stage.say(no.message.orEmpty())
                    return@launch finish(false)
                } catch (_: IOException) {
                }
                warming = false
            }
            if (!mouth.can()) {
                silent = true
                app.stage.say("No voice is installed on this phone, so responses aren't read aloud.")
            }
            while (isActive) {
                if (muted || away) {
                    delay(100)
                    continue
                }
                phase = Phase.LISTEN
                val said = step { listen() }
                words = said.orEmpty()
                if (!said.isNullOrBlank()) step { answer(said) }
                words = ""
            }
        }
    }

    /** One thing after the other; a tap ends the one that goes on without ending the call. */
    private suspend fun <T> step(work: suspend CoroutineScope.() -> T): T? = supervisorScope {
        val job = async(block = work)
        step = job
        try {
            job.await()
        } catch (gone: CancellationException) {
            if (currentCoroutineContext().isActive) null else throw gone
        }
    }

    // --- Listening -----------------------------------------------------------------------------------

    private suspend fun listen(): String? = supervisorScope {
        val sound = ByteArrayOutputStream()
        val end = Finished()
        val live = LiveWords(RATE) { app.remote.value?.hear(wave(it), "audio/wav").orEmpty() }
        var over = false
        val writer = launch(Dispatchers.Default) {
            var last = 0L
            while (isActive && !over) {
                delay(80)
                if (!end.talking) continue
                val said = sound.toByteArray()
                val fresh = said.size - live.heard
                // In every pause at once, so the words are there when the pause turns out to be the end.
                val due = if (end.quiet in 300..900) fresh > RATE / 2 else fresh > RATE * 2 && System.currentTimeMillis() - last > 400
                if (!due) continue
                try {
                    live.look(said)
                    withContext(Dispatchers.Main) { words = live.words }
                } catch (_: IOException) {
                    // Asked again at the end.
                }
                last = System.currentTimeMillis()
            }
        }
        // The half second before the first word belongs to it.
        val before = ArrayDeque<ByteArray>()
        val file = if (heard == 0) "say.wav" else "say${heard + 1}.wav"
        val free = withContext(Dispatchers.IO) {
            listenIn(context, file) { raw, volume ->
                val done = end.heard(volume, 1000 / PIECES)
                if (end.talking) {
                    before.forEach { sound.write(it, 0, it.size) }
                    before.clear()
                    sound.write(raw, 0, raw.size)
                } else {
                    before.addLast(raw)
                    if (before.size > PIECES * 2 / 3) before.removeFirst()
                }
                withContext(Dispatchers.Main) { loud = loudness(volume) }
                !done && sound.size() < RATE * 2 * MOST_SECONDS
            }
        }
        over = true
        loud = 0f
        if (!free) {
            writer.cancel()
            app.stage.say("The microphone is in use.")
            muted = true
            return@supervisorScope null
        }
        heard++
        phase = Phase.THINK
        writer.join()
        try {
            live.finish(sound.toByteArray())
        } catch (no: IOException) {
            app.stage.say(no.message ?: "${app.worker(true)} can't be reached.")
            muted = true
            live.words
        }
    }

    // --- Answering -----------------------------------------------------------------------------------

    private suspend fun answer(said: String) {
        phase = Phase.THINK
        var mine = ""
        val thread = app.send(place, atOnce = true) { turn ->
            mine = turn.messageId
            turn.copy(text = listOf(turn.text, said).filter(String::isNotBlank).joinToString(" "), spoken = true)
        }
        place = app.places.value.now
        words = ""
        val source = app.sourceOf(thread) ?: return
        // The answer will be in the language of the question, and the computer may be back by now.
        if (!silent) mouth.can(said)
        val sentences = Sentences("The code is in the chat.")
        var asked = false
        combine(source.talk(thread), app.outgoing) { talk, going -> talk to going.firstOrNull { it.turn.messageId == mine }?.problem }.first { (talk, problem) ->
            if (problem != null) {
                // The chat shows what is wrong and a way to try again.
                muted = true
                return@first true
            }
            val at = talk.messages.indexOfFirst { it.id == mine }
            val reply = if (at < 0) null else talk.messages.drop(at + 1).lastOrNull { !it.mine }
            val done = reply != null && !reply.running && talk.run == null
            if (reply != null) sentences.next(reply.text, done).forEach(::say)
            val ask = talk.asking()
            if (ask != null && !asked) say("I need your input. The question is on your phone.")
            asked = ask != null
            done || talk.deleted
        }
        if (!silent) mouth.quiet()
    }

    private fun say(text: String) {
        if (silent) return
        phase = Phase.SPEAK
        mouth.say(text)
    }

    // --- What a hand can do --------------------------------------------------------------------------

    /** The large button: cuts in while an answer goes on, and else closes or opens the microphone. */
    fun tap() {
        if (phase == Phase.LISTEN || muted) return mute(!muted)
        mouth.stop()
        val thread = place.id
        app.sourceOf(thread)?.talk(thread)?.value?.run?.let { run -> app.act { app.sourceOf(thread)?.stop(thread, run) } }
        step?.cancel()
    }

    private fun mute(on: Boolean) {
        muted = on
        loud = 0f
        if (on && phase == Phase.LISTEN) step?.cancel()
    }

    fun hush(on: Boolean) {
        silent = on
        if (on) mouth.stop()
    }

    /** Android gives no microphone to an app nobody looks at. */
    fun leave(gone: Boolean) {
        away = gone
        if (gone && phase == Phase.LISTEN) step?.cancel()
    }

    fun finish(tell: Boolean = true) {
        if (now === this) now = null
        whole?.cancel()
        mouth.close()
        if (tell) app.stage.say("Voice chat ended after ${lasted(System.currentTimeMillis() - began)}")
    }

    companion object {
        private const val MOST_SECONDS = 180

        /** The call that goes on, if one does. */
        var now by mutableStateOf<Call?>(null)
    }
}

/** Starts a call at [place], after asking for the microphone. */
@Composable
fun rememberCalling(app: Hub, place: Place): () -> Unit {
    val context = LocalContext.current
    fun begin() {
        Speaker.stop()
        Call.now?.finish(false)
        Call.now = Call(app, context.applicationContext, place).also { it.begin() }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) begin() else app.stage.say("Taude doesn't have microphone access. You can allow it in your phone's settings.")
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin() else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** How much of the light under a call is there, 0..1: it follows the voice, and breathes with the answer. */
@Composable
fun callLight(call: Call?): Float {
    val wanted = when {
        call == null -> 0f
        call.muted -> 0.12f
        call.phase == Call.Phase.LISTEN -> 0.25f + 0.55f * call.loud
        call.phase == Call.Phase.THINK -> 0.35f
        else -> 0.85f
    }
    val light by animateFloatAsState(wanted, spring(1f, 140f), label = "light")
    if (light < 0.005f || call == null || still || call.phase == Call.Phase.LISTEN) return light
    val breath by rememberInfiniteTransition("call").animateFloat(0.82f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), "breath")
    return light * breath
}

/** Stands in place of the message box while the call goes on. */
@Composable
fun CallBox(app: Hub, call: Call, key: String, draft: Draft, choice: Choice, onAdd: (Anchor) -> Unit, onModel: (Anchor) -> Unit) {
    val colors = look
    val feel = touch
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LifecycleStartEffect(call) {
        call.leave(false)
        onStopOrDispose { call.leave(true) }
    }
    val box = rememberAnchor()
    LaunchedEffect(call.phase) { if (call.phase == Call.Phase.LISTEN && !call.muted) feel.tick() }
    Column(Modifier.fillMaxWidth().anchor(box), horizontalAlignment = Alignment.CenterHorizontally) {
        CallAttachments(app, key, draft)
        val state = when {
            call.muted -> "Your microphone is off"
            call.phase == Call.Phase.THINK -> "Thinking"
            call.phase == Call.Phase.SPEAK -> "Tap to interrupt"
            call.warming -> "Starting the microphone"
            else -> "Start speaking"
        }
        Words(
            call.words.ifEmpty { state }, Modifier.heightIn(min = 30.dp).padding(horizontal = 20.dp).semantics { if (call.words.isEmpty()) liveRegion = LiveRegionMode.Polite },
            Type.body, if (call.words.isEmpty()) colors.soft else colors.ink, 5, TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        val near by animateFloatAsState(if (call.phase == Call.Phase.LISTEN && !call.muted) call.loud else 0f, spring(0.8f, 500f), label = "near")
        val edge by animateColorAsState(if (call.phase == Call.Phase.LISTEN && !call.muted) colors.blue.copy(alpha = 0.35f + 0.65f * near) else Color.Transparent, tween(180), label = "edge")
        Box(
            Modifier.graphicsLayer { scaleX = 1f + near * 0.08f; scaleY = scaleX }.size(68.dp).clip(BigBox).background(colors.knob).border(2.dp, edge, BigBox)
                .clickable(role = Role.Button) { feel.tick(); call.tap() }
                .semantics { contentDescription = if (call.muted) "Turn the microphone on" else if (call.phase == Call.Phase.LISTEN) "Turn the microphone off" else "Interrupt" },
            Alignment.Center,
        ) { Sign(if (call.muted) Icons.MicOff else Icons.Mic, color = if (call.muted) colors.warn else if (call.phase == Call.Phase.LISTEN) colors.ink else colors.soft, size = 28.dp) }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconButton(Icons.Plus, "Add", { onAdd(box) }, fill = colors.knob, size = KEY, iconSize = 22.dp, shape = joined(first = true, last = true))
            Row(
                Modifier.weight(1f, fill = false).height(KEY).clip(joined(first = true, last = true)).background(colors.knob).clickable(role = Role.Button) { onModel(box) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Words(choice.name, style = Type.small, lines = 1) }
            Spacer(Modifier.weight(1f))
            IconButton(if (call.silent) Icons.SpeakerOff else Icons.Speaker, if (call.silent) "Turn on spoken responses" else "Turn off spoken responses", { feel.tick(); call.hush(!call.silent) }, color = if (call.silent) colors.warn else colors.ink, fill = colors.knob, size = KEY, iconSize = 22.dp, shape = joined(first = true, last = true))
            IconButton(Icons.Cross, "End the call", { feel.catch(); call.finish() }, color = colors.inkOnInk, fill = colors.ink, size = KEY, iconSize = 22.dp, shape = joined(first = true, last = true))
        }
    }
}

private val BigBox: androidx.compose.ui.graphics.Shape @Composable get() = orRound(20.dp)
