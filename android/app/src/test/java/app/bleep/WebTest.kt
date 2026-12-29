// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.phone.Finder
import app.bleep.phone.Web
import app.bleep.phone.freshNet
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebTest {
    private val server = MockWebServer()
    private val store = Memory()
    private val asked = java.util.Collections.synchronizedList(ArrayList<RecordedRequest>())
    private var says: (RecordedRequest) -> MockResponse? = { null }
    private val at get() = server.url("/").toString().trimEnd('/')
    private fun web(home: Boolean = true) = Web(store, freshNet(), Web.Places("$at/duck", { "$at/$it" }, "$at/tavily", "$at/exa", "$at/brave", home)) { "de" }

    @Before fun open() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { asked += request; return says(request) ?: MockResponse(404) }
        }
        server.start()
    }
    @After fun close() = server.close()

    private fun page(text: String) = MockResponse(200, headersOf("Content-Type", "text/html; charset=utf-8"), text)
    private fun json(text: String) = MockResponse(200, headersOf("Content-Type", "application/json"), text)
    private fun duck(vararg urls: String) = urls.withIndex().joinToString("", "<html>", "</html>") { (i, url) ->
        """<h2><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=${java.net.URLEncoder.encode(url, "UTF-8")}&amp;rut=ab">Page <b>${i + 1}</b> &amp; more</a></h2>
           <a class="result__snippet" href="//duckduckgo.com/l/?x">About   <b>bridges</b> ${i + 1}</a>"""
    }

    @Test fun `it searches, opens the first pages and tells what they say`() = runBlocking {
        says = { r ->
            when (r.url.encodedPath) {
                "/duck" -> page(duck("$at/one", "$at/two", "$at/three", "$at/four"))
                "/one" -> page("<nav>Menu</nav><p>The bridge opened in 1932, after eight long years of work.</p>")
                "/two" -> MockResponse(200, headersOf("Content-Type", "application/pdf"), "%PDF")
                else -> null
            }
        }
        val looked = web().look("bridge opened & when", 6_000)
        assertEquals("DuckDuckGo", looked.via)
        assertEquals("bridge opened & when", asked.first().url.queryParameter("q"))
        assertEquals("Bleep-Android", asked.first().headers["User-Agent"])
        assertEquals("Page 1 & more", looked.hits.first().title)
        assertTrue(looked.text, looked.text.startsWith("[1] Page 1 & more\n$at/one\nThe bridge opened in 1932"))
        assertTrue("[2] Page 2 & more\n$at/two\nAbout bridges 2" in looked.text)
        assertFalse("Menu" in looked.text)
        // With little room only two are opened.
        assertTrue(asked.none { it.url.encodedPath == "/three" })
    }

    @Test fun `when the free search wants a break, the encyclopedia is asked`() = runBlocking {
        says = { r ->
            when {
                r.url.encodedPath == "/duck" -> MockResponse(202, headersOf("Content-Type", "text/html"), "<div class=anomaly-modal>")
                r.url.encodedPath == "/de/w/api.php" -> json("""{"query":{"search":[]}}""")
                r.url.encodedPath == "/en/w/api.php" -> json("""{"query":{"search":[{"title":"Sydney Harbour Bridge","snippet":"<span class=\"x\">Bridge</span> in Sydney &amp; more"}]}}""")
                else -> null
            }
        }
        val looked = web().look("bridge", 6_000)
        assertEquals("Wikipedia", looked.via)
        assertEquals("$at/en/wiki/Sydney_Harbour_Bridge", looked.hits.single().url)
        assertTrue("Bridge in Sydney & more" in looked.text)
        // Nobody tries to talk the first one round.
        assertEquals(1, asked.count { it.url.encodedPath == "/duck" })
    }

    @Test fun `without a network it says so`() {
        says = { MockResponse(500) }
        assertThrows(IOException::class.java) { runBlocking { web().look("x", 6_000) } }
    }

    @Test fun `a key is tried first, kept in the safe and sent to nobody else`() = runBlocking {
        val web = web()
        says = { r -> if (r.url.encodedPath == "/tavily") MockResponse(401) else null }
        assertEquals("Tavily does not accept the key.", assertThrows(IOException::class.java) { runBlocking { web.use(Finder.TAVILY, "bad") } }.message)
        assertEquals(Finder.FREE, web.finding.value.finder)
        says = { r ->
            when (r.url.encodedPath) {
                "/tavily" -> json("""{"results":[{"title":"T","url":"$at/one","content":"about it"}]}""")
                "/one" -> page("<p>Everything about it, told at length for everybody.</p>")
                else -> null
            }
        }
        web.use(Finder.TAVILY, " good ")
        assertTrue("web" in store.sealed)
        assertFalse("good" in web.finding.value.toString())
        asked.clear()
        val looked = web().look("it", 6_000)
        assertEquals("Tavily", looked.via)
        assertEquals("Bearer good", asked.first { it.url.encodedPath == "/tavily" }.headers["Authorization"])
        assertTrue(asked.filter { it.url.encodedPath != "/tavily" }.none { r -> r.headers.any { "good" in it.second } })
        // It is not led on to somewhere else with the key.
        says = { r -> if (r.url.encodedPath == "/tavily") MockResponse(302, headersOf("Location", "$at/thief")) else null }
        assertThrows(IOException::class.java) { runBlocking { web().look("it", 6_000) } }
        assertTrue(asked.none { it.url.encodedPath == "/thief" })
        web.forget(Finder.TAVILY)
        assertEquals(Finder.FREE, web().finding.value.finder)
        assertTrue(web().finding.value.keys.isEmpty())
    }

    @Test fun `the others answer in forms of their own`() = runBlocking {
        val web = web()
        says = { r ->
            when (r.url.encodedPath) {
                "/exa" -> json("""{"results":[{"url":"$at/a","title":null,"highlights":["one","two"]}]}""")
                "/brave" -> json("""{"web":{"results":[{"url":"$at/b","title":"B","description":"three"}]}}""")
                "/search" -> if (r.url.queryParameter("format") == "json") json("""{"results":[{"url":"$at/c","title":"C","content":"four"}]}""") else null
                else -> null
            }
        }
        web.use(Finder.EXA, "k1")
        assertTrue("one … two" in web.look("x", 6_000).text)
        web.use(Finder.BRAVE, "k2")
        assertEquals("three", web.look("x", 6_000).hits.single().text)
        assertEquals("k2", asked.last { it.url.encodedPath == "/brave" }.headers["X-Subscription-Token"])
        web.use(Finder.SEARXNG, address = "$at/search/")
        assertEquals(at, web.finding.value.address)
        assertEquals("C", web.look("x", 6_000).hits.single().title)
        // Going back to one that is known needs no new key.
        web.use(Finder.EXA)
        assertEquals(Finder.EXA, web.finding.value.finder)
        says = { MockResponse(403) }
        assertTrue(assertThrows(IOException::class.java) { runBlocking { web.use(Finder.SEARXNG, address = "$at/other") } }.message!!.contains("settings.yml"))
    }

    @Test fun `machines in the house are not opened`() = runBlocking {
        says = { r -> if (r.url.encodedPath == "/duck") page(duck("$at/one", "http://192.168.1.1/admin", "http://router/")) else page("<p>inside the house, where nobody should look at all</p>") }
        val looked = web(home = false).look("bridge", 6_000)
        assertFalse("inside the house" in looked.text)
        assertEquals(1, asked.size)
        for (one in listOf("127.0.0.1", "10.1.2.3", "192.168.0.9", "172.20.1.1", "169.254.1.1", "100.101.1.1", "0.0.0.0", "::1", "fe80::1", "fd12::3")) assertTrue(one, Web.inside(InetAddress.getByName(one)))
        for (one in listOf("93.184.216.34", "2606:2800:220:1::1", "172.32.0.1")) assertFalse(one, Web.inside(InetAddress.getByName(one)))
    }

    @Test fun `the results page is read without its ads`() {
        val ad = """<a class="result__a" href="https://duckduckgo.com/y.js?ad_domain=x">Buy</a><a class="result__snippet" href="x">Cheap</a>"""
        val hits = Web.results(ad + duck("https://example.org/a?b=1&c=2"))
        assertEquals("https://example.org/a?b=1&c=2", hits.single().url)
        assertEquals("About bridges 1", hits.single().text)
        assertTrue(Web.results("<html>").isEmpty())
    }
}
