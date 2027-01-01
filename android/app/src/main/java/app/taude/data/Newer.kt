// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import androidx.compose.runtime.Immutable
import app.taude.line.Line
import app.taude.phone.NoNet
import app.taude.phone.open
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

/** A newer Taude: the file for phones and the page that tells what is new. */
@Immutable
@Serializable
data class Release(val version: String, val page: String, val file: String, val size: Long, val sum: String? = null)

/** What is remembered between two starts: when it was asked last, and what came of it. */
@Serializable
data class Asked(val at: Long = 0, val found: Release? = null)

@Immutable
data class NewerNow(
    val release: Release? = null,
    /** When GitHub was asked last, or 0. */
    val at: Long = 0,
    val asking: Boolean = false,
    /** How much of the file is here, of 100. */
    val percent: Int? = null,
    /** The file is here and whole. */
    val ready: Boolean = false,
    val problem: String? = null,
)

/**
 * Looks on GitHub for a newer Taude and fetches it when its owner says so. Android itself only takes a file that is
 * signed with the same key as the app that is there.
 */
class Newer(
    private val store: Store,
    private val folder: File,
    private val scope: CoroutineScope,
    private val version: String,
    net: OkHttpClient,
    private val asks: String = "https://api.github.com/repos/imkindlabs/Taude/releases/latest",
    private val from: String = "https://github.com/imkindlabs/Taude/releases/download/",
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val net = net.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()
    private val state = MutableStateFlow(NewerNow())
    val now = state.asStateFlow()
    private var fetching: Job? = null

    init {
        val last = store.get<Asked>(NAME) ?: Asked()
        val found = last.found?.takeIf(::isNewer)
        // After an update the file has done its work.
        folder.listFiles()?.filter { found == null || it != fileOf(found) }?.forEach { it.delete() }
        state.value = NewerNow(found, last.at, ready = found != null && fileOf(found).length() == found.size)
    }

    private fun isNewer(release: Release) = ageOf(release.version, version) == Age.NEWER

    private fun fileOf(release: Release) = File(folder, "taude-${release.version}.apk")

    /** The file to install, once it is here. */
    fun file(): File? = state.value.takeIf { it.ready }?.release?.let(::fileOf)

    /** At most once a day by itself. */
    suspend fun lookIfDue() {
        if (clock() - state.value.at !in 0 until DAY) runCatching { look() }
    }

    suspend fun look() {
        if (state.value.asking) return
        state.update { it.copy(asking = true, problem = null) }
        try {
            val latest = withContext(Dispatchers.IO) { latest() }
            val found = latest?.takeIf(::isNewer)
            store.put(NAME, Asked(clock(), found))
            state.update {
                if (found == it.release) it.copy(at = clock())
                else {
                    fetching?.cancel()
                    NewerNow(found, clock())
                }
            }
        } catch (no: IOException) {
            state.update { it.copy(problem = if (no is NoNet) no.message else "GitHub can't be reached") }
            throw no
        } finally {
            state.update { it.copy(asking = false) }
        }
    }

    private suspend fun latest(): Release? {
        val request = Request.Builder().url(asks).header("Accept", "application/vnd.github+json").header("User-Agent", "Taude").build()
        val raw = try {
            net.open(request) { if (it.code == 404) null else if (it.isSuccessful) it.body.string() else throw IOException("GitHub said ${it.code}") }
        } catch (no: java.net.UnknownHostException) {
            throw NoNet(no)
        } ?: return null
        val page = runCatching { Line.json.decodeFromString<Page>(raw) }.getOrElse { throw IOException("GitHub's answer can't be read") }
        val file = page.assets.firstOrNull { it.name.endsWith(".apk") && it.address.startsWith(from) } ?: return null
        return Release(page.tag.removePrefix("v"), page.address, file.address, file.size, file.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
    }

    /** Fetches the file. Asked again while it runs, it does nothing. */
    fun fetch() {
        val release = state.value.release ?: return
        if (state.value.ready || fetching?.isActive == true) return
        state.update { it.copy(percent = 0, problem = null) }
        fetching = scope.launch {
            try {
                withContext(Dispatchers.IO) { fetch(release) }
                state.update { it.copy(ready = true, percent = null) }
            } catch (no: IOException) {
                ensureActive()
                state.update { it.copy(percent = null, problem = if (no is Damaged) no.message else "Download interrupted") }
            } finally {
                state.update { it.copy(percent = null) }
            }
        }
    }

    private suspend fun fetch(release: Release) {
        folder.mkdirs()
        val part = File(folder, "part")
        try {
            val sum = MessageDigest.getInstance("SHA-256")
            net.open(Request.Builder().url(release.file).header("User-Agent", "Taude").build()) { answer ->
                if (!answer.isSuccessful) throw IOException("GitHub said ${answer.code}")
                part.outputStream().use { out ->
                    val piece = ByteArray(64 * 1024)
                    val source = answer.body.byteStream()
                    var done = 0L
                    while (true) {
                        val read = source.read(piece)
                        if (read < 0) break
                        done += read
                        if (done > release.size) throw Damaged()
                        out.write(piece, 0, read)
                        sum.update(piece, 0, read)
                        val percent = (done * 100 / release.size).toInt()
                        state.update { if (it.percent == percent) it else it.copy(percent = percent) }
                    }
                    if (done < release.size) throw IOException("The file ended early")
                }
            }
            if (release.sum != null && sum.digest().joinToString("") { "%02x".format(it) } != release.sum) throw Damaged()
            if (!part.renameTo(fileOf(release))) throw IOException("The file could not be kept")
        } finally {
            part.delete()
        }
    }

    private class Damaged : IOException("The download was damaged. Try again.")

    @Serializable
    private data class Page(@SerialName("tag_name") val tag: String, @SerialName("html_url") val address: String, val assets: List<Asset> = emptyList())

    @Serializable
    private data class Asset(val name: String, @SerialName("browser_download_url") val address: String, val size: Long, val digest: String? = null)

    private companion object {
        const val NAME = "newer"
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
