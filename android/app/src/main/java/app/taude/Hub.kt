// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import app.taude.cloud.Berth
import app.taude.cloud.Cloud
import app.taude.cloud.Join
import app.taude.cloud.Joining
import app.taude.cloud.PhoneKey
import app.taude.cloud.Signer
import app.taude.data.Album
import app.taude.data.Attached
import app.taude.data.Computer
import app.taude.data.Draft
import app.taude.data.DraftFile
import app.taude.data.DraftPicture
import app.taude.data.Files
import app.taude.data.Found
import app.taude.data.Guard
import app.taude.data.Here
import app.taude.data.Home
import app.taude.data.Model
import app.taude.data.Models
import app.taude.data.Newer
import app.taude.data.Reach
import app.taude.data.Remote
import app.taude.data.Rewound
import app.taude.data.Row
import app.taude.data.Settings
import app.taude.data.Source
import app.taude.data.Started
import app.taude.data.Tabs
import app.taude.data.Turn
import app.taude.data.Clips
import app.taude.data.PhoneBoard
import app.taude.data.body
import app.taude.data.isConnection
import app.taude.data.onComputer
import app.taude.data.settle
import app.taude.data.workerOf
import app.taude.line.Box
import app.taude.ui.CloudSheet
import app.taude.ui.forgetSites
import app.taude.line.DeviceKey
import app.taude.line.Direct
import app.taude.line.Line
import app.taude.line.LinkCode
import app.taude.line.NotLinked
import app.taude.line.NearComputer
import app.taude.line.Nearby
import app.taude.line.NotReached
import app.taude.line.Refused
import app.taude.nav.Place
import app.taude.nav.Places
import app.taude.phone.Access
import app.taude.phone.House
import app.taude.phone.Own
import app.taude.phone.Phone
import app.taude.phone.Shelf
import app.taude.phone.Talker
import app.taude.phone.freshNet
import app.taude.ui.Aim
import app.taude.text.Reader
import app.taude.ui.Call
import app.taude.ui.OwnVoice
import app.taude.ui.bringVoice
import app.taude.ui.Speaker
import app.taude.ui.Stage
import app.taude.ui.chatWith
import app.taude.ui.modelName
import app.taude.ui.NEWS
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/** A message on its way: shown in the chat at once, kept until the computer has it. */
@Serializable
data class Outgoing(
    val turn: Turn,
    /** The chat it belongs to, also when the computer has not made that chat yet. */
    val thread: String,
    val draft: Draft,
    val at: Long,
    val problem: String? = null,
    /** The computer could not be reached: it goes by itself when it is back. */
    val waiting: Boolean = false,
    /** Stop the answer going on and let this go first. */
    val atOnce: Boolean = false,
    /** The computer has it; it only has to show up in the chat. */
    val sent: Boolean = false,
)

/** An answered question stays on screen a moment longer than the computer needs to hear it. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class Hub(val app: Application) {
    /**
     * A lost line or a refusal is never a reason to close the app, wherever it was forgotten to be caught. Everything
     * else is a mistake in the app and is not hidden.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, gone ->
        if (gone is IOException) { if (BuildConfig.DEBUG) android.util.Log.w("taude", "nobody caught", gone) }
        else Thread.currentThread().let { it.uncaughtExceptionHandler?.uncaughtException(it, gone) }
    })
    val files = Files(app)
    val stage = Stage()

    // Before the computers: one of them may be a cloud machine, and it is reached at once.
    val signer: Signer = PhoneKey()
    val cloud = Cloud(app)

    private val savedSettings = MutableStateFlow(files.read<Settings>("settings") ?: Settings(news = NEWS))
    val settings = savedSettings.asStateFlow()

    val guard = Guard(files, savedSettings.value.lock, SystemClock::elapsedRealtime) { android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0) }

    private val savedComputers = MutableStateFlow(files.read<List<Computer>>("computers", secret = true) ?: emptyList())
    val computers = savedComputers.asStateFlow()

    /** Counts up whenever trying the line again makes sense. */
    private val nudged = MutableStateFlow(0)

    private val remotes = HashMap<String, Remote>()

    /** The app fell again and again when it was opened: it waits, without a computer, for its owner to say how to go on. */
    val fallen get() = (app as TaudeApp).fallen
    val careful = MutableStateFlow(fallen.again)

    /** The computer in use. */
    val remote: StateFlow<Remote?> = combine(savedComputers, savedSettings, careful) { all, set, careful ->
        if (careful) null else (all.firstOrNull { it.id == set.source } ?: all.firstOrNull())?.let(::remoteOf)
    }.distinctUntilChanged { a, b -> a === b }.stateIn(scope, SharingStarted.Eagerly, null)

    /** What this phone can do without a computer. */
    val phone by lazy { Phone(app, files, scope) { inFront.value } }

    /** Newer versions of this app. */
    val newer = Newer(files, File(app.cacheDir, "update"), scope, BuildConfig.VERSION_NAME, freshNet())

    /** The images made with a key of this phone's own. */
    val album by lazy {
        Album(files, File(app.noBackupFilesDir, "made"), scope, { key, wish ->
            val access = phone.keys.find(key) ?: throw IOException("The key for this model was removed.")
            phone.keys.painter(access).paint(wish)
        }) { raw ->
            val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, size)
            if (size.outWidth > 0 && size.outHeight > 0) size.outWidth to size.outHeight else null
        }
    }
    /** The chats that live on this phone. */
    val here = Here(files, File(app.noBackupFilesDir, "pictures"), { phone }, { settings.value.told }, { phone.web }, scope)

    /** All chats in one list: those of the computer in use and those of this phone. */
    val home: StateFlow<Home> = combine(remote.flatMapLatest { it?.home ?: flowOf(Home()) }, here.home) { far, own ->
        if (own.threads.isEmpty()) far else far.copy(threads = (far.threads + own.threads).sortedByDescending { it.at })
    }.stateIn(scope, SharingStarted.Eagerly, here.home.value)

    private val walked = MutableStateFlow(readPlaces())
    val places = walked.asStateFlow()

    val drafts = MutableStateFlow(files.read<Map<String, Draft>>("drafts") ?: emptyMap())

    /** Counts up when the app itself puts text into a message box, so the box takes it over. */
    val written = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Chats taken back to an earlier message, until the next one goes on from there. An app started anew has them whole again. */
    val rewound = MutableStateFlow<Map<String, Rewound>>(emptyMap())

    /** The turn as a chat needs it that was taken back: it goes on from there, and the computer is told why. */
    private fun onward(turn: Turn): Turn {
        val talk = turn.threadId?.let { sourceOf(it)?.talk(it)?.value }
        val back = talk?.upTo(rewound.value[turn.threadId])?.rewound ?: return turn
        return if (turn.parentId != null) turn.copy(note = back.note) else turn.copy(parentId = back.parent, rewound = back.message, note = back.note, wait = false)
    }

    /** The model picked for an open chat's next message, until that message went. */
    val picks = MutableStateFlow<Map<String, String>>(emptyMap())

    private val sending = MutableStateFlow(files.read<List<Outgoing>>("outgoing")?.map { it.copy(waiting = it.problem == null) } ?: emptyList())
    val outgoing = sending.asStateFlow()

    /** Chats whose last answer nobody has looked at on this phone. */
    val unread = MutableStateFlow(files.read<Set<String>>("unread") ?: emptySet())

    private fun reading(thread: String) = inFront.value && walked.value.now.let { it.kind == Place.CHAT && it.id == thread }

    fun answered(thread: String) { if (!reading(thread)) unread.update { it + thread } }

    /** True while the app is on screen. */
    val inFront = MutableStateFlow(false)

    val notes by lazy { Notes(this) }

    private val board = PhoneBoard(app)

    /** Copied text, from one device to the other. */
    val clips: Clips = Clips(board, files, { settings.value.clip }) { source ->
        stage.say("New text was copied on ${source.computer.value.name}", "Copy here") { act { clips.get(source) } }
    }

    /** Counts up when something was copied on this phone. */
    private val copied = MutableStateFlow(0)

    /** The app has the screen and nothing of Android's lies over it: only then it sees the clipboard. */
    val focused = MutableStateFlow(false)

    /** Something in the background wants to keep hearing from the computer. */
    val listening = MutableStateFlow(false)

    init {
        scope.launch {
            // Followed anew when the app comes to the front or leaves it, as the line is watched more closely in front.
            combine(remote, inFront, listening) { source, front, behind -> source.takeIf { front || behind } to front }
                .distinctUntilChanged { a, b -> a.first === b.first && a.second == b.second }.collectLatest { (source, _) -> source?.watchHome() }
        }
        scope.launch { inFront.collect { front -> if (front && settings.value.updates) newer.lookIfDue() } }
        scope.launch {
            home.combine(inFront) { list, front -> list to front }.collect { (list, front) -> notes.look(list, front) }
        }
        scope.launch { combine(walked, inFront) { _, _ -> unread.value.firstOrNull(::reading) }.collect { open -> if (open != null) unread.update { it - open } } }
        board.listen { copied.update { it + 1 } }
        scope.launch {
            val open = combine(focused, snapshotFlow { guard.locked }) { focused, locked -> focused && !locked }
            val there = remote.flatMapLatest { source -> source?.clip?.map { source to it } ?: flowOf(null to null) }
            combine(there, open, copied, settings.map { it.clip }.distinctUntilChanged()) { (source, clip), open, count, way ->
                // Another way counts as well: it goes by what was copied from then on.
                Triple(source?.takeIf { open && clip?.on == true }, clip?.mark, way to count)
            }
                .distinctUntilChanged().conflate().collect { (source, mark) -> if (source != null && mark != null) clips.look(source, mark) }
        }
        scope.launch { unread.drop(1).debounce(400).collect { write("unread", it) } }
        scope.launch { savedSettings.drop(1).debounce(250).collect { write("settings", it) } }
        scope.launch { guard.lock.collect { lock -> set { it.copy(lock = lock != null) } } }
        scope.launch { walked.drop(1).debounce(400).collect { write("places", it.kept()) } }
        scope.launch { drafts.drop(1).debounce(400).collect { write("drafts", it.filter { (key, draft) -> !draft.empty && !Place.isPrivate(key) }) } }
        scope.launch { sending.drop(1).debounce(100).collect { write("outgoing", it.filter { out -> !Place.isPrivate(out.thread) }) } }
        scope.launch {
            remote.flatMapLatest { it?.reach ?: flowOf(Reach.AWAY) }.collectLatest { reach ->
                if (reach == Reach.HERE) sending.value.filter { it.waiting }.forEach { launch { deliver(it) } }
            }
        }
        // This phone is never out of reach.
        sending.value.filter { it.waiting && Place.isHere(it.thread) }.forEach { out -> scope.launch { deliver(out) } }
        scope.launch { phone.shelf.arrived.collect(::arrived) }
        scope.launch { phone.shelf.voice.drop(1).collect { if (it && inFront.value) stage.say("The natural voice is ready") } }
        // The phone only takes such a wish while the app is in sight. Asking again would stop what already runs.
        if (Build.VERSION.SDK_INT >= 34) scope.launch {
            combine(phone.shelf.fetches, inFront) { fetches, front -> fetches.filter { !it.paused && it.problem == null }.takeIf { front && it.isNotEmpty() } }
                .distinctUntilChangedBy { some -> some?.any { it.anyNet } }.collect { some -> if (some != null) Loader.ask(app, some.sumOf { it.size }, some.any { it.anyNet }) }
        }
        // What a closed app left behind.
        scope.launch(Dispatchers.IO) {
            delay(2_000)
            // A download goes on by itself, whatever page is open.
            phone.shelf.tidy()
            delay(6_000)
            sweep(files.pictures.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 } ?: emptyList())
        }
        val net = app.getSystemService(ConnectivityManager::class.java)
        runCatching {
            net.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (savedComputers.value.any { it.direct.isNotEmpty() }) Direct.shared.moved()
                    nudge()
                }
            })
        }
    }

    private fun arrived(own: Own) {
        if (!inFront.value) return notes.ready(own)
        stage.say("${modelName(own.name)} is ready", "Chat") { chatWith(this, own) }
    }

    private suspend inline fun <reified T> write(name: String, value: T) = withContext(Dispatchers.IO) { runCatching { files.write(name, value) } }

    fun nudge() = nudged.update { it + 1 }

    fun set(change: (Settings) -> Settings) = savedSettings.update(change)

    // --- Computers -----------------------------------------------------------------------------------

    fun remoteOf(computer: Computer): Remote = synchronized(remotes) {
        remotes.getOrPut(computer.id) { Remote(computer, files, nudged.asStateFlow(), { inFront.value }, signer, cloud) { changed -> keep(changed) } }
    }

    private fun keep(computer: Computer) {
        savedComputers.update { all -> all.map { if (it.id == computer.id) computer else it } }
        scope.launch(Dispatchers.IO) { runCatching { files.write("computers", savedComputers.value, secret = true) } }
    }

    /** What was open of each computer that is not in use, until somebody comes back to it. */
    private val aside = mutableMapOf<String, Places>()

    fun use(computer: Computer) {
        val last = remote.value?.id
        if (last != computer.id) {
            if (last != null) aside[last] = walked.value
            val left = walked.value.leave()
            walked.value = aside.remove(computer.id)?.go(left.now) ?: left
        }
        set { it.copy(source = computer.id) }
    }

    suspend fun forget(computer: Computer, tellIt: Boolean) {
        val remote = remoteOf(computer)
        val inUse = this.remote.value === remote
        if (remote.way != null) {
            computer.berth?.let { berth -> withContext(Dispatchers.IO) { joining.drop(berth.spot) } }
            // It may take the machine a while, and nothing here has to wait for it.
            scope.launch { leaveCloud(remote) }
            remote.forget()
        } else if (tellIt) remote.unlink() else remote.forget()
        withContext(Dispatchers.Main) {
            forgetSites()
            aside.remove(computer.id)
            if (inUse) {
                // On with the one that was there last, not with one that may be gone for months.
                val next = savedComputers.value.filter { it.id != computer.id }.maxByOrNull { it.seenAt }
                val left = walked.value.leave()
                walked.value = next?.let { aside.remove(it.id) }?.go(left.now) ?: left
                if (next != null) set { it.copy(source = next.id) }
            }
        }
        synchronized(remotes) { remotes.remove(computer.id) }
        savedComputers.update { all -> all.filter { it.id != computer.id } }
        withContext(Dispatchers.IO) { files.write("computers", savedComputers.value, secret = true) }
        if (savedComputers.value.isEmpty()) walked.value = Places.start(Tabs.CHAT)
    }

    /** Links with the code on a computer's screen. [look] tells where it is looking. */
    suspend fun link(code: LinkCode, look: (String) -> Unit = {}): Computer = withContext(Dispatchers.Default) {
        look("Reading the code")
        val key = code.key()
        val places = code.addresses.ifEmpty {
            look("Looking for your computer on this Wi-Fi")
            Neighbours(app).find()
        }
        if (places.isEmpty()) throw NotReached()
        look("Linking")
        val nonce = Box.randomBytes(16).joinToString("") { "%02x".format(it) }
        val body = body {
            put("nonce", nonce)
            put("name", phoneName())
            put("model", phoneModel())
            put("platform", "Android ${Build.VERSION.RELEASE}")
        }
        var problem: IOException = NotReached()
        // Without an address from the code there may be several computers; only the right one opens it.
        val tries = if (code.addresses.isEmpty()) places.map { listOf(it) } else listOf(places)
        for (some in tries) {
            val answer = try {
                Line(key, some).also { it.direct = code.direct }.ask("POST", "/link", body.toByteArray())
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                if (problem !is Refused) problem = no
                continue
            }
            return@withContext keep(Line.json.decodeFromString<JsonObject>(answer.text), some, code.computer)
        }
        throw problem
    }

    // --- Cloud machines -------------------------------------------------------------------------------

    val joining by lazy {
        Joining(cloud, signer, files, scope, { spot -> savedComputers.value.firstOrNull { it.berth?.spot == spot } }, { listOf("--name", phoneName(), "--model", phoneModel(), "--platform", "Android ${Build.VERSION.RELEASE}") }) { berth, told ->
            keep(told, emptyList(), berth.spot.host, berth)
        }
    }

    /**
     * Lets a cloud machine use one of this phone's keys for [models]. It goes there over the sealed connection and is kept
     * there, or work could not go on without the phone. Returns what the machine offers from now on.
     */
    suspend fun handOver(remote: Remote, access: Access, models: List<String>): Models {
        give(remote, buildJsonObject {
            putJsonArray("keys") {
                addJsonObject {
                    put("kind", access.kind)
                    put("name", access.name)
                    put("key", access.key)
                    // The machine knows the companies' addresses itself.
                    if (access.house == House.OWN) { put("base", access.base); put("anthropic", access.anthropic) }
                    putJsonArray("models") { models.forEach { add(it) } }
                    putJsonArray("known") { access.models.forEach { add(it.id) } }
                }
            }
        })
        return remote.refreshModels()
    }

    /** Deletes a key on a cloud machine. The company still knows it. */
    suspend fun takeKey(remote: Remote, connection: String) {
        give(remote, buildJsonObject { putJsonArray("drop") { add(connection) } })
        remote.refreshModels()
    }

    /** Signs a cloud machine in to GitHub with a token, or out with an empty one. Says who it is there now. */
    suspend fun handGitHub(remote: Remote, token: String): String? =
        (give(remote, buildJsonObject { put("github", token) })["github"] as? JsonPrimitive)?.contentOrNull

    private suspend fun give(remote: Remote, what: JsonObject): JsonObject {
        val way = remote.way ?: throw IOException("This works only with a cloud machine.")
        return cloud.door(way.shell(), way.berth.home, way.berth.python, "give", input = what.toString())
    }

    /** Takes this phone off the machine again: its entry in Taude there, and its key. */
    private suspend fun leaveCloud(remote: Remote) {
        val way = remote.way ?: return
        val berth = way.berth
        var out = false
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(60_000) {
                runCatching {
                    way.leave { shell ->
                        // The key first: it is what lets this phone in.
                        cloud.takeKey(shell, signer)
                        out = true
                        cloud.door(shell, berth.home, berth.python, "close", "--id", remote.id)
                    }
                }
            }
        }
        if (!out) withContext(Dispatchers.Main) { stage.say("${remote.computer.value.name} isn't responding. This phone's key is still on it.") }
    }

    val nearby by lazy { Nearby(app) }

    /** Links with a computer nearby. Both screens show [number], and nothing is kept before [same] is said here. */
    suspend fun link(one: NearComputer, number: (String) -> Unit, allowed: () -> Unit, same: CompletableDeferred<Unit>): Computer =
        nearby.ask(one, phoneName(), phoneModel(), "Android ${Build.VERSION.RELEASE}", number, allowed, same) { told -> keep(told, listOf(one.address), one.name) }

    /** From now on [told] is one of the linked computers, and the one in use. */
    private suspend fun keep(told: JsonObject, places: List<String>, name: String, berth: Berth? = null): Computer {
        fun word(name: String) = told[name]?.jsonPrimitive?.contentOrNull.orEmpty()
        val computer = Computer(
            word("id"), word("key"), word("computer").ifBlank { name.ifBlank { "Computer" } },
            // The one that answered comes first: a computer in several networks can't know which of them this phone is in.
            (places.takeIf { it.size == 1 }.orEmpty() + ((told["addresses"] as? JsonArray)?.map { it.jsonPrimitive.content }?.ifEmpty { null } ?: places)).distinct(),
            word("level").ifEmpty { if (berth != null) "full" else "chat" }, System.currentTimeMillis(), direct = word("direct"), berth = berth,
        )
        // Linked again: the old entry for the same computer would only stand there as a dead twin.
        val before = savedComputers.value.filter { it.id != computer.id && it.name == computer.name && it.addresses.any(computer.addresses::contains) || berth != null && it.id != computer.id && it.berth?.spot == berth.spot }
        savedComputers.update { all -> all.filter { it.id != computer.id && it !in before } + computer }
        withContext(Dispatchers.IO) { files.write("computers", savedComputers.value, secret = true) }
        withContext(Dispatchers.Main) { use(computer) }
        before.forEach { old ->
            // The same machine once more: over there the old entry goes as well.
            if (old.berth != null) remoteOf(computer).way?.let { way -> scope.launch { runCatching { cloud.door(way.shell(), way.berth.home, way.berth.python, "close", "--id", old.id) } } }
            remoteOf(old).forget()
            synchronized(remotes) { remotes.remove(old.id) }
        }
        return computer
    }

    private fun phoneName(): String =
        android.provider.Settings.Global.getString(app.contentResolver, android.provider.Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: phoneModel()

    private fun phoneModel(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL
        return if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
    }

    fun sourceOf(thread: String): Source? = if (Place.isHere(thread)) here else remote.value

    /** Whether the next new chat lives on this phone. It goes where the model is that was picked for it. */
    fun startsHere(): Boolean = remote.value == null || Here.owns(settings.value.model) && here.models.value.models.any { it.id == settings.value.model }

    /** The model a new chat on this phone gets. What costs money or leaves the phone is never taken by itself. */
    fun modelHere(): Model? = here.models.value.models.let { all -> all.firstOrNull { it.id == settings.value.model } ?: all.firstOrNull { it.from == null } }

    /** The chats that were put away, on the computer and on this phone. */
    suspend fun archived(): List<Row> = (far { it.archived() }.orEmpty() + here.archived()).sortedByDescending { it.at }

    /** Everything that says [words]. Out of reach the computer's titles are still known here. */
    suspend fun find(words: String): List<Found> {
        val own = here.search(words)
        val far = far { it.search(words) } ?: remote.value?.home?.value?.threads.orEmpty().filter { words.lowercase() in it.title.lowercase() }.map { Found(it.id, it.title, it.at) }
        return if (own.isEmpty()) far else if (far.isEmpty()) own else (far + own).sortedByDescending { it.at }
    }

    private suspend fun <T> far(ask: suspend (Remote) -> T): T? = remote.value?.let { try { ask(it) } catch (_: IOException) { null } }

    /** What the machine that does the work is called in a sentence. */
    fun worker(first: Boolean = false) = workerOf(remote.value, first)

    // --- Moving around -------------------------------------------------------------------------------

    private fun readPlaces(): Places {
        savedSettings.value.first?.let { return Places.start(it) }
        val saved = files.read<Places>("places") ?: return Places.start(Tabs.CHAT)
        return if (saved.list.isEmpty() || saved.at !in saved.list.indices) Places.start(Tabs.CHAT) else saved
    }

    fun go(place: Place) = walked.update { it.go(place) }
    fun back(steps: Int = 1) = walked.update { it.back(steps) }

    /** Out of what is open: to where one came from, or to the page it belongs to when it was opened from outside. */
    fun out() = walked.update { if (it.canGoBack) it.back() else it.replace(Place(it.now.tab)) }
    fun forward(steps: Int = 1) = walked.update { it.forward(steps) }
    fun rename(id: String, title: String) = walked.update { it.rename(id, title) }
    fun forgetPlace(id: String) = walked.update { it.forget(id) }

    /** A tab opens where it was left; tapped again it goes to its first page. */
    fun openTab(tab: String) {
        val now = walked.value
        if (now.now.tab == tab) {
            if (now.now.kind != Place.START) go(Place(tab))
            return
        }
        val last = now.list.subList(0, now.at + 1).lastOrNull { it.tab == tab } ?: Place(tab)
        go(last)
    }

    fun openChat(row: Row) = go(Place(if (row.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, row.id, row.title))

    // --- Drafts --------------------------------------------------------------------------------------

    fun draftKey(place: Place) = if (place.kind == Place.CHAT || place.private) place.id else place.tab
    fun draft(key: String) = drafts.value[key] ?: Draft()

    /** [typed]: the text came from the box itself. */
    fun draft(key: String, typed: Boolean = false, change: (Draft) -> Draft) {
        val before = draft(key).text
        drafts.update { all ->
            val next = change(all[key] ?: Draft())
            if (next.empty && next.text.isEmpty()) all - key else all + (key to next)
        }
        if (!typed && draft(key).text != before) written.update { it + (key to (it[key] ?: 0) + 1) }
    }

    /** A picture ready to send: turned upright, made small enough and free of where it was taken. */
    /**
     * Reads what another app handed over. That app may have given no permission or answer with any error,
     * and it must not talk Taude into reading Taude's own files.
     */
    private suspend fun <T> handed(from: Uri, what: String, mine: Boolean = false, read: () -> T): T = withContext(Dispatchers.IO) {
        if (!mine && (from.scheme != "content" || from.authority?.startsWith(app.packageName) == true)) throw IOException("$what can't be read.")
        try {
            read()
        } catch (own: IOException) {
            throw own
        } catch (_: RuntimeException) {
            throw IOException("$what can't be read. Try to share it again.")
        }
    }

    /** [mine] is for a picture this app took itself, which lies among its own files. */
    suspend fun takePicture(from: Uri, mine: Boolean = false): DraftPicture = handed(from, "The image", mine) {
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, from)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > LONGEST_SIDE) {
                val scale = LONGEST_SIDE.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        keepPicture(picture, "Image")
    }

    fun keepPicture(picture: Bitmap, name: String): DraftPicture {
        val id = UUID.randomUUID().toString()
        val clear = picture.hasAlpha()
        val file = File(files.pictures, if (clear) "$id.png" else "$id.jpg")
        file.outputStream().use {
            if (clear) picture.compress(Bitmap.CompressFormat.PNG, 100, it) else picture.compress(Bitmap.CompressFormat.JPEG, 88, it)
        }
        return DraftPicture(id, "$name.${file.extension}", file.path, if (clear) "image/png" else "image/jpeg")
    }

    /** A picture this app has already, to be sent or worked on. */
    suspend fun takeBytes(raw: ByteArray): DraftPicture = withContext(Dispatchers.IO) {
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, size)
        val fit = generateSequence(1) { it * 2 }.first { maxOf(size.outWidth, size.outHeight) / it <= LONGEST_SIDE }
        val picture = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = fit })
        keepPicture(picture ?: throw IOException("This image can't be read."), "Image")
    }

    suspend fun takeFile(from: Uri): DraftFile = handed(from, "The file") {
        val name = app.contentResolver.query(from, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "File"
        val raw = app.contentResolver.openInputStream(from)?.use { it.readNBytes(FILE_BYTES + 1) } ?: throw IOException("$name can't be read.")
        if (raw.size > FILE_BYTES) throw IOException("$name is larger than 1 MB.")
        if (raw.any { it == 0.toByte() }) throw IOException("$name is not a text file.")
        DraftFile(UUID.randomUUID().toString(), name, raw.decodeToString())
    }

    // --- Sending -------------------------------------------------------------------------------------

    /** Sends what is in the box at [place] and returns the chat it went to. */
    fun send(place: Place, atOnce: Boolean = false, more: (Turn) -> Turn = { it }): String {
        val key = draftKey(place)
        val draft = draft(key)
        val message = freshId()
        val fresh = place.kind != Place.CHAT
        val own = if (fresh) place.tab == Tabs.CHAT && startsHere() else Place.isHere(place.id)
        val thread = when {
            !fresh -> place.id
            own -> Here.idFor(message, place.private)
            place.private -> "${Place.PRIVATE}-${threadIdFor(message)}"
            else -> threadIdFor(message)
        }
        val set = settings.value
        val model = if (!fresh) picks.value[thread] else if (own) modelHere()?.id else set.model
        val turn = more(
            Turn(
                messageId = message, runId = freshId(), text = draft.text.trim(), threadId = if (fresh) null else thread,
                quotes = draft.quotes, wait = true,
                projectId = if (fresh && place.tab == Tabs.CODE) set.project else null,
                model = model, effort = if (own) model?.let { set.efforts[it] } else if (fresh) set.effort else null,
                mode = if (fresh) set.mode else null, search = if (fresh) set.search else null, private = place.private,
                // Making files is the usual thing, and a computer with an older version would not know the word.
                files = false.takeIf { fresh && !own && place.tab == Tabs.CHAT && !set.files },
                connectors = if (fresh) set.connectors else null,
            ),
        )
        // What was said in a call never stood in the box, but it is part of the message all the same.
        val whole = if (turn.text == draft.text.trim()) draft else draft.copy(text = turn.text)
        val out = Outgoing(onward(turn), thread, whole, System.currentTimeMillis(), atOnce = atOnce)
        sending.update { it + out }
        draft(key) { Draft() }
        // Its empty page is not a place to come back to.
        if (place.private) { if (fresh) walked.update { it.replace(Place(place.tab, Place.CHAT, thread, "Private chat")) } }
        else if (fresh) go(Place(place.tab, Place.CHAT, thread, turn.text.lineSequence().firstOrNull().orEmpty().take(60).ifBlank { "New chat" }))
        scope.launch { deliver(out) }
        return thread
    }

    /** Messages being changed whose sheet was closed before they were sent, by the message. Nothing typed is lost to a slipped finger. */
    val halfChanged = HashMap<String, String>()

    /** Sends what was in an open chat's box, although the box already holds something else. */
    fun sendDraft(thread: String, draft: Draft): String {
        val out = Outgoing(
            onward(Turn(freshId(), freshId(), draft.text.trim(), thread, quotes = draft.quotes, wait = true, model = picks.value[thread], private = Place.isPrivate(thread))),
            thread, draft, System.currentTimeMillis(),
        )
        Speaker.stop()
        sending.update { it + out }
        scope.launch { deliver(out) }
        return out.turn.messageId
    }

    /** A reply written into the notification, while the app is out of sight. */
    suspend fun reply(thread: String, words: String) {
        val id = sendDraft(thread, Draft(words))
        notes.replied(thread, words)
        // Somebody has to stay for the response to it.
        leaving()
        val left = sending.map { all -> all.firstOrNull { it.turn.messageId == id } }.first { it == null || it.sent || it.waiting || it.problem != null }
        if (left != null && !left.sent) notes.replied(thread, words, left.problem ?: "Not sent yet. Waiting for your computer")
    }

    /** A message taken back from the computer, as a draft again. */
    fun draftOf(turn: Turn): Draft {
        val pictures = turn.attachments.filter { it.data != null }.map {
            val id = UUID.randomUUID().toString()
            val file = File(files.pictures, "$id.${if (it.type == "image/png") "png" else "jpg"}")
            file.writeBytes(Base64.getDecoder().decode(it.data))
            DraftPicture(id, it.name, file.path, it.type)
        }
        val texts = turn.attachments.filter { it.text != null }.map { DraftFile(UUID.randomUUID().toString(), it.name, it.text.orEmpty(), it.type) }
        return Draft(turn.text, pictures, texts, turn.quotes)
    }

    // --- Models --------------------------------------------------------------------------------------

    /** The model that is starting on the computer now, or null. */
    val starting = MutableStateFlow<Model?>(null)

    fun startModel(model: Model, then: () -> Unit = {}) {
        val computer = remote.value ?: return
        if (starting.value != null) return stage.say("Another model is still loading.")
        starting.value = model
        act {
            try {
                computer.load(model.id)
                then()
            } finally {
                starting.value = null
                runCatching { computer.refreshModels() }
            }
        }
    }

    private val delivering = HashMap<String, Job>()

    private suspend fun deliver(out: Outgoing) {
        val id = out.turn.messageId
        if (delivering[id]?.isActive == true) return
        val job = scope.launch {
            val source = sourceOf(out.thread) ?: return@launch
            change(id) { it.copy(problem = null, waiting = false) }
            try {
                val attached = withContext(Dispatchers.IO) {
                    out.draft.pictures.map { Attached(it.name, it.type, data = Base64.getEncoder().encodeToString(File(it.file).readBytes())) } +
                        out.draft.files.map { Attached(it.name, it.type, text = it.text) }
                }
                val began = sendIn(source, out, out.turn.copy(attachments = attached, model = modelFor(out, source)))
                change(id) { it.copy(sent = true) }
                readAloud(out.thread, id)
                if (began.waiting && out.atOnce) source.sendNow(out.thread, listOf(id))
                out.turn.model?.let { model -> picks.update { all -> if (all[out.thread] == model) all - out.thread else all } }
                // The chat itself shows it from here on.
                val told = kotlinx.coroutines.withTimeoutOrNull(8_000) {
                    source.talk(out.thread).first { talk -> talk.messages.any { it.id == id } || talk.queue.any { it.id == id } }
                }
                if (told == null) nudge()
                sending.update { all -> all.filter { it.turn.messageId != id } }
                out.draft.pictures.forEach { File(it.file).delete() }
            } catch (gone: CancellationException) {
                throw gone
            } catch (_: NotReached) {
                change(id) { it.copy(waiting = true) }
            } catch (_: NotLinked) {
                change(id) { it.copy(problem = "This computer is no longer linked to this phone. Link it again.") }
            } catch (no: Refused) {
                change(id) { it.copy(problem = no.message) }
            } catch (no: IOException) {
                change(id) { it.copy(problem = no.message ?: "This could not be sent.") }
            }
        }
        delivering[id] = job
    }

    /** The next response in [thread] is the one to message [question], and is read aloud when that is switched on. */
    fun readAloud(thread: String, question: String, not: Set<String> = emptySet()) {
        if (settings.value.aloud && Call.now == null) Speaker.follow(this, app, thread, question, not)
    }

    private val watches = HashMap<String, Mutex>()

    /** Follows a chat. Several may wish to, its page and whoever reads it aloud; only one does at a time. */
    suspend fun watch(source: Source, thread: String) = synchronized(watches) { watches.getOrPut(thread) { Mutex() } }.withLock { source.watchTalk(thread) }

    /** The model a new chat would get, by its name; null is the one that runs on the computer. */
    fun modelForNew(source: Source): String? =
        source.models.value.settle(settings.value.onComputer, source.home.value.model ?: source.models.value.now, fresh = true)?.id

    /** A private chat has no list on the computer to wait in, so its next message waits here. */
    private suspend fun sendIn(source: Source, out: Outgoing, turn: Turn): Started {
        while (true) {
            try {
                return source.send(turn)
            } catch (no: Refused) {
                if (no.code != "busy" || !Place.isPrivate(out.thread)) throw no
                val talk = source.talk(out.thread)
                if (out.atOnce) talk.value.run?.let { source.stop(out.thread, it) }
                kotlinx.coroutines.withTimeoutOrNull(5_000) { talk.first { it.run == null } }
                delay(200)
            }
        }
    }

    // --- Private chats -------------------------------------------------------------------------------

    /** Gone from the computer at once, and from this phone, which never wrote it down. */
    fun endPrivate(id: String) {
        val source = sourceOf(id)
        draft(id) { Draft() }
        sending.update { all -> all.filter { it.thread != id } }
        if (walked.value.list.all { it.id == id }) walked.value = Places.start(Tabs.CHAT) else forgetPlace(id)
        if (id != Place.PRIVATE) scope.launch { runCatching { source?.delete(id) } }
    }

    fun keepPrivate(id: String) = act {
        val made = sourceOf(id)?.keep(id) ?: return@act
        walked.update { all -> all.copy(list = all.list.map { if (it.id == id) Place(it.tab, Place.CHAT, made.threadId, made.title) else it }) }
        stage.say("Saved to your chats")
    }

    /** The picked model when it can still answer, and the running one when it can't. */
    private fun modelFor(out: Outgoing, source: Source): String? {
        // On this phone every chat says for itself which model answers it.
        if (source === here) return out.turn.model
        val own = source.talk(out.thread).value.head?.model?.takeIf(::isConnection)
        val wanted = out.turn.model ?: own
        val running = source.home.value.model ?: source.models.value.now
        val settled = source.models.value.settle(wanted, running, fresh = out.turn.threadId == null)
        return when {
            settled == null -> if (wanted == null) null else running?.id
            settled.id == own && out.turn.model == null -> null
            else -> settled.id
        }
    }

    private fun change(id: String, to: (Outgoing) -> Outgoing) =
        sending.update { all -> all.map { if (it.turn.messageId == id) to(it) else it } }

    fun sendAgain(id: String) {
        val out = sending.value.firstOrNull { it.turn.messageId == id } ?: return
        nudge()
        scope.launch { deliver(out) }
    }

    /** Back into the box, to change it or to throw it away. */
    fun takeBack(id: String) {
        val out = sending.value.firstOrNull { it.turn.messageId == id } ?: return
        delivering[id]?.cancel()
        sending.update { all -> all.filter { it.turn.messageId != id } }
        draft(out.thread) { now -> join(out.draft, now) }
    }

    fun join(first: Draft, then: Draft) = Draft(
        listOf(first.text, then.text).filter { it.isNotBlank() }.joinToString("\n\n"),
        first.pictures + then.pictures, first.files + then.files, first.quotes + then.quotes,
    )

    // --- Coming and going ----------------------------------------------------------------------------

    /** A chat opened from a notification: back goes to its list, not to wherever the app was. */
    fun openFrom(chat: String, code: Boolean) {
        clear()
        val tab = if (code) Tabs.CODE else Tabs.CHAT
        go(Place(tab))
        val row = home.value.threads.firstOrNull { it.id == chat }
        go(Place(tab, Place.CHAT, chat, row?.title.orEmpty()))
    }

    /** The place in a chat that a search led to. The chat goes there once it is open. */
    val aim = MutableStateFlow<Aim?>(null)

    /** Counts what came from outside. It may lead to the page that is open already, behind the menu. */
    val arrivals = MutableStateFlow(0)

    private fun clear() {
        stage.closeAll()
        arrivals.update { it + 1 }
    }

    /** From the note about a cloud machine to the page that says the rest. Whoever left it open finds it as it was. */
    fun toCloud() {
        if (joining.watched) return
        clear()
        stage.open { CloudSheet(this, it, asItIs = true) }
    }

    fun newOn(tab: String) {
        clear()
        if (tab in Tabs.ALL) go(Place(tab))
    }

    /** What another app shared goes into the box of a new chat, to be looked at before it is sent. */
    fun takeShared(text: String?, from: List<Uri>) {
        clear()
        go(Place(Tabs.CHAT))
        if (!text.isNullOrBlank()) draft(Tabs.CHAT) { it.copy(text = listOf(it.text, text).filter(String::isNotBlank).joinToString("\n\n")) }
        if (from.isNotEmpty()) act { takeAll(Tabs.CHAT, from) }
    }

    /** Takes something out of a draft and offers it back. The file goes once nobody can ask for it any more. */
    fun takeAway(key: String, name: String, change: (Draft) -> Draft) {
        val before = draft(key)
        val after = change(before)
        draft(key) { after }
        // Only what was attached comes back; what was typed since then stays.
        stage.say("$name removed", "Undo") { draft(key) { it.copy(pictures = before.pictures, files = before.files, quotes = before.quotes) } }
        val gone = before.pictures.filter { old -> after.pictures.none { it.id == old.id } }
        if (gone.isNotEmpty()) scope.launch(Dispatchers.IO) {
            delay(12_000)
            sweep(gone.map { File(it.file) })
        }
    }

    /** Deletes those of [these] that no draft and no message on its way needs. */
    private fun sweep(these: List<File>) {
        val used = (drafts.value.values + sending.value.map { it.draft }).flatMap { it.pictures }.mapTo(HashSet()) { it.file }
        these.filter { it.path !in used }.forEach { it.delete() }
    }

    /** Puts pictures and text files into the draft [key]. One that can't be read does not keep the others out. */
    suspend fun takeAll(key: String, from: List<Uri>) {
        var problem: IOException? = null
        from.take(10).forEach { uri ->
            try {
                if (handed(uri, "This") { app.contentResolver.getType(uri) }?.startsWith("image/") == true) {
                    val picture = takePicture(uri)
                    draft(key) { it.copy(pictures = it.pictures + picture) }
                } else {
                    val file = takeFile(uri)
                    draft(key) { it.copy(files = it.files + file) }
                }
            } catch (one: IOException) {
                problem = one
            }
        }
        problem?.let { throw it }
    }

    /** The app goes out of sight: what is written now survives whatever comes. */
    fun leaving() {
        val source = remote.value
        if (source != null) scope.launch(Dispatchers.IO) { runCatching { source.keepHome() } }
        val busy = source?.home?.value?.threads.orEmpty().any { it.run != null } || sending.value.any { it.problem == null && !it.waiting }
        val set = settings.value
        if ((busy && (set.tellAsk || set.tellDone)) || source != null && set.stayConnected || here.running.value.isNotEmpty() || album.busy || joining.now.value is Join.Working || Build.VERSION.SDK_INT < 34 && phone.loads()) runCatching { app.startForegroundService(Intent(app, Watcher::class.java)) }
    }

    suspend fun clearCopies() = withContext(Dispatchers.IO) {
        synchronized(remotes) { remotes.values.toList() }.forEach { it.forget() }
        withContext(Dispatchers.Main) { forgetSites() }
        File(app.cacheDir, "seen").deleteRecursively()
        stage.say("Deleted")
    }

    /** Who can read aloud, the best one first: the computer's natural voice, the one on this phone, then Android's [own]. [voice] is one to listen to. */
    suspend fun readers(own: OwnVoice, voice: String? = null): List<Reader> {
        val natural = listOfNotNull(computerReader(voice), phoneReader(voice))
        if (natural.isEmpty() && phone.talker.able && phone.shelf.fetches.value.none { it.id == Shelf.VOICE_ID } && files.read<Boolean>(VOICE_TOLD) == null) {
            write(VOICE_TOLD, true)
            stage.say("A natural voice is available for this phone", "Download") { bringVoice(this) }
        }
        return natural + listOfNotNull(if (own.can()) own::read else null)
    }

    private fun phoneReader(voice: String?): Reader? {
        if (!phone.shelf.voice.value || !phone.talker.able || phone.talker.slow) return null
        return { text, language -> phone.talker.read(text, Talker.pick(voice ?: settings.value.voice).id, language) }
    }

    private suspend fun computerReader(voice: String?): Reader? {
        val source = remote.value?.takeIf { it.mayWrite && it.reach.value == Reach.HERE && settings.value.mouth == "computer" } ?: return null
        val there = withTimeoutOrNull(2_000) { try { source.voices() } catch (_: IOException) { null } }
        return if (there.isNullOrEmpty()) null else { text, language -> source.read(text, voice ?: settings.value.voice, language) }
    }

    // --- Doing things --------------------------------------------------------------------------------

    /** Runs [work] and says what went wrong in one line. */
    fun act(work: suspend () -> Unit): Job = scope.launch {
        try {
            work()
        } catch (gone: CancellationException) {
            throw gone
        } catch (gone: NotReached) {
            stage.say(if (gone.there) "The connection was interrupted." else "Your computer can't be reached.", "Try again") { act(work) }
        } catch (no: IOException) {
            stage.say(no.message ?: "Something went wrong.")
        }
    }

    companion object {
        private const val LONGEST_SIDE = 2048
        private const val VOICE_TOLD = "voice-told"
        /** The longest text that goes along with a message. */
        const val FILE_BYTES = 1024 * 1024

        fun freshId(): String = UUID.randomUUID().toString()

        /** The id the computer gives the chat a message begins, so the phone can show it at once. */
        fun threadIdFor(message: String): String {
            val space = UUID.fromString("6ba7b812-9dad-11d1-80b4-00c04fd430c8")
            val raw = MessageDigest.getInstance("SHA-1").run {
                update(ByteBuffer.allocate(16).putLong(space.mostSignificantBits).putLong(space.leastSignificantBits).array())
                digest("bleep:$message".toByteArray())
            }
            raw[6] = (raw[6].toInt() and 0x0f or 0x50).toByte()
            raw[8] = (raw[8].toInt() and 0x3f or 0x80).toByte()
            return ByteBuffer.wrap(raw).run { UUID(getLong(), getLong()) }.toString()
        }
    }
}

/** Everything waiting for this person's yes or no, longest wait first. */
fun Hub.asks(rows: List<Row>): List<Row> = rows.filter { it.ask != null }.sortedBy { it.at }

class TaudeApp : Application() {
    val hub by lazy { Hub(this) }
    lateinit var fallen: Fallen
        private set

    override fun onCreate() {
        super.onCreate()
        fallen = Fallen(Files(this))
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, gone ->
            fallen.note(gone, BuildConfig.VERSION_NAME, "Android ${Build.VERSION.RELEASE}, ${Build.MODEL}")
            usual?.uncaughtException(thread, gone)
        }
    }
}
