// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import app.taude.line.Refused
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.taude.BuildConfig
import app.taude.Hub
import app.taude.text.LiveWords
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes down what is said. Either the computer listens, with its own speech model, or this phone does
 * without sending anything anywhere. Taude never uses a phone's listener that needs the internet.
 */
@Stable
class Ears(private val app: Hub, private val context: Context) {
    var on by mutableStateOf(false)
        private set

    /** The microphone is open. Before that nothing that is said arrives, so nobody should think that it does. */
    var hears by mutableStateOf(false)
        private set

    /** Words heard so far. They stay in sight until the last of them are written down. */
    var heard by mutableStateOf("")
        private set

    /** The computer is still getting its speech model ready. */
    var warming by mutableStateOf(false)
        private set

    /** How loud it was lately, 0..1, newest last. */
    val loud = mutableStateListOf<Float>()
    var askFor: () -> Unit = {}

    private var recording: Job? = null
    private var writing: Job? = null
    private var live: LiveWords? = null
    private val sound = ByteArrayOutputStream()
    private var phone: SpeechRecognizer? = null
    private var earlier = ""
    private var onPhoneDone: ((String) -> Unit)? = null

    val phoneCan get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private val byPhone get() = phoneCan && (app.settings.value.ears == "phone" || app.remote.value == null)

    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return askFor()
        if (!byPhone && app.remote.value == null) return app.stage.say("Speech recognition isn't available on this phone.")
        heard = ""
        earlier = ""
        loud.clear()
        hears = false
        on = true
        if (byPhone) listenHere() else record()
    }

    /** [then] gets the words, also when they take a moment. */
    fun stop(keep: Boolean, then: (String) -> Unit = {}) {
        if (!on) return
        on = false
        val listener = phone
        if (listener != null) {
            onPhoneDone = if (keep) then else null
            if (keep) listener.stopListening() else listener.cancel()
            if (!keep) dropPhone()
            return
        }
        recording?.cancel()
        recording = null
        writing?.cancel()
        writing = null
        val said = sound.toByteArray()
        val words = live
        if (!keep || words == null || said.size < RATE / 2) {
            heard = ""
            return
        }
        writeDown(words, said, then)
    }

    /** What was said is kept until it is written down, so nobody has to say it twice. */
    private fun writeDown(live: LiveWords, said: ByteArray, then: (String) -> Unit) {
        val slow = app.scope.launch { delay(900); app.stage.say("Transcribing") }
        app.act {
            try {
                val words = live.finish(said)
                if (slow.isCompleted) app.stage.hush()
                if (words.isEmpty()) app.stage.say("No speech detected.") else then(words)
                heard = ""
            } catch (no: Refused) {
                app.stage.say(no.message.orEmpty(), "Try again") { writeDown(live, said, then) }
            } finally {
                slow.cancel()
                if (!on) heard = ""
            }
        }
    }

    /** Asks the computer over and over while somebody speaks, as often as it can answer. */
    private fun write(live: LiveWords) {
        writing = app.scope.launch(Dispatchers.Default) {
            var rest = 900L
            var first = true
            while (isActive) {
                delay(rest)
                val said = sound.toByteArray()
                if (said.size - live.heard < RATE) continue
                val began = System.currentTimeMillis()
                val slow = if (first) app.scope.launch { delay(2_500); warming = on } else null
                try {
                    live.look(said)
                    first = false
                    withContext(Dispatchers.Main) { if (on) heard = live.words }
                } catch (no: Refused) {
                    // Told at once: nobody should speak for minutes to a computer that can't listen.
                    withContext(Dispatchers.Main) { if (on) { stop(keep = false); app.stage.say(no.message.orEmpty()) } }
                    return@launch
                } catch (_: IOException) {
                    // The line is away for a moment. The recording goes on and is heard at the end.
                } finally {
                    slow?.cancel()
                    warming = false
                }
                rest = (System.currentTimeMillis() - began).coerceIn(500, 5_000)
            }
        }
    }

    private fun level(value: Float) {
        loud += value.coerceIn(0f, 1f)
        if (loud.size > 64) loud.removeAt(0)
    }

    private fun record() {
        sound.reset()
        val words = LiveWords(RATE) { app.remote.value?.hear(wave(it), "audio/wav").orEmpty() }
        live = words
        write(words)
        recording = app.scope.launch(Dispatchers.IO) {
            val free = listenIn(context) { raw, volume ->
                sound.write(raw, 0, raw.size)
                withContext(Dispatchers.Main) { hears = true; level(loudness(volume)) }
                sound.size() < RATE * 2 * MOST_SECONDS
            }
            if (!free) withContext(Dispatchers.Main) { on = false; app.stage.say("The microphone is in use.") }
        }
    }

    @androidx.annotation.RequiresApi(31)
    private fun listenHere() {
        val listener = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        phone = listener
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        listener.setRecognitionListener(object : RecognitionListener {
            private fun words(from: Bundle?) = from?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            private fun with(now: String) = listOf(earlier, now).filter { it.isNotBlank() }.joinToString(" ")

            override fun onResults(results: Bundle?) {
                earlier = with(words(results))
                heard = earlier
                // It stops at every pause; the person decides when it is over.
                if (on) listener.startListening(ask) else done()
            }

            override fun onPartialResults(partial: Bundle?) {
                heard = with(words(partial))
            }

            override fun onError(error: Int) {
                if (on && error in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) listener.startListening(ask)
                else {
                    if (on) {
                        on = false
                        app.stage.say("Speech recognition failed. You can use your computer for it in Settings.")
                    }
                    done()
                }
            }

            override fun onRmsChanged(rms: Float) = level((rms + 2f) / 12f)
            override fun onReadyForSpeech(params: Bundle?) {
                hears = true
            }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listener.startListening(ask)
    }

    private fun done() {
        val then = onPhoneDone
        onPhoneDone = null
        if (then != null && heard.isNotBlank()) then(heard)
        dropPhone()
    }

    private fun dropPhone() {
        phone?.destroy()
        phone = null
        heard = ""
    }

    fun close() {
        on = false
        recording?.cancel()
        writing?.cancel()
        dropPhone()
    }

    private companion object { const val MOST_SECONDS = 300 }
}

// --- The microphone ------------------------------------------------------------------------------------

/** Values a second, 16 bit, one channel: what speech models are made for. */
const val RATE = 16_000

fun wave(raw: ByteArray): ByteArray = ByteBuffer.allocate(44 + raw.size).order(ByteOrder.LITTLE_ENDIAN)
    .put("RIFF".toByteArray()).putInt(36 + raw.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
    .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(raw.size).put(raw).array()

/** A volume as 0..1, the way ears take it. */
fun loudness(volume: Double) = sqrt(volume / 4000).toFloat().coerceIn(0f, 1f)

/** How many recordings a debug build has been given to hear, see [listenIn]. */
var spokenTo = 0

/**
 * Hands over what the microphone hears, fifteen pieces a second with how loud each is, until [piece] says
 * false. The answer is false when the microphone can't be had.
 */
@SuppressLint("MissingPermission")
suspend fun listenIn(context: Context, file: String = "say.wav", piece: suspend (ByteArray, Double) -> Boolean): Boolean {
    val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)
    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
    // A test phone has no microphone: a debug build can be given a recording to hear instead.
    val spoken = if (BuildConfig.DEBUG) java.io.File(context.filesDir, file).takeIf { it.exists() }?.inputStream()?.buffered()?.also { it.skip(44) } else null
    try {
        if (mic.state != AudioRecord.STATE_INITIALIZED) return false
        mic.startRecording()
        val some = ShortArray(RATE / PIECES)
        val raw = ByteArray(some.size * 2)
        val values = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (currentCoroutineContext().isActive) {
            val n = if (spoken == null) mic.read(some, 0, some.size) else {
                delay(1000L / PIECES)
                raw.fill(0)
                spoken.read(raw)
                values.position(0)
                values.get(some)
                some.size
            }
            if (n <= 0) return false
            values.position(0)
            values.put(some, 0, n)
            var sum = 0.0
            for (i in 0 until n) sum += some[i].toDouble() * some[i]
            if (!piece(raw.copyOf(n * 2), sqrt(sum / n))) break
        }
        return true
    } finally {
        spoken?.close()
        runCatching { mic.stop() }
        mic.release()
    }
}

/** Pieces a second. */
const val PIECES = 15

@Composable
fun rememberEars(app: Hub): Ears {
    val context = LocalContext.current
    val ears = remember { Ears(app, context.applicationContext) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) ears.start() else app.stage.say("Taude doesn't have microphone access. You can allow it in your phone's settings.")
    }
    ears.askFor = { ask.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(ears) { onDispose { ears.close() } }
    return ears
}

/** What was heard, as boxes that grow from the middle. */
@Composable
fun Wave(ears: Ears, modifier: Modifier) {
    val color = look.ink
    val quiet = look.pressed
    val corner = corners.orFull(1.dp)
    Canvas(modifier) {
        val wide = 3.dp.toPx()
        val step = wide + 2.dp.toPx()
        val count = (size.width / step).toInt()
        for (i in 0 until count) {
            val value = ears.loud.getOrNull(ears.loud.size - count + i) ?: 0f
            val tall = maxOf(wide, size.height * value)
            drawRoundRect(if (value > 0.04f) color else quiet, Offset(i * step, (size.height - tall) / 2), Size(wide, tall), CornerRadius(minOf(corner.toPx(), wide / 2)))
        }
    }
}
