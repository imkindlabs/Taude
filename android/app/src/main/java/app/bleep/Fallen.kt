// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Store
import app.bleep.data.get
import app.bleep.data.put
import kotlinx.serialization.Serializable

/**
 * Remembers when the app closed by itself. What happened stays on the phone until its owner shares it. An app that
 * falls again and again right after it is opened would shut its owner out, so the next start asks what to leave out.
 */
class Fallen(private val store: Store, private val began: Long = System.currentTimeMillis()) {
    @Serializable
    data class Fall(val at: Long, val after: Long, val version: String, val phone: String, val why: String)

    private val before = store.get<List<Fall>>(FILE).orEmpty()

    /** The last fall, if nobody has been told about it yet. */
    val last: Fall? = before.lastOrNull()

    /** It fell twice in a row before it could be used. */
    val again: Boolean = before.takeLast(2).let { two -> two.size == 2 && two.all { it.after < SOON_MS && began - it.at < LATELY_MS } }

    fun note(why: Throwable, version: String, phone: String) {
        val now = System.currentTimeMillis()
        // Only where in the app it happened. A message could repeat something out of a chat.
        val words = generateSequence(why) { it.cause.takeIf { cause -> cause !== it } }.take(4).joinToString("\ncaused by ") { one ->
            one.javaClass.name + one.stackTrace.take(14).joinToString("") { "\n  $it" }
        }
        runCatching { store.put(FILE, (before.takeLast(1) + Fall(now, now - began, version, phone, words))) }
    }

    /** Somebody knows, or the app has run long enough to be trusted again. */
    fun forget() = store.delete(FILE)

    companion object {
        private const val FILE = "fallen"
        const val SOON_MS = 20_000L
        const val LATELY_MS = 10 * 60_000L

        fun report(fall: Fall) = "Bleep ${fall.version} on ${fall.phone}\nclosed by itself ${fall.after / 1000} s after it was opened\n\n${fall.why}"
    }
}
