// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import androidx.compose.runtime.Immutable
import app.taude.data.Store
import app.taude.data.get
import app.taude.data.put
import app.taude.line.Line
import app.taude.line.Refused
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A company with models, or a server of one's own. Only addresses are written here; what they offer is always asked. */
enum class House(
    /** The desktop's word for it, which also finds its logo. */
    val kind: String,
    val title: String,
    val base: String,
    /** Where a key is made. */
    val keys: String = "",
    val anthropic: Boolean = false,
    /** Levels to offer where the company's own list does not name any. */
    val levels: List<String> = emptyList(),
    /** Whether to think is a field of its own there. */
    val switch: Boolean = false,
    /** It makes pictures too, in a way [Painter] knows. */
    val paints: Boolean = false,
) {
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys", paints = true),
    ANTHROPIC("anthropic", "Anthropic", MessagesWire.HOME, "https://platform.claude.com/settings/keys", anthropic = true),
    OPENAI("openai", "OpenAI", "https://api.openai.com/v1", "https://platform.openai.com/api-keys", levels = listOf("low", "medium", "high"), paints = true),
    GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey", levels = listOf("low", "medium", "high"), paints = true),
    DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "https://platform.deepseek.com/api_keys", levels = listOf("off", "low", "high", "max"), switch = true),
    HUGGINGFACE("huggingface", "Hugging Face", "https://router.huggingface.co/v1", "https://huggingface.co/settings/tokens"),
    MISTRAL("mistral", "Mistral", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"),
    ZAI("zai", "Z.ai", "https://api.z.ai/api/paas/v4", "https://z.ai/manage-apikey/apikey-list", levels = listOf("off", "high"), switch = true, paints = true),
    KIMI("kimi", "Kimi", "https://api.moonshot.ai/v1", "https://platform.kimi.ai/console/api-keys"),
    XAI("xai", "xAI", "https://api.x.ai/v1", "https://console.x.ai/team/default/api-keys", levels = listOf("low", "medium", "high"), paints = true),
    MINIMAX("minimax", "MiniMax", "https://api.minimax.io/v1", "https://platform.minimax.io/user-center/basic-information/interface-key"),
    NVIDIA("nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1", "https://build.nvidia.com/settings/api-keys"),
    OWN("custom", "Your own server", "", paints = true),
    ;

    companion object {
        fun of(kind: String) = entries.firstOrNull { it.kind == kind } ?: OWN
    }
}

/** What a company says about one of its models. Null is what it does not say. */
@Immutable
@Serializable
data class Known(
    val id: String,
    val name: String = "",
    val context: Long? = null,
    /** The longest answer, in tokens. */
    val most: Int? = null,
    val sees: Boolean? = null,
    /** How long it may think, lowest first; empty when there is nothing to choose. */
    val efforts: List<String> = emptyList(),
    val usual: String? = null,
    val budget: Boolean = false,
    val at: Long = 0,
)

/** A key for a company, or the way to a server of one's own. The file that holds these is sealed. */
@Immutable
@Serializable
data class Access(
    val id: String,
    val kind: String,
    val name: String,
    val base: String,
    val key: String = "",
    /** It speaks Anthropic's form instead of OpenAI's. */
    val anthropic: Boolean = false,
    val models: List<Known> = emptyList(),
    /** Its models that make pictures. */
    val painters: List<Known> = emptyList(),
    val asked: Long = 0,
) {
    val house get() = House.of(kind)

    /** A program of one's own in the same house: what is written there stays there. */
    val near get() = house == House.OWN && Keys.home(base.toHttpUrlOrNull()?.host.orEmpty())

    // A key must not end up in a log because somebody wrote the whole thing there.
    override fun toString() = "Access($name)"
}

/** The keys on this phone, and what can be reached with them. */
class Keys(private val store: Store, private val net: OkHttpClient, private val scope: CoroutineScope) {
    private val shown = MutableStateFlow(store.get<List<Access>>(FILE, secret = true) ?: emptyList())
    val all = shown.asStateFlow()

    private val quick = net.newBuilder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    fun find(id: String?) = shown.value.firstOrNull { it.id == id }

    fun wire(access: Access): Wire =
        if (access.anthropic) MessagesWire(net, access.base, access.key, access.name)
        else ChatWire(net, access.base, access.key, access.name, if (access.house == House.OPENROUTER) mapOf("X-Title" to "Taude") else emptyMap())

    fun painter(access: Access) = Painter(net, access)

    /** Tries the key by asking for the models, and keeps it when that works. */
    suspend fun add(house: House, key: String, address: String = "", name: String = "", anthropic: Boolean = house.anthropic): Access {
        val base = if (house == House.OWN) place(address) else house.base
        val before = shown.value.firstOrNull { it.base == base }
        // A new key for the same place does not take away the name somebody gave it.
        val title = name.trim().ifEmpty { before?.name ?: if (house == House.OWN) base.toHttpUrlOrNull()!!.host else house.title }
        val access = Access(before?.id ?: UUID.randomUUID().toString().take(8), house.kind, title, base, key.trim(), anthropic)
        val asked = ask(access)
        if (asked.models.isEmpty() && asked.painters.isEmpty()) throw IOException("$title is connected, but has no chat models.")
        shown.update { all -> if (before == null) all + asked else all.map { if (it.id == asked.id) asked else it } }
        keep()
        return asked
    }

    /** Asks again what there is. New models show up by themselves this way. */
    suspend fun refresh(id: String) {
        val access = find(id) ?: return
        val asked = ask(access)
        shown.update { all -> all.map { if (it.id == id) it.copy(models = asked.models, painters = asked.painters, asked = asked.asked) else it } }
        keep()
    }

    fun rename(id: String, name: String) {
        if (name.isBlank()) return
        shown.update { all -> all.map { if (it.id == id) it.copy(name = name.trim()) else it } }
        keep()
    }

    fun remove(id: String) {
        shown.update { all -> all.filter { it.id != id } }
        keep()
    }

    private fun keep() {
        scope.launch(Dispatchers.IO) { synchronized(this@Keys) { runCatching { store.put(FILE, shown.value, secret = true) } } }
    }

    private suspend fun ask(access: Access): Access {
        // Google's own list says much more than the one in OpenAI's form.
        val gemini = access.house == House.GEMINI
        val base = if (gemini) access.base.removeSuffix("/openai") else access.base
        val request = Request.Builder().url("$base/models" + if (gemini) "?pageSize=1000" else if (access.anthropic) "?limit=1000" else "")
        when {
            gemini -> request.headers(null, mapOf("x-goog-api-key" to access.key))
            access.anthropic -> request.headers(null, MessagesWire.headersOf(access.key))
            else -> request.headers(access.key, emptyMap())
        }
        val text = try {
            quick.open(request.build()) {
                val text = it.body.string()
                if (!it.isSuccessful) throw refusal(it.code, text, access.name)
                text
            }
        } catch (no: IOException) {
            currentCoroutineContext().ensureActive()
            throw if (no is Refused) no else IOException("${access.name} can't be reached. Check the address and that the server is running.", no)
        }
        // OpenRouter shows its list to everybody; only this tells whether the key is good.
        if (access.house == House.OPENROUTER) quick.open(Request.Builder().url("${access.base}/key").headers(access.key, emptyMap()).build()) {
            if (it.code == 401 || it.code == 403) throw refusal(401, "", access.name)
        }
        val models = read(text, access.house, access.anthropic) ?: throw IOException("${access.name} responded, but doesn't look like a model server. Check the address.")
        val painters = painters(access, text)
        // Where a list only names its models, one that paints does not chat too.
        val chat = if (access.house == House.OPENROUTER) models else models.filter { one -> painters.none { it.id == one.id } }
        return access.copy(models = chat, painters = painters, asked = System.currentTimeMillis())
    }

    private suspend fun painters(access: Access, list: String): List<Known> {
        if (!access.house.paints || access.anthropic) return emptyList()
        if (access.house != House.OPENROUTER) return Painter.models(list, access.house)
        // It keeps a list of its own for them. Without it, chatting works all the same.
        val own = try {
            quick.open(Request.Builder().url("${access.base}/images/models").headers(access.key, emptyMap()).build()) { if (it.isSuccessful) it.body.string() else null }
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            null
        }
        return own?.let { Painter.models(it, access.house) } ?: access.painters
    }

    companion object {
        private const val FILE = "keys"

        /** Whether an address leads to a machine in the same house, or over a private network such as Tailscale. */
        fun home(host: String) = host == "localhost" || '.' !in host || host.endsWith(".local") || host.matches(Regex("""(10|127|192\.168|172\.(1[6-9]|2\d|3[01])|169\.254|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7]))\..*"""))

        /** An address as somebody types it, made into one that works. */
        fun place(typed: String): String {
            var text = typed.trim().trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/messages").removeSuffix("/models")
            if (text.isEmpty() || text.matches(Regex("""https?:""", RegexOption.IGNORE_CASE))) throw IOException("Enter the address of your server.")
            if ("://" !in text) {
                val host = text.substringBefore('/').substringBefore(':')
                // Servers at home have no certificate.
                text = (if (home(host)) "http://" else "https://") + text
            }
            val url = text.toHttpUrlOrNull() ?: throw IOException("This address is incomplete.")
            return if (url.encodedPath == "/") text.trimEnd('/') + "/v1" else text
        }

        /** Reads a list of models in any of the forms companies and programs use. Null when it is none. */
        fun read(text: String, house: House, anthropic: Boolean = house.anthropic): List<Known>? {
            val whole = try { Line.json.parseToJsonElement(text) } catch (_: SerializationException) { return null }
            val list = whole as? JsonArray ?: (whole as? JsonObject)?.let { it["data"] as? JsonArray ?: it["models"] as? JsonArray } ?: return null
            return list.mapNotNull { one -> (one as? JsonObject)?.let { known(it, house, anthropic) } }.distinctBy { it.id }
        }

        private fun known(model: JsonObject, house: House, anthropic: Boolean): Known? {
            val id = (model.word("id") ?: model.word("name") ?: return null).removePrefix("models/")
            fun part(vararg path: String): JsonElement? = path.fold(model as JsonElement?) { at, name -> (at as? JsonObject)?.get(name) }
            fun words(vararg path: String) = (part(*path) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            fun yes(vararg path: String): Boolean? = (part(*path) as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

            // What makes pictures, sound or numbers for a search does not chat.
            val out = words("architecture", "output_modalities") ?: words("output_modalities")
            if (out != null && "text" !in out) return null
            if (yes("capabilities", "completion_chat") == false) return null
            if (words("supportedGenerationMethods")?.contains("generateContent") == false) return null
            if (OTHER.containsMatchIn(id)) return null

            val providers = (model["providers"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
            val context = CONTEXT.firstNotNullOfOrNull { model.number(it) } ?: (model["meta"] as? JsonObject)?.let { it.number("n_ctx") ?: it.number("n_ctx_train") }
                ?: providers.mapNotNull { it.number("context_length") }.maxOrNull()
            val most = MOST.firstNotNullOfOrNull { model.number(it) } ?: (model["top_provider"] as? JsonObject)?.number("max_completion_tokens")
            val sees = (words("architecture", "input_modalities") ?: words("input_modalities"))?.let { "image" in it }
                ?: yes("capabilities", "vision") ?: yes("capabilities", "image_input", "supported")

            var budget = false
            var usual: String? = null
            val efforts: List<String> = when {
                anthropic -> {
                    val levels = (part("capabilities", "effort") as? JsonObject)?.filter { (_, level) -> ((level as? JsonObject)?.get("supported") as? JsonPrimitive)?.contentOrNull == "true" }?.keys.orEmpty()
                    val weighs = yes("capabilities", "thinking", "types", "adaptive", "supported") == true
                    budget = !weighs && yes("capabilities", "thinking", "types", "enabled", "supported") == true
                    if (weighs) levels.toList() else if (budget) listOf("off", "high") else emptyList()
                }
                model["reasoning"] is JsonObject -> {
                    usual = (part("reasoning", "default_effort") as? JsonPrimitive)?.contentOrNull?.let(::plain)
                    words("reasoning", "supported_efforts").orEmpty()
                }
                model["thinking"] != null -> if (yes("thinking") == true) house.levels else emptyList()
                part("capabilities", "reasoning") != null -> if (yes("capabilities", "reasoning") == true) listOf("off", "high") else emptyList()
                house == House.OPENAI && !Regex("""^(o\d|gpt-([5-9]|\d\d)|codex)""").containsMatchIn(id) -> emptyList()
                else -> house.levels
            }
            val sorted = efforts.map(::plain).filter { it in SCALE }.distinct().sortedBy(SCALE::indexOf)
            return Known(
                id, (model.word("display_name") ?: model.word("displayName") ?: model.word("name")?.takeIf { it != id && "models/" !in it }.orEmpty()).substringAfter(": "),
                context, most?.coerceAtMost(1_000_000)?.toInt(), sees, if (sorted.size > 1) sorted else emptyList(), usual, budget, model.number("created") ?: 0,
            )
        }

        private fun plain(level: String) = if (level == "none") "off" else level

        private val SCALE = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")
        private val CONTEXT = listOf("max_input_tokens", "inputTokenLimit", "context_length", "max_context_length", "context_window", "max_model_len")
        private val MOST = listOf("max_tokens", "outputTokenLimit", "max_completion_tokens", "max_output_tokens")
        private val OTHER = Regex(
            """(?:^|[-_./])(?:embed\w*|tts|whisper|moderation|image|imagen|veo|sora|dall-e|audio|realtime|transcribe|translate|rerank\w*|nano-banana|guard|safety|reward|ocr|live|aqa|speech|voice|robotics|instruct-0914|davinci-002|babbage-002)(?:$|[-_./:])""",
            RegexOption.IGNORE_CASE,
        )
    }
}
