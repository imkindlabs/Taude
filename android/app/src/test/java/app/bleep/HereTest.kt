// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Attached
import app.bleep.data.Here
import app.bleep.data.Mind
import app.bleep.data.Minds
import app.bleep.data.Models
import app.bleep.data.Part
import app.bleep.data.Quoted
import app.bleep.data.Row
import app.bleep.data.Talk
import app.bleep.data.Turn
import app.bleep.line.Refused
import app.bleep.nav.Place
import app.bleep.phone.Hit
import app.bleep.phone.Looked
import app.bleep.phone.Looking
import app.bleep.phone.Said
import app.bleep.phone.Word
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HereTest {
    @get:Rule val place = TemporaryFolder()
    private val store = Memory()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun close() = scope.cancel()

    /** Answers with what the test wants, and remembers what it was told. */
    private inner class Fake : Minds {
        override val models = MutableStateFlow(Models())
        val told = java.util.Collections.synchronizedList(ArrayList<List<Word>>())
        var room: Long? = 4096
        var sees = true
        var levels = emptyList<String>()
        var effort: String? = null
        var say: (List<Word>) -> Flow<Said> = { words -> flow { emit(Said.Words("You said ")); emit(Said.Words(words.last().text)); emit(Said.End("stop", 10, 4, 20.0)) } }
        override fun find(model: String) = if (model == "phone::gone") null else Mind(model, room, levels, null, sees) { words, how ->
            told += words
            effort = how
            say(words)
        }
    }

    private val minds = Fake()
    private var told = ""
    private var looks: (suspend (String, Int) -> Looked)? = null
    private fun here() = Here(store, File(place.root, "pictures"), { minds }, { told }, { looks?.let { Looking(it) } }, scope)
    private var count = 0
    private fun turn(text: String, thread: String? = null, wait: Boolean = true) = Turn("m${++count}", "r$count", text, thread, model = "phone::a".takeIf { thread == null }, wait = wait)
    private fun <T> soon(work: suspend () -> T): T = runBlocking { withTimeout(10_000) { work() } }
    private fun Here.done(id: String): Talk = soon {
        val talk = talk(id).first { it.run == null && it.messages.isNotEmpty() && !it.messages.last().mine }
        // The list hears of it a moment later.
        home.first { home -> home.threads.none { it.id == id && it.run != null } }
        talk
    }
    private fun Talk.words() = messages.map { it.text }

    @Test fun `a chat begins, is answered, listed and written down`() {
        val here = here()
        val id = soon { here.send(turn("Hello there\nmore")) }.threadId
        assertTrue(Place.isHere(id))
        assertEquals(Here.idFor("m1", false), id)
        val talk = here.done(id)
        assertEquals(listOf("Hello there\nmore", "You said Hello there\nmore"), talk.words())
        assertEquals("Hello there", talk.head!!.title)
        assertEquals("phone::a", talk.head.model)
        assertEquals(20.0, talk.messages.last().info!!.tps!!, 0.0)
        assertEquals(14L, talk.messages.last().info!!.used)
        val row = here.home.value.threads.single()
        assertEquals(Row.IDLE, row.state)
        assertNull(row.run)
        assertEquals("You said Hello there more", row.line)
        // The next start of the app.
        val later = here()
        assertEquals(here.home.value, later.home.value)
        assertEquals(talk.words(), later.talk(id).value.words())
        soon { later.send(turn("Again", id)) }
        assertEquals(4, later.done(id).messages.size)
        assertEquals(listOf(Word.RULES, Word.USER, Word.MODEL, Word.USER), minds.told.last().map { it.role })
        // The same message twice is one message.
        soon { later.send(Turn("m2", "r9", "Again", id)) }
        assertEquals(4, later.talk(id).value.messages.size)
    }

    @Test fun `the owner's own words come first, and clearing leaves nothing`() {
        val here = here()
        told = " I am a baker. "
        val first = soon { here.send(turn("One")) }.threadId
        here.done(first)
        assertTrue(minds.told.last().first().let { it.role == Word.RULES && it.text.endsWith("\nI am a baker.") })
        val second = soon { here.send(turn("Two")) }.threadId
        here.done(second)
        soon { here.change(second, buildJsonObject { put("archived", true) }) }
        assertTrue(here.running.value.isEmpty())
        soon { here.clear() }
        assertTrue(here.home.value.threads.isEmpty() && soon { here.archived() }.isEmpty())
        assertTrue(soon { here().archived() }.isEmpty() && here().home.value.threads.isEmpty())
    }

    @Test fun `it looks on the web before it answers, when it may`() {
        val rooms = ArrayList<Int>()
        looks = { words, room -> rooms += room; Looked(listOf(Hit("Bridges", "https://example.org/b", "…")), "[1] Bridges\nopened in 1932", "DuckDuckGo: $words") }
        minds.levels = listOf("off", "high")
        val efforts = ArrayList<String?>()
        minds.say = { words -> efforts += minds.effort; flow { if (words.last().text.endsWith("would not help.]")) emit(Said.Words("Search: \"bridge opening year\"\nmore")) else emit(Said.Words("In 1932.")); emit(Said.End("stop")) } }
        val here = here()
        // A model behind a key finds the words itself, from the first question on.
        val id = soon { here.send(turn("When did it open?").copy(search = true, effort = "high", model = "key::a")) }.threadId
        val answer = here.done(id).messages.last()
        assertEquals("In 1932.", answer.text)
        val step = answer.parts.first()
        assertEquals("web_search", step.name)
        assertEquals("bridge opening year", step.arg("query"))
        assertEquals("done", step.state)
        assertTrue("https://example.org/b" in step.out!!)
        assertEquals("https://example.org/b", answer.parts.last().let { assertEquals(Part.SOURCE, it.t); it.url })
        // Finding the words needs no long thinking, the answer gets what was asked for.
        assertEquals(listOf("off", "high"), efforts)
        assertTrue(rooms.single() in 900..4_600)
        val told = minds.told.last().last().text
        assertTrue(told.startsWith("When did it open?\n\n[Bleep searched the web for \"bridge opening year\"") && "opened in 1932" in told)
        // What was found then is not told again, and neither is what Bleep asked.
        soon { here.change(id, buildJsonObject { put("search", false) }) }
        soon { here.send(turn("Thanks", id)) }
        here.done(id)
        assertEquals(1, rooms.size)
        assertEquals(listOf("When did it open?", "In 1932.", "Thanks"), minds.told.last().drop(1).map { it.text })
    }

    @Test fun `a phone searches for the first question as it stands`() {
        val asked = ArrayList<String>()
        looks = { words, room -> asked += words; assertEquals(4_000, room); Looked(emptyList(), "", "DuckDuckGo") }
        minds.say = { told -> flow { emit(Said.Words(if (told.last().text.endsWith("would not help.]")) "bridge architect" else "Nobody knows.")); emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("When did the bridge open?").copy(search = true)) }.threadId
        here.done(id)
        assertEquals(1, minds.told.size)
        assertTrue("found nothing" in minds.told.last().last().text)
        soon { here.send(turn("And who drew it?", id)) }
        here.done(id)
        assertEquals(listOf("When did the bridge open?", "bridge architect"), asked)
        assertFalse(Here.clear("Hi there") || Here.clear("Read this:\nlong text of mine") || Here.clear("word ".repeat(60)))
        assertTrue(Here.clear("橋はいつ開通しましたか"))
    }

    @Test fun `a question about a picture is searched only with words from the picture`() {
        val asked = ArrayList<String>()
        looks = { words, _ -> asked += words; Looked(emptyList(), "", "DuckDuckGo") }
        var words = "red bakery opening hours"
        minds.say = { told -> flow { emit(Said.Words(if (told.last().text.endsWith("would not help.]")) words else "A bakery.")); emit(Said.End("stop")) } }
        val here = here()
        val picture = Attached("Picture.png", "image/png", data = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        here.done(soon { here.send(turn("What is written there?").copy(search = true, attachments = listOf(picture))) }.threadId)
        assertEquals(1, minds.told.first().last().pictures.size)
        words = ""
        here.done(soon { here.send(turn("What is written there?").copy(search = true, attachments = listOf(picture))) }.threadId)
        assertEquals(listOf("red bakery opening hours"), asked)
    }

    @Test fun `no search when none would help, and an answer all the same when it fails`() {
        var tries = 0
        looks = { _, _ -> tries++; throw IOException("DuckDuckGo can't be reached right now.") }
        var words = "NO."
        minds.say = { told -> flow { emit(Said.Words(if (told.last().text.endsWith("would not help.]")) words else "Hello")); emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("Hi").copy(search = true)) }.threadId
        assertEquals(listOf(Part.TEXT), here.done(id).messages.last().parts.map { it.t })
        assertEquals(0, tries)
        words = "weather today"
        soon { here.send(turn("And the weather?", id)) }
        val answer = here.done(id).messages.last()
        assertEquals("Hello", answer.text)
        assertEquals("failed", answer.parts.first().state)
        assertFalse(answer.failed)
        assertTrue("could not" in minds.told.last().last().text)
    }

    @Test fun `the words to search for`() {
        assertEquals("rust 2.0 release date", Here.queryOf("\n  Search query: \"rust 2.0 release date\"\nBecause…", "x"))
        assertNull(Here.queryOf("NO", "Hello there"))
        assertEquals("Who won it?", Here.queryOf("", " Who won\n it? "))
        assertEquals("No Time to Die cast", Here.queryOf("No Time to Die cast", "x"))
        assertNull(Here.queryOf("", ""))
        // What a small model answers instead is not searched for.
        assertEquals("Who won it?", Here.queryOf("The winner of the 2026 FIFA World Cup is South Korea. The score was 0-0", "Who won it?"))
        assertEquals("Who won it?", Here.queryOf("The winner of the cup is South Korea.", "Who won it?"))
        assertEquals("St. Louis weather", Here.queryOf("St. Louis weather", "x"))
        assertEquals("what year did the bridge open?", Here.queryOf("what year did the bridge open?", "x"))
    }

    @Test fun `thoughts are kept apart and not told again`() {
        minds.levels = listOf("off", "high")
        minds.say = { flow { emit(Said.Wait("start")); emit(Said.Reading(40)); emit(Said.Thought("Hm")); emit(Said.Words("Yes")); emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("Is it?").copy(effort = "high")) }.threadId
        val talk = here.done(id)
        assertEquals(listOf(Part.THINK, Part.TEXT), talk.messages.last().parts.map { it.t })
        assertTrue(talk.messages.last().parts.none { it.open && it.t == Part.THINK })
        assertEquals("high", minds.effort)
        soon { here.send(turn("Sure?", id)) }
        here.done(id)
        assertEquals("Yes", minds.told.last()[2].text)
    }

    @Test fun `what is said meanwhile waits, and goes on after a stop only when asked`() {
        val gate = MutableStateFlow(0)
        minds.say = { words -> flow { emit(Said.Words("a")); val n = words.size; gate.first { it >= n }; emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        soon { here.send(turn("two", id)) }
        assertTrue(soon { here.send(turn("three", id)) }.waiting)
        assertEquals(listOf("two", "three"), here.talk(id).value.queue.map { it.text })
        assertEquals(2, here.home.value.threads.single().waiting)
        gate.value = 2
        soon { here.talk(id).first { it.queue.size == 1 } }
        val run = soon { here.talk(id).first { it.run != null && it.messages.last().text == "a" } }.run!!
        soon { here.stop(id, run) }
        val now = here.talk(id).value
        assertNull(now.run)
        assertEquals("stopped", now.messages.last().info!!.incomplete)
        assertEquals("a", now.messages.last().text)
        assertTrue(now.queue.single().held)
        assertTrue(here.home.value.threads.single().stopped)
        gate.value = 100
        soon { here.sendNow(id, null) }
        assertEquals(6, soon { here.talk(id).first { it.run == null && it.queue.isEmpty() && it.messages.size == 6 } }.messages.size)
    }

    @Test fun `send now stops the answer and goes first`() {
        minds.say = { words -> flow { emit(Said.Words("a")); if (words.last().text == "one") awaitCancellation(); emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        soon { here.send(turn("two", id)) }
        soon { here.send(turn("three", id)) }
        val taken = soon { here.takeBack(id, "m2") }
        assertEquals("two", taken.text)
        soon { here.sendNow(id, listOf("m3")) }
        val talk = soon { here.talk(id).first { it.messages.size == 4 && it.run == null } }
        assertEquals(listOf("one", "a", "three", "a"), talk.words())
        assertThrows(Refused::class.java) { soon { here.takeBack(id, "m3") } }
    }

    @Test fun `a failure says why, and trying again leaves one answer`() {
        minds.say = { flow { emit(Said.Words("Half")); throw IOException("Memory ran out") } }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        val failed = here.done(id)
        assertTrue(failed.messages.last().failed)
        assertEquals("Memory ran out", failed.messages.last().info!!.error)
        assertEquals(Row.FAILED, here.home.value.threads.single().state)
        minds.say = { flow { emit(Said.Words("Whole")); emit(Said.End("stop")) } }
        soon { here.retry(id, "m1", "r7", "key::b::c", null) }
        val talk = here.done(id)
        assertEquals(listOf("one", "Whole"), talk.words())
        assertEquals("key::b::c", talk.head!!.model)
        assertEquals(Row.IDLE, here.home.value.threads.single().state)
        soon { here.retry(id, "m1", "r8", "phone::gone", null) }
        assertTrue(here.done(id).messages.last().info!!.error!!.contains("no longer on this phone"))
    }

    @Test fun `a changed message takes the chat back and keeps its attachments`() {
        val here = here()
        val picture = Attached("Picture.png", "image/png", data = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        val file = Attached("notes.txt", "text/plain", text = "remember the milk")
        val id = soon { here.send(turn("one").copy(attachments = listOf(picture, file), quotes = listOf(Quoted("said before", "why?")))) }.threadId
        here.done(id)
        val told = minds.told.last().last()
        assertArrayEquals(byteArrayOf(1, 2, 3), told.pictures.single().data)
        assertEquals("image/png", told.pictures.single().type)
        assertEquals("> said before\n\nwhy?\n\nFile notes.txt:\n```\nremember the milk\n```\n\none", told.text)
        soon { here.send(turn("two", id)) }
        here.done(id)
        soon { here.send(turn("one, better", id, wait = false).copy(parentId = "", replaces = "m1")) }
        val talk = here.done(id)
        assertEquals(2, talk.messages.size)
        assertEquals(1, talk.messages[0].quotes.size)
        val src = talk.messages[0].parts.first { it.t == Part.IMAGE }.src
        assertArrayEquals(byteArrayOf(1, 2, 3), soon { here.picture(src) })
        assertThrows(IOException::class.java) { soon { here.picture("here:../../secret") } }
        assertThrows(IOException::class.java) { soon { here.picture("https://example.com/x.png") } }
        // Without eyes the model is told that something was there.
        minds.sees = false
        soon { here.send(turn("one, blind", id, wait = false).copy(parentId = "", replaces = talk.messages[0].id)) }
        here.done(id)
        assertTrue(minds.told.last().last().pictures.isEmpty())
        assertTrue(minds.told.last().last().text.contains("can't see"))
        // Rewound to before it, its picture is gone from the phone too.
        soon { here.send(turn("new", id, wait = false).copy(parentId = "")) }
        assertEquals(listOf("new", "You said new"), here.done(id).words())
        assertEquals(0, File(place.root, "pictures").walk().count { it.isFile })
    }

    @Test fun `a chat that outgrows the memory loses its beginning in one large step`() {
        minds.room = 1024
        minds.say = { flow { emit(Said.Words("word ".repeat(60))); emit(Said.End("stop")) } }
        val here = here()
        val id = soon { here.send(turn("start ".repeat(20))) }.threadId
        here.done(id)
        val firsts = ArrayList<String>()
        repeat(14) {
            soon { here.send(turn("$it " + "more ".repeat(20), id)) }
            here.done(id)
            firsts += minds.told.last()[1].text.take(6)
        }
        val talk = here.talk(id).value
        // Everything is still there to read, and the page knows from where on the model sees it.
        assertEquals(30, talk.messages.size)
        assertTrue(talk.messages.first { it.id == talk.edge }.mine)
        assertTrue(minds.told.all { it[1].role == Word.USER })
        // It moved a few times and not with every message.
        assertTrue("$firsts", firsts.zipWithNext().count { (a, b) -> a != b } in 1..4)
        assertEquals(talk.edge, here().talk(id).value.edge)
    }

    @Test fun `when the guess was too good it is told less, and rules move when a model has no place for them`() {
        var tries = 0
        minds.say = { words ->
            flow {
                tries++
                if (tries < 3) throw Refused(400, "exceed_context_size_error", "too long")
                if (words[0].role == Word.RULES) throw Refused(500, "x", "System role not supported")
                emit(Said.Words("ok")); emit(Said.End("stop"))
            }
        }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        assertEquals("ok", here.done(id).words().last())
        assertEquals(Word.USER, minds.told.last()[0].role)
        assertTrue(minds.told.last()[0].text.endsWith("one"))
        // It does not try forever.
        minds.say = { flow { throw Refused(400, "exceed_context_size_error", "too long") } }
        soon { here.send(turn("two", id)) }
        assertTrue(here.done(id).messages.last().failed)
    }

    @Test fun `a private chat leaves no trace, until it is wanted after all`() {
        val here = here()
        val picture = Attached("Picture.png", "image/png", data = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        val id = soon { here.send(turn("secret").copy(private = true, attachments = listOf(picture))) }.threadId
        assertTrue(Place.isPrivate(id) && Place.isHere(id))
        here.done(id)
        assertTrue(store.all.isEmpty())
        assertTrue(here.home.value.threads.isEmpty())
        assertEquals(0, place.root.walk().count { it.isFile })
        val kept = soon { here.keep(id) }
        assertFalse(Place.isPrivate(kept.threadId))
        assertEquals(listOf("secret", "You said secret"), here().talk(kept.threadId).value.words())
        assertArrayEquals(byteArrayOf(1, 2, 3), soon { here.picture(here.talk(kept.threadId).value.messages[0].parts[0].src) })
        assertTrue(here.talk(id).value.messages.isEmpty())
    }

    @Test fun `fork, pin, rename, archive, search and delete`() {
        val here = here()
        val id = soon { here.send(turn("The red house")) }.threadId
        here.done(id)
        soon { here.send(turn("and the blue one", id)) }
        here.done(id)
        soon { here.pin(id, "m1", true) }
        val made = soon { here.fork(id, here.talk(id).value.messages[1].id) }
        assertNotEquals(id, made.threadId)
        assertEquals(2, here.talk(made.threadId).value.messages.size)
        assertEquals(listOf("m1"), here.talk(made.threadId).value.head!!.pins)
        soon { here.change(id, buildJsonObject { put("title", "Houses"); put("pinned", true) }) }
        assertEquals("Houses", here.talk(id).value.head!!.title)
        assertTrue(here.home.value.threads.first { it.id == id }.pinned)
        assertEquals(listOf(id), soon { here.search("BLUE") }.map { it.id })
        // The answer says it again, and the newest place is the one to show.
        assertEquals(here.talk(id).value.messages[3].id, soon { here.search("blue one") }.single().messageId)
        soon { here.change(id, buildJsonObject { put("archived", true) }) }
        assertEquals(listOf(made.threadId), here.home.value.threads.map { it.id })
        assertEquals(listOf(id), soon { here().archived() }.map { it.id })
        // Whoever writes in it wants it back.
        soon { here.send(turn("still there?", id)) }
        here.done(id)
        assertEquals(2, here.home.value.threads.size)
        assertTrue(soon { here.archived() }.isEmpty())
        soon { here.delete(id) }
        assertEquals(1, here.home.value.threads.size)
        assertTrue(store.all.keys.none { id in it })
        assertThrows(Refused::class.java) { soon { here.fork(id, "m1") } }
    }

    @Test fun `deleted in the middle of an answer it does not come back`() {
        minds.say = { flow { emit(Said.Words("a")); awaitCancellation() } }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        soon { here.talk(id).first { it.messages.last().text == "a" } }
        soon { here.delete(id) }
        soon { delay(150) }
        assertTrue(store.all.keys.none { id in it })
        assertTrue(here.home.value.threads.isEmpty())
    }

    @Test fun `an app that was closed in the middle says so`() {
        minds.say = { flow { emit(Said.Words("a")); awaitCancellation() } }
        val here = here()
        val id = soon { here.send(turn("one")) }.threadId
        soon { here.send(turn("two", id)) }
        soon { here.talk(id).first { it.messages.last().text == "a" } }
        // As it was written down while the answer still ran.
        val copy = HashMap(store.all)
        scope.cancel()
        Thread.sleep(100)
        store.all.clear()
        store.all.putAll(copy)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val later = here()
        assertNull(later.home.value.threads.single().run)
        val talk = later.talk(id).value
        assertNull(talk.run)
        assertEquals("interrupted", talk.messages.last().info!!.incomplete)
        assertTrue(talk.queue.single().held)
    }
}
