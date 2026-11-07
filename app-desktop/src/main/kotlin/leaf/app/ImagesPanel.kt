package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import leaf.pdf.PageImage
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** "1200 x 800 pixels, JPEG" */
fun imageSays(i: PageImage): String = "${i.pixelsWide} x ${i.pixelsHigh} pixels, ${i.format}"

/** The right-hand "Pictures on the page" panel: the pictures the page you are reading draws; click one to save it, swap it, take it off or read its words. */
@Composable
fun ImagesPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val revision = state.revision
    val page = tab.currentPage
    LaunchedEffect(tab, revision, page) { state.loadImages(tab, page) }
    val here = tab.imageSpots[page]
    val picked = tab.imagePicked?.let { (p, id) -> tab.imageSpots[p]?.firstOrNull { it.id == id } }
    val busy = state.busy != null
    val limited = tab.imageLimited == true
    ToolPanelFrame(LeafIcons.Image, "Pictures on the page", "Close the pictures panel", { state.closeImages() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("The pictures on a page are outlined. Click one to save it as a file, swap it for another picture, take it off, or read the words in it. Each change is one step you can undo.", Leaf.type.caption, c.textMuted)
            if (limited) LeafBanner("Copying is switched off for this file", "The person who made this file turned off copying, so its pictures cannot be saved or read. You can still swap or take off a picture.", BannerKind.Warning, Modifier.fillMaxWidth())
            tab.imageNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }
            tab.imageError?.let { LeafBanner("That did not work", it, BannerKind.Warning, Modifier.fillMaxWidth()) }

            if (picked != null) {
                Txt("Chosen picture, page ${picked.page + 1}", Leaf.type.label)
                Txt(imageSays(picked), Leaf.type.body, c.text)
                val pickers = LocalPickers.current
                LeafButton("Save this picture as a file...", {
                    val ext = if (picked.format == "JPEG") "jpg" else "png"
                    pickers?.file("Save the picture", true, "Picture from page ${picked.page + 1}.$ext")?.let { state.saveImageAs(it) }
                }, kind = ButtonKind.Primary, icon = LeafIcons.Download, enabled = !busy && !limited)
                LeafButton("Read the words in this picture", { state.readImageWords() }, kind = ButtonKind.Secondary, icon = LeafIcons.Subject, enabled = !busy && !limited)
                LeafButton("Swap for another picture...", {
                    pickers?.pictures("Choose the new picture")?.firstOrNull()?.let { state.swapImage(it) }
                }, kind = ButtonKind.Secondary, icon = LeafIcons.Image, enabled = !busy && picked.cannotEdit == null)
                LeafButton("Take it off the page", { state.takeOffImage() }, kind = ButtonKind.Danger, icon = LeafIcons.Delete, enabled = !busy && picked.cannotEdit == null)
                picked.cannotEdit?.let { Txt(it, Leaf.type.caption, c.textMuted) }
                LeafButton("Choose none", { state.pickImage(null) }, kind = ButtonKind.Quiet)
                if (picked.cannotEdit == null) Txt("A swapped picture is fitted inside the same box, not stretched, so any space left over shows the paper. Taking a picture off leaves the page as it is, with that space empty.", Leaf.type.caption, c.textMuted)
                if (tab.imageReading) Txt("Reading the words...", Leaf.type.body, c.textMuted)
                tab.imageWords?.takeIf { it.isNotBlank() }?.let { w ->
                    Txt("Words Leaf read", Leaf.type.label)
                    LeafSurfaceCard(Modifier.fillMaxWidth()) { Txt(w, Leaf.type.body) }
                    LeafButton("Copy these words", { state.copyImageWords() }, kind = ButtonKind.Quiet, icon = LeafIcons.ContentCopy)
                    Txt("Leaf reads the picture like a scan, so check the words before you rely on them.", Leaf.type.caption, c.textMuted)
                }
            }

            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt(if (here == null) "Pictures on page ${page + 1}" else "Pictures on page ${page + 1} (${here.size})", Leaf.type.label)
            when {
                here == null -> Txt("Looking for pictures...", Leaf.type.body, c.textMuted)
                here.isEmpty() -> Txt("There are no pictures on this page. Scroll to another page to see its pictures.", Leaf.type.body, c.textMuted)
                else -> here.forEachIndexed { n, i -> ImageRow(state, n + 1, i, tab.imagePicked == (i.page to i.id)) }
            }
            Txt("Words that are part of a picture, such as a scanned page, count as the picture.", Leaf.type.caption, c.textMuted)
        }
    }
}

@Composable
private fun ImageRow(state: AppState, number: Int, i: PageImage, chosen: Boolean) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (chosen) c.accentSoft else c.surface).border(1.dp, if (chosen) c.accent else c.border, shape)
            .clickable { state.pickImage(i.page, i.id) }.padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp),
    ) {
        Txt("Picture $number", Leaf.type.caption, c.textMuted)
        Txt(imageSays(i), Leaf.type.body)
    }
}

/** Over each page while the Pictures panel is shown: every picture outlined, the chosen one filled, a click chooses one. */
@Composable
fun ImagesLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!state.imagesEditing) return
    val c = Leaf.colors
    val revision = state.revision
    LaunchedEffect(tab, revision, index) { state.loadImages(tab, index) }
    val mine = tab.imageSpots[index].orEmpty()
    val chosen = tab.imagePicked
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().pointerHoverIcon(LeafCursors.cross, overrideDescendants = true).pointerInput(index) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val fx = down.position.x / size.width; val fy = down.position.y / size.height
                // the smallest picture under the click wins, so a small one on top of a big one can still be chosen
                val hit = (state.active?.imageSpots?.get(index) ?: emptyList()).filter { fx in it.rect.left..it.rect.right && fy in it.rect.top..it.rect.bottom }
                    .minByOrNull { (it.rect.right - it.rect.left) * (it.rect.bottom - it.rect.top) }
                state.pickImage(if (hit != null) index else null, hit?.id)
                down.consume()
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in mine) {
                val isChosen = chosen == (s.page to s.id)
                val tl = Offset(s.rect.left * size.width, s.rect.top * size.height); val sz = Size((s.rect.right - s.rect.left) * size.width, (s.rect.bottom - s.rect.top) * size.height)
                if (isChosen) drawRect(c.accent.copy(alpha = 0.22f), tl, sz)
                drawRect(c.accent, tl, sz, style = Stroke(if (isChosen) 3f else 1.5f))
            }
        }
    }
}
