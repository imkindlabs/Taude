// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import androidx.compose.runtime.Immutable
import app.taude.data.Store
import app.taude.data.get
import app.taude.data.put
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** A model that lies on this phone. */
@Immutable
@Serializable
data class Own(
    val id: String,
    val name: String,
    /** Which size of it, such as Q4_K_M. */
    val label: String = "",
    /** Its file in the folder of the models, the first one when there are several. */
    val file: String,
    val size: Long,
    val head: Gguf = Gguf(),
    /** Where it came from on Hugging Face; null when it was opened from the phone. */
    val repo: String? = null,
    /** The part that looks at pictures. */
    val eyes: String? = null,
    val eyesSize: Long = 0,
    /** How long a chat may be, when somebody chose that. */
    val context: Int? = null,
    /** How closely it looks at pictures, when somebody chose that: the tokens one may take. */
    val detail: Int? = null,
    /** How fast it wrote when it was last used here, in tokens a second. */
    val tps: Double? = null,
    val at: Long = 0,
)

/** A model on its way to the phone. */
@Immutable
@Serializable
data class Fetch(
    val id: String,
    val name: String,
    val label: String,
    val repo: String,
    val pieces: List<Piece>,
    val eyes: Piece? = null,
    /** The model this only adds the looking part to. */
    val into: String? = null,
    /** It may also use mobile data. */
    val anyNet: Boolean = false,
    val paused: Boolean = false,
    val problem: String? = null,
) {
    val all get() = pieces + listOfNotNull(eyes)
    val size get() = all.sumOf { it.size }
}

/** How far a download is. */
@Immutable
data class Pace(val done: Long = 0, val speed: Long = 0, val what: String = QUEUED) {
    companion object {
        const val QUEUED = "queued"
        const val LOADING = "loading"
        const val CHECKING = "checking"
        const val OFFLINE = "offline"
        const val WIFI = "wifi"
    }
}

/** The network as it is right now: none, one that costs by the byte, or a free one. */
enum class Net { NONE, COSTLY, FREE }

/**
 * The models on this phone, and those on their way. A download survives everything: it goes on where it stopped,
 * after a lost network as well as after the app was closed.
 */
class Shelf(
    val folder: File,
    private val store: Store,
    private val hugging: Hugging,
    net: OkHttpClient,
    private val scope: CoroutineScope,
    private val network: StateFlow<Net>,
    private val sound: Piece = VOICE,
    private val free: () -> Long = { folder.usableSpace },
) {
    private val net = net.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()

    private val shownOwn = MutableStateFlow(store.get<List<Own>>(OWN)?.filter { File(folder, it.file).exists() } ?: emptyList())
    val own = shownOwn.asStateFlow()

    private val shownFetches = MutableStateFlow(store.get<List<Fetch>>(FETCHES) ?: emptyList())
    val fetches = shownFetches.asStateFlow()

    private val shownPaces = MutableStateFlow<Map<String, Pace>>(emptyMap())
    val paces = shownPaces.asStateFlow()

    private val arriving = MutableSharedFlow<Own>(extraBufferCapacity = 8)

    /** Each model once, at the moment its download is done. */
    val arrived = arriving.asSharedFlow()

    private val shownVoice = MutableStateFlow(voiceFile().length() == sound.size)

    /** Whether the natural voice that reads aloud is here. It comes in like a model, but isn't one. */
    val voice = shownVoice.asStateFlow()
    fun voiceFile() = File(File(folder, VOICE_ID), plain(sound.path))

    /** The one that comes in now. The others wait for it, as two at once are no faster. */
    private var work: Job? = null
    private var working: String? = null

    init {
        folder.mkdirs()
        shownFetches.value.forEach { note(it.id) { pace -> pace.copy(done = here(it)) } }
        next()
    }

    fun find(id: String?): Own? = id?.let { shownOwn.value.firstOrNull { own -> own.id == it } }
    fun file(own: Own) = File(folder, own.file)
    fun eyes(own: Own) = own.eyes?.let { File(folder, it) }?.takeIf { it.exists() }

    /** Whether this size of it is here or on its way. */
    fun has(repo: String, label: String) = shownOwn.value.any { it.repo == repo && it.label == label }

    // --- Getting one ---------------------------------------------------------------------------------

    fun get(from: Online, size: Size, eyes: Size?, anyNet: Boolean = false): Fetch {
        shownFetches.value.firstOrNull { it.repo == from.repo && it.label == size.label && it.into == null }?.let {
            resume(it.id, anyNet)
            return it
        }
        return add(Fetch(UUID.randomUUID().toString(), from.name, size.label, from.repo, size.pieces, eyes?.pieces?.singleOrNull(), anyNet = anyNet))
    }

    /** Only the part that looks at pictures, for a model that is here already. */
    fun getEyes(own: Own, eyes: Size, anyNet: Boolean = false) {
        val repo = own.repo ?: return
        if (shownFetches.value.any { it.into == own.id }) return
        add(Fetch(UUID.randomUUID().toString(), own.name, eyes.label, repo, emptyList(), eyes.pieces.single(), into = own.id, anyNet = anyNet))
    }

    /** The natural voice. */
    fun getVoice(anyNet: Boolean = false) {
        if (shownVoice.value) return
        if (shownFetches.value.any { it.id == VOICE_ID }) resume(VOICE_ID, anyNet)
        else add(Fetch(VOICE_ID, "Natural voice", "", VOICE_REPO, listOf(sound), anyNet = anyNet))
    }

    fun removeVoice() {
        shownVoice.value = false
        scope.launch(Dispatchers.IO) { File(folder, VOICE_ID).deleteRecursively() }
    }

    private fun add(fetch: Fetch): Fetch {
        shownFetches.update { it + fetch }
        keepFetches()
        next()
        return fetch
    }

    fun pause(id: String) {
        change(id) { it.copy(paused = true, problem = null) }
        note(id) { it.copy(speed = 0, what = Pace.QUEUED) }
        if (working == id) work?.cancel()
        else next()
    }

    fun resume(id: String, anyNet: Boolean = false) {
        change(id) { it.copy(paused = false, problem = null, anyNet = it.anyNet || anyNet) }
        next()
    }

    /** Gives a download up, with what is here of it. */
    fun drop(id: String) {
        val fetch = shownFetches.value.firstOrNull { it.id == id } ?: return
        shownFetches.update { all -> all.filter { it.id != id } }
        keepFetches()
        val running = work.takeIf { working == id }
        running?.cancel()
        scope.launch(Dispatchers.IO) {
            running?.join()
            File(folder, id).deleteRecursively()
            if (fetch.into != null) fetch.eyes?.let { part(fetch, it).delete() }
        }
        shownPaces.update { it - id }
    }

    private fun change(id: String, to: (Fetch) -> Fetch) {
        shownFetches.update { all -> all.map { if (it.id == id) to(it) else it } }
        keepFetches()
    }

    private fun keepFetches() = keep { store.put(FETCHES, shownFetches.value) }
    private fun keepOwn() = keep { store.put(OWN, shownOwn.value) }

    /** What is current is read once it is this one's turn, so an older state never overwrites a newer one. */
    private fun keep(write: () -> Unit) {
        scope.launch(Dispatchers.IO) { synchronized(folder) { runCatching(write) } }
    }

    @Synchronized private fun next() {
        // One that was told to stop may still hold its file for a moment.
        if (work?.isCompleted == false) return
        val fetch = shownFetches.value.firstOrNull { !it.paused && it.problem == null } ?: return
        working = fetch.id
        work = scope.launch(Dispatchers.IO) {
            try {
                bring(fetch.id)
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: Exception) {
                currentCoroutineContext().ensureActive()
                change(fetch.id) { it.copy(problem = no.message?.takeIf { _ -> no is IOException } ?: "Something went wrong.") }
            }
        }.also { it.invokeOnCompletion { scope.launch { next() } } }
    }

    private fun here(fetch: Fetch): Long = fetch.all.sumOf { piece ->
        whole(fetch, piece).let { if (it.exists()) it.length() else part(fetch, piece).length() }
    }

    private fun whole(fetch: Fetch, piece: Piece) = File(File(folder, fetch.into ?: fetch.id), plain(piece.path))
    private fun part(fetch: Fetch, piece: Piece) = File(File(folder, fetch.into ?: fetch.id), plain(piece.path) + ".part")

    private suspend fun bring(id: String) {
        fun now() = shownFetches.value.firstOrNull { it.id == id } ?: throw CancellationException("dropped")
        val fetch = now()
        File(folder, fetch.into ?: id).mkdirs()
        note(id) { it.copy(what = Pace.LOADING) }
        val left = fetch.size - here(fetch)
        if (free() < left + SPARE) throw IOException("Not enough space: it needs ${gigabytes(left + SPARE)}, and ${gigabytes(free())} are free.")
        for (piece in fetch.all) {
            val whole = whole(fetch, piece)
            if (whole.exists() && whole.length() == piece.size) continue
            var wait = 1_000L
            while (true) {
                await(id, ::now)
                val before = part(fetch, piece).length()
                try {
                    load(fetch, piece)
                    break
                } catch (no: Gated) {
                    throw no
                } catch (no: NoSuchModel) {
                    throw IOException("This file is no longer on Hugging Face.")
                } catch (no: Stopped) {
                    throw no
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    // As long as something comes in, the line is only shaky.
                    wait = if (part(fetch, piece).length() > before) 1_000 else min(wait * 2, 30_000)
                    note(id) { it.copy(speed = 0, what = if (network.value == Net.NONE) Pace.OFFLINE else Pace.LOADING) }
                    val net = network.value
                    withTimeoutOrNull(wait) { network.first { it != net && it != Net.NONE } }
                }
            }
            note(id) { it.copy(speed = 0, what = Pace.CHECKING) }
            val part = part(fetch, piece)
            if (part.length() != piece.size || piece.sum != null && sum(part) != piece.sum) {
                part.delete()
                throw IOException("The file arrived damaged. Try again.")
            }
            if (!part.renameTo(whole)) throw IOException("The file could not be saved.")
        }
        finish(now())
    }

    /** Waits for a network this download may use. */
    private suspend fun await(id: String, now: () -> Fetch) {
        fun may(net: Net) = net == Net.FREE || net == Net.COSTLY && now().anyNet
        if (may(network.value)) return
        note(id) { it.copy(speed = 0, what = if (network.value == Net.NONE) Pace.OFFLINE else Pace.WIFI) }
        combine(network, shownFetches) { net, _ -> net }.first { may(it) }
    }

    private suspend fun load(fetch: Fetch, piece: Piece) {
        val part = part(fetch, piece)
        if (part.length() > piece.size) part.delete()
        val from = part.length()
        if (from == piece.size) return
        val base = here(fetch) - from
        val request = hugging.request(hugging.address(fetch.repo, piece.path)).apply { if (from > 0) header("Range", "bytes=$from-") }.build()
        net.open(request) { answer ->
            when (answer.code) {
                200, 206 -> Unit
                401, 403 -> throw Gated()
                404 -> throw NoSuchModel()
                else -> throw IOException("Hugging Face returned error ${answer.code}.")
            }
            // Not every place continues in the middle. Then it begins again, rather than glue two beginnings together.
            val goesOn = answer.code == 206
            FileOutputStream(part, goesOn).use { out ->
                var done = if (goesOn) from else 0
                val bytes = ByteArray(1 shl 17)
                val input = answer.body.byteStream()
                var seen = System.nanoTime()
                var then = done
                var speed = 0.0
                note(fetch.id) { it.copy(done = base + done, what = Pace.LOADING) }
                while (true) {
                    val got = input.read(bytes)
                    if (got < 0) break
                    currentCoroutineContext().ensureActive()
                    if (done + got > piece.size) throw Stopped("The file is larger than expected.")
                    try {
                        out.write(bytes, 0, got)
                    } catch (_: IOException) {
                        throw Stopped("The phone is out of storage.")
                    }
                    done += got
                    val took = System.nanoTime() - seen
                    if (took > 400_000_000) {
                        val fresh = (done - then) * 1e9 / took
                        speed = if (speed == 0.0) fresh else speed * 0.7 + fresh * 0.3
                        seen = System.nanoTime()
                        then = done
                        note(fetch.id) { it.copy(done = base + done, speed = speed.toLong(), what = Pace.LOADING) }
                        if (network.value == Net.COSTLY && shownFetches.value.firstOrNull { it.id == fetch.id }?.anyNet == false) throw IOException("Mobile data")
                    }
                }
                out.fd.sync()
                if (done < piece.size) throw IOException("cut off")
            }
        }
    }

    private fun finish(fetch: Fetch) {
        if (fetch.id == VOICE_ID) {
            shownVoice.value = true
        } else if (fetch.into != null) {
            val eyes = fetch.eyes!!
            update(fetch.into) { it.copy(eyes = "${fetch.into}/${plain(eyes.path)}", eyesSize = eyes.size) }
        } else {
            val first = whole(fetch, fetch.pieces.first())
            val head = Gguf.read(first)
            refuse(head)
            val eyes = fetch.eyes
            val own = Own(
                fetch.id, fetch.name, fetch.label, "${fetch.id}/${first.name}", fetch.pieces.sumOf { it.size }, head, fetch.repo,
                eyes?.let { "${fetch.id}/${plain(it.path)}" }, eyes?.size ?: 0, at = System.currentTimeMillis(),
            )
            place(own)
            arriving.tryEmit(own)
        }
        shownFetches.update { all -> all.filter { it.id != fetch.id } }
        keepFetches()
        shownPaces.update { it - fetch.id }
    }

    private fun note(id: String, to: (Pace) -> Pace) = shownPaces.update { it + (id to to(it[id] ?: Pace())) }

    // --- Those that are here -------------------------------------------------------------------------

    /** Takes a model file from elsewhere on the phone. It is copied, as only the app's own files can be run. */
    suspend fun take(name: String, size: Long?, open: () -> InputStream, far: (Long) -> Unit = {}): Own = withContext(Dispatchers.IO) {
        val head = open().use { Gguf.read(it) }
        refuse(head)
        if (size != null && free() < size + SPARE) throw IOException("Not enough space: it needs ${gigabytes(size + SPARE)}, and ${gigabytes(free())} are free.")
        val id = UUID.randomUUID().toString()
        val home = File(folder, id).apply { mkdirs() }
        val file = File(home, plain(name).let { if (it.endsWith(".gguf", true)) it else "$it.gguf" })
        try {
            var done = 0L
            open().use { from ->
                file.outputStream().use { to ->
                    val bytes = ByteArray(1 shl 18)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val got = from.read(bytes)
                        if (got < 0) break
                        to.write(bytes, 0, got)
                        done += got
                        far(done)
                    }
                }
            }
            val stem = file.name.removeSuffix(".gguf")
            val label = Hugging.label(stem)
            val plainName = if (label == stem) stem else stem.dropLast(label.length).trimEnd('-', '_', '.')
            Own(id, head.name.ifBlank { plainName }.take(80), label.takeIf { it != stem }.orEmpty(), "$id/${file.name}", done, head, at = System.currentTimeMillis()).also(::place)
        } catch (no: Throwable) {
            home.deleteRecursively()
            throw no
        }
    }

    private fun refuse(head: Gguf) {
        if (head.type == "mmproj" || head.eyes) throw NotAModel("This is only the vision part of a model. It needs the model itself.")
        if (head.type != "model" || head.arch.isEmpty()) throw NotAModel("This file is part of a model and can't run alone.")
    }

    private fun place(own: Own) {
        shownOwn.update { listOf(own) + it }
        keepOwn()
    }

    fun update(id: String, to: (Own) -> Own) {
        shownOwn.update { all -> all.map { if (it.id == id) to(it) else it } }
        keepOwn()
    }

    fun remove(own: Own) {
        shownOwn.update { all -> all.filter { it.id != own.id } }
        keepOwn()
        shownFetches.value.firstOrNull { it.into == own.id }?.let { drop(it.id) }
        scope.launch(Dispatchers.IO) { File(folder, own.id).deleteRecursively() }
    }

    /** Folders no model and no download belongs to, left by an app that was stopped in the middle of something. */
    fun tidy() {
        val known = shownOwn.value.mapTo(HashSet()) { it.id } + shownFetches.value.map { it.id } + VOICE_ID
        folder.listFiles()?.filter { it.name !in known && System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
    }

    private class Stopped(why: String) : IOException(why)

    companion object {
        private const val OWN = "own-models"
        private const val FETCHES = "fetches"

        const val VOICE_ID = "voice"
        private const val VOICE_REPO = "audio-cpp/audio.cpp-gguf"

        /** Supertonic 3: ten voices in 31 languages. The same file the computer uses. */
        val VOICE = Piece("Supertonic-3-GGUF/supertonic-3-q8_0.gguf", 193_181_124, "9afe45ae82a5ffa0a4f0ec4d375ad280a7a2c126e8e1d0699d90514eabc7b918")

        /** The phone needs some room to itself. */
        private const val SPARE = 400L * 1024 * 1024

        /** The name without folders and without anything a file system could take for more than a name. */
        fun plain(path: String): String = path.substringAfterLast('/').replace(Regex("[^\\w.-]"), "_").trimStart('.').ifEmpty { "model" }

        fun gigabytes(bytes: Long): String = if (bytes < 1_000_000_000) "${bytes / 1_000_000} MB" else "%.1f GB".format(java.util.Locale.ROOT, bytes / 1e9)

        internal fun sum(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { from ->
                val bytes = ByteArray(1 shl 20)
                while (true) {
                    val got = from.read(bytes)
                    if (got < 0) break
                    digest.update(bytes, 0, got)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
