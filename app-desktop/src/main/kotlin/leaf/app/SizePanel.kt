package leaf.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import leaf.pdf.PageMargins
import leaf.pdf.PaperSize
import leaf.pdf.ResizeFit
import leaf.pdf.ResizeSpec
import leaf.pdf.mmToPoints
import leaf.pdf.pointsToMm
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** What is typed and chosen in the "Crop and resize pages" panel; one per tab. Nothing here touches the file until a button is pressed. */
class SizeForm {
    /** 0 crop, 1 paper size. */
    var part by mutableStateOf(0)
    /** 0 all pages, 1 odd pages, 2 even pages, 3 the pages typed in [rangeText]. */
    var rangeMode by mutableStateOf(0)
    var rangeText by mutableStateOf("")
    /** 0 type the edges, 1 trim the empty edges. */
    var cropMode by mutableStateOf(0)

    /** Space to cut, in millimetres as typed. */
    var top by mutableStateOf("")
    var bottom by mutableStateOf("")
    var left by mutableStateOf("")
    var right by mutableStateOf("")
    var pad by mutableStateOf("5")

    /** Index into [PaperSize.entries], or [PaperSize.entries].size for the size typed below. */
    var paper by mutableStateOf(PaperSize.A4.ordinal)
    var customW by mutableStateOf("210")
    var customH by mutableStateOf("297")
    var fit by mutableStateOf(0)
    var matchDirection by mutableStateOf(true)

    /** A length in millimetres as typed (a comma works as a decimal point); blank counts as 0; null when it is not a sensible length. */
    private fun mm(text: String): Float? = if (text.isBlank()) 0f else text.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f && it <= 5000f }

    fun margins(): PageMargins? {
        val l = mm(left) ?: return null
        val t = mm(top) ?: return null
        val r = mm(right) ?: return null
        val b = mm(bottom) ?: return null
        return PageMargins(mmToPoints(l), mmToPoints(t), mmToPoints(r), mmToPoints(b))
    }

    /** The white to keep round the contents, in millimetres, or null when it is not a sensible length. */
    fun padding(): Float? = mm(pad)
    fun setAllEdges(value: String) { top = value; bottom = value; left = value; right = value }

    val customPaper: Boolean get() = paper >= PaperSize.entries.size
    fun resizeSpec(): ResizeSpec? {
        val chosenFit = ResizeFit.entries[fit]
        if (!customPaper) return PaperSize.entries[paper].let { ResizeSpec(it.widthPt, it.heightPt, chosenFit, matchDirection) }
        val w = customW.trim().replace(',', '.').toFloatOrNull() ?: return null
        val h = customH.trim().replace(',', '.').toFloatOrNull() ?: return null
        if (w < 10f || h < 10f || w > 5000f || h > 5000f) return null
        return ResizeSpec(mmToPoints(w), mmToPoints(h), chosenFit, matchDirection)
    }
}

private fun pagesText(n: Int) = if (n == 1) "1 page" else "$n pages"
private fun mmText(pt: Float) = "${Math.round(pointsToMm(pt))}"
private fun lengthOnly(s: String) = s.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6)

/** The right-hand "Crop and resize pages" panel. */
@Composable
fun SizePanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val form = tab.sizeForm
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadSize(tab) }
    val busy = state.busy != null
    val chosen = state.sizePages(tab)
    val pagesOk = chosen is leaf.pdf.RangeResult.Pages
    val pages = (chosen as? leaf.pdf.RangeResult.Pages)?.pages.orEmpty()
    ToolPanelFrame(LeafIcons.Crop, "Crop and resize pages", "Close the crop and resize pages panel", { state.closeSize() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Cut away the edges of pages, or change the paper size. Nothing changes until you press a button, and you can undo it.", Leaf.type.caption, c.textMuted)
            tab.sizeNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }

            Txt("Which pages", Leaf.type.label)
            LeafSegmented(listOf("All", "Odd", "Even", "Chosen"), form.rangeMode, { form.rangeMode = it })
            if (form.rangeMode == 3) LeafTextInput(form.rangeText, { form.rangeText = it }, Modifier.fillMaxWidth(), placeholder = "For example 2-5, 8", enabled = !busy)
            when (val r = chosen) {
                is leaf.pdf.RangeResult.Problem -> Txt(r.message, Leaf.type.caption, c.danger)
                is leaf.pdf.RangeResult.Pages -> Txt("${pagesText(r.pages.size)} of ${tab.doc.view.pageCount}. " + if (form.rangeMode == 1) "Page 1, 3, 5 and so on." else if (form.rangeMode == 2) "Page 2, 4, 6 and so on." else "", Leaf.type.caption, c.textMuted)
            }

            LeafSegmented(listOf("Crop", "Paper size"), form.part, { form.part = it })
            if (form.part == 0) CropPart(state, tab, form, busy, pages, pagesOk) else ResizePart(state, tab, form, busy, pages, pagesOk)
        }
    }
}

@Composable
private fun CropPart(state: AppState, tab: DocTab, f: SizeForm, busy: Boolean, pages: List<Int>, pagesOk: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        LeafSegmented(listOf("Choose the edges", "Trim empty edges"), f.cropMode, { f.cropMode = it })
        if (f.cropMode == 0) {
            Txt("Type how much to cut from each side, in millimetres. The red areas on the pages show what will be cut.", Leaf.type.caption, c.textMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                listOf("5", "10", "20").forEach { v -> LeafButton("$v mm all round", { f.setAllEdges(v) }, kind = ButtonKind.Quiet, enabled = !busy) }
                LeafButton("Clear", { f.setAllEdges("") }, kind = ButtonKind.Quiet, enabled = !busy)
            }
            @Composable fun side(label: String, value: String, set: (String) -> Unit) = Column(Modifier.width(120.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
                Txt(label, Leaf.type.caption, c.textMuted)
                LeafTextInput(value, { set(lengthOnly(it)) }, Modifier.fillMaxWidth(), placeholder = "0", enabled = !busy)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                side("Top", f.top) { f.top = it }
                side("Bottom", f.bottom) { f.bottom = it }
                side("Left", f.left) { f.left = it }
                side("Right", f.right) { f.right = it }
            }
            val m = f.margins()
            val first = pages.firstOrNull()
            var tooSmall: String? = null
            if (m != null && !m.isEmpty) {
                for (p in pages) {
                    val s = tab.doc.view.pageSize(p)
                    if (s.widthPt - m.left - m.right < 20f || s.heightPt - m.top - m.bottom < 20f) { tooSmall = "Page ${p + 1} would be left almost empty. Cut less from the sides."; break }
                }
            }
            val why = when {
                m == null -> "Use numbers such as 10 or 7.5."
                m.isEmpty -> "Type how much to cut from at least one side."
                !pagesOk -> "Fix the page choice above first."
                pages.isEmpty() -> "There are no pages to crop."
                tooSmall != null -> tooSmall
                busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                else -> null
            }
            if (m != null && !m.isEmpty && first != null && tooSmall == null) {
                val s = tab.doc.view.pageSize(first)
                Txt("Page ${first + 1} goes from ${mmText(s.widthPt)} x ${mmText(s.heightPt)} mm to ${mmText(s.widthPt - m.left - m.right)} x ${mmText(s.heightPt - m.top - m.bottom)} mm.", Leaf.type.caption, c.text)
            }
            LeafButton("Crop the pages", { state.cropByMargins() }, kind = ButtonKind.Primary, icon = LeafIcons.Crop, enabled = why == null)
            why?.let { Txt(it, Leaf.type.caption, if (it.startsWith("Page ")) c.danger else c.textMuted) }
        } else {
            Txt("Leaf looks at each page and cuts the empty space round what is printed on it, keeping a little white. Pages with nothing on them are left alone.", Leaf.type.caption, c.textMuted)
            Txt("White to keep, in millimetres", Leaf.type.label)
            LeafTextInput(f.pad, { f.pad = lengthOnly(it) }, Modifier.width(120.dp), enabled = !busy)
            val why = when {
                f.padding() == null -> "Use a number such as 5."
                !pagesOk -> "Fix the page choice above first."
                pages.isEmpty() -> "There are no pages to trim."
                busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
                else -> null
            }
            LeafButton("Trim empty edges", { state.cropToContent() }, kind = ButtonKind.Primary, icon = LeafIcons.Crop, enabled = why == null)
            why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
        }

        Spacer(Modifier.height(LeafSpace.s2.dp))
        Txt("Cropped pages", Leaf.type.label)
        val found = tab.sizeFound
        val inChosen = found?.count { it in pages } ?: 0
        when {
            found == null -> Txt("Looking through the file...", Leaf.type.caption, c.textMuted)
            found.isEmpty() -> Txt("No page has hidden edges.", Leaf.type.caption, c.textMuted)
            else -> {
                Txt("${pagesText(found.size)} ${if (found.size == 1) "has" else "have"} hidden edges. The edges are only hidden, not deleted: anyone with the right program can still see them. To remove private details for good, use Redact.", Leaf.type.caption, c.textMuted)
                LeafButton(if (inChosen == 0) "Bring the edges back" else "Bring the edges back (${pagesText(inChosen)})", { state.resetEdges() }, kind = ButtonKind.Secondary, icon = LeafIcons.Undo, enabled = !busy && pagesOk && inChosen > 0)
                if (inChosen == 0) Txt("None of the chosen pages is cropped. Choose other pages above.", Leaf.type.caption, c.textMuted)
            }
        }
    }
}

@Composable
private fun ResizePart(state: AppState, tab: DocTab, f: SizeForm, busy: Boolean, pages: List<Int>, pagesOk: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Give the chosen pages a new paper size. Notes, form fields and links move with the page.", Leaf.type.caption, c.textMuted)
        Txt("New paper", Leaf.type.label)
        PaperSize.entries.forEachIndexed { i, p -> LeafCheckbox(f.paper == i, { if (it) f.paper = i }, "${p.label} (${p.mmLabel})", enabled = !busy) }
        LeafCheckbox(f.customPaper, { if (it) f.paper = PaperSize.entries.size }, "Another size", enabled = !busy)
        if (f.customPaper) {
            Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp), verticalAlignment = Alignment.CenterVertically) {
                LeafTextInput(f.customW, { f.customW = lengthOnly(it) }, Modifier.width(100.dp), placeholder = "Width", enabled = !busy)
                Txt("x", Leaf.type.body, c.textMuted)
                LeafTextInput(f.customH, { f.customH = lengthOnly(it) }, Modifier.width(100.dp), placeholder = "Height", enabled = !busy)
                Txt("mm", Leaf.type.body, c.textMuted)
            }
        }
        Txt("What happens to the contents", Leaf.type.label)
        ResizeFit.entries.forEachIndexed { i, e ->
            LeafCheckbox(f.fit == i, { if (it) f.fit = i }, e.label, enabled = !busy)
            Txt(e.help, Leaf.type.caption, c.textMuted)
        }
        LeafCheckbox(f.matchDirection, { f.matchDirection = it }, "Keep wide pages wide and tall pages tall", enabled = !busy)
        Txt("On: a page that is wider than it is tall gets the new size turned sideways, so it stays wide. Off: every page gets exactly the size above.", Leaf.type.caption, c.textMuted)

        val spec = f.resizeSpec()
        val first = pages.firstOrNull()
        val why = when {
            spec == null -> "Type a width and a height between 10 and 5000 mm."
            !pagesOk -> "Fix the page choice above first."
            pages.isEmpty() -> "There are no pages to change."
            busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."
            else -> null
        }
        if (spec != null && first != null) {
            val s = tab.doc.view.pageSize(first)
            val to = spec.sizeFor(s.widthPt, s.heightPt)
            Txt("Page ${first + 1} goes from ${leaf.pdf.pageSizeLabel(s.widthPt, s.heightPt)} to ${leaf.pdf.pageSizeLabel(to.first, to.second)}.", Leaf.type.caption, c.text)
        }
        LeafButton("Change the paper size", { state.resizeChosen() }, kind = ButtonKind.Primary, icon = LeafIcons.Crop, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
        Txt("Text typed into form fields keeps its size when the page shrinks or grows. Links to a place on a resized page still open that page, but may land a little off.", Leaf.type.caption, c.textMuted)
    }
}

/** Over each chosen page while the Crop tab shows typed edges: the parts that will be cut. Draws only; it never takes a click. */
@Composable
fun CropPreviewLayer(state: AppState, index: Int) {
    val tab = state.active ?: return
    if (!tab.sizeOpen) return
    val f = tab.sizeForm
    if (f.part != 0 || f.cropMode != 0) return
    val m = f.margins()?.takeIf { !it.isEmpty } ?: return
    val pages = (state.sizePages(tab) as? leaf.pdf.RangeResult.Pages)?.pages ?: return
    if (index !in pages) return
    val s = tab.doc.view.pageSize(index)
    if (s.widthPt <= 0f || s.heightPt <= 0f) return
    val c = Leaf.colors
    val fill = c.danger.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxSize()) {
        val l = (m.left / s.widthPt).coerceIn(0f, 1f) * size.width
        val r = (m.right / s.widthPt).coerceIn(0f, 1f) * size.width
        val t = (m.top / s.heightPt).coerceIn(0f, 1f) * size.height
        val b = (m.bottom / s.heightPt).coerceIn(0f, 1f) * size.height
        drawRect(fill, Offset(0f, 0f), Size(size.width, t))
        drawRect(fill, Offset(0f, size.height - b), Size(size.width, b))
        drawRect(fill, Offset(0f, t), Size(l, (size.height - t - b).coerceAtLeast(0f)))
        drawRect(fill, Offset(size.width - r, t), Size(r, (size.height - t - b).coerceAtLeast(0f)))
        drawRect(c.danger, Offset(l, t), Size((size.width - l - r).coerceAtLeast(0f), (size.height - t - b).coerceAtLeast(0f)), style = Stroke(2f))
    }
}
