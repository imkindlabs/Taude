// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.text.Out
import app.taude.text.ReadOut
import app.taude.text.Reader
import app.taude.text.Sound
import app.taude.text.Written
import app.taude.text.bars
import app.taude.text.loudness
import app.taude.text.placeOf
import app.taude.text.playTime
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReadOutTest {
    private val rate = 4_000

    /** A hundred letters a second, each as loud as the next. */
    private fun wav(text: String): ByteArray {
        val samples = ByteArray(text.length * rate / 100 * 2) { if (it % 2 == 1) 0x20 else 0 }
        return ByteBuffer.allocate(44 + samples.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(samples.size).put(samples)
        }.array()
    }

    /** Hears everything ten times as fast as it is said. */
    private class Ears : Out {
        val parts = ArrayList<Pair<Int, Int>>()
        var held = false
        var ended = false
        private var at = 0
        override suspend fun play(sound: Sound, frame: Int) {
            parts += sound.frames to frame
            at = 0
            while (frame + at < sound.frames) {
                delay(5)
                if (!held) at += sound.rate / 20
            }
        }

        override suspend fun untilHeard() { while (held) delay(5) }
        override fun heard() = at
        override fun hold(on: Boolean) { held = on }
        override fun speed(times: Float) {}
        override fun drop() {}
        override fun end() { ended = true }
    }

    private val said = ArrayList<String>()
    private val good: Reader = { text, _ -> said += text; wav(text) }

    /** In a time of its own, so that a slow machine hears the same. */
    private fun reading(voices: List<Reader> = listOf(good), written: () -> Written, work: suspend CoroutineScope.(ReadOut, Ears) -> Unit = { _, _ -> }): Ears {
        val ears = Ears()
        runTest {
            val reading = ReadOut(ears, voices, written = written)
            val job = launch { reading.run() }
            work(reading, ears)
            job.join()
        }
        assertTrue(ears.ended)
        return ears
    }

    private val long = (1..12).joinToString(" ") { "This is sentence number $it of a text." }

    @Test
    fun `all of it is said once, in order`() {
        reading(written = { Written(0, long, true) })
        assertEquals(long, said.joinToString(" "))
        // The first piece is short, so that it is heard soon.
        assertTrue(said.first().length <= 80)
        assertTrue(said.size < 8)
    }

    @Test
    fun `what is written later is said too, and nothing twice`() {
        var text = "Hello there. "
        var done = false
        reading(written = { Written(0, text, done) }) { reading, _ ->
            delay(400)
            assertEquals(ReadOut.Phase.WAITING, reading.view.value.phase)
            assertTrue(reading.view.value.writing)
            text += "And now the rest of it. It ends here"
            delay(500)
            done = true
        }
        assertEquals("Hello there. And now the rest of it. It ends here", said.joinToString(" "))
    }

    @Test
    fun `notes before a step are not the answer`() {
        var now = Written(-1, "Let me look at this for a moment. ", false)
        reading(written = { now }) { _, _ ->
            delay(300)
            now = Written(2, "", false)
            delay(300)
            now = Written(2, "It is done.", true)
        }
        assertEquals(listOf("Let me look at this for a moment.", "It is done."), said)
    }

    @Test
    fun `held it waits, and goes on where it was`() {
        reading(written = { Written(0, long, true) }) { reading, ears ->
            delay(20)
            reading.hold(true)
            val at = reading.at()
            delay(200)
            assertEquals(ReadOut.Phase.PAUSED, reading.view.value.phase)
            assertEquals(at, reading.at(), 0.11f)
            assertEquals(1, ears.parts.size)
            reading.hold(false)
        }
        assertEquals(long, said.joinToString(" "))
    }

    @Test
    fun `moved it goes on from there`() {
        val ears = reading(written = { Written(0, long, true) }) { reading, _ ->
            delay(40)
            reading.seek(reading.view.value.seconds - 0.2f)
            assertEquals(reading.view.value.seconds - 0.2f, reading.at(), 0.15f)
            assertTrue(reading.saying().orEmpty().contains("12"))
        }
        // From the middle of the last piece, to its end.
        assertTrue(ears.parts.last().second > 0)
        assertTrue(said.last().endsWith("number 12 of a text."))
    }

    @Test
    fun `when a voice fails the next one reads the rest`() {
        var left = 2
        val weak: Reader = { text, _ -> if (left-- > 0) { said += text; wav(text) } else throw IOException("gone") }
        reading(listOf(weak, good), { Written(0, long, true) })
        assertEquals(long, said.joinToString(" "))
    }

    @Test
    fun `without a voice it says so`() = runTest {
        val none: Reader = { _, _ -> throw IOException("no") }
        try {
            ReadOut(Ears(), listOf(none)) { Written(0, "Hello.", true) }.run()
            fail()
        } catch (no: IOException) {
            assertTrue(no.message!!.isNotBlank())
        }
    }

    @Test
    fun `nothing to read is over at once`() {
        reading(written = { Written(0, "```\ncode\n```", true) })
        assertTrue(said.isEmpty())
    }

    @Test
    fun `the line of bars follows the sound`() {
        val quiet = Sound(rate, 1, ByteArray(rate * 2))
        assertEquals(20, loudness(quiet).size)
        assertEquals(0f, loudness(quiet).max(), 0f)
        val view = ReadOut.View(pieces = listOf(1f to FloatArray(20) { 1f }, 1f to null), rest = 2f)
        assertEquals(4f, view.seconds, 0f)
        val shown = bars(view, 8)
        assertEquals(listOf(1f, 1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f), shown.toList())
    }

    @Test
    fun `time as on any player`() {
        assertEquals("0:00", playTime(-1f))
        assertEquals("1:05", playTime(65.9f))
        assertEquals("1:00:09", playTime(3609f))
    }

    @Test
    fun `the sentence is found in the text it stands in`() {
        val shown = "First (a note). The total is 42% now! Yes."
        fun found(said: String) = placeOf(shown, said)?.let { shown.substring(it.first, it.last + 1) }
        assertEquals("First (a note).", found("First a note."))
        assertEquals("The total is 42% now!", found("The total is 42% now!"))
        assertEquals("Yes.", found("Yes."))
        // Its ends are enough when a sign in the middle was said as a word.
        val much = "The price went from 10 € to 12 € within a single week this year."
        assertEquals(much, placeOf(much, "The price went from 10 euros to 12 euros within a single week this year.")?.let { much.substring(it.first, it.last + 1) })
        val files = "The shop has a cart now. cart.js adds up price times amount for every line. 5 ms later the page shows the total."
        fun at(said: String) = placeOf(files, said)?.let { files.substring(it.first, it.last + 1) }
        assertEquals("cart.js adds up price times amount for every line.", at("cart dot js adds up price times amount for every line."))
        // Said otherwise at its beginning: the mark begins after that.
        assertEquals("later the page shows the total.", at("5 milliseconds later the page shows the total."))
        assertNull(placeOf("Yesterday it rained.", "Yes."))
        assertNull(placeOf(shown, "Something else entirely stands here and is long enough."))
        assertFalse(placeOf(shown, "") != null)
    }
}
