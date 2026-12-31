// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Info
import app.taude.data.Left
import app.taude.data.Message
import app.taude.data.Part
import app.taude.data.Picture
import app.taude.data.Talk
import app.taude.text.Block
import app.taude.ui.Aim
import app.taude.ui.Bit
import app.taude.ui.Bits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitsTest {
    private val half = "First this.\n\n\\[ \\sum_{k=1}^{n} k ="

    private fun rows(failed: Boolean, incomplete: String? = null, text: String = half) = Bits().of(
        Talk(null, listOf(Message("u", "user", parts = listOf(Part(t = Part.TEXT, x = "Hi"))), Message("a", "assistant", parts = listOf(Part(t = Part.TEXT, x = text)), failed = failed, info = Info(incomplete = incomplete)))),
        emptyList(),
    )

    @Test
    fun `a formula that was cut off is still drawn as one`() {
        for (rows in listOf(rows(true), rows(false, "cancelled"))) {
            val last = rows.filterIsInstance<Bit.Prose>().last()
            assertEquals(Block.Maths("\\sum_{k=1}^{n} k ="), last.block)
            assertTrue(!last.growing)
        }
    }

    @Test
    fun `a finished text is not guessed at`() {
        assertTrue(rows(false).filterIsInstance<Bit.Prose>().none { it.block is Block.Maths })
    }

    @Test
    fun `a failed answer ends with what went wrong`() {
        val wrong = rows(true).last() as Bit.Wrong
        assertEquals("u", wrong.question)
        assertTrue(wrong.last)
    }

    @Test
    fun `a search leads to the paragraph with the words`() {
        val rows = rows(false, text = "Money first.\n\nThen the **Balance** grows.\n\n| Year | Total |\n|---|---|\n| 1 | 5 |")
        assertEquals("a-0-1", rows[Aim("t", "a", listOf("balance", "grows")).rowIn(rows)].key)
        assertEquals("a-0-2", rows[Aim("t", "a", listOf("total")).rowIn(rows)].key)
        // Words that only the thinking holds: where the message begins.
        assertEquals("a-0-0", rows[Aim("t", "a", listOf("elsewhere")).rowIn(rows)].key)
        assertEquals("u", rows[Aim("t", "u", listOf("hi")).rowIn(rows)].key)
        assertEquals(-1, Aim("t", "gone", listOf("hi")).rowIn(rows))
    }

    @Test
    fun `what the steps made comes after them, and a file written twice is there once`() {
        fun step(vararg files: Left, pictures: List<Picture> = emptyList()) = Part(t = Part.TOOL, name = "python", state = "done", files = files.toList(), pictures = pictures)
        val parts = listOf(step(Left("/s/a.csv", "a.csv", 10)), step(Left("/s/a.csv", "a.csv", 25), Left("/s/b.pdf", "b.pdf"), pictures = listOf(Picture("/s/c.png"))), Part(t = Part.TEXT, x = "Done."), step(Left("/s/late.txt")))
        val rows = Bits().of(Talk(null, listOf(Message("a", "assistant", parts = parts))), emptyList())
        assertEquals(listOf("Steps", "Pictures", "Files", "Prose", "Steps", "Files", "End"), rows.map { it::class.simpleName })
        assertEquals(listOf<Long?>(25, null), rows.filterIsInstance<Bit.Files>().first().files.map { it.size })
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun `pictures the model looked at stand in one row, apart from those it made`() {
        fun step(name: String, src: String) = Part(t = Part.TOOL, name = name, state = "done", pictures = listOf(Picture(src)))
        val seen = "/api/linked/threads/t/messages/a/pictures/"
        val parts = listOf(step("view_image", "${seen}1"), step("python", "/s/plot.png"), step("mcp__pages__shot", "${seen}2"), step("view_image", "${seen}3"))
        val rows = Bits().of(Talk(null, listOf(Message("a", "assistant", parts = parts))), emptyList())
        assertEquals(listOf("Steps", "Looked", "Pictures", "End"), rows.map { it::class.simpleName })
        assertEquals(listOf("1", "2", "3"), rows.filterIsInstance<Bit.Looked>().single().parts.map { it.src.substringAfterLast('/') })
        assertEquals("${seen}1?thumb=480", Picture("${seen}1").small)
        assertEquals("/s/plot.png", Picture("/s/plot.png").small)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }
}
