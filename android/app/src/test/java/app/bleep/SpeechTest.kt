// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.text.Finished
import app.bleep.text.Sentences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTest {
    /** Hands the text over letter by letter, the way it is written, and says what was read out. */
    private fun read(text: String, code: String = ""): List<String> {
        val sentences = Sentences(code)
        return (1..text.length).flatMap { sentences.next(text.take(it), done = false) } + sentences.next(text, done = true)
    }

    @Test
    fun `it reads sentence by sentence and loses nothing`() {
        assertEquals(listOf("Hey, what's up?", "Doing good!", "And you"), read("Hey, what's up? Doing good! And you"))
        assertEquals(listOf("One.", "Two."), read("One.\n\nTwo."))
        assertEquals(emptyList<String>(), read("  \n "))
    }

    @Test
    fun `a sentence is only read once it is whole`() {
        val sentences = Sentences()
        assertEquals(emptyList<String>(), sentences.next("It costs 3.", done = false))
        assertEquals(emptyList<String>(), sentences.next("It costs 3.50 euros", done = false))
        assertEquals(listOf("It costs 3.50 euros."), sentences.next("It costs 3.50 euros. Is", done = false))
        assertEquals(listOf("Is that fine?"), sentences.next("It costs 3.50 euros. Is that fine?", done = true))
        assertEquals(emptyList<String>(), sentences.next("It costs 3.50 euros. Is that fine?", done = true))
    }

    @Test
    fun `full stops inside a sentence`() {
        assertEquals(listOf("Ask Dr. Lee, e.g. on Monday.", "Then go."), read("Ask Dr. Lee, e.g. on Monday. Then go."))
        assertEquals(listOf("So do I.", "Good."), read("So do I. Good."))
        assertEquals(listOf("She said \"no.\"", "He left."), read("She said \"no.\" He left."))
    }

    @Test
    fun `marks are not read out`() {
        assertEquals(listOf("Plan", "First bold and code.", "See the page."), read("## Plan\n- First **bold** and `code`.\n- See [the page](https://x.y/z?a=1)."))
        assertEquals(listOf("Look at a link now."), read("Look at https://x.y/z now."))
        assertEquals(listOf("Name, Age", "Ada, 36"), read("| Name | Age |\n|---|---|\n| Ada | 36 |"))
        assertEquals(listOf("Nice."), read("Nice. 🎉👍"))
    }

    @Test
    fun `code is named and not spelled`() {
        assertEquals(listOf("Try this:", "The code is in the chat.", "That is all."), read("Try this:\n```kotlin\nval a = 1. + 2\n```\nThat is all.", "The code is in the chat."))
        assertEquals(listOf("Try this:"), read("Try this:\n```\nval a = 1"))
    }

    @Test
    fun `a long beginning is said before its end is written`() {
        val long = "word ".repeat(32).trim() + ", and then it goes on for a while without any end"
        assertEquals(1, Sentences().next(long, done = false).size)
    }

    @Test
    fun `other languages end their sentences too`() {
        assertEquals(listOf("你好。", "再见。"), read("你好。再见。"))
        assertEquals(listOf("नमस्ते।", "कैसे हो?"), read("नमस्ते। कैसे हो?"))
    }

    private fun Finished.hear(volume: Double, seconds: Double): Double? {
        repeat((seconds * 15).toInt()) { i -> if (heard(volume, 66)) return i / 15.0 }
        return null
    }

    /** Speech is never even: between words the room can be heard. */
    private fun Finished.speech(seconds: Double, loud: Double, room: Double): Double? {
        repeat((seconds * 15).toInt()) { i -> if (heard(if (i % 9 == 8) room * 1.1 else loud, 66)) return i / 15.0 }
        return null
    }

    @Test
    fun `it is over a second after the last word`() {
        val end = Finished()
        assertEquals(null, end.hear(80.0, 3.0))
        assertFalse(end.talking)
        assertEquals(null, end.speech(4.0, 3_000.0, 80.0))
        assertTrue(end.talking)
        assertEquals(1.1, end.hear(80.0, 3.0)!!, 0.15)
    }

    @Test
    fun `a short pause is not the end`() {
        val end = Finished()
        end.speech(2.0, 3_000.0, 80.0)
        assertEquals(null, end.hear(80.0, 0.7))
        assertEquals(null, end.speech(1.0, 3_000.0, 80.0))
        assertTrue(end.hear(80.0, 2.0) != null)
    }

    @Test
    fun `a loud room does not keep it waiting`() {
        val end = Finished()
        end.hear(900.0, 4.0)
        end.speech(3.0, 5_000.0, 900.0)
        assertTrue(end.talking)
        assertTrue(end.hear(900.0, 2.0) != null)
    }

    @Test
    fun `a click is nobody speaking`() {
        val end = Finished()
        end.hear(80.0, 1.0)
        end.heard(6_000.0, 66)
        end.heard(4_000.0, 66)
        assertEquals(null, end.hear(80.0, 5.0))
        assertFalse(end.talking)
    }
}
