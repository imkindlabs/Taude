// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Message
import app.bleep.data.Part
import app.bleep.data.Talk
import app.bleep.ui.Answers
import app.bleep.ui.Asked
import app.bleep.ui.Bit
import app.bleep.ui.Bits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsTest {
    private fun ask(id: String, args: String, state: String = "done") = Part(t = Part.TOOL, id = id, name = "ask_user", args = Json.parseToJsonElement(args).jsonObject, state = state)

    private val store = ask("a", """{"question":"Where to\nkeep it?","options":[{"label":"A file","description":"Nothing to set up."},{"label":"A server"}]}""")
    private val what = ask("b", """{"question":"What can visitors do?","multiple":true,"options":["Order","Order, later","Ask"]}""")

    private fun choices(vararg parts: Part, running: Boolean = false, answer: String? = null) = Bits().of(
        Talk(
            null,
            listOfNotNull(
                Message("u", "user", parts = listOf(Part(t = Part.TEXT, x = "Hi"))),
                Message("m", "assistant", parts = parts.toList(), running = running),
                answer?.let { Message("n", "user", parts = listOf(Part(t = Part.TEXT, x = it))) },
            ),
        ),
        emptyList(),
    ).filterIsInstance<Bit.Choice>()

    @Test
    fun `questions asked together are one card`() {
        val card = choices(store, what).single()
        assertEquals(listOf("Where to\nkeep it?", "What can visitors do?"), card.questions.map { it.question })
        assertEquals(listOf(Asked.Option("A file", "Nothing to set up."), Asked.Option("A server", null)), card.questions[0].options)
        assertEquals(listOf(false, true), card.questions.map { it.multiple })
        assertNull(card.answer)
        assertEquals("Order", choices(what, answer = "Order").single().answer)
    }

    @Test
    fun `nothing can be picked while more may come, or in a question that failed`() {
        assertTrue(choices(store, running = true).isEmpty())
        assertTrue(choices(store.copy(state = "failed")).isEmpty())
        assertEquals(1, choices(store.copy(state = "failed"), what).single().questions.size)
    }

    @Test
    fun `answers are written as on the computer and read back`() {
        val asked = choices(store, what).single().questions
        assertEquals("Order, Ask, call me", Answers.words(asked[1], setOf(2, 0), "  call \n me "))
        assertEquals("A file", Answers.together(asked.take(1), listOf("A file")))
        val sent = Answers.together(asked, listOf("A file", "Order, Ask"))
        assertEquals("Where to keep it?\n\u2192 A file\n\nWhat can visitors do?\n\u2192 Order, Ask", sent)
        assertEquals(listOf("Where to keep it?" to "A file", "What can visitors do?" to "Order, Ask"), Answers.read(sent))
        assertEquals(Answers.SKIP, Answers.together(asked, listOf(Answers.SKIP, Answers.SKIP)))
        for (other in listOf("A file", "Do this\n\nand that", "$sent\n\nand hurry")) assertNull(Answers.read(other))
    }

    @Test
    fun `an answer marks what it names`() {
        val asked = choices(store, what).single().questions
        assertEquals(setOf(1), Answers.picked(asked[0], "A server"))
        assertEquals(emptySet<Int>(), Answers.picked(asked[0], "A server, please"))
        assertEquals(setOf(0, 2), Answers.picked(asked[1], "Order, Ask, call me"))
        assertEquals(setOf(1), Answers.picked(asked[1], "Order, later"))
        assertEquals(emptySet<Int>(), Answers.picked(asked[1], null))
    }
}
