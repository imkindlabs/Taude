// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Board
import app.taude.data.Clips
import app.taude.data.Computer
import app.taude.data.FarClip
import app.taude.data.Home
import app.taude.data.Remote
import app.taude.data.clipIn
import app.taude.data.take
import app.taude.line.Box
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** Copied text between this phone and a pretend computer. */
class ClipsTest {
    private class Here : Board {
        override var stamp = 100L
        override var private = false
        override var ours = false
        var text: String? = null
        override fun read() = text
        override fun write(text: String) { copy(text); ours = true }
        fun copy(text: String?) { this.text = text; stamp++; ours = false; private = false }
    }

    private val server = MockWebServer()
    private val key = Box.randomBytes(Box.KEY_BYTES)
    private val asked = CopyOnWriteArrayList<String>()
    @Volatile private var there = "from the computer"
    @Volatile private var mark = 7L
    @Volatile private var answer: Pair<Int, String>? = null

    private val here = Here()
    private val store = Memory()
    private var way = Clips.ALONE
    private var offers = 0
    private val clips = Clips(here, store, { way }) { offers++ }
    private val source by lazy {
        Remote(Computer("0011223344556677", Base64.getUrlEncoder().withoutPadding().encodeToString(key), "Study", listOf("http://127.0.0.1:${server.port}")), store, MutableStateFlow(0)) {}
    }

    @Before fun open() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val sealed = request.body?.toByteArray() ?: ByteArray(0)
                if (sealed.isEmpty()) return MockResponse(code = 404)
                val from = 4 + Box.ID_BYTES
                val salt = sealed.copyOfRange(from, from + Box.SALT_BYTES)
                var method = ""
                val sent = Buffer()
                Box.Opener(Box.askKey(key, salt)).feed(sealed.copyOfRange(from + Box.SALT_BYTES, sealed.size)) { kind, data ->
                    if (kind == Box.HEAD) method = Regex("\"m\":\"([^\"]*)").find(data.decodeToString())!!.groupValues[1]
                    if (kind == Box.DATA || kind == Box.PACKED) sent.write(data)
                }
                asked += method
                if (method == "PUT" && answer == null) { there = Regex("\"text\":\"([^\"]*)").find(sent.readUtf8())!!.groupValues[1]; mark++ }
                val (status, words) = answer ?: (200 to if (method == "GET") """{"text":"$there","private":false,"mark":$mark}""" else """{"mark":$mark}""")
                val back = Box.randomBytes(Box.SALT_BYTES)
                val sealer = Box.Sealer(Box.answerKey(key, salt, back))
                val out = Buffer().write(back).write(sealer.frame(Box.HEAD, """{"s":$status}""".toByteArray()))
                sealer.data(words.toByteArray()) { out.write(it) }
                return MockResponse.Builder().code(200).body(out.write(sealer.frame(Box.END))).build()
            }
        }
        server.start()
    }

    @After fun shut() = server.close()

    private fun look() = runBlocking { clips.look(source, mark) }
    private fun copiedThere(text: String) { there = text; mark++ }

    @Test
    fun `by hand it goes where it is sent, and nothing goes by itself`() {
        way = Clips.BY_HAND
        here.copy("from the phone")
        look(); copiedThere("new"); look()
        assertEquals(emptyList<String>(), asked)
        runBlocking { clips.get(source) }
        assertEquals("new", here.text)
        here.copy("a link")
        runBlocking { clips.send(source) }
        assertEquals("a link", there)
        assertEquals(0, offers)
    }

    @Test
    fun `what was copied before it was switched on stays where it is`() {
        here.copy("old")
        look()
        assertEquals(emptyList<String>(), asked)
        assertEquals("old", here.text)
    }

    @Test
    fun `by itself it goes both ways, and never in circles`() {
        look()
        copiedThere("one")
        look(); look()
        assertEquals("one", here.text)
        here.copy("two")
        look(); look()
        assertEquals("two", there)
        assertEquals(listOf("GET", "PUT"), asked)
        assertEquals(0, offers)
    }

    @Test
    fun `new on both sides is left to the person`() {
        look()
        here.copy("mine")
        copiedThere("theirs")
        look(); look()
        assertEquals("mine", here.text)
        assertEquals("theirs", there)
        assertEquals(1, offers)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `asking takes nothing by itself, and offers the same text only once`() {
        way = Clips.ASK
        look()
        copiedThere("one")
        look(); look()
        here.copy("mine")
        look()
        assertEquals(1, offers)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `something private never leaves`() {
        look()
        here.copy("hunter2"); here.private = true
        look()
        assertThrows(IOException::class.java) { runBlocking { clips.send(source) } }
        assertEquals(emptyList<String>(), asked)
        here.copy("before")
        answer = 200 to """{"text":null,"private":true,"mark":9}"""
        val no = assertThrows(IOException::class.java) { runBlocking { clips.get(source) } }
        assertEquals("The copied text on Study is marked as private and wasn't sent.", no.message)
        assertEquals("before", here.text)
    }

    @Test
    fun `a refusal is not asked about again and again`() {
        look()
        copiedThere("one")
        answer = 403 to """{"detail":{"code":"clipboard_off","message":"Clipboard sharing is off on this computer."}}"""
        look(); look()
        assertEquals(listOf("GET"), asked)
        val no = assertThrows(IOException::class.java) { runBlocking { clips.get(source) } }
        assertEquals("Clipboard sharing is off on this computer.", no.message)
    }

    @Test
    fun `an unlinked computer leaves nothing behind`() {
        look()
        assertEquals(1, store.all.keys.count { it.startsWith("clip-") })
        source.forget()
        assertEquals(0, store.all.keys.count { it.startsWith("clip-") })
    }

    @Test
    fun `the live line tells about it and the list stays as it is`() {
        assertEquals(FarClip(true, 12), clipIn("""{"op":"clipboard","on":true,"mark":12}"""))
        assertEquals(FarClip(false, null), clipIn("""{"op":"clipboard","on":false,"mark":null}"""))
        assertNull(clipIn("""{"op":"gone","id":"clipboard"}"""))
        assertNull(clipIn("""{"op":"alive"}"""))
        assertEquals(Home(), Home().take("""{"op":"clipboard","on":true,"mark":12}"""))
    }
}
