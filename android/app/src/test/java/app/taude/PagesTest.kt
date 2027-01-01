// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.stopped
import app.taude.data.ImageState
import app.taude.data.Machine
import app.taude.data.Model
import app.taude.data.Models
import app.taude.data.Pull
import app.taude.data.Row
import app.taude.data.Running
import app.taude.data.onComputer
import app.taude.data.settle
import app.taude.data.Settings
import app.taude.line.Line
import app.taude.ui.Piece
import app.taude.ui.diffPieces
import app.taude.ui.grouped
import app.taude.ui.opened
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers as the computer writes them, with everything in them the phone does not know. */
class PagesTest {
    private inline fun <reified T> read(text: String): T = Line.json.decodeFromString<T>(text)

    @Test
    fun `models, with one from a provider and none running`() {
        val models = read<Models>("""{"models":[{"id":"external::ab::small","name":"small","loaded":true,"sees":true,"from":"Mine","kind":"llama_cpp","efforts":[]}],"now":null}""")
        assertEquals("Mine", models.models.single().from)
        assertNull(models.now)
    }

    @Test
    fun `a model that was picked and then taken away does not leave a chat stuck`() {
        val far = Model("external::a::one", "one", loaded = true, from = "A")
        val here = Model("own", "own", loaded = false)
        val running = Running("own")
        assertEquals(far, Models(listOf(far, here)).settle(far.id, running, fresh = false))
        assertNull(Models(listOf(here)).settle(far.id, running, fresh = false))
        assertNull(Models(listOf(far, here)).settle(here.id, Running("other"), fresh = false))
        assertEquals("external::b::two", Models().settle("external::b::two", null, fresh = false)?.id)
    }

    @Test
    fun `a chat never goes to a company by itself`() {
        val far = Model("external::a::one", "one", loaded = true, from = "A")
        val here = Model("maker/Small-GGUF", "Small-GGUF", loaded = false)
        val all = Models(listOf(far, here))
        // The model on the computer stopped, or another company answered before.
        assertNull(all.settle(null, null, fresh = false))
        assertNull(all.settle("external::gone::x", null, fresh = false))
        // A new chat has said nothing yet, and the box shows who will answer. A model picked on the computer stays the choice.
        assertEquals(far, all.settle(null, null, fresh = true))
        assertNull(all.settle(here.id, null, fresh = true))
        assertNull(Models(listOf(far, far.copy(id = "external::a::two"))).settle(null, null, fresh = true))
    }

    @Test
    fun `the stopped model is offered`() {
        val far = Model("external::a::one", "one", loaded = true, from = "A")
        val small = Model("maker/Small-GGUF", "Small-GGUF")
        val big = Model("maker/Big-GGUF", "Big-GGUF")
        assertEquals(big, Models(listOf(far, small, big)).stopped(null, "Big-GGUF"))
        assertEquals(small, Models(listOf(far, small, big)).stopped(small.id, "Big-GGUF"))
        assertEquals(small, Models(listOf(far, small)).stopped(null, null))
        assertNull(Models(listOf(far, small, big)).stopped(null, null))
        assertNull(Models(listOf(far, small)).stopped("external::gone::x", null))
    }

    @Test
    fun `how the computer is doing`() {
        val machine = read<Machine>("""{"memory":{"used":24.2,"total":31.6},"app":0.25,"busy":18.7,"cards":[{"name":"NVIDIA A","used":2,"total":8.0,"busy":null,"heat":41}],"disk":{"free":61.9,"total":924.1}}""")
        assertEquals(24.2, machine.memory.used, 0.0)
        assertNull(machine.cards.single().busy)
    }

    @Test
    fun `an image model's state with many fields nobody asked for`() {
        val state = read<ImageState>("""{"chat_swap_available":false,"load_id":null,"evicted":[],"loaded":false,"repo_id":null,"display_repo_id":null,"family":null,"generation_defaults":{"steps":4.0,"guidance":1.0}}""")
        assertEquals(4.0, state.defaults?.steps!!, 0.0)
    }

    private fun said(pieces: List<Piece>) = pieces.map { if (it is Piece.Same) "same ${it.from}..${it.to ?: ""} ${it.shift}" else (it as Piece.Shown).line.run { "$kind $old $new $text" } }

    @Test
    fun `lines of a change keep their numbers, and what is left out is counted`() {
        val change = "diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -12,2 +12,2 @@\n one\n-two\n+zwei\n@@ -20 +20,4 @@ fun x()\n+more\n a\n b\n c\n"
        assertEquals(listOf("same 1..11 0", "  12 12 one", "- 13 null two", "+ null 13 zwei", "same 14..19 0", "+ null 20 more", "  20 21 a", "  21 22 b", "  22 23 c", "same 24.. -1"), said(diffPieces(change)))
        assertTrue(diffPieces("").isEmpty())
        // A new file has nothing before it, and a line put at the top none either.
        assertEquals(listOf("+ null 1 hi"), said(diffPieces("@@ -0,0 +1,1 @@\n+hi")))
    }

    @Test
    fun `lines that stayed the same open next to the change first`() {
        val file = List(200) { "line ${it + 1}" }
        val top = listOf<Piece>(Piece.Same(1, 150, 2)).opened(0, file)
        assertEquals("same 1..110 2", said(top).first())
        assertEquals("  113 111 line 111", said(top)[1])
        val end = listOf<Piece>(Piece.Same(100, null, 0)).opened(0, file)
        assertEquals("  100 100 line 100", said(end).first())
        assertEquals("same 140.. 0", said(end).last())
        assertEquals(6, listOf<Piece>(Piece.Same(14, 19, 0)).opened(0, file).size)
        // The file ended where git stopped showing it.
        assertTrue(listOf<Piece>(Piece.Same(201, null, 0)).opened(0, file).isEmpty())
    }

    @Test
    fun `what needs somebody stands first, however the rest is grouped`() {
        val rows = listOf(Row("a", state = Row.ASK), Row("b", pull = Pull(1, Pull.MERGED)), Row("c", pull = Pull(2)), Row("d", state = Row.WORK), Row("e", pinned = true, project = "p"), Row("f", project = "p"))
        fun by(how: String) = grouped(rows, how, mapOf("p" to "shop")).map { (name, list) -> name + list.joinToString("") { it.id } }
        assertEquals(listOf("Needs inputa", "Workingd", "Pull request openc", "Mergedb", "Doneef"), by("status"))
        assertEquals(listOf("Needs inputa", "Workingd", "Pinnede", "Otherbc", "shopf"), by("project"))
        assertEquals(listOf("Needs inputa", "Workingd", "Pinnede", "Recentbcf"), by("none"))
    }

    @Test fun `a model of this phone never reaches the computer`() {
        assertEquals("far", Settings(model = "far", far = "far").onComputer)
        assertEquals("far", Settings(model = "phone::a", far = "far").onComputer)
        assertNull(Settings(model = "key::a::b").onComputer)
    }
}
