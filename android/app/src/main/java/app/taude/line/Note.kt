// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.line

import java.nio.ByteBuffer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable

/**
 * What a computer leaves on public servers while it can be reached from anywhere: where it is today, sealed for this
 * phone. A computer that restarted has another address, and this is how a phone far away hears about it. The same as
 * `studio/backend/core/linked_devices/note.py`, which also says what the servers are.
 */
object Note {
    val SERVERS = listOf("https://pkarr.pubky.app", "https://pkarr.pubky.org")

    private const val HEAD = 64 + 8
    private const val NONCE = 12
    private val SALT = "bleep device note 1".toByteArray()

    /** The number of the note, higher for a newer one, and the addresses in it. Null when it is not for this [key]. */
    fun read(key: ByteArray, note: ByteArray): Pair<Long, List<String>>? = runCatching {
        val sealed = Base64.getUrlDecoder().decode(text(note.copyOfRange(HEAD, note.size)))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(Box.derive(key, SALT, "words".toByteArray()), "AES"), GCMParameterSpec(128, sealed, 0, NONCE))
        val told = Line.json.decodeFromString<Words>(cipher.doFinal(sealed, NONCE, sealed.size - NONCE).decodeToString())
        ByteBuffer.wrap(note).getLong(64) to told.a.filter(LinkCode::isAddress)
    }.getOrNull()

    /** The text of the one record in the packet. */
    private fun text(packet: ByteArray): ByteArray {
        fun size(at: Int) = packet[at].toInt() and 255
        var at = 12
        while (size(at) > 0) at += size(at) + 1
        val end = at + 11 + (size(at + 9) shl 8 or size(at + 10))
        at += 11
        var text = ByteArray(0)
        while (at < end) {
            text += packet.copyOfRange(at + 1, at + 1 + size(at))
            at += size(at) + 1
        }
        return text
    }

    @Serializable
    private class Words(val a: List<String>)
}
