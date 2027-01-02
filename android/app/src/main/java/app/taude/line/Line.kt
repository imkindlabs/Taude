// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.line

import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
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
    IOException(if (there) "The connection was interrupted. Try again." else "The computer can't be reached", cause)

/** The computer answered, but does not know this phone: it was removed there. */
class NotLinked : IOException("This phone is no longer linked")

class Answer(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
    val text get() = body.decodeToString()
}

/** A way to a computer that has no address to call: [open] makes it, or says that it still works. */
fun interface Road {
    /** Where the computer's door is, or null. [opens] tries one. A [Refused] says what its owner can do about it. */
    suspend fun open(opens: suspend (String) -> Boolean): String?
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
    private val noteServers: List<String> = Note.SERVERS,
    /** Goes instead of all addresses. */
    private val road: Road? = null,
    private val doors: Doors = Doors { Direct.shared.door(it) },
) {
    /** Where the computer leaves notes for this phone while it can be reached from anywhere, see [Note]. */
    @Volatile
    var note = ""

    /** What the computer is called by over the [Direct] line, or nothing. */
    @Volatile
    var direct = ""

    /** The address on this phone that the direct line came out at. */
    @Volatile
    private var door: String? = null

    @Volatile
    private var notedAt = 0L

    @Volatile
    var addresses: List<String> = addresses
        set(value) {
            field = value
            if (best !in value && best != door) best = null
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

    /** What the computer hands out, piece by piece to [onData] and never whole in memory. A file may take as long as it needs, but not stand still. */
    suspend fun fetch(path: String, onData: suspend (ByteArray) -> Unit) = withContext(Dispatchers.IO) {
        var status = 0
        val wrong = java.io.ByteArrayOutputStream()
        exchange("GET", path, NOTHING, emptyMap(), silence = 30, mayRepeat = true, { s, _ -> status = s }) { data -> if (status in 200..299) onData(data) else wrong.write(data) }
        if (status !in 200..299) throw refusal(status, wrong.toString("UTF-8"))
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

    /**
     * A visit to a website on the computer: [first] is what the phone's browser says, and [onData] gets what comes
     * back for as long as the website keeps the connection. The computer speaks at least every quarter of a minute.
     */
    suspend fun visit(path: String, first: ByteArray, onOpen: () -> Unit, onData: suspend (ByteArray) -> Unit) = withContext(Dispatchers.IO) {
        val pieces = Pieces()
        val wrong = java.io.ByteArrayOutputStream()
        var status = 0
        exchange("POST", path, first, emptyMap(), silence = 35, mayRepeat = false, { s, _ -> status = s }, visits) { data ->
            if (status != 200) wrong.write(data)
            else for (piece in pieces.feed(data)) if (piece.isEmpty()) onOpen() else onData(piece)
        }
        if (status != 200) throw refusal(status, wrong.toString("UTF-8"))
    }

    suspend fun say(path: String, more: ByteArray) = withContext(Dispatchers.IO) {
        var status = 0
        exchange("POST", path, more, emptyMap(), silence = 35, mayRepeat = false, { s, _ -> status = s }, visits) {}
        if (status !in 200..299) throw refusal(status, "")
    }

    private suspend fun exchange(
        method: String,
        path: String,
        body: ByteArray,
        headers: Map<String, String>,
        silence: Int,
        mayRepeat: Boolean,
        onHead: suspend (Int, Map<String, String>) -> Unit,
        over: OkHttpClient = http,
        onData: suspend (ByteArray) -> Unit,
    ) {
        repeat(2) { turn ->
            val place = best ?: find() ?: throw NotReached()
            val salt = Box.randomBytes(Box.SALT_BYTES)
            var asked: Call? = null
            val response = try {
                call(place, Sealed(who, salt, head(method, path, headers), body), silence, over) { asked = it }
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
            // Reading waits for the computer's next word. Who leaves meanwhile does not wait for it.
            val leaves = currentCoroutineContext().job.onLeaving { asked?.cancel() }
            try { response.use {
                if (it.code == 404) throw NotLinked()
                if (it.code != 200) {
                    best = null
                    throw NotReached()
                }
                again = !read(it, salt, onHead, onData)
            } } finally { leaves.dispose() }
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

    private suspend fun find(): String? {
        if (road != null) return road.open(::opens).also { best = it }
        first(if (direct.isEmpty()) addresses else addresses + direct)?.let { return it }
        // Nobody there. It may have restarted, and then only its last note knows where it is.
        val moved = noted().filter { it !in addresses }
        val place = first(moved) ?: return null
        addresses = moved + addresses
        best = place
        return place
    }

    private suspend fun noted(): List<String> = coroutineScope {
        val now = System.nanoTime() / 1_000_000
        if (note.isEmpty() || notedAt != 0L && now - notedAt < NOTE_AGAIN_MS) return@coroutineScope emptyList()
        notedAt = now
        val patient = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
        noteServers.map { server ->
            async(Dispatchers.IO) {
                try {
                    patient.newCall(Request.Builder().url("$server/$note").build()).await().use {
                        if (it.code == 200) Note.read(who.key, it.peekBody(4096).bytes()) else null
                    }
                } catch (_: IOException) {
                    null
                }
            }
        }.awaitAll().filterNotNull().maxByOrNull { it.first }?.second.orEmpty()
    }

    /** The first of [places] that opens a connection, near ones first. Nothing is asked of it yet. */
    private suspend fun first(places: List<String>): String? = coroutineScope {
        val found = Channel<String?>(Channel.UNLIMITED)
        val looks = places.mapIndexed { i, place ->
            launch(Dispatchers.IO) {
                // At home the home address wins, and elsewhere the direct line before the tunnel.
                val away = place.startsWith(Direct.SCHEME)
                if (places.size > 1) delay(if (away) 300 else if (!place.startsWith("https:")) 0 else if (direct.isEmpty()) 400 else 3_000)
                val at = if (away) doors.door(place)?.also { door = it } else place
                found.send(at?.takeIf { opens(it) })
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

    private suspend fun call(place: String, sealed: Sealed?, silence: Int, over: OkHttpClient = http, onCall: (Call) -> Unit = {}): Response {
        val request = Request.Builder().url(place + PATH).post(sealed ?: Empty).build()
        val client = if (silence > 0) over.newBuilder().readTimeout(silence.toLong(), TimeUnit.SECONDS).build() else over
        return client.newCall(request).also(onCall).await()
    }

    private fun refusal(status: Int, text: String): Refused {
        val told = runCatching { json.decodeFromString<JsonObject>(text) }.getOrNull()
        val detail = told?.get("detail")
        val inner = (detail as? JsonObject) ?: told
        fun word(name: String) = runCatching { inner?.get(name)?.jsonPrimitive?.contentOrNull }.getOrNull()
        val said = word("message") ?: runCatching { detail?.jsonPrimitive?.contentOrNull }.getOrNull()
        return Refused(status, word("code") ?: "failed", said ?: "The computer couldn't complete the request ($status).")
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
        private const val NOTE_AGAIN_MS = 45_000L
        val PORTS = intArrayOf(8461, 18461, 28461)
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }
        private val NOTHING = ByteArray(0)
        private val BYTES = "application/octet-stream".toMediaType()

        /** A page opens many connections and keeps some: they must not stand in the way of the chats. */
        private val visits: OkHttpClient by lazy {
            client.newBuilder()
                .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 128; maxRequestsPerHost = 128 })
                .connectionPool(ConnectionPool(12, 50, TimeUnit.SECONDS))
                .build()
        }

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

/** Runs [act] as soon as the job is told to stop, not only when it has. */
@OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
internal fun kotlinx.coroutines.Job.onLeaving(act: () -> Unit) = invokeOnCompletion(onCancelling = true, invokeImmediately = true) { if (it != null) act() }

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, late, _ -> late.close() }
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
    })
}
