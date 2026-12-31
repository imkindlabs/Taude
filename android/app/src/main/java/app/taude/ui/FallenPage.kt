// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.taude.Fallen
import app.taude.Hub
import kotlinx.coroutines.launch

/** Stands in place of everything else after the app closed by itself twice in a row, so its owner always gets back in. */
@Composable
fun FallenPage(app: Hub) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val linked = app.computers.value
    fun on() { app.fallen.forget(); app.careful.value = false }
    Box(Modifier.fillMaxSize().background(look.page).safeDrawingPadding(), Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Mascot("sleep", 85.dp)
            Words("Taude crashed twice", Modifier.padding(top = 24.dp), Type.head, align = TextAlign.Center)
            Words("This is a bug in the app. Your chats are safe." + if (linked.isEmpty()) "" else " If it started after linking a computer, try removing the link.", Modifier.padding(top = 8.dp), Type.body, look.soft, align = TextAlign.Center)
            Column(Modifier.padding(top = 28.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                WideButton("Open it again", ::on, Modifier.fillMaxWidth(), Look3.MAIN, height = 52.dp)
                if (linked.isNotEmpty()) WideButton(if (linked.size == 1) "Remove the link to ${linked[0].name}" else "Remove all links", {
                    app.scope.launch { linked.forEach { app.forget(it, tellIt = false) }; on() }
                }, Modifier.fillMaxWidth(), height = 52.dp)
                app.fallen.last?.let { fall -> WideButton(if (copied) "Copied" else "Copy crash details", { copyText(context, Fallen.report(fall)); copied = true }, Modifier.fillMaxWidth(), height = 52.dp) }
            }
            Words("The details show where the app crashed and contain nothing from your chats.", Modifier.padding(top = 12.dp), Type.note, look.soft, align = TextAlign.Center)
        }
    }
}
