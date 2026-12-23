package leaf.phone

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import leaf.pdf.PageLayout

/** How pages are shown (F002): the same four ways as on Windows, kept for every file. */
@Composable
fun LayoutDialog(app: PhoneApp, onClose: () -> Unit) {
    LeafDialog("How pages are shown", onClose, content = {
        ChoiceList(listOf(
            Triple(PageLayout.Continuous, "One under another", "Scroll down to read."),
            Triple(PageLayout.Single, "One at a time", "Swipe sideways for the next page."),
            Triple(PageLayout.FacingContinuous, "Two side by side", "Scroll down. Best with the phone on its side."),
            Triple(PageLayout.Facing, "Like an open book", "Two at a time. Swipe sideways to turn."),
        ), app.pageLayout) { app.choosePages(it) }
        if (app.pageLayout.columns == 2) TickRow("First page on its own", "So the pages pair up as in a printed book: 2 and 3, 4 and 5.", app.coverAlone, { app.choosePages(app.pageLayout, it) })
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
