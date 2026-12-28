// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.phone

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.serialization.Serializable

/** What the head of a model file says about the model. */
@Serializable
data class Gguf(
    /** The design of the model, which the engine has to know. */
    val arch: String = "",
    val name: String = "",
    /** "model", or something that only works together with one: "mmproj", "adapter", "imatrix". */
    val type: String = "model",
    val params: Long = 0,
    /** The longest chat it was made for, in tokens. */
    val context: Long? = null,
    /** Bytes one token of the chat takes in memory while the model runs. */
    val perToken: Long? = null,
    val thinks: Boolean = false,
    /** It takes a level of thinking, not only on and off. */
    val levels: Boolean = false,
    val chats: Boolean = false,
    /** For the part that looks: which design it is of. */
    val eyes: Boolean = false,
) {
    companion object {
        fun read(file: File): Gguf = file.inputStream().use { read(it) }

        fun read(from: InputStream): Gguf = Reader(if (from is BufferedInputStream) from else from.buffered(1 shl 16)).read()
    }
}

/** The file is something else, or was cut off. */
class NotAModel(why: String) : IOException(why)

/** Reads the head and nothing of the model itself, so even a file of many gigabytes takes a moment. */
private class Reader(private val from: InputStream) {
    private val facts = HashMap<String, Any>()

    fun read(): Gguf = try {
        whole()
    } catch (_: EOFException) {
        throw NotAModel("This file is cut off.")
    }

    private fun whole(): Gguf {
        if (bytes(4).decodeToString() != "GGUF") throw NotAModel("This is not a GGUF model file.")
        val version = int()
        if (version !in 2..3) throw NotAModel("This GGUF file is of a kind this app doesn't know (version $version).")
        val tensors = long()
        val pairs = long()
        if (tensors !in 0..MOST || pairs !in 0..MOST) throw NotAModel("This file is damaged.")
        repeat(pairs.toInt()) {
            val key = text(KEY)
            val value = value(int(), keep = key.keeps())
            if (value != null) facts[key] = value
        }
        var params = 0L
        repeat(tensors.toInt()) {
            text(KEY)
            val sides = int()
            if (sides !in 0..8) throw NotAModel("This file is damaged.")
            var size = 1L
            repeat(sides) { size *= long() }
            params += size
            skip(12)
        }
        val arch = fact("general.architecture").orEmpty()
        val template = fact("tokenizer.chat_template").orEmpty()
        return Gguf(
            arch = arch,
            name = fact("general.name").orEmpty(),
            type = fact("general.type") ?: if (arch == "clip") "mmproj" else "model",
            params = params,
            context = number("$arch.context_length"),
            perToken = perToken(arch),
            thinks = THINKS.any { it in template },
            levels = "reasoning_effort" in template,
            chats = template.isNotEmpty(),
            eyes = arch == "clip" && facts["clip.has_vision_encoder"] != false,
        )
    }

    /** Two numbers of two bytes for every layer, head and place in a head. */
    private fun perToken(arch: String): Long? {
        val layers = number("$arch.block_count") ?: return null
        val heads = number("$arch.attention.head_count") ?: return null
        val width = number("$arch.embedding_length") ?: return null
        if (heads <= 0) return null
        val kept = number("$arch.attention.head_count_kv") ?: heads
        // A sum over the layers when they differ.
        val all = (facts["$arch.attention.head_count_kv"] as? Many)?.sum ?: (kept * layers)
        val key = number("$arch.attention.key_length") ?: (width / heads)
        val value = number("$arch.attention.value_length") ?: (width / heads)
        return all * (key + value) * 2
    }

    private fun fact(key: String) = facts[key] as? String
    private fun number(key: String): Long? = when (val it = facts[key]) {
        is Long -> it
        is Many -> it.most
        else -> null
    }

    private class Many(val sum: Long, val most: Long)

    private fun String.keeps() = startsWith("general.") || startsWith("clip.has_") || this == "tokenizer.chat_template" ||
        endsWith(".context_length") || endsWith(".block_count") || endsWith(".embedding_length") || ".attention." in this

    private fun value(kind: Int, keep: Boolean): Any? = when (kind) {
        0, 1 -> bytes(1)[0].toLong()
        7 -> bytes(1)[0].toInt() != 0
        2, 3 -> (bytes(2).let { (it[0].toInt() and 0xff) or (it[1].toInt() and 0xff shl 8) }).toLong()
        4, 5 -> int().toLong()
        6 -> { skip(4); null }
        8 -> if (keep) text(TEXT) else { skip(length(TEXT)); null }
        9 -> many(keep)
        10, 11 -> long()
        12 -> { skip(8); null }
        else -> throw NotAModel("This file is damaged.")
    }

    private fun many(keep: Boolean): Any? {
        val kind = int()
        val count = long()
        if (count !in 0..MOST_VALUES) throw NotAModel("This file is damaged.")
        val wide = when (kind) { 0, 1, 7 -> 1L; 2, 3 -> 2L; 4, 5, 6 -> 4L; 10, 11, 12 -> 8L; else -> 0L }
        if (keep && kind in setOf(4, 5, 10, 11) && count <= 4096) {
            var sum = 0L
            var most = 0L
            repeat(count.toInt()) { val one = value(kind, true) as Long; sum += one; most = maxOf(most, one) }
            return Many(sum, most)
        }
        if (wide > 0) skip(count * wide)
        else if (kind == 8) repeat(count.toInt()) { skip(length(TEXT)) }
        else throw NotAModel("This file is damaged.")
        return null
    }

    private fun length(most: Long): Long = long().also { if (it !in 0..most) throw NotAModel("This file is damaged.") }
    private fun text(most: Long): String = bytes(length(most).toInt()).decodeToString()

    private fun int(): Int = bytes(4).let { b -> (0..3).fold(0) { all, i -> all or (b[i].toInt() and 0xff shl 8 * i) } }
    private fun long(): Long = bytes(8).let { b -> (0..7).fold(0L) { all, i -> all or (b[i].toLong() and 0xff shl 8 * i) } }

    private fun bytes(count: Int): ByteArray {
        val into = ByteArray(count)
        var at = 0
        while (at < count) {
            val got = from.read(into, at, count - at)
            if (got < 0) throw EOFException()
            at += got
        }
        return into
    }

    private fun skip(count: Long) {
        var left = count
        while (left > 0) {
            val gone = from.skip(left)
            if (gone > 0) left -= gone else if (from.read() < 0) throw EOFException() else left--
        }
    }

    private companion object {
        const val MOST = 1_000_000L
        const val MOST_VALUES = 20_000_000L
        const val KEY = 65_535L
        const val TEXT = 8L * 1024 * 1024
        val THINKS = listOf("enable_thinking", "<think>", "reasoning_effort", "<|channel|>", "thinking")
    }
}
