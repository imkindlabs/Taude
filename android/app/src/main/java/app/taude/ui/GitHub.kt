// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a call to GitHub does: while it goes on, when it is over, and when it is only asked for. */
class Deed(val going: String, val over: String, val plain: String)

private fun JsonObject.word(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

/** As on the server, anything but a plain "false" makes a private one. */
private val JsonObject.forEveryone get() = (this["private"] as? JsonPrimitive)?.let { !it.isString && it.contentOrNull == "false" } == true

private val HERE = setOf("commit", "create_branch", "switch_branch")
private val NAMES_THE_REPOSITORY = setOf("push", "create_repository")

/** Null for an action this phone has no words for yet. */
fun deedOf(args: JsonObject): Deed? {
    val number = args.word("number").trimStart('#').let { if (it.isEmpty()) "" else " #$it" }
    val branch = args.word("branch").ifEmpty { "this branch" }
    val repository = args.word("repository")
    fun deed(going: String, over: String, plain: String, what: String) = Deed("$going $what", "$over $what", "$plain $what")
    return when (args.word("action")) {
        "status" -> deed("Checking", "Checked", "Check", "this folder on GitHub")
        "list_repositories" -> deed("Listing", "Listed", "List", "your repositories")
        "read_file" -> deed("Reading", "Read", "Read", args.word("path").ifEmpty { "the files" })
        "list_pull_requests" -> deed("Listing", "Listed", "List", "the pull requests")
        "view_pull_request" -> deed("Reading", "Read", "Read", "pull request$number")
        "list_issues" -> deed("Listing", "Listed", "List", "the issues")
        "view_issue" -> deed("Reading", "Read", "Read", "issue$number")
        "commit" -> deed("Committing", "Committed", "Commit", "the changes")
        "push" -> deed("Pushing", "Pushed", "Push", "$branch to ${repository.ifEmpty { "GitHub" }}")
        "pull" -> deed("Pulling", "Pulled", "Pull", "the latest commits")
        "create_branch" -> deed("Creating", "Created", "Create", "the branch ${args.word("branch")}")
        "switch_branch" -> deed("Switching", "Switched", "Switch", "to ${args.word("branch")}")
        "create_repository" -> deed("Creating", "Created", "Create", "the ${if (args.forEveryone) "public" else "private"} repository $repository")
        "open_pull_request" -> deed("Opening", "Opened", "Open", "a pull request")
        "merge_pull_request" -> deed("Merging", "Merged", "Merge", "pull request$number")
        "create_issue" -> deed("Opening", "Opened", "Open", "an issue")
        "comment" -> deed("Commenting", "Commented", "Comment", if (number.isEmpty()) "on GitHub" else "on$number")
        else -> null
    }
}

/** The whole call in words, so nothing is allowed unseen: what it does first, then everything else it says. */
fun githubWish(args: JsonObject): String {
    val action = args.word("action")
    val deed = deedOf(args) ?: return args.entries.joinToString("\n") { (name, value) -> "$name: ${(value as? JsonPrimitive)?.contentOrNull ?: value}" }
    val files = (args["paths"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    val rest = listOf(
        "Repository" to if (action in NAMES_THE_REPOSITORY) "" else args.word("repository"),
        "Title" to args.word("title"),
        (when (action) { "commit" -> "Message"; "create_repository" -> "Description"; else -> "Text" }) to args.word("text"),
        "Files" to files.joinToString(", "),
        "Branch" to if (action == "push" || action == "create_branch" || action == "switch_branch") "" else args.word("branch"),
        "Into" to args.word("base"),
        "Merge method" to args.word("method"),
        "Search" to args.word("query"),
    )
    return (listOf(deed.plain) + rest.filter { it.second.isNotEmpty() }.map { (name, value) -> "$name: $value" }).joinToString("\n")
}

/** What anyone could see afterwards stands out before it is allowed. */
fun githubDangers(args: JsonObject) = if (args.word("action") == "create_repository" && args.forEveryone) listOf("Visible to everyone") else emptyList()

fun githubGoesOut(args: JsonObject) = args.word("action") !in HERE
