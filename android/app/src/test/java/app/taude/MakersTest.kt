// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors

package app.taude

import app.taude.data.Model
import app.taude.ui.Maker
import app.taude.ui.makerOf
import org.junit.Assert.assertEquals
import org.junit.Test

class MakersTest {
    @Test
    fun theOneWhoMadeItComesFirst() {
        assertEquals(Maker.NVIDIA, makerOf("nvidia/Llama-3.3-Nemotron-70B-Instruct"))
        assertEquals(Maker.DEEPSEEK, makerOf("DeepSeek-R1-Distill-Qwen-32B-GGUF"))
        assertEquals(Maker.META, makerOf("Meta-Llama-3.1-8B"))
        assertEquals(Maker.META, makerOf("CodeLlama-7b"))
        assertEquals(Maker.QWEN, makerOf("C:\\LLM\\models\\Qwen4-35B-A3B-Q4_K_M.gguf"))
        assertEquals(Maker.GOOGLE, makerOf("unsloth/medgemma-4b-it"))
    }

    @Test
    fun someonesOwnVersionKeepsItsMaker() {
        assertEquals(Maker.QWEN, makerOf("someone/Huihui-Qwen3.5-9B-abliterated"))
        assertEquals(Maker.OPENAI, makerOf("gpt-5.2"))
        assertEquals(Maker.OPENAI, makerOf("o3-mini"))
    }

    @Test
    fun aWordInsideAnotherWordIsNotAMaker() {
        assertEquals(null, makerOf("Dolphin-X1-8B"))
        assertEquals(null, makerOf("qwenllama/Tiny-Story"))
        assertEquals(null, makerOf("Commander-7B"))
    }

    @Test
    fun aConnectionStandsInForAnUnknownModel() {
        assertEquals(Maker.OPENROUTER, makerOf(Model(id = "external::1::x", name = "Tiny Story", kind = "openrouter")))
        assertEquals(Maker.CLAUDE, makerOf(Model(id = "external::1::x", name = "claude-opus-5", kind = "openrouter")))
    }
}
