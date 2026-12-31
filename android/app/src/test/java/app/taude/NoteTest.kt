// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.line.Box
import app.taude.line.DeviceKey
import app.taude.line.Line
import app.taude.line.Note
import app.taude.line.NotReached
import app.taude.line.NotLinked
import java.util.Base64
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The other end is tests/test_linked_note.py: this note was written there, for the key 0, 1, 2 … 31. */
class NoteTest {
    private val key = ByteArray(32) { it.toByte() }
    private val made = Base64.getDecoder().decode(
        "i/rZkDvXPV6gLi7t5a1a4UNXDFBMH+RpuO4rv63R183ed9VwCtmtZNxLcTQjep0LALoBQ2h2oUC014K9JsrfAgAAAAAAAAAHAACAAAAAAAEAAAAABl9ibGVlcDR4NnhyZ2V3aHA2MWh1" +
            "cGprZW05ajRxaXhkbWs4dHk5N2Q0ZXd6M241Y3p1Z3NmcTV5a3lvAAAQAAEAAAEsAIuKRkVoLXVGWHFXbUltdkZNVG9jWHNuR2hHcEFadkFNZ3VKVmhzc2lIMjhnTnB0T1JMczIySTVt" +
            "NzBIT1pOVmNoMkFHTXZyOFFzTDR2TkFBc3JwSUhZSzFPWWplbDljdVZoT3huZXBScERyenZDcnhOMTNnYjRKY0hxajV5UTJJSTJZZElqQ0phTTJR",
    )

    @Test
    fun `a note opens with its key and with no other`() {
        assertEquals(7L to listOf("https://quiet-fox-1.trycloudflare.com", "http://192.168.1.5:8461"), Note.read(key, made))
        assertNull(Note.read(ByteArray(32), made))
        assertNull(Note.read(key, made.copyOf(made.size - 3)))
        assertNull(Note.read(key, made.copyOf(40)))
        assertNull(Note.read(key, ByteArray(200) { -64 }))
    }

    /** A note sealed the way the computer does it, unsigned: the seal is what the phone goes by. */
    private fun note(number: Long, address: String): ByteArray {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        val seal = javax.crypto.spec.SecretKeySpec(Box.derive(key, "bleep device note 1".toByteArray(), "words".toByteArray()), "AES")
        val nonce = Box.randomBytes(12)
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, seal, javax.crypto.spec.GCMParameterSpec(128, nonce))
        val text = Base64.getUrlEncoder().withoutPadding().encode(nonce + cipher.doFinal("""{"a":["$address"]}""".toByteArray()))
        return Buffer().write(ByteArray(64)).writeLong(number).write(ByteArray(12)).writeByte(1).writeByte('b'.code).writeByte(0)
            .writeShort(16).writeShort(1).writeInt(300).writeShort(text.size + 1).writeByte(text.size).write(text).readByteArray()
    }

    private fun server(answer: (RecordedRequest) -> MockResponse) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        start()
    }

    private val MockWebServer.at get() = url("/").toString().trimEnd('/')

    @Test
    fun `a computer that is not where it was is found by the newest note`() = runBlocking {
        val asked = java.util.concurrent.atomic.AtomicInteger()
        // The gate of the computer in its new place: 404 to a look, and to a question of a phone it does not know.
        val computer = server { MockResponse.Builder().code(404).build() }
        val old = server { asked.incrementAndGet(); MockResponse.Builder().body(Buffer().write(note(1, "http://127.0.0.1:9"))).build() }
        val new = server { asked.incrementAndGet(); MockResponse.Builder().body(Buffer().write(note(2, computer.at))).build() }
        val gone = "http://127.0.0.1:1"
        val line = Line(DeviceKey(ByteArray(8), key), listOf(gone), noteServers = listOf(old.at, new.at))
        assertThrows(NotReached::class.java) { runBlocking { line.ask("GET", "/x") } }
        assertEquals("without a place for notes nobody is asked", 0, asked.get())
        line.note = "somewhere"
        assertThrows(NotLinked::class.java) { runBlocking { line.ask("GET", "/x") } }
        assertEquals(computer.at, line.best)
        assertEquals(listOf(computer.at, gone), line.addresses)
        assertEquals(2, asked.get())
        assertEquals("/somewhere", new.takeRequest().url.encodedPath)
        computer.close()
        assertThrows(NotReached::class.java) { runBlocking { line.ask("GET", "/x") } }
        assertEquals("not again and again", 2, asked.get())
        old.close()
        new.close()
    }
}
