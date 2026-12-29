// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.line.Refused
import app.bleep.phone.Access
import app.bleep.phone.House
import app.bleep.phone.Keys
import app.bleep.phone.Known
import app.bleep.phone.freshNet
import app.bleep.ui.offer
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = Memory()

    @After fun close() {
        scope.cancel()
        server.close()
    }

    @Test fun `a key says what it brings, models for images too`() {
        fun offer(models: Int, painters: Int) = offer(Access("a", "custom", "A", "", models = List(models) { Known("m$it", "Model $it") }, painters = List(painters) { Known("p$it", "Painter $it") }))
        assertEquals("Model 0", offer(1, 0))
        assertEquals("Painter 0, for images", offer(0, 1))
        assertEquals("312 models, 8 for images", offer(312, 8))
        assertEquals("1 model, 2 for images", offer(1, 2))
        assertEquals("3 models for images", offer(0, 3))
        assertEquals("0 models", offer(0, 0))
    }

    @Test fun `Anthropic's list says itself what each model can do`() {
        val models = Keys.read(
            """{"data":[
            {"type":"model","id":"claude-opus-5-6","display_name":"Claude Opus 5.6","max_input_tokens":1000000,"max_tokens":128000,"capabilities":{
              "image_input":{"supported":true},"thinking":{"supported":true,"types":{"enabled":{"supported":false},"adaptive":{"supported":true}}},
              "effort":{"supported":true,"low":{"supported":true},"medium":{"supported":true},"high":{"supported":true},"max":{"supported":true},"xhigh":{"supported":true}}}},
            {"type":"model","id":"claude-haiku-4-5","display_name":"Claude Haiku 4.5","max_input_tokens":200000,"max_tokens":64000,"capabilities":{
              "image_input":{"supported":true},"thinking":{"supported":true,"types":{"enabled":{"supported":true},"adaptive":{"supported":false}}},"effort":{"supported":false}}}
            ],"has_more":false}""",
            House.ANTHROPIC,
        )!!
        val (opus, haiku) = models
        assertEquals("Claude Opus 5.6", opus.name)
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), opus.efforts)
        assertEquals(1_000_000L, opus.context)
        assertEquals(128_000, opus.most)
        assertEquals(true, opus.sees)
        assertFalse(opus.budget)
        assertTrue(haiku.budget)
        assertEquals(listOf("off", "high"), haiku.efforts)
    }

    @Test fun `OpenRouter and Hugging Face`() {
        val models = Keys.read(
            """{"data":[
            {"id":"moonshotai/kimi-k3.2-flash","name":"MoonshotAI: Kimi K3.2 Flash","created":1798207066,"context_length":1048576,"architecture":{"input_modalities":["text","image","video"],"output_modalities":["text"]},
             "top_provider":{"max_completion_tokens":943718},"reasoning":{"mandatory":true,"supported_efforts":["max","xhigh","high","medium","low"],"default_effort":"max"}},
            {"id":"tencent/hy4.1-flash","name":"Tencent: Hy4.1 Flash","context_length":262144,"architecture":{"input_modalities":["text"],"output_modalities":["text"]},"reasoning":{"supported_efforts":["high","none"],"default_effort":"high"}},
            {"id":"some/pictures","architecture":{"input_modalities":["text"],"output_modalities":["image"]}},
            {"id":"zai-org/GLM-5.4","object":"model","providers":[{"context_length":131072},{"context_length":1048576}],"architecture":{"input_modalities":["text"],"output_modalities":["text"]},"reasoning":{"mandatory":false}}
            ]}""",
            House.OPENROUTER,
        )!!
        assertEquals(listOf("Kimi K3.2 Flash", "Hy4.1 Flash", ""), models.map { it.name })
        assertEquals("max", models[0].usual)
        assertEquals(listOf("off", "high"), models[1].efforts)
        assertEquals(false, models[1].sees)
        assertEquals(1_048_576L, models[2].context)
        assertTrue(models[2].efforts.isEmpty())
    }

    @Test fun `lists that only name the models`() {
        val open = Keys.read("""{"object":"list","data":[{"id":"gpt-6.2"},{"id":"gpt-4o"},{"id":"text-embedding-3-large"},{"id":"gpt-image-2"},{"id":"whisper-1"},{"id":"gpt-realtime"},{"id":"o4-mini"},{"id":"gpt-6.2"}]}""", House.OPENAI)!!
        assertEquals(listOf("gpt-6.2", "gpt-4o", "o4-mini"), open.map { it.id })
        assertEquals(listOf("low", "medium", "high"), open[0].efforts)
        assertTrue(open[1].efforts.isEmpty())
        assertNull(open[0].sees)
        val google = Keys.read(
            """{"models":[{"name":"models/gemini-3.5-flash","displayName":"Gemini 3.5 Flash","inputTokenLimit":1048576,"outputTokenLimit":65536,"supportedGenerationMethods":["generateContent"],"thinking":true},
            {"name":"models/gemini-embedding-001","supportedGenerationMethods":["embedContent"]}]}""",
            House.GEMINI,
        )!!.single()
        assertEquals("gemini-3.5-flash", google.id)
        assertEquals("Gemini 3.5 Flash", google.name)
        assertEquals(3, google.efforts.size)
        val mistral = Keys.read("""{"data":[{"id":"magistral-medium-latest","max_context_length":131072,"capabilities":{"completion_chat":true,"vision":true,"reasoning":true}},{"id":"mistral-embed","capabilities":{"completion_chat":false}}]}""", House.MISTRAL)!!.single()
        assertEquals(true, mistral.sees)
        assertEquals(131_072L, mistral.context)
        // A llama.cpp server at home names its model by the file.
        val own = Keys.read("""{"models":[{"name":"x"}],"object":"list","data":[{"id":"Qwen4-35B.gguf","meta":{"n_ctx_train":262144}}]}""", House.OWN)!!.single()
        assertEquals("Qwen4-35B.gguf", own.id)
        assertEquals(262_144L, own.context)
        assertNull(Keys.read("<html>", House.OWN))
        assertNull(Keys.read("""{"status":"ok"}""", House.OWN))
    }

    @Test fun `addresses as people type them`() {
        assertEquals("http://192.168.1.20:11434/v1", Keys.place("192.168.1.20:11434"))
        assertEquals("http://laptop:8080/v1", Keys.place(" laptop:8080/ "))
        assertEquals("http://pc.local:1234/v1", Keys.place("pc.local:1234/v1/chat/completions"))
        assertEquals("https://api.example.com/v1", Keys.place("api.example.com"))
        assertEquals("https://api.example.com/openai", Keys.place("https://api.example.com/openai/"))
        assertEquals("http://100.101.2.3:8080/v1", Keys.place("100.101.2.3:8080"))
        assertThrows(IOException::class.java) { Keys.place("  ") }
        assertThrows(IOException::class.java) { Keys.place("https://") }
    }

    @Test fun `a key is tried before it is kept, and kept sealed`() = runBlocking {
        server.start()
        val keys = Keys(store, freshNet(), scope)
        val address = "127.0.0.1:${server.port}"
        server.enqueue(MockResponse(401, body = """{"error":{"message":"bad key"}}"""))
        val no = assertThrows(Refused::class.java) { runBlocking { keys.add(House.OWN, "wrong", address) } }
        assertTrue(no.message!!.contains("does not accept this key"))
        assertTrue(keys.all.value.isEmpty())
        server.enqueue(MockResponse(200, body = """{"data":[{"id":"one"}]}"""))
        val access = keys.add(House.OWN, " secret ", address, "Home")
        assertEquals("secret", access.key)
        assertFalse("secret" in access.toString())
        repeat(2) { server.takeRequest() }
        // The same server again replaces what was there.
        server.enqueue(MockResponse(200, body = """{"data":[{"id":"one"},{"id":"two"}]}"""))
        assertEquals(access.id, keys.add(House.OWN, "newer", address).id)
        assertEquals(2, keys.all.value.single().models.size)
        assertEquals("Bearer newer", server.takeRequest().headers["Authorization"])
        while (store.sealed.isEmpty()) delay(10)
        assertEquals(setOf("keys"), store.sealed)
        server.enqueue(MockResponse(200, body = "hello"))
        assertThrows(IOException::class.java) { runBlocking { keys.refresh(access.id) } }
        // What was known stays when asking again fails.
        assertEquals(2, keys.all.value.single().models.size)
        keys.remove(access.id)
        assertTrue(keys.all.value.isEmpty())
    }

    @Test fun `every company has an address and a place to make a key`() {
        House.entries.filter { it != House.OWN }.forEach {
            assertTrue(it.title, it.base.startsWith("https://") && it.keys.startsWith("https://"))
            assertEquals(it, House.of(it.kind))
        }
        assertEquals(House.OWN, House.of("something"))
    }
}
