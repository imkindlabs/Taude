// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.line.Line
import app.bleep.line.Refused
import app.bleep.phone.ChatWire
import app.bleep.phone.How
import app.bleep.phone.Look
import app.bleep.phone.MessagesWire
import app.bleep.phone.Said
import app.bleep.phone.ThinkSplit
import app.bleep.phone.Word
import app.bleep.phone.freshNet
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WireTest {
    private val server = MockWebServer()
    private val base get() = server.url("/v1").toString()

    @Before fun open() = server.start()
    @After fun close() = server.close()

    private fun says(vararg events: String, end: String = "data: [DONE]\n\n") =
        server.enqueue(MockResponse(200, headersOf("Content-Type", "text/event-stream"), events.joinToString("") { "event: x\ndata: $it\n\n" } + end))

    private fun sent(): JsonObject = Line.json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
    private val hello = listOf(Word(Word.RULES, "Be brief."), Word(Word.USER, "Hello"))

    @Test fun `words, thoughts, progress and speed`() = runBlocking {
        says(
            """{"choices":[],"prompt_progress":{"total":110,"cache":10,"processed":60}}""",
            """{"choices":[{"delta":{"role":"assistant","content":null,"reasoning_content":"Hm"}}]}""",
            """{"choices":[{"delta":{"content":"Hi"}}]}""", """{"choices":[{"delta":{"content":" there"}}]}""",
            """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
            """{"choices":[],"usage":{"prompt_tokens":36,"completion_tokens":6},"timings":{"predicted_per_second":12.5}}""",
        )
        val said = ChatWire(freshNet(), base, "k", "Test").ask(hello, How("m")).toList()
        assertEquals(listOf(Said.Reading(50), Said.Thought("Hm"), Said.Words("Hi"), Said.Words(" there"), Said.End("stop", 36, 6, 12.5)), said)
        val request = server.takeRequest()
        assertEquals("/v1/chat/completions", request.url.encodedPath)
        assertEquals("Bearer k", request.headers["Authorization"])
        val body = Line.json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("system", body["messages"]!!.jsonArray[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertNull(body["reasoning_effort"])
    }

    @Test fun `a field a server does not know is left out and nothing is said twice`() = runBlocking {
        server.enqueue(MockResponse(400, body = """{"error":{"message":"Unsupported parameter: 'reasoning_effort'","type":"invalid_request_error"}}"""))
        server.enqueue(MockResponse(422, body = """{"detail":"stream_options: extra fields not permitted"}"""))
        says("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""")
        val said = ChatWire(freshNet(), base, null, "Test").ask(hello, How("m", "high", listOf("low", "high"))).toList()
        assertEquals(Said.Words("ok"), said.first())
        assertEquals("high", sent()["reasoning_effort"]!!.jsonPrimitive.content)
        assertTrue("stream_options" in sent())
        sent().let { assertFalse("stream_options" in it || "reasoning_effort" in it) }
    }

    @Test fun `companies with a switch of its own for thinking`() = runBlocking {
        repeat(2) { says("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""") }
        val wire = ChatWire(freshNet(), base, "k", "DeepSeek")
        wire.ask(hello, How("m", "off", listOf("off", "low", "high"), switch = true)).toList()
        sent().let { assertEquals("""{"type":"disabled"}""", it["thinking"].toString()); assertNull(it["reasoning_effort"]) }
        wire.ask(hello, How("m", "low", listOf("off", "low", "high"), switch = true)).toList()
        sent().let { assertEquals("""{"type":"enabled"}""", it["thinking"].toString()); assertEquals("low", it["reasoning_effort"]!!.jsonPrimitive.content) }
    }

    @Test fun `an answer that breaks off is not taken for a whole one`() {
        says("""{"choices":[{"delta":{"content":"Half"}}]}""", end = "")
        assertThrows(IOException::class.java) { runBlocking { ChatWire(freshNet(), base, null, "Test").ask(hello, How("m")).toList() } }
        // Some servers end properly and never say why they did.
        says("""{"choices":[{"delta":{"content":"Whole"}}]}""")
        runBlocking { assertEquals(2, ChatWire(freshNet(), base, null, "Test").ask(hello, How("m")).toList().size) }
    }

    @Test fun `what went wrong is said in plain words with the server's own`() {
        fun asked(status: Int, body: String): Refused {
            server.enqueue(MockResponse(status, body = body))
            return assertThrows(Refused::class.java) { runBlocking { ChatWire(freshNet(), base, "k", "OpenAI").ask(hello, How("m")).toList() } }
        }
        assertEquals("OpenAI does not accept this key.", asked(401, "").message)
        assertEquals("OpenAI does not have this model. It says: No model m", asked(404, """{"error":{"message":"No model m"}}""").message)
        assertEquals("OpenAI says: the request exceeds the available context size", asked(400, """{"error":{"code":400,"message":"the request exceeds the available context size","type":"exceed_context_size_error"}}""").message)
        says("""{"error":{"message":"overloaded","code":"529"}}""")
        assertEquals("overloaded", assertThrows(Refused::class.java) { runBlocking { ChatWire(freshNet(), base, "k", "X").ask(hello, How("m")).toList() } }.message)
    }

    @Test fun `whoever stops listening hangs up`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("data: {\"choices\":[{\"delta\":{\"content\":\"word \"}}]}\n\n".repeat(400)).throttleBody(120, 100, TimeUnit.MILLISECONDS).build())
        val before = System.nanoTime()
        assertEquals(Said.Words("word "), ChatWire(freshNet(), base, null, "Test").ask(hello, How("m")).first())
        assertTrue((System.nanoTime() - before) / 1_000_000 < 5_000)
        delay(50)
    }

    @Test fun `Anthropic's form`() = runBlocking {
        says(
            """{"type":"message_start","message":{"id":"msg_1","usage":{"input_tokens":5,"cache_read_input_tokens":20,"cache_creation_input_tokens":3}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            """{"type":"ping"}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Hm"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"xyz"}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Hi"}}""",
            """{"type":"message_delta","delta":{"stop_reason":"max_tokens"},"usage":{"output_tokens":12}}""",
            """{"type":"message_stop"}""", end = "",
        )
        val words = hello + Word(Word.MODEL, "Yes?") + Word(Word.USER, "Look", listOf(Look("image/png", byteArrayOf(1, 2, 3))))
        val said = MessagesWire(freshNet(), base, "k", "Anthropic").ask(words, How("claude-opus-5-6", "high", listOf("low", "medium", "high"), most = 128_000)).toList()
        assertEquals(listOf(Said.Thought("Hm"), Said.Words("Hi"), Said.End(Said.LENGTH, 28, 12)), said)
        val request = server.takeRequest()
        assertEquals("/v1/messages", request.url.encodedPath)
        assertEquals("k", request.headers["x-api-key"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertNull(request.headers["Authorization"])
        val body = Line.json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("Be brief.", body["system"]!!.jsonPrimitive.content)
        assertEquals("64000", body["max_tokens"]!!.jsonPrimitive.content)
        assertEquals("adaptive", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("high", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        // The settings of chance are refused by the newest version, so they are never sent.
        assertTrue(listOf("temperature", "top_p", "top_k").none { it in body })
        val last = body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonArray
        assertEquals(listOf("image", "text"), last.map { it.jsonObject["type"]!!.jsonPrimitive.content })
        assertEquals("AQID", last[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals(3, body["messages"]!!.jsonArray.size)
    }

    @Test fun `a model of the older kind thinks with a number of tokens, or not at all`() = runBlocking {
        val done = """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":1}}"""
        says(done, end = "")
        says(done, end = "")
        val wire = MessagesWire(freshNet(), base, "k", "Anthropic")
        wire.ask(hello, How("old", "high", listOf("off", "high"), budget = true)).toList()
        assertEquals("enabled", sent()["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        wire.ask(hello, How("old", "off", listOf("off", "high"), budget = true)).toList()
        assertFalse("thinking" in sent())
    }

    @Test fun `a declined question is no empty answer`() {
        says("""{"type":"message_delta","delta":{"stop_reason":"refusal","stop_details":{"type":"refusal","category":"cyber","explanation":"Not this one."}}}""", end = "")
        val no = assertThrows(Refused::class.java) { runBlocking { MessagesWire(freshNet(), base, "k", "Anthropic").ask(hello, How("m")).toList() } }
        assertEquals("Anthropic declined to answer this. Not this one.", no.message)
    }

    // --- Thoughts inside the answer ------------------------------------------------------------------

    private fun split(vararg pieces: String): Pair<String, String> {
        val split = ThinkSplit()
        val all = pieces.flatMap { split.take(it) } + split.rest()
        return all.filterIsInstance<Said.Thought>().joinToString("") { it.text } to all.filterIsInstance<Said.Words>().joinToString("") { it.text }
    }

    @Test fun `marks are found in one piece and letter by letter`() {
        val text = "<think>\nLet me see </thin no.</think>\n\nYes < 3."
        assertEquals("\nLet me see </thin no." to "Yes < 3.", split(text))
        assertEquals("\nLet me see </thin no." to "Yes < 3.", split(*text.map { it.toString() }.toTypedArray()))
        assertEquals("a" to "b", split("[THINK]a[/THINK]b"))
    }

    @Test fun `an answer about the marks stays as it is`() {
        val text = "Write <think> first."
        assertEquals("" to text, split(*text.map { it.toString() }.toTypedArray()))
        assertEquals("" to "<th", split("<th"))
        assertEquals("" to "<b>bold</b>", split("<b>", "bold</b>"))
        assertEquals("never ends" to "", split("<think>never ends"))
    }

    @Test fun `pictures arrive as they are`() = assertArrayEquals(byteArrayOf(1), Look("image/png", byteArrayOf(1)).data)
}
