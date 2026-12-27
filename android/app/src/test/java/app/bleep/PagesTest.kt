// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.ImageState
import app.bleep.data.Machine
import app.bleep.data.Model
import app.bleep.data.Models
import app.bleep.data.Running
import app.bleep.data.settle
import app.bleep.line.Line
import app.bleep.ui.diffLines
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
        assertEquals(far, Models(listOf(far, here)).settle(far.id, running))
        assertNull(Models(listOf(here)).settle(far.id, running))
        assertNull(Models(listOf(far, here)).settle(here.id, Running("other")))
        assertEquals(far, Models(listOf(far, here)).settle("external::gone::x", null))
        assertEquals("external::b::two", Models().settle("external::b::two", null)?.id)
        assertNull(Models(listOf(far, far.copy(id = "external::a::two"))).settle(null, null))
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

    @Test
    fun `lines of a change keep their numbers`() {
        val lines = diffLines("diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -1,3 +1,3 @@\n one\n-two\n+zwei\n three\n@@ -20 +20,2 @@ fun x()\n twenty\n+more\n\\ No newline at end of file\n")
        assertEquals(listOf("  1 1 one", "- 2 null two", "+ null 2 zwei", "  3 3 three", "@ null null fun x()", "  20 20 twenty", "+ null 21 more"), lines.map { "${it.kind} ${it.old} ${it.new} ${it.text}" })
        assertTrue(diffLines("").isEmpty())
    }
}
