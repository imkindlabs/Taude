// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bleep.Hub
import app.bleep.text.Sentences
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The phone's own voice. It is made on the phone, and a voice that needs the internet is never used. */
class Mouth(context: Context) {
    private val left = MutableStateFlow(0)
    private val sound = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(HOW).build()
    private var count = 0
    private val ready = CompletableDeferred<Boolean>()
    private val voice: TextToSpeech = TextToSpeech(context.applicationContext) { state -> ready.complete(state == TextToSpeech.SUCCESS) }

    init {
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = over()
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = over()
            override fun onStop(id: String?, interrupted: Boolean) {}
        })
    }

    private fun over() {
        left.update { (it - 1).coerceAtLeast(0) }
        if (left.value == 0) sound?.abandonAudioFocusRequest(focus)
    }

    /** False on a phone without a voice. */
    suspend fun can(): Boolean {
        if (!ready.await()) return false
        runCatching {
            voice.setAudioAttributes(HOW)
            val now = voice.voice
            if (now == null || now.isNetworkConnectionRequired) {
                val here = voice.voices.orEmpty().filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                val mine = Locale.getDefault()
                (here.filter { it.locale.language == mine.language }.ifEmpty { here.filter { it.locale.language == "en" } }).maxByOrNull { it.quality * 10 + if (it.locale.country == mine.country) 1 else 0 }?.let { voice.voice = it }
            }
        }
        return true
    }

    fun say(text: String) {
        if (left.value == 0) sound?.requestAudioFocus(focus)
        left.update { it + 1 }
        if (voice.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_ADD, null, "say-${count++}") != TextToSpeech.SUCCESS) over()
    }

    /** Waits until everything has been said. Some voices never say that they are done, so silence counts too. */
    suspend fun quiet() {
        var still = 0
        while (left.value > 0 && still < PATIENCE) {
            delay(100)
            still = if (voice.isSpeaking) 0 else still + 100
        }
        if (left.value > 0) stop()
    }

    fun stop() {
        voice.stop()
        left.value = 0
        sound?.abandonAudioFocusRequest(focus)
    }

    fun close() {
        stop()
        voice.shutdown()
    }

    private companion object {
        const val PATIENCE = 2_500
        val HOW: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}

/** Reads one answer aloud, from the button under it. */
object Speaker {
    var now by mutableStateOf<String?>(null)
        private set
    private var mouth: Mouth? = null
    private var reading: Job? = null

    fun toggle(app: Hub, context: Context, id: String, text: String) {
        if (now == id) return stop()
        stop()
        now = id
        val voice = mouth ?: Mouth(context).also { mouth = it }
        reading = app.act {
            if (!voice.can()) app.stage.say("This phone has no voice installed.") else {
                Sentences().next(text, done = true).forEach(voice::say)
                voice.quiet()
            }
            if (now == id) now = null
        }
    }

    fun stop() {
        reading?.cancel()
        mouth?.stop()
        now = null
    }
}
