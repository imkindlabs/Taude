// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.line

import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointId
import computer.iroh.EndpointOptions
import computer.iroh.RelayMode
import computer.iroh.presetMinimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/** Where a computer's direct line comes out on this phone. */
fun interface Doors {
    /** The address here that stands for [computer], once it answered. Null when nobody did. */
    suspend fun door(computer: String): String?
}

/**
 * The direct line from anywhere, made by iroh. The computer is called by its public key, see
 * `core/linked_devices/direct.py`. Both meet at a public relay, which only hands sealed bytes on, and change to a line
 * of their own as soon as their routers let them. To the rest of the app it is one more address, on this phone.
 */
class Direct(
    private val scope: CoroutineScope,
    private val idle: Long = IDLE_MS,
    private val places: (String) -> List<EndpointAddr> = ::everywhere,
    private val bind: suspend () -> Endpoint = { Endpoint.bind(EndpointOptions(preset = presetMinimal(), relayMode = RelayMode.defaultMode())) },
) : Doors {
    private val doors = HashMap<String, Door>()

    override suspend fun door(computer: String): String? = withContext(Dispatchers.IO) {
        val door = synchronized(doors) { doors.getOrPut(computer) { Door(computer) } }
        // Somebody asks where the computer is because the way they had stopped working, and a line that was cut
        // without a word still looks open for half a minute.
        if (door.line(again = true) == null) null else door.url
    }

    /** The phone is in another network. Android tells this to apps and not to their native parts. */
    fun moved() {
        val open = synchronized(doors) { doors.values.toList() }
        open.forEach { door -> scope.launch(Dispatchers.IO) { door.moved() } }
    }

    private inner class Door(private val computer: String) {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}"
        private val calling = Mutex()
        private val inUse = AtomicInteger()

        @Volatile
        private var end: Endpoint? = null
        private var line: Connection? = null
        private var since = 0L
        private var rest: Job? = null

        init {
            scope.launch(Dispatchers.IO) {
                while (true) {
                    val guest = server.accept()
                    launch { enter(guest) }
                }
            }
        }

        /** The line to the computer, made when there is none. [again] makes a new one unless it was made just now. */
        suspend fun line(again: Boolean = false): Connection? = calling.withLock {
            line?.takeIf { it.closeReason() == null && !(again && System.nanoTime() - since > NEW_NS) }?.let { return@withLock it }
            line = null
            try {
                val from = end?.takeIf { !it.isClosed() } ?: bind().also { end = it }
                line = withTimeoutOrNull(LOOK_MS) { look(from) }
                since = System.nanoTime()
            } catch (gone: CancellationException) {
                throw gone
            } catch (_: Exception) {
                // Whatever iroh says: nobody answered.
            } catch (_: LinkageError) {
                // iroh is not for this phone.
            }
            hangUpLater()
            line
        }

        /** It waits at the relay that is nearest to it and nowhere else, so all are asked. */
        private suspend fun look(from: Endpoint): Connection? = coroutineScope {
            val all = places(computer)
            val found = Channel<Connection?>(Channel.UNLIMITED)
            val calls = all.map { place ->
                launch {
                    found.send(
                        try {
                            from.connect(place, ALPN)
                        } catch (gone: CancellationException) {
                            throw gone
                        } catch (_: Exception) {
                            null
                        },
                    )
                }
            }
            val first = all.indices.firstNotNullOfOrNull { found.receive() }
            calls.forEach { it.cancel() }
            first
        }

        suspend fun moved() {
            runCatching { end?.takeIf { !it.isClosed() }?.networkChange() }
        }

        private suspend fun enter(guest: Socket) {
            inUse.incrementAndGet()
            try {
                guest.use { line()?.let { join(it, guest) } }
            } catch (gone: CancellationException) {
                throw gone
            } catch (_: Exception) {
                // Either end may leave at any time, which is how most of them do.
            } finally {
                inUse.decrementAndGet()
                withContext(NonCancellable) { calling.withLock { hangUpLater() } }
            }
        }

        /** Hands both directions on until both ended. When one breaks, the other side hears of it. */
        private suspend fun join(line: Connection, guest: Socket) {
            val stream = line.openBi()
            val send = stream.send()
            val recv = stream.recv()
            try {
                coroutineScope {
                    launch {
                        val piece = ByteArray(PIECE)
                        val from = guest.getInputStream()
                        while (true) {
                            val n = from.read(piece)
                            if (n < 0) break
                            send.writeAll(piece.copyOf(n))
                        }
                        send.finish()
                    }
                    launch {
                        try {
                            val to = guest.getOutputStream()
                            while (true) {
                                val piece = recv.read(PIECE.toUInt())
                                if (piece.isEmpty()) break
                                to.write(piece)
                            }
                        } finally {
                            // However this ended, the other one may still wait for the guest, and only this wakes it.
                            guest.close()
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    runCatching { send.reset(0u) }
                    runCatching { recv.stop(0u) }
                }
                listOf(send, recv, stream).forEach { runCatching { it.close() } }
            }
        }

        /** An open line keeps the phone awake now and then, so it ends when it was not used for a while. */
        private fun hangUpLater() {
            rest?.cancel()
            rest = if (inUse.get() > 0 || end == null) null else scope.launch(Dispatchers.IO) {
                delay(idle)
                calling.withLock {
                    if (inUse.get() > 0) return@withLock
                    val before = end
                    end = null
                    line = null
                    withContext(NonCancellable) { runCatching { before?.shutdown() } }
                }
            }
        }
    }

    companion object {
        const val SCHEME = "iroh://"
        private val ALPN = "taude/line/1".toByteArray()
        private const val PIECE = 65_536
        private const val LOOK_MS = 12_000L
        private const val IDLE_MS = 90_000L
        private const val NEW_NS = 5_000_000_000L

        /** One for the app. iroh is loaded when a computer is first called over it. */
        val shared by lazy { Direct(CoroutineScope(SupervisorJob() + Dispatchers.IO)) }

        private fun everywhere(computer: String): List<EndpointAddr> {
            val key = EndpointId.fromString(computer.removePrefix(SCHEME))
            return RelayMode.defaultMode().relayMap().urls().map { EndpointAddr(key, it, emptyList()) }
        }
    }
}
