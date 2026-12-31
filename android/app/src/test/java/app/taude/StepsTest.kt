// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Left
import app.taude.data.Part
import app.taude.data.Picture
import app.taude.ui.StepWords
import app.taude.ui.stepNoun
import app.taude.ui.stepWords
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line over a group of steps says only what really happened. */
class StepsTest {
    private fun step(name: String, state: String = "done", path: String = "") =
        Part(t = Part.TOOL, name = name, state = state, args = JsonObject(if (path.isEmpty()) emptyMap() else mapOf("path" to JsonPrimitive(path))))

    @Test
    fun `counts commands and changed files`() {
        val words = stepWords(listOf(step("terminal"), step("python"), step("edit_file", path = "a.py"), step("edit_file", path = "a.py")), null)
        assertEquals(StepWords("Ran 2 commands, changed a file", 0, 0), words)
    }

    @Test
    fun `what a command left behind is said by its name`() {
        val word = step("python").copy(files = listOf(Left("/a/trip-plan.docx", "trip-plan.docx")))
        val chart = step("python").copy(pictures = listOf(Picture("/a/orders.png", "orders.png")))
        assertEquals("Created trip-plan.docx", stepWords(listOf(word), null).text)
        assertEquals("Created 2 files, ran a command", stepWords(listOf(word, chart, word, step("terminal")), null).text)
    }

    @Test
    fun `a denied command was not run`() {
        val parts = listOf(step("terminal", "denied"))
        assertEquals(StepWords("", 0, 1), stepWords(parts, null))
        assertEquals("a command", stepNoun(parts, "denied"))
        assertEquals(StepWords("Ran a command", 0, 1), stepWords(parts + step("terminal"), null))
    }

    @Test
    fun `a command that waits for an answer was not run either`() {
        assertEquals(StepWords("", 0, 0), stepWords(listOf(step("terminal", "ask")), null))
    }

    @Test
    fun `what a stop came before was skipped, not run and not denied`() {
        assertEquals(StepWords("Skipped a command", 0, 0), stepWords(listOf(step("terminal", "skipped")), null))
        assertEquals(StepWords("Ran a command, skipped a change", 0, 0), stepWords(listOf(step("terminal"), step("edit_file", "skipped", "a.py")), null))
        assertEquals(StepWords("Stopped a change", 0, 0), stepWords(listOf(step("edit_file", "stopped", "a.py")), null))
    }

    @Test
    fun `a failed change changed nothing, a failed command did run`() {
        assertEquals(StepWords("", 1, 0), stepWords(listOf(step("edit_file", "failed", "a.py")), null))
        assertEquals(StepWords("Ran a command", 1, 0), stepWords(listOf(step("terminal", "failed")), null))
        assertEquals("2 searches", stepNoun(listOf(step("web_search", "failed"), step("web_search", "failed")), "failed"))
    }

    @Test
    fun `thinking is only told when nothing else was tried`() {
        val thought = Part(t = Part.THINK, x = "hm")
        assertEquals("Thought about it", stepWords(listOf(thought), null).text)
        assertEquals("", stepWords(listOf(thought, step("terminal", "denied")), null).text)
    }
}
