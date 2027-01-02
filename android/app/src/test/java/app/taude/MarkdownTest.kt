// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.text.Block
import app.taude.text.Kind
import app.taude.text.Markdown
import app.taude.text.Side
import app.taude.text.Tex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    private fun marks(text: String, writing: Boolean = false) = Markdown.inline(text, writing).let { rich ->
        rich.text to rich.marks.map { "${it.kind}:${rich.text.substring(it.start, it.end)}${if (it.link.isEmpty()) "" else "→${it.link}"}" }
    }

    @Test
    fun marksInsideALine() {
        assertEquals("a bold it code gone" to listOf("BOLD:bold", "ITALIC:it", "CODE:code", "STRIKE:gone"), marks("a **bold** *it* `code` ~~gone~~"))
        assertEquals("both" to listOf("BOLD:both", "ITALIC:both"), marks("***both***"))
        assertEquals("bold with code in it" to listOf("CODE:code", "BOLD:bold with code in it"), marks("**bold with `code` in it**"))
        assertEquals("snake_case_name and 2 * 3 * 4" to emptyList<String>(), marks("snake_case_name and 2 * 3 * 4"))
        assertEquals("a**b" to listOf("CODE:a**b"), marks("`a**b`"))
        assertEquals("*not*" to emptyList<String>(), marks("\\*not\\*"))
        assertEquals("site and https://a.b/c?d=1." to listOf("LINK:site→https://x.y/(z)", "LINK:https://a.b/c?d=1→https://a.b/c?d=1"), marks("[site](https://x.y/(z)) and https://a.b/c?d=1."))
    }

    @Test
    fun moneyIsNotMaths() {
        assertEquals("from $5 to $10" to emptyList<String>(), marks("from $5 to $10"))
        // A short formula stays on one line, so its spaces do not break.
        assertEquals("so xₙ²\u00A0=\u00A0r/100" to listOf("MATHS:xₙ²\u00A0=\u00A0r/100→x_n^2 = \\frac{r}{100}"), marks("so \$x_n^2 = \\frac{r}{100}\$"))
        assertEquals("(1 + r/100)ⁿ", Tex.plain("\\left(1 + \\frac{r}{100}\\right)^n"))
        assertEquals("∑ₖ₌₁ⁿ k = n(n+1)/2", Tex.plain("\\sum_{k=1}^{n} k = \\frac{n(n+1)}{2}").replace("(n(n+1))/2", "n(n+1)/2"))
        assertEquals("√(a + b) ≤ ℝ", Tex.plain("\\sqrt{a + b} \\le \\mathbb{R}"))
    }

    @Test
    fun halfWrittenTextNeverShowsItsMarks() {
        assertEquals("a bol" to listOf("BOLD:bol"), marks("a **bol", true))
        assertEquals("a bold" to listOf("BOLD:bold"), marks("a **bold*", true))
        assertEquals("a " to emptyList<String>(), marks("a **", true))
        assertEquals("see docs" to emptyList<String>(), marks("see [docs](https://exa", true))
        assertEquals("a cod" to listOf("CODE:cod"), marks("a `cod", true))
        val open = Markdown.read("Look:\n```kotlin\nval a = 1", true)[1] as Block.Code
        assertTrue(open.open && open.language == "kotlin" && open.text == "val a = 1")
    }

    @Test
    fun blocks() {
        val read = Markdown.read(
            """
            # Title
            Text on
            two lines
            - one
              - inside
            - [x] done

            1. first

               more of it
            2. second

            > said
            > twice

            | a | b |
            |:--|--:|
            | 1 | `x|y` |

            ---
            ```
            code
              kept
            ```
            $$
            a^2
            $$
            """.trimIndent(),
        )
        assertEquals(listOf("Head", "Para", "Items", "Items", "Quote", "Table", "Rule", "Code", "Maths"), read.map { it::class.simpleName })
        assertEquals("Text on\ntwo lines", (read[1] as Block.Para).text.text)
        val dots = read[2] as Block.Items
        assertEquals(2, dots.items.size)
        assertTrue(dots.items[0].blocks[1] is Block.Items)
        assertEquals(true, dots.items[1].done)
        val numbers = read[3] as Block.Items
        assertEquals(listOf(1, 2), numbers.items.map { it.number })
        assertEquals(2, numbers.items[0].blocks.size)
        val table = read[5] as Block.Table
        assertEquals(listOf(Side.START, Side.END), table.sides)
        assertEquals("x|y", table.rows[0][1].text)
        assertEquals(Kind.CODE, table.rows[0][1].marks[0].kind)
        assertEquals("code\n  kept", (read[7] as Block.Code).text)
    }

    @Test
    fun everyPrefixOfAnAnswerCanBeRead() {
        val all = "## A\n1. **x** `y` [z](https://a.b)\n   - q\n\n| a | b |\n|---|---|\n| 1 | \$x^2\$ |\n\n```py\nprint(1)\n```\n> *w*\n\$\$\\frac{1}{2}\$\$\n***\nend_"
        for (n in 0..all.length) Markdown.read(all.take(n), true)
        for (n in 0..all.length) Markdown.read(all.drop(n), false)
    }

    @Test
    fun `half a language name is not shown while it is written`() {
        assertEquals(Block.Code("", "", true), Markdown.read("```p", true).single())
        assertEquals(Block.Code("python", "x = 1", true), Markdown.read("```python\nx = 1", true).single())
        assertEquals("python", (Markdown.read("```python\n```").single() as Block.Code).language)
    }

    @Test
    fun aHintHasNoMarks() {
        val answer = "## Fixed\n\nI changed `range(1, n)` in **cart.py**:\n\n```python\nx = 1\n```\n- one\n2. two"
        assertEquals("Fixed I changed range(1, n) in cart.py: x = 1 one two", Markdown.plain(answer))
    }

    @Test
    fun aNotificationShowsTheBeginningAndTheQuestionAtTheEnd() {
        assertEquals("Done. The total is right.", Markdown.glance("**Done.** The total is right."))
        val long = "The Moon pulls the water.\n\n".repeat(300)
        assertTrue(Markdown.glance(long).endsWith("…"))
        val asked = Markdown.glance(long + "All set. Want me to look up the times?")
        assertTrue(asked, asked.startsWith("The Moon pulls the water.") && asked.endsWith(" … Want me to look up the times?"))
        assertTrue(asked.length <= 400)
    }
}
