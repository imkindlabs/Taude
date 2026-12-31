// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.text.parts
import app.taude.text.soundOf
import app.taude.text.spokenLanguage
import app.taude.text.together
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AloudTest {
    private fun wav(samples: ByteArray, says: Int = samples.size, bits: Int = 16, before: ByteArray = ByteArray(0)): ByteArray =
        ByteBuffer.allocate(44 + before.size + samples.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(24_000).putInt(48_000).putShort(2).putShort(bits.toShort())
            put(before).put("data".toByteArray()).putInt(says).put(samples)
        }.array()

    @Test
    fun `the sound in a file`() {
        val samples = ByteArray(9) { it.toByte() }
        val sound = soundOf(wav(samples))!!
        assertEquals(24_000 to 1, sound.rate to sound.channels)
        // Half a sample at the end would shift everything after it.
        assertArrayEquals(samples.copyOf(8), sound.samples)
        assertEquals(4, sound.frames)
        // Sent while it was made, it says it is endless.
        assertEquals(4, soundOf(wav(samples, says = -1))!!.frames)
        // Something else may stand before the sound; with an odd length there is one byte more.
        assertArrayEquals(samples.copyOf(8), soundOf(wav(samples, before = "LIST".toByteArray() + byteArrayOf(3, 0, 0, 0, 7, 7, 7, 0)))!!.samples)
    }

    @Test
    fun `what can't be played is no sound`() {
        assertNull(soundOf(ByteArray(0)))
        assertNull(soundOf("{\"detail\":\"no\"} and more words".toByteArray()))
        assertNull(soundOf(wav(ByteArray(8), bits = 24)))
        assertNull(soundOf(wav(ByteArray(8)).copyOf(30)))
        assertNull(soundOf(wav(ByteArray(8), before = "LIST".toByteArray() + byteArrayOf(-1, -1, -1, 127))))
    }

    @Test
    fun `the first piece is short and the next ones grow`() {
        val sure = listOf("Sure.") + List(20) { "This sentence has about fifty letters in it, or so." }
        val sizes = ArrayList<Int>()
        var waiting = sure
        var before = 0
        while (waiting.isNotEmpty()) {
            val count = together(waiting, before)
            before = waiting.take(count).joinToString(" ").length
            sizes += before
            waiting = waiting.drop(count)
        }
        assertEquals(57, sizes[0])
        assertTrue(sizes.dropLast(1).zipWithNext().all { (one, next) -> next >= one })
        assertTrue(sizes.all { it <= 300 })
        assertEquals(sure.joinToString(" ").length, sizes.sum() + sizes.size - 1)
        // A long sentence goes alone, and is never held back.
        assertEquals(1, together(listOf("a".repeat(500), "b"), 0))
        assertEquals(0, together(emptyList(), 100))
    }

    @Test
    fun `text without an end is cut between words`() {
        val long = List(400) { "word$it" }.joinToString(" ")
        val cut = parts(long)
        assertEquals(long, cut.joinToString(" "))
        assertTrue(cut.all { it.length <= 600 })
        assertEquals("x".repeat(2_000), parts("x".repeat(2_000)).joinToString(""))
        assertEquals(listOf("Short."), parts("Short."))
    }

    @Test
    fun `the language of a text`() {
        assertEquals("en", spokenLanguage("The total was wrong because the loop skipped the first price."))
        assertEquals("de", spokenLanguage("Die Summe war falsch, weil der erste Preis nicht gezählt wurde und das ist jetzt behoben."))
        assertEquals("fr", spokenLanguage("Le total était faux parce que la boucle ne comptait pas le premier prix dans la liste."))
        assertEquals("ja", spokenLanguage("合計が間違っていました。最初の価格を数えていなかったからです。"))
        assertEquals("zh", spokenLanguage("总数是错的，因为循环跳过了第一个价格。"))
        assertEquals("uk", spokenLanguage("Сума була неправильна, бо перша ціна не врахована і її пропустили."))
        assertEquals("hi", spokenLanguage("कुल गलत था क्योंकि पहली कीमत छूट गई थी।"))
        assertNull(spokenLanguage("Taude 42"))
        assertNull(spokenLanguage("12:30"))
    }
}
