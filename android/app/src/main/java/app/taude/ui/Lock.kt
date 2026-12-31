// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The app while it is locked: still there, but not drawn, not read out, and closed to fingers and keys. */
@Composable
fun Shut(locked: Boolean, content: @Composable () -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(locked) {
        if (!locked) return@LaunchedEffect
        focus.clearFocus(true)
        keyboard?.hide()
    }
    Box(
        Modifier.fillMaxSize().then(if (locked) Modifier.clearAndSetSemantics {} else Modifier)
            .drawWithContent { if (!locked) drawContent() }
            .focusProperties { onEnter = { if (locked) cancelFocusChange() } }.focusGroup(),
    ) { content() }
}

/** Lies over everything while the app is locked, and clears away once the phone knows who it is. */
@Composable
fun LockPage(locked: Boolean, onUnlock: () -> Unit, onBack: () -> Unit) {
    val shown = remember { Animatable(if (locked) 1f else 0f) }
    var there by remember { mutableStateOf(locked) }
    if (locked) there = true
    val calm = still
    LaunchedEffect(locked) {
        if (locked) {
            // At once: what is behind it must not be seen first.
            shown.snapTo(1f)
            onUnlock()
        } else {
            shown.animateTo(0f, tween(if (calm) 120 else 240))
            there = false
        }
    }
    if (!there) return
    BackHandler(locked) { onBack() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = if (locked) 1f else shown.value }.background(look.page).then(
            if (locked) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() } } } else Modifier,
        ),
        Alignment.Center,
    ) {
        Column(Modifier.graphicsLayer { translationY = (1f - (if (locked) 1f else shown.value)) * -24.dp.toPx() }, Arrangement.Center, Alignment.CenterHorizontally) {
            Mascot("sleep", 85.dp)
            Words("Taude is locked", Modifier.padding(top = 20.dp, bottom = 20.dp).semantics { heading() }, Type.head)
            WideButton("Unlock", onUnlock)
        }
    }
}
