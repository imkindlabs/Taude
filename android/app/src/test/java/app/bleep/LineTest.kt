// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.line.DeviceKey
import app.bleep.line.Line
import app.bleep.line.NotLinked
import app.bleep.line.NotReached
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What the line does when a question is cut off on its way. */
class LineTest {
    private val door = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
    private val sealed = AtomicInteger()

    /** Answers a look at the door, cuts off the first [cut] sealed questions and says "not linked" to the next. */
    private fun open(cut: Int): Line {
        thread(isDaemon = true) {
            while (!door.isClosed) runCatching { door.accept() }.getOrNull()?.let { thread(isDaemon = true) { runCatching { serve(it, cut) } } }
        }
        return Line(DeviceKey(ByteArray(16), ByteArray(32)), listOf("http://127.0.0.1:${door.localPort}"))
    }

    private fun serve(socket: Socket, cut: Int) = socket.use {
        val from = it.getInputStream().buffered()
        while (true) {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) from.read().let { byte -> if (byte < 0) return@use else head.append(byte.toChar()) }
            if (!head.contains("content-length: 0", ignoreCase = true)) {
                if (sealed.incrementAndGet() <= cut) return@use
                // Enough of the question to be polite; the answer does not depend on it.
                while (from.available() > 0) from.read()
            }
            it.getOutputStream().apply { write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()); flush() }
            if (!head.contains("content-length: 0", ignoreCase = true)) return@use
        }
    }

    @After
    fun shut() = door.close()

    @Test
    fun `a message with its own id is sent again by itself`() = runBlocking {
        val line = open(cut = 1)
        try {
            line.ask("POST", "/turn", again = true)
            fail("the second one is answered with 'not linked'")
        } catch (_: NotLinked) {
        }
        assertEquals(2, sealed.get())
    }

    @Test
    fun `anything else goes out once, and the computer is not called gone`() = runBlocking {
        val line = open(cut = 9)
        try {
            line.ask("POST", "/approve")
            fail("it was cut off")
        } catch (cut: NotReached) {
            assertTrue(cut.there)
        }
        assertEquals(1, sealed.get())
    }

    @Test
    fun `a computer that is off is gone`() = runBlocking {
        val line = open(cut = 0)
        door.close()
        try {
            line.ask("GET", "/me")
            fail("nobody is there")
        } catch (gone: NotReached) {
            assertFalse(gone.there)
        }
        assertEquals(0, sealed.get())
    }
}
