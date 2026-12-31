// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.line

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The bytes are not a sealed message for this key, or were changed or cut off on the way. */
class BoxException(message: String) : java.io.IOException(message)

/**
 * The sealed line to a computer, the same as `studio/backend/core/linked_devices/box.py`:
 *
 *     ask    = "BLP1" | device id (8) | salt (16) | frames
 *     answer = salt (16) | frames
 *     frame  = length (4, big endian) | AES-256-GCM(kind (1) | data)
 */
object Box {
    const val ID_BYTES = 8
    const val SALT_BYTES = 16
    const val KEY_BYTES = 32
    const val FRAME_BYTES = 64 * 1024

    const val HEAD = 0
    const val DATA = 1
    const val END = 2
    const val PACKED = 3

    private val MAGIC = "BLP1".toByteArray()
    // The app's first name. Another one here, or in the other salts, would cut off every device linked so far.
    private val ASK = "bleep device line 1: ask".toByteArray()
    private val ANSWER = "bleep device line 1: answer".toByteArray()
    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun askKey(key: ByteArray, askSalt: ByteArray) = derive(key, askSalt, ASK)

    fun answerKey(key: ByteArray, askSalt: ByteArray, answerSalt: ByteArray) =
        derive(key, askSalt + answerSalt, ANSWER)

    fun askHeader(deviceId: ByteArray, salt: ByteArray): ByteArray = MAGIC + deviceId + salt

    /** HKDF-SHA256. */
    fun derive(key: ByteArray, salt: ByteArray, purpose: ByteArray, length: Int = KEY_BYTES): ByteArray {
        val extracted = hmac(salt, key)
        var block = ByteArray(0)
        var out = ByteArray(0)
        var count = 1
        while (out.size < length) {
            block = hmac(extracted, block + purpose + byteArrayOf(count++.toByte()))
            out += block
        }
        return out.copyOf(length)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    /** Each side of each request counts its own frames, so no nonce is used twice under one key. */
    private fun nonce(count: Long) = GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(count).array())

    class Sealer(key: ByteArray) {
        private val key = SecretKeySpec(key, "AES")
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private var count = 0L

        fun frame(kind: Int, data: ByteArray = ByteArray(0), offset: Int = 0, size: Int = data.size - offset): ByteArray {
            cipher.init(Cipher.ENCRYPT_MODE, key, nonce(count++))
            val out = ByteBuffer.allocate(4 + cipher.getOutputSize(size + 1))
            out.position(4)
            cipher.update(ByteBuffer.wrap(byteArrayOf(kind.toByte())), out)
            cipher.doFinal(ByteBuffer.wrap(data, offset, size), out)
            out.putInt(0, out.position() - 4)
            return out.array().copyOf(out.position())
        }

        /** [data] as frames, shrunk where that helps; hands each one to [send]. */
        inline fun data(data: ByteArray, send: (ByteArray) -> Unit) {
            for (start in data.indices step FRAME_BYTES) {
                val size = minOf(FRAME_BYTES, data.size - start)
                val packed = pack(data, start, size)
                send(if (packed != null) frame(PACKED, packed) else frame(DATA, data, start, size))
            }
        }

        @PublishedApi
        internal fun pack(data: ByteArray, start: Int, size: Int): ByteArray? {
            if (size < 512) return null
            val deflater = Deflater(6, true)
            try {
                deflater.setInput(data, start, size)
                deflater.finish()
                val out = ByteArray(size)
                val written = deflater.deflate(out)
                return if (deflater.finished() && written < size) out.copyOf(written) else null
            } finally {
                deflater.end()
            }
        }
    }

    /** Feed it bytes as they arrive; it hands back whole frames in order and nothing after END. */
    class Opener(key: ByteArray) {
        private val key = SecretKeySpec(key, "AES")
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private var count = 0L
        private var held = ByteArray(0)
        private var used = 0

        var ended = false
            private set

        fun feed(data: ByteArray, size: Int = data.size, onFrame: (kind: Int, data: ByteArray) -> Unit) {
            held = held.copyOfRange(used, held.size) + data.copyOf(size)
            used = 0
            while (true) {
                val left = held.size - used
                if (ended) {
                    if (left > 0) throw BoxException("bytes after the end")
                    return
                }
                if (left < 4) return
                val length = ByteBuffer.wrap(held, used, 4).getInt()
                if (length !in 17..(FRAME_BYTES + 17)) throw BoxException("bad frame size")
                if (left < 4 + length) return
                val opened = try {
                    cipher.init(Cipher.DECRYPT_MODE, key, nonce(count++))
                    cipher.doFinal(held, used + 4, length)
                } catch (_: AEADBadTagException) {
                    throw BoxException("not sealed for this key")
                }
                used += 4 + length
                val body = opened.copyOfRange(1, opened.size)
                when (opened[0].toInt()) {
                    HEAD -> onFrame(HEAD, body)
                    DATA -> onFrame(DATA, body)
                    PACKED -> onFrame(DATA, unpack(body))
                    END -> {
                        ended = true
                        onFrame(END, body)
                    }
                    else -> throw BoxException("unknown frame")
                }
            }
        }

        private fun unpack(data: ByteArray): ByteArray {
            val inflater = Inflater(true)
            try {
                inflater.setInput(data)
                val out = ByteArray(FRAME_BYTES)
                var size = 0
                while (!inflater.finished() && size < out.size) {
                    val more = inflater.inflate(out, size, out.size - size)
                    if (more == 0 && inflater.needsInput()) break
                    size += more
                }
                // A frame of exactly the full size still has its end mark to read.
                if (!inflater.finished()) inflater.inflate(ByteArray(1)).let { if (it > 0) throw BoxException("bad packed frame") }
                if (!inflater.finished()) throw BoxException("bad packed frame")
                return out.copyOf(size)
            } catch (_: DataFormatException) {
                throw BoxException("bad packed frame")
            } finally {
                inflater.end()
            }
        }
    }
}
