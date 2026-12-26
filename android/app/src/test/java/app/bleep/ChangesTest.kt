// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Home
import app.bleep.data.OutOfStep
import app.bleep.data.Part
import app.bleep.data.Row
import app.bleep.data.Talk
import app.bleep.data.take
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangesTest {
    private val first = """{"op":"thread","thread":{"id":"t","title":"Cart","project":{"id":"p","name":"shop","code":true}},
        "messages":[{"id":"u","role":"user","at":1,"parts":[{"t":"text","x":"Fix it"}]}],"more":true,"run":null}"""

    private fun talk(vararg lines: String) = lines.fold(Talk()) { talk, line -> talk.take(line) }

    @Test
    fun anAnswerGrowsByItsChanges() {
        val said = talk(
            first,
            """{"op":"message","message":{"id":"a","role":"assistant","at":2,"parts":[],"running":true,"run":"r"}}""",
            """{"op":"part","id":"a","i":0,"part":{"t":"think","x":"Hm","open":true}}""",
            """{"op":"add","id":"a","i":0,"x":", yes"}""",
            """{"op":"part","id":"a","i":1,"part":{"t":"tool","id":"c","name":"terminal","args":{"command":"npm test","n":3},"state":"ask","ask":"x"}}""",
            """{"op":"alive"}""",
        )
        assertEquals("shop", said.head?.project?.name)
        assertTrue(said.more)
        assertEquals("Hm, yes", said.messages[1].parts[0].x)
        assertEquals("npm test", said.messages[1].parts[1].arg("command"))
        assertEquals("r", said.run)
        val done = said.take("""{"op":"message","message":{"id":"a","role":"assistant","at":2,"parts":[{"t":"text","x":"Done"}],"info":{"tps":31.5}}}""")
        assertNull(done.run)
        assertEquals("Done", done.messages[1].text)
        assertEquals(31.5, done.messages[1].info?.tps ?: 0.0, 0.0)
    }

    @Test
    fun aChangeThatDoesNotFitIsNoticed() {
        val said = talk(first)
        for (line in listOf(
            """{"op":"add","id":"u","i":4,"x":"a"}""",
            """{"op":"part","id":"u","i":9,"part":{"t":"text","x":"a"}}""",
            """{"op":"add","id":"gone","i":0,"x":"a"}""",
            """{"op":"order","ids":["u","gone"]}""",
        )) assertThrows(OutOfStep::class.java) { said.take(line) }
        assertTrue(said.take("""{"op":"deleted"}""").deleted)
        assertEquals(said, said.take("""{"op":"something new"}"""))
    }

    @Test
    fun rowsKeepTheirOrder() {
        val home = Home().take("""{"op":"home","threads":[{"id":"b","at":2},{"id":"a","at":1}],"projects":[]}""")
            .take("""{"op":"row","row":{"id":"a","at":3,"state":"ask","ask":{"id":"x","tool":"terminal","args":{"command":"ls"}}}}""")
        assertEquals(listOf("a", "b"), home.threads.map { it.id })
        assertEquals(Row.ASK, home.threads[0].state)
        assertEquals(listOf("a"), home.take("""{"op":"gone","id":"b"}""").threads.map { it.id })
        assertEquals("", Part(Part.TEXT).x)
    }
}
