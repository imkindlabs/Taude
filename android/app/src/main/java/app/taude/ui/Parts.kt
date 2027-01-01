// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Corners are a mix. A circle or a pill is what you press to make something happen, a switch or a small tag.
 * Soft is what you write in or read. Lists, menus, files and code stay as straight as in the other version.
 */
val Round = RoundedCornerShape(percent = 50)
val SmallBox = RoundedCornerShape(12.dp)
val Box14 = RoundedCornerShape(16.dp)
val PictureCorner = RoundedCornerShape(12.dp)
/** The message box, and what lies over the page. */
val Soft = RoundedCornerShape(22.dp)
/** The sign in front of a step is a circle. */
val StepCorner = 9.dp

/** Buttons that belong together stand side by side as one pill with thin gaps. */
fun joined(first: Boolean, last: Boolean): RoundedCornerShape {
    val a = if (first) CornerSize(50) else CornerSize(7.dp)
    val z = if (last) CornerSize(50) else CornerSize(7.dp)
    return RoundedCornerShape(topStart = a, bottomStart = a, topEnd = z, bottomEnd = z)
}

/** The same for things that stand under each other. */
fun joinedDown(first: Boolean, last: Boolean): RoundedCornerShape {
    val a = if (first) 24.dp else 0.dp
    val z = if (last) 24.dp else 0.dp
    return RoundedCornerShape(topStart = a, topEnd = a, bottomStart = z, bottomEnd = z)
}

/** Pressing lights a thing up at once and lets it go softly. */
data class PressLight(private val light: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, light)

    private class Node(private val source: InteractionSource, private val light: Color) : Modifier.Node(), DrawModifierNode {
        private val shown = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { touch ->
                    launch {
                        when (touch) {
                            is PressInteraction.Press -> shown.animateTo(1f, tween(60)) { invalidateDraw() }
                            is PressInteraction.Release, is PressInteraction.Cancel -> shown.animateTo(0f, tween(260)) { invalidateDraw() }
                        }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (shown.value > 0f) drawRect(light.copy(alpha = light.alpha * shown.value))
        }
    }
}

@Composable
fun Words(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.body,
    color: Color = look.ink,
    lines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Unspecified,
) = BasicText(
    text, modifier, style.copy(color = color, textAlign = align), maxLines = lines,
    overflow = when {
        lines == Int.MAX_VALUE -> TextOverflow.Clip
        // "Plan the trip (2)": the end is what tells a branch from its chat.
        lines == 1 && text.endsWith(')') && NUMBERED.containsMatchIn(text) -> TextOverflow.MiddleEllipsis
        else -> TextOverflow.Ellipsis
    },
)

private val NUMBERED = Regex(""" \(\d{1,3}\)$""")

@Composable
fun Words(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.body,
    color: Color = look.ink,
    lines: Int = Int.MAX_VALUE,
) = BasicText(
    text, modifier, style.copy(color = color), maxLines = lines,
    overflow = if (lines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
)

@Composable
fun Sign(icon: ImageVector, modifier: Modifier = Modifier, color: Color = look.ink, size: Dp = 20.dp) =
    Image(rememberVectorPainter(icon), null, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** A drawn box of [size] with a touch area of at least 48. [name] is what a screen reader says. */
@Composable
fun IconButton(
    icon: ImageVector,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = look.ink,
    fill: Color = Color.Transparent,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    wide: Dp = size,
    iconSize: Dp = 21.dp,
    shape: Shape = Round,
    onHold: (() -> Unit)? = null,
) {
    val shownFill by animateColorAsState(fill, tween(140), label = "fill")
    Box(
        modifier.size(wide, size).clip(shape).background(shownFill)
            .then(
                if (onHold != null) {
                    Modifier.combinedClickable(enabled = enabled, role = Role.Button, onClickLabel = name, onLongClick = onHold, onClick = onClick)
                } else {
                    Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                },
            )
            .semantics { contentDescription = name },
        Alignment.Center,
    ) { Sign(icon, Modifier.dim(enabled, 0.35f), color, iconSize) }
}

enum class Look3 { MAIN, PLAIN, WARN, BLUE, CARD }

/**
 * Pale while it can't be used. The layer is always there: when one comes and goes with `Modifier.alpha`,
 * what was drawn under it is not drawn again and buttons lose their ground.
 */
fun Modifier.dim(whole: Boolean, to: Float = 0.4f): Modifier = graphicsLayer { alpha = if (whole) 1f else to }

@Composable
fun WideButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: Look3 = Look3.PLAIN,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 48.dp,
) {
    val colors = look
    val fill = when (kind) {
        Look3.MAIN -> colors.ink
        Look3.PLAIN -> colors.raised
        Look3.CARD -> colors.card
        Look3.WARN -> colors.warnWash
        Look3.BLUE -> colors.blueWash
    }
    val ink = when (kind) {
        Look3.MAIN -> colors.inkOnInk
        Look3.PLAIN, Look3.CARD -> colors.ink
        Look3.WARN -> colors.warn
        Look3.BLUE -> colors.blue
    }
    val ground by animateColorAsState(if (enabled) fill else fill.copy(alpha = fill.alpha * if (kind == Look3.MAIN) 0.3f else 0.6f), tween(160), label = "ground")
    Row(
        modifier.heightIn(min = height).clip(Round).background(ground).dim(enabled, 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Sign(icon, color = ink, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Words(text, style = Type.button, color = ink, lines = 1)
    }
}

@Composable
fun Switch(on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = look
    val fill by animateColorAsState(if (on) colors.blueFill else colors.pressed, tween(160), label = "switch")
    val at by animateDpAsState(if (on) 21.dp else 3.dp, spring(0.8f, 900f), label = "knob")
    Box(modifier.size(44.dp, 26.dp).dim(enabled, 0.4f).clip(Round).background(fill)) {
        Box(Modifier.offset(at, 3.dp).size(20.dp).clip(Round).background(Color.White))
    }
}

/** Rows that belong together: one box, thin gaps between them. */
@Composable
fun Group(modifier: Modifier = Modifier, title: String? = null, note: String? = null, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Words(title, Modifier.padding(start = 12.dp, bottom = 10.dp).semantics { heading() }, Type.section, look.soft)
        }
        Column(Modifier.clip(Box14), Arrangement.spacedBy(2.dp)) { content() }
        if (note != null) Words(note, Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp), Type.note, look.soft)
    }
}

@Composable
fun Line(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    color: Color = look.ink,
    enabled: Boolean = true,
    onHold: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    start: (@Composable () -> Unit)? = null,
    end: (@Composable RowScope.() -> Unit)? = null,
) {
    val press = when {
        onClick == null || !enabled -> Modifier
        onHold != null -> Modifier.combinedClickable(onLongClick = onHold, onClick = onClick)
        else -> Modifier.clickable(onClick = onClick)
    }
    Row(
        modifier.fillMaxWidth().background(look.card).then(press).heightIn(min = 58.dp).dim(enabled, 0.45f)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (start != null) {
            start()
            Spacer(Modifier.width(14.dp))
        } else if (icon != null) {
            Sign(icon, color = if (color == look.ink) look.soft else color)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Words(title, style = Type.row, color = color)
            if (detail != null) Words(detail, style = Type.note, color = look.soft)
        }
        if (value != null) Words(value, Modifier.padding(start = 12.dp), Type.small, look.soft, 1)
        if (end != null) {
            Spacer(Modifier.width(12.dp))
            end()
        } else if (onClick != null && value == null && color == look.ink) {
            Sign(Icons.ChevronRight, Modifier.padding(start = 8.dp), look.faint, 18.dp)
        }
    }
}

@Composable
fun SwitchLine(title: String, on: Boolean, onChange: (Boolean) -> Unit, detail: String? = null, icon: ImageVector? = null, enabled: Boolean = true) {
    val feel = touch
    Row(
        Modifier.fillMaxWidth().background(look.card)
            .toggleable(on, enabled = enabled, role = Role.Switch) {
                feel.tick()
                onChange(it)
            }
            .heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Sign(icon, color = look.soft)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f).dim(enabled, 0.45f)) {
            Words(title, style = Type.row)
            if (detail != null) Words(detail, style = Type.note, color = look.soft)
        }
        Spacer(Modifier.width(12.dp))
        Switch(on, enabled = enabled)
    }
}

/** A field in a box. [secret] hides what is typed. */
@Composable
fun Field(
    state: TextFieldState,
    hint: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.row,
    single: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 8,
    icon: ImageVector? = null,
    secret: Boolean = false,
    options: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
    change: InputTransformation? = null,
    fill: Color = look.raised,
) {
    val colors = look
    val frame = TextFieldDecorator { inner ->
        Row(
            Modifier.clip(Box14).background(fill).defaultMinSize(minHeight = 48.dp).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Sign(icon, color = colors.soft, size = 18.dp)
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f)) {
                if (state.text.isEmpty()) Words(hint, style = style, color = colors.faint, lines = if (single) 1 else 3)
                inner()
            }
        }
    }
    val named = modifier.semantics { contentDescription = hint }
    val done = onDone?.let { act -> KeyboardActionHandler { act() } }
    if (secret) {
        BasicSecureTextField(
            state, named, textStyle = style.copy(color = colors.ink), keyboardOptions = options, onKeyboardAction = done,
            cursorBrush = SolidColor(colors.blue), decorator = frame,
        )
    } else {
        BasicTextField(
            state, named, textStyle = style.copy(color = colors.ink), keyboardOptions = options, onKeyboardAction = done,
            inputTransformation = change, cursorBrush = SolidColor(colors.blue), decorator = frame,
            lineLimits = if (single) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minLines, maxLines),
        )
    }
}

/** The same height and letters for every search in the app: a line to type in, not a box that fills the page. */
@Composable
fun SearchField(state: TextFieldState, hint: String, modifier: Modifier = Modifier, fill: Color = look.raised) = BasicTextField(
    state, modifier.fillMaxWidth().semantics { contentDescription = hint },
    textStyle = Type.search.copy(color = look.ink), cursorBrush = SolidColor(look.blue), lineLimits = TextFieldLineLimits.SingleLine,
    // A name of a model or a file begins small, and a wrong guess of the keyboard finds nothing.
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
    onKeyboardAction = LocalSoftwareKeyboardController.current.let { keys -> KeyboardActionHandler { keys?.hide() } },
    decorator = { inner ->
        Row(Modifier.clip(Round).background(fill).height(SEARCH).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Sign(Icons.Search, color = look.soft, size = 17.dp)
            Box(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                if (state.text.isEmpty()) Words(hint, style = Type.search, color = look.faint, lines = 1)
                inner()
            }
            if (state.text.isNotEmpty()) IconButton(Icons.Cross, "Clear", { state.clearText() }, color = look.soft, size = SEARCH, iconSize = 16.dp)
        }
    },
)

val SEARCH = 40.dp

fun Modifier.boxed(fill: Color, line: Color, shape: Shape = Box14) = clip(shape).background(fill).border(1.dp, line, shape)

/** The small dot that says how something stands. It breathes while work goes on. */
@Composable
fun StateSquare(color: Color, breathing: Boolean = false, modifier: Modifier = Modifier) {
    val dim = if (breathing && !still) breath() else 1f
    Box(modifier.size(8.dp).graphicsLayer { alpha = dim }.clip(Round).background(color))
}

/** Turns while something is being worked on, a step at a time like a clock's hand. */
@Composable
fun Working(modifier: Modifier = Modifier, size: Dp = 18.dp, name: String = "Working") {
    val resting = still
    val step by androidx.compose.runtime.produceState(0, resting) {
        while (!resting) {
            kotlinx.coroutines.delay(110)
            value = (value + 1) % 8
        }
    }
    Sign(Icons.Loading, modifier.semantics { if (name.isNotEmpty()) contentDescription = name }.graphicsLayer { rotationZ = step * 45f }, look.soft, size)
}

/** One slow breath shared by everything that breathes, so they breathe together. */
@Composable
private fun breath(): Float {
    val now by androidx.compose.runtime.produceState(1f) {
        while (true) {
            androidx.compose.runtime.withFrameMillis { t -> value = 0.35f + 0.65f * ((1 + kotlin.math.cos(t % 1800 / 1800.0 * 2 * Math.PI)) / 2).toFloat() }
            kotlinx.coroutines.delay(48)
        }
    }
    return now
}

@Composable
fun Empty(icon: ImageVector?, title: String, note: String, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) = Column(
    modifier.fillMaxWidth().padding(horizontal = 40.dp), Arrangement.Center, Alignment.CenterHorizontally,
) {
    if (icon != null) {
        Box(Modifier.size(56.dp).clip(SmallBox).background(look.card), Alignment.Center) { Sign(icon, color = look.soft, size = 24.dp) }
        Spacer(Modifier.size(16.dp))
    }
    Words(title, style = Type.head, align = TextAlign.Center)
    Spacer(Modifier.size(6.dp))
    Words(note, style = Type.small, color = look.soft, align = TextAlign.Center)
    Spacer(Modifier.size(20.dp))
    extra()
}

/** A piece of [value] coloured bar. */
@Composable
fun Meter(value: Float, modifier: Modifier = Modifier, color: Color = look.blueFill) = Box(
    modifier.fillMaxWidth().heightIn(min = 6.dp, max = 6.dp).clip(Round).background(look.pressed),
) {
    Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).heightIn(min = 6.dp).clip(Round).background(color))
}

@Composable
fun said(on: Boolean) = Modifier.semantics { stateDescription = if (on) "Selected" else "Not selected" }
