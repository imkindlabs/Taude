// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.phone.Fit
import app.taude.phone.Fits
import app.taude.phone.Gguf
import app.taude.phone.NotAModel
import app.taude.phone.Piece
import app.taude.phone.Size
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Builds the head of a model file. */
internal class GgufHead {
    private val out = ByteArrayOutputStream()
    private var pairs = 0L
    private val tensors = ArrayList<Pair<String, List<Long>>>()

    fun int(value: Int) = apply { repeat(4) { out.write(value shr 8 * it) } }
    fun long(value: Long) = apply { repeat(8) { out.write((value shr 8 * it).toInt()) } }
    fun text(value: String) = value.toByteArray().let { long(it.size.toLong()); out.write(it); this }
    fun fact(key: String, value: String) = apply { pairs++; text(key); int(8); text(value) }
    fun fact(key: String, value: Int) = apply { pairs++; text(key); int(4); int(value) }
    fun fact(key: String, value: Boolean) = apply { pairs++; text(key); int(7); out.write(if (value) 1 else 0) }
    fun ints(key: String, values: List<Int>) = apply { pairs++; text(key); int(9); int(4); long(values.size.toLong()); values.forEach { int(it) } }
    fun texts(key: String, values: List<String>) = apply { pairs++; text(key); int(9); int(8); long(values.size.toLong()); values.forEach { text(it) } }
    fun tensor(name: String, vararg sides: Long) = apply { tensors += name to sides.toList() }

    fun bytes(version: Int = 3): ByteArray {
        val facts = out.toByteArray()
        out.reset()
        out.write("GGUF".toByteArray())
        int(version).long(tensors.size.toLong()).long(pairs)
        out.write(facts)
        tensors.forEach { (name, sides) -> text(name); int(sides.size); sides.forEach { long(it) }; int(12); long(0) }
        return out.toByteArray()
    }

    companion object {
        fun model() = GgufHead().fact("general.architecture", "llama").fact("general.name", "Tiny").fact("llama.context_length", 4096).bytes()
        fun eyes() = GgufHead().fact("general.architecture", "clip").fact("clip.has_vision_encoder", true).bytes()
    }
}

class GgufTest {
    private fun llama() = GgufHead().fact("general.architecture", "llama").fact("general.name", "Tiny")
        .fact("llama.context_length", 131072).fact("llama.block_count", 16).fact("llama.embedding_length", 2048)
        .fact("llama.attention.head_count", 32).fact("llama.attention.head_count_kv", 8)
        .texts("tokenizer.ggml.tokens", List(5000) { "token$it" })
        .fact("tokenizer.chat_template", "{% if enable_thinking %}<think>{% endif %}")
        .tensor("token_embd.weight", 2048, 1000).tensor("blk.0.attn_q.weight", 2048, 2048)

    @Test fun `the head says what the model is and what a chat takes`() {
        val head = Gguf.read(llama().bytes().inputStream())
        assertEquals("llama", head.arch)
        assertEquals("Tiny", head.name)
        assertEquals(131072L, head.context)
        assertEquals(2048L * 1000 + 2048 * 2048, head.params)
        // 16 layers, 8 heads kept, 64 wide, for key and value, two bytes each.
        assertEquals(16L * 8 * 64 * 2 * 2, head.perToken)
        assertTrue(head.thinks && head.chats)
        assertFalse(head.levels || head.eyes)
        assertEquals("model", head.type)
    }

    @Test fun `layers that differ are added up`() {
        val head = GgufHead().fact("general.architecture", "mix").fact("mix.block_count", 3).fact("mix.embedding_length", 64)
            .fact("mix.attention.head_count", 4).ints("mix.attention.head_count_kv", listOf(4, 0, 2))
        assertEquals(6L * 32 * 2, Gguf.read(head.bytes().inputStream()).perToken)
    }

    @Test fun `the part that looks is not a model`() {
        val head = Gguf.read(GgufHead().fact("general.architecture", "clip").fact("clip.has_vision_encoder", true).bytes().inputStream())
        assertEquals("mmproj", head.type)
        assertTrue(head.eyes)
    }

    @Test fun `other files and broken ones are refused in words`() {
        assertThrows(NotAModel::class.java) { Gguf.read("PK this is a zip".byteInputStream()) }
        val whole = llama().bytes()
        assertThrows(NotAModel::class.java) { Gguf.read(whole.copyOf(whole.size / 2).inputStream()) }
        assertThrows(NotAModel::class.java) { Gguf.read(llama().bytes(version = 9).inputStream()) }
        // A length that claims more than any file has must not be believed.
        val mad = whole.copyOf().also { bytes -> repeat(8) { bytes[24 + it] = 0x7f } }
        assertThrows(NotAModel::class.java) { Gguf.read(mad.inputStream()) }
    }

    @Test fun `real files on this computer`() {
        val names = System.getenv("TAUDE_GGUF") ?: return
        names.split(';').forEach { println("${File(it).name}: ${Gguf.read(File(it))}") }
    }

    // --- What fits -----------------------------------------------------------------------------------

    private val gb = 1_000_000_000L
    private val eight = Fits((7.4 * gb).toLong())
    private fun size(label: String, gigabytes: Double, whole: Boolean = true) = Size(label, listOf(Piece("$label.gguf", (gigabytes * gb).toLong())), whole)

    @Test fun `a phone with eight gigabytes`() {
        assertEquals(Fit.WELL, eight.of((2.5 * gb).toLong(), 4 * gb))
        assertEquals(Fit.TIGHT, eight.of((3.9 * gb).toLong(), 6 * gb))
        assertEquals(Fit.TOO_BIG, eight.of(20 * gb, 35 * gb))
        assertTrue(eight.largest in 3 * gb..6 * gb)
        // Whatever is offered as the largest does run well in the usual size.
        assertEquals(Fit.WELL, eight.of((eight.largest * 0.62).toLong(), eight.largest))
    }

    @Test fun `the size to take`() {
        val four = listOf(size("IQ1_S", 1.0), size("Q2_K", 1.7), size("Q4_K_M", 2.5), size("Q8_0", 4.3), size("BF16", 8.0))
        assertEquals("Q4_K_M", eight.best(four, 4 * gb)?.label)
        // A very small one keeps its wits only in eight bits.
        assertEquals("Q8_0", eight.best(listOf(size("Q4_K_M", 0.4), size("Q8_0", 0.65), size("F16", 1.2)), 600_000_000)?.label)
        // Nothing runs well: the smallest that still runs, and nothing at all when none does.
        assertEquals("Q2_K", eight.best(listOf(size("Q2_K", 3.8), size("Q4_K_M", 4.9)), 8 * gb)?.label)
        assertNull(eight.best(listOf(size("Q2_K", 13.0)), 35 * gb))
        // Half a download is no choice.
        assertEquals("Q5_K_M", eight.best(listOf(size("Q4_K_M", 2.5, whole = false), size("Q5_K_M", 2.8)), 4 * gb)?.label)
    }

    @Test fun `the chat is as long as is comfortable`() {
        assertEquals(8192, eight.context(2_500_000_000, 4 * gb, 147_456 / 2, 40960).coerceAtMost(8192))
        assertEquals(4096, eight.context((3.9 * gb).toLong(), 6 * gb, 150_000, 131072))
        assertEquals(2048, eight.context(gb / 10, gb / 8, 8_000, 2048))
        assertEquals(512, eight.context(gb / 10, gb / 8, 8_000, 512))
    }
}
