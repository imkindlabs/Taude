// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Computer
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.line.Box
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the phone makes of a computer that answers, whatever it answers. The computer is a pretend one. */
class RemoteTest {
    private val server = MockWebServer()
    private val key = Box.randomBytes(Box.KEY_BYTES)
    private val asked = CopyOnWriteArrayList<String>()
    private val nudges = MutableStateFlow(0)

    /** The status and the words for a path. */
    @Volatile private var says: (String) -> Pair<Int, String> = { 200 to "{}" }

    private val me = """{"device":{"id":"0011223344556677","name":"Phone","level":"full"},"computer":"Study","addresses":[]}"""

    @Before fun open() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val sealed = request.body?.toByteArray() ?: ByteArray(0)
                if (sealed.isEmpty()) return MockResponse(code = 404)
                val from = 4 + Box.ID_BYTES
                val salt = sealed.copyOfRange(from, from + Box.SALT_BYTES)
                var path = ""
                Box.Opener(Box.askKey(key, salt)).feed(sealed.copyOfRange(from + Box.SALT_BYTES, sealed.size)) { kind, data ->
                    if (kind == Box.HEAD) path = Regex("\"p\":\"([^\"?]*)").find(data.decodeToString())!!.groupValues[1]
                }
                asked += path
                val (status, words) = says(path)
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

    private fun remote(files: Memory = Memory()) = Remote(
        Computer("0011223344556677", Base64.getUrlEncoder().encodeToString(key), "Study", listOf("http://127.0.0.1:${server.port}"), "full", 0), files, nudges,
    ) {}

    private fun watching(on: CoroutineScope, what: suspend () -> Unit): Job = on.launch(Dispatchers.Default) { what() }

    @Test
    fun `a computer that lets nobody in is shown as that, and asked again until it does`() = runBlocking {
        says = { 403 to """{"detail":"Password change required"}""" }
        val remote = remote()
        val job = watching(this) { remote.watchHome() }
        withTimeout(10_000) { remote.reach.first { it == Reach.REFUSED } }
        assertEquals("Password change required", remote.trouble.value)
        assertTrue(job.isActive)
        val before = asked.size
        says = { if (it.endsWith("/me")) 200 to me else 200 to "" }
        nudges.update { it + 1 }
        withTimeout(10_000) { remote.reach.first { it == Reach.HERE } }
        assertTrue(asked.size > before)
        job.cancelAndJoin()
    }

    @Test
    fun `an answer nobody can read does not end anything`() = runBlocking {
        for (words in listOf("<html>", "[]", "{\"op\":7}", "{\"op\":\"home\",\"threads\":[{}]}", "{\"op\":\"home\",\"threads\":3}")) {
            says = { if (it.endsWith("/me")) 200 to me else 200 to "$words\n" }
            val remote = remote()
            val job = watching(this) { remote.watchHome() }
            withTimeout(10_000) { remote.reach.first { it == Reach.REFUSED } }
            assertEquals(words, Remote.ODD, remote.trouble.value)
            assertTrue(job.isActive)
            job.cancelAndJoin()
        }
    }

    @Test
    fun `a chat that is gone ends its page, any other no does not`() = runBlocking {
        says = { 500 to "" }
        val remote = remote()
        val job = watching(this) { remote.watchTalk("t1") }
        withTimeout(10_000) { remote.reach.first { it == Reach.REFUSED } }
        delay(200)
        assertTrue(job.isActive)
        says = { 404 to "" }
        nudges.update { it + 1 }
        withTimeout(10_000) { job.join() }
        assertTrue(remote.talk("t1").value.deleted)
    }

    @Test
    fun `an open chat can be read again although the app was killed`() = runBlocking {
        val chat = """{"op":"thread","thread":{"id":"t1"},"run":RUN,"messages":[{"id":"m1","role":"user"}]}"""
        for ((run, more) in listOf("null" to "", "\"r1\"" to "", "\"r1\"" to "\n{\"op\":\"message\",\"message\":{\"id\":\"m2\",\"role\":\"assistant\"}}")) {
            says = { if (it.endsWith("/live")) 200 to chat.replace("RUN", run) + more + "\n" else 200 to me }
            val files = Memory()
            // Its page stays open all the time.
            val job = watching(this) { remote(files).watchTalk("t1") }
            val count = if (more.isEmpty()) 1 else 2
            withTimeout(10_000) { while (remote(files).talk("t1").value.messages.size != count) delay(20) }
            assertTrue(job.isActive)
            job.cancelAndJoin()
        }
    }

    @Test
    fun `changes that never fit are not asked for without a pause`() = runBlocking {
        says = { if (it.endsWith("/live")) 200 to "{\"op\":\"thread\",\"thread\":{\"id\":\"t1\"}}\n{\"op\":\"doing\",\"id\":\"nobody\"}\n" else 200 to me }
        val job = watching(this) { remote().watchTalk("t1") }
        delay(1_500)
        job.cancelAndJoin()
        assertTrue("asked ${asked.size} times", asked.size in 3..6)
    }
}
