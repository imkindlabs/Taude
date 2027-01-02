// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.NewerNow
import app.taude.data.Release
import app.taude.phone.Shelf

/** Hands the file to Android, which asks before it installs anything. */
private fun install(app: Hub, context: Context) {
    val file = app.newer.file() ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    app.guard.errand = true
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { app.stage.say("Android can't open the file") }
}

private fun how(now: NewerNow, release: Release): String = when {
    now.percent != null -> "Downloading, ${now.percent}%"
    now.ready -> "Downloaded, ready to install"
    now.problem != null -> now.problem
    else -> "${Shelf.gigabytes(release.size)} download"
}

private fun next(now: NewerNow): String = if (now.ready) "Install" else if (now.problem != null) "Try again" else "Update"

private fun go(app: Hub, context: Context, now: NewerNow) = if (now.ready) install(app, context) else app.newer.fetch()

/** Whether there is a newer version that nobody here has looked at yet. Nobody is asked to update: a dot leads to it. */
@Composable
fun newerUnseen(app: Hub): Boolean {
    val now by app.newer.now.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    return now.release != null && now.release?.version != settings.later
}

@Composable
fun NewerDot(modifier: Modifier = Modifier) = Box(modifier.size(8.dp).background(look.blue, CircleShape))

/** On the page about the app: what there is, a way to ask now, and whether it asks by itself. */
@Composable
fun NewerLines(app: Hub) {
    val now by app.newer.now.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val release = now.release
    LaunchedEffect(release) { if (release != null && settings.later != release.version) app.set { it.copy(later = release.version) } }
    Group {
        if (release != null) {
            Line("Taude ${release.version} is available", detail = how(now, release), icon = Icons.Download, value = if (now.percent == null) next(now) else "", onClick = { go(app, context, now) })
            Line("What's new", icon = Icons.Text, onClick = { openLink(context, release.page) })
        } else Line(
            "Check for updates",
            detail = when {
                now.asking -> "Checking"
                now.problem != null -> now.problem
                now.at > 0 -> "Up to date, checked ${ago(now.at)}"
                else -> null
            },
            icon = Icons.Download, value = "", onClick = { app.act { runCatching { app.newer.look() } } },
        )
        SwitchLine("Check automatically", settings.updates, { on -> app.set { it.copy(updates = on) } }, detail = "Once a day, on GitHub")
    }
}
