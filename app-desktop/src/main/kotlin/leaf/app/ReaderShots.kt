package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the reader offscreen for a given PDF: args = outputDir pdfFile [page]. Waits for page renders to land. */
fun main(args: Array<String>) {
    val dir = File(args[0]).also { it.mkdirs() }
    val pdf = File(args[1])
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
        val state = AppState().also { it.open(pdf, wait = true); it.themeChoice = choice }
        // LEAF_SHOT_TABS=1: open the other two test files in tabs too, give the first one an unsaved change, and show the first.
        if (System.getenv("LEAF_SHOT_TABS") != null) {
            val data = pdf.parentFile
            state.rotate(); while (state.busy != null) Thread.sleep(10)
            state.open(File(data, "leaf-test-2-form.pdf"), wait = true); state.open(File(data, "leaf-test-3-scan.pdf"), wait = true)
            state.show(state.tabs[0])
        }
        if (args.size > 2) state.goToPage(args[2].toInt())
        // LEAF_SHOT_FIND=word: open the find panel, search, and wait for the scan to finish before capturing.
        System.getenv("LEAF_SHOT_FIND")?.let { q ->
            state.openSearch(); state.typeQuery(q)
            val end = System.nanoTime() + 20_000_000_000L
            Thread.sleep(500); while ((state.searching || state.query != q) && System.nanoTime() < end) Thread.sleep(20)
        }
        // LEAF_SHOT_NOTES=empty|marked: open the Add notes panel; "marked" first adds a highlight, an underline and a strikethrough to page 1 through the real code path.
        System.getenv("LEAF_SHOT_NOTES")?.let { mode ->
            state.openNotes()
            if (mode == "marked") {
                val hits = state.doc!!.view.search(0, "the").matches
                listOf(0 to leaf.pdf.MarkupKind.Highlight, 2 to leaf.pdf.MarkupKind.Underline, 4 to leaf.pdf.MarkupKind.Strike).forEach { (n, kind) ->
                    hits.getOrNull(n)?.let { state.addMarkup(0, kind, it.rects); while (state.busy != null) Thread.sleep(10) }
                }
                state.chooseTool(NoteTool.Highlight)
            }
            // draw | shapes: a rectangle, a filled ellipse, an arrow and a pen stroke written through the real code path, then the tool chosen
            if (mode == "draw" || mode == "shapes") {
                val t = state.active!!
                val P = { x: Float, y: Float -> leaf.pdf.PagePoint(x, y) }
                fun settle() { Thread.sleep(150); while (state.busy != null || t.inkBuffer.isNotEmpty()) Thread.sleep(10); Thread.sleep(150) }
                t.penWidth = 4f; t.shapeKind = leaf.pdf.ShapeKind.Rectangle
                state.addShape(0, leaf.pdf.ShapeKind.Rectangle, P(0.15f, 0.55f), P(0.45f, 0.7f)); settle()
                t.penColour = leaf.pdf.NoteColours.pens[4]; t.shapeKind = leaf.pdf.ShapeKind.Ellipse; t.fillShape = true
                state.addShape(0, leaf.pdf.ShapeKind.Ellipse, P(0.55f, 0.55f), P(0.85f, 0.7f)); settle()
                t.penColour = leaf.pdf.NoteColours.pens[0]; t.fillShape = false
                state.addShape(0, leaf.pdf.ShapeKind.Arrow, P(0.15f, 0.82f), P(0.6f, 0.78f)); settle()
                t.penColour = leaf.pdf.NoteColours.pens[2]; t.penWidth = 5f
                state.addInkStroke(0, (0..40).map { i -> val x = 0.2f + i * 0.015f; P(x, 0.4f + 0.04f * kotlin.math.sin(i / 3f)) })
                state.flushInk(); settle()
                t.penColour = leaf.pdf.NoteColours.pens[3]; t.penWidth = 3f
                state.chooseTool(if (mode == "shapes") NoteTool.Shapes else NoteTool.Draw)
            }
            // text | textedit | textpicked: two text boxes written through the real code path; textedit also opens the first one for typing
            if (mode == "text" || mode == "textedit" || mode == "textpicked") {
                val t = state.active!!
                t.penColour = leaf.pdf.NoteColours.pens[3]
                state.startTextBox(0, leaf.pdf.PageRect(0.12f, 0.22f, 0.6f, 0.27f)); state.saveTextBox(t.textEdit!!, "Remember to confirm the dates with the plot secretary before this goes out."); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150)
                t.textSize = 20f; t.penColour = leaf.pdf.NoteColours.pens[4]
                state.startTextBox(0, leaf.pdf.PageRect(0.62f, 0.3f, 0.92f, 0.35f)); state.saveTextBox(t.textEdit!!, "Draft"); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150)
                t.textSize = 14f; t.penColour = leaf.pdf.NoteColours.pens[3]
                state.chooseTool(if (mode == "textpicked") null else NoteTool.TextBox)
                if (mode == "textpicked") { val all = state.doc!!.view.allNotes(); t.noteList = all; t.selectedNote = all.first { it.kind == leaf.pdf.NoteKind.Text }.id }
                if (mode == "textedit") state.doc!!.view.allNotes().firstOrNull { it.kind == leaf.pdf.NoteKind.Text }?.let { state.openTextBox(it) }
            }
            // comments: a highlight and two comments, the first one opened in its box; newcomment: an empty box for a new comment
            if (mode == "comments" || mode == "newcomment") {
                state.doc!!.view.search(0, "the").matches.getOrNull(0)?.let { state.addMarkup(0, leaf.pdf.MarkupKind.Highlight, it.rects); while (state.busy != null) Thread.sleep(10) }
                state.startComment(0, leaf.pdf.PagePoint(0.78f, 0.22f)); state.saveComment("Check the title spelling with the author before this goes out."); while (state.busy != null) Thread.sleep(10)
                state.startComment(0, leaf.pdf.PagePoint(0.2f, 0.7f)); state.saveComment("Is this sentence still true?"); while (state.busy != null) Thread.sleep(10)
                state.chooseTool(NoteTool.Comment)
                val all = state.doc!!.view.allNotes()
                if (mode == "comments") all.firstOrNull { it.kind == leaf.pdf.NoteKind.Comment }?.let { state.openComment(it) }
                else state.startComment(0, leaf.pdf.PagePoint(0.5f, 0.45f))
                state.active!!.noteList = all
            }
        }
        // LEAF_SHOT_FORM=panel|filled|edit|choice: open Fill in form on the form test file. filled types and ticks through the real code path first;
        // edit leaves the email field open for typing (with words in it); choice opens the plot size list.
        System.getenv("LEAF_SHOT_FORM")?.let { mode ->
            val t = state.active!!
            state.openForm()
            fun load() = kotlinx.coroutines.runBlocking { state.loadForm(t) }
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150); load() }
            load()
            fun field(n: String) = t.formFields!!.first { it.name == n }
            if (mode == "filled" || mode == "edit" || mode == "choice") {
                state.clickField(field("email"), 0); state.saveField(t.formEdit!!, "amina@example.org"); settle()
                state.clickField(field("street"), 0); state.saveField(t.formEdit!!, "14 Mango Lane"); settle()
                state.clickField(field("fruit"), 0); settle()
                state.clickField(field("veg"), 0); settle()
                state.clickField(field("heard"), 2); settle()
                t.chosenField = null
            }
            if (mode == "edit") state.clickField(field("start_date"), 0)
            if (mode == "choice") state.clickField(field("plot_size"), 0)
        }
        // LEAF_SHOT_SIGN=panel|placed: open Sign with a typed and a drawn signature made through the real code path; placed also puts one on the page.
        System.getenv("LEAF_SHOT_SIGN")?.let { mode ->
            val t = state.active!!
            state.openSign()
            val P = { x: Float, y: Float -> leaf.pdf.PagePoint(x, y) }
            val drawn = SignatureImages.fromStrokes(listOf((0..60).map { i -> P(10f + i * 3.5f, 45f + 28f * kotlin.math.sin(i / 5f) * (1f - i / 90f)) }, listOf(P(20f, 75f), P(190f, 70f), P(215f, 74f))), leaf.pdf.NoteColours.pens[3], 2.5f)!!
            state.saveSignature(drawn)
            state.saveSignature(SignatureImages.fromText("Amina Wanjiru", SignatureImages.TypedStyle.Flowing, leaf.pdf.NoteColours.pens[0])!!)
            if (mode == "placed" || mode == "picked") {
                state.placeSignature(0, leaf.pdf.PageRect(0.5f, 0.62f, 0.85f, 0.72f)); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(250)
                if (mode == "picked") kotlinx.coroutines.runBlocking { state.loadPictures(t) }
            }
        }
        // LEAF_SHOT_DETAILS=filled|typed|done: open Document details; typed also types a new title and author (not applied yet); done applies them through the real code path.
        System.getenv("LEAF_SHOT_DETAILS")?.let { mode ->
            val t = state.active!!
            state.openDetails()
            fun load() = kotlinx.coroutines.runBlocking { state.loadDetails(t) }
            load()
            if (mode == "typed" || mode == "done") { t.detailTitle = "Garden club annual report"; t.detailAuthor = "Amina Wanjiru"; t.detailsTyped = true }
            if (mode == "done") { state.applyDetails(); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150); load() }
        }
        // LEAF_SHOT_SANITISE=found|done: open Remove hidden details (use testdata/leaf-test-4-hidden.pdf); done removes everything but form scripts and notes through the real code path.
        System.getenv("LEAF_SHOT_SANITISE")?.let { mode ->
            val t = state.active!!
            state.openSanitise()
            fun load() = kotlinx.coroutines.runBlocking { state.loadSanitise(t) }
            load()
            if (mode == "done") { state.applySanitise(); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150); load() }
        }
        // LEAF_SHOT_FLATTEN=found|done: add a highlight, a text box and a comment (and fill a form field when the file has a form) through the engine, open Make part of the page; done presses the button.
        System.getenv("LEAF_SHOT_FLATTEN")?.let { mode ->
            val t = state.active!!; val doc = state.doc!!
            doc.addNotes(listOf(
                leaf.pdf.Note.Markup(0, leaf.pdf.NoteColours.markers[0], leaf.pdf.MarkupKind.Highlight, listOf(leaf.pdf.PageRect(0.12f, 0.2f, 0.6f, 0.25f))),
                leaf.pdf.Note.TextBox(0, leaf.pdf.NoteColours.pens[4], leaf.pdf.PageRect(0.12f, 0.098f, 0.9f, 0.135f), "Draft: check the dates", 16f),
                leaf.pdf.Note.Comment(0, leaf.pdf.NoteColours.pens[3], leaf.pdf.PagePoint(0.8f, 0.2f), "A comment"),
            ))
            if (doc.view.formFields().any { it.name == "email" }) doc.setFormValue("email", listOf("amina@example.org"))
            t.cache.clear(); t.refresh()
            state.openFlatten()
            fun load() = kotlinx.coroutines.runBlocking { state.loadFlatten(t) }
            load()
            if (mode == "done") { state.applyFlatten(); Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150); load() }
        }
        // LEAF_SHOT_MARKS=watermark|header|numbers|done: open Watermark, header and footer on that part with words filled in; done adds a watermark, a footer and page numbers through the real code path.
        System.getenv("LEAF_SHOT_MARKS")?.let { mode ->
            val t = state.active!!
            state.openMarks(when (mode) { "header" -> 1; "numbers" -> 2; "bates", "batesdone" -> 3; else -> 0 })
            val f = t.marks
            if (mode != "empty") { f.wmText = "CONFIDENTIAL"; f.hf[0] = "{file}"; f.hf[2] = "{date}"; f.hf[4] = "Page {page} of {pages}"; f.rangeMode = if (mode == "watermark") 3 else 0; f.rangeText = "1-3, 5" }
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            if (mode == "done") {
                f.rangeMode = 0; f.wmColour = 1; state.addWatermark(); settle()
                f.hf[2] = ""; state.addHeaderFooter(); settle()
                t.refresh()
            }
            kotlinx.coroutines.runBlocking { state.loadMarks(t) }
        }
        // LEAF_SHOT_PAGESIZE=crop|trim|resize|done: open Crop and resize pages; crop has edges typed in (the pages show what will be cut), trim the empty-edges choice, resize the paper choice; done crops pages 1 to 2 and trims page 3 through the real code path.
        System.getenv("LEAF_SHOT_PAGESIZE")?.let { mode ->
            val t = state.active!!
            state.openSize(if (mode == "resize") 1 else 0)
            val f = t.sizeForm
            if (mode == "crop") { f.top = "20"; f.bottom = "15"; f.left = "12"; f.right = "12" }
            if (mode == "trim") f.cropMode = 1
            if (mode == "resize") { f.paper = leaf.pdf.PaperSize.A5.ordinal; f.rangeMode = 3; f.rangeText = "1-4" }
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            if (mode == "done") {
                f.top = "20"; f.bottom = "15"; f.left = "12"; f.right = "12"; f.rangeMode = 3; f.rangeText = "1-2"; state.cropByMargins(); settle()
                f.setAllEdges(""); f.rangeText = "3"; state.cropToContent(); settle()
                f.rangeMode = 0
                t.refresh()
            }
            kotlinx.coroutines.runBlocking { state.loadSize(t) }
        }
        // LEAF_SHOT_STAMPS=empty|chosen|placed|own: open Stamps; chosen picks Approved with the date, placed puts it on the page through the real code path (picked, ready to move), own makes a stamp of one's own.
        System.getenv("LEAF_SHOT_STAMPS")?.let { mode ->
            val t = state.active!!
            state.openStamps()
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            if (mode == "chosen") { t.stampDate = true; state.chooseStamp("b:0") }
            if (mode == "placed") { t.stampDate = true; state.chooseStamp("b:0"); state.placeChosen(2, leaf.pdf.PageRect(0.55f, 0.05f, 0.9f, 0.14f)); settle(); kotlinx.coroutines.runBlocking { state.loadPictures(t) } }
            if (mode == "own") { t.stampWords = "Checked by Sam"; t.stampInk = leaf.pdf.NoteColours.pens[3]; state.saveStamp(); t.stampWords = "Seen" }
        }
        // LEAF_SHOT_LINKS=empty|picked|error|done: open Add or edit links; picked chooses the web link on page 3 (use the report; LEAF_SHOT_GOTO=3 to see it), error tries to make a link to a javascript: address, done makes a link through the real code path.
        System.getenv("LEAF_SHOT_LINKS")?.let { mode ->
            val t = state.active!!
            state.openLinks()
            fun load() = kotlinx.coroutines.runBlocking { state.loadLinks(t) }
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            load()
            if (mode == "picked") t.linkSpots?.firstOrNull { it.page == 2 && it.uri != null }?.let { state.pickLink(it.id) }
            if (mode == "error") { t.linkAddress = "javascript:alert(1)"; state.addLinkBox(2, 0.2f, 0.3f, 0.5f, 0.35f); settle() }
            if (mode == "done") { t.linkAddress = "www.example.org/new"; state.addLinkBox(2, 0.2f, 0.3f, 0.5f, 0.35f); settle(); load() }
        }
        // LEAF_SHOT_ERASE=empty|erased|whiteout|refused: open Erase text or whiteout; erased takes out the words of one line of the report's page 1 through the real code path, whiteout covers a box, refused drags over empty paper (use the report).
        System.getenv("LEAF_SHOT_ERASE")?.let { mode ->
            val t = state.active!!
            state.openErase(if (mode == "whiteout") 1 else 0)
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            val hit = t.doc.view.search(0, System.getenv("LEAF_SHOT_ERASE_WORD") ?: "Honey").matches.firstOrNull()?.rects?.firstOrNull()
            if (mode == "erased" && hit != null) { state.eraseBox(0, hit.left - 0.003f, hit.top - 0.003f, hit.right + 0.003f, hit.bottom + 0.003f); settle() }
            if (mode == "whiteout" && hit != null) { state.eraseBox(0, hit.left - 0.003f, hit.top - 0.003f, hit.right + 0.003f, hit.bottom + 0.003f); settle() }
            if (mode == "refused") { state.eraseBox(0, 0.1f, 0.94f, 0.6f, 0.98f); settle() }
        }
        // LEAF_SHOT_IMAGES=empty|picked|words|swapped|limited: open Pictures on the page; LEAF_SHOT_PAGE (1-based, default 3) is the page whose first picture is looked at (use the report with LEAF_SHOT_GOTO=3, or the scan with page 1 for words); picked chooses it, words also reads the words in it, swapped swaps it for a generated green square, limited shows the banner for a file with copying switched off.
        System.getenv("LEAF_SHOT_IMAGES")?.let { mode ->
            val t = state.active!!
            state.openImages()
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            val page = (System.getenv("LEAF_SHOT_PAGE")?.toIntOrNull() ?: 3) - 1
            t.currentPage = page
            kotlinx.coroutines.runBlocking { state.loadImages(t, page) }
            val first = t.imageSpots[page]?.firstOrNull()
            if (mode != "empty" && first != null) state.pickImage(page, first.id)
            if (mode == "words") { state.readImageWords(); settle(); Thread.sleep(300); while (t.imageReading) Thread.sleep(50) }
            if (mode == "swapped" && first != null) {
                val png = java.io.ByteArrayOutputStream().also { o -> javax.imageio.ImageIO.write(java.awt.image.BufferedImage(120, 120, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { b -> b.createGraphics().apply { color = java.awt.Color(0x2E7D4F); fillRect(0, 0, 120, 120); dispose() } }, "png", o) }.toByteArray()
                val f = java.io.File.createTempFile("leaf-shot-swap", ".png").also { it.deleteOnExit(); it.writeBytes(png) }
                state.swapImage(f); settle(); kotlinx.coroutines.runBlocking { state.loadImages(t, page) }
            }
            if (mode == "limited") { var n = 0; while (t.imageLimited == null && n++ < 100) Thread.sleep(50) } // open testdata/leaf-test-5-limited.pdf; the check runs for real
        }
        // LEAF_SHOT_FORMBUILD=empty|kind|placed|picked|error|radio: open Build a form (use the report, or the form file for existing boxes); kind has the Drop-down tool chosen, placed makes a text box and a tick box on page 1 through the real code path, picked also chooses the text box, error tries the same name twice, radio makes a set of three radio buttons.
        System.getenv("LEAF_SHOT_FORMBUILD")?.let { mode ->
            val t = state.active!!
            state.openFormBuild()
            fun settle() { Thread.sleep(150); while (state.busy != null) Thread.sleep(10); Thread.sleep(150) }
            fun load() = kotlinx.coroutines.runBlocking { state.loadBuild(t, 0) }
            load()
            if (mode == "kind") state.chooseBuildKind(leaf.pdf.FieldKind.Dropdown)
            if (mode == "placed" || mode == "picked" || mode == "error") {
                state.chooseBuildKind(leaf.pdf.FieldKind.Text); t.buildName = "Full name"; state.placeField(0, 0.2f, 0.62f, 0.7f, 0.66f); settle(); load()
                state.chooseBuildKind(leaf.pdf.FieldKind.Check); t.buildName = "I agree"; state.placeField(0, 0.2f, 0.7f, 0.24f, 0.73f); settle(); load()
                if (mode == "picked") state.pickBuildField("Full name")
                if (mode == "error") { state.chooseBuildKind(leaf.pdf.FieldKind.Text); t.buildName = "Full name"; state.placeField(0, 0.2f, 0.78f, 0.7f, 0.82f); settle(); load() }
            }
            if (mode == "radio") {
                for ((i, c) in listOf("Small", "Medium", "Large").withIndex()) {
                    state.chooseBuildKind(leaf.pdf.FieldKind.Radio); t.buildName = "Size"; t.buildChoice = c
                    state.placeField(0, 0.2f, 0.62f + i * 0.05f, 0.24f, 0.65f + i * 0.05f); settle(); load()
                }
            }
        }
        // LEAF_SHOT_CERTIFY=empty|signed|ready|wrongpw|made: open Sign with a certificate. empty uses the report (no signatures); signed uses testdata/leaf-test-6-signed.pdf (a signature to read); ready also chooses testdata/leaf-test-6-signer.pfx (password test1234) and a box on page 1; wrongpw gives a wrong password; made makes a certificate through the real code path.
        System.getenv("LEAF_SHOT_CERTIFY")?.let { mode ->
            val t = state.active!!
            state.openCert()
            val end = System.currentTimeMillis() + 15000
            while (t.certChecks == null && t.certCheckError == null && System.currentTimeMillis() < end) Thread.sleep(50)
            javax.swing.SwingUtilities.invokeAndWait { }
            if (mode == "ready" || mode == "wrongpw") {
                state.chooseCertFile(java.io.File("testdata/leaf-test-6-signer.pfx")); t.certPassword = if (mode == "ready") "test1234" else "wrong"; state.readCertOwner()
                if (mode == "ready") { t.certWhere = 1; state.placeCertBox(0, 0.55f, 0.88f, 0.92f, 0.96f); t.certReason = "I approve this" }
            }
            if (mode == "made") { t.certMakeName = "Wanjiru Kamau"; t.certMakePassword = "secret1"; state.makeCert() }
        }
        // LEAF_SHOT_REDACT=empty|marked|done: open Redact; marked has an area and every match of a word marked; done also made the copy into a temp folder.
        System.getenv("LEAF_SHOT_REDACT")?.let { mode ->
            val t = state.active!!
            state.openRedact()
            if (mode == "marked" || mode == "done") {
                state.addRedaction(0, 0.12f, 0.18f, 0.55f, 0.24f)
                t.redactFind = System.getenv("LEAF_SHOT_REDACT_WORD") ?: "the"; state.markMatches(wait = true)
            }
            if (mode == "done") {
                t.redactKeepText = false
                val out = java.io.File(java.nio.file.Files.createTempDirectory("leaf-redact-shot").toFile(), "Sample (redacted).pdf")
                state.applyRedactions(wait = true, target = out)
            }
        }
        // LEAF_SHOT_EDITTEXT=empty|picked|live|onpage|onpageempty|redraw|cannot|done (onpage = the first click: no panel, the small box under the line; onpageempty = nothing picked yet): open Edit text; picked clicks the title, live also types and waits for the page to
        // show the words (the live preview), redraw types a word the font lacks, cannot types Chinese, done keeps a change through the real code path. LEAF_SHOT_EDITTEXT_WORD overrides the typed words.
        System.getenv("LEAF_SHOT_EDITTEXT")?.let { mode ->
            val t = state.active!!
            state.openEditText()
            if (mode != "onpage" && mode != "onpageempty") state.showPanelAgain() // every mode but onpage shows the side panel (the second click)
            kotlinx.coroutines.runBlocking { state.loadRuns(t, 0) }
            if (mode != "empty" && mode != "onpageempty") {
                val title = t.textRuns[0]!!.first { it.text == "The Honey Bee" }
                state.pickRun(title)
                val typed = System.getenv("LEAF_SHOT_EDITTEXT_WORD") ?: when (mode) { "redraw" -> "The Honey Bee Café"; "cannot" -> "蜜蜂"; else -> "The Bee Honey" }
                if (mode != "picked") {
                    state.typeEditedText(typed)
                    val end = System.nanoTime() + 20_000_000_000L
                    while (t.editCheckFor != typed && System.nanoTime() < end) Thread.sleep(20)
                    Thread.sleep(300) // the new picture of the page
                }
                if (mode == "done") {
                    state.applyTextEdit()
                    val end = System.nanoTime() + 20_000_000_000L
                    while (t.editNote == null && System.nanoTime() < end) Thread.sleep(10)
                    while (state.busy != null) Thread.sleep(10)
                    Thread.sleep(300)
                }
            }
        }
        // LEAF_SHOT_PICTURE=empty|picked|crop|turned: the Add picture panel; picked places a made-up picture and picks it, crop also starts a crop
        // (left 20, top 10, right 30 per cent), turned turns it right once.
        System.getenv("LEAF_SHOT_PICTURE")?.let { mode ->
            val t = state.active!!
            state.openAddPicture(); state.showPanelAgain()
            if (mode != "empty") {
                val img = java.awt.image.BufferedImage(600, 360, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(0x2E7D4F), 600f, 360f, java.awt.Color(0xF2B84B)); g.fillRect(0, 0, 600, 360)
                g.color = java.awt.Color.WHITE; g.fillOval(60, 60, 140, 140); g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 64); g.drawString("Logo", 280, 220); g.dispose()
                val file = File.createTempFile("leaf-shot-picture", ".png").also { it.deleteOnExit(); javax.imageio.ImageIO.write(img, "png", it) }
                state.chooseAddPicture(file)
                state.placeChosen(0, leaf.pdf.PageRect(0.25f, 0.18f, 0.75f, 0.18f + 0.5f * 0.5f * 612f / 792f * 0.6f * 2f))
                val end = System.nanoTime() + 20_000_000_000L
                while ((t.pictureSelected == null || state.busy != null) && System.nanoTime() < end) Thread.sleep(20)
                kotlinx.coroutines.runBlocking { state.loadPictures(t) }
                if (mode == "turned") { state.turnSelectedPicture(true); Thread.sleep(300); while (state.busy != null) Thread.sleep(10); kotlinx.coroutines.runBlocking { state.loadPictures(t) } }
                if (mode == "crop") { state.startCrop(); state.trimCrop(CropSide.Left, 20f); state.trimCrop(CropSide.Top, 10f); state.trimCrop(CropSide.Right, 30f) }
                Thread.sleep(400)
            }
        }
        // LEAF_SHOT_VIEW=reading|leftfolded|panelfolded|bothfolded: the reading view, or the page list and/or the tool panel folded to a strip.
        System.getenv("LEAF_SHOT_VIEW")?.let { v ->
            when (v) {
                "reading" -> state.enterReadingView()
                "leftfolded" -> state.pagesPanelHidden = true
                "panelfolded" -> state.hidePanel()
                "bothfolded" -> { state.pagesPanelHidden = true; state.hidePanel() }
            }
        }
        // LEAF_SHOT_LAYOUT=Continuous|Single|FacingContinuous|Facing, LEAF_SHOT_GOTO=page (from 1), LEAF_SHOT_FULL=1: page layout and full screen.
        System.getenv("LEAF_SHOT_LAYOUT")?.let { n -> state.chooseLayout(PageLayout.valueOf(n)) }
        System.getenv("LEAF_SHOT_GOTO")?.let { n -> state.goToPage(n.toInt() - 1) }
        if (System.getenv("LEAF_SHOT_FULL") != null) state.toggleFullscreen()
        val (sw, sh) = System.getenv("LEAF_SHOT_SIZE")?.split("x")?.map { it.toInt() } ?: listOf(1280, 860)
        val scene = ImageComposeScene(sw, sh, Density(1f)) {
            LeafTheme(choice) {
                androidx.compose.foundation.layout.Column {
                    // LEAF_SHOT_CHROME: draw the window buttons too, as in the real window
                    if (!state.fullscreen) TitleRow(state, onOpen = {}, windowButtons = System.getenv("LEAF_SHOT_CHROME") != null)
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) { Reader(state, onHome = {}, onOpen = {}, onSaveCopy = {}) }
                }
                // LEAF_SHOT_PALETTE=words: draw the Ctrl+K window over the reader with those words already typed (use "-" for none).
                System.getenv("LEAF_SHOT_PALETTE")?.let { q -> CommandPalette(state, paletteCommands(state, {}, {}), initialQuery = if (q == "-") "" else q) }
            }
        }
        var t = 0L
        // LEAF_SHOT_BUSY=1: start a slow edit and capture while it is still running, to see the working notice.
        val busyShot = System.getenv("LEAF_SHOT_BUSY") != null
        if (busyShot) { repeat(10) { scene.render(t); t += 50_000_000L; Thread.sleep(50) }; state.rotate() }
        repeat(if (busyShot) 16 else 40) { scene.render(t); t += 50_000_000L; Thread.sleep(50) }
        val img = scene.render(t)
        File(dir, "reader${System.getenv("LEAF_SHOT_TAG") ?: ""}-${choice.name.lowercase()}.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close(); state.doc?.close()
    }
    println("reader shots written to $dir")
}
