// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import okio.Buffer

/** This phone's own SSH key. It is made in the phone's key store and can't be read from there, not even by the app. */
class PhoneKey : Signer {
    override val kind = Ecdsa.KIND

    private val pair by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val before = store.getKey(NAME, null) as? PrivateKey
        if (before != null) before to store.getCertificate(NAME).publicKey as ECPublicKey
        else KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
            initialize(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
            generateKeyPair().let { it.private to it.public as ECPublicKey }
        }
    }

    override val blob by lazy { Ecdsa.blob(pair.second) }

    override fun sign(data: ByteArray): ByteArray = Ecdsa.sign(pair.first, data)

    private companion object {
        const val NAME = "bleep ssh"
    }
}

/** Keys of the curve every phone's key store and every SSH server knows, in SSH's way of writing. */
internal object Ecdsa {
    const val KIND = "ecdsa-sha2-nistp256"
    private const val CURVE = "nistp256"

    private fun Buffer.piece(data: ByteArray) = apply { writeInt(data.size); write(data) }

    private fun fixed(number: java.math.BigInteger): ByteArray = number.toByteArray().let { raw ->
        if (raw.size >= 32) raw.copyOfRange(raw.size - 32, raw.size) else ByteArray(32 - raw.size) + raw
    }

    fun blob(key: ECPublicKey): ByteArray =
        Buffer().piece(KIND.toByteArray()).piece(CURVE.toByteArray()).piece(byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)).readByteArray()

    fun sign(key: PrivateKey, data: ByteArray): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(data)
            sign()
        }
        // 30 length 02 length r 02 length s, and r and s are written the same way in SSH.
        val r = der.copyOfRange(4, 4 + der[3])
        val s = der.copyOfRange(6 + r.size, 6 + r.size + der[5 + r.size])
        return Buffer().piece(KIND.toByteArray()).piece(Buffer().piece(r).piece(s).readByteArray()).readByteArray()
    }
}
