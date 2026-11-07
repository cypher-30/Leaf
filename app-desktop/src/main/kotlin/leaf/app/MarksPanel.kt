package leaf.app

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
import androidx.compose.ui.unit.dp
import leaf.pdf.HeaderFooterSpec
import leaf.pdf.MarkPlace
import leaf.pdf.NoteColours
import leaf.pdf.NumberSpec
import leaf.pdf.NumberStyle
import leaf.pdf.PageMarkKind
import leaf.pdf.WatermarkSpec
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** What is typed and chosen in the "Watermark, header and footer" panel; one per tab. Nothing here touches the file until a button is pressed. */
class MarksForm {
    /** 0 watermark, 1 header and footer, 2 page numbers, 3 Bates numbers, 4 colours. */
    var part by mutableStateOf(0)
    /** 0 all pages, 1 odd pages, 2 even pages, 3 the pages typed in [rangeText]. */
    var rangeMode by mutableStateOf(0)
    var rangeText by mutableStateOf("")

    var wmText by mutableStateOf("")
    var wmSize by mutableStateOf(1)
    var wmStrength by mutableStateOf(1)
    var wmColour by mutableStateOf(0)
    var wmDiagonal by mutableStateOf(true)
    var wmBehind by mutableStateOf(false)

    val hf = androidx.compose.runtime.mutableStateListOf("", "", "", "", "", "")
    var hfSize by mutableStateOf(1)
    /** Colour of header, footer and number words: 0 dark, 1 grey, 2 white. */
    var textColour by mutableStateOf(0)

    var numTop by mutableStateOf(false)
    var numAcross by mutableStateOf(1)
    var numStyle by mutableStateOf(2)
    var numStart by mutableStateOf("1")
    var numSize by mutableStateOf(1)

    var colourChoice by mutableStateOf(0)
    var batesPrefix by mutableStateOf("")
    var batesSuffix by mutableStateOf("")
    var batesDigits by mutableStateOf("6")
    var batesStart by mutableStateOf("1")

    val watermark: WatermarkSpec get() = WatermarkSpec(wmText, WM_SIZES[wmSize], WM_STRENGTHS[wmStrength], WM_COLOURS[wmColour], wmDiagonal, wmBehind)
    val headerFooter: HeaderFooterSpec get() = HeaderFooterSpec(hf[0], hf[1], hf[2], hf[3], hf[4], hf[5], TEXT_SIZES[hfSize], TEXT_COLOURS[textColour])
    /** The number settings, or null while the "start at" box does not hold a whole number. */
    val numbers: NumberSpec? get() = numStart.trim().toIntOrNull()?.let { NumberSpec(MarkPlace.entries[(if (numTop) 0 else 3) + numAcross], NumberStyle.entries[numStyle], it, TEXT_SIZES[numSize], TEXT_COLOURS[textColour]) }

    /** The Bates settings, or null while the digit count or start are not whole numbers. */
    val bates: leaf.pdf.BatesSpec? get() {
        val d = batesDigits.trim().toIntOrNull() ?: return null; val st = batesStart.trim().toLongOrNull()?.takeIf { it in 0..999_999_999 }?.toInt() ?: return null
        return leaf.pdf.BatesSpec(batesPrefix.trim(), d, st, batesSuffix.trim(), MarkPlace.entries[(if (numTop) 0 else 3) + numAcross], TEXT_SIZES[numSize], TEXT_COLOURS[textColour])
    }

    companion object {
        val WM_SIZES = listOf(0.5f, 0.75f, 1f); val WM_STRENGTHS = listOf(0.15f, 0.3f, 0.5f)
        val WM_COLOURS = listOf(0x7A7A7A, NoteColours.pens[4], NoteColours.pens[3]); val TEXT_SIZES = listOf(8f, 10f, 14f); val TEXT_COLOURS = listOf(0x2B2A26, 0x5F5B52, 0xFFFFFF)
    }
}

/** "4 pages", "1 page". */
private fun pagesText(n: Int) = if (n == 1) "1 page" else "$n pages"

/** The right-hand "Watermark, header and footer" panel: put words on many pages at once, and take off what Leaf put there. */
@Composable
fun MarksPanel(state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val tab = state.active ?: return
    val form = tab.marks
    val revision = state.revision
    LaunchedEffect(tab, revision) { state.loadMarks(tab) }
    val busy = state.busy != null
    val chosen = state.marksPages(tab)
    val pagesOk = chosen is leaf.pdf.RangeResult.Pages
    val count = (chosen as? leaf.pdf.RangeResult.Pages)?.pages?.size ?: 0
    ToolPanelFrame(LeafIcons.Stamp, "Watermark, header and footer", "Close the watermark, header and footer panel", { state.closeMarks() }, modifier, onHide = { state.hidePanel() }) {
        Column(Modifier.fillMaxSize().border(1.dp, c.border).verticalScroll(rememberScrollState()).padding(LeafSpace.s5.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
            Txt("Add words to many pages at once. Nothing changes until you press an Add button, and you can undo it.", Leaf.type.caption, c.textMuted)
            tab.marksNote?.let { LeafBanner("Done", it, BannerKind.Info, Modifier.fillMaxWidth()) }

            Txt("Which pages", Leaf.type.label)
            LeafSegmented(listOf("All", "Odd", "Even", "Chosen"), form.rangeMode, { form.rangeMode = it })
            if (form.rangeMode == 3) LeafTextInput(form.rangeText, { form.rangeText = it }, Modifier.fillMaxWidth(), placeholder = "For example 2-5, 8", enabled = !busy)
            when (val r = chosen) {
                is leaf.pdf.RangeResult.Problem -> Txt(r.message, Leaf.type.caption, c.danger)
                is leaf.pdf.RangeResult.Pages -> Txt("${pagesText(r.pages.size)} of ${tab.doc.view.pageCount}. " + if (form.rangeMode == 1) "Page 1, 3, 5 and so on." else if (form.rangeMode == 2) "Page 2, 4, 6 and so on." else "", Leaf.type.caption, c.textMuted)
            }

            LeafSegmented(listOf("Watermark", "Header, footer", "Numbers"), if (form.part < 3) form.part else -1, { form.part = it })
            LeafSegmented(listOf("Bates", "Colours"), if (form.part >= 3) form.part - 3 else -1, { form.part = it + 3 })
            when (form.part) {
                0 -> Watermark(state, form, busy, pagesOk)
                1 -> HeaderFooter(state, form, busy, pagesOk)
                2 -> Numbers(state, form, busy, pagesOk)
                3 -> Bates(state, form, busy, pagesOk)
                else -> Colours(state, form, busy, pagesOk)
            }

            val found = tab.marksFound
            Spacer(Modifier.height(LeafSpace.s2.dp))
            Txt("Added by Leaf", Leaf.type.label)
            when {
                found == null -> Txt("Looking through the file...", Leaf.type.caption, c.textMuted)
                found.total == 0 -> Txt("Nothing yet. Leaf can only take off marks it added itself; marks made by other programs are part of the page.", Leaf.type.caption, c.textMuted)
                else -> {
                    Txt("Leaf can take off what it added. Marks made by other programs are part of the page and are not touched.", Leaf.type.caption, c.textMuted)
                    PageMarkKind.entries.filter { found.count(it) > 0 }.forEach { k ->
                        LeafButton("Take off ${k.label.lowercase()} (${pagesText(found.count(k))})", { state.removeMarks(setOf(k)) }, kind = ButtonKind.Secondary, icon = LeafIcons.Delete, enabled = !busy)
                    }
                }
            }
        }
    }
}

@Composable
private fun Watermark(state: AppState, f: MarksForm, busy: Boolean, pagesOk: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Big, light words across the page, such as DRAFT or CONFIDENTIAL.", Leaf.type.caption, c.textMuted)
        LeafTextInput(f.wmText, { f.wmText = it }, Modifier.fillMaxWidth(), placeholder = "The words", enabled = !busy)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            listOf("DRAFT", "CONFIDENTIAL", "COPY", "SAMPLE").forEach { w -> LeafButton(w, { f.wmText = w }, kind = ButtonKind.Quiet, enabled = !busy) }
        }
        Txt("Size", Leaf.type.label); LeafSegmented(listOf("Small", "Medium", "Large"), f.wmSize, { f.wmSize = it })
        Txt("How strong", Leaf.type.label); LeafSegmented(listOf("Light", "Medium", "Strong"), f.wmStrength, { f.wmStrength = it })
        Txt("Colour", Leaf.type.label); LeafSegmented(listOf("Grey", "Red", "Blue"), f.wmColour, { f.wmColour = it })
        Txt("Direction", Leaf.type.label); LeafSegmented(listOf("Slanted", "Straight across"), if (f.wmDiagonal) 0 else 1, { f.wmDiagonal = it == 0 })
        LeafCheckbox(f.wmBehind, { f.wmBehind = it }, "Put it behind the page's own words", enabled = !busy)
        Txt("Behind: the page's words and pictures cover it. Pages with a solid background colour can hide it completely.", Leaf.type.caption, c.textMuted)
        val why = when { f.wmText.isBlank() -> "Type the words first."; !pagesOk -> "Fix the page choice above first."; busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."; else -> null }
        LeafButton("Add the watermark", { state.addWatermark() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
    }
}

@Composable
private fun HeaderFooter(state: AppState, f: MarksForm, busy: Boolean, pagesOk: Boolean) {
    val c = Leaf.colors
    @Composable fun place(label: String, i: Int) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Txt(label, Leaf.type.caption, c.textMuted); LeafTextInput(f.hf[i], { f.hf[i] = it }, Modifier.fillMaxWidth(), enabled = !busy)
    }
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Words at the top and bottom of every chosen page. Leave a place empty to skip it.", Leaf.type.caption, c.textMuted)
        Txt("Top", Leaf.type.label); place("Left", 0); place("Middle", 1); place("Right", 2)
        Txt("Bottom", Leaf.type.label); place("Left", 3); place("Middle", 4); place("Right", 5)
        Txt("Leaf fills in these words on each page: {page} the page number, {pages} how many pages, {date} today's date, {file} the file's name.", Leaf.type.caption, c.textMuted)
        Txt("Size", Leaf.type.label); LeafSegmented(listOf("Small", "Medium", "Large"), f.hfSize, { f.hfSize = it })
        Txt("Colour", Leaf.type.label); LeafSegmented(listOf("Dark", "Grey", "White"), f.textColour, { f.textColour = it })
        Txt("White is for pages with a dark band or background; on white paper it cannot be seen.", Leaf.type.caption, c.textMuted)
        val why = when { f.hf.all { it.isBlank() } -> "Type words in at least one place."; !pagesOk -> "Fix the page choice above first."; busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."; else -> null }
        LeafButton("Add header and footer", { state.addHeaderFooter() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
    }
}

@Composable
private fun Numbers(state: AppState, f: MarksForm, busy: Boolean, pagesOk: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Number the chosen pages. The first chosen page gets the number you start at.", Leaf.type.caption, c.textMuted)
        Txt("Where", Leaf.type.label)
        LeafSegmented(listOf("Top", "Bottom"), if (f.numTop) 0 else 1, { f.numTop = it == 0 })
        LeafSegmented(listOf("Left", "Middle", "Right"), f.numAcross, { f.numAcross = it })
        Txt("How it reads", Leaf.type.label)
        NumberStyle.entries.forEachIndexed { i, s -> LeafCheckbox(f.numStyle == i, { if (it) f.numStyle = i }, s.label, enabled = !busy) }
        Txt("Start at", Leaf.type.label)
        LeafTextInput(f.numStart, { f.numStart = it.filter { ch -> ch.isDigit() }.take(5) }, Modifier.width(120.dp), enabled = !busy)
        Txt("Size", Leaf.type.label); LeafSegmented(listOf("Small", "Medium", "Large"), f.numSize, { f.numSize = it })
        Txt("Colour", Leaf.type.label); LeafSegmented(listOf("Dark", "Grey", "White"), f.textColour, { f.textColour = it })
        val why = when { f.numbers == null -> "Type the number to start at."; !pagesOk -> "Fix the page choice above first."; busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."; else -> null }
        LeafButton("Add page numbers", { state.addNumbers() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
    }
}

@Composable
private fun Bates(state: AppState, f: MarksForm, busy: Boolean, pagesOk: Boolean) {
    val c = Leaf.colors
    val spec = f.bates
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Bates numbers give every page its own reference, such as ACME-000123, so a page can be named exactly in a case. The first chosen page gets the number you start at.", Leaf.type.caption, c.textMuted)
        Txt("Words before the number (optional)", Leaf.type.label)
        LeafTextInput(f.batesPrefix, { f.batesPrefix = it.take(30) }, Modifier.fillMaxWidth(), placeholder = "For example ACME-", enabled = !busy)
        Txt("Words after the number (optional)", Leaf.type.label)
        LeafTextInput(f.batesSuffix, { f.batesSuffix = it.take(30) }, Modifier.fillMaxWidth(), enabled = !busy)
        Txt("Digits (zeros fill the front)", Leaf.type.label)
        LeafTextInput(f.batesDigits, { f.batesDigits = it.filter { ch -> ch.isDigit() }.take(1) }, Modifier.width(80.dp), enabled = !busy)
        Txt("Start at", Leaf.type.label)
        LeafTextInput(f.batesStart, { f.batesStart = it.filter { ch -> ch.isDigit() }.take(9) }, Modifier.width(160.dp), enabled = !busy)
        Txt("Where", Leaf.type.label)
        LeafSegmented(listOf("Top", "Bottom"), if (f.numTop) 0 else 1, { f.numTop = it == 0 })
        LeafSegmented(listOf("Left", "Middle", "Right"), f.numAcross, { f.numAcross = it })
        Txt("Size", Leaf.type.label); LeafSegmented(listOf("Small", "Medium", "Large"), f.numSize, { f.numSize = it })
        Txt("Colour", Leaf.type.label); LeafSegmented(listOf("Dark", "Grey", "White"), f.textColour, { f.textColour = it })
        if (spec != null) Txt("The first page will read: ${spec.label(0)}", Leaf.type.body)
        val why = when { spec == null -> "Type a digit count from 1 to 9 and a start number."; spec.digits !in 1..9 -> "Use between 1 and 9 digits."; !pagesOk -> "Fix the page choice above first."; busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."; else -> null }
        LeafButton("Add Bates numbers", { state.addBates() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
    }
}

@Composable
private fun Colours(state: AppState, f: MarksForm, busy: Boolean, pagesOk: Boolean) {
    val c = Leaf.colors
    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
        Txt("Change how the colours of the chosen pages look. The words and drawings stay as they are underneath, so nothing is lost: \"Take off\" below puts the colours back.", Leaf.type.caption, c.textMuted)
        leaf.pdf.ColourChange.entries.forEachIndexed { i, ch -> LeafCheckbox(f.colourChoice == i, { if (it) f.colourChoice = i }, ch.label, enabled = !busy); Txt(ch.help, Leaf.type.caption, c.textMuted) }
        val why = when { !pagesOk -> "Fix the page choice above first."; busy -> "Leaf is ${(state.busy ?: "working").replaceFirstChar { it.lowercase() }}."; else -> null }
        LeafButton("Change the colours", { state.changeColours() }, kind = ButtonKind.Primary, icon = LeafIcons.Stamp, enabled = why == null)
        why?.let { Txt(it, Leaf.type.caption, c.textMuted) }
    }
}
