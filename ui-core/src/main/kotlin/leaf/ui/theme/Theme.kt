package leaf.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.platform.Typeface as PlatformTypeface
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeChoice { System, Light, Dark }

val LocalLeafColors = staticCompositionLocalOf<LeafColors> { LightColors }
val LocalReduceMotion = staticCompositionLocalOf { false }

private fun load(res: String): ByteArray =
    Thread.currentThread().contextClassLoader.getResourceAsStream(res)!!.use { it.readBytes() }

/** The Atkinson fonts are variable; one Skia typeface is cloned per weight so 400/500/600/700 really differ. */
private class VariableFace(res: String, private val name: String) {
    private val base = FontMgr.default.makeFromData(Data.makeFromBytes(load(res)))!!
    private val cache = HashMap<Int, FontFamily>()
    fun at(weight: Int): FontFamily = cache.getOrPut(weight) {
        FontFamily(PlatformTypeface(base.makeClone(arrayOf(FontVariation("wght", weight.toFloat()))), "leaf-$name-$weight"))
    }
}

private val sansFace by lazy { VariableFace("fonts/AtkinsonHyperlegibleNext.ttf", "sans") }
private val monoFace by lazy { VariableFace("fonts/AtkinsonHyperlegibleMono.ttf", "mono") }
val DocumentFont: FontFamily = FontFamily.Serif // Georgia is a system font; used only for document previews

private fun style(t: TypeSpec, f: VariableFace) = TextStyle(
    fontFamily = f.at(t.weight), fontSize = t.size.sp, lineHeight = t.line.sp, fontWeight = FontWeight(t.weight),
)

class LeafTypography(
    val display: TextStyle, val title: TextStyle, val heading: TextStyle, val body: TextStyle,
    val label: TextStyle, val caption: TextStyle, val mono: TextStyle,
)

val LocalLeafType = staticCompositionLocalOf<LeafTypography> { error("LeafTheme missing") }

object Leaf {
    val colors: LeafColors @Composable get() = LocalLeafColors.current
    val type: LeafTypography @Composable get() = LocalLeafType.current
}

@Composable
fun LeafTheme(choice: ThemeChoice = ThemeChoice.System, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.System -> isSystemInDarkTheme()
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
    }
    val c = if (dark) DarkColors else LightColors
    val sans = sansFace
    val t = LeafTypography(
        style(LeafType.display, sans), style(LeafType.title, sans), style(LeafType.heading, sans),
        style(LeafType.body, sans), style(LeafType.label, sans), style(LeafType.caption, sans),
        style(LeafType.mono, monoFace),
    )
    CompositionLocalProvider(
        LocalLeafColors provides c, LocalLeafType provides t, LocalReduceMotion provides reduceMotion,
        LocalTextSelectionColors provides TextSelectionColors(c.accent, c.selection),
    ) { content() }
}
