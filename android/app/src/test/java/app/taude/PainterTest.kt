// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Album
import app.taude.data.Shot
import app.taude.data.get
import app.taude.line.Line
import app.taude.phone.Access
import app.taude.phone.House
import app.taude.phone.Keys
import app.taude.phone.Look
import app.taude.phone.Painter
import app.taude.phone.Shape
import app.taude.phone.Style
import app.taude.phone.Wish
import app.taude.phone.freshNet
import app.taude.ui.rowsOf
import app.taude.ui.sized
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PainterTest {
    @get:Rule val place = TemporaryFolder()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dot = byteArrayOf(1, 2, 3)
    private val dots: String = Base64.getEncoder().encodeToString(dot)

    @After fun close() {
        scope.cancel()
        server.close()
    }

    private fun access(house: House, base: String = house.base, key: String = "k-1") = Access("a", house.kind, house.title, base, key)
    private fun Request.json(): JsonObject = Line.json.parseToJsonElement(Buffer().also { body!!.writeTo(it) }.readUtf8()).jsonObject
    private fun JsonObject.word(name: String) = get(name)?.jsonPrimitive?.content
    private val wish = Wish("m", "a fox", Shape.WIDE)
    private val change = Wish("m", "in snow", Shape.WIDE, Look("image/png", dot))

    @Test fun `each company is asked its own way`() {
        val router = Painter.request(access(House.OPENROUTER), wish)
        assertEquals("https://openrouter.ai/api/v1/images", router.url.toString())
        assertEquals("Bearer k-1", router.header("Authorization"))
        assertEquals("3:2", router.json().word("aspect_ratio"))

        val open = Painter.request(access(House.OPENAI), wish)
        assertTrue(open.url.toString().endsWith("/v1/images/generations"))
        assertEquals("1536x1024", open.json().word("size"))
        assertNull("OpenAI refuses this field", open.json()["response_format"])

        val xai = Painter.request(access(House.XAI), wish).json()
        assertEquals("b64_json", xai.word("response_format"))
        assertNull(xai["size"])

        val google = Painter.request(access(House.GEMINI), wish)
        assertTrue(google.url.toString(), google.url.toString().endsWith("/v1beta/models/m:generateContent"))
        assertEquals("k-1", google.header("x-goog-api-key"))
        assertNull(google.header("Authorization"))
        assertEquals("3:2", google.json()["generationConfig"]!!.jsonObject["imageConfig"]!!.jsonObject.word("aspectRatio"))
    }

    @Test fun `a picture to begin with goes along, and it keeps its outline`() {
        val inline = "data:image/png;base64,$dots"
        val router = Painter.request(access(House.OPENROUTER), change).json()
        assertEquals(inline, router["input_references"]!!.jsonArray[0].jsonObject["image_url"]!!.jsonObject.word("url"))
        assertNull(router["aspect_ratio"])

        val open = Painter.request(access(House.OPENAI), change)
        assertTrue(open.url.toString().endsWith("/images/edits"))
        assertEquals(inline, open.json()["images"]!!.jsonArray[0].jsonObject.word("image_url"))
        assertNull(open.json()["size"])

        val parts = Painter.request(access(House.GEMINI), change).json()["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals(dots, parts[0].jsonObject["inlineData"]!!.jsonObject.word("data"))
        assertEquals("in snow", parts[1].jsonObject.word("text"))

        // A server at home gets it as a form, which is all the older ones know.
        val own = Painter.request(access(House.OWN, "http://192.168.1.20:8080/v1", ""), change)
        assertEquals("multipart", own.body!!.contentType()!!.type)
        assertNull(own.header("Authorization"))
    }

    @Test fun `the picture is found in every kind of answer`() {
        fun bytes(text: String) = (Painter.read(text, "Them") as Painter.Made.Bytes).data
        assertArrayEquals(dot, bytes("""{"data":[{"b64_json":"$dots"}]}"""))
        assertArrayEquals(dot, bytes("""{"data":[{"url":"data:image/png;base64,$dots"}]}"""))
        assertEquals("https://x/y.png", (Painter.read("""{"data":[{"url":"https://x/y.png"}]}""", "Them") as Painter.Made.There).address)
        // Drafts it drew while thinking are not the answer.
        val draft = Base64.getEncoder().encodeToString(byteArrayOf(9))
        assertArrayEquals(dot, bytes("""{"candidates":[{"content":{"parts":[{"thought":true,"inlineData":{"data":"$draft"}},{"text":"Here"},{"inlineData":{"mimeType":"image/png","data":"$dots"}}]}}]}"""))
    }

    @Test fun `without a picture the reason is said`() {
        fun why(text: String) = assertThrows(IOException::class.java) { Painter.read(text, "Google") }.message
        assertEquals("Google answered with words: I can't draw that.", why("""{"candidates":[{"content":{"parts":[{"text":"I can't draw that."}]},"finishReason":"STOP"}]}"""))
        assertEquals("Google does not want to make this picture.", why("""{"candidates":[{"finishReason":"IMAGE_SAFETY"}]}"""))
        assertEquals("Google does not want to make this picture.", why("""{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}"""))
        assertEquals("Google answered without a picture.", why("<html>"))
        assertEquals("Google answered with a broken picture.", why("""{"data":[{"b64_json":"a"}]}"""))
    }

    @Test fun `which models make pictures`() {
        val router = Painter.models(
            """{"data":[{"id":"a/paints","name":"A: Paints","architecture":{"output_modalities":["image"],"input_modalities":["text","image"]}},
            {"id":"b/both","architecture":{"output_modalities":["image","text"],"input_modalities":["text"]}},{"id":"c/image-to-video","architecture":{"output_modalities":["video"]}}]}""",
            House.OPENROUTER,
        )
        assertEquals(listOf("a/paints" to "Paints", "b/both" to ""), router.map { it.id to it.name })
        assertEquals(listOf(true, false), router.map { it.sees })
        val open = Painter.models("""{"data":[{"id":"gpt-image-2"},{"id":"gpt-6.2"},{"id":"dall-e-3"},{"id":"sora-3"},{"id":"text-embedding-3-large"},{"id":"gpt-image-2.6-flare"}]}""", House.OPENAI)
        assertEquals(listOf("gpt-image-2", "dall-e-3", "gpt-image-2.6-flare"), open.map { it.id })
        assertNull("OpenAI does not say it", open[0].sees)
        val grok = Painter.models("""{"data":[{"id":"grok-imagine-image-2.0"},{"id":"grok-imagine-video-1.0"},{"id":"grok-5"}]}""", House.XAI)
        assertEquals(listOf("grok-imagine-image-2.0"), grok.map { it.id })
        assertTrue(Painter.models("nothing", House.OWN).isEmpty())
    }

    @Test fun `a field it does not know is left out the second time`() = runBlocking<Unit> {
        server.enqueue(MockResponse(400, body = """{"error":{"message":"Unknown parameter: 'response_format'"}}"""))
        server.enqueue(MockResponse(body = """{"data":[{"b64_json":"$dots"}]}"""))
        server.start()
        val made = Painter(freshNet(), access(House.OWN, server.url("/v1").toString())).paint(wish)
        assertArrayEquals(dot, made)
        assertTrue("response_format" in server.takeRequest().body!!.utf8())
        assertFalse("response_format" in server.takeRequest().body!!.utf8())
    }

    @Test fun `the key does not follow a picture's address`() = runBlocking<Unit> {
        server.start()
        server.enqueue(MockResponse(body = """{"data":[{"url":"${server.url("/made.png")}"}]}"""))
        server.enqueue(MockResponse(body = "abc"))
        assertEquals("abc", Painter(freshNet(), access(House.OWN, server.url("/v1").toString())).paint(wish).decodeToString())
        assertEquals("Bearer k-1", server.takeRequest().headers["Authorization"])
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test fun `a picture from a plain address somewhere else is not fetched`() = runBlocking<Unit> {
        server.start()
        server.enqueue(MockResponse(body = """{"data":[{"url":"http://elsewhere.invalid/made.png"}]}"""))
        val no = runCatching { Painter(freshNet(), access(House.OWN, server.url("/v1").toString())).paint(wish) }.exceptionOrNull()
        assertEquals("Your own server answered without a picture.", no?.message)
    }

    @Test fun `a key brings its picture models, also when it has nothing to chat with`() = runBlocking<Unit> {
        server.start()
        server.enqueue(MockResponse(body = """{"data":[{"id":"flux-2-dev"}]}"""))
        val keys = Keys(Memory(), freshNet(), scope)
        val added = keys.add(House.OWN, "", server.url("/v1").toString())
        assertTrue(added.models.isEmpty())
        assertEquals(listOf("flux-2-dev"), added.painters.map { it.id })
    }

    private fun album(store: Memory, paint: suspend (Wish) -> ByteArray) = Album(store, place.root.resolve("made"), scope, { _, wish -> paint(wish) }) { raw -> if (raw.isEmpty()) null else 30 to 20 }

    @Test fun `what was made stays, with its words`() = runBlocking<Unit> {
        val store = Memory()
        val album = album(store) { dot }
        album.make("a", "Them", "m", "Model", "a fox", Shape.WIDE)
        val shot = withTimeout(5000) { album.all.first { it.isNotEmpty() } }.single()
        withTimeout(5000) { album.making.first { it.isEmpty() } }
        assertEquals(listOf("a fox", "Model", "Them", 30, 20), listOf(shot.words, shot.model, shot.by, shot.wide, shot.tall))
        assertArrayEquals(dot, album.read(Album.MARK + shot.id))
        assertEquals(shot, store.get<List<Shot>>("album")!!.single())
        // Another start of the app has it too.
        assertEquals(listOf(shot), album(store) { dot }.all.value)
    }

    @Test fun `one that went wrong says why and can be tried again`() = runBlocking<Unit> {
        var good = false
        val album = album(Memory()) { if (good) dot else throw IOException("Out of paint") }
        album.make("a", "Them", "m", "Model", "a fox", Shape.WIDE)
        val bad = withTimeout(5000) { album.making.first { all -> all.any { it.problem != null } } }.single()
        assertEquals("Out of paint", bad.problem)
        assertFalse(album.busy)
        good = true
        album.again(bad.id)
        assertEquals("a fox", withTimeout(5000) { album.all.first { it.isNotEmpty() } }.single().words)
        withTimeout(5000) { album.making.first { it.isEmpty() } }
    }

    @Test fun `something that is no picture is not kept`() = runBlocking<Unit> {
        val album = album(Memory()) { ByteArray(0) }
        album.make("a", "Them", "m", "Model", "a fox", Shape.WIDE)
        assertEquals("Them answered with something that is no picture.", withTimeout(5000) { album.making.first { all -> all.any { it.problem != null } } }.single().problem)
        assertTrue(album.all.value.isEmpty())
    }

    @Test fun `a stopped one leaves nothing behind`() = runBlocking<Unit> {
        val began = CompletableDeferred<Unit>()
        val album = album(Memory()) { began.complete(Unit); CompletableDeferred<ByteArray>().await() }
        album.make("a", "Them", "m", "Model", "a fox", Shape.WIDE)
        withTimeout(5000) { began.await() }
        album.drop(album.making.value.single().id)
        assertTrue(album.making.value.isEmpty())
        assertTrue(album.all.value.isEmpty())
    }

    @Test fun `a size keeps the outline and suits the models`() {
        assertEquals(1024 to 1024, sized(3000, 3000))
        val (wide, tall) = sized(1920, 1080)
        assertEquals(0, wide % 16)
        assertEquals(0, tall % 16)
        assertEquals(16f / 9, wide.toFloat() / tall, 0.03f)
        assertTrue(wide * tall in 900_000..1_150_000)
        // A very long strip stays within what a model takes.
        assertTrue(sized(10_000, 200).let { it.first <= 2048 && it.second >= 256 })
        assertEquals(1024 to 1024, sized(0, 0))
    }

    @Test fun `pictures fill their rows without holes`() {
        fun rows(vararg ratios: Float) = rowsOf(ratios.toList(), 396f, 6f, 190f)
        assertEquals(emptyList<Int>(), rows())
        assertEquals(listOf(1), rows(0.67f))
        // One of each outline shares a row, two squares do too, and a wide one may stand alone.
        assertEquals(listOf(2), rows(0.67f, 1.5f))
        assertEquals(listOf(2, 2), rows(1f, 1f, 1f, 1f))
        assertEquals(listOf(1), rows(1.78f))
        // The last one is not left over by itself when the others can make room.
        assertEquals(listOf(3), rows(1f, 1f, 1f))
        val many = List(200) { listOf(0.67f, 1f, 1.5f, 0.56f, 1.78f)[it * 7 % 5] }
        assertEquals(200, rows(*many.toFloatArray()).sum())
        assertTrue(rows(*many.toFloatArray()).all { it in 1..4 })
    }

    @Test fun `a style goes behind the words`() {
        assertEquals("A fox, black ink drawing, fine lines on white paper", Style.INK.on(" A fox. "))
        assertTrue(Style.INK.on("").startsWith("Redraw this picture"))
    }
}
