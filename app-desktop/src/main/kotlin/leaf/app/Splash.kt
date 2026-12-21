package leaf.app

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import leaf.ui.components.Txt
import leaf.ui.theme.Leaf
import leaf.ui.theme.SplashMark
import leaf.ui.theme.splashDurationMs
import leaf.ui.theme.splashFrame

/** The logo and the word "leaf" at one moment of the splash; fills its parent with the background colour. */
@Composable
fun SplashScene(t: Float, reduce: Boolean, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val f = splashFrame(t, reduce)
    Box(
        modifier.fillMaxSize().graphicsLayer { alpha = f.outAlpha; scaleX = f.outScale; scaleY = f.outScale }.background(c.bg),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SplashMark(f, c.accent, c.leaf, Modifier.size(144.dp))
            Spacer(Modifier.height(8.dp))
            Txt(
                "leaf", Leaf.type.heading.copy(fontSize = 56.sp, lineHeight = 56.sp, letterSpacing = (-1.68).sp),
                modifier = Modifier.graphicsLayer { alpha = f.wordAlpha; translationY = f.wordRise.dp.toPx() },
            )
        }
    }
}

/** Plays the splash once over whatever is underneath, then calls [onDone]. It takes no clicks or keys, so the app stays usable. */
@Composable
fun Splash(reduce: Boolean, onDone: () -> Unit) {
    var t by remember { mutableStateOf(0f) }
    val total = splashDurationMs(reduce).toFloat()
    LaunchedEffect(reduce) {
        val start = withFrameNanos { it }
        while (true) {
            t = (withFrameNanos { it } - start) / 1_000_000f
            if (t >= total) break
        }
        onDone()
    }
    if (t < total) SplashScene(t, reduce)
}
