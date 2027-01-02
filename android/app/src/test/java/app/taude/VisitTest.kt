// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.line.Doorway
import app.taude.line.Pieces
import app.taude.line.Way
import app.taude.ui.LocalPage
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitTest {
    /** The computer's side in short: a website that answers each line with the same line, louder. */
    private class Computer : Way, AutoCloseable {
        private val site = ServerSocket(0)
        private val open = ConcurrentHashMap<String, Socket>()
        val asked = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val over = AtomicInteger()

        init {
            thread(isDaemon = true) {
                while (true) {
                    val one = try { site.accept() } catch (_: IOException) { break }
                    thread(isDaemon = true) {
                        one.use {
                            it.getInputStream().bufferedReader().lineSequence().forEach { line ->
                                if (line == "bye") return@use
                                if (line.isNotEmpty()) it.getOutputStream().write("${line.uppercase()}\n".toByteArray())
                            }
                        }
                    }
                }
            }
        }

        override suspend fun visit(port: Int, id: String, first: ByteArray, onOpen: () -> Unit, onData: suspend (ByteArray) -> Unit) = withContext(Dispatchers.IO) {
            asked += port
            val line = Socket("127.0.0.1", site.localPort)
            open[id] = line
            try {
                line.getOutputStream().write(first)
                onOpen()
                val buffer = ByteArray(1000)
                while (true) {
                    val size = runInterruptible { line.getInputStream().read(buffer) }
                    if (size < 0) break
                    onData(buffer.copyOf(size))
                }
            } finally {
                line.close()
                over.incrementAndGet()
            }
        }

        override suspend fun say(id: String, more: ByteArray) = withContext(Dispatchers.IO) { open.getValue(id).getOutputStream().write(more) }
        override fun close() = site.close()
    }

    @Test
    fun `a connection with the word gets through, both ways, until the website hangs up`() {
        Computer().use { computer ->
            val doorway = Doorway(computer)
            val port = ServerSocket(0).use { it.localPort }
            assertEquals(port, doorway.open(port))
            assertEquals("the same address again", port, doorway.open(port))
            Socket("127.0.0.1", port).use { page ->
                val read = page.getInputStream().bufferedReader()
                page.getOutputStream().write("get / ${doorway.word}\r\n\r\n".toByteArray())
                assertEquals("GET / ${doorway.word.uppercase()}", read.readLine())
                repeat(3) {
                    page.getOutputStream().write("more $it\n".toByteArray())
                    assertEquals("MORE $it", read.readLine())
                }
                page.getOutputStream().write("bye\n".toByteArray())
                assertNull(read.readLine())
            }
            assertEquals(listOf(port), computer.asked.toList())
            doorway.close()
        }
    }

    @Test
    fun `another app on the phone is turned away, and nothing of it reaches the computer`() {
        Computer().use { computer ->
            val doorway = Doorway(computer)
            Socket("127.0.0.1", doorway.open(ServerSocket(0).use { it.localPort })).use { stranger ->
                stranger.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
                assertTrue(stranger.getInputStream().bufferedReader().readLine().contains("403"))
            }
            assertTrue(computer.asked.isEmpty())
            doorway.close()
        }
    }

    @Test
    fun `closing the page ends every address and connection`() {
        Computer().use { computer ->
            val doorway = Doorway(computer)
            val port = doorway.open(ServerSocket(0).use { it.localPort })
            val page = Socket("127.0.0.1", port)
            page.getOutputStream().write("hi ${doorway.word}\r\n\r\n".toByteArray())
            val read = page.getInputStream()
            assertTrue(read.read() > 0)
            doorway.close()
            runCatching { while (read.read() >= 0) Unit }
            // The system lets go of the address a moment after it was closed.
            val open = { runCatching { Socket("127.0.0.1", port).use { } }.isSuccess }
            for (attempt in 1..50) if (open()) Thread.sleep(100) else break
            assertThrows(IOException::class.java) { Socket("127.0.0.1", port).use { } }
        }
    }

    @Test
    fun `pieces come out whole however they were cut`() {
        val said = listOf("", "a", "", "hello world", "x".repeat(300)).map { it.toByteArray() }
        val raw = said.fold(ByteArray(0)) { all, one -> all + byteArrayOf(0, 0, (one.size shr 8).toByte(), one.size.toByte()) + one }
        for (step in listOf(1, 3, 7, 5000)) {
            val pieces = Pieces()
            val heard = raw.toList().chunked(step).flatMap { pieces.feed(it.toByteArray()) }
            assertEquals(said.size, heard.size)
            said.zip(heard).forEach { (a, b) -> assertArrayEquals(a, b) }
        }
        assertThrows(IOException::class.java) { Pieces().feed(byteArrayOf(127, 0, 0, 0, 1)) }
    }

    @Test
    fun `which links are the computer's own`() {
        assertEquals(LocalPage(3000), LocalPage.of("http://localhost:3000"))
        assertEquals(LocalPage(8000, "/a?b=1#c"), LocalPage.of("http://127.0.0.1:8000/a?b=1#c"))
        assertEquals(LocalPage(5173, "/"), LocalPage.of("localhost:5173/"))
        assertEquals(LocalPage(80), LocalPage.of("http://localhost"))
        assertEquals(LocalPage(80), LocalPage.of("http://[::1]"))
        for (not in listOf("localhost", "https://example.com", "http://localhost.example.com", "http://localhost:99999", "http://evil.com/localhost:3000", "localhost:3000 and more", "http://localhost:3000@evil.com"))
            assertNull(not, LocalPage.of(not))
    }
}
