// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub

/**
 * The one thing the side menu tells about after an update. For the next one, change this name, the sentence, the
 * picture and where it leads. Never more than one at a time. A phone that starts for the first time has seen it.
 */
const val NEWS = "own-models"

/** Stands there until it is closed or followed, and never again after that. */
@Composable
fun NewsCard(app: Hub, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val settings by app.settings.collectAsStateWithLifecycle()
    fun seen() = app.set { it.copy(news = NEWS) }
    AnimatedVisibility(settings.news != NEWS, exit = if (still) fadeOut() else fadeOut() + shrinkVertically()) {
        Box(modifier.fillMaxWidth().clip(Box14).background(look.card).clickable(role = Role.Button) { seen(); onOpen() }) {
            Row(Modifier.padding(start = 14.dp, end = 20.dp, top = 13.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(look.blueWash).padding(horizontal = 7.dp, vertical = 3.dp)) { Words("New", style = Type.tiny, color = look.blue) }
                    Words("Models that run on this phone, without internet", Modifier.padding(top = 8.dp), Type.small)
                }
                ChipInPhone()
            }
            IconButton(Icons.Cross, "Don't show again", ::seen, Modifier.align(Alignment.TopEnd), color = look.soft, size = 40.dp, iconSize = 17.dp)
        }
    }
}

/** A phone with a chip in it. */
@Composable
private fun ChipInPhone() {
    val (line, light) = look.soft to look.blue
    Canvas(Modifier.size(28.dp, 45.dp)) {
        val w = 1.6.dp.toPx()
        drawRoundRect(line, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(6.dp.toPx()), Stroke(w))
        drawLine(line, Offset(size.width / 2 - 3.5.dp.toPx(), size.height - 5.dp.toPx()), Offset(size.width / 2 + 3.5.dp.toPx(), size.height - 5.dp.toPx()), w, StrokeCap.Round)
        val chip = 10.dp.toPx()
        val at = Offset((size.width - chip) / 2, (size.height - chip) / 2 - 2.dp.toPx())
        drawRoundRect(light, at, Size(chip, chip), CornerRadius(2.5.dp.toPx()), Stroke(w))
        val leg = 3.dp.toPx()
        for (k in 1..2) {
            val step = chip * k / 3
            drawLine(light, Offset(at.x + step, at.y - leg), Offset(at.x + step, at.y), w)
            drawLine(light, Offset(at.x + step, at.y + chip), Offset(at.x + step, at.y + chip + leg), w)
            drawLine(light, Offset(at.x - leg, at.y + step), Offset(at.x, at.y + step), w)
            drawLine(light, Offset(at.x + chip, at.y + step), Offset(at.x + chip + leg, at.y + step), w)
        }
    }
}
