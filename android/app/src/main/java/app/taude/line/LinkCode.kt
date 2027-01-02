// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.line

import java.net.URI
import java.net.URLDecoder
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** What the code on the computer's screen says: the secret, where the computer is and its name. */
data class LinkCode(val code: String, val addresses: List<String> = emptyList(), val computer: String = "", val direct: String = "") {
    val whole get() = code.length == CODE_LENGTH

    companion object {
        const val CODE_LENGTH = 16
        private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun clean(text: String): String = text.uppercase().filter { it in ALPHABET }.take(CODE_LENGTH)

        /** In fours, as the computer shows it. */
        fun shown(code: String): String = code.chunked(4).joinToString(" ")

        /** Reads what the QR code holds: `taude://link?c=CODE&a=addr,addr&n=name`. */
        fun read(text: String): LinkCode? {
            // The second is what a computer shows that is not updated since the app got its name.
            val start = listOf("taude://link?", "bleep://link?").firstOrNull(text::startsWith) ?: return null
            val fields = text.removePrefix(start).split("&").associate {
                it.substringBefore("=") to runCatching { URLDecoder.decode(it.substringAfter("=", ""), "UTF-8") }.getOrDefault("")
            }
            val code = LinkCode(
                clean(fields["c"].orEmpty()),
                fields["a"].orEmpty().split(",").filter(::isAddress),
                fields["n"].orEmpty().take(60),
                fields["a"].orEmpty().split(",").firstOrNull { it.startsWith(Direct.SCHEME) }.orEmpty(),
            )
            return code.takeIf { it.whole }
        }

        fun isAddress(text: String): Boolean = runCatching {
            val uri = URI(text)
            uri.scheme in setOf("http", "https") && !uri.host.isNullOrEmpty() && uri.path.isNullOrEmpty() &&
                uri.query == null && uri.userInfo == null
        }.getOrDefault(false)

        /** What a person types for an address, made whole: `192.168.1.5` is enough. */
        fun address(text: String): String? {
            val typed = text.trim().trimEnd('/')
            if (typed.isEmpty()) return null
            val scheme = if ("://" in typed) typed else "http://$typed"
            val port = if (scheme.startsWith("http://") && !scheme.removePrefix("http://").contains(':')) ":${Line.PORTS[0]}" else ""
            return (scheme + port).takeIf(::isAddress)
        }
    }

    /** The one-time line's id and key, stretched as the computer stretches them. Slow on purpose. */
    fun key(): DeviceKey {
        val spec = PBEKeySpec(code.toCharArray(), SALT, 200_000, 256)
        val stretched = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return DeviceKey(
            Box.derive(stretched, SALT, "id".toByteArray(), Box.ID_BYTES),
            Box.derive(stretched, SALT, "key".toByteArray()),
        )
    }
}

private val SALT = "bleep device code 1".toByteArray()

/** Who this phone is to a computer. The key never leaves the phone and is never sent. */
class DeviceKey(val id: ByteArray, val key: ByteArray)
