// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.line

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** How a connection of the phone's browser gets to a website on the computer. */
interface Way {
    /** Says [first] to the website on [port] and hands on what it answers, until it hangs up. */
    suspend fun visit(port: Int, id: String, first: ByteArray, onOpen: () -> Unit, onData: suspend (ByteArray) -> Unit)

    /** Everything the browser says after that. */
    suspend fun say(id: String, more: ByteArray)
}

/**
 * The websites of the computer, on the same addresses here: http://localhost:3000 in the phone's page is
 * http://localhost:3000 over there, so links, cookies and live reload work as their maker expects.
 *
 * Any app on the phone could knock on such an address. So the page carries [word], which is new each time
 * and only this app knows, and a connection that does not begin with it is turned away.
 */
class Doorway(private val way: Way, val word: String = Box.randomBytes(16).hex()) {
    // Mostly waiting: a page has a dozen connections, and each one waits on two sides.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(160))
    private val doors = ConcurrentHashMap<Int, ServerSocket>()

    /** Opens the address of [port] on this phone and says which one it got: Android keeps the lowest for itself. */
    @Synchronized
    fun open(port: Int): Int {
        doors[port]?.let { return it.localPort }
        val home = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))
        val door = ServerSocket()
        try {
            door.reuseAddress = true
            door.bind(InetSocketAddress(home, port), 50)
        } catch (_: IOException) {
            door.bind(InetSocketAddress(home, 0), 50)
        }
        doors[port] = door
        scope.launch {
            while (true) {
                val visitor = try { runInterruptible { door.accept() } } catch (_: IOException) { break }
                scope.launch { visitor.use { runCatching { show(it, port) } } }
            }
        }
        return door.localPort
    }

    fun close() {
        doors.values.forEach { runCatching { it.close() } }
        doors.clear()
        visitors.forEach { runCatching { it.close() } }
        scope.cancel()
    }

    private val visitors = ConcurrentHashMap.newKeySet<Socket>()

    private suspend fun show(visitor: Socket, port: Int) {
        visitors += visitor
        try {
            visitor.tcpNoDelay = true
            val first = beginning(visitor) ?: return
            if (word !in String(first, Charsets.ISO_8859_1)) return refuse(visitor)
            val id = Box.randomBytes(16).hex()
            val open = CompletableDeferred<Unit>()
            coroutineScope {
                val up: Job = launch {
                    open.await()
                    val buffer = ByteArray(CHUNK)
                    val from = visitor.getInputStream()
                    while (true) {
                        val size = try { from.read(buffer) } catch (_: IOException) { -1 }
                        if (size < 0) break
                        way.say(id, buffer.copyOf(size))
                    }
                    throw Over()
                }
                val out = visitor.getOutputStream()
                way.visit(port, id, first, { open.complete(Unit) }) { out.write(it) }
                // The website hung up, so the browser hears that too. Closing also wakes the reading above.
                visitor.close()
                up.cancel()
            }
        } finally {
            visitors -= visitor
        }
    }

    /** What the browser says until its first request is whole. Null when it hangs up before. */
    private fun beginning(visitor: Socket): ByteArray? {
        val from = visitor.getInputStream()
        var held = ByteArray(0)
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val size = from.read(buffer)
            if (size < 0) return null
            held += buffer.copyOf(size)
            if (END in String(held, Charsets.ISO_8859_1)) return held
            if (held.size > CHUNK) return null
        }
    }

    private fun refuse(visitor: Socket) = visitor.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())

    /** The browser hung up. */
    private class Over : IOException("over")

    private companion object {
        const val CHUNK = 64 * 1024
        const val END = "\r\n\r\n"
        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    }
}

/** Takes the pieces of a visit apart again: four bytes of length, then as many bytes. */
class Pieces {
    private var held = ByteArray(0)

    /** The pieces that are whole now. Empty ones only say that the visit goes on. */
    fun feed(data: ByteArray): List<ByteArray> {
        held = if (held.isEmpty()) data else held + data
        val out = ArrayList<ByteArray>(2)
        var at = 0
        while (held.size - at >= 4) {
            val size = (0..3).fold(0) { all, i -> (all shl 8) or (held[at + i].toInt() and 0xff) }
            if (size !in 0..LARGEST) throw IOException("not a piece")
            if (held.size - at - 4 < size) break
            out += held.copyOfRange(at + 4, at + 4 + size)
            at += 4 + size
        }
        if (at > 0) held = held.copyOfRange(at, held.size)
        return out
    }

    private companion object { const val LARGEST = 1 shl 20 }
}
