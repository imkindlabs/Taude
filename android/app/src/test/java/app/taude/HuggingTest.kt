// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.phone.Gated
import app.taude.phone.Hugging
import app.taude.phone.NoSuchModel
import app.taude.phone.Order
import app.taude.phone.Piece
import app.taude.phone.freshNet
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HuggingTest {
    private val server = MockWebServer()
    private var word: String? = null
    private val hugging by lazy { Hugging(freshNet(), server.url("/").toString().trimEnd('/')) { word } }

    @Before fun open() = server.start()
    @After fun close() = server.close()

    private val list = """[
        {"id":"unsloth/Qwen3.5-4B-GGUF","pipeline_tag":"image-text-to-text","downloads":2758507,"likes":695,"createdAt":"2026-03-02T10:00:00.000Z","gated":false,
         "gguf":{"total":4205751296,"architecture":"qwen35","context_length":262144,"chat_template":"{% if enable_thinking %} tool_calls"}},
        {"id":"ampixa/sanoTTS","pipeline_tag":"text-to-speech","gguf":{"total":294279,"architecture":"sanotts"}},
        {"id":"LiquidAI/LFM3-1.7B-DFlash2-GGUF","pipeline_tag":"text-generation","gguf":{"total":338797824,"architecture":"dflash","chat_template":"x"}},
        {"id":"some/Mixed-35B-A3B-GGUF","pipeline_tag":"image-text-to-text","gated":"auto","gguf":{"total":26817024,"architecture":"qwen4exp"}},
        {"id":"../../etc","pipeline_tag":"text-generation","gguf":{"total":1,"architecture":"llama","chat_template":"x"}}
    ]"""

    @Test fun `the list holds what one can talk to`() = runBlocking {
        val next = "${server.url("/")}api/models?cursor=abc"
        server.enqueue(MockResponse(200, headersOf("Link", "<$next>; rel=\"next\""), list))
        val page = hugging.list(Order.TRENDING, largest = 5_100_000_000)
        val asked = server.takeRequest()
        assertEquals("min:0,max:5100000000", asked.url.queryParameter("num_parameters"))
        assertEquals("trendingScore", asked.url.queryParameter("sort"))
        assertNull(asked.headers["Authorization"])
        val one = page.models.single()
        assertEquals("Qwen3.5-4B", one.name)
        assertEquals("unsloth", one.owner)
        assertEquals("2026-03-02", one.day)
        assertTrue(one.sees && one.thinks && one.tools)
        assertFalse(one.gated)
        assertEquals(next, page.next)
    }

    @Test fun `a search also finds those whose first file is an extra`() = runBlocking {
        server.enqueue(MockResponse(200, headersOf("Link", "<https://elsewhere.example/x>; rel=\"next\""), list))
        val page = hugging.list(Order.MOST, "35b mixed")
        assertEquals("35b mixed", server.takeRequest().url.queryParameter("search"))
        val mixed = page.models.last()
        assertEquals("some/Mixed-35B-A3B-GGUF", mixed.repo)
        assertEquals(35_000_000_000L, mixed.params)
        assertTrue(mixed.gated)
        // An address outside Hugging Face is not followed.
        assertNull(page.next)
    }

    @Test fun `the files become sizes`() {
        val offer = Hugging.offerOf(
            listOf(
                Piece("Qwen3-VL-4B-Instruct-UD-Q4_K_XL.gguf", 2546), Piece("Qwen3-VL-4B-Instruct-Q4_K_M.gguf", 2497), Piece("README.md", 9),
                Piece("imatrix_unsloth.gguf_file", 38), Piece("mmproj-F16.gguf", 836), Piece("mmproj-BF16.gguf", 839),
                Piece("BF16/Qwen-BF16-00002-of-00002.gguf", 4000), Piece("BF16/Qwen-BF16-00001-of-00002.gguf", 4100), Piece("Q6_K/Qwen-Q6_K-00001-of-00003.gguf", 1000),
                Piece("Qwen.i1-IQ3_XXS.gguf", 1674),
            ),
        )
        assertEquals(listOf("Q6_K", "IQ3_XXS", "Q4_K_M", "UD-Q4_K_XL", "BF16"), offer.sizes.map { it.label })
        assertEquals(listOf("BF16/Qwen-BF16-00001-of-00002.gguf", "BF16/Qwen-BF16-00002-of-00002.gguf"), offer.sizes.last().pieces.map { it.path })
        assertEquals(8100, offer.sizes.last().bytes)
        assertFalse(offer.sizes.first().whole)
        assertEquals(listOf("F16", "BF16"), offer.eyes.map { it.label })
    }

    @Test fun `two models in one place keep their names`() {
        val offer = Hugging.offerOf(listOf(Piece("base-Q8_0.gguf", 5), Piece("chat-Q8_0.gguf", 6), Piece("odd.gguf", 7)))
        assertEquals(listOf("base-Q8_0", "chat-Q8_0", "odd"), offer.sizes.map { it.label })
    }

    @Test fun `a pasted link or name is meant as that model`() {
        assertEquals("unsloth/Qwen3.5-4B-GGUF", Hugging.meant("https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/tree/main"))
        assertEquals("a/b", Hugging.meant(" hf.co/a/b "))
        assertEquals("a/b.c", Hugging.meant("a/b.c"))
        assertNull(Hugging.meant("gemma 3"))
        assertNull(Hugging.meant("https://huggingface.co/models/x"))
        assertNull(Hugging.meant("https://evil.example/a/b"))
    }

    @Test fun `numbers in names`() {
        assertEquals(35_000_000_000L, Hugging.named("AtomicChat/Qwen4-35B-A3B-Uncensored-GGUF"))
        assertEquals(270_000_000L, Hugging.named("gemma-3-270m-it"))
        assertEquals(1_700_000_000L, Hugging.named("Qwen3-1.7B"))
        assertNull(Hugging.named("mistral-nemo"))
    }

    @Test fun `a number that can't be the model's own is not believed`() {
        // The first of several pieces, which only holds the words.
        assertNull(Hugging.params(0, null, true))
        assertEquals(35_000_000_000L, Hugging.params(0, 35_000_000_000, true))
        // The small helper of a large model was read first.
        assertEquals(27_000_000_000L, Hugging.params(1_863_907_840, 27_000_000_000, true))
        assertEquals(4_205_751_296L, Hugging.params(4_205_751_296, 4_000_000_000, true))
        assertEquals(999_885_952L, Hugging.params(999_885_952, null, false))
    }

    @Test fun `what is too large never gets into the list`() = runBlocking {
        server.enqueue(MockResponse(200, body = list))
        assertTrue(hugging.list(Order.MOST, largest = 1_000_000_000).models.isEmpty())
    }

    @Test fun `answers that say no`() {
        fun asked(code: Int) { server.enqueue(MockResponse(code)); runBlocking { hugging.offer("a/b") } }
        assertThrows(Gated::class.java) { asked(401) }
        assertThrows(NoSuchModel::class.java) { asked(404) }
        server.enqueue(MockResponse(404))
        assertNull(runBlocking { hugging.one("a/b") })
    }

    @Test fun `the token goes to Hugging Face only`() {
        word = "hf_test"
        assertEquals("Bearer hf_test", hugging.request(hugging.address("a/b", "x y.gguf")).build().header("Authorization"))
        assertTrue(hugging.address("a/b", "x y.gguf").endsWith("/a/b/resolve/main/x%20y.gguf"))
        assertNull(hugging.request("https://elsewhere.example/file").build().header("Authorization"))
    }
}
