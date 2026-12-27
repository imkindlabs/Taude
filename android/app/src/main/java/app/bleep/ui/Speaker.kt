// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.bleep.Hub
import app.bleep.MainActivity
import app.bleep.Notes
import app.bleep.R
import app.bleep.text.Sentences
import app.bleep.text.Sound
import app.bleep.text.parts
import app.bleep.text.soundOf
import app.bleep.text.spokenLanguage
import app.bleep.text.together
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Turns a few sentences of a language into a sound file: the natural voice of the person's own computer. */
typealias Reader = suspend (text: String, language: String?) -> ByteArray

private val HOW: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/**
 * Says things: with the voice of the computer when [reader] finds one there, else with the phone's own. A voice that
 * needs somebody else's computer is never used. Everything but the sound itself happens on the main thread.
 */
class Mouth(private val context: Context, private val scope: CoroutineScope, private val reader: suspend () -> Reader?) {
    private val left = MutableStateFlow(0)
    private val sound = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(HOW)
        .setOnAudioFocusChangeListener({ if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }, Handler(Looper.getMainLooper())).build()

    /** With the headphones pulled out, nobody wants the rest said to the whole room. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stop()
    }
    private var holding = false

    /** The sound belongs to somebody else right now, a phone call for example. */
    var busy = false
        private set

    private var count = 0
    private var ownVoice: TextToSpeech? = null
    private val ownReady = CompletableDeferred<Boolean>()

    private var language: String? = null
    private var computer: Reader? = null
    private val waiting = ArrayDeque<String>()
    private val more = Channel<Unit>(Channel.CONFLATED)
    private var work: Job? = null
    private var player: Player? = null

    /** Gets ready to say something like [about]. False when nothing here has a voice. */
    suspend fun can(about: String = ""): Boolean {
        language = spokenLanguage(about) ?: language
        computer = reader()
        return computer != null || ownCan()
    }

    fun say(text: String) {
        if (text.isBlank() || !hold()) return
        if (computer == null) return own(text)
        val new = parts(text)
        left.update { it + new.size }
        waiting += new
        more.trySend(Unit)
        if (work?.isActive != true) work = scope.launch { aloud() }
    }

    /** Waits until everything has been said. Some voices never say that they are done, so silence counts too. */
    suspend fun quiet() {
        var still = 0
        while (left.value > 0 && still < PATIENCE) {
            delay(100)
            still = if (work?.isActive == true || ownVoice?.isSpeaking == true) 0 else still + 100
        }
        stop()
    }

    fun stop() {
        work?.cancel()
        work = null
        player?.end()
        player = null
        waiting.clear()
        if (left.value > 0) ownVoice?.stop()
        left.value = 0
        letGo()
    }

    fun close() {
        stop()
        ownVoice?.shutdown()
        ownVoice = null
    }

    private fun hold(): Boolean {
        if (holding) return true
        busy = sound?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED
        if (busy) return false
        holding = true
        ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        return true
    }

    private fun letGo() {
        if (!holding) return
        holding = false
        sound?.abandonAudioFocusRequest(focus)
        runCatching { context.unregisterReceiver(unplugged) }
    }

    // --- The computer's voice ------------------------------------------------------------------------

    private class Made(val sound: Sound, val sentences: Int)

    /** One piece is heard, the next one waits, and the one after it is being made. */
    private suspend fun aloud() {
        val ask = computer ?: return
        val made = Channel<Made>(1)
        val out = Player().also { player = it }
        coroutineScope {
            val making = launch {
                var before = 0
                try {
                    while (true) {
                        while (waiting.isEmpty()) more.receive()
                        val sentences = together(waiting, before)
                        val text = waiting.take(sentences).joinToString(" ")
                        val sound = soundOf(ask(text, language)) ?: throw IOException("no sound")
                        repeat(sentences) { waiting.removeFirst() }
                        before = text.length
                        made.send(Made(sound, sentences))
                    }
                } catch (_: IOException) {
                    made.close()
                }
            }
            try {
                for (piece in made) {
                    out.play(piece.sound)
                    if (waiting.isEmpty() && made.isEmpty) out.untilHeard()
                    left.update { (it - piece.sentences).coerceAtLeast(0) }
                }
            } catch (_: IOException) {
                making.cancel()
            }
        }
        out.end()
        // It went away in the middle, or doesn't speak this language: the phone says the rest itself.
        computer = null
        // Getting its voice ready takes a moment, and until then there is still something left to say.
        val can = ownCan()
        val rest = waiting.toList()
        waiting.clear()
        left.value = 0
        if (can) rest.forEach(::own)
    }

    /** Pieces of sound one after the other, without a gap. */
    private class Player {
        private var track: AudioTrack? = null
        private var given = 0
        @Volatile private var over = false

        suspend fun play(sound: Sound) = withContext(Dispatchers.IO) {
            try {
                write(sound)
            } catch (gone: IllegalStateException) {
                // Stop took the track away while this was still writing.
                currentCoroutineContext().ensureActive()
                throw IOException("The sound stopped", gone)
            }
        }

        private suspend fun write(sound: Sound) {
            val out = track?.takeIf { it.sampleRate == sound.rate && it.channelCount == sound.channels } ?: start(sound)
            if (out.playState != AudioTrack.PLAYSTATE_PLAYING) out.play()
            val step = sound.rate / 10 * 2 * sound.channels
            var at = 0
            while (at < sound.samples.size) {
                currentCoroutineContext().ensureActive()
                if (over) return
                val taken = out.write(sound.samples, at, minOf(step, sound.samples.size - at))
                if (taken < 0) throw IOException("The sound stopped: $taken")
                at += taken
            }
            given += sound.frames
        }

        private suspend fun start(sound: Sound): AudioTrack {
            untilHeard()
            track?.release()
            val form = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sound.rate)
                .setChannelMask(if (sound.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build()
            val least = AudioTrack.getMinBufferSize(sound.rate, form.channelMask, AudioFormat.ENCODING_PCM_16BIT)
            val size = maxOf(least, sound.rate * 2 * sound.channels * 3 / 10)
            return try {
                AudioTrack.Builder().setAudioAttributes(HOW).setAudioFormat(form).setBufferSizeInBytes(size).build().also { track = it }
            } catch (no: RuntimeException) {
                throw IOException("This phone can't play it", no)
            }
        }

        /** Lets what was given come out of the speaker; the next piece begins anew. */
        suspend fun untilHeard() {
            val out = track ?: return
            if (over || given == 0) return
            val rest = (given - out.playbackHeadPosition).coerceIn(0, out.sampleRate)
            // Without this, a sound shorter than the phone's own store would never begin.
            runCatching { out.stop() }
            given = 0
            delay(rest * 1000L / out.sampleRate + WAY_MS)
        }

        fun end() {
            if (over) return
            over = true
            runCatching { track?.pause(); track?.flush() }
            track?.release()
        }

        private companion object {
            /** From the phone's store to the ear, also through wireless headphones. */
            const val WAY_MS = 200L
        }
    }

    // --- The phone's voice ---------------------------------------------------------------------------

    private fun over() {
        left.update { (it - 1).coerceAtLeast(0) }
    }

    /** Made on the phone. False on one without a voice. */
    private suspend fun ownCan(): Boolean {
        val voice = ownVoice ?: TextToSpeech(context.applicationContext) { state -> ownReady.complete(state == TextToSpeech.SUCCESS) }.also {
            ownVoice = it
            it.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = over()
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = over()
                override fun onStop(id: String?, interrupted: Boolean) {}
            })
        }
        if (!ownReady.await()) return false
        runCatching {
            voice.setAudioAttributes(HOW)
            val mine = Locale.getDefault()
            fun fits(one: Voice?, tongue: String) = one != null && !one.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in one.features.orEmpty() && one.locale.isO3Language == Locale.forLanguageTag(tongue).isO3Language
            for (tongue in listOfNotNull(language, mine.language, "en")) {
                // The one picked in the phone's own settings comes first.
                val pick = voice.defaultVoice.takeIf { fits(it, tongue) }
                    ?: voice.voices.orEmpty().filter { fits(it, tongue) }.maxByOrNull { it.quality * 10 + if (it.locale.country == mine.country) 1 else 0 }
                if (pick != null) {
                    voice.voice = pick
                    break
                }
            }
        }
        return true
    }

    private fun own(text: String) {
        val voice = ownVoice ?: return
        left.update { it + 1 }
        if (voice.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_ADD, null, "say-${count++}") != TextToSpeech.SUCCESS) over()
    }

    private companion object {
        const val PATIENCE = 2_500
    }
}

/** Reads one answer aloud, from the button under it. */
object Speaker {
    /** The id of what is being read. */
    var now by mutableStateOf<String?>(null)
        private set
    private var mouth: Mouth? = null
    private var reading: Job? = null

    /** [voice] is one of the computer's to listen to; without it, the settings say who reads. */
    fun toggle(app: Hub, context: Context, id: String, text: String, voice: String? = null) {
        if (now == id) return stop()
        stop()
        now = id
        val home = context.applicationContext
        val mouth = Mouth(home, app.scope) { app.reader(voice) }.also { this.mouth = it }
        reading = app.act {
            try {
                if (!mouth.can(text)) app.stage.say("This phone has no voice installed.") else {
                    ReadingAloud.begin(home)
                    Sentences().next(text, done = true).forEach(mouth::say)
                    if (mouth.busy) app.stage.say("Something else is using the sound right now.")
                    mouth.quiet()
                }
            } finally {
                mouth.close()
                if (this.mouth === mouth) {
                    this.mouth = null
                    now = null
                    ReadingAloud.end(home)
                }
            }
        }
    }

    fun stop() {
        reading?.cancel()
        mouth?.close()
    }
}

/** Lets the reading go on with the screen off, and gives it a Stop there. */
class ReadingAloud : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) Speaker.stop()
        if (Speaker.now == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val same = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val note = NotificationCompat.Builder(this, Notes.WORK).setSmallIcon(R.drawable.sign).setColor(getColor(R.color.logo)).setOngoing(true).setSilent(true)
            .setContentTitle("Reading aloud").setCategory(NotificationCompat.CATEGORY_TRANSPORT).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), same))
            .addAction(NotificationCompat.Action.Builder(null, "Stop", PendingIntent.getService(this, 3, Intent(this, ReadingAloud::class.java).setAction(STOP), same)).build())
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        if (runCatching { ServiceCompat.startForeground(this, NOTE, note, type) }.isFailure) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        getSystemService(NotificationManager::class.java).cancel(NOTE)
        super.onDestroy()
    }

    companion object {
        private const val STOP = "app.bleep.HUSH"
        private const val NOTE = 4

        fun begin(context: Context) { runCatching { context.startService(Intent(context, ReadingAloud::class.java)) } }
        fun end(context: Context) { context.stopService(Intent(context, ReadingAloud::class.java)) }
    }
}
