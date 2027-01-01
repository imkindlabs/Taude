// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import app.taude.data.NaturalVoice
import app.taude.line.onLeaving
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The natural voice on this phone: engine/voice as a program of its own, which is there while something is read and a
 * short while after. It is asked and answers over the two pipes it was started with.
 */
class Talker(
    private val program: File,
    private val voice: () -> File,
    private val scope: CoroutineScope,
    private val cores: Int,
    private val rests: Long = 30_000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val start: (List<String>) -> Process = { words -> ProcessBuilder(words).redirectError(File("/dev/null")).start() },
) {
    /** False on a phone whose processor the voice was not built for. */
    val able get() = program.exists()

    @Volatile private var slowUntil = Long.MIN_VALUE

    /** This phone just took longer to say something than it lasts. That may pass: a model on it may be writing meanwhile. */
    val slow get() = clock() < slowUntil

    private val one = Mutex()
    private var running: Process? = null
    private var ends: Job? = null
    private val unsaid = HashSet<Int>()

    private var steps = FINE
    private var worked = 0L
    private var lasted = 0L
    private var said = 0

    /** [text] as a sound file, in the language it is written in or else the phone's. */
    suspend fun read(text: String, voice: String, language: String?): ByteArray = one.withLock {
        val tongue = (language ?: Locale.getDefault().language).substringBefore('-').lowercase()
        if (tongue !in LANGUAGES) throw IOException("The natural voice doesn't speak this language")
        if (slow) throw IOException("This phone is too slow for the natural voice")
        ends?.cancel()
        try {
            withContext(Dispatchers.IO) { speak(text, voice.uppercase(), tongue) }
        } finally {
            ends = scope.launch {
                delay(rests)
                one.withLock { stop() }
            }
        }
    }

    private suspend fun speak(text: String, voice: String, language: String): ByteArray {
        while (true) {
            // One line is one request.
            val words = buildString { text.codePoints().forEach { if (it in unsaid || Character.isISOControl(it)) append(' ') else appendCodePoint(it) } }
                .split(' ').filter { it.isNotEmpty() }.joinToString(" ").take(LONGEST)
            if (words.none { it.isLetterOrDigit() }) return silence()
            val began = clock()
            val fresh = running?.isAlive != true
            try {
                return ask("$voice\t$language\t$steps\t$words\n").also { if (!fresh) judge(clock() - began, it) }
            } catch (no: Refused) {
                // It gives up on a sign it doesn't know. Every round takes one away, so this ends.
                val odd = Regex("no entry for codepoint (\\d+)").find(no.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                if (odd == null || odd == 32 || !unsaid.add(odd)) throw no
            }
        }
    }

    private suspend fun ask(line: String): ByteArray {
        val process = running?.takeIf { it.isAlive } ?: start(listOf(program.path, "supertonic", voice().path, cores.coerceIn(1, 4).toString())).also { running = it }
        // Whoever no longer listens must not wait for the end of the sentence, and its sound must not be taken for the next one's.
        val leaves = currentCoroutineContext().job.onLeaving { process.destroy() }
        try {
            process.outputStream.run { write(line.toByteArray()); flush() }
            val from = DataInputStream(process.inputStream)
            val answer = buildString {
                while (true) {
                    val sign = from.read()
                    if (sign < 0) throw EOFException()
                    if (sign == '\n'.code) break
                    append(sign.toChar())
                }
            }
            if (!answer.startsWith("ok ")) throw Refused(answer.removePrefix("no "))
            return ByteArray(answer.drop(3).toInt()).also(from::readFully)
        } catch (no: Refused) {
            throw no
        } catch (no: IOException) {
            stop()
            currentCoroutineContext().ensureActive()
            throw IOException("The natural voice stopped", no)
        } finally {
            leaves.dispose()
        }
    }

    /** The first sentence after a start also loads the voice and says nothing about the phone. */
    private fun judge(took: Long, wave: ByteArray) {
        val head = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
        worked += took
        lasted += (wave.size - 44) * 1000L / head.getInt(28).coerceAtLeast(1)
        if (++said < 2) return
        val share = worked.toDouble() / lasted.coerceAtLeast(1)
        // Many listen a little faster than it is spoken, and something must be left for the rest of the phone.
        if (share > 0.6 && steps == FINE) steps = QUICK else if (share > 0.9) slowUntil = clock() + SLOW_MS
        worked = 0
        lasted = 0
        said = 0
    }

    private fun stop() {
        running?.destroy()
        running = null
    }

    private class Refused(why: String) : IOException(why)

    companion object {
        private const val LONGEST = 4_000
        private const val FINE = 8
        private const val QUICK = 5
        private const val SLOW_MS = 10 * 60_000L
        private val LANGUAGES = "ar bg cs da de el en es et fi fr hi hr hu id it ja ko lt lv nl pl pt ro ru sk sl sv tr uk vi".split(' ').toSet()

        val VOICES = listOf("F", "M").flatMap { kind -> (1..5).map { NaturalVoice("${kind.lowercase()}$it", "$kind$it", kind == "F") } }

        /** The one that was chosen, unless it is a voice only the computer has. */
        fun pick(chosen: String?) = VOICES.firstOrNull { it.id == chosen } ?: VOICES.first()

        /** Of the two that were built, the quick one needs what processors since about 2018 can do. */
        fun program(folder: File, processor: File = File("/proc/cpuinfo")): File {
            val plain = File(folder, "libtaude-voice-plain.so")
            val can = runCatching { processor.readText() }.getOrDefault("")
            return if (plain.exists() && !("asimddp" in can && "asimdhp" in can)) plain else File(folder, "libtaude-voice.so")
        }

        /** A short pause, for a line that is nothing but signs. */
        internal fun silence(rate: Int = 16_000): ByteArray = ByteBuffer.allocate(44 + rate / 5 * 2).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + rate / 5 * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(rate / 5 * 2).array()
    }
}
