package leaf.phone

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.pdf.DocProperties
import leaf.pdf.FlattenSurvey
import leaf.pdf.HeaderFooterSpec
import leaf.pdf.MarkPlace
import leaf.pdf.NumberSpec
import leaf.pdf.NumberStyle
import leaf.pdf.PageMarkKind
import leaf.pdf.SanitiseItem
import leaf.pdf.SanitiseSurvey
import leaf.pdf.WatermarkSpec
import leaf.pdf.pageSizeLabel
import leaf.pdf.sizeLabel
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** The tools that change the open file as a whole, each a full page over the reader. */
enum class FileTool(val label: String) {
    Details("Document details"), Contents("Edit the contents list"), Links("Links in this file"), Pictures("Pictures on this page"), Colours("Change colours"), Sheets("Pages per sheet and booklets"), Overlay("Put another PDF on the pages"), Attachments("Files inside this PDF"), FormAnswers("Form answers"), Access("Accessibility check"), Signatures("Check signatures"), Fields("Form fields"), Hidden("Remove hidden details"), Flatten("Make notes part of the page"), Marks("Watermark, header and page numbers"),
}

@Composable
fun FileToolPage(app: PhoneApp, file: OpenFile, tool: FileTool, startTool: (PhoneTool) -> Unit = {}, onClose: () -> Unit) = when (tool) {
    FileTool.Details -> DetailsPage(app, file, onClose)
    FileTool.Contents -> ContentsEditPage(app, file, onClose)
    FileTool.Links -> LinksPage(app, file, onClose)
    FileTool.Pictures -> PicturesPage(app, file, onClose)
    FileTool.Colours -> ColoursPage(app, file, onClose)
    FileTool.Sheets -> SheetsPage(app, file, onClose)
    FileTool.Overlay -> OverlayPage(app, file, onClose)
    FileTool.Attachments -> AttachmentsPage(app, file, onClose)
    FileTool.FormAnswers -> FormAnswersPage(app, file, onClose)
    FileTool.Access -> AccessPage(app, file, onClose)
    FileTool.Signatures -> SignaturesPage(app, file, onClose)
    FileTool.Fields -> FormFieldsPage(app, file, onClose) { startTool(PhoneTool.Field) }
    FileTool.Hidden -> HiddenPage(app, file, onClose)
    FileTool.Flatten -> FlattenPage(app, file, onClose)
    FileTool.Marks -> MarksPage(app, file, onClose)
}

/** The Save line every file tool ends with: its change is one step in the open file; Save writes it. */
@Composable
private fun AppliedNote(file: OpenFile) = Hint(if (file.dirty) "Changes are in the open file now: Undo takes them back, and Save writes them." else "Nothing changed yet.")

// ---- Document details ----

@Composable
private fun DetailsPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf<DocProperties?>(null) }
    var title by remember { mutableStateOf("") }; var author by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }; var keywords by remember { mutableStateOf("") }
    LaunchedEffect(file.revision) {
        val r = withContext(Dispatchers.IO) { runCatching { file.doc.properties() }.getOrNull() } ?: return@LaunchedEffect
        if (p == null) { title = r.title; author = r.author; subject = r.subject; keywords = r.keywords }
        p = r
    }
    val changed = p?.let { it.title != title || it.author != author || it.subject != subject || it.keywords != keywords } == true
    fun date(ms: Long?) = ms?.let { DateFormat.getMediumDateFormat(ctx).format(java.util.Date(it)) + " " + DateFormat.getTimeFormat(ctx).format(java.util.Date(it)) } ?: "Not recorded"
    ToolPage("Document details", onBack = onClose, footer = {
        LeafButton("Change the details", {
            var warn: String? = null
            app.edit("Changing the details", { warn = it.setProperties(title.trim(), author.trim(), subject.trim(), keywords.trim()) }, after = { app.toast = warn ?: "Details changed. Save to keep them." })
        }, Modifier.fillMaxWidth(), primary = true, enabled = changed && app.busy == null)
    }) {
        val v = p
        if (v == null) { Txt("Reading the details…", Leaf.type.body, Leaf.colors.textMuted); return@ToolPage }
        Hint("What the file says about itself. Other people can see these in any PDF app.")
        Field(title, { title = it }, "Title")
        Field(author, { author = it }, "Author")
        Field(subject, { subject = it }, "Subject")
        Field(keywords, { keywords = it }, "Keywords, separated by commas")
        SectionTitle("About the file")
        for ((k, value) in listOf(
            "Pages" to "${v.pageCount}", "Page size" to pageSizeLabel(v.firstPageWidthPt, v.firstPageHeightPt), "File size" to sizeLabel(v.fileBytes),
            "Made with" to v.madeWith.ifBlank { "Not recorded" }, "Written by" to v.producer.ifBlank { "Not recorded" },
            "Created" to date(v.createdMillis), "Last changed" to date(v.changedMillis), "PDF version" to v.pdfVersion,
        )) Column { Txt(k, Leaf.type.caption, Leaf.colors.textMuted); Txt(value, Leaf.type.body) }
        AppliedNote(file)
    }
}

// ---- Remove hidden details ----

@Composable
private fun HiddenPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    var survey by remember { mutableStateOf<SanitiseSurvey?>(null) }
    val chosen = remember { mutableStateListOf<SanitiseItem>() }
    LaunchedEffect(file.revision) {
        val s = withContext(Dispatchers.IO) { runCatching { file.doc.sanitiseSurvey() }.getOrNull() } ?: return@LaunchedEffect
        if (survey == null) { chosen.clear(); chosen += SanitiseItem.entries.filter { it.onByDefault && s.count(it) > 0 } }
        survey = s
    }
    ToolPage("Remove hidden details", onBack = onClose, footer = {
        LeafButton("Remove what is ticked", {
            val items = chosen.toSet()
            var done = 0; var left = 0
            app.edit("Removing hidden details", { val r = it.sanitise(items); done = r.removed.values.sum(); left = r.notRemoved }, after = {
                survey = null
                app.toast = "Removed $done ${if (done == 1) "thing" else "things"}." + (if (left > 0) " $left could not be taken out safely and were left as they were." else "") + " Save to keep the change."
            })
        }, Modifier.fillMaxWidth(), primary = true, enabled = chosen.isNotEmpty() && app.busy == null)
    }) {
        val s = survey
        if (s == null) { Txt("Looking through the file…", Leaf.type.body, Leaf.colors.textMuted); return@ToolPage }
        Hint("Things inside the file that you cannot see on the pages. Taking them out never changes how the pages look.")
        if (s.total == 0) Txt("Leaf found nothing hidden in this file.", Leaf.type.body)
        for (item in SanitiseItem.entries) {
            val n = s.count(item)
            if (n == 0) continue
            TickRow("${item.label} ($n)", item.help + (item.warning?.let { " $it" } ?: ""), item in chosen, { on -> if (on) chosen += item else chosen -= item })
        }
        AppliedNote(file)
    }
}

// ---- Make notes part of the page ----

@Composable
private fun FlattenPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    var survey by remember { mutableStateOf<FlattenSurvey?>(null) }
    var notes by remember { mutableStateOf(true) }
    var forms by remember { mutableStateOf(true) }
    LaunchedEffect(file.revision) { survey = withContext(Dispatchers.IO) { runCatching { file.doc.flattenSurvey() }.getOrNull() } }
    ToolPage("Make notes part of the page", onBack = onClose, footer = {
        val s = survey
        LeafButton("Make them part of the page", {
            app.edit("Drawing them into the pages", { val r = it.flatten(notes && (s?.notes ?: 0) > 0, forms && (s?.formFields ?: 0) > 0)
                app.toast = "Done: ${r.notes} notes and ${r.formFields} form fields are now part of the pages." + if (r.notesLeft > 0) " ${r.notesLeft} notes could not be and were left as notes." else "" })
        }, Modifier.fillMaxWidth(), primary = true, enabled = s != null && ((notes && s.notes > 0) || (forms && s.formFields > 0)) && app.busy == null)
    }) {
        val s = survey
        if (s == null) { Txt("Looking through the file…", Leaf.type.body, Leaf.colors.textMuted); return@ToolPage }
        Hint("Draws notes and form answers into the pages exactly as they look now, so nobody can move or change them. Comment words that only show when opened are lost.")
        if (s.notes == 0 && s.formFields == 0) Txt("This file has no notes or form answers to make part of the page.", Leaf.type.body)
        if (s.notes > 0) TickRow("Notes (${s.notes})", "Highlights, drawings, text boxes, stamps and signatures.", notes, { notes = it })
        if (s.notesLeft > 0) Hint("${s.notesLeft} notes have no picture of their own (or must stay upright on a turned page) and will stay as notes.")
        if (s.formFields > 0) TickRow("Form answers (${s.formFields} fields)", "The fields can no longer be filled in.", forms, { forms = it })
        AppliedNote(file)
    }
}

// ---- Watermark, header and footer, page numbers ----

private enum class MarkWay(val label: String, val help: String?) {
    Watermark("Watermark", "Words across every page, such as DRAFT."),
    Header("Header and footer", "Words at the top and bottom of every page."),
    Numbers("Page numbers", null),
    Bates("Bates numbers", "A running reference such as CASE-000001 on every page, used by law offices to name each page."),
    TakeOff("Take marks off", "Removes the marks Leaf added."),
}

@Composable
private fun MarksPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    var way by remember { mutableStateOf(MarkWay.Watermark) }
    var text by remember { mutableStateOf("DRAFT") }
    var diagonal by remember { mutableStateOf(true) }
    var top by remember { mutableStateOf("") }; var bottom by remember { mutableStateOf("{page} of {pages}") }
    var place by remember { mutableStateOf(MarkPlace.BottomCentre) }
    var style by remember { mutableStateOf(NumberStyle.PageOf) }
    var range by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }; var digits by remember { mutableStateOf("6") }; var start by remember { mutableStateOf("1") }
    val bates = run {
        val d = digits.toIntOrNull()?.takeIf { it in 1..9 }; val s = start.toIntOrNull()?.takeIf { it >= 0 }
        if (d == null || s == null) null else leaf.pdf.BatesSpec(prefix = prefix.trim(), digits = d, startAt = s, place = place)
    }
    val n = file.reader.pageCount
    val pages = when (val r = leaf.pdf.parsePageRange(range, n)) { is leaf.pdf.RangeResult.Pages -> r.pages; else -> null }
    ToolPage("Watermark, header and page numbers", onBack = onClose, footer = {
        LeafButton(if (way == MarkWay.TakeOff) "Take Leaf's marks off" else "Put it on the pages", {
            val ps = pages ?: return@LeafButton
            when (way) {
                MarkWay.Watermark -> app.edit("Adding the watermark", { it.addWatermark(WatermarkSpec(text.trim(), diagonal = diagonal), ps) }, after = { app.toast = "Watermark added. Undo takes it off." })
                MarkWay.Header -> app.edit("Adding the header and footer", { it.addHeaderFooter(HeaderFooterSpec(headerCentre = top, footerCentre = bottom), ps) }, after = { app.toast = "Header and footer added. Undo takes them off." })
                MarkWay.Numbers -> app.edit("Numbering the pages", { it.addPageNumbers(NumberSpec(place, style), ps) }, after = { app.toast = "Pages numbered. Undo takes the numbers off." })
                MarkWay.Bates -> { val b = bates ?: return@LeafButton; app.edit("Adding Bates numbers", { it.addBatesNumbers(b, ps) }, after = { app.toast = "Bates numbers ${b.label(0)} to ${b.label(ps.size - 1)} added. Undo takes them off." }) }
                MarkWay.TakeOff -> { var k = 0; app.edit("Taking marks off", { k = it.removePageMarks(setOf(PageMarkKind.Watermark, PageMarkKind.Header, PageMarkKind.Footer, PageMarkKind.Numbers, PageMarkKind.Bates)) }, after = { app.toast = if (k == 0) "There were no marks added by Leaf." else "Took $k marks off." }) }
            }
        }, Modifier.fillMaxWidth(), primary = true, enabled = app.busy == null && pages != null && when (way) {
            MarkWay.Watermark -> text.isNotBlank(); MarkWay.Header -> top.isNotBlank() || bottom.isNotBlank(); MarkWay.Bates -> bates != null; else -> true
        })
    }) {
        SectionTitle("What to add")
        ChoiceList(MarkWay.entries.map { Triple(it, it.label, it.help) }, way, { way = it })
        when (way) {
            MarkWay.Watermark -> {
                Field(text, { text = it }, "Words, for example DRAFT or CONFIDENTIAL")
                TickRow("Across the page at a slant", "Off: straight across.", diagonal, { diagonal = it })
            }
            MarkWay.Header -> {
                Field(top, { top = it }, "Words at the top of each page")
                Field(bottom, { bottom = it }, "Words at the bottom of each page")
                Hint("{page} becomes the page number, {pages} the number of pages, {date} today's date and {file} the file's name.")
            }
            MarkWay.Numbers -> {
                SectionTitle("How they read")
                ChoiceList(NumberStyle.entries.map { Triple(it, it.label, null) }, style, { style = it })
                SectionTitle("Where")
                ChoiceList(MarkPlace.entries.map { Triple(it, it.label, null) }, place, { place = it })
            }
            MarkWay.Bates -> {
                Field(prefix, { prefix = it.take(30) }, "Words before the number, for example CASE-", label = "Before the number")
                Field(digits, { digits = it.filter(Char::isDigit).take(1) }, "Digits, 1 to 9", number = true, error = digits.toIntOrNull() !in 1..9, label = "Digits")
                Field(start, { start = it.filter(Char::isDigit).take(9) }, "First number", number = true, error = start.toIntOrNull() == null, label = "First number")
                bates?.let { Hint("The first page gets ${it.label(0)}.") }
                SectionTitle("Where")
                ChoiceList(MarkPlace.entries.map { Triple(it, it.label, null) }, place, { place = it })
            }
            MarkWay.TakeOff -> Hint("Takes off the watermarks, headers, footers and numbers Leaf added, even after saving. Marks made by other programs stay.")
        }
        if (way != MarkWay.TakeOff) {
            Field(range, { range = it }, "Pages: all (or for example 2-$n)", label = "Pages to mark", error = pages == null)
            if (pages == null) Hint((leaf.pdf.parsePageRange(range, n) as leaf.pdf.RangeResult.Problem).message)
        }
        AppliedNote(file)
    }
}

// ---- Change colours ----

/** Greys only, or opposite colours, on chosen pages; or take Leaf's colour change off again. Same engine as Windows. */
@Composable
private fun ColoursPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    var change by remember { mutableStateOf<leaf.pdf.ColourChange?>(leaf.pdf.ColourChange.Grey) }
    var range by remember { mutableStateOf("") }
    val n = file.reader.pageCount
    val pages = when (val r = leaf.pdf.parsePageRange(range, n)) { is leaf.pdf.RangeResult.Pages -> r.pages; else -> null }
    ToolPage("Change colours", onBack = onClose, footer = {
        LeafButton(if (change == null) "Put the colours back" else "Change the colours", {
            val c = change
            if (c == null) { var k = 0; app.edit("Taking the colour change off", { k = it.removePageMarks(setOf(PageMarkKind.Colour)) }, after = { app.toast = if (k == 0) "There was no colour change made by Leaf." else "Colours are back as they were." }) }
            else { val ps = pages ?: return@LeafButton; app.edit("Changing the colours", { it.changeColours(c, ps) }, after = { app.toast = "Colours changed. Undo takes it back." }) }
        }, Modifier.fillMaxWidth(), primary = true, enabled = app.busy == null && (change == null || pages != null))
    }) {
        Hint("The words and drawings stay as they are; only how they show changes, in every PDF app.")
        ChoiceList(leaf.pdf.ColourChange.entries.map { Triple<leaf.pdf.ColourChange?, String, String?>(it, it.label, it.help) } + Triple(null, "Take the colour change off", "Puts back the colours Leaf changed, even after saving."), change, { change = it })
        if (change != null) {
            Field(range, { range = it }, "Pages: all (or for example 2-$n)", label = "Pages to change", error = pages == null)
            if (pages == null) Hint((leaf.pdf.parsePageRange(range, n) as leaf.pdf.RangeResult.Problem).message)
        }
        AppliedNote(file)
    }
}

// ---- Pages per sheet, booklet, one long page ----

private enum class SheetWay(val label: String, val help: String) {
    Several("Several pages on each sheet", "For example 2 or 4 pages on one side of paper, to print less."),
    Booklet("Booklet", "Pages put in order so the printed sheets, folded in half, read as a little book."),
    OnePage("One long page", "Every page one under the other on a single page, for reading on a screen."),
}

@Composable
private fun SheetsPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    var way by remember { mutableStateOf(SheetWay.Several) }
    var per by remember { mutableStateOf(2) }
    var paper by remember { mutableStateOf(leaf.pdf.SheetPaper.A4) }
    var border by remember { mutableStateOf(true) }
    ToolPage("Pages per sheet and booklets", onBack = onClose, footer = {
        LeafButton("Arrange the pages", {
            when (way) {
                SheetWay.Several -> {
                    val (cols, rows, landscape) = when (per) { 2 -> Triple(2, 1, true); 4 -> Triple(2, 2, false); 6 -> Triple(3, 2, true); else -> Triple(4, 4, false) }
                    app.edit("Arranging the pages", { it.arrangeSheets(leaf.pdf.SheetSpec(cols, rows, paper, landscape, border = border)) }, after = { app.toast = "Done: $per pages on each sheet. Undo takes it back." })
                }
                SheetWay.Booklet -> app.edit("Making the booklet", { it.makeBooklet(paper) }, after = { app.toast = "Booklet made. Print on both sides, flipping on the short edge, then fold. Undo takes it back." })
                SheetWay.OnePage -> app.edit("Joining the pages", { it.joinIntoOnePage() }, after = { app.toast = "All pages are now one long page. Undo takes it back." })
            }
        }, Modifier.fillMaxWidth(), primary = true, enabled = app.busy == null)
    }) {
        Hint("This changes every page of the open file. Links, contents entries and form fields of the joined pages are not kept. Undo takes it back.")
        ChoiceList(SheetWay.entries.map { Triple(it, it.label, it.help) }, way, { way = it })
        if (way == SheetWay.Several) {
            SectionTitle("Pages on each sheet")
            Segmented(listOf(2 to "2", 4 to "4", 6 to "6", 16 to "16"), per, { per = it })
            TickRow("A thin line round each page", null, border, { border = it })
        }
        if (way != SheetWay.OnePage) {
            SectionTitle("Paper")
            ChoiceList(leaf.pdf.SheetPaper.entries.map { Triple(it, it.label, null) }, paper, { paper = it })
        }
        AppliedNote(file)
    }
}

// ---- Put another PDF on the pages ----

@Composable
private fun OverlayPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val other = remember { OneFile(app, app.scope) }
    var behind by remember { mutableStateOf(false) }
    var repeat by remember { mutableStateOf(true) }
    var range by remember { mutableStateOf("") }
    val n = file.reader.pageCount
    val pages = when (val r = leaf.pdf.parsePageRange(range, n)) { is leaf.pdf.RangeResult.Pages -> r.pages; else -> null }
    ToolPage("Put another PDF on the pages", onBack = onClose, footer = {
        LeafButton("Put it on the pages", {
            val src = other.source?.takeIf { it.pages > 0 } ?: return@LeafButton; val ps = pages ?: return@LeafButton
            app.edit("Putting the PDF on the pages", { it.overlayPdf(src.file, behind, ps, repeat) }, after = { app.toast = "Done. Undo takes it off." })
        }, Modifier.fillMaxWidth(), primary = true, enabled = app.busy == null && (other.source?.pages ?: 0) > 0 && pages != null)
    }) {
        Hint("For example a letterhead or a form's background: its first page goes on the first chosen page, and so on.")
        SectionTitle("The PDF to put on")
        ChooseSource(app, other)
        if (other.source?.pages == 0) Hint("That file needs a password to open. Take the password off first (Tools, Passwords).")
        ChoiceList(listOf(Triple(false, "On top of the pages", "Its marks show over the words."), Triple(true, "Behind the pages", "Like printed paper: the words show over it.")), behind, { behind = it })
        TickRow("Start again from its first page when it runs out", "Handy for a one-page letterhead.", repeat, { repeat = it })
        Field(range, { range = it }, "Pages: all (or for example 2-$n)", label = "Pages to put it on", error = pages == null)
        if (pages == null) Hint((leaf.pdf.parsePageRange(range, n) as leaf.pdf.RangeResult.Problem).message)
        AppliedNote(file)
    }
}
