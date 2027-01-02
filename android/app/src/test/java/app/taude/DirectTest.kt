// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.line.DeviceKey
import app.taude.line.Direct
import app.taude.line.Doors
import app.taude.line.Line
import app.taude.line.NotReached
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointOptions
import computer.iroh.RelayMode
import computer.iroh.presetMinimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.Socket

/** The direct line with both ends on this computer and no relay. */
class DirectTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = MockWebServer()
    private val web = OkHttpClient()
    private var host: Endpoint? = null

    @Before
    fun start() {
        assumeTrue("iroh has no build for this system", runCatching { presetMinimal() }.isSuccess)
        gate.start()
    }

    @After
    fun stop() {
        scope.cancel()
        runBlocking { host?.shutdown() }
        gate.close()
    }

    private suspend fun near(alpns: List<ByteArray>? = null) =
        Endpoint.bind(EndpointOptions(preset = presetMinimal(), relayMode = RelayMode.disabled(), alpns = alpns))

    /** The computer: every stream goes to the gate. */
    private suspend fun waits(): Endpoint {
        val end = near(listOf("taude/line/1".toByteArray())).also { host = it }
        scope.launch {
            while (true) {
                val caller = end.acceptNext() ?: break
                launch { runCatching { streams(caller.accept().connect()) } }
            }
        }
        return end
    }

    private suspend fun streams(line: Connection) {
        while (true) {
            val stream = line.acceptBi()
            val socket = Socket("127.0.0.1", gate.port)
            scope.launch {
                val to = socket.getOutputStream()
                while (true) to.write(stream.recv().read(4096u).takeIf { it.isNotEmpty() } ?: break)
            }
            scope.launch {
                val piece = ByteArray(4096)
                while (true) {
                    val n = socket.getInputStream().read(piece)
                    if (n < 0) break
                    stream.send().writeAll(piece.copyOf(n))
                }
                stream.send().finish()
            }
        }
    }

    private fun post(url: String, words: ByteArray) =
        web.newCall(Request.Builder().url(url).post(words.toRequestBody()).build()).execute().use { it.body.bytes() }

    @Test
    fun whatGoesInComesOutWhole() = runBlocking {
        val end = waits()
        val direct = Direct(scope, places = { listOf(end.addr()) }, bind = { near() })
        val url = withTimeout(10_000) { direct.door("iroh://x") }!!
        assertEquals("the door stays where it is", url, direct.door("iroh://x"))
        val asked = ByteArray(700_000) { (it * 7).toByte() }
        val answer = ByteArray(2_000_000) { (it * 3).toByte() }
        repeat(3) { gate.enqueue(MockResponse.Builder().body(Buffer().write(answer)).build()) }
        repeat(3) {
            assertArrayEquals(answer, post(url, asked))
            assertArrayEquals(asked, gate.takeRequest().body!!.toByteArray())
        }
    }

    @Test
    fun itHangsUpWhenNobodyUsesItAndCallsAgain() = runBlocking {
        val end = waits()
        var calls = 0
        val direct = Direct(scope, idle = 200, places = { listOf(end.addr()) }, bind = { calls++; near() })
        val url = withTimeout(10_000) { direct.door("iroh://x") }!!
        delay(1_500)
        gate.enqueue(MockResponse(body = "again"))
        assertEquals("again", post(url, ByteArray(1)).decodeToString())
        assertEquals(2, calls)
    }

    @Test
    fun nobodyAnswers() = runBlocking {
        val end = waits()
        val gone = end.addr()
        end.shutdown()
        host = null
        val direct = Direct(scope, places = { emptyList() }, bind = { near() })
        assertNull(direct.door("iroh://x"))
        assertNotEquals(0, gone.directAddresses().size)
    }

    /** A line to [gate], which answers everybody like a stranger: that is enough to be found. */
    private suspend fun line(places: List<String>, doors: Doors) =
        Line(DeviceKey(ByteArray(16), ByteArray(32)), places, doors = doors).also { it.direct = "iroh://x" }

    @Test
    fun aComputerWithNoOtherAddressIsFoundByItsDirectLine() = runBlocking {
        repeat(4) { gate.enqueue(MockResponse(code = 404)) }
        val asked = mutableListOf<String>()
        val here = "http://127.0.0.1:${gate.port}"
        val line = line(listOf("http://127.0.0.1:1"), Doors { asked += it; here })
        runCatching { line.ask("GET", "/x") }
        assertEquals(listOf("iroh://x"), asked)
        assertEquals(here, line.best)
        // Today's addresses don't make it forget a door that works.
        line.addresses = listOf("http://127.0.0.1:2")
        assertEquals(here, line.best)
    }

    @Test
    fun withoutAnyWayItSaysSo() = runBlocking {
        val line = line(listOf("http://127.0.0.1:1"), Doors { null })
        assertEquals(NotReached::class, runCatching { line.ask("GET", "/x") }.exceptionOrNull()!!::class)
    }
}
