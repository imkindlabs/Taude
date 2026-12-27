// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.line

import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink

/** The computer answered, and the answer was no. [code] is a word the app can act on. */
class Refused(val status: Int, val code: String, message: String) : IOException(message)

/**
 * No address of the computer answered: it is off, asleep or somewhere else. With [there] it does answer,
 * and only this one question was cut off on its way.
 */
class NotReached(cause: Throwable? = null, val there: Boolean = false) :
    IOException(if (there) "That was cut off on its way. Try again." else "The computer can't be reached", cause)

/** The computer answered, but does not know this phone: it was removed there. */
class NotLinked : IOException("This phone is no longer linked")

class Answer(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
    val text get() = body.decodeToString()
}

/**
 * One linked computer over the sealed line. It remembers which of the computer's addresses answered last
 * and asks the others when that one stops.
 */
class Line(
    private val who: DeviceKey,
    addresses: List<String>,
    private val http: OkHttpClient = client,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var addresses: List<String> = addresses
        set(value) {
            field = value
            if (best !in value) best = null
        }

    @Volatile
    var best: String? = null
        private set

    /** How far this phone's clock is from the computer's; it learns it when the computer says so. */
    @Volatile
    private var skew = 0L

    /**
     * [again] is for a question the computer takes only once however often it comes, such as a message with its own id.
     * After [patience] seconds of silence the line counts as dead; 0 is for what may take its time, such as starting a model.
     */
    suspend fun ask(
        method: String, path: String, body: ByteArray = NOTHING, headers: Map<String, String> = emptyMap(), again: Boolean = method == "GET",
        patience: Int = if (method == "GET") 20 else 0,
    ): Answer = withContext(Dispatchers.IO) {
        var status = 0
        var told = emptyMap<String, String>()
        val out = java.io.ByteArrayOutputStream()
        exchange(method, path, body, headers, silence = patience, again, { s, h -> status = s; told = h }) { out.write(it) }
        val answer = Answer(status, told, out.toByteArray())
        if (status !in 200..299 && status != 304) throw refusal(status, answer.text)
        answer
    }

    /**
     * The lines of a live answer as they arrive. It ends with an exception when the line is cut. The computer
     * speaks at least every [beat] seconds, so a longer silence means that it is gone.
     */
    fun follow(path: String, beat: Int = 15): Flow<String> = flow {
        val held = java.io.ByteArrayOutputStream()
        val lines = ArrayDeque<String>()
        exchange("GET", "$path?beat=$beat", NOTHING, emptyMap(), silence = beat * 2 + 3, mayRepeat = true, { status, _ -> if (status !in 200..299) throw refusal(status, "") }) { data ->
            var from = 0
            for (i in data.indices) {
                if (data[i] != '\n'.code.toByte()) continue
                held.write(data, from, i - from)
                lines += held.toByteArray().decodeToString()
                held.reset()
                from = i + 1
            }
            held.write(data, from, data.size - from)
            while (lines.isNotEmpty()) emit(lines.removeFirst())
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun exchange(
        method: String,
        path: String,
        body: ByteArray,
        headers: Map<String, String>,
        silence: Int,
        mayRepeat: Boolean,
        onHead: suspend (Int, Map<String, String>) -> Unit,
        onData: suspend (ByteArray) -> Unit,
    ) {
        repeat(2) { turn ->
            val place = best ?: find() ?: throw NotReached()
            val salt = Box.randomBytes(Box.SALT_BYTES)
            val response = try {
                call(place, Sealed(who, salt, head(method, path, headers), body), silence)
            } catch (problem: IOException) {
                currentCoroutineContext().ensureActive()
                // It may have moved to another address. Asked again only when nothing can have been done yet.
                best = null
                // The other idle connections are as old as this one, and a phone that slept does not know it.
                http.connectionPool.evictAll()
                if (turn == 0 && (mayRepeat || problem is java.net.ConnectException || problem is java.net.UnknownHostException)) return@repeat
                throw NotReached(problem, there = find() != null)
            }
            var again = false
            response.use {
                if (it.code == 404) throw NotLinked()
                if (it.code != 200) {
                    best = null
                    throw NotReached()
                }
                again = !read(it, salt, onHead, onData)
            }
            if (!again) return
        }
        throw Refused(425, "clock", "This phone's clock is wrong.")
    }

    /** False when the computer said the clock is off: the question was not taken and may be asked again. */
    private suspend fun read(
        response: Response,
        salt: ByteArray,
        onHead: suspend (Int, Map<String, String>) -> Unit,
        onData: suspend (ByteArray) -> Unit,
    ): Boolean {
        val source = response.body.source()
        try {
            val opener = Box.Opener(Box.answerKey(who.key, salt, source.readByteArray(Box.SALT_BYTES.toLong())))
            val buffer = ByteArray(16 * 1024)
            val frames = ArrayDeque<Pair<Int, ByteArray>>()
            var clockSaid: java.io.ByteArrayOutputStream? = null
            while (!opener.ended) {
                val size = source.read(buffer)
                if (size < 0) throw BoxException("cut off")
                opener.feed(buffer, size) { kind, data -> frames += kind to data }
                while (frames.isNotEmpty()) {
                    val (kind, data) = frames.removeFirst()
                    when (kind) {
                        Box.HEAD -> {
                            val head = json.decodeFromString<AnswerHead>(data.decodeToString())
                            if (head.s == 425) clockSaid = java.io.ByteArrayOutputStream() else onHead(head.s, head.h)
                        }
                        Box.DATA -> clockSaid?.write(data) ?: onData(data)
                    }
                }
            }
            val told = clockSaid ?: return true
            val now = json.decodeFromString<JsonObject>(told.toString("UTF-8"))["now"]?.jsonPrimitive?.longOrNull
            skew = (now ?: clock()) - clock()
            return false
        } catch (problem: IOException) {
            currentCoroutineContext().ensureActive()
            if (problem is Refused) throw problem
            // The way that just died is not tried first again: the phone may be on another network by now.
            best = null
            http.connectionPool.evictAll()
            throw NotReached(problem)
        }
    }

    private fun head(method: String, path: String, headers: Map<String, String>): ByteArray {
        val zone = TimeZone.getDefault()
        val all = mapOf("content-type" to "application/json", "x-timezone" to zone.id) + headers
        return json.encodeToString(AskHead(clock() + skew, method, path, all)).toByteArray()
    }

    /** The first address that opens a connection, near ones first. Nothing is asked of it yet. */
    private suspend fun find(): String? = coroutineScope {
        val found = Channel<String?>(Channel.UNLIMITED)
        val places = addresses
        val looks = places.mapIndexed { i, place ->
            launch(Dispatchers.IO) {
                // The tunnel gets a late start, so at home the home address wins.
                if (place.startsWith("https:") && places.size > 1) delay(400)
                found.send(place.takeIf { opens(it) })
            }
        }
        var answer: String? = null
        for (i in looks.indices) {
            answer = found.receive() ?: continue
            break
        }
        looks.forEach { it.cancel() }
        best = answer
        answer
    }

    private suspend fun opens(place: String): Boolean = try {
        // An empty question gets the same 404 a stranger gets, which is all this needs to know.
        call(place, null, 0, http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()).use { it.code == 404 || it.code == 200 }
    } catch (gone: CancellationException) {
        throw gone
    } catch (_: IOException) {
        false
    }

    private suspend fun call(place: String, sealed: Sealed?, silence: Int, over: OkHttpClient = http): Response {
        val request = Request.Builder().url(place + PATH).post(sealed ?: Empty).build()
        val client = if (silence > 0) over.newBuilder().readTimeout(silence.toLong(), TimeUnit.SECONDS).build() else over
        return client.newCall(request).await()
    }

    private fun refusal(status: Int, text: String): Refused {
        val told = runCatching { json.decodeFromString<JsonObject>(text) }.getOrNull()
        val detail = told?.get("detail")
        val inner = (detail as? JsonObject) ?: told
        fun word(name: String) = runCatching { inner?.get(name)?.jsonPrimitive?.contentOrNull }.getOrNull()
        val said = word("message") ?: runCatching { detail?.jsonPrimitive?.contentOrNull }.getOrNull()
        return Refused(status, word("code") ?: "failed", said ?: "The computer could not do that ($status).")
    }

    @Serializable
    private class AskHead(val t: Long, val m: String, val p: String, val h: Map<String, String>)

    @Serializable
    private class AnswerHead(val s: Int, val h: Map<String, String> = emptyMap())

    private class Sealed(
        private val who: DeviceKey,
        private val salt: ByteArray,
        private val head: ByteArray,
        private val body: ByteArray,
    ) : RequestBody() {
        override fun contentType() = BYTES

        // Sealed again for every connection try would repeat a nonce with other bytes; the bytes are the
        // same each time, so it stays one message.
        override fun writeTo(sink: BufferedSink) {
            val sealer = Box.Sealer(Box.askKey(who.key, salt))
            sink.write(Box.askHeader(who.id, salt))
            sink.write(sealer.frame(Box.HEAD, head))
            sealer.data(body) { sink.write(it) }
            sink.write(sealer.frame(Box.END))
        }
    }

    private object Empty : RequestBody() {
        override fun contentType() = BYTES
        override fun contentLength() = 0L
        override fun writeTo(sink: BufferedSink) = Unit
    }

    companion object {
        const val PATH = "/b/1"
        val PORTS = intArrayOf(8461, 18461, 28461)
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }
        private val NOTHING = ByteArray(0)
        private val BYTES = "application/octet-stream".toMediaType()

        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                // A question must reach the computer once at most; Line decides what is asked again.
                .retryOnConnectionFailure(false)
                // Shorter than the computer keeps them, so a question never goes out on one it just closed.
                .connectionPool(ConnectionPool(5, 50, TimeUnit.SECONDS))
                .followRedirects(false)
                .build()
        }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, late, _ -> late.close() }
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
    })
}
