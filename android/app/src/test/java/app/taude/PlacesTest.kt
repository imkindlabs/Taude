// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.nav.Place
import app.taude.nav.Places
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun chat(id: String, title: String = id) = Place("chat", Place.CHAT, id, title)

class PlacesTest {
    @Test
    fun backAndForwardWalkTheSamePath() {
        val walked = Places.start("chat").go(chat("a")).go(Place("code")).go(chat("b"))
        assertEquals("b", walked.now.id)
        assertEquals("a", walked.back(2).now.id)
        assertEquals("b", walked.back(2).forward(2).now.id)
        assertTrue(walked.back(9).now.kind == Place.START)
        assertFalse(walked.back(9).canGoBack)
        assertFalse(walked.canGoForward)
        assertEquals(listOf("", "a", ""), walked.behind.map { it.id })
    }

    @Test
    fun goingSomewhereNewForgetsWhatLayAhead() {
        val turned = Places.start("chat").go(chat("a")).go(chat("b")).back().go(chat("c"))
        assertEquals(listOf("", "a", "c"), turned.list.map { it.id })
        assertFalse(turned.canGoForward)
    }

    @Test
    fun goingWhereOneIsKeepsTheWayForward() {
        val here = Places.start("chat").go(chat("a")).go(chat("b")).back().go(chat("a", "New name"))
        assertTrue(here.canGoForward)
        assertEquals("New name", here.now.title)
    }

    @Test
    fun aDeletedChatIsNeverFoundAgain() {
        val walked = Places.start("chat").go(chat("a")).go(chat("b")).go(chat("a")).go(chat("c")).back()
        val left = walked.forget("a")
        assertEquals(listOf("", "b", "c"), left.list.map { it.id })
        assertEquals("b", left.now.id)
        assertEquals("", Places.start("chat").go(chat("a")).forget("a").now.id)
        // The two starts around it become one stop.
        val round = Places.start("chat").go(chat("a")).go(Place("chat")).forget("a")
        assertEquals(1, round.list.size)
    }

    @Test
    fun theOldestStopsAreForgotten() {
        var walked = Places.start("chat")
        repeat(200) { walked = walked.go(chat("c$it")) }
        assertEquals(Places.MOST, walked.list.size)
        assertEquals("c199", walked.now.id)
        assertEquals("c5", Places.start("chat").go(chat("x")).replace(chat("c5")).now.id)
    }
}

class IdTest {
    @Test
    fun theComputerAndThePhoneNameANewChatAlike() {
        // python: uuid.uuid5(uuid.NAMESPACE_OID, "bleep:message-1")
        assertEquals(EXPECTED, Hub.threadIdFor("message-1"))
    }

    private companion object {
        const val EXPECTED = "9c9b4f3f-938c-5789-ace1-6750196aab29"
    }

    @Test fun `another computer has none of the chats of the last one`() {
        val here = Place("chat", Place.CHAT, "here-1")
        val walked = Places.start("chat").go(here).go(Place("code", Place.PROJECT, "p")).go(Place("code", Place.CHAT, "t"))
        val left = walked.leave()
        assertEquals(listOf(Place("chat"), here, Place("code")), left.list)
        assertEquals(Place("code"), left.now)
        // Whoever stands on a page every computer has stays there.
        val page = walked.go(Place("computer")).leave()
        assertEquals(Place("computer"), page.now)
        assertEquals(listOf(Place("chat"), here, Place("computer")), page.list)
        assertEquals(Place("chat", Place.PRIVATE, Place.PRIVATE), Places.start("chat").go(Place("chat", Place.PRIVATE, Place.PRIVATE)).leave().now)
    }
}
