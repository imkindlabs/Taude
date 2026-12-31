// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.ui.nextWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextTest {
    @Test
    fun `an offer gets a yes that says what to do`() {
        assertEquals("Yes, open a pull request", nextWords("It's commit `cf22118` on `fix/sweet-gates`. Want me to open a pull request?"))
        assertEquals("Yes, open it", nextWords("The write-up is in [the pull request](https://github.com/a/b/pull/1). Want me to open it?"))
        assertEquals("Yes, run the tests", nextWords("Done.\n\nShould I also run the tests?"))
        assertEquals("Yes, watch it for failures and comments", nextWords("Do you want me to watch it for failures and comments?"))
    }

    @Test
    fun `it is said from the person's side`() {
        assertEquals("Yes, send you my changes and what you found", nextWords("Shall I send me your changes and what I found?"))
        assertEquals("Yes, show me the file", nextWords("Would you like me to show you the file?"))
    }

    @Test
    fun `no yes where it would be no answer`() {
        listOf(
            "All done.", "", "What should the button say?", "Should I use A or B?", "Is the cart meant to be empty?",
            "Want me to open it? It takes a minute.", "Should I " + "rewrite the whole thing and then some more ".repeat(3) + "?",
            "Want me to open it?\n\n```bash\ngit pull\n```",
        ).forEach { assertNull(it, nextWords(it)) }
    }
}
