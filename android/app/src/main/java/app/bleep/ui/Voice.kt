// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import app.bleep.line.Refused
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
import app.bleep.Hub
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes down what is said. Either the computer listens, with its own speech model, or this phone does
 * without sending anything anywhere. Bleep never uses a phone's listener that needs the internet.
 */
@Stable
class Ears(private val app: Hub, private val context: Context) {
    var on by mutableStateOf(false)
        private set

    /** Words heard so far, when the phone itself listens. */
    var heard by mutableStateOf("")
        private set

    /** How loud it was lately, 0..1, newest last. */
    val loud = mutableStateListOf<Float>()
    var askFor: () -> Unit = {}

    private var recording: Job? = null
    private val sound = ByteArrayOutputStream()
    private var phone: SpeechRecognizer? = null
    private var earlier = ""
    private var onPhoneDone: ((String) -> Unit)? = null

    val phoneCan get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private val byPhone get() = phoneCan && (app.settings.value.ears == "phone" || app.remote.value == null)

    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return askFor()
        if (!byPhone && app.remote.value == null) return app.stage.say("This phone can't write down speech by itself.")
        heard = ""
        earlier = ""
        loud.clear()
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
        if (!keep || sound.size() < RATE / 2) return
        val wave = wave(sound.toByteArray())
        writeDown(wave, then)
    }

    /** What was said is kept until it is written down, so nobody has to say it twice. */
    private fun writeDown(wave: ByteArray, then: (String) -> Unit) {
        app.stage.say("Writing down what you said")
        app.act {
            try {
                val words = app.remote.value?.hear(wave, "audio/wav").orEmpty().trim()
                app.stage.hush()
                if (words.isEmpty()) app.stage.say("Nothing was heard.") else then(words)
            } catch (no: Refused) {
                app.stage.say(no.message.orEmpty(), "Try again") { writeDown(wave, then) }
            }
        }
    }

    private fun level(value: Float) {
        loud += value.coerceIn(0f, 1f)
        if (loud.size > 64) loud.removeAt(0)
    }

    @SuppressLint("MissingPermission")
    private fun record() {
        sound.reset()
        recording = app.scope.launch(Dispatchers.IO) {
            val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)
            val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
            try {
                if (mic.state != AudioRecord.STATE_INITIALIZED) {
                    withContext(Dispatchers.Main) { on = false; app.stage.say("The microphone is in use.") }
                    return@launch
                }
                mic.startRecording()
                val piece = ShortArray(RATE / 15)
                val raw = ByteBuffer.allocate(piece.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                while (isActive && sound.size() < RATE * 2 * MOST_SECONDS) {
                    val n = mic.read(piece, 0, piece.size)
                    if (n <= 0) break
                    raw.clear()
                    var sum = 0.0
                    for (i in 0 until n) {
                        raw.putShort(piece[i])
                        sum += piece[i].toDouble() * piece[i]
                    }
                    sound.write(raw.array(), 0, n * 2)
                    val volume = (sqrt(sum / n) / 4000).toFloat()
                    withContext(Dispatchers.Main) { level(sqrt(volume)) }
                }
            } finally {
                runCatching { mic.stop() }
                mic.release()
            }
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
                        app.stage.say("This phone could not listen. In Settings your computer can do it.")
                    }
                    done()
                }
            }

            override fun onRmsChanged(rms: Float) = level((rms + 2f) / 12f)
            override fun onReadyForSpeech(params: Bundle?) {}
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
        dropPhone()
    }

    private fun wave(raw: ByteArray): ByteArray = ByteBuffer.allocate(44 + raw.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + raw.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(raw.size).put(raw).array()

    private companion object {
        const val RATE = 16_000
        const val MOST_SECONDS = 300
    }
}

@Composable
fun rememberEars(app: Hub): Ears {
    val context = LocalContext.current
    val ears = remember { Ears(app, context.applicationContext) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) ears.start() else app.stage.say("Bleep may not use the microphone. You can change that in your phone's settings.")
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
    Canvas(modifier) {
        val wide = 3.dp.toPx()
        val step = wide + 2.dp.toPx()
        val count = (size.width / step).toInt()
        for (i in 0 until count) {
            val value = ears.loud.getOrNull(ears.loud.size - count + i) ?: 0f
            val tall = maxOf(wide, size.height * value)
            drawRoundRect(if (value > 0.04f) color else quiet, Offset(i * step, (size.height - tall) / 2), Size(wide, tall), CornerRadius(1.dp.toPx()))
        }
    }
}
