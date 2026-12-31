// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import androidx.compose.runtime.Immutable
import app.taude.data.inPath
import app.taude.data.inQuery
import app.taude.line.Line
import app.taude.line.await
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A model somebody put on Hugging Face, as the list shows it. */
@Immutable
@Serializable
data class Online(
    val repo: String,
    val params: Long? = null,
    val arch: String? = null,
    val context: Long? = null,
    val downloads: Long = 0,
    /** The day it was put there, such as 2026-12-22. */
    val day: String = "",
    val sees: Boolean = false,
    val thinks: Boolean = false,
    val tools: Boolean = false,
    /** Its makers want to know who downloads it. */
    val gated: Boolean = false,
) {
    val owner get() = repo.substringBefore('/')
    val name get() = repo.substringAfter('/').replace(Regex("[-_.]?(i1[-_.])?GGUF$", RegexOption.IGNORE_CASE), "")
}

/** One file of a model. Large ones come in several. */
@Immutable
@Serializable
data class Piece(val path: String, val size: Long, val sum: String? = null)

/** One of the sizes a model comes in: the same model with its numbers rounded more or less. */
@Immutable
@Serializable
data class Size(val label: String, val pieces: List<Piece>, val whole: Boolean = true) {
    val bytes: Long get() = pieces.sumOf { it.size }
}

/** [eyes] are the parts that let it look at pictures. */
@Immutable
data class Offer(val sizes: List<Size>, val eyes: List<Size>)

@Immutable
data class Listing(val models: List<Online>, val next: String? = null)

enum class Order(val sort: String) { TRENDING("trendingScore"), NEW("createdAt"), MOST("downloads") }

/** Asks Hugging Face itself, each time: there is no list of models in this app that could grow old. */
class Hugging(net: OkHttpClient, private val base: String = "https://huggingface.co", private val token: () -> String? = { null }) {
    private val net = net.newBuilder().readTimeout(25, TimeUnit.SECONDS).build()

    suspend fun list(order: Order, words: String = "", largest: Long? = null): Listing {
        val ask = buildString {
            append("$base/api/models?filter=gguf&sort=${order.sort}&direction=-1&limit=50")
            if (words.isNotBlank()) append("&search=${words.trim().inQuery()}")
            // In plain digits: with an M behind it the number is quietly read as nothing at all.
            if (largest != null) append("&num_parameters=${"min:0,max:$largest".inQuery()}")
            append(FIELDS)
        }
        return page(ask, words.isNotBlank(), largest)
    }

    /** What comes after a [Listing], asked for in the same way. */
    suspend fun more(next: String, searched: Boolean, largest: Long? = null): Listing = page(next, searched, largest)

    /** The conversions for phones and PCs that others made of [repo], the most used first. */
    suspend fun conversions(repo: String): Listing =
        page("$base/api/models?filter=gguf&filter=${"base_model:quantized:$repo".inQuery()}&sort=downloads&direction=-1&limit=50$FIELDS", true)

    /** A single model by its name, or null when there is none of that name with files for this app. */
    suspend fun one(repo: String): Online? = try {
        Line.json.decodeFromString<Raw>(get("$base/api/models/${repo.split('/').joinToString("/") { it.inPath() }}?$FIELDS".replace("?&", "?")).first).takeIf { it.gguf != null }?.shown()
    } catch (no: NoSuchModel) {
        null
    }

    suspend fun offer(repo: String): Offer {
        val files = ArrayList<RawFile>()
        var next: String? = "$base/api/models/${repo.split('/').joinToString("/") { it.inPath() }}/tree/main?recursive=true"
        while (next != null && files.size < 5_000) {
            val (text, more) = get(next)
            files += Line.json.decodeFromString<List<RawFile>>(text)
            next = more
        }
        return offerOf(files.filter { it.type == "file" }.map { Piece(it.path, it.lfs?.size ?: it.size, it.lfs?.oid) })
    }

    fun address(repo: String, path: String) = "$base/$repo/resolve/main/${path.split('/').joinToString("/") { it.inPath() }}"
    fun page(repo: String) = "$base/$repo"

    /** The token only ever goes to Hugging Face itself; the net leaves it out when an answer leads elsewhere. */
    fun request(address: String): Request.Builder = Request.Builder().url(address).header("User-Agent", AGENT).apply {
        val word = token()
        if (!word.isNullOrBlank() && address.startsWith("$base/")) header("Authorization", "Bearer $word")
    }

    private suspend fun page(address: String, searched: Boolean, largest: Long? = null): Listing {
        val (text, next) = get(address)
        val models = Line.json.decodeFromString<List<Raw>>(text).filter { it.isModel(searched) }.map { it.shown() }
        // The number Hugging Face sorts out by is sometimes that of a small extra file.
        return Listing(if (largest == null) models else models.filter { it.params != null && it.params <= largest }, next)
    }

    private suspend fun get(address: String): Pair<String, String?> = withContext(Dispatchers.IO) {
        val answer = try {
            net.newCall(request(address).build()).await()
        } catch (no: IOException) {
            throw NoNet(no)
        }
        answer.use {
            if (!it.isSuccessful) throw problem(it.code)
            val text = try { it.body.string() } catch (no: IOException) { throw NoNet(no) }
            text to NEXT.find(it.header("Link").orEmpty())?.groupValues?.get(1)?.takeIf { next -> next.startsWith("$base/") }
        }
    }

    @Serializable
    private data class Raw(
        val id: String,
        val downloads: Long = 0,
        val createdAt: String = "",
        val gated: JsonElement? = null,
        @SerialName("pipeline_tag") val kind: String? = null,
        val gguf: Head? = null,
    ) {
        /** What lists as GGUF is not always something to talk to: there are voices, pictures, helpers of larger models. */
        fun isModel(searched: Boolean): Boolean = when {
            gguf == null || gguf.arch in HELPERS || kind in OTHERS || !NAME.matches(id) -> false
            gguf.template != null -> true
            // The head shown is of the first file, which may be a small extra. Whoever searches gets it all the same.
            else -> searched && kind in TALK
        }

        fun shown(): Online {
            val params = params(gguf?.total, named(id), gguf?.template != null)
            val template = gguf?.template.orEmpty()
            return Online(
                id, params, gguf?.arch, gguf?.context, downloads, createdAt.take(10),
                sees = kind == "image-text-to-text" || kind == "any-to-any",
                thinks = "enable_thinking" in template || "<think>" in template || "reasoning_effort" in template,
                tools = "tool_calls" in template || "tools" in template,
                gated = (gated as? JsonPrimitive)?.contentOrNull.let { it != null && it != "false" },
            )
        }
    }

    @Serializable
    private data class Head(
        val total: Long? = null,
        @SerialName("architecture") val arch: String? = null,
        @SerialName("context_length") val context: Long? = null,
        @SerialName("chat_template") val template: String? = null,
    )

    @Serializable
    private data class RawFile(val type: String = "file", val path: String, val size: Long = 0, val lfs: Lfs? = null)

    @Serializable
    private data class Lfs(val oid: String? = null, val size: Long = 0)

    companion object {
        const val AGENT = "Taude-Android"
        private const val FIELDS = "&expand[]=gguf&expand[]=downloads&expand[]=createdAt&expand[]=pipeline_tag&expand[]=gated"
        private val NEXT = Regex("""<([^>]+)>;\s*rel="next"""")
        private val NAME = Regex("""[\w.-]+/[\w.-]+""")
        private val TALK = setOf("text-generation", "image-text-to-text", "any-to-any", "audio-text-to-text")
        private val HELPERS = setOf("dflash", "eagle3", "controlvector", "gemma4-assistant", "clip")
        private val OTHERS = setOf(
            "text-to-speech", "text-to-audio", "automatic-speech-recognition", "audio-to-audio", "text-to-image", "image-to-image", "text-to-video",
            "image-to-video", "video-to-video", "image-to-3d", "text-to-3d", "text-classification", "token-classification", "feature-extraction",
            "sentence-similarity", "text-ranking", "object-detection", "image-classification", "video-classification", "image-segmentation",
            "image-feature-extraction", "zero-shot-image-classification", "depth-estimation", "robotics", "time-series-forecasting", "fill-mask", "unconditional-image-generation",
        )
        private val PIECE = Regex("""-(\d{5})-of-(\d{5})$""")
        private val LABEL = Regex("""(?:^|[-_./])((?:UD-)?(?:I?Q|TQ)\d+(?:_[A-Z0-9]+)*|BF16|F16|F32|FP16|FP32)$""", RegexOption.IGNORE_CASE)

        /** The files of a model put together to the sizes one can choose from, smallest first. */
        fun offerOf(files: List<Piece>): Offer {
            val models = files.filter { it.path.endsWith(".gguf", true) && !it.path.contains("imatrix", true) && it.size > 0 }
            val (eyes, rest) = models.partition { it.path.substringAfterLast('/').contains("mmproj", true) }
            fun sizes(of: List<Piece>) = of.groupBy { it.path.removeSuffix(".gguf").replace(PIECE, "") }.map { (stem, pieces) ->
                val count = PIECE.find(pieces.first().path.removeSuffix(".gguf"))?.groupValues?.get(2)?.toInt() ?: 1
                Size(label(stem), pieces.sortedBy { it.path }, whole = pieces.size == count)
            }.sortedBy { it.bytes }
            // Two files of one label, such as two kinds of the same model in one place, are told apart by their names.
            fun named(all: List<Size>) = all.map { size ->
                if (all.count { it.label == size.label } == 1) size
                else size.copy(label = size.pieces.first().path.substringAfterLast('/').removeSuffix(".gguf").replace(PIECE, ""))
            }
            return Offer(named(sizes(rest)), named(sizes(eyes)))
        }

        fun label(stem: String): String = LABEL.find(stem)?.groupValues?.get(1)?.uppercase() ?: stem.substringAfterLast('/')

        /**
         * Without a template the number belongs to some extra file, and the name says it better. The first piece of
         * a model in several has none or hardly any, and the helper of a large model far less than the name says.
         */
        internal fun params(total: Long?, named: Long?, itself: Boolean): Long? = when {
            named != null && (!itself || total == null || total < named * 0.6) -> named
            else -> total?.takeIf { it >= 1_000_000 }
        }

        /** "35B" or "270M" in a name, in numbers. A mixture such as 30B-A3B has all thirty in memory. */
        fun named(name: String): Long? = Regex("""(?:^|[-_ /])(\d+(?:\.\d+)?)([BM])(?=$|[-_ .])""", RegexOption.IGNORE_CASE).find(name)?.let {
            (it.groupValues[1].toDouble() * if (it.groupValues[2].equals("B", true)) 1e9 else 1e6).toLong()
        }

        /** The model a pasted link or name means, such as huggingface.co/owner/name, or null for ordinary words. */
        fun meant(words: String): String? {
            val text = words.trim()
            val url = (if (text.startsWith("huggingface.co/") || text.startsWith("hf.co/")) "https://$text" else text).toHttpUrlOrNull()
            if (url != null) return if (url.host == "huggingface.co" || url.host == "hf.co") url.pathSegments.filter { it.isNotEmpty() }.take(2).takeIf { it.size == 2 && it[0] !in PAGES }?.joinToString("/")?.takeIf(NAME::matches) else null
            return text.takeIf(NAME::matches)
        }

        private val PAGES = setOf("models", "datasets", "spaces", "docs", "blog", "papers", "collections", "settings")

        private fun problem(code: Int): IOException = when (code) {
            401, 403 -> Gated()
            404 -> NoSuchModel()
            429 -> IOException("Hugging Face wants a short break. Try again in a few minutes.")
            else -> IOException("Hugging Face has a problem right now (error $code).")
        }
    }
}

class NoNet(cause: Throwable? = null) : IOException("No internet right now", cause)
class NoSuchModel : IOException("Hugging Face has no model of this name.")
class Gated : IOException("The makers of this model want to know who downloads it. That needs a Hugging Face account.")
