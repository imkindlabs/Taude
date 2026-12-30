// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Here
import app.bleep.data.Model
import app.bleep.data.Models
import app.bleep.data.Reach
import app.bleep.data.Tabs
import app.bleep.nav.Place
import app.bleep.phone.Access
import app.bleep.phone.Fetch
import app.bleep.phone.Fit
import app.bleep.phone.Fits
import app.bleep.phone.House
import app.bleep.phone.Hugging
import app.bleep.phone.Listing
import app.bleep.phone.Net
import app.bleep.phone.Offer
import app.bleep.phone.Online
import app.bleep.phone.Order
import app.bleep.phone.Own
import app.bleep.phone.Pace
import app.bleep.phone.Shelf
import app.bleep.phone.Sight
import app.bleep.phone.Size
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// --- Looking for models ------------------------------------------------------------------------------

/** What is being looked for on Hugging Face. It outlives the page, so coming back finds everything as it was. */
object Finding {
    val words = TextFieldState()
    var order by mutableStateOf<Order?>(null)
    /** Only what runs on this phone. */
    var fitting by mutableStateOf(true)
    var found by mutableStateOf<List<Online>?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var next: String? = null
    private var asked: Any? = null
    val more get() = next != null

    suspend fun look(app: Hub, again: Boolean = false) {
        val text = words.text.toString().trim()
        val by = order ?: return
        val want = Triple(by, text, fitting)
        if (!again && asked == want && found != null) return
        busy = true
        problem = null
        try {
            val hugging = app.phone.hugging
            val listing = Hugging.meant(text)?.let { repo ->
                // A name or a link leads to that very model, or to what others made of it for programs like this one.
                hugging.one(repo)?.let { Listing(listOf(it)) } ?: hugging.conversions(repo).takeIf { it.models.isNotEmpty() }
            } ?: hugging.list(by, text, limit(app))
            found = null
            add(app, listing)
            asked = want
        } catch (gone: CancellationException) {
            throw gone
        } catch (no: IOException) {
            found = null
            problem = no.message
        } finally {
            busy = false
        }
    }

    private fun limit(app: Hub) = if (fitting) app.phone.fits.largest else null

    /** Takes in what came, and asks on while there is hardly anything new in it. */
    private suspend fun add(app: Hub, first: Listing) {
        var listing = first
        var tries = 0
        val fresh = ArrayList<Online>()
        val seen = found.orEmpty().mapTo(HashSet()) { it.repo }
        while (true) {
            fresh += listing.models.filter { seen.add(it.repo) }
            val on = listing.next
            if (fresh.size >= 8 || on == null || ++tries > 4) break
            listing = try { app.phone.hugging.more(on, words.text.isNotBlank(), limit(app)) } catch (no: IOException) { if (fresh.isEmpty()) throw no else break }
        }
        found = found.orEmpty() + fresh
        next = listing.next
    }

    suspend fun more(app: Hub) {
        val from = next ?: return
        if (busy) return
        busy = true
        try {
            val listing = app.phone.hugging.more(from, words.text.isNotBlank(), limit(app))
            if (from == next) add(app, listing)
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            // What is there stays; scrolling on asks again.
        } finally {
            busy = false
        }
    }
}

/** A file from elsewhere on the phone that is being copied in. */
private object Taking {
    var name by mutableStateOf<String?>(null)
    var share by mutableStateOf<Float?>(null)
    var job: Job? = null

    fun begin(app: Hub, from: Uri) {
        if (job?.isActive == true) return app.stage.say("One file is still being copied.")
        job = app.act {
            val resolver = app.app.contentResolver
            var size: Long? = null
            name = "Model"
            try {
                try {
                    resolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                        if (it.moveToFirst()) {
                            name = it.getString(0) ?: "Model"
                            if (!it.isNull(1)) size = it.getLong(1)
                        }
                    }
                    val whole = size
                    val own = app.phone.shelf.take(name!!, whole, { resolver.openInputStream(from) ?: throw IOException("This file can't be read.") }) { done -> share = whole?.takeIf { it > 0 }?.let { done / it.toFloat() } }
                    app.stage.say("${own.name} is ready", "Chat") { chatWith(app, own) }
                } catch (no: SecurityException) {
                    throw IOException("This file can't be read.", no)
                }
            } finally {
                name = null
                share = null
            }
        }
    }
}

fun chatWith(app: Hub, own: Own) {
    app.set { it.copy(model = Here.PHONE + own.id) }
    app.go(Place(Tabs.CHAT))
}

private fun fitWords(fit: Fit) = when (fit) {
    Fit.WELL -> "Runs well"
    Fit.TIGHT -> "Tight"
    Fit.TOO_BIG -> "Too big"
}

@Composable
private fun fitColor(fit: Fit) = when (fit) {
    Fit.WELL -> look.green
    Fit.TIGHT -> look.amber
    Fit.TOO_BIG -> look.warn
}

fun count(n: Long) = when {
    n >= 10_000_000 -> "${n / 1_000_000}M"
    n >= 1_000_000 -> "%.1fM".format(Locale.US, n / 1e6)
    n >= 1_000 -> "${n / 1_000}k"
    else -> "$n"
}

/** Seven billion as 7B. */
private fun large(params: Long) = if (params >= 1_000_000_000) "%.1fB".format(Locale.US, params / 1e9).replace(".0B", "B") else "${params / 1_000_000}M"

// --- The page ------------------------------------------------------------------------------------------

/** What a key brings, in a few words: "312 models, 8 for images". */
fun offer(access: Access): String {
    val (chat, paint) = access.models to access.painters
    val one = (chat + paint).singleOrNull()
    return when {
        one != null -> modelName(one.name.ifBlank { one.id }) + if (paint.isEmpty()) "" else ", for images"
        paint.isEmpty() -> "${chat.size} models"
        chat.isEmpty() -> "${paint.size} models for images"
        else -> "${chat.size} model${if (chat.size == 1) "" else "s"}, ${paint.size} for images"
    }
}

/** All models of this phone: those that lie on it, those on their way, those behind a key, and all there are to find. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsPage(app: Hub) {
    val phone = app.phone
    val own by phone.shelf.own.collectAsStateWithLifecycle()
    val fetches by phone.shelf.fetches.collectAsStateWithLifecycle()
    val keys by phone.keys.all.collectAsStateWithLifecycle()
    val now by phone.engine.now.collectAsStateWithLifecycle()
    val remote by app.remote.collectAsStateWithLifecycle()
    val models = remote?.models?.collectAsStateWithLifecycle()?.value ?: Models()
    val computer = remote?.computer?.collectAsStateWithLifecycle()?.value?.name.orEmpty()
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        // Who has none yet is best off with what many use; who has some wants to know what is new.
        if (Finding.order == null) Finding.order = if (own.isEmpty()) Order.MOST else Order.TRENDING
        var typed = Finding.words.text.toString()
        snapshotFlow { Triple(Finding.order, Finding.words.text.toString(), Finding.fitting) }.collectLatest { (_, text, _) ->
            if (text != typed) delay(350)
            typed = text
            Finding.look(app)
        }
    }
    val end by remember { derivedStateOf { list.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 6 } } }
    val found = Finding.found
    LaunchedEffect(end, found?.size) { if (end && found != null) Finding.more(app) }

    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = under + 8.dp)) {
        item("own") {
            Group(title = "On this phone", note = if (!phone.engine.able) "This phone can't run models itself: that needs a processor of 64 bits. With an API key or a computer it works all the same." else if (own.isEmpty() && fetches.isEmpty()) "Nothing yet. Pick one below: it is downloaded once and then works without internet, and nothing you write leaves the phone." else null) {
                own.forEach { model -> OwnRow(app, model, running = now?.id == model.id) }
                fetches.forEach { FetchRow(app, it) }
                Taking.name?.let { name -> TakingRow(name) }
            }
        }
        item("keys") {
            Group(Modifier.padding(top = 20.dp), title = "With an API key") {
                keys.forEach { access ->
                    Line(access.name, detail = offer(access), start = { KeyLogo(access) }, onClick = { app.stage.open { AccessSheet(app, it, access.id) } })
                }
                Line("Add an API key", icon = Icons.Key, detail = if (keys.isEmpty()) "OpenRouter, Anthropic, OpenAI, Google, a server of your own and others" else null, onClick = { app.stage.open { AddKeySheet(app, it) } }, value = "")
            }
        }
        // What the computer has is started on its own page.
        if (remote != null) item("computer") {
            Group(Modifier.padding(top = 20.dp), title = "On ${app.worker()}") {
                // Bleep's own, or a server of one's own beside it. What ran before the computer went away says nothing.
                val running = if (remote?.reach?.collectAsStateWithLifecycle()?.value != Reach.HERE) null else models.now?.let { it.name ?: it.id } ?: models.models.firstOrNull { it.near && it.state == "on" }?.name
                Line(
                    computer, icon = Icons.Computer,
                    detail = if (running != null) "${modelName(running)} is running" else if (models.models.isEmpty()) "No models yet" else if (models.models.size == 1) "One model" else "${models.models.size} models",
                    onClick = { app.go(Place(Tabs.COMPUTER)) },
                )
            }
        }
        if (phone.engine.able) {
            item("find") {
                Column(Modifier.padding(top = 24.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                    Words("Find models", Modifier.padding(start = 12.dp), Type.section, look.soft)
                    // The keyboard leaves little room, so what is found moves up to be seen.
                    SearchField(Finding.words, "Name, maker or a link", Modifier.onFocusChanged { if (it.isFocused) scope.launch { list.animateScrollToItem(if (remote != null) 3 else 2) } }, look.card)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Order.TRENDING to "Trending", Order.NEW to "New", Order.MOST to "Most used").forEach { (order, name) ->
                            Pick(name, Finding.order == order) { Finding.order = order }
                        }
                        Pick("Runs here", Finding.fitting, tick = true) { Finding.fitting = !Finding.fitting }
                    }
                }
            }
            val problem = Finding.problem
            when {
                problem != null -> item("problem") {
                    Row(Modifier.fillMaxWidth().boxed(look.card, look.line).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Words(problem, Modifier.weight(1f).padding(vertical = 14.dp), Type.small, look.soft)
                        Tap("Try again") { scope.launch { Finding.look(app, again = true) } }
                    }
                }
                found == null -> item("wait") { Words("Asking Hugging Face", Modifier.padding(12.dp), Type.small, look.soft) }
                found.isEmpty() -> item("none") { Words(if (Finding.fitting) "Nothing that runs on this phone goes by that name." else "Nothing goes by that name.", Modifier.padding(12.dp), Type.small, look.soft) }
                else -> itemsIndexed(found, { _, one -> one.repo }, { _, _ -> "online" }) { i, one ->
                    OnlineRow(app, one, own.any { it.repo == one.repo }, Modifier.padding(bottom = if (i == found.lastIndex) 0.dp else 2.dp).clip(joinedDown(i == 0, i == found.lastIndex)))
                }
            }
        }
    }
}

/** A choice that shows as a small box; what is chosen is blue. */
@Composable
private fun Pick(name: String, on: Boolean, tick: Boolean = false, onClick: () -> Unit) {
    val feel = touch
    Row(
        Modifier.clip(SmallBox).background(if (on) look.blueWash else look.card).clickable(role = if (tick) Role.Checkbox else Role.RadioButton) { feel.tick(); onClick() }.then(said(on)).heightIn(min = 40.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tick && on) Sign(Icons.Tick, Modifier.padding(end = 6.dp), look.blue, 15.dp)
        Words(name, style = Type.button.copy(fontSize = Type.small.fontSize), color = if (on) look.blue else look.soft, lines = 1)
    }
}

@Composable
private fun OwnRow(app: Hub, own: Own, running: Boolean) = Line(
    modelName(own.name), detail = listOfNotNull(own.label.ifEmpty { null }, Shelf.gigabytes(own.size + own.eyesSize), own.tps?.let { "${pace(it)} tok/s" }, "in memory".takeIf { running }).joinToString(" · "),
    start = { Logo(makerOf(own.name), modelName(own.name), size = 30.dp) }, onClick = { app.stage.open { OwnSheet(app, it, own.id) } },
    end = { Tap("Chat") { chatWith(app, own) } },
)

@Composable
private fun TakingRow(name: String) = Column(Modifier.fillMaxWidth().background(look.card).padding(16.dp, 12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Words(name, style = Type.row, lines = 1)
            Words("Copying it into Bleep" + (Taking.share?.let { " · ${(it * 100).roundToInt()} %" } ?: ""), style = Type.note, color = look.soft)
        }
        IconButton(Icons.Cross, "Stop copying", { Taking.job?.cancel() }, color = look.soft, iconSize = 18.dp)
    }
    Taking.share?.let { Meter(it, Modifier.padding(top = 10.dp)) }
}

private fun lasting(seconds: Long) = when {
    seconds < 60 -> "less than a minute left"
    seconds < 3600 -> "${(seconds + 30) / 60} min left"
    else -> "%.1f h left".format(Locale.US, seconds / 3600.0)
}

fun loadingWords(fetch: Fetch, pace: Pace?): String {
    val done = pace?.done ?: 0
    return when {
        fetch.problem != null -> fetch.problem
        fetch.paused -> "Paused at ${Shelf.gigabytes(done)} of ${Shelf.gigabytes(fetch.size)}"
        pace?.what == Pace.WIFI -> "Waits for Wi-Fi, ${Shelf.gigabytes(fetch.size - done)} to go"
        pace?.what == Pace.OFFLINE -> "No internet. It goes on by itself"
        pace?.what == Pace.CHECKING -> "Checking the file"
        pace == null || pace.what == Pace.QUEUED -> if (done > 0) "Waits its turn, ${Shelf.gigabytes(fetch.size - done)} to go" else "Waits its turn, ${Shelf.gigabytes(fetch.size)}"
        pace.speed == 0L -> if (done > 0) "${Shelf.gigabytes(done)} of ${Shelf.gigabytes(fetch.size)}" else "Starting, ${Shelf.gigabytes(fetch.size)}"
        else -> "${Shelf.gigabytes(done)} of ${Shelf.gigabytes(fetch.size)} · ${lasting((fetch.size - done) / pace.speed)}"
    }
}

/** One on its way: how far it is, and a hand to stop it. */
@Composable
private fun FetchRow(app: Hub, fetch: Fetch) {
    val shelf = app.phone.shelf
    val pace = shelf.paces.collectAsStateWithLifecycle().value[fetch.id]
    val done = pace?.done ?: 0
    val stands = fetch.paused || fetch.problem != null
    Column(Modifier.fillMaxWidth().background(look.card).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(makerOf(fetch.name), modelName(fetch.name), size = 30.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Words(if (fetch.into != null) "${modelName(fetch.name)}: pictures" else modelName(fetch.name), style = Type.row, lines = 1)
                Words(loadingWords(fetch, pace), style = Type.note, color = if (fetch.problem != null) look.warn else look.soft)
            }
            IconButton(if (stands) Icons.Play else Icons.Pause, if (stands) "Go on" else "Pause", { if (stands) shelf.resume(fetch.id) else shelf.pause(fetch.id) }, color = look.soft, iconSize = 18.dp)
            IconButton(Icons.Cross, "Give it up", {
                app.stage.open { Question(it, "Stop this download?", if (done > 0) "What is here of it is deleted." else null, "Stop it", { shelf.drop(fetch.id) }, warn = true, no = "Go on") }
            }, color = look.soft, iconSize = 18.dp)
        }
        val share by animateFloatAsState(if (fetch.size > 0) done / fetch.size.toFloat() else 0f, tween(400), label = "loaded")
        Meter(share, Modifier.padding(top = 10.dp, end = 10.dp), if (stands) look.faint else look.blueFill)
        if (!stands && pace?.what == Pace.WIFI) Tap("Use mobile data") { shelf.resume(fetch.id, anyNet = true) }
    }
}

@Composable
private fun OnlineRow(app: Hub, one: Online, here: Boolean, modifier: Modifier) {
    val fit = one.params?.let { app.phone.fits.of((it * USUAL_BYTES).toLong(), it) }
    Line(
        modelName(one.name), modifier,
        detail = listOfNotNull(
            one.owner, one.params?.let(::large),
            if (Finding.order == Order.NEW) day(one.day)?.let(::ago) else "${count(one.downloads)} downloads",
        ).joinToString(" · "),
        start = { Logo(makerOf(one.repo), modelName(one.name), size = 30.dp) }, onClick = { app.stage.open { OnlineSheet(app, it, one) } },
        end = {
            if (one.sees) Sign(Icons.Images, Modifier.padding(end = 8.dp).semantics { contentDescription = "Sees pictures" }, look.faint, 15.dp)
            if (here) Words("Here", style = Type.note, color = look.blue) else if (fit != null && !(Finding.fitting && fit == Fit.WELL)) Words(fitWords(fit), style = Type.note, color = fitColor(fit))
        },
    )
}

/** What a number of the model takes in the size most people use. */
private const val USUAL_BYTES = 0.62

private fun day(text: String): Long? = runCatching { LocalDate.parse(text).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()

/** The buttons in the header of the page. */
@Composable
fun ModelsActions(app: Hub) {
    val at = rememberAnchor()
    IconButton(Icons.Plus, "Add a model", { app.stage.open { AddWindow(app, it, at) } }, Modifier.anchor(at), fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 23.dp)
}

@Composable
private fun AddWindow(app: Hub, layer: Layer, at: Anchor) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from -> layer.close(); if (from != null) Taking.begin(app, from) }
    Window(layer, at.bounds, 280.dp, "Add a model") {
        WindowRow("Open a file", { open.launch(arrayOf("*/*")) }, Icons.FolderOpen, "A GGUF model from this phone", enabled = app.phone.engine.able)
        WindowRow("Add an API key", { layer.close(); app.stage.open { AddKeySheet(app, it) } }, Icons.Key, "Models of a company or your own server")
    }
}

// --- One model out there -------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineSheet(app: Hub, layer: Layer, one: Online) {
    val context = LocalContext.current
    val phone = app.phone
    val own by phone.shelf.own.collectAsStateWithLifecycle()
    val fetches by phone.shelf.fetches.collectAsStateWithLifecycle()
    var tries by remember { mutableStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    val offer by produceState<Offer?>(null, tries) {
        problem = null
        try { value = phone.hugging.offer(one.repo) } catch (no: IOException) { problem = no.message }
    }
    // The file knows best, and until it is here the numbers of its makers do.
    val best = remember(offer) { offer?.let { phone.fits.best(it.sizes, one.params) } }
    var picked by remember { mutableStateOf<String?>(null) }
    val size = offer?.sizes?.firstOrNull { it.label == picked } ?: best
    val eyes = remember(offer) { offer?.eyes?.filter { it.whole && it.pieces.size == 1 }?.let { all -> all.firstOrNull { Fits.bits(it.label) == 8 } ?: all.minByOrNull { it.bytes } } }
    fun rate(size: Size, with: Size? = null) = phone.fits.of(size.bytes + (with?.bytes ?: 0), one.params)
    var looks by remember { mutableStateOf<Boolean?>(null) }
    val withEyes = eyes?.takeIf { looks ?: (size != null && rate(size, it) == Fit.WELL) }
    val known = one.arch == null || phone.engine.knows(one.arch)
    val quick = own.filter { it.tps != null }.maxByOrNull { it.at }
    fun about(size: Size, fit: Fit) = listOfNotNull(
        Shelf.gigabytes(size.bytes), if (!size.whole) "Not all of it is there" else if (size.label == best?.label) "Best for this phone" else null,
        // Measured with another model on this very phone.
        quick?.takeIf { fit != Fit.TOO_BIG }?.let { "about ${Fits.speed(size.bytes, it.size, it.tps!!).coerceAtLeast(1.0).roundToInt()} tok/s" },
    ).joinToString(" · ")
    var all by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Asked for once there is something to tell: that the model is ready. It comes in either way.
    val tell = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { layer.close() }

    fun bring() {
        val chosen = size ?: return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) tell.launch(Manifest.permission.POST_NOTIFICATIONS)
        else layer.close()
        phone.shelf.get(one, chosen, withEyes)
        if (phone.network.value == Net.COSTLY) app.stage.say("It waits for Wi-Fi", "Use mobile data") { phone.shelf.fetches.value.firstOrNull { it.repo == one.repo && it.label == chosen.label }?.let { phone.shelf.resume(it.id, anyNet = true) } }
        else app.stage.say("${modelName(one.name)} is on its way")
    }
    Sheet(layer, modelName(one.name), actions = { IconButton(Icons.Globe, "Its page on Hugging Face", { openLink(context, phone.hugging.page(one.repo)) }, size = 44.dp, iconSize = 21.dp) }) {
        LazyColumn(Modifier.weight(1f, fill = false), list, contentPadding = PaddingValues(horizontal = 12.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Words(listOfNotNull("by ${one.owner}", day(one.day)?.let(::ago)).joinToString(" · "), style = Type.small, color = look.soft)
                    FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(6.dp)) {
                        one.params?.let { Fact("${large(it)} parameters") }
                        one.context?.let { Fact("Up to ${count(it)} tokens") }
                        if (one.thinks) Fact("Can think", Icons.Brain)
                        if (one.sees || eyes != null) Fact("Sees pictures", Icons.Images)
                        Fact("${count(one.downloads)} downloads")
                    }
                }
            }
            if (!known) item { Note("This is a newer kind of model (${one.arch}) than the engine in this Bleep knows. A newer Bleep may run it.") }
            if (one.gated) item {
                Note("Its makers want to know who downloads it. Agree to their terms on its page, then add your Hugging Face key here.") {
                    Tap("Open its page") { openLink(context, phone.hugging.page(one.repo)) }
                    if (phone.keys.all.collectAsStateWithLifecycle().value.none { it.house == House.HUGGINGFACE }) Tap("Add the key") { app.stage.open { AddKeySheet(app, it, House.HUGGINGFACE) } }
                }
            }
            val sizes = offer?.sizes.orEmpty()
            when {
                problem != null -> item { Note(problem!!) { Tap("Try again") { tries++ } } }
                offer == null -> item { Words("Looking what sizes there are", Modifier.padding(12.dp, 16.dp), Type.small, look.soft) }
                sizes.isEmpty() -> item { Note("There is no file in it that this app could run.") }
                size == null -> item { Note("Its files are not complete yet. Try again later.") }
            }
            // The size that is right for this phone and the button stand first; whoever knows better opens the rest.
            if (size != null) {
                val fit = rate(size, withEyes)
                item("chosen") {
                    Column(Modifier.clip(Box14), Arrangement.spacedBy(2.dp)) {
                        Line(size.label, detail = about(size, fit), start = { Sign(Icons.Box, color = look.soft) }, end = { Words(fitWords(fit), style = Type.note, color = fitColor(fit)) })
                        if (eyes != null) SwitchLine("Let it look at pictures", withEyes != null, { looks = it }, "Takes ${Shelf.gigabytes(eyes.bytes)} more", Icons.Images)
                    }
                }
                item("get") {
                    Column(Modifier.padding(top = 12.dp)) {
                        if (fit != Fit.WELL) Words(
                            if (fit == Fit.TIGHT) "It will need most of the memory, so the phone may close other apps while it runs." else "It needs more memory than this phone has to give. It will most likely be stopped while it starts.",
                            Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp), Type.note, fitColor(fit),
                        )
                        val here = own.any { it.repo == one.repo && it.label == size.label }
                        val coming = fetches.any { it.repo == one.repo && it.label == size.label && it.into == null }
                        WideButton(
                            if (here) "It is on this phone" else if (coming) "It is on its way" else "Download ${Shelf.gigabytes(size.bytes + (withEyes?.bytes ?: 0))}",
                            {
                                if (fit != Fit.TOO_BIG) bring()
                                else app.stage.open { Question(it, "Download it anyway?", "Most likely it can't run on this phone.", "Download", { bring() }) }
                            },
                            Modifier.fillMaxWidth(), Look3.MAIN, known && !here && !coming, Icons.Download.takeIf { !here && !coming }, 52.dp,
                        )
                    }
                }
            }
            if (sizes.size > 1) {
                item("more") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(SmallBox).clickable(role = Role.Button) { all = !all }.padding(12.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Words("All ${sizes.size} sizes", Modifier.weight(1f), Type.section, look.soft)
                        Sign(if (all) Icons.ChevronUp else Icons.ChevronDown, color = look.soft, size = 18.dp)
                    }
                }
                if (all) itemsIndexed(sizes, { _, it -> it.label }) { i, it ->
                    val fit = rate(it)
                    val on = it.label == size?.label
                    Line(
                        it.label, Modifier.padding(bottom = if (i == sizes.lastIndex) 0.dp else 2.dp).clip(joinedDown(i == 0, i == sizes.lastIndex)).then(said(on)), color = if (on) look.blue else look.ink, enabled = it.whole,
                        detail = about(it, fit), onClick = { picked = it.label; scope.launch { list.animateScrollToItem(0) } }, start = { Dot(on) }, end = { Words(fitWords(fit), style = Type.note, color = fitColor(fit)) },
                    )
                }
            }
        }
        SheetEnd()
    }
}

/** The mark of the one that is chosen. */
@Composable
private fun Dot(on: Boolean) = Box(Modifier.size(20.dp).boxed(if (on) look.blueFill else look.raised, if (on) look.blueFill else look.line, RoundedCornerShape(6.dp)), Alignment.Center) {
    if (on) Sign(Icons.Tick, color = androidx.compose.ui.graphics.Color.White, size = 14.dp)
}

@Composable
private fun Fact(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) = Row(Modifier.clip(RoundedCornerShape(8.dp)).background(look.card).padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) Sign(icon, Modifier.padding(end = 5.dp), look.soft, 14.dp)
    Words(text, style = Type.note, color = look.soft, lines = 1)
}

@Composable
private fun Note(text: String, buttons: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).boxed(look.card, look.line).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = if (buttons == null) 12.dp else 4.dp)) {
    Words(text, style = Type.small)
    if (buttons != null) Row(Modifier.padding(start = 0.dp), Arrangement.spacedBy(6.dp)) { buttons() }
}

// --- One model on this phone ---------------------------------------------------------------------------

@Composable
private fun OwnSheet(app: Hub, layer: Layer, id: String) {
    val context = LocalContext.current
    val phone = app.phone
    val own = phone.shelf.own.collectAsStateWithLifecycle().value.firstOrNull { it.id == id }
    LaunchedEffect(own == null) { if (own == null) layer.close() }
    if (own == null) return
    val now by phone.engine.now.collectAsStateWithLifecycle()
    val fetches by phone.shelf.fetches.collectAsStateWithLifecycle()
    // Only its makers know whether there is a part that looks at pictures. Without internet nothing is offered.
    val eyes by produceState<Size?>(null, own.eyes) {
        value = if (own.eyes != null || own.repo == null) null else try {
            phone.hugging.offer(own.repo).eyes.filter { it.whole && it.pieces.size == 1 }.let { all -> all.firstOrNull { Fits.bits(it.label) == 8 } ?: all.minByOrNull { it.bytes } }
        } catch (_: IOException) { null }
    }
    Sheet(layer, modelName(own.name)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).animateContentSize(), Arrangement.spacedBy(16.dp)) {
            Words(listOfNotNull(own.label.ifEmpty { null }, Shelf.gigabytes(own.size + own.eyesSize), own.tps?.let { "${pace(it)} tok/s last time" }).joinToString(" · "), Modifier.fillMaxWidth(), Type.small, look.soft, align = androidx.compose.ui.text.style.TextAlign.Center)
            if (!phone.engine.knows(own.head.arch)) Note("This is a newer kind of model (${own.head.arch}) than the engine in this Bleep knows. A newer Bleep may run it.")
            WideButton("Chat with it", { layer.close(); chatWith(app, own) }, Modifier.fillMaxWidth(), Look3.MAIN, icon = Icons.Chat, height = 52.dp)
            val usual = own.copy(context = null).let(phone::contextOf)
            val params = own.head.params.takeIf { it > 0 }
            // Those that would hardly start are left out.
            val able = Fits.STEPS.filter { (own.head.context == null || it <= own.head.context) && phone.fits.of(own.size + own.eyesSize, params, own.head.perToken, it) != Fit.TOO_BIG }.takeLast(4)
            if (able.size > 1) Group {
                Several("How much of a chat it holds", able.map { it to count(it.toLong()) }, own.context ?: usual, "Counted in tokens, which are pieces of words. More takes more memory.") { to -> phone.shelf.update(own.id) { it.copy(context = to.takeIf { it != usual }) } }
            }
            Group {
                if (own.eyes != null) Several("How it looks at pictures", listOf(Sight.QUICK to "Quickly", Sight.CLOSE to "Closely"), own.detail ?: Sight.QUICK, "Closely is for small print, and takes several times as long and more battery.") { to -> phone.shelf.update(own.id) { it.copy(detail = to.takeIf { it != Sight.QUICK }) } }
                else eyes?.let { part ->
                    val coming = fetches.any { it.into == own.id }
                    Line("Let it look at pictures", icon = Icons.Images, detail = if (coming) "On its way" else "Downloads ${Shelf.gigabytes(part.bytes)} more", enabled = !coming, value = "", onClick = { phone.shelf.getEyes(own, part) })
                }
                if (own.repo != null) Line("Its page on Hugging Face", icon = Icons.Globe, onClick = { openLink(context, phone.hugging.page(own.repo)) })
                if (now?.id == own.id) Line("Let go of its memory", detail = "It starts again with your next message", icon = Icons.Power, value = "", onClick = { if (phone.engine.busy) app.stage.say("It is answering right now.") else phone.ease() })
                Line("Delete it", icon = Icons.Bin, color = look.warn, onClick = {
                    app.stage.open { Question(it, "Delete ${modelName(own.name)}?", "It frees ${Shelf.gigabytes(own.size + own.eyesSize)}. Your chats with it stay.", "Delete", { if (now?.id == own.id) phone.ease(); phone.shelf.remove(own) }, warn = true) }
                })
            }
        }
        SheetEnd()
    }
}

// --- API keys ------------------------------------------------------------------------------------------

/** First whose key it is, then the key itself. [then] hands it on to a cloud machine. */
@Composable
fun AddKeySheet(app: Hub, layer: Layer, first: House? = null, pictures: Boolean = false, then: ((Access) -> Unit)? = null) {
    var house by remember { mutableStateOf(first) }
    val houses = if (pictures) House.entries.filter { it.paints } else House.entries
    val chosen = house
    layer.onBack = { if (house != null && first == null) { house = null; true } else false }
    if (chosen == null) Sheet(layer, "Add an API key") {
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(horizontal = 12.dp)) {
            itemsIndexed(houses, { _, it -> it.name }) { i, it ->
                Line(it.title, Modifier.padding(bottom = 2.dp).clip(joinedDown(i == 0, i == houses.lastIndex)), detail = when (it) {
                    House.OPENROUTER -> "Models of nearly every company with one key"
                    House.OWN -> if (pictures) "One that makes pictures the way OpenAI's does" else "llama.cpp, Ollama, LM Studio, vLLM and others"
                    else -> null
                }, start = { if (it == House.OWN) Box(Modifier.size(30.dp), Alignment.Center) { Sign(Icons.Computer, color = look.soft) } else Logo(connectionMaker(it.kind), it.title, size = 30.dp) }, onClick = { house = it })
            }
        }
        SheetEnd()
    } else KeySheet(app, layer, chosen, if (first == null) ({ house = null }) else null, pictures, then)
}

@Composable
private fun KeySheet(app: Hub, layer: Layer, house: House, onBack: (() -> Unit)?, pictures: Boolean, then: ((Access) -> Unit)?) {
    val context = LocalContext.current
    val key = remember { TextFieldState() }
    val address = remember { TextFieldState() }
    var anthropic by remember { mutableStateOf(house.anthropic) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val mine = house == House.OWN
    val ready = !busy && if (mine) address.text.isNotBlank() else key.text.isNotBlank()
    fun connect() {
        if (!ready) return
        busy = true
        problem = null
        app.scope.launch {
            try {
                val access = app.phone.keys.add(house, key.text.toString(), address.text.toString(), anthropic = anthropic)
                layer.close()
                if (then != null) then(access)
                else if (pictures) when (access.painters.size) {
                    0 -> app.stage.say("${access.name} is connected, but it has no model that makes pictures.")
                    1 -> { app.set { it.copy(painter = painterId(access, access.painters[0])) }; app.stage.say("${access.name} is connected") }
                    else -> app.stage.open { PaintersSheet(app, it, access.id) }
                }
                else if (access.models.isEmpty()) app.stage.say("${access.name} is connected. Its models make pictures.", "Images") { app.go(Place(Tabs.IMAGES)) }
                else if (access.models.size == 1) {
                    val model = app.here.models.value.models.firstOrNull { it.id.startsWith("${Here.BEHIND}${access.id}::") }
                    if (model != null) pickModel(app, Place(Tabs.CHAT), model)
                    app.stage.say("${access.name} is connected", "Chat") { app.go(Place(Tabs.CHAT)) }
                } else app.stage.open { KeyedSheet(app, it, Place(Tabs.CHAT), access.id) }
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                problem = no.message ?: "That didn't work."
            } finally {
                busy = false
            }
        }
    }
    Sheet(layer, house.title, onBack = onBack) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            val plain = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
            if (mine) Field(address, if (then == null) "Address, such as 192.168.1.20:8080" else "Address, such as https://models.example.com", Modifier.fillMaxWidth(), options = plain, onDone = { connect() })
            Field(key, if (mine) "Key, if it wants one" else "Paste your key", Modifier.fillMaxWidth(), icon = Icons.Key, secret = true, onDone = { connect() })
            if (mine && !pictures) Column(Modifier.clip(Box14)) { SwitchLine("It speaks Anthropic's form", anthropic, { anthropic = it }, "Most servers speak OpenAI's") }
            problem?.let { Words(it, style = Type.small, color = look.warn) }
            Words(when {
                then != null && mine -> "The machine has to reach it too, so an address at home does not work. The key is kept in this phone's own safe and on the machine."
                then != null -> "The key is kept in this phone's own safe and on the machine. What you write goes from there to ${house.title}, which may charge you for it."
                mine -> "Your phone talks to it directly. The key is kept in this phone's own safe."
                else -> "The key is kept in this phone's own safe. What you write goes straight from here to ${house.title}, which may charge you for it."
            }, style = Type.note, color = look.soft)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (house.keys.isNotEmpty()) WideButton("Get a key", { openLink(context, house.keys) }, Modifier.weight(1f), icon = Icons.Globe)
                WideButton(if (busy) "Trying it" else "Connect", { connect() }, Modifier.weight(1f), Look3.MAIN, ready)
            }
        }
        SheetEnd()
    }
}

/** The sign of a company, or a computer for a server of one's own. */
@Composable
fun KeyLogo(access: Access) {
    if (access.house != House.OWN) return Logo(connectionMaker(access.kind), access.name, size = 30.dp)
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(5.dp)).background(look.pressed), Alignment.Center) { Sign(Icons.Computer, color = look.soft, size = 18.dp) }
}

@Composable
private fun RenameKey(app: Hub, layer: Layer, access: Access) {
    val name = remember { TextFieldState(access.name) }
    fun keep() = app.phone.keys.rename(access.id, name.text.toString())
    Question(layer, "Rename", null, "Keep", { keep() }, enabled = name.text.isNotBlank()) {
        Field(name, "Name", Modifier.padding(top = 14.dp).fillMaxWidth(), onDone = { if (name.text.isNotBlank()) { layer.close(); keep() } })
    }
}

@Composable
private fun AccessSheet(app: Hub, layer: Layer, id: String) {
    val access: Access = app.phone.keys.all.collectAsStateWithLifecycle().value.firstOrNull { it.id == id } ?: return LaunchedEffect(Unit) { layer.close() }
    var asking by remember { mutableStateOf(false) }
    Sheet(layer, access.name) {
        Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
            if (access.models.isNotEmpty()) Line("Choose a model", detail = if (access.models.size == 1) "There is one" else "${access.models.size} to choose from", icon = Icons.Chat, onClick = { layer.close(); app.stage.open { KeyedSheet(app, it, Place(Tabs.CHAT), id) } })
            if (access.painters.isNotEmpty()) Line("Make images", detail = if (access.painters.size == 1) modelName(access.painters[0].name.ifBlank { access.painters[0].id }) else "${access.painters.size} models for that", icon = Icons.Images, onClick = { layer.close(); app.go(Place(Tabs.IMAGES)) })
            Line("Look for new models", detail = if (asking) "Asking ${access.name}" else "Last asked ${ago(access.asked)}", icon = Icons.Again, enabled = !asking, value = "", onClick = {
                asking = true
                app.act { try { app.phone.keys.refresh(id) } finally { asking = false } }
            })
            Line("Rename", icon = Icons.Pencil, value = "", onClick = { app.stage.open { RenameKey(app, it, access) } })
            Line(if (access.house == House.OWN) "Remove this server" else "Remove this key", icon = Icons.Bin, color = look.warn, onClick = {
                app.stage.open { Question(it, if (access.house == House.OWN) "Remove the server?" else "Remove the key?", "Chats with its models stay, but can't go on without another model.", "Remove", { app.phone.keys.remove(id) }, warn = true) }
            })
        }
        SheetEnd()
    }
}

/** All models behind the keys of this phone, or behind one of them. */
@Composable
fun KeyedSheet(app: Hub, layer: Layer, place: Place, only: String? = null) {
    val all = app.here.models.collectAsStateWithLifecycle().value.models
    val chosen = choiceFor(app, place, talkOf(app, if (place.kind == Place.CHAT) place.id else "")).id
    val words = remember { TextFieldState() }
    val typed = words.text.toString().trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val some = remember(all, only, typed) {
        all.filter { it.id.startsWith(if (only == null) Here.BEHIND else "${Here.BEHIND}$only::") }.filter { model -> typed.all { it in model.name.lowercase() || it in model.id.substringAfter("::").substringAfter("::").lowercase() } }
    }
    fun take(model: Model) {
        layer.close()
        pickModel(app, place, model)
        if (!app.places.value.now.sameAs(place)) app.go(place)
    }
    // Hundreds need the whole screen and a search, three do not.
    val many = remember(all, only) { all.count { it.id.startsWith(if (only == null) Here.BEHIND else "${Here.BEHIND}$only::") } } > 8
    Sheet(layer, "Choose a model", full = many) {
        if (many) SearchField(words, "Search ${some.size} models", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f, fill = many), contentPadding = PaddingValues(vertical = 8.dp)) {
            some.groupBy { it.from.orEmpty() }.forEach { (from, models) ->
                if (only == null) item("h-$from") { Heading(from) }
                items(models, { it.id }, { "model" }) { model ->
                    WindowRow(
                        modelName(model.name), { take(model) }, chosen = model.id == chosen, start = { Logo(makerOf(model), modelName(model.name)) },
                        detail = listOfNotNull(model.context?.let { "Holds ${count(it)} tokens" }, "sees pictures".takeIf { model.sees }, "can think".takeIf { model.efforts.isNotEmpty() }).joinToString(" · ").ifEmpty { null },
                    )
                }
            }
            if (some.isEmpty()) item { Words("Nothing goes by that name.", Modifier.padding(20.dp), Type.small, look.soft) }
        }
        SheetEnd()
    }
}

// --- The first minute ----------------------------------------------------------------------------------

/** What someone sees who has nothing yet: three ways to get an answer, and none is the only one. */
@Composable
fun FirstPage(app: Hub) {
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val able = app.phone.engine.able
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = under + 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Mascot("idle", 85.dp, restAfterMs = 20_000)
        Words("Where should the model run?", Modifier.padding(top = 28.dp), Type.big, align = androidx.compose.ui.text.style.TextAlign.Center)
        Words("You can use all three, and switch any time.", Modifier.padding(top = 10.dp), Type.body, look.soft, align = androidx.compose.ui.text.style.TextAlign.Center)
        Column(Modifier.padding(top = 28.dp).widthIn(max = 460.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Way(Icons.Phone, "On this phone", if (able) "Download a model once. It works without internet, and nothing you write leaves the phone." else "This phone's processor is too old for that.", able) { app.go(Place(Tabs.MODELS)) }
            Way(Icons.Computer, "On your computer", "Link Bleep there, and use its models, your projects and its tools from here.") { app.go(Place(Tabs.COMPUTER)) }
            Way(Icons.Key, "With an API key", "Models of OpenRouter, Anthropic, OpenAI and others, straight from this phone.") { app.stage.open { AddKeySheet(app, it) } }
        }
    }
}

@Composable
private fun Way(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, what: String, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().boxed(look.card, look.line).clickable(enabled = enabled, role = Role.Button, onClick = onClick).dim(enabled, 0.5f).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp).clip(SmallBox).background(look.raised), Alignment.Center) { Sign(icon, size = 21.dp) }
    Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
        Words(name, style = Type.row)
        Words(what, Modifier.padding(top = 2.dp), Type.note, look.soft)
    }
    Sign(Icons.ChevronRight, color = look.faint, size = 18.dp)
}
