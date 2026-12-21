package leaf.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import leaf.phone.R

/*
 * The phone's half of Leaf's theme. Colours, spacing and radii come from Tokens.kt, the same generated file Windows uses (copied in at
 * build time); text sizes come from its phone scale (LeafPhoneType, tokens.phone.json), and fonts load from Android resources.
 */

enum class ThemeChoice { System, Light, Dark }

val LocalLeafColors = staticCompositionLocalOf<LeafColors> { LightColors }
val LocalReduceMotion = staticCompositionLocalOf { false }

class LeafTypography(
    val display: TextStyle, val title: TextStyle, val heading: TextStyle, val body: TextStyle,
    val label: TextStyle, val caption: TextStyle, val mono: TextStyle,
)

val LocalLeafType = staticCompositionLocalOf<LeafTypography> { error("LeafTheme missing") }

object Leaf {
    val colors: LeafColors @Composable get() = LocalLeafColors.current
    val type: LeafTypography @Composable get() = LocalLeafType.current
}

/** Atkinson Hyperlegible is a variable font: one family per weight so 400/500/600/700 really differ. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun family(res: Int, weight: Int) = FontFamily(Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight))))

private fun style(t: TypeSpec, res: Int) = TextStyle(fontFamily = family(res, t.weight), fontSize = t.size.sp, lineHeight = t.line.sp, fontWeight = FontWeight(t.weight))

private val phoneType by lazy {
    val sans = R.font.atkinson_next
    // the phone scale (tokens.phone.json): the same Atkinson faces and weights as Windows, sized for reading at hand's length
    LeafTypography(
        style(LeafPhoneType.display, sans), style(LeafPhoneType.title, sans), style(LeafPhoneType.heading, sans), style(LeafPhoneType.body, sans),
        style(LeafPhoneType.label, sans), style(LeafPhoneType.caption, sans), style(LeafPhoneType.mono, R.font.atkinson_mono),
    )
}

@Composable
fun isLeafDark(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.System -> isSystemInDarkTheme()
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
}

@Composable
fun LeafTheme(choice: ThemeChoice, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val c = if (isLeafDark(choice)) DarkColors else LightColors
    CompositionLocalProvider(
        LocalLeafColors provides c, LocalLeafType provides phoneType, LocalReduceMotion provides reduceMotion,
        LocalTextSelectionColors provides TextSelectionColors(c.accent, c.selection),
        // a soft ripple from the finger, in the text colour, instead of foundation's grey press box
        androidx.compose.foundation.LocalIndication provides LeafRipple(c.text),
    ) { content() }
}

/** Android's press ripple in Leaf's text colour (light and dark), used by every clickable row, tab and tile. */
private data class LeafRipple(val color: androidx.compose.ui.graphics.Color) : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        androidx.compose.material.ripple.createRippleModifierNode(interactionSource, bounded = true, radius = androidx.compose.ui.unit.Dp.Unspecified, color = { color }, rippleAlpha = { RIPPLE })
}
private val RIPPLE = androidx.compose.material.ripple.RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.12f, hoveredAlpha = 0.08f, pressedAlpha = 0.12f)
