// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import androidx.compose.runtime.Immutable
import app.taude.line.Line
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.put

/** What the pages around the chats ask the computer for, in the shapes the desktop app uses too. */

@Serializable
data class Share(val used: Double = 0.0, val total: Double = 0.0)

@Serializable
data class Card(val name: String = "", val used: Double? = null, val total: Double = 0.0, val busy: Double? = null, val heat: Double? = null)

@Serializable
data class Disk(val free: Double = 0.0, val total: Double = 0.0)

@Serializable
data class Machine(val memory: Share = Share(), val app: Double? = null, val busy: Double? = null, val cards: List<Card> = emptyList(), val disk: Disk? = null)

@Serializable
data class FileEntry(val name: String, val kind: String = "file", val size: Long? = null, val hidden: Boolean = false)

@Serializable
data class MadeProject(val id: String, val name: String = "", val folder: String = "")

/** Whether a computer is signed in to GitHub, and whether it can ask for that with a code. */
@Serializable
data class GitHubNow(val login: String? = null, val code: Boolean = false, val tokenUrl: String = "")

@Serializable
data class CodeAsked(val id: String, val code: String, val url: String, val wait: Int = 5)

@Serializable
data class CodeNow(val pending: Boolean = true, val wait: Int? = null, val login: String? = null)

/** One repository of the person, named as "owner/name". */
@Immutable
@Serializable
data class Repository(val name: String, val description: String = "", val private: Boolean = false, val branch: String = "main", val pushed: String? = null) {
    val at: Long? get() = pushed?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
}

@Serializable
private data class Repositories(val repositories: List<Repository> = emptyList())

@Serializable
data class FileList(val path: String = "", val entries: List<FileEntry> = emptyList(), val truncated: Boolean = false)

@Serializable
data class FileHit(val path: String, val name: String = "")

@Serializable
data class FileHits(val results: List<FileHit> = emptyList())

@Serializable
data class Change(val path: String, val status: String = "modified", val oldPath: String? = null, val added: Int? = null, val removed: Int? = null)

@Serializable
data class Changes(val repo: Boolean = false, val branch: String? = null, val base: String? = null, val changes: List<Change> = emptyList(), val truncated: Boolean = false)

@Serializable
data class Diff(val diff: String = "", val binary: Boolean = false, val truncated: Boolean = false)

@Serializable
data class GitState(
    val writable: Boolean = false,
    val replying: List<String> = emptyList(),
    val branch: String? = null,
    val head: String? = null,
    val remote: String? = null,
    val remoteUrl: String? = null,
    val published: Boolean = false,
    val ahead: Int = 0,
    val incoming: Int = 0,
    val mainBranch: Boolean = false,
    val conflicts: Int = 0,
    val changed: Int = 0,
    val identity: Boolean = false,
    val message: String? = null,
    /** New files that are only saved when somebody says so. */
    val secret: List<String> = emptyList(),
    val large: List<String> = emptyList(),
    val made: List<String> = emptyList(),
) {
    /** Why a file is not saved with the others, or null for one that is. */
    fun aside(path: String): String? = when (path) {
        in secret -> "May hold a password or a key"
        in large -> "Very large"
        in made -> "Created by a tool"
        else -> null
    }
}

@Serializable
data class Commit(val sha: String, val author: String = "", val date: Long = 0, val subject: String = "", val local: Boolean = false)

@Serializable
data class Log(val commits: List<Commit> = emptyList(), val more: Boolean = false)

@Serializable
data class Branch(val name: String, val date: Long = 0, val current: Boolean = false)

@Serializable
data class Branches(val branches: List<Branch> = emptyList())

@Serializable
data class MadeImage(val id: String, val url: String = "", val prompt: String = "", val width: Int = 0, val height: Int = 0, val seed: Long = 0, val model: String = "", @SerialName("generation_seconds") val seconds: Double? = null, @SerialName("created_at") val at: Double = 0.0)

@Serializable
data class Gallery(val images: List<MadeImage> = emptyList(), @SerialName("has_more") val more: Boolean = false)

@Serializable
data class ImageJob(val id: String, val status: String = "", val position: Int? = null, val prompt: String = "", val width: Int = 0, val height: Int = 0, val workflow: String? = null, val error: String? = null, @SerialName("finished_at") val finished: Double? = null)

@Serializable
data class ImageJobs(val jobs: List<ImageJob> = emptyList())

@Serializable
data class ImageDefaults(val steps: Double? = null, val guidance: Double? = null)

@Serializable
data class ImageState(
    val loaded: Boolean = false,
    @SerialName("display_repo_id") val name: String? = null,
    @SerialName("repo_id") val repo: String? = null,
    val family: String? = null,
    /** What it can do: txt2img, img2img, edit and others. */
    val workflows: List<String> = emptyList(),
    @SerialName("generation_defaults") val defaults: ImageDefaults? = null,
)

/** How far the picture is that the computer makes right now. */
@Serializable
data class ImageSteps(
    val active: Boolean = false,
    val step: Int = 0,
    @SerialName("total_steps") val steps: Int = 0,
    val fraction: Float = 0f,
    /** What it looks like so far, as a small data address. */
    val preview: String? = null,
)

/** How far a picture model is that is being started. */
@Serializable
data class ImageLoad(val phase: String? = null, val fraction: Float = 0f, val error: String? = null) {
    val going get() = phase != null && phase != "ready" && phase != "error"
}

/** A picture model that lies on the computer. */
@Immutable
@Serializable
data class ImageModel(val id: String, val name: String = "", val quant: String? = null, val loaded: Boolean = false)

@Serializable
data class ImageModels(val models: List<ImageModel> = emptyList())

@Serializable
data class LibraryItem(
    val id: String,
    val name: String = "",
    val fileName: String = "",
    val contentType: String = "",
    val source: String = "",
    val sizeBytes: Long? = null,
    val fileUrl: String = "",
    val threadId: String? = null,
    val threadTitle: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val archived: Boolean = false,
    /** Only what stood in it was kept, and not the file. */
    val textOnly: Boolean = false,
    val model: kotlinx.serialization.json.JsonObject? = null,
) {
    /** A small picture of it, with its age in the address so that an old one is never shown. */
    val small get() = "/api/library/items/thumbnail?id=${id.inQuery()}&v=$updatedAt"
}

@Serializable
data class Library(val items: List<LibraryItem> = emptyList())

/** What the work in a chat's folder comes to, and the pull request it went into. */
@Serializable
data class Work(
    val repo: Boolean = false,
    val branch: String? = null,
    val base: String? = null,
    val files: Int = 0,
    val added: Int = 0,
    val removed: Int = 0,
    /** Files that are not saved yet. */
    val changed: Int = 0,
    val head: String? = null,
    val repository: String? = null,
    val pull: Pull? = null,
    /** Why no pull request can be opened: main, no_github, not_connected, nothing_saved. */
    val why: String? = null,
    val ready: Ready? = null,
) {
    /** What a new pull request would start with. */
    @Serializable
    data class Ready(val title: String = "", val text: String = "", val url: String = "", val sends: Boolean = false)
}

private fun project(id: String) = "/api/chat/projects/${id.inPath()}"

suspend fun Remote.machine(): Machine = ask("GET", "/api/linked/machine")
suspend fun Remote.files(project: String, path: String): FileList = ask("GET", "${project(project)}/files?path=${path.inQuery()}")
suspend fun Remote.findFiles(project: String, words: String): FileHits = ask("GET", "${project(project)}/files/search?q=${words.inQuery()}")
suspend fun Remote.fileText(project: String, path: String) = call("GET", contentOf(project, path))

/** Where the computer hands out a file of a project. */
fun contentOf(project: String, path: String) = "${project(project)}/files/content?path=${path.inQuery()}"
suspend fun Remote.changes(project: String, branch: Boolean = false): Changes = ask("GET", "${project(project)}/changes?counts=true&scope=${if (branch) "branch" else "uncommitted"}")
suspend fun Remote.diff(project: String, path: String, branch: Boolean = false): Diff = ask("GET", "${project(project)}/changes/diff?path=${path.inQuery()}&scope=${if (branch) "branch" else "uncommitted"}")
suspend fun Remote.git(project: String): GitState = ask("GET", "${project(project)}/git")
suspend fun Remote.log(project: String, skip: Int = 0): Log = ask("GET", "${project(project)}/git/log?skip=$skip&limit=40")
suspend fun Remote.commitFiles(project: String, sha: String): Changes = ask("GET", "${project(project)}/git/commits/$sha")
suspend fun Remote.commitDiff(project: String, sha: String, path: String): Diff = ask("GET", "${project(project)}/git/commits/$sha/diff?path=${path.inQuery()}")
suspend fun Remote.branches(project: String): Branches = ask("GET", "${project(project)}/git/branches")
suspend fun Remote.gitDo(project: String, what: String, body: String = "{}") = call("POST", "${project(project)}/git/$what", body)
suspend fun Remote.gitName(project: String, name: String, mail: String) = call("PUT", "${project(project)}/git/identity", body { put("name", name); put("email", mail) })
/** Where the folder goes is the computer's choice. */
suspend fun Remote.newProject(name: String): MadeProject = ask("POST", "/api/linked/projects", body { put("name", name) })
suspend fun Remote.copyProject(repository: String, sends: Boolean): MadeProject = ask("POST", "/api/linked/projects/copy", body { put("repository", repository); put("sendsWork", sends) })
suspend fun Remote.sendsWork(project: String, on: Boolean) = call("PATCH", "/api/linked/projects/${project.inPath()}", body { put("sendsWork", on) })
suspend fun Remote.github(): GitHubNow = ask("GET", "/api/linked/github")
suspend fun Remote.githubCode(): CodeAsked = ask("POST", "/api/linked/github/code", patience = 40)
suspend fun Remote.githubCode(id: String): CodeNow = ask("POST", "/api/linked/github/code/${id.inPath()}", patience = 40)
suspend fun Remote.repositories(words: String): List<Repository> = Line.json.decodeFromString<Repositories>(call("GET", "/api/linked/github/repositories?q=${words.inQuery()}", patience = 40).text).repositories
suspend fun Remote.work(project: String, thread: String): Work = ask("GET", "${project(project)}/git/pull-request?thread_id=${thread.inQuery()}")

/** A name for the changes in these files, from the model that answers new chats. */
suspend fun Remote.commitWords(project: String, paths: List<String>, model: String?): String = Line.json.decodeFromString<Words>(
    call("POST", "/api/linked/words", body { put("project", project); put("paths", kotlinx.serialization.json.JsonArray(paths.map { kotlinx.serialization.json.JsonPrimitive(it) })); put("model", model) }).text,
).text

@Serializable
private data class Words(val text: String = "")

suspend fun Remote.openPull(project: String, thread: String, work: Work, title: String, text: String, draft: Boolean): Pull = Line.json.decodeFromString(
    call("POST", "${project(project)}/git/pull-request", body {
        put("title", title)
        put("text", text)
        put("base", work.base)
        put("head", work.head)
        put("url", work.ready?.url)
        put("draft", draft)
        put("thread_id", thread)
    }).text,
)

suspend fun Remote.mergePull(project: String, pull: Pull, method: String): Pull = Line.json.decodeFromString(
    call("POST", "${project(project)}/git/pull-request/merge", body {
        put("repository", pull.repository)
        put("number", pull.number)
        put("sha", pull.sha)
        put("method", method)
    }).text,
)

suspend fun Remote.imageState(): ImageState = ask("GET", "/api/inference/images/status")
suspend fun Remote.imageJobs(): ImageJobs = ask("GET", "/api/inference/images/queue")
suspend fun Remote.gallery(skip: Int): Gallery = ask("GET", "/api/inference/images/gallery?limit=60&offset=$skip")
suspend fun Remote.library(): Library = ask("GET", "/api/library")
suspend fun Remote.imageSteps(): ImageSteps = ask("GET", "/api/inference/images/generate-progress")
suspend fun Remote.imageLoad(): ImageLoad = ask("GET", "/api/inference/images/load-progress")
suspend fun Remote.imageModels(): List<ImageModel> = ask<ImageModels>("GET", "/api/linked/image-models").models
suspend fun Remote.startImages(model: String) = call("POST", "/api/linked/image-models/$model/start")
suspend fun Remote.stopImages() = call("POST", "/api/linked/image-models/stop")
suspend fun Remote.dropImageJob(job: String) = call("POST", "/api/inference/images/queue/$job/cancel")
suspend fun Remote.deleteImage(id: String) = call("DELETE", "/api/inference/images/gallery/$id")

/** The way a model starts from a picture, the one that follows words best first. Null when it can't. */
val ImageState.starts: String? get() = listOf("edit", "reference", "img2img").firstOrNull { it in workflows }

/** With [from], a picture as a data address, it is made out of that one. */
suspend fun Remote.makeImage(prompt: String, wide: Int, tall: Int, defaults: ImageDefaults?, from: String? = null, way: String? = null) = call("POST", "/api/inference/images/queue", body {
    put("prompt", prompt)
    put("width", wide)
    put("height", tall)
    put("live_preview", true)
    if (from != null) {
        put("init_image", from)
        // Close enough to be the same picture, free enough to follow the words.
        if (way == "img2img") put("strength", 0.65) else put("workflow", way)
    }
    defaults?.steps?.let { put("steps", it.toInt()) }
    defaults?.guidance?.let { put("guidance", it) }
})

// --- Connected apps and skills -------------------------------------------------------------------------

@Immutable
@Serializable
data class Connector(val id: String, val name: String = "", /** Switched on on the computer. */ val on: Boolean = false, val kind: String? = null)

@Immutable
@Serializable
data class Connectors(val connectors: List<Connector> = emptyList(), /** What a new chat has when nobody said anything. */ val usual: List<String> = emptyList())

@Immutable
@Serializable
data class Skill(val name: String, val about: String = "", val on: Boolean = false, val source: String = "")

@Serializable
private data class SkillList(val skills: List<Skill> = emptyList())

@Serializable
data class SkillText(val name: String = "", val about: String = "", val text: String = "")

private fun inside(project: String?) = project?.let { "?projectId=${it.inQuery()}" }.orEmpty()

suspend fun Remote.connectors(project: String?): Connectors = ask("GET", "/api/linked/connectors${inside(project)}")
suspend fun Remote.skills(project: String?): List<Skill> = askSkills(project).skills
private suspend fun Remote.askSkills(project: String?): SkillList = Line.json.decodeFromString(call("GET", "/api/linked/skills${inside(project)}").text)
suspend fun Remote.skill(name: String, project: String?): SkillText = ask("GET", "/api/linked/skills/${name.inPath()}${inside(project)}")
suspend fun Remote.switchSkill(name: String, on: Boolean) = call("PUT", "/api/linked/skills/${name.inPath()}", body { put("on", on) })

// --- What every chat is told ---------------------------------------------------------------------------

@Immutable
@Serializable
data class Fact(val key: String, val text: String = "")

@Immutable
@Serializable
data class Memory(val on: Boolean = false, val revision: Int = 0, val facts: List<Fact> = emptyList())

@Immutable
@Serializable
data class Told(val text: String = "", val memory: Memory = Memory())

suspend fun Remote.told(): Told = ask("GET", "/api/linked/instructions")
suspend fun Remote.tell(text: String): Told = ask("PUT", "/api/linked/instructions", body { put("text", text) })
suspend fun Remote.remember(on: Boolean): Told = ask("PUT", "/api/linked/instructions", body { put("memory", on) })

/** One thing by its key, or all of them with "*". */
suspend fun Remote.forget(key: String, revision: Int): Told = ask("PUT", "/api/linked/instructions", body { put("forget", key); put("revision", revision) })

/** A voice on the computer that reads aloud. The [english] ones speak nothing else; the others speak 31 languages. */
@Immutable
@Serializable
data class NaturalVoice(val id: String, val name: String = "", val woman: Boolean = false, val english: Boolean = false)

@Serializable
data class NaturalVoices(val voices: List<NaturalVoice> = emptyList())

// --- Commands behind the answers -----------------------------------------------------------------------

@Immutable
@Serializable
data class Behind(
    val id: String,
    val kind: String = "",
    val command: String = "",
    val state: String = "",
    val at: Long = 0,
    val ms: Long = 0,
    /** What it ended with; 0 is fine. */
    val code: Int? = null,
    /** Who stopped it. */
    val by: String? = null,
    val lines: Int = 0,
    val tail: String? = null,
) {
    val running get() = state == "running"
}

@Serializable
data class BehindList(val tasks: List<Behind> = emptyList())

/** A website that is being built on the computer. */
@Serializable
data class Website(
    val port: Int,
    val title: String = "",
    /** False for what a page talks to and nobody looks at, such as the server behind it. */
    val page: Boolean = false,
    val thread: String? = null,
    val project: String? = null,
)

@Serializable
data class Websites(val sites: List<Website> = emptyList())

suspend fun Remote.websites(): List<Website> = ask<Websites>("GET", "/api/linked/websites").sites
suspend fun Remote.visit(port: Int, id: String, first: ByteArray, onOpen: () -> Unit, onData: suspend (ByteArray) -> Unit) = line.visit("/api/linked/websites/$port/visits/$id", first, onOpen, onData)
suspend fun Remote.say(id: String, more: ByteArray) = line.say("/api/linked/websites/visits/$id", more)

suspend fun Remote.behind(thread: String): List<Behind> = ask<BehindList>("GET", "/api/linked/threads/${thread.inPath()}/background").tasks
suspend fun Remote.stopBehind(thread: String, task: String) = call("POST", "/api/linked/threads/${thread.inPath()}/background/${task.inPath()}/stop")
