// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.provider.Settings as Phone
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import app.bleep.R

/** Bleep's colours, the same as the desktop's. Blue is switched on, chosen or a link; red sends or warns. */
@Immutable
data class Colors(
    val dark: Boolean,
    val ground: Color,
    val page: Color,
    val queue: Color,
    val card: Color,
    val raised: Color,
    val pressed: Color,
    val line: Color,
    val ink: Color,
    val soft: Color,
    val faint: Color,
    val inkOnInk: Color,
    val blue: Color,
    val blueFill: Color,
    val blueWash: Color,
    val send: Color,
    val warn: Color,
    val warnWash: Color,
    val logo: Color,
    val green: Color,
    val purple: Color,
    val amber: Color,
    val added: Color,
    val removed: Color,
    val code: Color,
    val words: Code,
) {
    /** Colours inside code. */
    @Immutable
    data class Code(val key: Color, val text: Color, val number: Color, val note: Color, val name: Color)
}

val Dark = Colors(
    dark = true,
    ground = Color(0xFF100F0E), page = Color(0xFF171615), queue = Color(0xFF1C1A19), card = Color(0xFF242221),
    raised = Color(0xFF312D2B), pressed = Color(0xFF3A3633), line = Color(0xFF373330),
    ink = Color(0xFFEFEBE7), soft = Color(0xFFAAA29C), faint = Color(0xFF7D756F), inkOnInk = Color(0xFF171615),
    blue = Color(0xFF6EA8F5), blueFill = Color(0xFF3B7FE0), blueWash = Color(0xFF1F2B3D),
    send = Color(0xFFCC4B45), warn = Color(0xFFED716A), warnWash = Color(0xFF3A201E), logo = Color(0xFFFF1420),
    green = Color(0xFF4CBF73), purple = Color(0xFFA89AF0), amber = Color(0xFFE5B04A),
    added = Color(0xFF14281A), removed = Color(0xFF331A1B), code = Color(0xFF100F0E),
    words = Colors.Code(Color(0xFFE58FB0), Color(0xFF93CC8A), Color(0xFF8DB8F2), Color(0xFF857D77), Color(0xFFE8BE7C)),
)

val Light = Colors(
    dark = false,
    // White boxes have to stand out from the page, so the page itself is not white.
    ground = Color(0xFFE9E7E4), page = Color(0xFFF6F5F2), queue = Color(0xFFEFEDEA), card = Color(0xFFFFFFFF),
    raised = Color(0xFFEAE8E4), pressed = Color(0xFFDDDAD5), line = Color(0xFFDAD6D1),
    ink = Color(0xFF0F1114), soft = Color(0xFF66615C), faint = Color(0xFF908A84), inkOnInk = Color(0xFFFEFEFD),
    blue = Color(0xFF1D64C8), blueFill = Color(0xFF2F74D8), blueWash = Color(0xFFE4EDFA),
    send = Color(0xFFCC4B45), warn = Color(0xFFCE4035), warnWash = Color(0xFFFBE9E7), logo = Color(0xFFFF1420),
    green = Color(0xFF1F9A4C), purple = Color(0xFF6F5BD0), amber = Color(0xFFA9730A),
    added = Color(0xFFE3F5E7), removed = Color(0xFFFCE8E7), code = Color(0xFFFDFCFB),
    words = Colors.Code(Color(0xFFB0306A), Color(0xFF2F7D32), Color(0xFF1D5FBF), Color(0xFF8A837D), Color(0xFF93610A)),
)

private val LocalColors = staticCompositionLocalOf { Dark }
val look: Colors @Composable @ReadOnlyComposable get() = LocalColors.current

private val LocalStill = staticCompositionLocalOf { false }

/** The person asked the phone to remove animations: things fade or simply appear. */
val still: Boolean @Composable @ReadOnlyComposable get() = LocalStill.current

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun grotesk(weight: Int) =
    Font(R.font.space_grotesk, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun fira(weight: Int) =
    Font(R.font.fira_code, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Heading = FontFamily(grotesk(500), grotesk(600), grotesk(700))
val Mono = FontFamily(fira(400), fira(500), fira(600))

/** Text sizes. They grow with the phone's own text size. */
object Type {
    private fun of(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, family: FontFamily = FontFamily.Default) = TextStyle(
        fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, fontFamily = family,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    val body = of(16, 24)
    val row = of(16, 22)
    val small = of(14, 20)
    val note = of(13, 18)
    val tiny = of(12, 16)
    val tab = of(11, 14, FontWeight.Medium)
    val label = of(15, 20, FontWeight.Medium)
    val title = of(15, 19, FontWeight.SemiBold, Heading)
    val head = of(20, 26, FontWeight.SemiBold, Heading)
    val big = of(26, 32, FontWeight.SemiBold, Heading)
    val section = of(13, 18, FontWeight.Medium, Heading)
    val button = of(15, 20, FontWeight.Medium)
    // Two letters must stay two letters in code.
    val code = of(13, 20, family = Mono).copy(fontFeatureSettings = "calt 0, liga 0")
}

@Composable
fun Look(choice: String, haptics: Boolean, content: @Composable () -> Unit) {
    val dark = when (choice) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) Dark else Light
    val context = LocalContext.current
    val noMotion = remember { Phone.Global.getFloat(context.contentResolver, Phone.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val view = LocalView.current
    val touch = remember(view, haptics) { Touch(view, haptics) }
    CompositionLocalProvider(
        LocalColors provides colors,
        LocalStill provides noMotion,
        LocalTouch provides touch,
        LocalTextSelectionColors provides TextSelectionColors(colors.blue, colors.blueFill.copy(alpha = 0.35f)),
        content = content,
    )
}

/** Small ticks in the hand. One switch in Settings turns them all off. */
class Touch(private val view: View, private val on: Boolean) {
    /** A step passed: a tab, a stop on a slider. */
    fun tick() = play(HapticFeedbackConstants.CLOCK_TICK)

    /** Something caught or was sent. */
    fun catch() = play(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)

    fun hold() = play(HapticFeedbackConstants.LONG_PRESS)

    fun no() = play(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)

    private fun play(kind: Int) {
        if (on) view.performHapticFeedback(kind)
    }
}

private val LocalTouch = staticCompositionLocalOf<Touch> { error("Look is missing") }
val touch: Touch @Composable @ReadOnlyComposable get() = LocalTouch.current
