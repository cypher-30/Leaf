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
 * The phone's half of Leaf's theme. The colours, sizes and type scale come from Tokens.kt, the same generated file Windows uses
 * (copied in at build time); only font loading differs (Android resources instead of Skia).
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
    LeafTypography(
        style(LeafType.display, sans), style(LeafType.title, sans), style(LeafType.heading, sans), style(LeafType.body, sans),
        style(LeafType.label, sans), style(LeafType.caption, sans), style(LeafType.mono, R.font.atkinson_mono),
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
    ) { content() }
}
