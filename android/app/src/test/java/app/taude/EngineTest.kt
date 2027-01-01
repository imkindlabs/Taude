// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.phone.Broken
import app.taude.phone.Engine
import app.taude.phone.Gguf
import app.taude.phone.How
import app.taude.phone.Load
import app.taude.phone.Said
import app.taude.phone.Sight
import app.taude.phone.Word
import app.taude.phone.freshNet
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngineTest {
    @get:Rule val place = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val launcher = Fake()

    @After fun close() {
        scope.cancel()
        launcher.started.forEach { it.destroyForcibly() }
    }

    /** Plays the engine: a server on the port it was told, that dies when it is told to. */
    private class Program(val command: List<String>, val key: String, words: String, private var code: Int?) : Process() {
        private val over = CountDownLatch(if (code == null) 1 else 0)
        private val input = ByteArrayInputStream(words.toByteArray())
        val server = MockWebServer()
        var health = 0
        var answer: () -> MockResponse = {
            MockResponse(200, headersOf("Content-Type", "text/event-stream"), "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
        }

        init {
            if (code == null) {
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse = when {
                        request.url.encodedPath == "/health" -> MockResponse(if (++health > 2) 200 else 503)
                        request.headers["Authorization"] != "Bearer $key" -> MockResponse(401)
                        else -> answer()
                    }
                }
                server.start(InetAddress.getByName("127.0.0.1"), command[command.indexOf("--port") + 1].toInt())
            }
        }

        fun die(with: Int) {
            code = with
            server.close()
            over.countDown()
        }

        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int { over.await(); return code!! }
        override fun waitFor(timeout: Long, unit: TimeUnit) = over.await(timeout, unit)
        override fun exitValue(): Int = code ?: throw IllegalThreadStateException()
        override fun isAlive() = over.count > 0
        override fun destroy() { if (isAlive) die(143) }
        override fun destroyForcibly(): Process { if (isAlive) die(137); return this }
    }

    private class Fake : Engine.Launcher {
        val started = ArrayList<Program>()
        val killed = ArrayList<Int>()
        var words = ""
        var code: Int? = null
        override fun start(command: List<String>, surroundings: Map<String, String>, home: File) = Program(command, surroundings["LLAMA_API_KEY"]!!, words, code).also { started += it }
        override fun pid(process: Process) = 4711
        override fun isOurs(pid: Int, name: String) = pid == 99 && name == "libtaude-engine.so"
        override fun kill(pid: Int) { killed += pid }
    }

    private val home get() = File(place.root, "engine")
    private fun engine() = Engine(File(place.root, "libtaude-engine.so").apply { writeText("x") }, setOf("llama", "qwen35"), home, freshNet(), scope, 4, { true }, launcher)
    private fun load(name: String = "a", context: Int = 4096, eyes: Boolean = false, detail: Int = Sight.QUICK) =
        Load(name, File(place.root, "$name.gguf"), context, File(place.root, "eyes.gguf").takeIf { eyes }, detail)
    private val hello = listOf(Word(Word.USER, "Hello"))
    private suspend fun Engine.say(load: Load) = use(load) { it.ask(hello, How("m")).toList() }

    @Test fun `it starts once, answers, and stays for the next message`() = runBlocking {
        val engine = engine()
        assertEquals(Said.Words("hi"), engine.say(load()).first())
        engine.say(load())
        val one = launcher.started.single()
        assertTrue(engine.now.value!!.ready)
        // The key is not among the words other programs can read.
        assertTrue(one.command.none { one.key in it })
        assertEquals("127.0.0.1", one.command[one.command.indexOf("--host") + 1])
        assertEquals("4711", File(home, "engine.pid").readText())
        engine.stop()
        assertFalse(one.isAlive)
        assertNull(engine.now.value)
        assertFalse(File(home, "engine.pid").exists())
        engine.say(load())
        assertEquals(2, launcher.started.size)
    }

    @Test fun `another model takes its place, and pictures bring the looking part once`() = runBlocking {
        val engine = engine()
        engine.say(load("a"))
        engine.say(load("b"))
        assertEquals(listOf(false, true), launcher.started.map { it.isAlive })
        engine.say(load("b", eyes = true))
        assertTrue("--mmproj" in launcher.started.last().command)
        engine.say(load("b"))
        assertEquals(3, launcher.started.size)
        engine.say(load("b", context = 8192))
        assertEquals(4, launcher.started.size)
    }

    @Test fun `a picture never takes more than the phone can bear`() = runBlocking {
        val engine = engine()
        fun most() = launcher.started.last().command.let { it.getOrNull(it.indexOf("--image-max-tokens") + 1).takeIf { _ -> "--image-max-tokens" in it } }
        engine.say(load(detail = Sight.CLOSE))
        assertNull(most())
        engine.say(load(eyes = true))
        assertEquals("256", most())
        engine.say(load(eyes = true, detail = Sight.CLOSE))
        assertEquals("1024", most())
        // How closely it looks says nothing about a chat without pictures.
        engine.say(load())
        assertEquals(3, launcher.started.size)
        assertEquals(1034 to 775, Sight.size(2048, 1536, Sight.QUICK))
        assertNull(Sight.size(800, 600, Sight.QUICK))
        assertNull(Sight.size(2048, 1536, Sight.CLOSE))
        assertEquals(1, Sight.size(100_000_000, 1, Sight.QUICK)!!.second)
    }

    @Test fun `two chats take turns`() = runBlocking {
        val engine = engine()
        listOf(async(Dispatchers.Default) { engine.say(load("a")) }, async(Dispatchers.Default) { engine.say(load("b")) }, async(Dispatchers.Default) { engine.say(load("a")) }).awaitAll()
        assertEquals(1, launcher.started.count { it.isAlive })
    }

    @Test fun `why it did not start is said so that it helps`() {
        fun why(words: String, code: Int): Broken {
            launcher.words = words
            launcher.code = code
            return assertThrows(Broken::class.java) { runBlocking { engine().say(load()) } }
        }
        assertTrue(why("error loading model architecture: unknown model architecture: 'dory2'\n", 1).message!!.contains("architecture (dory2)"))
        why("loading\n", 137).let { assertTrue(it.memory); assertTrue(it.message!!.contains("memory")) }
        assertTrue(why("ggml_aligned_malloc: failed to allocate 9000 MB\n", 1).memory)
        assertTrue(why("tensor 'blk.0' data is not within the file bounds, model is corrupted\n", 1).message!!.contains("damaged"))
        assertEquals("The model could not be started. Details: error: invalid argument: --foo", why("error: invalid argument: --foo\nbye\n", 1).message)
    }

    @Test fun `stopped by Android in the middle of an answer`() {
        val engine = engine()
        runBlocking { engine.say(load()) }
        val one = launcher.started.single()
        one.answer = {
            Thread { Thread.sleep(80); one.die(137) }.start()
            MockResponse.Builder().code(200).body("data: {\"choices\":[{\"delta\":{\"content\":\"word \"}}]}\n\n".repeat(200)).throttleBody(100, 50, TimeUnit.MILLISECONDS).build()
        }
        val no = assertThrows(Broken::class.java) { runBlocking { engine.say(load()) } }
        assertTrue(no.memory)
        // The next message simply starts it again.
        runBlocking { engine.say(load()) }
        assertEquals(2, launcher.started.size)
    }

    @Test fun `one that was left behind is ended first`() {
        home.mkdirs()
        File(home, "engine.pid").writeText("99")
        runBlocking { engine().say(load()) }
        assertEquals(listOf(99), launcher.killed)
        File(home, "engine.pid").writeText("100")
        runBlocking { engine().say(load()) }
        assertEquals(listOf(99), launcher.killed)
    }

    @Test fun `letting go does not cut an answer`() = runBlocking {
        val engine = engine()
        engine.use(load()) { engine.ease(); assertNotNull(engine.now.value) }
        engine.ease()
        assertNull(engine.now.value)
    }

    @Test fun `a build without the engine says so`() {
        val none = Engine(null, emptySet(), home, freshNet(), scope, launcher = launcher)
        assertFalse(none.able)
        assertThrows(Broken::class.java) { runBlocking { none.say(load()) } }
        assertTrue(none.knows("anything"))
        assertFalse(engine().knows("dory2"))
    }

    @Test fun `the big cores do the work`() {
        assertEquals(4, Engine.cores(listOf(2_000_000, 2_000_000, 2_000_000, 2_000_000, 2_800_000, 2_800_000, 2_800_000, 3_200_000).map { it.toLong() }.map { if (it == 2_000_000L) 1_800_000L else it }))
        assertEquals(6, Engine.cores(List(6) { 3_530_000L } + List(2) { 4_320_000L }))
        assertEquals(4, Engine.cores(List(6) { 1L }))
        assertEquals(2, Engine.cores(List(6) { 1_800_000L } + List(2) { 4_000_000L }))
        assertEquals(4, Engine.cores(emptyList()))
    }

    @Test fun `thinking is asked for the way the model knows`() {
        assertEquals("""{"return_progress":true}""", Engine.extra(Gguf(), "high").toString())
        // A model that thinks no matter what it is told is stopped at once.
        assertEquals("""{"return_progress":true,"chat_template_kwargs":{"enable_thinking":false},"thinking_budget_tokens":0}""", Engine.extra(Gguf(thinks = true), "off").toString())
        val high = Engine.extra(Gguf(thinks = true, levels = true), "high", 12.0)
        assertEquals("""{"enable_thinking":true,"reasoning_effort":"high"}""", high["chat_template_kwargs"].toString())
        assertEquals("720", high["thinking_budget_tokens"].toString())
        assertTrue("reasoning_budget_message" in high)
        assertTrue(Engine.efforts(Gguf()).isEmpty())
        assertEquals(listOf("off", "low", "medium", "high"), Engine.efforts(Gguf(thinks = true)))
    }

    @Test fun `thinking ends after a time, on slow phones and on fast ones`() {
        assertEquals(listOf(0, 180, 360, 720), Engine.efforts(Gguf(thinks = true)).map { Engine.budget(it, 12.0) })
        assertEquals(480, Engine.budget("high", null))
        assertEquals(32, Engine.budget("low", 1.0))
        assertEquals(4096, Engine.budget("high", 500.0))
    }
}
