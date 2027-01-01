// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Store
import app.taude.line.Line
import app.taude.phone.Hugging
import app.taude.phone.Net
import app.taude.phone.NotAModel
import app.taude.phone.Online
import app.taude.phone.Pace
import app.taude.phone.Piece
import app.taude.phone.Shelf
import app.taude.phone.Size
import app.taude.phone.freshNet
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Keeps things in memory, but through the same words they are written down with. */
class Memory : Store {
    val all = java.util.concurrent.ConcurrentHashMap<String, String>()
    val sealed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    override fun <T> read(name: String, of: KSerializer<T>, secret: Boolean): T? = all[name]?.let { Line.json.decodeFromString(of, it) }
    override fun <T> write(name: String, of: KSerializer<T>, value: T, secret: Boolean) {
        all[name] = Line.json.encodeToString(of, value)
        if (secret) sealed += name
    }
    override fun delete(name: String) { all.remove(name) }
    override fun deleteAll(prefix: String) { all.keys.removeIf { it.startsWith(prefix) } }
}

class ShelfTest {
    @get:Rule val place = TemporaryFolder()
    private val server = MockWebServer()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val network = MutableStateFlow(Net.FREE)
    private val store = Memory()
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())

    private val model = GgufHead.model() + ByteArray(300_000) { (it * 31).toByte() }
    private val eyes = GgufHead.eyes() + ByteArray(5_000) { it.toByte() }
    /** What the server does with the next questions, one after the other; then it behaves. */
    private val tricks = ArrayDeque<(ByteArray, Int) -> MockResponse>()

    @Before fun open() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.headers["Range"]
                asked += "${request.url.pathSegments.last()} ${range ?: "-"}"
                val file = if (request.url.encodedPath.contains("mmproj")) eyes else model
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                synchronized(tricks) { tricks.removeFirstOrNull() }?.let { return it(file, from) }
                return rest(file, from).build()
            }
        }
        server.start()
    }

    @After fun close() {
        scope.cancel()
        server.close()
    }

    private fun rest(file: ByteArray, from: Int) = MockResponse.Builder().code(if (from > 0) 206 else 200).body(Buffer().write(file, from, file.size - from))
    private fun shelf(free: Long = 50_000_000_000) = Shelf(File(place.root, "models"), store, Hugging(freshNet(), server.url("/").toString().trimEnd('/')), freshNet(), scope, network) { free }
    private fun sum(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val online = Online("some/Tiny-GGUF", params = 1_000_000)
    private fun size(sum: String? = sum(model)) = Size("Q4_K_M", listOf(Piece("sub/Tiny-Q4_K_M.gguf", model.size.toLong(), sum)))
    private val look = Size("F16", listOf(Piece("mmproj-F16.gguf", eyes.size.toLong(), sum(eyes))))

    private fun <T> soon(work: suspend () -> T): T = runBlocking { withTimeout(15_000) { work() } }

    @Test fun `the natural voice comes in like a model, but isn't one`() {
        val voice = ByteArray(200_000) { (it * 7).toByte() }
        val piece = Piece("Supertonic/voice.gguf", voice.size.toLong(), sum(voice))
        tricks += { _, from -> rest(voice, from).build() }
        val shelf = Shelf(File(place.root, "models"), store, Hugging(freshNet(), server.url("/").toString().trimEnd('/')), freshNet(), scope, network, piece) { 50_000_000_000 }
        assertFalse(shelf.voice.value)
        shelf.getVoice()
        soon { shelf.voice.first { it } }
        assertArrayEquals(voice, shelf.voiceFile().readBytes())
        assertTrue(shelf.own.value.isEmpty())
        soon { shelf.fetches.first { it.isEmpty() } }
        // It is still known when the app starts again, and isn't swept away as a leftover.
        shelf.voiceFile().parentFile!!.setLastModified(0)
        shelf.tidy()
        val again = Shelf(File(place.root, "models"), store, Hugging(freshNet(), server.url("/").toString().trimEnd('/')), freshNet(), scope, network, piece) { 50_000_000_000 }
        assertTrue(again.voice.value)
        again.removeVoice()
        soon { while (again.voiceFile().exists()) kotlinx.coroutines.delay(5) }
    }

    @Test fun `a model comes in, is checked and stays`() {
        val shelf = shelf()
        shelf.get(online, size(), look)
        val own = soon { shelf.own.first { it.isNotEmpty() } }.single()
        assertEquals("Tiny", own.name)
        assertEquals("Q4_K_M", own.label)
        assertEquals("llama", own.head.arch)
        assertArrayEquals(model, shelf.file(own).readBytes())
        assertArrayEquals(eyes, shelf.eyes(own)!!.readBytes())
        soon { shelf.fetches.first { it.isEmpty() } }
        assertTrue(shelf.has("some/Tiny-GGUF", "Q4_K_M"))
        // Written down: the next start of the app finds it.
        soon { while (!store.all.containsKey("own-models")) kotlinx.coroutines.delay(20) }
        assertEquals(own, shelf().own.value.single())
    }

    @Test fun `a cut line goes on where it stopped`() {
        tricks += { file, from -> MockResponse.Builder().code(200).body(Buffer().write(file)).onResponseBody(SocketEffect.CloseSocket()).build() }
        val shelf = shelf()
        shelf.get(online, size(), null)
        val own = soon { shelf.own.first { it.isNotEmpty() } }.single()
        assertArrayEquals(model, shelf.file(own).readBytes())
        assertEquals("Tiny-Q4_K_M.gguf -", asked.first())
        assertTrue("$asked", asked.last().startsWith("Tiny-Q4_K_M.gguf bytes="))
    }

    @Test fun `a server that cannot go on begins again`() {
        tricks += { file, _ -> MockResponse.Builder().code(200).body(Buffer().write(file)).onResponseBody(SocketEffect.CloseSocket()).build() }
        tricks += { file, _ -> MockResponse.Builder().code(200).body(Buffer().write(file)).build() }
        val shelf = shelf()
        shelf.get(online, size(), null)
        assertArrayEquals(model, shelf.file(soon { shelf.own.first { it.isNotEmpty() } }.single()).readBytes())
    }

    @Test fun `a damaged file is not kept, and trying again helps`() {
        tricks += { file, _ -> MockResponse.Builder().code(200).body(Buffer().write(file.copyOf().also { it[200_000] = (it[200_000] + 1).toByte() })).build() }
        val shelf = shelf()
        val fetch = shelf.get(online, size(), null)
        assertEquals("The file arrived damaged. Try again.", soon { shelf.fetches.first { it.any { one -> one.problem != null } } }.single().problem)
        assertTrue(shelf.own.value.isEmpty())
        shelf.resume(fetch.id)
        assertEquals(1, soon { shelf.own.first { it.isNotEmpty() } }.size)
    }

    @Test fun `paused stays paused, and goes on after the app was closed`() {
        tricks += { file, _ -> MockResponse.Builder().code(200).body(Buffer().write(file)).throttleBody(20_000, 100, TimeUnit.MILLISECONDS).build() }
        val shelf = shelf()
        val fetch = shelf.get(online, size(), null)
        soon { shelf.paces.first { (it[fetch.id]?.done ?: 0) > 0 } }
        shelf.pause(fetch.id)
        soon { while (!(store.all["fetches"] ?: "").contains("\"paused\":true")) kotlinx.coroutines.delay(20) }
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val later = shelf()
        assertTrue(later.fetches.value.single().paused)
        assertTrue(later.paces.value[fetch.id]!!.done > 0)
        later.resume(fetch.id)
        assertArrayEquals(model, later.file(soon { later.own.first { it.isNotEmpty() } }.single()).readBytes())
        assertTrue("$asked", asked.last().contains("bytes="))
    }

    @Test fun `mobile data only when allowed`() {
        network.value = Net.COSTLY
        val shelf = shelf()
        val fetch = shelf.get(online, size(), null)
        soon { shelf.paces.first { it[fetch.id]?.what == Pace.WIFI } }
        assertTrue(asked.isEmpty())
        shelf.resume(fetch.id, anyNet = true)
        soon { shelf.own.first { it.isNotEmpty() } }
    }

    @Test fun `without internet it waits and then goes on by itself`() {
        network.value = Net.NONE
        val shelf = shelf()
        val fetch = shelf.get(online, size(), null)
        soon { shelf.paces.first { it[fetch.id]?.what == Pace.OFFLINE } }
        network.value = Net.FREE
        soon { shelf.own.first { it.isNotEmpty() } }
    }

    @Test fun `no space, gone files and doors that are shut`() {
        fun problem(shelf: Shelf): String {
            val fetch = shelf.get(online, size(), null)
            return soon { shelf.fetches.first { all -> all.any { it.id == fetch.id && it.problem != null } } }.first { it.id == fetch.id }.problem!!.also { shelf.drop(fetch.id) }
        }
        assertTrue(problem(shelf(free = 1000)).startsWith("Not enough space"))
        tricks += { _, _ -> MockResponse(404) }
        assertEquals("This file is no longer on Hugging Face.", problem(shelf()))
        tricks += { _, _ -> MockResponse(403) }
        assertTrue(problem(shelf()).contains("Hugging Face account"))
        // A file that never stops must not fill the phone.
        tricks += { file, _ -> MockResponse.Builder().code(200).body(Buffer().write(file).write(ByteArray(50_000))).build() }
        assertEquals("The file is larger than expected.", problem(shelf()))
    }

    @Test fun `the looking part can come later, and everything goes when the model does`() {
        val shelf = shelf()
        shelf.get(online, size(), null)
        val own = soon { shelf.own.first { it.isNotEmpty() } }.single()
        assertNull(shelf.eyes(own))
        shelf.getEyes(own, look)
        val now = soon { shelf.own.first { it.single().eyes != null } }.single()
        assertArrayEquals(eyes, shelf.eyes(now)!!.readBytes())
        val home = shelf.file(now).parentFile!!
        shelf.remove(now)
        soon { while (home.exists()) kotlinx.coroutines.delay(20) }
        assertTrue(shelf.own.value.isEmpty())
    }

    @Test fun `a file from the phone`() {
        val shelf = shelf()
        var far = 0L
        val own = soon { shelf.take("../../My Model.Q8_0.gguf", model.size.toLong(), { model.inputStream() }) { far = it } }
        assertEquals("Q8_0", own.label)
        assertEquals("Tiny", own.name)
        assertEquals(model.size.toLong(), far)
        assertTrue(shelf.file(own).canonicalPath.startsWith(File(place.root, "models").canonicalPath))
        assertThrows(NotAModel::class.java) { soon { shelf.take("x.gguf", null, { eyes.inputStream() }) } }
        assertThrows(NotAModel::class.java) { soon { shelf.take("x.gguf", null, { "hello".byteInputStream() }) } }
        assertEquals(1, File(place.root, "models").listFiles()!!.size)
    }

    @Test fun `names from outside are only names`() {
        assertEquals("b_c.gguf", Shelf.plain("../a/b c.gguf"))
        assertEquals("model", Shelf.plain(".."))
        assertFalse(Shelf.plain("..hidden").startsWith("."))
        assertEquals("812 MB", Shelf.gigabytes(812_000_000))
        assertEquals("2.5 GB", Shelf.gigabytes(2_497_282_336))
    }
}
