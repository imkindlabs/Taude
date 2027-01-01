// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.taude.Hub
import app.taude.MainActivity
import app.taude.Notes
import app.taude.R
import app.taude.data.Part
import app.taude.text.Out
import app.taude.text.ReadOut
import app.taude.text.Reader
import app.taude.text.Sound
import app.taude.text.Written
import app.taude.text.parts
import app.taude.text.soundOf
import app.taude.text.spokenLanguage
import app.taude.text.together
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val HOW: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/**
 * Says things as they come, with the first of the [voices] that can. Everything here happens on the main thread.
 */
class Mouth(private val context: Context, private val scope: CoroutineScope, private val voices: suspend (OwnVoice) -> List<Reader>) {
    private val left = MutableStateFlow(0)
    private val own = OwnVoice(context)
    private val ear = Ear(context, taken = { stop() }, unplugged = { stop() })

    /** The sound belongs to somebody else right now, a phone call for example. */
    var busy = false
        private set

    private var language: String? = null
    private var readers = emptyList<Reader>()
    private val waiting = ArrayDeque<String>()
    private val more = Channel<Unit>(Channel.CONFLATED)
    private var work: Job? = null
    private var track: Track? = null

    /** Gets ready to say something like [about]. False when nothing here has a voice. */
    suspend fun can(about: String = ""): Boolean {
        language = spokenLanguage(about) ?: language
        readers = voices(own)
        return readers.isNotEmpty()
    }

    fun say(text: String) {
        if (text.isBlank() || readers.isEmpty()) return
        busy = !ear.hold()
        if (busy) return
        val new = parts(text)
        left.update { it + new.size }
        waiting += new
        more.trySend(Unit)
        if (work?.isActive != true) work = scope.launch { aloud() }
    }

    /** Waits until everything has been said. */
    suspend fun quiet() {
        left.first { it == 0 }
        stop()
    }

    fun stop() {
        work?.cancel()
        work = null
        track?.end()
        track = null
        waiting.clear()
        left.value = 0
        ear.letGo()
    }

    fun close() {
        stop()
        own.close()
    }

    private class Made(val sound: Sound, val sentences: Int)

    /** One piece is heard, the next one waits, and the one after it is being made. */
    private suspend fun aloud() {
        val made = Channel<Made>(1)
        val out = Track().also { track = it }
        try {
            coroutineScope {
                launch {
                    var before = 0
                    while (true) {
                        while (waiting.isEmpty()) more.receive()
                        val sentences = together(waiting, before)
                        val text = waiting.take(sentences).joinToString(" ")
                        val sound = sound(text)
                        repeat(sentences) { waiting.removeFirst() }
                        before = text.length
                        made.send(Made(sound, sentences))
                    }
                }
                for (piece in made) {
                    out.play(piece.sound)
                    if (waiting.isEmpty() && made.isEmpty) out.untilHeard()
                    left.update { (it - piece.sentences).coerceAtLeast(0) }
                }
            }
        } catch (_: IOException) {
            // No voice is left. What was not said stands in the chat.
            waiting.clear()
            left.value = 0
        } finally {
            out.end()
        }
    }

    /** A voice that went away in the middle, or doesn't speak this language, leaves the rest to the next one. */
    private suspend fun sound(text: String): Sound {
        while (true) {
            val voice = readers.firstOrNull() ?: throw IOException("No voice could read this")
            try {
                soundOf(voice(text, spokenLanguage(text) ?: language))?.takeIf { it.frames > 0 }?.let { return it }
            } catch (_: IOException) {
            }
            readers = readers.drop(1)
        }
    }
}

/** The right to be heard. [taken] is called when another app begins, [unplugged] when nobody wants the rest said to the whole room. */
class Ear(private val context: Context, taken: (forGood: Boolean) -> Unit, unplugged: () -> Unit, back: () -> Unit = {}) {
    private val sound = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(HOW)
        .setOnAudioFocusChangeListener({
            when (it) {
                AudioManager.AUDIOFOCUS_GAIN -> back()
                AudioManager.AUDIOFOCUS_LOSS -> taken(true)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> taken(false)
            }
        }, Handler(Looper.getMainLooper())).build()
    private val plug = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = unplugged()
    }
    private var holding = false

    /** False when it can't be had, during a phone call for example. */
    fun hold(): Boolean {
        if (holding) return true
        if (sound?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) return false
        holding = true
        ContextCompat.registerReceiver(context, plug, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        return true
    }

    fun letGo() {
        if (!holding) return
        holding = false
        sound?.abandonAudioFocusRequest(focus)
        runCatching { context.unregisterReceiver(plug) }
    }
}

/** Sounds one after the other, without a gap, through the phone's speaker. */
class Track(private val ear: Ear? = null) : Out {
    private var track: AudioTrack? = null
    private var given = 0
    private var begins = 0
    private var held = false
    private var times = 1f
    private var over = false

    override suspend fun play(sound: Sound, frame: Int) {
        if (ear?.hold() == false) throw IOException("Another app is using the audio.")
        val out = track?.takeIf { it.sampleRate == sound.rate && it.channelCount == sound.channels } ?: start(sound)
        begins = given
        val size = 2 * sound.channels
        val step = sound.rate / 10 * size
        var at = frame * size
        while (at < sound.samples.size) {
            currentCoroutineContext().ensureActive()
            if (over) return
            if (!held && out.playState != AudioTrack.PLAYSTATE_PLAYING) out.play()
            val taken = if (held) 0 else out.write(sound.samples, at, minOf(step, sound.samples.size - at), AudioTrack.WRITE_NON_BLOCKING)
            if (taken < 0) throw IOException("Playback stopped: $taken")
            at += taken
            given += taken / size
            if (taken == 0) delay(LOOK_MS)
        }
    }

    private suspend fun start(sound: Sound): AudioTrack {
        untilHeard()
        track?.release()
        given = 0
        val form = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sound.rate)
            .setChannelMask(if (sound.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build()
        val least = AudioTrack.getMinBufferSize(sound.rate, form.channelMask, AudioFormat.ENCODING_PCM_16BIT)
        // Enough for twice the speed.
        val size = maxOf(least * 2, sound.rate * 2 * sound.channels * 6 / 10)
        return try {
            AudioTrack.Builder().setAudioAttributes(HOW).setAudioFormat(form).setBufferSizeInBytes(size).build().also {
                track = it
                if (Build.VERSION.SDK_INT >= 31) it.startThresholdInFrames = sound.rate / 10
                speed(times)
            }
        } catch (no: RuntimeException) {
            throw IOException("This phone can't play this audio", no)
        }
    }

    override suspend fun untilHeard() {
        val out = track ?: return
        var before = -1
        var still = 0
        while (!over && given > out.playbackHeadPosition) {
            delay(LOOK_MS)
            val now = out.playbackHeadPosition
            still = if (held || now != before) 0 else still + LOOK_MS.toInt()
            before = now
            if (still < STILL_MS) continue
            // A sound shorter than the phone's own store never begins without this.
            val rest = (given - now).coerceAtLeast(0)
            runCatching { out.stop() }
            given = 0
            begins = 0
            delay(rest * 1000L / out.sampleRate)
            break
        }
        if (!over) delay(WAY_MS)
    }

    override fun heard(): Int = runCatching { (track?.playbackHeadPosition ?: 0) - begins }.getOrDefault(0)

    override fun hold(on: Boolean) {
        held = on
        runCatching { if (on) track?.pause() else if (given > 0) track?.play() }
    }

    override fun speed(times: Float) {
        this.times = times
        // Not every phone can. Then it stays at the speed it has.
        runCatching { track?.let { it.playbackParams = it.playbackParams.setSpeed(times).setPitch(1f) } }
        // Setting a speed starts a track that was held.
        if (held) runCatching { track?.pause() }
    }

    override fun drop() {
        runCatching { track?.pause(); track?.flush() }
        given = 0
        begins = 0
    }

    override fun end() {
        if (over) return
        over = true
        drop()
        track?.release()
        track = null
    }

    private companion object {
        const val LOOK_MS = 20L
        const val STILL_MS = 400

        /** From the phone's store to the ear, also through wireless headphones. */
        const val WAY_MS = 200L
    }
}

/** The voice that came with the phone. One that needs somebody else's computer is never used. */
class OwnVoice(private val context: Context) {
    private var voice: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()
    private val waiting = HashMap<String, CompletableDeferred<Boolean>>()
    private var tongue: String? = ""
    private var count = 0

    /** False on a phone without one. */
    suspend fun can(): Boolean {
        if (voice == null) voice = TextToSpeech(context.applicationContext) { state -> ready.complete(state == TextToSpeech.SUCCESS) }.also {
            it.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = over(id, true)
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = over(id, false)
                override fun onStop(id: String?, interrupted: Boolean) = over(id, false)
            })
        }
        return ready.await()
    }

    private fun over(id: String?, well: Boolean) {
        synchronized(waiting) { waiting.remove(id) }?.complete(well)
    }

    suspend fun read(text: String, language: String?): ByteArray {
        if (!can()) throw IOException("This phone has no voice")
        val voice = voice ?: throw IOException("This phone has no voice")
        if (language != tongue) speak(voice, language)
        tongue = language
        val id = "say-${count++}"
        val file = File(context.cacheDir, "aloud-${System.identityHashCode(this)}-$id.wav")
        val done = CompletableDeferred<Boolean>()
        synchronized(waiting) { waiting[id] = done }
        try {
            val begun = voice.synthesizeToFile(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), null, file, id) == TextToSpeech.SUCCESS
            if (!begun || withTimeoutOrNull(LONGEST_MS) { done.await() } != true) throw IOException("The phone's voice didn't read this")
            return withContext(Dispatchers.IO) { file.readBytes() }
        } finally {
            file.delete()
        }
    }

    private fun speak(voice: TextToSpeech, language: String?) {
        runCatching {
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
    }

    fun close() {
        voice?.shutdown()
        voice = null
    }

    private companion object {
        const val LONGEST_MS = 30_000L
    }
}

/** Reads one response aloud: from the button under it, or by itself while it is written. */
object Speaker {
    /** The id of what is being read. */
    var now by mutableStateOf<String?>(null)
        private set

    /** What the player shows. A voice that is only tried out has none. */
    var reading by mutableStateOf<ReadOut?>(null)
        private set
    private var work: Job? = null

    /** [voice] is one of the computer's to listen to; without it, the settings say who reads. */
    fun toggle(app: Hub, context: Context, id: String, text: String, voice: String? = null) {
        val same = now == id
        reading?.takeIf { same }?.let { return it.hold(!it.paused) }
        if (same) stop() else begin(app, context, id, text, voice) { Written(0, text, true) }
    }

    /** Reads the answer to [question] as it is written. [not] are the messages that are not it. */
    fun follow(app: Hub, context: Context, thread: String, question: String, not: Set<String> = emptySet()) {
        val source = app.sourceOf(thread) ?: return
        val talk = source.talk(thread)
        val patience = System.currentTimeMillis() + PATIENCE_MS
        begin(app, context, null, talk.value.messages.firstOrNull { it.id == question }?.text.orEmpty(), null, { runCatching { app.watch(source, thread) } }) {
            val all = talk.value.messages
            val asked = all.indexOfFirst { it.id == question }
            val answer = if (asked < 0) null else all.drop(asked + 1).firstOrNull { !it.mine && it.id !in not }
            if (answer == null) return@begin Written(-1, "", talk.value.deleted || System.currentTimeMillis() > patience)
            now = answer.id
            val step = answer.parts.indexOfLast { it.t == Part.TOOL }
            val said = answer.parts.drop(step + 1).filter { it.t == Part.TEXT }.joinToString("\n\n") { it.x }
            // Between the steps of a longer task come short notes. Anything longer is taken for the answer itself.
            Written(step, if (answer.running && step >= 0 && said.length < NOTE_LETTERS) "" else said, !answer.running)
        }
    }

    /** [meanwhile] goes on for as long as it reads: its page may close, and the screen go off. */
    private fun begin(app: Hub, context: Context, id: String?, asked: String, voice: String?, meanwhile: suspend () -> Unit = {}, written: () -> Written) {
        stop()
        now = id
        val mine = ++turn
        val home = context.applicationContext.also { this.home = it }
        work = app.act {
            val own = OwnVoice(home)
            var session: ReadOut? = null
            // After a phone call it goes on by itself, unless it was held before.
            var interrupted = false
            val ear = Ear(home, taken = { forGood ->
                session?.takeIf { !it.paused }?.let { interrupted = !forGood; it.hold(true) }
            }, unplugged = { session?.hold(true) }, back = {
                if (interrupted) session?.hold(false)
                interrupted = false
            })
            val aside = app.scope.launch { meanwhile() }
            try {
                val voices = app.readers(own, voice)
                if (voices.isEmpty()) return@act app.stage.say("This phone has no voice installed.")
                val out = Track(ear).also { it.speed(app.settings.value.pace) }
                val made = ReadOut(out, voices, asked, written).also { session = it }
                if (voice == null) {
                    reading = made
                    ReadingAloud.begin(home)
                }
                made.speed(app.settings.value.pace)
                made.run()
            } catch (no: IOException) {
                app.stage.say(no.message ?: "This couldn't be read aloud.")
            } finally {
                aside.cancel()
                ear.letGo()
                own.close()
                // Something else may be read by now.
                if (mine == turn) clear()
            }
        }
    }

    fun stop() {
        turn++
        work?.cancel()
        work = null
        clear()
    }

    private fun clear() {
        now = null
        reading = null
        home?.let(ReadingAloud::end)
        home = null
    }

    private var turn = 0
    private var home: Context? = null

    /** An answer that hasn't begun after this long isn't waited for. */
    private const val PATIENCE_MS = 30 * 60_000L
    private const val NOTE_LETTERS = 280
}

/** Lets the reading go on with the screen off. The lock screen, a watch and the buttons of headphones can hold and move it. */
class ReadingAloud : Service() {
    private val scope = MainScope()
    private var session: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val reading = Speaker.reading
        when (intent?.action) {
            STOP -> Speaker.stop()
            HOLD -> reading?.hold(!reading.paused)
        }
        if (Speaker.reading == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (session == null) {
            session = MediaSession(this, "reading").apply {
                setCallback(buttons)
                isActive = true
            }
            scope.launch { snapshotFlow { Speaker.reading }.filterNotNull().collectLatest { one -> one.view.collect { show(one, it) } } }
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        if (runCatching { ServiceCompat.startForeground(this, NOTE, note(reading?.paused == true), type) }.isFailure) stopSelf()
        return START_NOT_STICKY
    }

    private val buttons = object : MediaSession.Callback() {
        override fun onPlay() { Speaker.reading?.hold(false) }
        override fun onPause() { Speaker.reading?.hold(true) }
        override fun onStop() = Speaker.stop()
        override fun onSeekTo(pos: Long) { Speaker.reading?.seek(pos / 1000f) }
        override fun onRewind() { Speaker.reading?.let { it.seek(it.at() - JUMP) } }
        override fun onFastForward() { Speaker.reading?.let { it.seek(it.at() + JUMP) } }
        override fun onCustomAction(action: String, extras: Bundle?) = Speaker.stop()
    }

    private var held: Boolean? = null

    private fun show(reading: ReadOut, view: ReadOut.View) {
        val session = session ?: return
        val playing = view.phase == ReadOut.Phase.PLAYING
        val state = when (view.phase) {
            ReadOut.Phase.PAUSED -> PlaybackState.STATE_PAUSED
            ReadOut.Phase.PLAYING -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_BUFFERING
        }
        session.setPlaybackState(
            PlaybackState.Builder().setState(state, (reading.at() * 1000).toLong(), if (playing) reading.pace else 0f)
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD)
                .addCustomAction(STOP, "Stop", R.drawable.cross).build(),
        )
        session.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Reading aloud").putString(MediaMetadata.METADATA_KEY_ARTIST, "Taude")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (view.writing) -1 else (view.seconds * 1000).toLong()).build(),
        )
        val paused = view.phase == ReadOut.Phase.PAUSED
        if (held != paused) getSystemService(NotificationManager::class.java).notify(NOTE, note(paused))
        held = paused
    }

    private fun note(paused: Boolean): Notification {
        val same = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun does(code: Int, action: String) = PendingIntent.getService(this, code, Intent(this, ReadingAloud::class.java).setAction(action), same)
        fun button(icon: Int, name: String, code: Int, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), name, does(code, action)).build()
        return Notification.Builder(this, Notes.WORK).setSmallIcon(R.drawable.sign).setColor(getColor(R.color.logo)).setOngoing(!paused)
            .setContentTitle("Reading aloud").setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), same)).setDeleteIntent(does(3, STOP))
            .addAction(if (paused) button(R.drawable.play, "Resume", 4, HOLD) else button(R.drawable.pause, "Pause", 4, HOLD))
            .addAction(button(R.drawable.cross, "Stop", 3, STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1)).build()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        session = null
        getSystemService(NotificationManager::class.java).cancel(NOTE)
        super.onDestroy()
    }

    companion object {
        private const val STOP = "app.taude.HUSH"
        private const val HOLD = "app.taude.HOLD"
        private const val NOTE = 4
        private const val JUMP = 10f

        fun begin(context: Context) { runCatching { context.startService(Intent(context, ReadingAloud::class.java)) } }
        fun end(context: Context) { context.stopService(Intent(context, ReadingAloud::class.java)) }
    }
}
