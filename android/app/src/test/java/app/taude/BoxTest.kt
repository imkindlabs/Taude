// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.line.Box
import app.taude.line.BoxException
import app.taude.line.LinkCode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private fun bytes(range: IntRange) = ByteArray(range.count()) { (range.first + it).toByte() }
private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

class BoxTest {
    /** The same numbers are checked by the computer's own tests (test_linked_devices.py). */
    @Test
    fun knownBytes() {
        val key = bytes(0..31)
        val ask = bytes(0..15)
        assertEquals("735106a538c7ae52724f3121e051b15622c8154029921ee841ce0061d638f125", Box.askKey(key, ask).hex())
        assertEquals("ee06f6567e61b8ca0e08971f5b94e664e85065f0efc7d46b19cdca40401e6069", Box.answerKey(key, ask, bytes(16..31)).hex())
        assertEquals(
            "00000016c0d40cbe1f4036615ed010262db4ea57d4b76887e780",
            Box.Sealer(Box.askKey(key, ask)).frame(Box.HEAD, "hello".toByteArray()).hex(),
        )
        val linking = LinkCode("2345678923456789").key()
        assertEquals("bea8bad06c66ee44", linking.id.hex())
        assertEquals("f8f34a5b348d7a480daedc5b6a2eefb0f111d856aa3e4a2df2d48e6cfce16b18", linking.key.hex())
    }

    @Test
    fun framesComeBackHoweverTheyAreCut() {
        val key = Box.randomBytes(32)
        val words = ByteArray(300_000) { (it % 251).toByte() }
        for (body in listOf(words, Box.randomBytes(Box.FRAME_BYTES), ByteArray(Box.FRAME_BYTES), ByteArray(0))) {
            val sealer = Box.Sealer(key)
            val sent = java.io.ByteArrayOutputStream()
            sent.write(sealer.frame(Box.HEAD, "{}".toByteArray()))
            sealer.data(body) { sent.write(it) }
            sent.write(sealer.frame(Box.END))
            val opener = Box.Opener(key)
            val out = java.io.ByteArrayOutputStream()
            val kinds = mutableListOf<Int>()
            sent.toByteArray().asList().chunked(777).forEach { piece ->
                opener.feed(piece.toByteArray()) { kind, data ->
                    kinds += kind
                    if (kind == Box.DATA) out.write(data)
                }
            }
            assertArrayEquals(body, out.toByteArray())
            assertEquals(Box.HEAD, kinds.first())
            assertTrue(opener.ended)
        }
    }

    @Test
    fun changedBytesDoNotOpen() {
        val key = Box.randomBytes(32)
        fun frames() = Box.Sealer(key).let { listOf(it.frame(Box.HEAD, byteArrayOf(1)), it.frame(Box.DATA, byteArrayOf(2)), it.frame(Box.END)) }
        fun open(frames: List<ByteArray>) = Box.Opener(key).let { o -> frames.forEach { o.feed(it) { _, _ -> } } }
        open(frames())
        val bad = frames().also { it[1][it[1].size - 1] = (it[1].last() + 1).toByte() }
        assertThrows(BoxException::class.java) { open(bad) }
        assertThrows(BoxException::class.java) { open(frames().let { listOf(it[1], it[0], it[2]) }) }
        assertThrows(BoxException::class.java) { open(frames().let { listOf(it[0], it[2]) }) }
        assertThrows(BoxException::class.java) { open(frames() + byteArrayOf(0)) }
        assertThrows(BoxException::class.java) { open(listOf(byteArrayOf(127, 0, 0, 0))) }
    }

    @Test
    fun readsTheCodeOnTheScreen() {
        val read = LinkCode.read("taude://link?c=2345678923456789&a=http://192.168.1.4:8461,https://a-b.trycloudflare.com&n=Ada%27s%20desk")!!
        assertEquals("2345678923456789", read.code)
        assertEquals(listOf("http://192.168.1.4:8461", "https://a-b.trycloudflare.com"), read.addresses)
        assertEquals("Ada's desk", read.computer)
        assertEquals("", read.direct)
        val straight = LinkCode.read("taude://link?c=2345678923456789&a=http://192.168.1.4:8461,iroh://ab12&n=Desk")!!
        assertEquals(listOf("http://192.168.1.4:8461") to "iroh://ab12", straight.addresses to straight.direct)
        assertNull(LinkCode.read("https://example.com"))
        assertNull(LinkCode.read("taude://link?c=2345"))
        assertEquals(emptyList<String>(), LinkCode.read("taude://link?c=2345678923456789&a=file:///etc,http://a/b,http://x@y")!!.addresses)
    }

    @Test
    fun typedCodesAndAddressesAreMadeWhole() {
        assertEquals("ABCD2345", LinkCode.clean(" abcd-23 45 01IL"))
        assertEquals("ABCD 2345", LinkCode.shown("ABCD2345"))
        assertEquals("http://192.168.1.5:8461", LinkCode.address(" 192.168.1.5 "))
        assertEquals("http://192.168.1.5:9000", LinkCode.address("192.168.1.5:9000/"))
        assertEquals("https://a.example", LinkCode.address("https://a.example"))
        assertNull(LinkCode.address("not an address"))
        assertFalse(LinkCode.isAddress("http://host/path"))
    }
}
