// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.cloud

import androidx.compose.runtime.Immutable
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.Serializable

/** A machine somewhere on the internet and who signs in there. */
@Immutable
@Serializable
data class Spot(
    val host: String,
    val port: Int = 22,
    val user: String = "root",
    /** The key the machine showed the first time: "ssh-ed25519 AAAA…". Another one later is another machine. */
    val mark: String = "",
) {
    val shown get() = "$user@$host" + if (port == 22) "" else ":$port"

    companion object {
        /**
         * What the company's page or mail says, however it is pasted: `203.0.113.9`, `ubuntu@box.example.com:2222`,
         * `ssh -p 2222 root@203.0.113.9`. Null when it can't be an address.
         */
        fun read(text: String, user: String = "root"): Spot? {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
            if (words.firstOrNull() == "ssh") words.removeAt(0)
            var port: Int? = null
            var who: String? = null
            var place: String? = null
            var at = 0
            while (at < words.size) {
                val word = words[at++]
                when {
                    word == "-p" -> port = words.getOrNull(at++)?.toIntOrNull() ?: return null
                    word == "-l" -> who = words.getOrNull(at++) ?: return null
                    // A key file and other wishes of a command that was written for a computer.
                    word == "-i" || word == "-o" -> at++
                    word.startsWith("-") -> Unit
                    place == null -> place = word
                    else -> return null
                }
            }
            var host = place?.removePrefix("ssh://")?.trimEnd('/') ?: return null
            if ('@' in host) {
                who = host.substringBeforeLast('@').substringBefore(':')
                host = host.substringAfterLast('@')
            }
            if (host.startsWith("[")) {
                val end = host.indexOf(']')
                if (end < 0) return null
                if (host.startsWith("]:", end)) port = host.substring(end + 2).toIntOrNull() ?: return null
                host = host.substring(1, end)
            } else if (host.count { it == ':' } == 1) {
                port = host.substringAfter(':').toIntOrNull() ?: return null
                host = host.substringBefore(':')
            }
            val named = Regex("[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?")
            val six = Regex("[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*(%[A-Za-z0-9]+)?")
            if (!host.matches(named) && !host.matches(six)) return null
            val name = who ?: user
            if (!name.matches(Regex("[A-Za-z_][A-Za-z0-9._-]*\\$?"))) return null
            return Spot(host, (port ?: 22).takeIf { it in 1..65535 } ?: return null, name)
        }

        /** The mark in the short form that SSH programs and the companies' pages show. */
        fun print(mark: String): String {
            val raw = runCatching { Base64.getDecoder().decode(mark.substringAfter(' ')) }.getOrNull() ?: return ""
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(raw))
        }
    }
}

/** [text] as one word for a Unix shell. */
fun quoted(text: String) = "'" + text.replace("'", "'\\''") + "'"
