// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.cloud

import app.taude.line.Refused
import app.taude.line.Road
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The way to Taude on a cloud machine: signed in over SSH, to a door on the machine's own loopback. Nothing there
 * listens to the internet for it. After the machine was switched off and on, this starts Taude again.
 */
class Way(
    private val id: String,
    berth: Berth,
    private val signer: Signer,
    private val cloud: Cloud,
    private val onBerth: (Berth) -> Unit = {},
) : Road {
    @Volatile
    var berth = berth
        private set
    private val door = Mutex()
    private var shell: Shell? = null

    /** Where on this phone the door is. */
    private var place = ""

    @Volatile
    private var left = false

    override suspend fun open(opens: suspend (String) -> Boolean): String? = door.withLock {
        if (left) return null
        if (shell?.alive == true && place.isNotEmpty() && opens(place)) return place
        val fresh = signIn()
        if (berth.port > 0) {
            place = at(fresh.lead(berth.port))
            if (opens(place)) return place
        }
        // Not running, or on another port since.
        val told = try {
            cloud.door(fresh, berth.home, berth.python, "open", "--id", id)
        } catch (no: Snag) {
            throw Refused(503, "not_started", "Taude on ${berth.spot.host} did not start.\n${no.said.takeLast(300)}".trim())
        }
        // Whether this phone is still known there is said on the line itself.
        val port = told["port"]?.jsonPrimitive?.intOrNull ?: return null
        if (port != berth.port) keep(berth.copy(port = port))
        place = at(fresh.lead(port))
        place.takeIf { opens(it) }
    }

    /** A signed-in connection for something else than the chats. */
    suspend fun shell(): Shell = door.withLock { shell?.takeIf { it.alive } ?: signIn() }

    fun keep(next: Berth) {
        berth = next
        onBerth(next)
    }

    private suspend fun signIn(): Shell {
        shell?.close()
        shell = null
        place = ""
        return try {
            Shell.open(berth.spot, signer).also { shell = it }
        } catch (no: Denied) {
            throw Refused(401, "key_gone", "${berth.spot.host} no longer accepts this phone. Add the machine again.")
        } catch (other: Changed) {
            throw Refused(
                409, "other_machine",
                "${berth.spot.host} has a different key than before. If you reinstalled the machine, remove it here and add it again. Otherwise, the connection may be intercepted.",
            )
        } catch (gone: Cut) {
            throw app.taude.line.NotReached(gone)
        }
    }

    /**
     * The last thing done over there. From here on nothing of this app comes back: the chats would notice that Taude
     * was stopped, start it again and cut this off.
     */
    suspend fun leave(last: suspend (Shell) -> Unit) {
        left = true
        door.withLock {
            try {
                last(shell?.takeIf { it.alive } ?: signIn())
            } finally {
                shell?.close()
                shell = null
            }
        }
    }

    private fun at(port: Int) = "http://127.0.0.1:$port"
}
