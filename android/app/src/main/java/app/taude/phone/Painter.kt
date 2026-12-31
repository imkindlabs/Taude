// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import app.taude.line.Line
import app.taude.line.Refused
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** The outline of a picture. [wide] and [tall] suit a model on one's own computer. */
enum class Shape(val title: String, val note: String, val ratio: String, val wide: Int, val tall: Int, /** What every one of OpenAI's models takes. */ val plain: String) {
    SQUARE("Square", "1:1", "1:1", 1024, 1024, "1024x1024"),
    TALL("Tall", "2:3", "2:3", 832, 1216, "1024x1536"),
    WIDE("Wide", "3:2", "3:2", 1216, 832, "1536x1024"),
    PHONE("Phone screen", "9:16", "9:16", 768, 1344, "1024x1536"),
    SCREEN("Big screen", "16:9", "16:9", 1344, 768, "1536x1024"),
    ;

    /** The exact size, for models that take any. */
    val exact get() = when (this) { PHONE -> "864x1536"; SCREEN -> "1536x864"; else -> plain }

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: SQUARE
    }
}

/** How a picture is made to look. What a model reads of it goes behind the words of the person. */
enum class Style(val title: String, private val words: String) {
    PHOTO("Photo", "photograph, natural light, sharp detail"),
    OIL("Oil paint", "thick oil painting, visible brush strokes"),
    WATERCOLOR("Watercolor", "watercolor painting, soft washes on rough paper"),
    INK("Ink", "black ink drawing, fine lines on white paper"),
    COMIC("Comic", "comic book panel, bold outlines, halftone dots"),
    ANIME("Anime", "anime illustration, clean lines, flat colors"),
    CLAY("Clay", "small clay figures, soft studio light"),
    RENDER("3D", "3D render, smooth shapes, soft shadows"),
    PIXEL("Pixel art", "pixel art, few colors"),
    POSTER("Poster", "screen printed poster, a few flat colors"),
    ;

    /** [text] in this style. Without any it is about a picture that is there already. */
    fun on(text: String) = text.trim().trimEnd('.', ',').ifEmpty { "Redraw this picture, the same in everything but its style" } + ", " + words
}

/** A picture somebody wants. With [from] it is made out of that one, and keeps its outline. */
class Wish(val model: String, val words: String, val shape: Shape, val from: Look? = null)

/** Has pictures made by a company, or by a server of one's own. */
class Painter(net: OkHttpClient, private val access: Access) {
    // A picture takes a minute or two and nothing is heard until it is there, but not forever.
    private val net = net.newBuilder().readTimeout(6, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()

    suspend fun paint(wish: Wish): ByteArray = withContext(Dispatchers.IO) {
        val left = HashSet<String>()
        while (true) {
            try {
                val text = net.open(request(access, wish, left)) {
                    val text = it.body.string()
                    if (!it.isSuccessful) throw refusal(it.code, text, access.name)
                    text
                }
                return@withContext when (val made = read(text, access.name)) {
                    is Made.Bytes -> made.data
                    is Made.There -> fetch(made.address)
                }
            } catch (no: Refused) {
                // A field this model does not know is named in the refusal. It is asked again without it.
                val field = if (no.status == 400 || no.status == 422) OPTIONAL.firstOrNull { it !in left && it in no.message.orEmpty() } else null
                left += field ?: throw no
            } catch (gone: CancellationException) {
                throw gone
            } catch (slow: java.net.SocketTimeoutException) {
                throw IOException("${access.name} took too long.", slow)
            } catch (no: IOException) {
                throw if (no is Told) no else IOException("${access.name} can't be reached right now.", no)
            }
        }
        @Suppress("UNREACHABLE_CODE") throw IllegalStateException()
    }

    /** Some answer with an address where the picture lies for a while. The key does not go there. */
    private suspend fun fetch(address: String): ByteArray {
        val url = address.toHttpUrlOrNull()
        val own = url?.host == access.base.toHttpUrlOrNull()?.host
        if (url == null || !url.isHttps && !own) throw Told("${access.name} answered without a picture.")
        return net.open(Request.Builder().url(url).header("User-Agent", Hugging.AGENT).build()) {
            if (!it.isSuccessful) throw Told("The picture could not be fetched from ${access.name}.")
            val from = it.body.source()
            if (from.request(MOST_BYTES + 1)) throw Told("This picture is too large.")
            from.readByteArray()
        }
    }

    sealed interface Made {
        class Bytes(val data: ByteArray) : Made
        class There(val address: String) : Made
    }

    /** Words for the person, as they are. */
    class Told(message: String) : IOException(message)

    companion object {
        private const val MOST_BYTES = 64L * 1024 * 1024
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val OPTIONAL = listOf("response_format", "aspect_ratio", "aspectRatio", "size")

        private fun inline(look: Look) = "data:${look.type};base64,${Base64.getEncoder().encodeToString(look.data)}"

        /** [left] are the fields that were refused before. */
        internal fun request(access: Access, wish: Wish, left: Set<String> = emptySet()): Request {
            val house = access.house
            val from = wish.from
            if (house == House.GEMINI) return Request.Builder().url("${access.base.removeSuffix("/openai")}/models/${wish.model}:generateContent")
                .headers(null, mapOf("x-goog-api-key" to access.key)).post(json(google(wish, left))).build()
            val path = when {
                house == House.OPENROUTER -> "/images"
                from == null -> "/images/generations"
                else -> "/images/edits"
            }
            // Servers at home only know the older way to hand over a picture.
            val body = if (from != null && house == House.OWN) form(wish, from, left) else json(plain(house, wish, left))
            return Request.Builder().url(access.base + path).headers(access.key, if (house == House.OPENROUTER) mapOf("X-Title" to "Taude") else emptyMap()).post(body).build()
        }

        private fun json(body: JsonObject): RequestBody = body.toString().toRequestBody(JSON)

        internal fun plain(house: House, wish: Wish, left: Set<String> = emptySet()) = buildJsonObject {
            val from = wish.from
            put("model", wish.model)
            put("prompt", wish.words)
            when (house) {
                House.OPENROUTER -> {
                    if ("response_format" !in left) put("response_format", "b64_json")
                    if (from == null) { if ("aspect_ratio" !in left) put("aspect_ratio", wish.shape.ratio) }
                    else putJsonArray("input_references") { addJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", inline(from)) } } }
                }
                House.XAI -> {
                    if ("response_format" !in left) put("response_format", "b64_json")
                    if (from == null) { if ("aspect_ratio" !in left) put("aspect_ratio", wish.shape.ratio) }
                    else putJsonObject("image") { put("type", "image_url"); put("url", inline(from)) }
                }
                else -> {
                    // OpenAI's own picture models always answer with the picture itself and refuse to be asked for it.
                    if (house != House.OPENAI && "response_format" !in left) put("response_format", "b64_json")
                    if (from != null) putJsonArray("images") { addJsonObject { put("image_url", inline(from)) } }
                    else put("size", if ("size" in left) wish.shape.plain else wish.shape.exact)
                }
            }
        }

        private fun google(wish: Wish, left: Set<String>) = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        wish.from?.let { look -> addJsonObject { putJsonObject("inlineData") { put("mimeType", look.type); put("data", Base64.getEncoder().encodeToString(look.data)) } } }
                        addJsonObject { put("text", wish.words) }
                    }
                }
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") { add(JsonPrimitive("TEXT")); add(JsonPrimitive("IMAGE")) }
                if (wish.from == null && "aspect_ratio" !in left && "aspectRatio" !in left) putJsonObject("imageConfig") { put("aspectRatio", wish.shape.ratio) }
            }
        }

        private fun form(wish: Wish, from: Look, left: Set<String>): RequestBody = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", wish.model).addFormDataPart("prompt", wish.words)
            .apply { if ("response_format" !in left) addFormDataPart("response_format", "b64_json") }
            .addFormDataPart("image", if (from.type == "image/png") "picture.png" else "picture.jpg", from.data.toRequestBody(from.type.toMediaType())).build()

        private fun JsonElement?.at(vararg path: String): JsonElement? = path.fold(this) { at, name -> (at as? JsonObject)?.get(name) }
        private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        /** Finds the picture in an answer, or says in the company's own words why there is none. */
        internal fun read(text: String, who: String): Made {
            val whole = try { Line.json.parseToJsonElement(text) } catch (_: SerializationException) { throw Told("$who answered without a picture.") }
            (whole.at("data") as? JsonArray)?.forEach { one ->
                one.at("b64_json").text()?.let { return bytes(it, who) }
                one.at("url").text()?.let { return if (it.startsWith("data:")) bytes(it, who) else Made.There(it) }
            }
            val answer = (whole.at("candidates") as? JsonArray)?.firstOrNull()
            val parts = (answer.at("content", "parts") as? JsonArray).orEmpty()
            // While it thinks it may draw drafts; the last picture is the answer.
            parts.filter { it.at("thought").text() != "true" }.asReversed().firstNotNullOfOrNull { (it.at("inlineData") ?: it.at("inline_data")).at("data").text() }?.let { return bytes(it, who) }
            val said = parts.mapNotNull { it.at("text").text() }.joinToString(" ").trim()
            val stopped = whole.at("promptFeedback", "blockReason").text() ?: answer.at("finishReason").text()?.takeIf { it != "STOP" }
            throw Told(
                when {
                    said.isNotEmpty() -> "$who answered with words: ${said.take(300)}"
                    stopped != null && ("SAFETY" in stopped || "PROHIBITED" in stopped || "BLOCK" in stopped) -> "$who does not want to make this picture."
                    else -> "$who answered without a picture."
                },
            )
        }

        private fun bytes(text: String, who: String): Made = try {
            Made.Bytes(Base64.getMimeDecoder().decode(if (text.startsWith("data:")) text.substringAfter(',') else text))
        } catch (_: IllegalArgumentException) {
            throw Told("$who answered with a broken picture.")
        }

        /** Which of the models in a company's list make pictures. Null is what the company does not say. */
        internal fun models(text: String, house: House): List<Known> {
            val whole = try { Line.json.parseToJsonElement(text) } catch (_: SerializationException) { return emptyList() }
            val list = whole as? JsonArray ?: (whole.at("data") ?: whole.at("models")) as? JsonArray ?: return emptyList()
            return list.mapNotNull { one ->
                val id = (one.at("id").text() ?: one.at("name").text() ?: return@mapNotNull null).removePrefix("models/")
                fun words(vararg path: String) = (one.at(*path) as? JsonArray)?.mapNotNull { it.text() }
                val out = words("architecture", "output_modalities") ?: words("output_modalities")
                if (out != null && "image" !in out) return@mapNotNull null
                if (out == null && (!PAINTS.containsMatchIn(id) || OTHER.containsMatchIn(id))) return@mapNotNull null
                if (house == House.GEMINI && words("supportedGenerationMethods")?.contains("generateContent") == false) return@mapNotNull null
                val name = one.at("display_name").text() ?: one.at("displayName").text() ?: one.at("name").text()?.takeIf { it != id && "models/" !in it }.orEmpty()
                val inputs = words("architecture", "input_modalities") ?: words("input_modalities")
                Known(id, name.substringAfter(": "), sees = inputs?.let { "image" in it } ?: (one.at("supported_parameters") as? JsonObject)?.let { "input_references" in it })
            }.distinctBy { it.id }
        }

        // Companies that only list names. These are the words such names are made of, not the models themselves.
        private val PAINTS = Regex("""(?:^|[-_./])(?:image|images|imagen|imagine|dall-e|nano-banana|flux|stable-diffusion|sdxl|sd3|cogview|seedream|kolors|hidream)(?:$|[-_./:\d])""", RegexOption.IGNORE_CASE)
        private val OTHER = Regex("""(?:^|[-_./])(?:video|embed\w*|upscale\w*|segment\w*|vision)(?:$|[-_./:])""", RegexOption.IGNORE_CASE)
    }
}
