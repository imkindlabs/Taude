// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import app.taude.line.Line
import app.taude.line.Refused
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** One message of a chat as a model is told it. */
class Word(val role: String, val text: String, val pictures: List<Look> = emptyList()) {
    companion object {
        const val USER = "user"
        const val MODEL = "assistant"
        const val RULES = "system"
    }
}

class Look(val type: String, val data: ByteArray)

/** What a model says while it answers. */
sealed interface Said {
    data class Words(val text: String) : Said
    data class Thought(val text: String) : Said
    /** It reads the chat before it can answer, so far by this many percent. */
    data class Reading(val share: Int) : Said
    /** Something has to happen first, such as "start": the model is loaded, or "turn": it still answers another chat. */
    data class Wait(val what: String) : Said
    data class End(val reason: String? = null, val read: Long? = null, val made: Long? = null, val tps: Double? = null) : Said

    companion object {
        /** It ran out of room before it was done. */
        const val LENGTH = "length"
    }
}

/** What to ask for besides the words. [efforts] are the levels this model takes; [effort] is null when nobody chose one. */
class How(
    val model: String,
    val effort: String? = null,
    val efforts: List<String> = emptyList(),
    /** The longest answer it may give, where one has to be named. */
    val most: Int? = null,
    /** An older model of Anthropic's: it thinks with a fixed number of tokens instead of a level. */
    val budget: Boolean = false,
    /** Whether to think is a field of its own beside the level, as DeepSeek and Z.ai have it. */
    val switch: Boolean = false,
    /** Fields only this server knows. */
    val extra: JsonObject = JsonObject(emptyMap()),
)

/** The way one kind of server is spoken to. */
interface Wire {
    fun ask(words: List<Word>, how: How): Flow<Said>
}

/**
 * The form OpenAI began and nearly everybody took over: other companies, routers, programs on one's own PC,
 * and the engine on this phone.
 */
class ChatWire(private val net: OkHttpClient, private val base: String, private val key: String?, private val who: String, private val headers: Map<String, String> = emptyMap()) : Wire {
    override fun ask(words: List<Word>, how: How): Flow<Said> = callbackFlow {
        val left = HashSet<String>()
        val split = ThinkSplit()
        val asking = launch(Dispatchers.IO) {
            try {
                while (true) {
                    val request = Request.Builder().url("$base/chat/completions").headers(key, headers).post(body(words, how, left).toString().toRequestBody(JSON)).build()
                    try {
                        var end = Said.End()
                        var ended = false
                        val whole = stream(net, request, who) { data ->
                            end = read(data, end, split) { send(it) }
                            if (end.reason != null) ended = true
                        }
                        split.rest().forEach { send(it) }
                        if (!ended && !whole) throw IOException("$who stopped responding before the answer was finished.")
                        send(end)
                        break
                    } catch (no: Refused) {
                        // An older or stricter server refuses a field it does not know, and names it. It is asked again without.
                        val field = if (no.status == 400 || no.status == 422) OPTIONAL.firstOrNull { it !in left && it in no.message.orEmpty() } else null
                        left += field ?: throw no
                    }
                }
                close()
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                close(no)
            }
        }
        awaitClose { asking.cancel() }
    }

    private fun body(words: List<Word>, how: How, left: Set<String>) = buildJsonObject {
        put("model", how.model)
        put("stream", true)
        if ("stream_options" !in left) putJsonObject("stream_options") { put("include_usage", true) }
        if (how.effort != null && how.effort in how.efforts) {
            val on = how.effort != "off"
            if (how.switch && "thinking" !in left) putJsonObject("thinking") { put("type", if (on) "enabled" else "disabled") }
            if ((on || !how.switch) && "reasoning_effort" !in left) put("reasoning_effort", if (on) how.effort else "none")
        }
        how.extra.forEach { (name, value) -> put(name, value) }
        putJsonArray("messages") {
            words.forEach { word ->
                addJsonObject {
                    put("role", word.role)
                    if (word.pictures.isEmpty()) put("content", word.text)
                    else putJsonArray("content") {
                        word.pictures.forEach { look ->
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:${look.type};base64,${Base64.getEncoder().encodeToString(look.data)}") }
                            }
                        }
                        if (word.text.isNotEmpty()) addJsonObject { put("type", "text"); put("text", word.text) }
                    }
                }
            }
        }
    }

    private suspend fun read(data: JsonObject, before: Said.End, split: ThinkSplit, say: suspend (Said) -> Unit): Said.End {
        (data["error"] as? JsonObject)?.let { throw Refused(0, it.word("code").orEmpty(), it.word("message") ?: "$who reported an error.") }
        var end = before
        (data["prompt_progress"] as? JsonObject)?.let { far ->
            val total = far.number("total") ?: 0
            val known = far.number("cache") ?: 0
            if (total > known) say(Said.Reading((((far.number("processed") ?: 0) - known) * 100 / (total - known)).toInt().coerceIn(0, 100)))
        }
        val choice = (data["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        val delta = choice?.get("delta") as? JsonObject
        (delta?.word("reasoning_content") ?: delta?.word("reasoning"))?.takeIf { it.isNotEmpty() }?.let { say(Said.Thought(it)) }
        delta?.word("content")?.takeIf { it.isNotEmpty() }?.let { split.take(it).forEach { said -> say(said) } }
        choice?.word("finish_reason")?.let { end = end.copy(reason = it) }
        (data["usage"] as? JsonObject)?.let { end = end.copy(read = it.number("prompt_tokens") ?: end.read, made = it.number("completion_tokens") ?: end.made) }
        ((data["timings"] as? JsonObject)?.get("predicted_per_second") as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 && it < 100_000 }?.let { end = end.copy(tps = it) }
        return end
    }

    private companion object {
        val OPTIONAL = listOf("reasoning_effort", "stream_options", "thinking")
    }
}

/** Anthropic's own form, which some other servers speak too. */
class MessagesWire(private val net: OkHttpClient, private val base: String, private val key: String?, private val who: String) : Wire {
    override fun ask(words: List<Word>, how: How): Flow<Said> = callbackFlow {
        val asking = launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url("$base/messages").headers(null, headersOf(key)).post(body(words, how).toString().toRequestBody(JSON)).build()
                var end = Said.End()
                var ended = false
                stream(net, request, who) { data ->
                    when (data.word("type")) {
                        "message_start" -> ((data["message"] as? JsonObject)?.get("usage") as? JsonObject)?.let { end = end.copy(read = it.readIn()) }
                        "content_block_delta" -> (data["delta"] as? JsonObject)?.let { delta ->
                            when (delta.word("type")) {
                                "text_delta" -> send(Said.Words(delta.word("text").orEmpty()))
                                "thinking_delta" -> send(Said.Thought(delta.word("thinking").orEmpty()))
                            }
                        }
                        "message_delta" -> {
                            (data["usage"] as? JsonObject)?.let { end = end.copy(made = it.number("output_tokens") ?: end.made) }
                            (data["delta"] as? JsonObject)?.let { delta ->
                                val why = delta.word("stop_reason") ?: return@let
                                if (why == "refusal") {
                                    val more = (delta["stop_details"] as? JsonObject)?.word("explanation")
                                    throw Refused(200, "refusal", listOfNotNull("$who declined to answer this.", more).joinToString(" "))
                                }
                                end = end.copy(reason = if (why == "max_tokens" || why == "model_context_window_exceeded") Said.LENGTH else why)
                            }
                        }
                        "message_stop" -> ended = true
                        "error" -> (data["error"] as? JsonObject).let { throw Refused(0, it?.word("type").orEmpty(), it?.word("message") ?: "$who reported an error.") }
                    }
                }
                if (!ended && end.reason == null) throw IOException("$who stopped responding before the answer was finished.")
                send(end)
                close()
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                close(no)
            }
        }
        awaitClose { asking.cancel() }
    }

    private fun JsonObject.readIn() = listOf("input_tokens", "cache_read_input_tokens", "cache_creation_input_tokens").sumOf { number(it) ?: 0 }

    private fun body(words: List<Word>, how: How) = buildJsonObject {
        put("model", how.model)
        put("stream", true)
        put("max_tokens", (how.most ?: 16_000).coerceAtMost(LONGEST))
        words.filter { it.role == Word.RULES }.joinToString("\n\n") { it.text }.takeIf { it.isNotEmpty() }?.let { put("system", it) }
        // Reading the same chat again costs a tenth. Other servers that speak this form may not know the field.
        if (base == HOME) putJsonObject("cache_control") { put("type", "ephemeral") }
        thinking(how)
        how.extra.forEach { (name, value) -> put(name, value) }
        putJsonArray("messages") {
            words.filter { it.role != Word.RULES }.forEach { word ->
                addJsonObject {
                    put("role", word.role)
                    putJsonArray("content") {
                        word.pictures.forEach { look ->
                            addJsonObject {
                                put("type", "image")
                                putJsonObject("source") { put("type", "base64"); put("media_type", look.type); put("data", Base64.getEncoder().encodeToString(look.data)) }
                            }
                        }
                        if (word.text.isNotBlank()) addJsonObject { put("type", "text"); put("text", word.text) }
                    }
                }
            }
        }
    }

    /** Models that weigh for themselves how long to think take a level; older ones take a number of tokens. The company's own list says which is which. */
    private fun JsonObjectBuilder.thinking(how: How) {
        val levels = how.efforts.filter { it != "off" }
        when {
            how.budget -> if (how.effort != null && how.effort != "off") putJsonObject("thinking") { put("type", "enabled"); put("budget_tokens", 8_000) }
            levels.isNotEmpty() -> {
                putJsonObject("thinking") { put("type", "adaptive"); put("display", "summarized") }
                if (how.effort in levels) putJsonObject("output_config") { put("effort", how.effort) }
            }
        }
    }

    companion object {
        const val HOME = "https://api.anthropic.com/v1"
        private const val VERSION = "2026-10-21"
        private const val LONGEST = 64_000

        fun headersOf(key: String?): Map<String, String> = buildMap {
            put("anthropic-version", VERSION)
            if (!key.isNullOrBlank()) put("x-api-key", key)
        }
    }
}

/**
 * Some models put their thoughts into the answer itself, between two marks. They are taken out again, also when a
 * mark arrives in pieces. Only at the very beginning: later on it is something the model writes about.
 */
class ThinkSplit {
    private enum class At { START, INSIDE, GAP, AFTER }

    private var at = At.START
    private val held = StringBuilder()
    private var end = ENDS[0]

    fun take(text: String): List<Said> {
        if (at == At.AFTER) return listOf(Said.Words(text))
        // The empty lines between the thoughts and the answer belong to neither.
        if (at == At.GAP) return text.trimStart('\n', '\r').let { if (it.isEmpty()) emptyList() else after(it) }
        held.append(text)
        return when (at) {
            At.START -> start()
            else -> inside()
        }
    }

    private fun start(): List<Said> {
        val now = held.toString().trimStart()
        val mark = MARKS.indexOfFirst { now.startsWith(it) }
        if (mark >= 0) {
            at = At.INSIDE
            end = ENDS[mark]
            held.clear()
            held.append(now.substring(MARKS[mark].length))
            return inside()
        }
        // It could still become one.
        if (now.isEmpty() || MARKS.any { it.startsWith(now) }) return emptyList()
        return after(held.toString())
    }

    private fun inside(): List<Said> {
        val now = held.toString()
        val stop = now.indexOf(end)
        if (stop >= 0) {
            held.clear()
            at = At.GAP
            return thought(now.substring(0, stop)) + take(now.substring(stop + end.length))
        }
        val keep = (end.length - 1 downTo 1).firstOrNull { now.endsWith(end.substring(0, it)) } ?: 0
        held.clear()
        held.append(now.substring(now.length - keep))
        return thought(now.substring(0, now.length - keep))
    }

    private fun after(text: String): List<Said> {
        at = At.AFTER
        held.clear()
        return if (text.isEmpty()) emptyList() else listOf(Said.Words(text))
    }

    private fun thought(text: String) = if (text.isEmpty()) emptyList() else listOf(Said.Thought(text))

    /** What was held back because it could have been a mark. */
    fun rest(): List<Said> {
        val left = held.toString()
        held.clear()
        return if (left.isEmpty()) emptyList() else if (at == At.INSIDE) listOf(Said.Thought(left)) else listOf(Said.Words(left))
    }

    private companion object {
        val MARKS = listOf("<think>", "<thinking>", "[THINK]", "<|START_THINKING|>")
        val ENDS = listOf("</think>", "</thinking>", "[/THINK]", "<|END_THINKING|>")
    }
}

internal val JSON = "application/json".toMediaType()

internal fun JsonObject.word(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
internal fun JsonObject.number(name: String): Long? = (this[name] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
internal fun JsonObject.yes(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull == true

internal fun Request.Builder.headers(key: String?, more: Map<String, String>): Request.Builder = apply {
    header("User-Agent", Hugging.AGENT)
    if (!key.isNullOrBlank()) header("Authorization", "Bearer $key")
    more.forEach { (name, value) -> header(name, value) }
}

/** Reads one stream of events, and says whether it came to its proper end. The connection is cut as soon as nobody listens any more. */
private suspend fun stream(net: OkHttpClient, request: Request, who: String, each: suspend (JsonObject) -> Unit): Boolean {
    var there = false
    try {
        return net.open(request) {
            there = true
            if (!it.isSuccessful) throw refusal(it.code, runCatching { it.body.string() }.getOrDefault(""), who)
            val from = it.body.source()
            var whole = false
            while (true) {
                val line = from.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data == "[DONE]") {
                    whole = true
                    break
                }
                each(runCatching { Line.json.parseToJsonElement(data) as JsonObject }.getOrNull() ?: continue)
            }
            whole
        }
    } catch (no: IOException) {
        currentCoroutineContext().ensureActive()
        throw if (there || no is Refused) no else IOException("$who can't be reached right now.", no)
    }
}

/** What went wrong in words that help. The server's own words come along, as they often say exactly what to do. */
internal fun refusal(status: Int, body: String, who: String): Refused {
    val told = runCatching { Line.json.parseToJsonElement(body) as JsonObject }.getOrNull()
    val error: JsonElement? = told?.get("error")
    val inner = error as? JsonObject
    val message = (inner?.word("message") ?: (error as? JsonPrimitive)?.contentOrNull ?: told?.word("message") ?: told?.word("detail"))?.trim()?.take(400)
    val code = inner?.word("type") ?: inner?.word("code") ?: ""
    val plain = when (status) {
        401 -> "$who rejected this key."
        402 -> "Your $who credit is used up."
        403 -> "This key doesn't have permission for this at $who."
        404 -> "$who doesn't offer this model."
        413 -> "This message is too long for $who."
        429 -> "$who is limiting requests: too many at once, or this key's limit is reached."
        in 500..599 -> "$who is having problems right now."
        else -> null
    }
    val words = listOfNotNull(plain, message?.takeIf { it.isNotEmpty() }?.let { if (plain == null) "$who says: $it" else "It says: $it" })
    return Refused(status, code, words.joinToString(" ").ifEmpty { "$who returned error $status." })
}
