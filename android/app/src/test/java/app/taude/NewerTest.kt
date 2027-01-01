// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Newer
import app.taude.phone.freshNet
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NewerTest {
    @get:Rule val place = TemporaryFolder()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = Memory()
    private val app = ByteArray(200_000) { (it * 31).toByte() }
    private val folder by lazy { File(place.root, "update") }
    private var time = 10_000_000_000L

    @Before fun open() = server.start()
    @After fun close() { scope.cancel(); server.close() }

    private fun address(path: String) = server.url(path).toString()
    private fun newer(version: String = "0.1.0") = Newer(store, folder, scope, version, freshNet(), address("/latest"), address("/files/")) { time }
    private fun sum(of: ByteArray) = MessageDigest.getInstance("SHA-256").digest(of).joinToString("") { "%02x".format(it) }

    private fun page(tag: String = "v0.2.0", file: String = address("/files/$tag/Taude-android.apk"), sum: String? = sum(app)) = MockResponse(
        200, headersOf(),
        """{"tag_name":"$tag","html_url":"https://github.com/x/releases/tag/$tag","body":"words","assets":[
            {"name":"Taude-setup.exe","browser_download_url":"${address("/files/$tag/Taude-setup.exe")}","size":1},
            {"name":"Taude-android.apk","browser_download_url":"$file","size":${app.size}${if (sum == null) "" else ",\"digest\":\"sha256:$sum\""}}]}""",
    )
    private fun file(raw: ByteArray = app) = MockResponse.Builder().body(Buffer().write(raw)).build()

    @Test fun `a newer version is found, fetched and ready`() = runBlocking {
        val newer = newer()
        server.enqueue(page())
        newer.look()
        assertEquals("0.2.0", newer.now.value.release?.version)
        assertNull(newer.file())
        server.enqueue(file())
        newer.fetch()
        withTimeout(10_000) { newer.now.first { it.ready } }
        assertArrayEquals(app, newer.file()!!.readBytes())
        // It is still there after a restart, and gone once it was installed.
        assertTrue(newer().now.value.ready)
        assertNull(newer("0.2.0").now.value.release)
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun `the same or an older one is nothing new`() = runBlocking {
        for (tag in listOf("v0.1.0", "v0.0.9")) {
            val newer = newer()
            server.enqueue(page(tag))
            newer.look()
            assertNull(newer.now.value.release)
            assertEquals(time, newer.now.value.at)
        }
    }

    @Test fun `a file from somewhere else is not offered`() = runBlocking {
        val newer = newer()
        server.enqueue(page(file = "https://example.com/Taude-android.apk"))
        newer.look()
        assertNull(newer.now.value.release)
    }

    @Test fun `a file that is not the one announced is thrown away`() = runBlocking {
        val newer = newer()
        server.enqueue(page())
        newer.look()
        server.enqueue(file(app.copyOf().also { it[5] = 1 }))
        newer.fetch()
        withTimeout(10_000) { newer.now.first { it.problem != null && it.percent == null } }
        assertFalse(newer.now.value.ready)
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun `it asks by itself once a day at most`() = runBlocking {
        val newer = newer()
        server.enqueue(page("v0.1.0"))
        newer.lookIfDue()
        newer.lookIfDue()
        assertEquals(1, server.requestCount)
        time += 25 * 60 * 60 * 1000L
        server.enqueue(MockResponse(404, headersOf(), ""))
        newer.lookIfDue()
        assertEquals(2, server.requestCount)
    }

    @Test fun `a refusal is said and forgotten with the next answer`() {
        val newer = newer()
        server.enqueue(MockResponse(403, headersOf(), ""))
        assertThrows(IOException::class.java) { runBlocking { newer.look() } }
        assertEquals("GitHub can't be reached", newer.now.value.problem)
        server.enqueue(page("v0.1.0"))
        runBlocking { newer.look() }
        assertNull(newer.now.value.problem)
    }
}
