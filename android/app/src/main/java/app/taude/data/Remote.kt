// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import app.taude.cloud.Cloud
import app.taude.cloud.Signer
import app.taude.cloud.Way
import app.taude.line.Answer
import app.taude.line.DeviceKey
import app.taude.line.Line
import app.taude.line.NotLinked
import app.taude.line.NotReached
import app.taude.line.Refused
import app.taude.nav.Place
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Whether the computer answers. [REFUSED] means that it does, and that the answer is no. */
enum class Reach { LOOKING, HERE, AWAY, REFUSED, UNLINKED }

const val YOURS = "your computer"

/** What the machine that does the work is called in a sentence. One far away has nothing to do with "your computer". */
fun workerOf(source: Remote?, first: Boolean = false) = source?.takeIf { it.way != null }?.computer?.value?.name ?: if (first) "Your computer" else YOURS

/**
 * One linked computer: its chats, live, and everything the phone can ask of it. What was seen last stays
 * readable when the computer is off.
 */
class Remote(
    computer: Computer,
    private val files: Store,
    /** Counts up when the phone's network changes or the app comes to the front: a good moment to try again. */
    private val nudges: StateFlow<Int>,
    /** Whether somebody is looking: then a lost line is noticed and mended in seconds, and otherwise the phone may sleep. */
    private val inFront: () -> Boolean = { true },
    private val signer: Signer? = null,
    private val cloud: Cloud? = null,
    private val onChanged: (Computer) -> Unit,
) : Source {
    val id = computer.id
    override val key get() = id
    private val saved = MutableStateFlow(computer)
    val computer = saved.asStateFlow()

    /** How to get to a machine that only has SSH. */
    val way: Way? = computer.berth?.let { berth -> if (signer == null || cloud == null) null else Way(id, berth, signer, cloud) { now -> change { it.copy(berth = now) } } }

    val line = Line(DeviceKey(id.hexBytes(), Base64.getUrlDecoder().decode(computer.key)), computer.addresses, road = way).also { it.note = computer.note; it.direct = computer.direct }

    private val shownHome = MutableStateFlow(files.get<Home>("home-$id") ?: Home())
    override val home = shownHome.asStateFlow()

    private val shownReach = MutableStateFlow(Reach.LOOKING)
    override val reach = shownReach.asStateFlow()

    /** What the computer says when it answers and still does not let this phone in. */
    private val shownTrouble = MutableStateFlow("")
    val trouble = shownTrouble.asStateFlow()

    /** Counts up each time a lost line works again. */
    private val mended = MutableStateFlow(0)

    private val shownMe = MutableStateFlow<Me?>(null)
    val me = shownMe.asStateFlow()

    private val shownModels = MutableStateFlow(files.get<Models>("models-$id") ?: Models())
    override val models = shownModels.asStateFlow()

    private val shownClip = MutableStateFlow<FarClip?>(null)

    /** Its clipboard. Null while it is not known, when it has none, and when this phone may not use it. */
    val clip = shownClip.asStateFlow()

    /** How the computer did when it was last asked. It keeps the place on the page until new values come. */
    var lastMachine: Machine? = files.get<Machine>("machine-$id")
        private set

    fun keepMachine(now: Machine) {
        lastMachine = now
        files.put("machine-$id", now)
    }

    private val talks = object : LinkedHashMap<String, MutableStateFlow<Talk>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, MutableStateFlow<Talk>>) =
            size > 24 && eldest.value.subscriptionCount.value == 0
    }

    override val mayWrite get() = saved.value.level != "watch"
    override val mayAll get() = saved.value.level == "full"

    // --- Watching ------------------------------------------------------------------------------------

    /** Follows the list for as long as the caller wants it, through every loss of connection. */
    override suspend fun watchHome() = keepAsking("list") { heard ->
        refreshMe()
        // The models may take a while on a computer that just started; the chats do not wait for them.
        coroutineScope { launch { lookForModels() }; followHome(heard) }
    }

    private suspend fun followHome(heard: () -> Unit) {
        var kept = System.currentTimeMillis()
        shownClip.value = null
        line.follow("/api/linked/live", beat()).collect { text ->
            heard()
            clipIn(text)?.let { shownClip.value = it; return@collect }
            val before = shownHome.value.model
            val now = shownHome.updateAndGet { it.take(text) }.model
            if (now != before) {
                shownMe.update { it?.copy(model = now) }
                if (now?.id != before?.id) lookForModels()
            }
            if (System.currentTimeMillis() - kept > KEEP_EVERY_MS) {
                kept = System.currentTimeMillis()
                keepHome()
            }
        }
    }

    private suspend fun lookForModels() {
        try {
            refreshModels()
        } catch (_: Refused) {
            // The list is worth following without them.
        }
    }

    fun keepHome() = files.put("home-$id", shownHome.value)

    override fun talk(thread: String): StateFlow<Talk> = talkState(thread).asStateFlow()

    private fun talkState(thread: String): MutableStateFlow<Talk> = synchronized(talks) {
        talks.getOrPut(thread) { MutableStateFlow((if (Place.isPrivate(thread)) null else files.get<SavedTalk>("talk-$id-$thread")?.talk()) ?: Talk()) }
    }

    override suspend fun watchTalk(thread: String) {
        val talk = talkState(thread)
        var kept = false
        try {
            keepAsking("chat", until = { talk.value.deleted }, ends = { it.status == 404 }) { heard ->
                line.follow("/api/linked/threads/${thread.inPath()}/live", beat()).collect { text ->
                    heard()
                    val before = talk.value
                    val now = before.take(text)
                    talk.value = now
                    // Not only when the page closes: an empty battery says no goodbye.
                    if (!kept || before.run != null && now.run == null) kept = keep(thread, now)
                }
            }
        } catch (gone: Refused) {
            if (gone.status == 404) talk.update { it.copy(deleted = true, run = null) } else throw gone
        } finally {
            val now = talk.value
            if (now.deleted) files.delete("talk-$id-$thread") else keep(thread, now)
        }
    }

    /** For reading while the computer is off. Whether there was something to keep. */
    private fun keep(thread: String, talk: Talk): Boolean {
        if (talk.head == null || Place.isPrivate(thread)) return false
        runCatching { files.put("talk-$id-$thread", SavedTalk(talk)) }
        return true
    }

    private fun beat() = if (inFront()) 4 else 15

    /** [ends] says which no is final. After any other the computer is asked again, more and more seldom. */
    private suspend fun keepAsking(
        what: String, until: () -> Boolean = { false }, ends: (Refused) -> Boolean = { false }, follow: suspend (heard: () -> Unit) -> Unit,
    ) = withContext(Dispatchers.Default) {
        var wait = FIRST_WAIT_MS
        var cuts = 0
        var steps = 0
        var stepped = 0L
        while (!until()) {
            val nudge = nudges.value
            var open = false
            try {
                follow {
                    if (!open) note { "$what: open" }
                    open = true
                    wait = FIRST_WAIT_MS
                    cuts = 0
                    if (shownReach.value != Reach.HERE) here()
                }
            } catch (gone: CancellationException) {
                throw gone
            } catch (_: NotLinked) {
                shownReach.value = Reach.UNLINKED
                return@withContext
            } catch (_: OutOfStep) {
                // Once is nothing. A list that never fits must not be asked for without a pause.
                val now = System.currentTimeMillis()
                steps = if (now - stepped > 60_000) 1 else steps + 1
                stepped = now
                if (steps < 3) continue
            } catch (no: Refused) {
                if (ends(no)) throw no
                note { "$what: refused, ${no.status} ${no.code}" }
                refused(no.message)
            } catch (odd: IllegalArgumentException) {
                // Something this app cannot read. The next version of either side may.
                strange("$what is not what was expected", odd)
                refused(ODD)
            } catch (gone: NotReached) {
                note { "$what: ${if (open) "cut" else "no way through"}, next try within $wait ms" }
                // A line that was open a moment ago gets one quiet try before anybody is told.
                if (++cuts > 1 || shownReach.value != Reach.HERE) lost(gone)
            }
            if (until()) return@withContext
            // The list and the open chat each follow on their own. When one of them gets through, the other goes at once.
            val before = mended.value
            withTimeoutOrNull(wait) { merge(nudges.filter { it != nudge }, mended.filter { it != before }).first() }
            wait = min(wait * 2, if (inFront()) LONGEST_WAIT_IN_FRONT_MS else LONGEST_WAIT_MS)
        }
    }

    private inline fun note(words: () -> String) {
        if (app.taude.BuildConfig.DEBUG) runCatching { android.util.Log.i("taude", words()) }
    }

    fun strange(words: String, why: Throwable) {
        if (app.taude.BuildConfig.DEBUG) runCatching { android.util.Log.w("taude", words, why) }
    }

    private fun lost(why: NotReached) {
        shownReach.value = Reach.AWAY
        strange("lost", why)
    }

    private fun refused(why: String?) {
        shownTrouble.value = why.orEmpty()
        shownReach.value = Reach.REFUSED
    }

    private fun here() {
        if (shownReach.value != Reach.HERE) mended.update { it + 1 }
        shownReach.value = Reach.HERE
        change { it.copy(seenAt = System.currentTimeMillis()) }
    }

    private fun change(to: (Computer) -> Computer) {
        val next = saved.updateAndGetChanged(to) ?: return
        line.addresses = next.addresses
        line.note = next.note
        line.direct = next.direct
        onChanged(next)
    }

    suspend fun refreshMe(): Me {
        val me = ask<Me>("GET", "/api/linked/me", patience = 6)
        shownMe.value = me
        change {
            it.copy(
                name = me.computer.ifBlank { it.name },
                addresses = if (it.berth != null) emptyList() else me.addresses.ifEmpty { it.addresses },
                level = me.device.level,
                note = me.note,
                direct = me.direct,
                seenAt = System.currentTimeMillis(),
            )
        }
        return me
    }

    override suspend fun refreshModels(): Models = ask<Models>("GET", "/api/linked/models").copy(known = true).also {
        shownModels.value = it
        shownMe.update { me -> me?.copy(model = it.now) }
        files.put("models-$id", it)
    }

    // --- Asking --------------------------------------------------------------------------------------

    // The message carries its own id, so the computer takes it once even when it arrives twice.
    override suspend fun send(turn: Turn): Started = ask("POST", "/api/linked/turn", Line.json.encodeToString(turn), again = true, patience = SOON)

    override suspend fun retry(thread: String, question: String, run: String, model: String?, effort: String?): Started =
        ask("POST", "/api/linked/threads/${thread.inPath()}/retry", body {
            put("messageId", question)
            put("runId", run)
            model?.let { put("model", it) }
            effort?.let { put("effort", it) }
        })

    override suspend fun stop(thread: String, run: String) {
        call("POST", "/api/linked/stop", body { put("runId", run) }, patience = SOON)
    }

    override suspend fun answer(ask: String, allow: Boolean) {
        call("POST", "/api/linked/approve", body { put("id", ask); put("decision", if (allow) "allow" else "deny") }, again = true, patience = SOON)
    }

    override suspend fun change(thread: String, to: JsonObject) {
        call("PATCH", "/api/linked/threads/${thread.inPath()}", to.toString())
    }

    override suspend fun delete(thread: String) {
        call("DELETE", "/api/linked/threads/${thread.inPath()}")
        shownHome.update { home -> home.copy(threads = home.threads.filter { it.id != thread }) }
    }

    override suspend fun older(thread: String) {
        val talk = talkState(thread)
        val first = talk.value.messages.firstOrNull() ?: return
        val page = ask<Older>("GET", "/api/linked/threads/${thread.inPath()}/older?before=${first.id.inQuery()}")
        talk.update { now ->
            val known = now.messages.mapTo(HashSet()) { it.id }
            now.copy(messages = page.messages.filter { it.id !in known } + now.messages, more = page.more)
        }
    }

    override suspend fun whole(thread: String, message: String, step: String): WholeStep =
        ask("GET", "/api/linked/threads/${thread.inPath()}/messages/${message.inPath()}/whole?step=${step.inQuery()}")

    override suspend fun search(words: String): List<Found> = ask<FoundList>("GET", "/api/linked/search?q=${words.inQuery()}").found

    override suspend fun sendNow(thread: String, ids: List<String>?) {
        call("POST", "/api/linked/threads/${thread.inPath()}/queue/send", body {
            ids?.let { put("ids", JsonArray(it.map(::JsonPrimitive))) }
        })
    }

    override suspend fun takeBack(thread: String, item: String): Turn =
        ask("DELETE", "/api/linked/threads/${thread.inPath()}/queue/${item.inPath()}")

    override suspend fun fork(thread: String, message: String): Forked =
        ask("POST", "/api/linked/threads/${thread.inPath()}/fork", body { put("messageId", message); put("newThreadId", java.util.UUID.randomUUID().toString()) })

    override suspend fun lookBack(thread: String, message: String): LookedBack = ask("POST", "/api/linked/threads/${thread.inPath()}/rewind", body { put("messageId", message) }, again = true)

    override suspend fun rewindFiles(thread: String, message: String?, undoTurn: String?): LookedBack =
        ask("POST", "/api/linked/threads/${thread.inPath()}/rewind/files", body { if (message != null) put("messageId", message); if (undoTurn != null) put("undoTurn", undoTurn) })

    /** Every screen the chat is on shows it. */
    override suspend fun pin(thread: String, message: String, on: Boolean) {
        call("PUT", "/api/linked/threads/${thread.inPath()}/pins", body { put("messageId", message); put("pinned", on) })
    }

    override suspend fun archived(): List<Row> = ask<Home>("GET", "/api/linked/home?archived=true").threads
    override suspend fun picture(src: String): ByteArray = bytes(src).body

    override suspend fun keep(thread: String): Forked = ask("POST", "/api/linked/threads/${thread.inPath()}/keep")

    suspend fun readClip(): FarText = ask<FarText>("GET", "/api/linked/clipboard").also { now -> shownClip.update { it?.copy(mark = now.mark) } }

    /** Returns the mark it has there now. */
    suspend fun writeClip(text: String): Long? =
        ask<FarText>("PUT", "/api/linked/clipboard", body { put("text", text) }).mark.also { now -> shownClip.update { it?.copy(mark = now) } }

    suspend fun load(model: String): Me = ask<Me>("POST", "/api/linked/load", body { put("model", model) }).also { shownMe.value = it }
    suspend fun unload(): Me = ask<Me>("POST", "/api/linked/unload").also { shownMe.value = it }

    suspend fun hear(sound: ByteArray, type: String): String =
        call("POST", "/api/linked/voice", sound, mapOf("content-type" to type)).let {
            Line.json.decodeFromString<JsonObject>(it.text)["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }

    private var voicesSeen: Pair<Long, List<NaturalVoice>>? = null

    /** The natural voices the computer has downloaded. They rarely change, so they are not asked for before every sentence. */
    suspend fun voices(fresh: Boolean = false): List<NaturalVoice> {
        voicesSeen?.takeIf { !fresh && System.currentTimeMillis() - it.first < VOICES_MS }?.let { return it.second }
        return ask<NaturalVoices>("GET", "/api/linked/voices").voices.also { voicesSeen = System.currentTimeMillis() to it }
    }

    /** [text] as a sound file, read by one of those voices. */
    suspend fun read(text: String, voice: String?, language: String?): ByteArray =
        call("POST", "/api/linked/speak", body { put("text", text); put("voice", voice); put("language", language) }, again = true, patience = SOON * 2).body

    suspend fun bytes(path: String): Answer = call("GET", path)

    suspend fun unlink() {
        runCatching { call("DELETE", "/api/linked/me") }
        forget()
    }

    fun forget() {
        files.delete("home-$id")
        files.delete("models-$id")
        files.delete("machine-$id")
        files.delete("clip-$id")
        files.deleteAll("talk-$id-")
    }

    suspend inline fun <reified T> ask(method: String, path: String, body: String = "", again: Boolean = method == "GET", patience: Int = usual(method)): T =
        try {
            Line.json.decodeFromString<T>(call(method, path, body, again, patience).text)
        } catch (odd: kotlinx.serialization.SerializationException) {
            // Never shown with what was in it: it may be somebody's chat.
            strange("$path is not what was expected", odd)
            throw Refused(0, "odd", ODD)
        }

    suspend fun call(method: String, path: String, body: String = "", again: Boolean = method == "GET", patience: Int = usual(method)): Answer =
        call(method, path, body.toByteArray(), emptyMap(), again, patience)

    fun usual(method: String) = if (method == "GET") 20 else 0

    private suspend fun call(method: String, path: String, body: ByteArray, headers: Map<String, String>, again: Boolean = method == "GET", patience: Int = usual(method)): Answer =
        watched("$method $path") { line.ask(method, path, body, headers, again, patience) }

    /** A file as it comes, straight to the disk: a long video never fits into memory. */
    suspend fun fetch(path: String, to: java.io.File, onSize: (Long) -> Unit = {}) = watched("GET $path") {
        java.io.FileOutputStream(to).use { out ->
            var size = 0L
            // The line takes every trouble for its own. A full phone is not a computer that is gone.
            var full: IOException? = null
            try {
                line.fetch(path) { data ->
                    try { out.write(data) } catch (no: IOException) { full = no; throw no }
                    size += data.size
                    onSize(size)
                }
            } catch (gone: NotReached) {
                throw full?.let { IOException("This phone could not store the file. It may be full.", it) } ?: gone
            }
        }
    }

    /** What became of a question also tells whether the computer is there. */
    private suspend fun <T> watched(what: String, ask: suspend () -> T): T = try {
        ask().also { if (shownReach.value != Reach.HERE) here() }
    } catch (gone: NotReached) {
        // One question that was cut off does not mean the computer is gone.
        if (!gone.there) lost(gone)
        throw gone
    } catch (gone: NotLinked) {
        shownReach.value = Reach.UNLINKED
        throw gone
    } catch (other: Exception) {
        if (other !is CancellationException) strange(what, other)
        throw other
    }

    companion object {
        const val ODD = "Unexpected response. One of the two versions may be outdated."
        private const val FIRST_WAIT_MS = 700L
        private const val LONGEST_WAIT_MS = 20_000L
        private const val LONGEST_WAIT_IN_FRONT_MS = 1_500L
        private const val KEEP_EVERY_MS = 30_000L
        /** Seconds for what the computer answers at once. */
        private const val SOON = 12
        private const val VOICES_MS = 300_000L
    }
}

@kotlinx.serialization.Serializable
private data class Older(val messages: List<Message> = emptyList(), val more: Boolean = false)

@kotlinx.serialization.Serializable
data class WholeStep(val args: JsonObject = NO_ARGS, val out: String? = null)

@kotlinx.serialization.Serializable
data class Forked(val threadId: String, val title: String = "")

@kotlinx.serialization.Serializable
data class Found(val id: String, val title: String = "", val at: Long = 0, val line: String = "", val messageId: String? = null)

@kotlinx.serialization.Serializable
private data class FoundList(val found: List<Found> = emptyList())

/** The end of a chat, for reading while the computer is off. */
@kotlinx.serialization.Serializable
private data class SavedTalk(val head: ThreadHead?, val messages: List<Message>, val more: Boolean) {
    constructor(talk: Talk) : this(talk.head, talk.messages.takeLast(KEPT), talk.more || talk.messages.size > KEPT)

    fun talk() = Talk(head, messages.map { if (it.running) it.copy(running = false, run = null) else it }, more)
}

private const val KEPT = 40

fun body(fill: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String = buildJsonObject(fill).toString()

fun String.inPath(): String = URLEncoder.encode(this, "UTF-8").replace("+", "%20")
fun String.inQuery(): String = inPath()

fun String.hexBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private inline fun <T> MutableStateFlow<T>.updateAndGetChanged(change: (T) -> T): T? {
    while (true) {
        val before = value
        val after = change(before)
        if (after == before) return null
        if (compareAndSet(before, after)) return after
    }
}
