// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.text

import java.io.IOException
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Turns a few sentences of a language into a sound file. */
typealias Reader = suspend (text: String, language: String?) -> ByteArray

/** What there is to read by now. Another [part] is another beginning: what was said before a step is not the answer. */
class Written(val part: Int, val text: String, val done: Boolean)

/** Where the sound goes: the phone's speaker, or a pretended one. */
interface Out {
    /** Hands over [sound] from [frame] on and returns when all of it was taken, a moment before it has been heard. */
    suspend fun play(sound: Sound, frame: Int = 0)

    /** Lets what was handed over come out; the next sound begins anew. */
    suspend fun untilHeard()

    /** How many frames of the sound handed over last have been heard. */
    fun heard(): Int

    fun hold(on: Boolean)
    fun speed(times: Float)

    /** Forgets what was handed over and not heard yet. */
    fun drop()
    fun end()
}

/** Twenty values a second are more than a line on a phone can show. */
private const val PER_SECOND = 20

/** How loud [sound] is from its start to its end, 0 to 1. */
fun loudness(sound: Sound): FloatArray {
    val step = (sound.rate / PER_SECOND).coerceAtLeast(1)
    return FloatArray((sound.frames + step - 1) / step) { n ->
        var sum = 0.0
        val end = minOf(sound.frames, (n + 1) * step)
        for (frame in n * step until end) {
            val at = frame * 2 * sound.channels
            val value = ((sound.samples[at].toInt() and 0xff) or (sound.samples[at + 1].toInt() shl 8)) / 32_768.0
            sum += value * value
        }
        // Speech stays well below the loudest a recording can hold.
        (sqrt(sum / (end - n * step)) * 5).pow(0.8).coerceAtMost(1.0).toFloat()
    }
}

/**
 * Reads one text aloud, piece by piece: it can be held, moved and sped up, and the text may still be growing.
 * The voices are tried one after the other. Everything here happens on one thread.
 */
class ReadOut(
    private val out: Out,
    private val voices: List<Reader>,
    /** The question, which tells the language while there is little of the answer. */
    private val asked: String = "",
    private val written: () -> Written,
) {
    enum class Phase { LOADING, PLAYING, PAUSED, WAITING }

    /** Seconds are always those of normal speed. */
    class View(
        val phase: Phase = Phase.LOADING,
        val pieces: List<Pair<Float, FloatArray?>> = emptyList(),
        /** Seconds of text that is written but not divided into pieces yet. */
        val rest: Float = 0f,
        val writing: Boolean = true,
    ) {
        val seconds get() = (pieces.sumOf { it.first.toDouble() }.toFloat() + rest).coerceAtLeast(0.1f)
    }

    private class Piece(val text: String) {
        var making: Deferred<Sound?>? = null
        var seconds: Float? = null
        var rate = 1
        var wave: FloatArray? = null
    }

    private val shown = MutableStateFlow(View())
    val view: StateFlow<View> = shown.asStateFlow()

    private val pieces = ArrayList<Piece>()
    private val waiting = ArrayDeque<String>()
    private var sentences = Sentences()
    private var part: Int? = null
    private var whole = false

    private var index = 0
    /** Where in the piece to go on, from 0 to 1. */
    private var share = 0f
    private var from = 0
    private var sounding = false
    private var held = false
    private var moved = false
    private var turn: Job? = null
    private var voice = 0
    private var language: String? = spokenLanguage(asked)
    private lateinit var home: CoroutineScope

    /** Until all of it was said. Throws when no voice can. */
    suspend fun run() = coroutineScope {
        home = this
        look()
        val looking = launch {
            while (!whole) {
                delay(LOOK_MS)
                look()
            }
        }
        try {
            do {
                moved = false
                val now = launch { read() }
                turn = now
                now.join()
            } while (moved)
        } finally {
            looking.cancel()
            out.end()
        }
    }

    // --- For the player --------------------------------------------------------------------------------

    /** Seconds from the beginning. */
    fun at(): Float {
        val piece = pieces.getOrNull(index)
        val before = startOf(index)
        if (piece == null) return before
        val seconds = secondsOf(piece)
        return before + if (sounding) ((from + out.heard()).toFloat() / piece.rate).coerceIn(0f, seconds) else share * seconds
    }

    /** The sentences that are being said, as they stand in the piece. */
    fun saying(): String? {
        val piece = pieces.getOrNull(index) ?: return null
        val parts = SENTENCE.split(piece.text)
        var letters = (at() - startOf(index)) / secondsOf(piece).coerceAtLeast(0.1f) * piece.text.length
        for (one in parts) {
            letters -= one.length + 1
            if (letters < 0) return one
        }
        return parts.lastOrNull()
    }

    val paused get() = held

    fun hold(on: Boolean) {
        held = on
        out.hold(on)
        show()
    }

    /** How fast it is heard, for the one who shows where it is. */
    var pace = 1f
        private set

    fun speed(times: Float) {
        pace = times
        out.speed(times)
        show()
    }

    fun seek(seconds: Float) {
        while (waiting.isNotEmpty() && startOf(pieces.size) <= seconds) divide()
        if (pieces.isEmpty()) return
        var to = 0
        var left = seconds.coerceAtLeast(0f)
        while (to < pieces.lastIndex && left >= secondsOf(pieces[to])) left -= secondsOf(pieces[to++])
        index = to
        share = (left / secondsOf(pieces[to]).coerceAtLeast(0.1f)).coerceAtMost(0.98f)
        sounding = false
        moved = true
        out.drop()
        turn?.cancel()
        show()
    }

    // --- Reading ---------------------------------------------------------------------------------------

    private suspend fun read() = coroutineScope {
        while (true) {
            val piece = pieces.getOrNull(index) ?: divide()
            if (piece == null) {
                show()
                if (whole) break
                delay(LOOK_MS)
                continue
            }
            show()
            val sound = made(piece)
            val ahead = launch { makeAhead() }
            from = (share * sound.frames).toInt()
            sounding = true
            show()
            out.play(sound, from)
            ahead.cancel()
            sounding = false
            index++
            share = 0f
            pieces.getOrNull(index - KEPT_BEHIND)?.making = null
        }
        out.untilHeard()
    }

    /** The next piece is made while this one is heard. Of a growing text it is taken late, when there is more of it. */
    private suspend fun makeAhead() {
        while (true) {
            val next = pieces.getOrNull(index + 1)
            if (next != null) {
                make(next)
                return
            }
            val soon = startOf(index + 1) - at() < SOON_SECONDS
            if (waiting.isNotEmpty() && (whole || soon || waiting.sumOf { it.length } > ENOUGH)) divide()
            else if (whole) return
            else delay(LOOK_MS)
        }
    }

    private suspend fun made(piece: Piece): Sound {
        while (true) {
            val sound = make(piece).await()
            if (sound != null) return sound
            // It went away in the middle, or doesn't speak this language: another voice says the rest.
            if (++voice >= voices.size) throw IOException("This couldn't be read aloud.")
            pieces.drop(index).forEach { it.making = null }
        }
    }

    private fun make(piece: Piece): Deferred<Sound?> = piece.making ?: home.async {
        val voice = voices.getOrNull(voice) ?: return@async null
        spokenLanguage(piece.text)?.let { language = it }
        val sound = try {
            soundOf(voice(piece.text, language))
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            null
        }
        if (sound != null && sound.frames > 0) {
            piece.seconds = sound.frames.toFloat() / sound.rate
            piece.rate = sound.rate
            piece.wave = loudness(sound)
            show()
        }
        sound?.takeIf { it.frames > 0 }
    }.also { piece.making = it }

    private fun look() {
        val now = written()
        if (now.part != part) {
            part = now.part
            sentences = Sentences()
            waiting.clear()
            // What was about to be said led up to a step, which is now being done.
            while (pieces.size > index + 1) pieces.removeAt(pieces.lastIndex)
        }
        waiting += sentences.next(now.text, now.done).flatMap(::parts)
        if (now.done) whole = true
        show()
    }

    /** One piece of what is written, or null when nothing is. */
    private fun divide(): Piece? {
        if (waiting.isEmpty()) return null
        val count = together(waiting, pieces.lastOrNull()?.text?.length ?: 0)
        return Piece(List(count) { waiting.removeFirst() }.joinToString(" ")).also { pieces += it }
    }

    // --- Time ------------------------------------------------------------------------------------------

    private fun guess(letters: Int): Float {
        val known = pieces.filter { it.seconds != null }
        val seconds = known.sumOf { (it.seconds ?: 0f).toDouble() }.toFloat()
        return letters / if (seconds > 1f) known.sumOf { it.text.length } / seconds else LETTERS_PER_SECOND
    }

    private fun secondsOf(piece: Piece) = piece.seconds ?: guess(piece.text.length)

    private fun startOf(index: Int): Float {
        var sum = 0f
        for (at in 0 until minOf(index, pieces.size)) sum += secondsOf(pieces[at])
        return sum
    }

    private fun show() {
        shown.value = View(
            when {
                held -> Phase.PAUSED
                sounding -> Phase.PLAYING
                index < pieces.size || waiting.isNotEmpty() -> Phase.LOADING
                else -> Phase.WAITING
            },
            pieces.map { secondsOf(it) to it.wave }, guess(waiting.sumOf { it.length + 1 }), !whole,
        )
    }

    private companion object {
        const val LOOK_MS = 200L

        // An English voice says about 15 letters a second; the first piece that was heard corrects this.
        const val LETTERS_PER_SECOND = 15f

        /** Pieces kept behind the one that is heard, for going back. Older ones are made again. */
        const val KEPT_BEHIND = 12

        /** With this little left to hear, what is written so far is good enough for the next piece. */
        const val SOON_SECONDS = 3f
        const val ENOUGH = 120
        val SENTENCE = Regex("(?<=[.!?…。！？।]) +")
    }
}

/** A moment that isn't made yet is a low dot of this height. */
private const val DOT = 0.1f

/** The height of each of [count] bars, 0 to 1. */
fun bars(view: ReadOut.View, count: Int): FloatArray {
    val bars = FloatArray(count) { DOT }
    val total = view.seconds
    var start = 0f
    for ((seconds, wave) in view.pieces) {
        if (wave != null && wave.isNotEmpty() && seconds > 0f) {
            for (bar in (start / total * count).toInt() until count) {
                val from = (bar * total / count - start) / seconds
                if (from >= 1f) break
                val to = ((bar + 1) * total / count - start) / seconds
                val first = (from * wave.size).toInt().coerceIn(0, wave.lastIndex)
                val last = (to * wave.size).toInt().coerceIn(first + 1, wave.size)
                var sum = 0f
                for (at in first until last) sum += wave[at]
                bars[bar] = maxOf(bars[bar], sum / (last - first))
            }
        }
        start += seconds
    }
    return bars
}

fun playTime(seconds: Float): String {
    val whole = seconds.toInt().coerceAtLeast(0)
    val end = (whole % 60).toString().padStart(2, '0')
    return if (whole >= 3600) "${whole / 3600}:${(whole / 60 % 60).toString().padStart(2, '0')}:$end" else "${whole / 60}:$end"
}

/**
 * Where in [shown] the sentence [said] stands. The voice gets its text without marks and with some signs said as
 * words, so only letters and digits are compared, and for a long sentence its two ends are enough.
 */
fun placeOf(shown: String, said: String): IntRange? {
    fun letters(text: String, places: ArrayList<Int>?) = buildString {
        text.forEachIndexed { at, c ->
            if (c.isLetterOrDigit()) {
                append(c.lowercaseChar())
                places?.add(at)
            }
        }
    }
    val places = ArrayList<Int>()
    val all = letters(shown, places)
    // "cart dot js" is written cart.js.
    val words = said.replace(Regex(" dot (?=[a-z]{2,5}\\b)"), ".").split(' ').map { letters(it, null) }
    val find = words.joinToString("")
    if (find.isEmpty()) return null
    var start = all.indexOf(find)
    var end = start + find.length
    // A short one may also stand in the middle of another word.
    if (start >= 0 && find.length < TELLING && (shown.getOrNull(places[start] - 1)?.isLetterOrDigit() == true || shown.getOrNull(places[end - 1] + 1)?.isLetterOrDigit() == true)) return null
    if (start < 0) {
        if (find.length < TELLING * 2) return null
        // What is said otherwise may stand right at an end: then the mark begins or ends a few words further in.
        val some = (words.size + 2) / 3
        start = (0 until some).firstNotNullOfOrNull { skip -> all.indexOf(words.drop(skip).joinToString("").take(TELLING)).takeIf { it >= 0 } } ?: -1
        val last = if (start < 0) -1 else (0 until some).firstNotNullOfOrNull { skip -> all.indexOf(words.dropLast(skip).joinToString("").takeLast(TELLING), start).takeIf { it >= 0 } } ?: -1
        if (last < 0 || last - start > find.length * 2) return null
        end = last + TELLING
    }
    var after = places[end - 1] + 1
    // With the full stop or bracket right after it.
    while (after < shown.length && !shown[after].isWhitespace() && !shown[after].isLetterOrDigit()) after++
    return places[start] until after
}

/** Enough letters to know one sentence from the next. */
private const val TELLING = 18
