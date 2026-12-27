// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0
package app.bleep

import app.bleep.ui.Asking
import app.bleep.ui.Command
import app.bleep.ui.askedFor
import app.bleep.ui.calledBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlashTest {
    private fun asked(text: String, cursor: Int = text.length) = Asking.of(text, cursor)

    @Test
    fun `a slash asks only at the beginning, an at anywhere`() {
        assertEquals(Asking('/', "", 0, 1), asked("/"))
        assertEquals(Asking('/', "co", 0, 3), asked("/Co"))
        assertEquals(Asking('@', "pd", 4, 7), asked("use @pd"))
        assertEquals(Asking('@', "p", 4, 7), asked("use @pd now", 6))
        assertNull(asked("either /or"))
        assertNull(asked("/copy "))
        assertNull(asked(""))
        assertNull(asked("/x", 0))
    }

    @Test
    fun `a path or an address is no call`() {
        assertNull(asked("/etc/hosts"))
        assertNull(asked("mail me@example"))
        assertNull(asked("@some.one"))
    }

    @Test
    fun `what begins with the word comes first`() {
        val names = listOf("built-in", "in", "pdf-in", "print")
        assertEquals(listOf("in", "built-in", "pdf-in", "print"), names.askedFor("in") { it })
        assertEquals(listOf("pdf-in", "print"), names.askedFor("p") { it })
        assertEquals(names, names.askedFor("") { it })
    }

    @Test
    fun `only a command alone in the box is run`() {
        val all = listOf("copy", "new").map { Command(it, "") {} }
        assertEquals("copy", all.calledBy(" /Copy ")?.name)
        assertNull(all.calledBy("/copy this"))
        assertNull(all.calledBy("copy"))
        assertNull(all.calledBy("/cop"))
    }
}
