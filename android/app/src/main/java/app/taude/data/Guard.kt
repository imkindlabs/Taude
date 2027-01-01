// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** How the app is locked. The code itself is kept nowhere, only what tells the right one from a wrong one. */
@Immutable
@Serializable
data class Lock(
    val kind: Kind = Kind.SCREEN,
    val digits: Int = 0,
    val salt: String = "",
    val proof: String = "",
    val finger: Boolean = false,
    /** The seconds away after which the app locks itself, or [NEVER]. */
    val after: Int = 60,
    /** Whether the picture among the recent apps stays empty. */
    val hide: Boolean = true,
    val wrong: Int = 0,
    val wrongAt: Long = 0,
    val boot: Int = 0,
) {
    /** The phone's own lock, or a code only this app knows. */
    enum class Kind { SCREEN, PIN, PASSWORD }

    companion object {
        const val NEVER = -1
        const val SHORTEST_PASSWORD = 6
    }
}

/**
 * Opens and closes the app. [now] counts from the moment the phone was started, and [boot] how often it was: unlike
 * the time of day, nobody can set those.
 */
class Guard(private val store: Store, before: Boolean, private val now: () -> Long, private val boot: () -> Int) {
    @Serializable
    private data class Left(val at: Long, val boot: Int)

    // A lock that is on but can't be read stays one: the phone's own takes its place.
    private val kept = MutableStateFlow(store.get<Lock>(FILE, secret = true) ?: Lock().takeIf { before })

    /** Null while there is none. */
    val lock = kept.asStateFlow()

    private var left: Left? = store.get(LEFT)

    /** Read straight by the screen, so that not a single picture is drawn before it holds. */
    var locked by mutableStateOf(kept.value != null && left.let { it == null || over(it, kept.value!!.after) })
        private set

    /** Counts up when somebody comes back to the locked app, and is asked at once. */
    var returns by mutableIntStateOf(0)
        private set

    /** Whoever just locked it does not want to be asked right away. */
    var byHand = false
        private set

    /** The app itself opened what lies over it, to choose a picture for example. */
    var errand = false

    private val one = Mutex()

    private fun over(it: Left, after: Int) = it.boot != boot() || after != Lock.NEVER && now() - it.at >= after * 1000L

    private fun keep(lock: Lock) {
        store.put(FILE, lock, secret = true)
        kept.value = lock
    }

    fun change(how: (Lock) -> Lock) {
        kept.value?.let { keep(how(it)) }
    }

    /** Away from the screen. */
    fun leave() {
        if (kept.value == null || locked) return
        left = Left(now(), boot()).also { store.put(LEFT, it) }
    }

    /** On the screen again. */
    fun back() {
        val asked = errand
        errand = false
        val gone = left
        left = null
        if (gone != null) {
            store.delete(LEFT)
            val lock = kept.value
            // Choosing a picture is no reason to lock, unless it takes long.
            if (lock != null && over(gone, if (asked && lock.after != Lock.NEVER) maxOf(lock.after, ERRAND) else lock.after)) locked = true
        }
        if (locked && !asked) {
            byHand = false
            returns++
        }
    }

    fun shut() {
        if (kept.value == null) return
        byHand = true
        locked = true
    }

    fun open() {
        if (kept.value?.wrong != 0) change { it.copy(wrong = 0) }
        locked = false
    }

    /** How long nobody may try another code. */
    fun waitMs(): Long {
        val lock = kept.value ?: return 0
        if (lock.wrong < FREE) return 0
        val since = if (lock.boot == boot()) now() - lock.wrongAt else now()
        return (WAITS[minOf(lock.wrong - FREE, WAITS.lastIndex)] * 1000L - since).coerceAtLeast(0)
    }

    suspend fun isRight(code: String): Boolean = one.withLock {
        withContext(Dispatchers.Default) {
            val lock = kept.value ?: return@withContext true
            if (waitMs() > 0) return@withContext false
            // Counted first: closing the app in the middle gives nobody another try.
            change { it.copy(wrong = it.wrong + 1, wrongAt = now(), boot = boot()) }
            val right = MessageDigest.isEqual(proof(code, Base64.getDecoder().decode(lock.salt)), Base64.getDecoder().decode(lock.proof))
            if (right) change { it.copy(wrong = 0) }
            right
        }
    }

    /** From now on [code] opens the app. Everything else stays as it was. */
    suspend fun set(kind: Lock.Kind, code: String, finger: Boolean) = withContext(Dispatchers.Default) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val new = (kept.value ?: Lock()).copy(
            kind = kind, digits = if (kind == Lock.Kind.PIN) code.length else 0, finger = finger, wrong = 0,
            salt = Base64.getEncoder().encodeToString(salt), proof = Base64.getEncoder().encodeToString(proof(code, salt)),
        )
        keep(new)
    }

    fun setScreen() = keep(Lock(after = kept.value?.after ?: 60, hide = kept.value?.hide ?: true))

    fun remove() {
        store.delete(FILE)
        kept.value = null
        locked = false
    }

    private fun proof(code: String, salt: ByteArray): ByteArray {
        // The same letters can be written in two ways, depending on the keyboard.
        val spec = PBEKeySpec(Normalizer.normalize(code, Normalizer.Form.NFKC).toCharArray(), salt, ROUNDS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private companion object {
        const val FILE = "lock"
        const val LEFT = "left"
        const val ERRAND = 60
        const val FREE = 5
        const val ROUNDS = 60_000
        val WAITS = intArrayOf(30, 60, 300, 900, 3600)
    }
}
