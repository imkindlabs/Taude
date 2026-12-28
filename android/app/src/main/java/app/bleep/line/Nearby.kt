// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.line

import android.content.Context
import android.net.ConnectivityManager
import java.io.IOException
import java.math.BigInteger
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A computer in the same network that shows its page for linking right now. */
data class NearComputer(val name: String, val platform: String, val address: String)

/** What is around. Without [network] nothing can be, as when a phone is only on mobile data. */
data class Around(val computers: List<NearComputer>, val network: Boolean)

/** Linking without a code did not come about. [why] is `busy`, `refused`, `gone` or `wrong`. */
class NotLinkedNear(val why: String) : IOException(why)

/**
 * Links with a computer in the same network without a code, the asking side of
 * `studio/backend/core/computers/near.py`. The phone calls, and a computer whose page for linking is open
 * answers. Both then show the same number: somebody between them could pass on their words, but could not
 * make the numbers match.
 */
class Nearby(private val context: Context) {
    /** Who is there, for as long as somebody collects it. */
    fun watch(): Flow<Around> = channelFlow {
        val heard = ConcurrentHashMap<String, Pair<NearComputer, Long>>()
        val open = HashMap<Way, Pair<MulticastSocket, Job>>()
        var network = true
        fun tell() {
            trySendBlocking(Around(heard.values.map { it.first }.sortedWith(compareBy({ it.name.lowercase() }, { it.address })), network))
        }
        try {
            while (isActive) {
                val ways = ways()
                network = ways.isNotEmpty()
                (open.keys - ways.toSet()).forEach { gone -> open.remove(gone)?.let { (socket, ear) -> socket.close(); ear.cancel() } }
                for (way in ways) {
                    val socket = open[way]?.first ?: (runCatching { way.open() }.getOrNull() ?: continue).also { made ->
                        open[way] = made to launch(Dispatchers.IO) {
                            listen(made) { found ->
                                heard[found.address] = found to System.nanoTime()
                                tell()
                            }
                        }
                    }
                    way.targets.forEach { target -> runCatching { socket.send(DatagramPacket(CALL, CALL.size, target, PORT)) } }
                }
                val before = System.nanoTime() - HEARD_NS
                if (heard.values.removeIf { it.second < before } || heard.isEmpty()) tell()
                delay(CALL_MS)
            }
        } finally {
            open.values.forEach { it.first.close() }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private suspend fun listen(socket: MulticastSocket, found: (NearComputer) -> Unit) = withContext(Dispatchers.IO) {
        val packet = DatagramPacket(ByteArray(4096), 4096)
        while (isActive && !socket.isClosed) {
            packet.length = 4096
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                return@withContext
            }
            read(packet.data.copyOf(packet.length), packet.address.hostAddress.orEmpty())?.let(found)
        }
    }

    /** One network this phone is in: at home, or the one it opens itself. */
    private data class Way(val own: InetAddress, val face: String, val targets: List<InetAddress>) {
        fun open() = MulticastSocket(InetSocketAddress(own, 0)).apply {
            soTimeout = 1000
            broadcast = true
            timeToLive = 1
            NetworkInterface.getByName(face)?.let { networkInterface = it }
        }
    }

    private fun ways(): List<Way> {
        val net = context.getSystemService(ConnectivityManager::class.java)
        val gates = net.getLinkProperties(net.activeNetwork)?.routes.orEmpty().mapNotNull { it.gateway as? Inet4Address }.filter { it.isSiteLocalAddress }
        return runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty().filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }.flatMap { face ->
            face.interfaceAddresses.mapNotNull { own ->
                val address = own.address as? Inet4Address ?: return@mapNotNull null
                if (!address.isSiteLocalAddress && !address.isLinkLocalAddress) return@mapNotNull null
                // Some networks swallow such calls to everybody. The one who opened it hears the phone all the same.
                Way(address, face.name, (listOfNotNull(GROUP, own.broadcast) + gates).distinct())
            }
        }
    }

    /**
     * Asks [one] to let this phone in. [number] is told as soon as both screens show it, [allowed] when the
     * person over there said yes, and nothing is kept before [same] says that the numbers were the same.
     */
    suspend fun <T> ask(
        one: NearComputer, name: String, model: String, platform: String,
        number: (String) -> Unit, allowed: () -> Unit, same: CompletableDeferred<Unit>, keep: suspend (JsonObject) -> T,
    ): T = withContext(Dispatchers.IO) {
        suspend fun say(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = post(one.address, buildJsonObject(build))
        val secret = Secret()
        var session = ""
        var key = ByteArray(0)
        var kept = false
        try {
            val said = say { put("do", "ask"); put("kind", "phone"); put("name", name); put("model", model); put("platform", platform); put("commit", secret.commit.hex()) }
            session = said.word("session")
            val agreed = secret.agree(said.word("pub").bytes(), said.word("nonce").bytes())
            say { put("do", "show"); put("session", session); put("pub", secret.pub.hex()); put("nonce", secret.nonce.hex()) }
            key = agreed.key
            number(agreed.number)
            var told: JsonObject? = null
            withTimeoutOrNull(ASK_MS) {
                while (told == null) {
                    val now = say { put("do", "wait"); put("session", session); put("proof", proof(key, "wait")) }
                    if (now.word("state") == "refused") throw NotLinkedNear("refused")
                    if (now.word("state") == "allowed") told = unseal(key, now.word("sealed")) else delay(700)
                }
                allowed()
                same.await()
            } ?: throw NotLinkedNear("gone")
            keep(told!!).also {
                kept = true
                // Without this word the computer takes the key for one that nobody holds, and forgets it.
                withContext(NonCancellable) {
                    for (turn in 1..3) {
                        if (runCatching { say { put("do", "done"); put("session", session); put("proof", proof(key, "done")) } }.isSuccess) break
                        delay(400)
                    }
                }
            }
        } catch (no: NotLinkedNear) {
            throw no
        } catch (no: IOException) {
            throw NotLinkedNear("gone")
        } catch (no: Exception) {
            if (no is kotlinx.coroutines.CancellationException) throw no
            throw NotLinkedNear("wrong")
        } finally {
            if (!kept && key.isNotEmpty()) withContext(NonCancellable) { runCatching { say { put("do", "stop"); put("session", session); put("proof", proof(key, "stop")) } } }
        }
    }

    private fun post(address: String, words: JsonObject): JsonObject {
        val line = URL(address + PATH).openConnection() as HttpURLConnection
        try {
            line.connectTimeout = 5000
            line.readTimeout = 8000
            line.requestMethod = "POST"
            line.doOutput = true
            line.setRequestProperty("Content-Type", "application/json")
            line.outputStream.use { it.write(words.toString().toByteArray()) }
            if (line.responseCode != 200) throw NotLinkedNear("gone")
            val raw = line.inputStream.use { it.readNBytesAtMost(8192) }
            val said = Line.json.decodeFromString<JsonObject>(raw.decodeToString())
            said.word("error").let { if (it.isNotEmpty()) throw NotLinkedNear(if (it in WHY) it else "gone") }
            return said
        } finally {
            line.disconnect()
        }
    }

    /** One side of the agreement. */
    internal class Secret(private val own: ByteArray = Box.randomBytes(32), val nonce: ByteArray = Box.randomBytes(16)) {
        val pub = Curve.public(own)
        val commit: ByteArray = MessageDigest.getInstance("SHA-256").digest(pub + nonce)

        class Agreed(val number: String, val key: ByteArray)

        /** The number for both screens, and the key for what follows. */
        fun agree(theirs: ByteArray, theirNonce: ByteArray): Agreed {
            val shared = Curve.times(own, theirs)
            val spoken = MessageDigest.getInstance("SHA-256").digest("bleep near 1".toByteArray() + pub + nonce + theirs + theirNonce)
            val number = BigInteger(1, Box.derive(shared, spoken, "number".toByteArray(), 8)).mod(BigInteger.valueOf(1_000_000)).toInt()
            return Agreed("%06d".format(java.util.Locale.ROOT, number), Box.derive(shared, spoken, "key".toByteArray()))
        }
    }

    companion object {
        private const val PATH = "/b/near"
        private const val PORT = 8462
        private val GROUP = InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 84, 61))
        private val CALL = """{"bleep": 1, "kind": "phone"}""".toByteArray()
        private const val CALL_MS = 2000L
        private const val HEARD_NS = 9_000_000_000L
        private const val ASK_MS = 120_000L
        private val WHY = setOf("busy", "wrong", "gone")

        /** What came in from the network, if it is a computer that says where to ask it. */
        internal fun read(raw: ByteArray, from: String): NearComputer? = runCatching {
            val told = Line.json.decodeFromString<JsonObject>(raw.decodeToString())
            val port = told["port"]?.jsonPrimitive?.intOrNull ?: return null
            if (told["bleep"]?.jsonPrimitive?.intOrNull != 1 || port !in 1..65535) return null
            NearComputer(told.word("name").filterNot(Char::isISOControl).trim().take(60).ifEmpty { "Computer" }, told.word("platform").take(20), "http://$from:$port")
        }.getOrNull()

        internal fun proof(key: ByteArray, word: String): String = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(word.toByteArray()).hex()
        }

        internal fun unseal(key: ByteArray, sealed: String): JsonObject {
            val raw = sealed.bytes()
            val clear = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw, 0, 12))
                doFinal(raw, 12, raw.size - 12)
            }
            return Line.json.decodeFromString(clear.decodeToString())
        }

        private fun JsonObject.word(name: String) = this[name]?.jsonPrimitive?.contentOrNull.orEmpty()

        internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

        internal fun String.bytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        private fun java.io.InputStream.readNBytesAtMost(most: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val piece = ByteArray(2048)
            while (out.size() < most) {
                val count = read(piece, 0, minOf(piece.size, most - out.size()))
                if (count < 0) break
                out.write(piece, 0, count)
            }
            return out.toByteArray()
        }
    }
}

/**
 * X25519 (RFC 7748). Android itself has it from version 13 on only. Every key here is used for one single
 * agreement and then gone, so how long the sum takes tells nobody anything.
 */
internal object Curve {
    private val P = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
    private val A24 = BigInteger.valueOf(121_665)
    private val NINE = ByteArray(32).also { it[0] = 9 }

    fun public(secret: ByteArray) = times(secret, NINE)

    fun times(secret: ByteArray, point: ByteArray): ByteArray {
        require(secret.size == 32 && point.size == 32)
        val k = secret.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = (k[31].toInt() and 127 or 64).toByte()
        val u = BigInteger(1, point.reversedArray().also { it[0] = (it[0].toInt() and 127).toByte() }).mod(P)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swapped = false
        for (at in 254 downTo 0) {
            val bit = k[at / 8].toInt() shr (at % 8) and 1 == 1
            if (bit != swapped) {
                x2 = x3.also { x3 = x2 }
                z2 = z3.also { z3 = z2 }
                swapped = bit
            }
            val a = (x2 + z2).mod(P)
            val aa = (a * a).mod(P)
            val b = (x2 - z2).mod(P)
            val bb = (b * b).mod(P)
            val e = (aa - bb).mod(P)
            val da = ((x3 - z3) * a).mod(P)
            val cb = ((x3 + z3) * b).mod(P)
            x3 = (da + cb).pow(2).mod(P)
            z3 = (u * (da - cb).pow(2)).mod(P)
            x2 = (aa * bb).mod(P)
            z2 = (e * (aa + A24 * e)).mod(P)
        }
        if (swapped) {
            x2 = x3
            z2 = z3
        }
        val out = (x2 * z2.modPow(P - BigInteger.TWO, P)).mod(P)
        // Only somebody who wants the shared secret to be known sends a point that leads here.
        if (out.signum() == 0) throw IOException("bad key")
        val big = out.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
        return ByteArray(32).also { big.reversedArray().copyInto(it) }
    }
}
