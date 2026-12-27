// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Never hands what is left of a pull to the page or sheet around it, or turning to the end would close it. */
private object Keeps : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}

/** A strip of values to turn. The one in the middle is chosen, and it always comes to rest on one. */
@Composable
fun Wheel(count: Int, at: Int, name: String, modifier: Modifier = Modifier, rows: Int = 3, text: (Int) -> String, onAt: (Int) -> Unit) {
    val feel = touch
    val scope = rememberCoroutineScope()
    val tall: Dp = 44.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val list = rememberLazyListState(at.coerceIn(0, count - 1))
    val tell by rememberUpdatedState(onAt)
    // How far the strip is turned, in values.
    val turned by remember {
        derivedStateOf { list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset / (list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1).toFloat() }
    }
    LaunchedEffect(list, count) {
        snapshotFlow { turned.roundToInt().coerceIn(0, count - 1) }.distinctUntilChanged().drop(1).collect {
            feel.tick()
            tell(it)
        }
    }
    Box(
        modifier.height(tall * rows).nestedScroll(Keeps).clearAndSetSemantics {
            contentDescription = name
            stateDescription = text(at.coerceIn(0, count - 1))
            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..(count - 1).coerceAtLeast(1).toFloat(), (count - 2).coerceAtLeast(0))
            setProgress { to -> scope.launch { list.scrollToItem(to.roundToInt().coerceIn(0, count - 1)) }; true }
        },
        Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(tall).clip(SmallBox).background(look.raised))
        LazyColumn(
            Modifier.fillMaxSize(), list, PaddingValues(vertical = tall * (rows / 2)),
            flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count, { it }) { i ->
                Box(
                    Modifier.fillMaxWidth().height(tall).graphicsLayer {
                        val away = abs(turned - i)
                        alpha = (1f - away * 0.55f).coerceAtLeast(0.2f)
                        val size = 1f - (away * 0.08f).coerceAtMost(0.16f)
                        scaleX = size
                        scaleY = size
                    },
                    Alignment.Center,
                ) { Words(text(i), style = Type.row, lines = 1) }
            }
        }
    }
}
