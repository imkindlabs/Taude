// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Message
import app.taude.text.ReadOut
import app.taude.text.bars
import app.taude.text.playTime
import kotlinx.coroutines.delay

/** How high the player under the header is. */
val READING = 46.dp

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

/** What is being read aloud, with everything to do about it: hold, move, speed, automatic reading, stop. */
@Composable
fun ReadingBar(app: Hub, reading: ReadOut, modifier: Modifier = Modifier) {
    val view by reading.view.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val feel = touch
    val paused = view.phase == ReadOut.Phase.PAUSED
    val total = view.seconds
    var at by remember(reading) { mutableFloatStateOf(0f) }
    var aim by remember(reading) { mutableStateOf<Float?>(null) }
    val calm = still
    LaunchedEffect(reading, view) {
        at = reading.at()
        while (view.phase == ReadOut.Phase.PLAYING) {
            if (calm) delay(500) else withFrameMillis { }
            at = reading.at()
        }
    }
    val shown = aim ?: at
    Row(modifier.fillMaxWidth().height(READING).windowInsetsPadding(besides(WindowInsetsSides.Right)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(if (paused) Icons.Play else Icons.Pause, if (paused) "Resume reading" else "Pause reading", { feel.tick(); reading.hold(!paused) }, iconSize = 18.dp)
        Wave(view, shown / total, Modifier.weight(1f).padding(horizontal = 6.dp).semantics {
            contentDescription = "Position"
            stateDescription = "${playTime(shown)} of ${playTime(total)}"
            progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..total)
            setProgress { reading.seek(it); true }
        }, onAim = { aim = it * total }) { share ->
            aim = null
            if (share != null) {
                feel.tick()
                reading.seek(share * total)
                at = reading.at()
            }
        }
        val whole = !view.writing && LocalConfiguration.current.screenWidthDp >= 400
        Words(if (whole) "${playTime(shown)} / ${playTime(total)}" else playTime(shown), Modifier.widthIn(min = 30.dp), NUMBERS, look.soft, 1, TextAlign.End)
        Word("${if (settings.pace % 1 == 0f) settings.pace.toInt().toString() else settings.pace.toString()}×", look.soft, Modifier.semantics { contentDescription = "Reading speed" }) {
            feel.tick()
            val next = SPEEDS[(SPEEDS.indexOf(settings.pace) + 1) % SPEEDS.size]
            app.set { it.copy(pace = next) }
            reading.speed(next)
        }
        Word("Auto-read", if (settings.aloud) look.blue else look.soft, Modifier.semantics {
            toggleableState = ToggleableState(settings.aloud)
        }) {
            feel.tick()
            readAlways(app, !settings.aloud)
        }
        IconButton(Icons.Cross, "Stop reading", { feel.tick(); Speaker.stop() }, color = look.soft, iconSize = 17.dp)
    }
}

private val NUMBERS = Type.tiny.copy(fontFeatureSettings = "tnum")

@Composable
private fun Word(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier, onClick: () -> Unit) =
    Box(modifier.height(40.dp).clip(SmallBox).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp), Alignment.Center) { Words(text, style = NUMBERS, color = color, lines = 1) }

/** Switching it off is silence at once. Switched on while a response is being written in the open chat [thread], that one is read already. */
fun readAlways(app: Hub, on: Boolean, thread: String? = null) {
    app.set { it.copy(aloud = on) }
    if (!on) return Speaker.stop()
    val talk = thread?.let { app.sourceOf(it)?.talk(it)?.value }
    if (talk?.run != null) talk.messages.lastOrNull(Message::mine)?.let { app.readAloud(thread, it.id) }
}

/** Bars of two with two between them, in the colour of the text. What was said is darker. A tap or a drag goes elsewhere. */
@Composable
private fun Wave(view: ReadOut.View, share: Float, modifier: Modifier, onAim: (Float) -> Unit, onGo: (Float?) -> Unit) {
    val ink = look.ink
    val aim by rememberUpdatedState(onAim)
    val go by rememberUpdatedState(onGo)
    Box(
        modifier.height(40.dp).pointerInput(Unit) {
            awaitEachGesture {
                fun part(x: Float) = (x / size.width).coerceIn(0f, 1f)
                val down = awaitFirstDown()
                down.consume()
                var last = part(down.position.x)
                aim(last)
                val whole = horizontalDrag(down.id) {
                    it.consume()
                    last = part(it.position.x)
                    aim(last)
                }
                go(if (whole) last else null)
            }
        }.drawBehind {
            val wide = 2.dp.toPx()
            val tallest = 20.dp.toPx()
            val all = bars(view, (size.width / (wide * 2)).toInt().coerceAtLeast(1))
            all.forEachIndexed { i, loud ->
                val tall = (loud * tallest).coerceAtLeast(wide)
                // The bar it is in fills as it goes.
                val said = (share * all.size - i).coerceIn(0f, 1f)
                drawRoundRect(ink.copy(alpha = 0.26f + said * 0.6f), Offset(i * wide * 2 + wide / 2, (size.height - tall) / 2), Size(wide, tall), CornerRadius(wide / 2))
            }
        },
    )
}

/** The sentence that is being read right now, for the message it stands in. */
val LocalSaying = compositionLocalOf<String?> { null }

/** The sentence of [message] that is being read, or null. */
@Composable
fun sayingOf(message: String): String? {
    val reading = Speaker.reading?.takeIf { Speaker.now == message } ?: return null
    val saying by produceState<String?>(null, reading) {
        while (true) {
            value = reading.saying()
            delay(150)
        }
    }
    return saying
}
