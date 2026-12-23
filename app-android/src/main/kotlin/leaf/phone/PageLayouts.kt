package leaf.phone

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import leaf.pdf.PageLayout
import leaf.ui.theme.DarkColors
import leaf.ui.theme.LeafSpace

/**
 * Turns a page's colours round for reading in the dark (F006): paper becomes the dark look's surface, black words its text colour, and
 * colours keep their hue (red stays red). Built from the design's own dark colours.
 */
internal val DarkPage: ColorFilter = run {
    val paper = DarkColors.surface; val ink = DarkColors.text
    // the opposite of every colour, then half way round the colour wheel, so only light and dark change places
    val turn = listOf(floatArrayOf(0.574f, -1.430f, -0.144f), floatArrayOf(-0.426f, -0.430f, -0.144f), floatArrayOf(-0.426f, -1.430f, 0.856f))
    val from = floatArrayOf(paper.red, paper.green, paper.blue); val to = floatArrayOf(ink.red, ink.green, ink.blue)
    val m = FloatArray(20)
    for (i in 0..2) { val k = to[i] - from[i]; for (j in 0..2) m[i * 5 + j] = turn[i][j] * k; m[i * 5 + 4] = to[i] * 255f }
    m[18] = 1f
    ColorFilter.colorMatrix(ColorMatrix(m))
}

/** How pages are shown (F002, F006): the same four ways as on Windows, dark pages and the size on paper. The first two are kept for every file. */
@Composable
fun LayoutDialog(app: PhoneApp, r: ReaderState, onClose: () -> Unit) {
    val dpi = LocalContext.current.resources.displayMetrics.xdpi
    LeafDialog("How pages are shown", onClose, content = {
        ChoiceList(listOf(
            Triple(PageLayout.Continuous, "One under another", "Scroll down to read."),
            Triple(PageLayout.Single, "One at a time", "Swipe sideways for the next page."),
            Triple(PageLayout.FacingContinuous, "Two side by side", "Scroll down. Best with the phone on its side."),
            Triple(PageLayout.Facing, "Like an open book", "Two at a time. Swipe sideways to turn."),
        ), app.pageLayout) { app.choosePages(it) }
        if (app.pageLayout.columns == 2) TickRow("First page on its own", "So the pages pair up as in a printed book: 2 and 3, 4 and 5.", app.coverAlone, { app.choosePages(app.pageLayout, it) })
        TickRow("Dark pages", "Light words on dark paper while you read. The file is not changed, and editing shows its true colours.", app.darkPages, app::chooseDarkPages)
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            LeafButton("Fit the screen", { r.zoomTo(1f); onClose() }, Modifier.weight(1f))
            LeafButton("Size on paper", { r.zoomTo(r.paperZoom(dpi)); onClose() }, Modifier.weight(1f))
        }
    }) { LeafButton("Done", onClose, primary = true) }
}

/** Hides Android's own bars while [on]; a swipe from the edge shows them for a moment, and they come back when it ends. */
@Composable
fun FullScreen(on: Boolean) {
    val activity = LocalContext.current as? ComponentActivity ?: return
    DisposableEffect(on) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (on) { bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { if (on) bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
