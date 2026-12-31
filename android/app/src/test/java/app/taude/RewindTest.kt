// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Message
import app.taude.data.Rewound
import app.taude.data.Talk
import app.taude.ui.stamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RewindTest {
    private fun talk(vararg ids: String) = Talk(messages = ids.map { Message(it, if (it.startsWith("u")) "user" else "assistant") })

    @Test
    fun `a chat taken back ends before the message that came into the box`() {
        val back = Rewound("u2", "a1")
        val cut = talk("u1", "a1", "u2", "a2").upTo(back)
        assertEquals(listOf("u1", "a1"), cut.messages.map { it.id })
        assertSame(back, cut.rewound)
        assertEquals(0, talk("u1", "a1").upTo(Rewound("u1", "")).messages.size)
    }

    @Test
    fun `once it goes on from there it is an ordinary chat again`() {
        val on = talk("u1", "a1", "u3", "a3")
        assertSame(on, on.upTo(Rewound("u2", "a1")))
        assertSame(on, on.upTo(null))
        assertNull(on.rewound)
    }

    @Test
    fun `a message says when it was and how long ago that is`() {
        val now = 1_766_000_000_000
        val minute = 60_000L
        assertEquals("14:32 (just now)", stamp("14:32", now, now))
        assertEquals("14:32 (2 min ago)", stamp("14:32", now - 2 * minute, now))
        assertEquals("14:32 (3 days ago)", stamp("14:32", now - 3 * 1440 * minute, now))
        val long = stamp("14:32", now - 30 * 1440 * minute, now)
        assertEquals(", 14:32", long.takeLast(7))
        assertEquals("", stamp("14:32", 0, now))
    }
}
