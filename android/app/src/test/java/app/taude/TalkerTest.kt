// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.phone.Talker
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TalkerTest {
    @get:Rule val place = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = ArrayList<Program>()
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private var answer: (String) -> ByteArray? = { ok(second) }
    private var now = 0L

    /** One second of sound. */
    private val second = Talker.silence(16_000).copyOf(44 + 32_000)
    private fun ok(sound: ByteArray) = "ok ${sound.size}\n".toByteArray() + sound

    @After fun close() {
        scope.cancel()
        started.forEach { it.destroy() }
    }

    /** Plays the voice: answers every line, or stays silent when there is no answer. */
    private inner class Program(val command: List<String>) : Process() {
        private val over = CountDownLatch(1)
        private val lines = PipedInputStream(1 shl 16)
        private val toLines = PipedOutputStream(lines)
        private val answers = PipedInputStream(1 shl 17)
        private val toAnswers = PipedOutputStream(answers)

        init {
            Thread({
                runCatching {
                    lines.bufferedReader().forEachLine { line ->
                        asked += line
                        answer(line)?.let { toAnswers.write(it); toAnswers.flush() }
                    }
                }
            }, "voice").apply { isDaemon = true }.start()
        }

        override fun getOutputStream(): OutputStream = toLines
        override fun getInputStream(): InputStream = answers
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int { over.await(); return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit) = over.await(timeout, unit)
        override fun exitValue(): Int = if (isAlive) throw IllegalThreadStateException() else 0
        override fun isAlive() = over.count > 0
        override fun destroy() {
            over.countDown()
            toAnswers.close()
            toLines.close()
        }
    }

    private fun talker(rests: Long = 60_000) = Talker(File(place.root, "libtaude-voice.so"), { File("voice.gguf") }, scope, 8, rests, { now }) { words -> Program(words).also { started += it } }
    private fun <T> soon(work: suspend CoroutineScope.() -> T): T = runBlocking { withTimeout(10_000, work) }

    @Test fun `it is started once and reads one sentence after the other`() = soon {
        val talker = talker()
        assertArrayEquals(second, talker.read("Hello\tthere.\nHow are you?", "f2", "en-US"))
        talker.read("Gut.", "m1", "de")
        assertEquals(listOf("F2\ten\t8\tHello there. How are you?", "M1\tde\t8\tGut."), asked)
        // Four of the processor's cores are enough.
        assertEquals(listOf("supertonic", "voice.gguf", "4"), started.single().command.drop(1))
    }

    @Test fun `a sign it doesn't know is left out from then on`() = soon {
        answer = { line -> if ('→' in line) "no no entry for codepoint 8594\n".toByteArray() else ok(second) }
        val talker = talker()
        talker.read("A → B", "f1", "en")
        talker.read("C → D", "f1", "en")
        assertEquals(listOf("F1\ten\t8\tA → B", "F1\ten\t8\tA B", "F1\ten\t8\tC D"), asked)
        // Nothing but signs is a short pause.
        assertTrue(talker.read("→ *", "f1", "en").size > 44)
        assertEquals(3, asked.size)
    }

    @Test fun `another refusal, and a language it can't speak, are for the next voice`() {
        answer = { "no out of memory\n".toByteArray() }
        val talker = talker()
        assertThrows(IOException::class.java) { soon { talker.read("Hello", "f1", "en") } }
        assertThrows(IOException::class.java) { soon { talker.read("你好", "f1", "zh") } }
        assertEquals(1, asked.size)
    }

    @Test fun `whoever stops listening doesn't wait, and the next one hears their own sentence`() = soon {
        answer = { line -> if ("first" in line) null else ok(second) }
        val talker = talker()
        val first = async(Dispatchers.Default) { talker.read("The first", "f1", "en") }
        while (asked.isEmpty()) delay(5)
        first.cancelAndJoin()
        assertArrayEquals(second, talker.read("The second", "f1", "en"))
        assertEquals(2, started.size)
        assertFalse(started.first().isAlive)
    }

    @Test fun `a program that ends is an error, and is started again for the next sentence`() = soon {
        answer = { line -> started.last().destroy(); null }
        val talker = talker()
        assertThrows(IOException::class.java) { soon { talker.read("Hello", "f1", "en") } }
        answer = { ok(second) }
        assertArrayEquals(second, talker.read("Hello", "f1", "en"))
    }

    @Test fun `it goes away when nothing was read for a while`() = soon {
        talker(rests = 50).read("Hello", "f1", "en")
        while (started.single().isAlive) delay(5)
    }

    @Test fun `a slow phone takes fewer steps, and one that is still too slow leaves it to Android`() = soon {
        var takes = 900L
        answer = { now += takes; ok(second) }
        val talker = talker()
        repeat(4) { talker.read("Hello", "f1", "en") }
        // The first sentence, which also loads the voice, doesn't count; two do.
        assertEquals(listOf("8", "8", "8", "5"), asked.map { it.split('\t')[2] })
        assertFalse(talker.slow)
        takes = 1_300
        talker.read("Hello", "f1", "en")
        assertTrue(talker.slow)
        assertThrows(IOException::class.java) { soon { talker.read("Hello", "f1", "en") } }
        now += 11 * 60_000
        assertFalse(talker.slow)
    }

    @Test fun `an older processor gets the plain program`() {
        val quick = File(place.root, "libtaude-voice.so").apply { writeText("x") }
        val cpu = File(place.root, "cpuinfo").apply { writeText("Features : fp asimd asimdhp asimddp") }
        assertEquals(quick, Talker.program(place.root, cpu))
        val plain = File(place.root, "libtaude-voice-plain.so").apply { writeText("x") }
        assertEquals(quick, Talker.program(place.root, cpu))
        cpu.writeText("Features : fp asimd")
        assertEquals(plain, Talker.program(place.root, cpu))
    }

    @Test fun `a voice only the computer has gives way to one of the phone's`() {
        assertEquals("m3", Talker.pick("m3").id)
        assertEquals("f1", Talker.pick("alba").id)
        assertEquals(10, Talker.VOICES.size)
    }
}
