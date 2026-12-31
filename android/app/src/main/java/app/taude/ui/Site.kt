// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taude.Hub
import app.taude.data.Draft
import app.taude.data.Home
import app.taude.data.Part
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.Website
import app.taude.data.say
import app.taude.data.visit
import app.taude.data.websites
import app.taude.line.Doorway
import app.taude.line.Way
import app.taude.nav.Place
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/** An address on the computer itself. The phone's own browser could never open it. */
data class LocalPage(val port: Int, val path: String = "") {
    companion object {
        private val LOCAL = Regex("""^(?:http://)?(?:localhost|127\.0\.0\.1|0\.0\.0\.0|\[::1?])(?::(\d{1,5}))?([/?#]\S*)?$""", RegexOption.IGNORE_CASE)

        fun of(link: String): LocalPage? {
            val found = LOCAL.matchEntire(link.trim()) ?: return null
            val (port, path) = found.destructured
            // A bare "localhost" in a text is a word, not an address.
            if (port.isEmpty() && !link.startsWith("http", true)) return null
            val number = if (port.isEmpty()) 80 else port.toInt()
            return if (number in 1..65535) LocalPage(number, path) else null
        }
    }
}

/** A link in an answer: the computer's own websites open here, everything else in the phone's browser. */
fun follow(app: Hub, context: Context, link: String) = LocalPage.of(link)?.let { openSite(app, it) } ?: openLink(context, link)

fun openSite(app: Hub, page: LocalPage) {
    val remote = app.remote.value ?: return app.stage.say("This website is on your computer. Link it first.")
    // Whoever may look at it can use everything on it, so it takes the highest right.
    if (!remote.mayAll) return app.stage.say("This phone may not open websites of your computer.")
    val chat = app.places.value.now.takeIf { it.kind == Place.CHAT && !it.private }
    app.stage.open { SitePage(app, it, remote, chat, page) }
}

/** Where a website belongs, and then the website: what is said about it goes to that chat. */
fun openSite(app: Hub, site: Website, home: Home) {
    val row = site.thread?.let { rowOf(home, it) }
    if (row != null && app.places.value.now.id != row.id) app.openChat(row)
    openSite(app, LocalPage(site.port))
}

/** The websites that run on the computer now, asked again for as long as somebody looks. */
@Composable
fun sitesNow(app: Hub, on: Boolean = true, everyMs: Long = 8_000): List<Website>? {
    val remote by app.remote.collectAsStateWithLifecycle()
    val here = remote?.takeIf { on && it.mayAll }
    val life = LocalLifecycleOwner.current
    return produceState<List<Website>?>(null, here) {
        if (here == null) value = null
        else life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = try { here.websites().filter { it.page } } catch (_: IOException) { value }
                delay(everyMs)
            }
        }
    }.value
}

fun Website.name() = title.ifBlank { "localhost:$port" }

@Composable
fun SiteRow(app: Hub, site: Website, home: Home, modifier: Modifier = Modifier, before: () -> Unit = {}) {
    val whose = site.thread?.let { rowOf(home, it)?.title } ?: site.project?.let { id -> home.projects.firstOrNull { it.id == id }?.name }
    Line(site.name(), modifier, detail = listOfNotNull("localhost:${site.port}".takeIf { site.title.isNotBlank() }, whose?.ifBlank { null }).joinToString(" · "), icon = Icons.Globe, onClick = { before(); openSite(app, site, home) })
}

@Composable
fun SitesSheet(app: Hub, layer: Layer, thread: String) = Sheet(layer, "Websites") {
    val home = homeNow()
    val all = sitesNow(app, everyMs = 3_000)
    when {
        all == null -> Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) { Mascot("load", 40.dp) }
        all.isEmpty() -> Empty(Icons.Globe, "No website is running", "When a chat starts one on ${app.worker()}, or you do in a project's folder, you can open it here and try it out.", Modifier.padding(vertical = 40.dp))
        else -> LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Those of this chat first.
            val sorted = all.sortedBy { it.thread != thread }
            itemsIndexed(sorted, { _, site -> site.port }) { i, site -> SiteRow(app, site, home, Modifier.animateItem().clip(joinedDown(i == 0, i == sorted.lastIndex))) { layer.close() } }
        }
    }
    SheetEnd()
}

/** What the page tells the parts around it. */
private class Site {
    var title by mutableStateOf("")
    var url by mutableStateOf("")
    var loading by mutableStateOf(0f)
    var seen by mutableStateOf(false)
    var gone by mutableStateOf(false)
    var back by mutableStateOf(false)
    var ahead by mutableStateOf(false)
    var wide by mutableStateOf(false)
    val wrong = mutableStateListOf<String>()

    val path get() = url.substringAfter("//").let { if ('/' in it) "/" + it.substringAfter('/') else "" }.takeIf { it != "/" }.orEmpty()
}

/**
 * A website that is being built on the computer, on the phone: looked at, tried out, drawn on, and changed
 * by saying what is wrong with it. It shows itself anew when the model is done.
 */
@Composable
private fun SitePage(app: Hub, layer: Layer, remote: Remote, chat: Place?, first: LocalPage) {
    val stage = stage
    val context = LocalContext.current
    val site = remember { Site() }
    var page by remember { mutableStateOf(first) }
    var known by remember { mutableStateOf<List<Website>?>(null) }
    val doorway = remember {
        Doorway(object : Way {
            override suspend fun visit(port: Int, id: String, first: ByteArray, onOpen: () -> Unit, onData: suspend (ByteArray) -> Unit) = remote.visit(port, id, first, onOpen, onData)
            override suspend fun say(id: String, more: ByteArray) = remote.say(id, more)
        })
    }
    val web = remember { webFor(context, site, doorway) { link -> follow(app, context, link) } }
    DisposableEffect(Unit) {
        onDispose {
            web.destroy()
            doorway.close()
        }
    }
    suspend fun look() {
        known = try { remote.websites().onEach { doorway.open(it.port) } } catch (_: IOException) { known }
    }
    LaunchedEffect(page) {
        look()
        site.gone = false
        site.seen = false
        web.clearCache(true)
        web.loadUrl("http://localhost:${doorway.open(page.port)}${page.path}")
    }
    LaunchedEffect(site.gone) { if (site.gone) look() }
    layer.onBack = {
        if (site.back) web.goBack()
        site.back
    }
    fun again() {
        site.gone = false
        // What is being built changes under its old name, so nothing kept from before is used.
        web.clearCache(true)
        web.reload()
    }

    val shown = remember { Animatable(0f) }
    LaunchedEffect(layer.open) {
        if (layer.open) shown.animateTo(1f, spring(0.9f, 420f)) else {
            shown.animateTo(0f, tween(160))
            stage.remove(layer)
        }
    }
    Column(
        Modifier.fillMaxSize().graphicsLayer { translationY = (1f - shown.value) * size.height * 0.12f; alpha = (shown.value * 1.5f).coerceIn(0f, 1f) }
            .background(look.ground).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Website" }
            .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(besides(WindowInsetsSides.Horizontal)),
    ) {
        SiteHeader(app, layer, site, web, page, known.orEmpty(), onOpen = { page = it }, onAgain = ::again)
        Box(Modifier.weight(1f).fillMaxWidth().clip((if (site.wide) 8.dp else 28.dp).let { RoundedCornerShape(topStart = it, topEnd = it) }).background(look.page)) {
            // Out of the way until there is something to see: a white flash hurts in the dark.
            val there = site.seen && !site.gone
            AndroidView({ web }, Modifier.fillMaxSize().graphicsLayer { alpha = if (there) 1f else 0f }) {
                it.importantForAccessibility = if (there) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            when {
                site.gone -> SiteGone(app, chat, page, known, ::again)
                !site.seen -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Mascot("load", 44.dp)
                    Words("Opening", Modifier.padding(top = 12.dp), Type.small, look.soft)
                }
            }
            val far by animateFloatAsState(site.loading, tween(200), label = "loading")
            if (site.loading in 0.01f..0.99f) Box(Modifier.fillMaxWidth(far).height(2.dp).background(look.blueFill))
        }
        if (chat != null) SiteBox(app, chat, site, web, ::again)
        else Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)))
    }
}

@Composable
private fun SiteHeader(app: Hub, layer: Layer, site: Site, web: WebView, page: LocalPage, known: List<Website>, onOpen: (LocalPage) -> Unit, onAgain: () -> Unit) {
    val context = LocalContext.current
    val at = rememberAnchor()
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Icons.Cross, "Close", { layer.close() }, fill = look.knob, size = KEY, iconSize = 23.dp, shape = Box14)
        TwoLines(
            site.title.ifBlank { known.firstOrNull { it.port == page.port }?.title.orEmpty() }.ifBlank { "Website" },
            "localhost:${page.port}${site.path}", modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        Row(Modifier.anchor(at), Arrangement.spacedBy(2.dp)) {
            IconButton(Icons.Again, "Load it again", onAgain, fill = look.knob, shape = joined(first = true, last = false), size = KEY, iconSize = 21.dp)
            IconButton(Icons.More, "More", {
                app.stage.open { window ->
                    Window(window, at.bounds, 264.dp, "Website") {
                        if (site.back) WindowRow("Page before", { window.close(); web.goBack() }, Icons.ArrowLeft)
                        if (site.ahead) WindowRow("Next page", { window.close(); web.goForward() }, Icons.ArrowRight)
                        WindowRow("As on a computer", { window.close(); site.wide = !site.wide; web.widen(site.wide) }, Icons.Computer, "Shows it as wide as a big screen", chosen = site.wide)
                        WindowRow("Copy the address", { window.close(); copyText(context, "http://localhost:${page.port}${site.path}"); app.stage.say("Copied") }, Icons.Copy)
                        val others = known.filter { it.page && it.port != page.port }
                        if (others.isNotEmpty()) {
                            WindowLine()
                            WindowTitle("Also running")
                            others.forEach { WindowRow(it.title.ifBlank { "Website" }, { window.close(); onOpen(LocalPage(it.port)) }, Icons.Globe, "localhost:${it.port}") }
                        }
                    }
                }
            }, fill = look.knob, shape = joined(first = false, last = true), size = KEY, iconSize = 22.dp)
        }
    }
}

@Composable
private fun SiteGone(app: Hub, chat: Place?, page: LocalPage, known: List<Website>?, onAgain: () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    val away = reachNow().let { it == Reach.AWAY || it == Reach.REFUSED }
    val runs = known?.any { it.port == page.port } == true
    Empty(
        Icons.Globe, if (away) "${app.worker(true)} can't be reached" else if (runs) "It did not answer" else "The website is not running",
        if (away) "The website is on it. It comes back when the computer does." else if (runs) "The website is there, but this page did not come through."
        else "Nothing Taude knows of is on localhost:${page.port}. A chat can start it, or you can, in the project's folder.",
    ) {
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            WideButton("Try again", onAgain, icon = Icons.Again)
            if (chat != null && !away && !runs) WideButton("Have it started", {
                app.sendDraft(chat.id, Draft("The website on http://localhost:${page.port} does not run. Please start it again."))
            })
        }
    }
}

/** Says what should change, with the chat's own questions and progress over it. */
@Composable
private fun SiteBox(app: Hub, chat: Place, site: Site, web: WebView, onAgain: () -> Unit) {
    val feel = touch
    val context = LocalContext.current
    val key = "${chat.id}:site"
    val drafts by app.drafts.collectAsStateWithLifecycle()
    val draft = drafts[key] ?: Draft()
    val words = rememberTextFieldState()
    val talk = talkOf(app, chat.id)
    val ask = talk.asking()
    val run = talk.run
    var ran by remember { mutableStateOf(run) }
    var answered by remember { mutableStateOf(false) }
    LaunchedEffect(run) {
        // Done: what it changed is on the page now.
        if (ran != null && run == null) {
            onAgain()
            answered = true
        }
        if (run != null) answered = false
        ran = run
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun send() {
        val said = words.text.toString().trim()
        val pictures = draft.pictures
        if (said.isEmpty() && pictures.isEmpty()) return
        feel.catch()
        val where = "Page: http://localhost:${LocalPage.of(site.url)?.port ?: ""}${site.path}"
        app.sendDraft(chat.id, Draft("${said.ifEmpty { "Look at what I drew on the page." }}\n\n$where", pictures))
        app.draft(key) { Draft() }
        words.clearText()
        answered = false
        // The page is what one wants to see now.
        keyboard?.hide()
        focus.clearFocus()
    }
    Column(Modifier.fillMaxWidth().background(look.page).padding(horizontal = 12.dp).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(bottom = 10.dp)) {
        val last = ask
        AnimatedVisibility(last != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            last?.let { AskCard(app, it, chat.id, talk.head?.project?.name, null, Modifier.padding(top = 10.dp)) }
        }
        val answer = talk.messages.lastOrNull()?.takeIf { !it.mine }
        val told = answer?.parts?.lastOrNull { it.t == Part.TEXT }?.x
        val now = if (run != null && ask == null) answer?.let { message -> Bit.Now(message, message.parts.lastOrNull()?.takeIf { it.state == "running" }, message.text.isNotBlank() && message.parts.lastOrNull()?.t == Part.TEXT) } else null
        if (now != null) NowLine(now, reachNow())
        else if (answered && !told.isNullOrBlank()) Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(SmallBox).background(look.card).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(told.trim().replace(Regex("[*_`#]"), ""), Modifier.weight(1f).padding(vertical = 10.dp), Type.small, look.soft, lines = 3)
            IconButton(Icons.Cross, "Put away", { answered = false }, color = look.soft, iconSize = 17.dp)
        }
        if (site.wrong.isNotEmpty() && run == null) Row(
            Modifier.padding(top = 10.dp).clip(SmallBox).background(look.warnWash).clickable(role = Role.Button) { app.stage.open { WrongSheet(app, it, chat, site) } }.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Sign(Icons.Alert, color = look.warn, size = 17.dp)
            Words(if (site.wrong.size == 1) "1 error on this page" else "${site.wrong.size} errors on this page", Modifier.padding(start = 8.dp), Type.small, look.warn)
        }
        if (draft.pictures.isNotEmpty()) CallAttachments(app, key, draft)
        Row(Modifier.padding(top = 10.dp).fillMaxWidth().boxed(look.card, look.line, RoundedCornerShape(20.dp)).padding(8.dp), verticalAlignment = Alignment.Bottom) {
            IconButton(Icons.Pen, "Draw on the page", {
                feel.tick()
                app.act {
                    val picture = app.keepPicture(pictureOf(context, web), "Website")
                    app.draft(key) { it.copy(pictures = it.pictures + picture) }
                    app.stage.open { PictureEditor(app, it, key, picture) }
                }
            }, fill = look.raised, enabled = site.seen && !site.gone, iconSize = 20.dp)
            Field(words, "What should change?", Modifier.weight(1f), Type.body, single = false, maxLines = 4, fill = Color.Transparent)
            val ready = words.text.isNotBlank() || draft.pictures.isNotEmpty()
            if (run != null && !ready) Box(
                Modifier.size(40.dp).clip(SmallBox).background(look.raised).clickable(role = Role.Button) { feel.catch(); app.act { app.sourceOf(chat.id)?.stop(chat.id, run) } }.semantics { contentDescription = "Stop" }, Alignment.Center,
            ) { Box(Modifier.size(13.dp).clip(RoundedCornerShape(3.dp)).background(look.ink)) }
            else IconButton(Icons.ArrowUp, "Send", { send() }, color = if (ready) Color.White else look.faint, fill = if (ready) look.send else look.raised, enabled = ready, iconSize = 22.dp)
        }
    }
}

@Composable
private fun WrongSheet(app: Hub, layer: Layer, chat: Place, site: Site) = Sheet(layer, "Errors on this page", actions = {
    WideButton("Fix them", {
        layer.close()
        app.sendDraft(chat.id, Draft("The page http://localhost:${LocalPage.of(site.url)?.port ?: ""}${site.path} shows these errors. Please fix them.\n\n```\n${site.wrong.joinToString("\n")}\n```"))
        site.wrong.clear()
    }, kind = Look3.MAIN, height = 40.dp)
}) {
    LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(site.wrong) { Words(it, Modifier.fillMaxWidth().clip(SmallBox).background(look.card).padding(12.dp), Type.small.copy(fontFamily = Mono)) }
    }
    SheetEnd()
}

/** The page as it shows right now, whatever draws it: a plain copy misses video and 3D. */
private suspend fun pictureOf(context: Context, web: WebView): Bitmap {
    val place = IntArray(2).also(web::getLocationInWindow)
    val picture = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
    val window = (context as Activity).window
    val result = suspendCancellableCoroutine { waiting ->
        PixelCopy.request(window, Rect(place[0], place[1], place[0] + web.width, place[1] + web.height), picture, { waiting.resume(it) }, Handler(Looper.getMainLooper()))
    }
    if (result != PixelCopy.SUCCESS) throw IOException("The page can't be copied right now.")
    return picture.copy(Bitmap.Config.ARGB_8888, false).also { it.setHasAlpha(false) }
}

private const val WIDE = "(function(on){var h=document.head;if(!h)return;var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';h.append(m)}if(m.dataset.own===undefined)m.dataset.own=m.content;m.content=on?'width=1280':m.dataset.own})"

private fun WebView.widen(on: Boolean) = evaluateJavascript("$WIDE($on)", null)

@SuppressLint("SetJavaScriptEnabled")
private fun webFor(context: Context, site: Site, doorway: Doorway, leave: (String) -> Unit) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.mediaPlaybackRequiresUserGesture = false
    // Only connections that carry the word are let through (line/Visit.kt). Some leave the browser's name out and bring the cookie.
    settings.userAgentString += " Taude/${doorway.word}"
    CookieManager.getInstance().setCookie("http://localhost", "taude-door=${doorway.word}; Path=/; HttpOnly; SameSite=Lax")
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val link = request.url.toString()
            if (LocalPage.of(link) != null) return false
            // Another website is no business of this page. An app may only be opened by the person's own tap.
            if (request.isForMainFrame && request.hasGesture()) leave(link)
            return request.isForMainFrame
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            site.wrong.clear()
            site.gone = false
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (site.wide) view.widen(true)
            site.seen = true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            site.url = url
            site.back = view.canGoBack()
            site.ahead = view.canGoForward()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) site.gone = true
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, answer: WebResourceResponse) {
            // Browsers ask for an icon by themselves; that there is none is no mistake of the page.
            if (!request.isForMainFrame && request.url.path != "/favicon.ico") site.note("${request.method} ${request.url.path} was answered with ${answer.statusCode}")
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            // Android's own page about an error has a name too.
            if (!site.gone) site.title = title.orEmpty().takeUnless { it.startsWith("localhost") || it.startsWith("http") || it == "about:blank" }.orEmpty()
        }

        override fun onProgressChanged(view: WebView, now: Int) { site.loading = now / 100f }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            val said = message.message()
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && !said.startsWith("Failed to load resource"))
                site.note("$said\n${LocalPage.of(message.sourceId())?.path?.ifEmpty { "/" } ?: message.sourceId()}:${message.lineNumber()}")
            return true
        }
    }
}

private fun Site.note(what: String) { if (wrong.size < 30 && what !in wrong) wrong += what.take(2000) }

/** What the websites of a computer kept on this phone: nothing of it stays when the link is gone. */
fun forgetSites() = runCatching {
    WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies(null)
}
