// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/** In the side menu while there is a newer version. Says whether it is there. */
@Composable
fun NewerCard(app: Hub, modifier: Modifier = Modifier): Boolean {
    val now by app.newer.now.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val release = now.release ?: return false
    if (settings.later == release.version) return false
    val context = LocalContext.current
    Box(modifier.fillMaxWidth().clip(Box14).background(look.card)) {
        Column(Modifier.padding(14.dp, 13.dp)) {
            Words("Taude ${release.version} is available", Modifier.padding(end = 30.dp), Type.small)
            Words(how(now, release), style = Type.note, color = if (now.problem != null) look.warn else look.soft)
            val percent = now.percent
            if (percent != null) Box(Modifier.padding(top = 12.dp, bottom = 4.dp).fillMaxWidth().height(4.dp).clip(orRound(2.dp)).background(look.raised)) {
                Box(Modifier.fillMaxWidth(percent / 100f).fillMaxHeight().background(look.blue))
            } else Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                WideButton(next(now), { go(app, context, now) }, kind = Look3.BLUE, height = 38.dp)
                WideButton("What's new", { openLink(context, release.page) }, height = 38.dp)
            }
        }
        if (now.percent == null) IconButton(Icons.Cross, "Not now", { app.set { it.copy(later = release.version) } }, Modifier.align(Alignment.TopEnd), color = look.soft, size = 40.dp, iconSize = 17.dp)
    }
    return true
}

/** On the page about the app: what there is, a way to ask now, and whether it asks by itself. */
@Composable
fun NewerLines(app: Hub) {
    val now by app.newer.now.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val release = now.release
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
