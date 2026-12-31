// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.text.LiveWords
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveWordsTest {
    private val rate = 1_000
    private fun speech(seconds: Double) = tone(seconds, 6_000.0)
    private fun quiet(seconds: Double) = tone(seconds, 60.0)
    private fun tone(seconds: Double, loud: Double): ByteArray = ByteArray((seconds * rate).toInt() * 2).also { raw ->
        for (i in 0 until raw.size / 2) {
            val value = (sin(i * 2 * PI / 20) * loud).toInt()
            raw[2 * i] = value.toByte()
            raw[2 * i + 1] = (value shr 8).toByte()
        }
    }

    /** Hears one word for every second it gets. */
    private val asked = ArrayList<Int>()
    private fun words() = LiveWords(rate) { sound -> (sound.size / rate / 2).also(asked::add).let { n -> List(n) { "w" }.joinToString(" ") } }

    @Test
    fun `it tells speech from a quiet room`() {
        assertTrue(words().loud(quiet(2.0) + speech(0.3)))
        assertFalse(words().loud(quiet(5.0)))
        assertFalse(words().loud(ByteArray(0)))
        assertFalse(words().loud(ByteArray(1)))
    }

    @Test
    fun `silence is never sent`() = runBlocking {
        val live = words()
        live.look(quiet(4.0))
        assertEquals("", live.finish(quiet(6.0)))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `the words grow with what is said`() = runBlocking {
        val live = words()
        live.look(speech(2.0))
        assertEquals("w w", live.words)
        live.look(speech(4.0))
        assertEquals("w w w w", live.words)
        // Nothing came after it, so there is nothing to ask again.
        assertEquals("w w w w", live.finish(speech(4.0) + quiet(1.0)))
        assertEquals(listOf(2, 4), asked)
        assertEquals("w w w w w w", live.finish(speech(6.0)))
    }

    @Test
    fun `after a pause only what is new is heard again`() = runBlocking {
        val live = words()
        val first = speech(9.0) + quiet(1.0)
        live.look(first)
        live.look(first + speech(2.0))
        assertEquals(listOf(10, 2), asked)
        assertEquals(12, live.words.split(" ").size)
    }

    @Test
    fun `without a pause it is settled too`() = runBlocking {
        val live = words()
        live.look(speech(25.0))
        live.look(speech(27.0))
        assertEquals(listOf(25, 2), asked)
    }

    @Test
    fun `a stretch that was not heard is not lost`() = runBlocking {
        var broken = true
        val live = LiveWords(rate) { if (broken) throw java.io.IOException("away") else "all of it" }
        runCatching { live.look(speech(3.0)) }
        assertEquals("", live.words)
        broken = false
        assertEquals("all of it", live.finish(speech(3.0)))
    }
}
