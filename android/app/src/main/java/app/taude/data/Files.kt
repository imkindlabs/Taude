// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import app.taude.line.Line
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer

/** Where something is kept by its name. The tests keep it in memory. */
interface Store {
    fun <T> read(name: String, of: KSerializer<T>, secret: Boolean = false): T?
    fun <T> write(name: String, of: KSerializer<T>, value: T, secret: Boolean = false)
    fun delete(name: String)
    fun deleteAll(prefix: String)
}

inline fun <reified T> Store.get(name: String, secret: Boolean = false): T? = read(name, serializer<T>(), secret)
inline fun <reified T> Store.put(name: String, value: T, secret: Boolean = false) = write(name, serializer<T>(), value, secret)

/** The app's own files. Each is written whole or not at all, and none is copied off the phone by a backup. */
class Files(context: Context) : Store {
    private val folder = File(context.filesDir, "taude").apply { mkdirs() }
    val pictures = File(context.filesDir, "drafts").apply { mkdirs() }

    override fun <T> read(name: String, of: KSerializer<T>, secret: Boolean): T? = runCatching {
        val file = AtomicFile(File(folder, name))
        val raw = synchronized(this) { file.readFully() }
        Line.json.decodeFromString(of, (if (secret) Safe.open(raw) else raw).decodeToString())
    }.getOrNull()

    override fun <T> write(name: String, of: KSerializer<T>, value: T, secret: Boolean) {
        val raw = Line.json.encodeToString(of, value).toByteArray()
        val bytes = if (secret) Safe.seal(raw) else raw
        synchronized(this) {
            val file = AtomicFile(File(folder, name))
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (problem: java.io.IOException) {
                file.failWrite(out)
                throw problem
            }
        }
    }

    inline fun <reified T> read(name: String, secret: Boolean = false): T? = read(name, serializer<T>(), secret)
    inline fun <reified T> write(name: String, value: T, secret: Boolean = false) = write(name, serializer<T>(), value, secret)

    override fun delete(name: String) = synchronized(this) { AtomicFile(File(folder, name)).delete() }
    override fun deleteAll(prefix: String) { folder.listFiles { file -> file.name.startsWith(prefix) }?.forEach { it.delete() } }
}

/** Seals the keys the app keeps with one that stays in the phone's own key store. */
private object Safe {
    private const val NAME = "taude"

    private val key: SecretKey by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    fun seal(raw: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher.iv + cipher.doFinal(raw)
    }

    fun open(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }
}
