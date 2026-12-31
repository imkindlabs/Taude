// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import androidx.compose.runtime.Immutable
import app.taude.data.Store
import app.taude.data.get
import app.taude.data.inQuery
import app.taude.data.put
import app.taude.line.Line
import app.taude.text.PageText
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Who looks for pages. The same ones as on the computer; only the free one needs neither key nor address. */
enum class Finder(val title: String, val about: String, val keys: String = "") {
    FREE("Free search", "DuckDuckGo, or Wikipedia when it is busy"),
    TAVILY("Tavily", "Made for AI. Needs a key", "https://app.tavily.com"),
    EXA("Exa", "Finds by meaning. Needs a key", "https://dashboard.exa.ai/api-keys"),
    BRAVE("Brave Search", "A search engine of its own. Needs a key", "https://api-dashboard.search.brave.com/app/keys"),
    SEARXNG("SearXNG", "Your own server for searching"),
    ;

    val keyed get() = keys.isNotEmpty()
}

/** What the person chose. The file that holds it is sealed, for the keys in it. */
@Immutable
@Serializable
data class Finding(val finder: Finder = Finder.FREE, val keys: Map<Finder, String> = emptyMap(), val address: String = "") {
    fun ready(which: Finder) = if (which.keyed) !keys[which].isNullOrBlank() else which != Finder.SEARXNG || address.isNotBlank()

    // A key must not end up in a log because somebody wrote the whole thing there.
    override fun toString() = "Finding($finder)"
}

data class Hit(val title: String, val url: String, val text: String)

/** What was found: the pages, and as many of their words as there was room for. */
class Looked(val hits: List<Hit>, val text: String, val via: String)

/** Something that can look on the web for the chats on this phone. */
fun interface Looking {
    /** [room] is how many letters the model has room for. */
    suspend fun look(words: String, room: Int): Looked
}

/** Looks for pages, opens the first ones and reads out what has to do with the question. */
class Web(private val store: Store, net: OkHttpClient, private val places: Places = Places(), private val language: () -> String = { Locale.getDefault().language }) : Looking {
    /** Where the services are. Only a test has others. */
    class Places(
        val duck: String = "https://html.duckduckgo.com/html/",
        val wiki: (String) -> String = { "https://$it.wikipedia.org" },
        val tavily: String = "https://api.tavily.com/search",
        val exa: String = "https://api.exa.ai/search",
        val brave: String = "https://api.search.brave.com/res/v1/web/search",
        /** Pages of machines in the house are nobody's search results. */
        val home: Boolean = false,
    )

    private val shown = MutableStateFlow(store.get<Finding>(FILE, secret = true) ?: Finding())
    val finding = shown.asStateFlow()

    /** A key goes to the one it is for: no answer may send it on somewhere else. */
    private val asking = net.newBuilder().followRedirects(false).connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    private val reading = net.newBuilder().followSslRedirects(true).connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).addNetworkInterceptor { chain ->
        // A page can lead anywhere, also to a machine in this house. Where it really leads is only known here.
        val route = chain.connection()?.route()
        val at = route?.socketAddress?.address
        if (!places.home && route?.proxy?.address() == null && at != null && inside(at)) throw IOException("Not a page on the web")
        chain.proceed(chain.request())
    }.build()

    /** Tries it with a real search and keeps it when that works. */
    suspend fun use(finder: Finder, key: String = "", address: String = "") {
        val now = shown.value
        val next = when {
            finder == Finder.SEARXNG && address.isNotBlank() -> now.copy(finder = finder, address = place(address))
            finder.keyed && key.isNotBlank() -> now.copy(finder = finder, keys = now.keys + (finder to key.trim()))
            else -> now.copy(finder = finder)
        }
        if (next != now.copy(finder = finder)) ask(next, "weather", 3)
        keep(next)
    }

    suspend fun forget(finder: Finder) = shown.value.let { now ->
        keep(Finding(if (now.finder == finder) Finder.FREE else now.finder, now.keys - finder, if (finder == Finder.SEARXNG) "" else now.address))
    }

    private suspend fun keep(next: Finding) {
        withContext(Dispatchers.IO) { store.put(FILE, next, secret = true) }
        shown.value = next
    }

    override suspend fun look(words: String, room: Int): Looked = coroutineScope {
        val finding = shown.value
        val free = finding.finder == Finder.FREE
        val first = if (!free) ask(finding, words, MOST) else try {
            duck(words)
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            emptyList()
        }
        val hits = if (free && first.isEmpty()) wiki(words) else first
        val via = if (!free) finding.finder.title else if (first.isEmpty()) "Wikipedia" else "DuckDuckGo"
        if (hits.isEmpty()) return@coroutineScope Looked(emptyList(), "", via)
        val few = hits.take(if (room < SMALL) 4 else MOST)
        val opened = few.take(if (room < SMALL) 2 else 3).map { hit -> async { withTimeoutOrNull(READ_MS) { read(hit.url) } } }.awaitAll()
        val short = few.map { hit -> hit.copy(title = hit.title.take(140), text = hit.text.take(260)) }
        val heads = short.sumOf { it.title.length + it.url.length + 8 } + short.drop(opened.size).sumOf { it.text.length }
        val share = ((room - heads) / opened.size).coerceAtLeast(260)
        val text = short.mapIndexed { i, hit ->
            val page = opened.getOrNull(i)?.takeIf { it.length > hit.text.length }?.let { PageText.about(it, words, share) }
            "[${i + 1}] ${hit.title}\n${hit.url}\n${page ?: hit.text}"
        }.joinToString("\n\n")
        Looked(few, text, via)
    }

    /** The words of a page, or null when it can't be read: many are nothing but programs, and some want no visitors like this one. */
    private suspend fun read(url: String): String? = try {
        val at = url.toHttpUrlOrNull()
        if (at == null || !places.home && Keys.home(at.host)) null
        else reading.open(Request.Builder().url(at).agent().header("Accept", "text/html, text/plain;q=0.8").build()) {
            val type = it.body.contentType()
            if (!it.isSuccessful || type != null && type.type != "text" && "html" !in type.subtype) return@open null
            val data = it.body.source().run { request(PAGE_BYTES); buffer.readByteArray(minOf(buffer.size, PAGE_BYTES)) }
            val set = type?.charset() ?: SET.find(String(data, 0, minOf(data.size, 2_048), Charsets.ISO_8859_1))?.groupValues?.get(1)?.let { name -> runCatching { charset(name) }.getOrNull() } ?: Charsets.UTF_8
            val text = String(data, set)
            if (type?.subtype == "plain") text.trim() else PageText.of(text)
        }
    } catch (_: IOException) {
        currentCoroutineContext().ensureActive()
        null
    }

    private suspend fun duck(words: String): List<Hit> {
        val request = Request.Builder().url("${places.duck}?q=${words.inQuery()}").agent().header("Accept-Language", language()).build()
        return asking.open(request) {
            val page = text(it)
            // It asks visitors now and then to show that they are people. That is not for an app to answer.
            if (it.code != 200 || "anomaly-modal" in page) throw IOException("DuckDuckGo wants a break.")
            results(page).take(MOST)
        }
    }

    private suspend fun wiki(words: String): List<Hit> {
        val own = language().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        for (tongue in listOf(own, "en").distinct()) {
            val base = places.wiki(tongue)
            val found = try {
                json(Request.Builder().url("$base/w/api.php?action=query&list=search&format=json&srlimit=5&srsearch=${words.inQuery()}").agent().build(), "Wikipedia") as? JsonObject
            } catch (no: IOException) {
                // Not every language of a phone has a Wikipedia.
                if (tongue == "en") throw no else continue
            }
            val pages = ((found?.get("query") as? JsonObject)?.get("search") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { page ->
                val title = page.word("title") ?: return@mapNotNull null
                Hit(title, "$base/wiki/".toHttpUrl().newBuilder().addPathSegment(title.replace(' ', '_')).build().toString(), PageText.of(page.word("snippet").orEmpty()))
            }
            if (pages.isNotEmpty()) return pages
        }
        return emptyList()
    }

    private suspend fun ask(finding: Finding, words: String, count: Int): List<Hit> {
        val finder = finding.finder
        val key = finding.keys[finder].orEmpty()
        if (!finding.ready(finder)) throw IOException(if (finder.keyed) "${finder.title} needs a key. Add it in Settings, under Web search." else "SearXNG needs its address. Add it in Settings, under Web search.")
        val request = Request.Builder()
        when (finder) {
            Finder.FREE -> return duck(words)
            Finder.TAVILY -> request.url(places.tavily).header("Authorization", "Bearer $key").post(buildJsonObject { put("query", words); put("max_results", count) }.toString().toRequestBody(JSON))
            Finder.EXA -> request.url(places.exa).header("x-api-key", key)
                .post(buildJsonObject { put("query", words); put("numResults", count); putJsonObject("contents") { put("highlights", true) } }.toString().toRequestBody(JSON))
            Finder.BRAVE -> request.url("${places.brave}?q=${words.inQuery()}&count=$count&text_decorations=false").header("X-Subscription-Token", key)
            Finder.SEARXNG -> request.url("${finding.address}/search?q=${words.inQuery()}&format=json")
        }
        val whole = json(request.agent().build(), finder.title, finder) as? JsonObject
        val list = if (finder == Finder.BRAVE) (whole?.get("web") as? JsonObject)?.get("results") else whole?.get("results")
        return (list as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { one ->
            val url = one.word("url") ?: return@mapNotNull null
            val text = when (finder) {
                Finder.EXA -> (one["highlights"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(" … ")
                Finder.BRAVE -> one.word("description")
                else -> one.word("content")
            }
            Hit(one.word("title") ?: url, url, text.orEmpty())
        }.take(count)
    }

    private suspend fun json(request: Request, who: String, finder: Finder? = null): JsonElement = try {
        asking.open(request) {
            val text = text(it)
            val read = if (it.code == 200) runCatching { Line.json.parseToJsonElement(text) }.getOrNull() else null
            read ?: throw Declined(refusal(who, finder, it.code))
        }
    } catch (no: IOException) {
        currentCoroutineContext().ensureActive()
        throw if (no is Declined) no else IOException("$who can't be reached right now.", no)
    }

    private class Declined(message: String) : IOException(message)

    private fun refusal(who: String, finder: Finder?, code: Int): String = when {
        // It answers 403, or with a page for people, as long as JSON is not among its formats, which is how it comes.
        finder == Finder.SEARXNG && (code == 200 || code == 403) -> "Your SearXNG is not set up to answer apps. In its settings.yml, under search and formats, add json, then start it again."
        finder == Finder.SEARXNG && code == 429 -> "Your SearXNG limits how often it can be asked. Turn its limiter off, or wait a moment."
        finder == Finder.SEARXNG -> "Your SearXNG answered with error $code. Is the address right?"
        // Brave says 422 for a key it does not know.
        code == 401 || code == 403 || code == 422 && finder == Finder.BRAVE -> "$who does not accept the key."
        code == 402 || code == 429 || code == 432 || code == 433 -> "$who says its limit is reached."
        else -> "$who answered with error $code."
    }

    private fun text(from: Response): String = from.body.source().run {
        request(LIST_BYTES)
        buffer.readString(minOf(buffer.size, LIST_BYTES), from.body.contentType()?.charset() ?: Charsets.UTF_8)
    }

    companion object {
        private const val FILE = "web"
        private const val MOST = 6
        private const val SMALL = 8_000
        private const val READ_MS = 7_000L
        private const val PAGE_BYTES = 1_500_000L
        private const val LIST_BYTES = 3_000_000L
        private val SET = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
        private val LINK = Regex("""<a\b[^>]*\bclass="result__a"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        private val NOTE = Regex("""class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        private val HREF = Regex("""href="([^"]*)"""")

        private fun Request.Builder.agent() = header("User-Agent", Hugging.AGENT)

        /** Whether a machine stands in the same house, or behind a private network. */
        fun inside(at: InetAddress) = at.isLoopbackAddress || at.isSiteLocalAddress || at.isLinkLocalAddress || at.isAnyLocalAddress || at.isMulticastAddress ||
            (if (at is Inet4Address) Keys.home(at.hostAddress.orEmpty()) else at.address[0].toInt() and 0xfe == 0xfc)

        /** The results on DuckDuckGo's page for simple browsers. Its links go through a counter of its own, which is left out, and so are the ads. */
        fun results(page: String): List<Hit> {
            val links = LINK.findAll(page).toList()
            return links.mapIndexedNotNull { i, link ->
                val href = PageText.plain(HREF.find(link.value)?.groupValues?.get(1) ?: return@mapIndexedNotNull null).let { if (it.startsWith("//")) "https:$it" else it }
                val through = href.toHttpUrlOrNull() ?: return@mapIndexedNotNull null
                val url = if (through.host == "duckduckgo.com" || through.host.endsWith(".duckduckgo.com")) through.queryParameter("uddg") ?: return@mapIndexedNotNull null else href
                val at = url.toHttpUrlOrNull()
                if (at == null || at.host.endsWith("duckduckgo.com")) return@mapIndexedNotNull null
                val note = NOTE.find(page, link.range.last)?.takeIf { it.range.first < (links.getOrNull(i + 1)?.range?.first ?: page.length) }
                Hit(PageText.of(link.groupValues[1]), url, PageText.of(note?.groupValues?.get(1).orEmpty()))
            }.distinctBy { it.url }
        }

        /** The address of one's own SearXNG as somebody types it, made into one that works. */
        fun place(typed: String): String = Keys.place(typed.trim().trimEnd('/').removeSuffix("/search")).let { if (typed.trim().trimEnd('/').endsWith("/v1")) it else it.removeSuffix("/v1") }
    }
}
