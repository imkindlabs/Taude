// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Ask
import app.taude.data.Part
import app.taude.ui.askLine
import app.taude.ui.seenWhole
import app.taude.ui.stepTitle
import app.taude.ui.stepWords
import app.taude.ui.wishOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a model does on GitHub is told in words, and nothing of it is allowed unseen. */
class GitHubTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject
    private fun step(json: String, state: String = "done") = Part(t = Part.TOOL, name = "github", state = state, args = args(json))

    @Test
    fun `a step says what it does, did, or was to do`() {
        val push = """{"action":"push","repository":"ada/shop","branch":"main"}"""
        assertEquals("Pushing main to ada/shop", stepTitle(step(push, "run")))
        assertEquals("Pushed main to ada/shop", stepTitle(step(push)))
        listOf("failed", "denied", "ask").forEach { assertEquals("Push main to ada/shop", stepTitle(step(push, it))) }
        assertEquals("Read issue #12", stepTitle(step("""{"action":"view_issue","number":12}""")))
        assertEquals("Read issue #12", stepTitle(step("""{"action":"view_issue","number":"#12"}""")))
        assertEquals("Used GitHub", stepTitle(step("""{"action":"something_new"}""")))
        assertEquals("Used GitHub", stepTitle(step("{}")))
    }

    @Test
    fun `the line over the steps names a single one and counts several`() {
        val commit = step("""{"action":"commit","text":"Fix the cart"}""")
        val failed = step("""{"action":"push","repository":"ada/shop","branch":"main"}""", "failed")
        assertEquals("Committed the changes", stepWords(listOf(commit), null).text)
        assertEquals("Used GitHub 2 times", stepWords(listOf(commit, commit), null).text)
        assertEquals("Committed the changes" to 1, stepWords(listOf(commit, failed), null).let { it.text to it.failed })
    }

    @Test
    fun `everything in a call is shown before it is allowed`() {
        assertEquals("Push main to ada/shop", wishOf("github", args("""{"action":"push","repository":"ada/shop","branch":"main"}"""), null).text)
        val pull = """{"action":"open_pull_request","repository":"ada/shop","title":"Cart","text":"Adds it","branch":"cart","base":"main"}"""
        assertEquals("Open a pull request\nRepository: ada/shop\nTitle: Cart\nText: Adds it\nBranch: cart\nInto: main", wishOf("github", args(pull), null).text)
        val commit = wishOf("github", args("""{"action":"commit","text":"Fix","paths":["a.py","b.py"]}"""), null)
        assertEquals("Commit the changes\nMessage: Fix\nFiles: a.py, b.py", commit.text)
        assertEquals(emptyList<String>(), commit.notes)
        assertEquals("action: something_new\nforce: true", wishOf("github", args("""{"action":"something_new","force":true}"""), null).text)
    }

    @Test
    fun `a notification says what it is about first`() {
        fun line(tool: String, json: String) = args(json).let { askLine(Ask("1", tool, it), wishOf(tool, it, null)) }
        assertEquals("Push main to ada/shop", line("github", """{"action":"push","repository":"ada/shop","branch":"main"}"""))
        assertEquals("Run: npm test", line("terminal", """{"command":"npm test"}"""))
        assertEquals("Wants to change a.py", line("edit_file", """{"path":"a.py","edits":[{"old_string":"","new_string":"x"}]}"""))
    }

    @Test
    fun `allow stands in a notification only when all of it can be read there`() {
        fun whole(tool: String, json: String) = args(json).let { seenWhole(Ask("1", tool, it), wishOf(tool, it, null)) }
        assertTrue(whole("github", """{"action":"push","repository":"ada/shop","branch":"main"}"""))
        assertTrue(whole("terminal", """{"command":"npm test"}"""))
        assertFalse(whole("terminal", """{"command":"python -m unittest discover -s tests -v"}"""))
        assertFalse(whole("terminal", """{"command":"npm test\nnpm publish"}"""))
        assertFalse(whole("terminal", """{"command":"rm -rf old"}"""))
        assertFalse(whole("github", """{"action":"commit","text":"Fix"}"""))
        assertFalse(whole("edit_file", """{"path":"a.py","edits":[{"old_string":"","new_string":"x"}]}"""))
    }

    @Test
    fun `a repository for everyone stands out`() {
        fun wish(private: String) = wishOf("github", args("""{"action":"create_repository","repository":"ada/shop"$private}"""), null)
        assertEquals("Create the public repository ada/shop" to listOf("Everyone can see it"), wish(""","private":false""").let { it.text to it.dangers })
        listOf("", ""","private":true""", ""","private":"false"""").forEach {
            assertEquals("Create the private repository ada/shop" to emptyList<String>(), wish(it).let { w -> w.text to w.dangers })
        }
    }
}
