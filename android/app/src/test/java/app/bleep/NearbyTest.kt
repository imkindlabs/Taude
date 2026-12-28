// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.line.Curve
import app.bleep.line.Nearby
import app.bleep.line.Nearby.Companion.bytes
import app.bleep.line.Nearby.Companion.hex
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.XECPrivateKey
import java.security.interfaces.XECPublicKey
import java.security.spec.NamedParameterSpec
import java.security.spec.XECPublicKeySpec
import javax.crypto.KeyAgreement
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NearbyTest {
    @Test
    fun `the curve gives what its paper says`() {
        assertEquals(
            "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            Curve.times("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4".bytes(), "e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c".bytes()).hex(),
        )
        assertEquals(
            "95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957",
            Curve.times("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d".bytes(), "e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493".bytes()).hex(),
        )
        assertThrows(java.io.IOException::class.java) { Curve.times(ByteArray(32) { 5 }, ByteArray(32)) }
    }

    @Test
    fun `it agrees with somebody else's curve for any key`() {
        repeat(12) {
            val theirs = KeyPairGenerator.getInstance("X25519").generateKeyPair()
            val mine = app.bleep.line.Box.randomBytes(32)
            val theirPub = (theirs.public as XECPublicKey).u.toByteArray().reversedArray().copyOf(32)
            val agreed = KeyAgreement.getInstance("X25519").run {
                init(theirs.private)
                val u = java.math.BigInteger(1, Curve.public(mine).reversedArray())
                doPhase(KeyFactory.getInstance("X25519").generatePublic(XECPublicKeySpec(NamedParameterSpec.X25519, u)), true)
                generateSecret()
            }
            assertEquals(agreed.hex(), Curve.times(mine, theirPub).hex())
            assertEquals(theirPub.hex(), Curve.public((theirs.private as XECPrivateKey).scalar.get()).hex())
        }
    }

    /** Made by `studio/backend/core/computers/near.py` with these two keys. */
    @Test
    fun `phone and computer come to the same number and key`() {
        val phone = Nearby.Secret(ByteArray(32) { 7 }, ByteArray(16) { 1 })
        assertEquals("13be4feaeaf204c7fd3358fc9c00721881d174278128227ec674f37f7fe97b6d", phone.pub.hex())
        assertEquals("e1d04ddd845299ceae1488692449a2545af75ce38488e788197e1eef07021097", phone.commit.hex())
        val agreed = phone.agree("07aaff3e9fc167275544f4c3a6a17cd837f2ec6e78cd8a57b1e3dfb3cc035a76".bytes(), ByteArray(16) { 2 })
        assertEquals("521392", agreed.number)
        assertEquals("70acd3e24e7d23d2e4a1a51b734a41732e430944c7986c5d076917538a31e6b7", agreed.key.hex())
        assertEquals("37e7bce648ca1d44f44794483134f9e0a000b6bb14bb184e63b0da60e50d5a23", Nearby.proof(agreed.key, "wait"))
        val sealed = "0a5dee551d4162e677b18d33b937d6f0a12234e05d1070396c07b4017de503d7552bb58c8d03f6c6363ff50172204d7fdca1af2ea51bedda1f90f3247e31e106d9d6279c9a9d6ef62a83d2"
        assertEquals("Study", Nearby.unseal(agreed.key, sealed)["computer"]?.jsonPrimitive?.content)
        assertThrows(Exception::class.java) { Nearby.unseal(agreed.key, sealed.dropLast(2) + "00") }
    }

    @Test
    fun `only a computer that says where it is counts as one`() {
        fun read(text: String) = Nearby.read(text.toByteArray(), "192.168.1.5")
        val found = read("""{"bleep": 1, "id": "0011223344556677", "name": "Study\u0007 PC ", "platform": "windows", "port": 8461}""")
        assertEquals("Study PC", found?.name)
        assertEquals("http://192.168.1.5:8461", found?.address)
        for (wrong in listOf("", "{}", "[1]", """{"bleep": 1, "kind": "phone"}""", """{"bleep": 2, "port": 1}""", """{"bleep": 1, "port": 0}""", """{"bleep": 1, "port": null}""", """{"bleep": 1, "port": "8461x"}""")) assertNull(wrong, read(wrong))
    }
}
