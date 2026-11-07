package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import leaf.pdf.MeasureUnit
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

private val MODES = listOf("Snapshot", "Magnify", "Distance", "Area")

/** The right-hand "Snapshot and measure" panel: drag on a page to copy a picture, zoom in, or measure. Nothing in the file changes. */
@Composable
fun MeasurePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val pickers = LocalPickers.current
    ToolPanelFrame(LeafIcons.Subject, "Snapshot and measure", "Close snapshot and measure", { state.closeMeasure() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Choose what to do, then drag on a page. Nothing in the file changes.", Leaf.type.caption, c.textMuted)
            for (rowModes in MODES.withIndex().chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                for ((i, m) in rowModes) LeafButton(m, { state.chooseMeasureMode(i) }, kind = if (tab.measureMode == i) ButtonKind.Primary else ButtonKind.Secondary)
            }
            Txt(when (tab.measureMode) {
                0 -> "Snapshot: drag a box and Leaf makes a picture of that part of the page, to copy or save."
                1 -> "Magnify: drag a box and Leaf shows that part much bigger here."
                2 -> "Distance: drag from one place to another to see how far apart they are on paper."
                else -> "Area: drag a box to see its width, height and area on paper."
            }, Leaf.type.body)
            if (tab.measureMode >= 2) {
                Txt("Units", Leaf.type.label)
                Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    for (u in MeasureUnit.entries) LeafButton(u.short, { state.chooseMeasureUnit(u) }, kind = if (tab.measureUnit == u) ButtonKind.Primary else ButtonKind.Secondary)
                }
                Txt("Sizes are the page's real size when printed at 100%. If the drawing on the page is to a scale, such as 1:50, multiply by that scale yourself.", Leaf.type.caption, c.textMuted)
            }
            if (tab.measureMode == 0 && tab.measureLimited == true) LeafBanner("Copying is switched off for this file", state.limitedSentence, BannerKind.Warning, Modifier.fillMaxWidth())
            tab.measureError?.let { if (!(tab.measureMode == 0 && tab.measureLimited == true)) LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }
            tab.measureNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            if (tab.measureBusy) Txt("Drawing...", Leaf.type.body, c.textMuted)
            tab.measureText?.let { LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt(it, Leaf.type.label) } }
            val img = tab.measureImage
            if (img != null) {
                val bmp = remember(img) { img.toComposeImageBitmap() }
                Image(bmp, "The part of the page you chose", Modifier.fillMaxWidth().border(1.dp, c.border), contentScale = ContentScale.FillWidth)
                if (tab.measureMode == 0) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    LeafButton("Copy the picture", { state.copySnapshot() }, kind = ButtonKind.Primary, icon = LeafIcons.Check)
                    LeafButton("Save as a file...", { pickers?.file("Save the snapshot", save = true, suggested = (tab.file?.nameWithoutExtension ?: "Snapshot") + " snapshot.png")?.let { state.saveSnapshot(it) } }, kind = ButtonKind.Secondary, icon = LeafIcons.Download, enabled = pickers != null)
                }
            } else if (tab.measureText == null && !tab.measureBusy && tab.measureError == null) Txt("Drag on a page to begin.", Leaf.type.body, c.accent)
        }
    }
}

/** Over each page while the panel is shown: drag a box or a line. The last drag stays drawn. */
@Composable
fun MeasureLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!state.measureEditing) return
    val c = Leaf.colors
    var live by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val kept = tab.measureDrag?.takeIf { tab.measurePage == index }
    Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position; var end = start
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) break
                    end = p.position; live = start to end; p.consume()
                }
                live = null
                if (kotlin.math.hypot(end.x - start.x, end.y - start.y) >= 6f) {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    state.measureDrag(index, start.x / w, start.y / h, end.x / w, end.y / h)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val line = tab.measureMode == 2
            fun draw(a: Offset, z: Offset, alpha: Float) {
                if (line) { drawLine(c.accent, a, z, strokeWidth = 3f); drawCircle(c.accent, 5f, a); drawCircle(c.accent, 5f, z) }
                else {
                    val tl = Offset(minOf(a.x, z.x), minOf(a.y, z.y)); val sz = Size(kotlin.math.abs(z.x - a.x), kotlin.math.abs(z.y - a.y))
                    drawRect(c.accent.copy(alpha = alpha), tl, sz); drawRect(c.accent, tl, sz, style = Stroke(2f))
                }
            }
            kept?.let { draw(Offset(it[0] * size.width, it[1] * size.height), Offset(it[2] * size.width, it[3] * size.height), 0.12f) }
            live?.let { (a, z) -> draw(a, z, 0.22f) }
        }
    }
}
