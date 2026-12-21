package leaf.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import leaf.ui.theme.Leaf
import leaf.ui.theme.SplashMark
import leaf.ui.theme.splashDurationMs
import leaf.ui.theme.splashFrame

/**
 * The Windows splash on the phone (shared drawing in SplashArt.kt): the page grows, its corner folds into the leaf, the word rises,
 * then it fades into the app. Android's own launch screen is plain background (themes.xml, v31) so the two run as one.
 * It takes no touches and is hidden from screen readers, so the app underneath is usable at once.
 */
@Composable
fun PhoneSplash(reduce: Boolean, onDone: () -> Unit) {
    var t by remember { mutableFloatStateOf(0f) }
    val total = splashDurationMs(reduce).toFloat()
    LaunchedEffect(reduce) {
        val start = withFrameNanos { it }
        while (t < total) t = (withFrameNanos { it } - start) / 1_000_000f
        onDone()
    }
    if (t >= total) return
    val c = Leaf.colors
    val f = splashFrame(t, reduce)
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }
            .graphicsLayer { alpha = f.outAlpha; scaleX = f.outScale; scaleY = f.outScale }.background(c.bg),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SplashMark(f, c.accent, c.leaf, Modifier.size(128.dp))
            Spacer(Modifier.height(8.dp))
            Txt(
                "leaf", Leaf.type.heading.copy(fontSize = 48.sp, lineHeight = 48.sp, letterSpacing = (-1.44).sp),
                modifier = Modifier.graphicsLayer { alpha = f.wordAlpha; translationY = f.wordRise.dp.toPx() },
            )
        }
    }
}
