package leaf.phone

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.CompressPreset
import leaf.pdf.CompressSurvey
import leaf.pdf.OcrLanguage
import leaf.pdf.OcrQuality
import leaf.pdf.OcrSurvey
import leaf.pdf.PageFit
import leaf.pdf.PdfPermissions
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.Protection
import leaf.pdf.SHORT_PASSWORD
import leaf.pdf.TextExportOptions
import leaf.pdf.TextFormat
import leaf.pdf.jvm.PdfBoxTools
import leaf.pdf.sizeLabel
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** The PDF a one-file tool works on: Leaf's copy, its name, and what was read from it ([pages] is 0 for a file locked with a password). */
class SourceFile(val name: String, val file: File, val pages: Int, val protection: Protection)

/** Choosing the PDF for a one-file tool: one the person picks, or the file open in the reader (with its unsaved changes). */
class OneFile(private val app: PhoneApp, private val scope: CoroutineScope) {
    var source by mutableStateOf<SourceFile?>(null)
    var loading by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    val job = ToolJob(scope)

    fun choose(uri: Uri, then: (SourceFile) -> Unit = {}) = load(then) { app.files.copyIn(uri) to app.files.nameOf(uri) }

    fun chooseOpen(f: OpenFile, then: (SourceFile) -> Unit = {}) = load(then) {
        File(app.files.runFolder(), f.name.substringBeforeLast('.') + ".pdf").also { f.doc.saveCopy(it) } to f.name
    }

    private fun load(then: (SourceFile) -> Unit, get: () -> Pair<File, String>) {
        loading = true; problem = null; job.reset()
        scope.launch {
            try {
                val s = withContext(Dispatchers.IO) {
                    val (f, name) = get()
                    val p = PdfBoxTools.protection(f)
                    SourceFile(name, f, if (p == Protection.NeedsPassword) 0 else PdfBoxTools.pageCount(f), p)
                }
                source = s; then(s)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { problem = "Leaf could not read that file. It may be damaged, or not a PDF."
            } finally { loading = false }
        }
    }

    fun clear() { source = null; job.reset() }
}

/** The top of a one-file tool: the chosen file, or the buttons to choose one. Returns true when a file is chosen. */
@Composable
fun ChooseSource(app: PhoneApp, s: OneFile, onChosen: (SourceFile) -> Unit = {}): Boolean {
    val c = Leaf.colors
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) s.choose(uri, onChosen) }
    val src = s.source
    if (src == null) {
        if (s.loading) Txt("Reading the file…", Leaf.type.body, c.textMuted)
        s.problem?.let { ProblemCard("Could not read the file", it, onClose = { s.problem = null }) }
        LeafButton("Choose a PDF", { pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen, enabled = !s.loading)
        app.file?.let { f -> LeafButton("Use ${f.name}", { s.chooseOpen(f, onChosen) }, Modifier.fillMaxWidth(), enabled = !s.loading) }
        return false
    }
    val detail = when (src.protection) {
        Protection.NeedsPassword -> "Needs a password to open"
        Protection.Restricted -> "${src.pages} pages · has limits"
        Protection.None -> "${src.pages} ${if (src.pages == 1) "page" else "pages"} · ${sizeLabel(src.file.length())}"
    }
    FileCard(src.name, detail, actions = { IconBtn(LeafIcons.Close, "Choose another file", s::clear, enabled = !s.job.working) })
    return true
}

/** The "Save as" screen for a finished file, then the Done message with Open it. */
@Composable
fun rememberKeeper(app: PhoneApp, job: ToolJob, mime: String = "application/pdf"): (ToolStage.Done) -> Unit {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri -> if (uri != null) job.keep(app.files, uri) }
    return { d -> save.launch(d.suggest ?: "Leaf.pdf") }
}

private fun stopCheck(stopped: () -> Boolean): (Int, Int) -> Unit = { _, _ -> if (stopped()) throw java.util.concurrent.CancellationException() }

// ---- Make smaller ----

@Composable
fun CompressScreen(app: PhoneApp) {
    val s = remember { OneFile(app, app.scope) }
    var preset by remember { mutableStateOf(CompressPreset.Balanced) }
    var survey by remember { mutableStateOf<CompressSurvey?>(null) }
    val keep = rememberKeeper(app, s.job)
    LaunchedEffect(s.source) { survey = null; s.source?.takeIf { it.protection != Protection.NeedsPassword }?.let { src -> survey = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.survey(src.file) }.getOrNull() } } }
    ToolPage("Make a file smaller", onBack = { if (!s.job.working) app.backFromTool() }, footer = s.source?.let { src ->
        {
            ToolFooter(s.job, app, onSave = keep) {
                LeafButton("Make it smaller", {
                    s.job.run("Making it smaller") { progress, stopped ->
                        val out = File(app.files.runFolder(), "smaller.pdf")
                        val r = PdfBoxTools.compress(src.file, preset, out, { d, t -> if (stopped()) throw java.util.concurrent.CancellationException(); progress(d, t) })
                        if (!r.written) return@run ToolStage.Done("Already about as small as it gets", "Leaf could not make ${src.name} noticeably smaller with these choices, so nothing was made. Try Strong, or keep the file as it is.")
                        ToolStage.Done("${sizeLabel(r.beforeBytes)} → ${sizeLabel(r.afterBytes)} (${r.savedPercent}% smaller)", "${r.imagesChanged} of ${r.imagesTotal} pictures were made smaller. ${src.name} is unchanged.",
                            ready = out, suggest = PhoneFiles.suggested(src.name, "smaller"))
                    }
                }, Modifier.fillMaxWidth(), primary = true, enabled = src.protection != Protection.NeedsPassword)
            }
        }
    }) {
        Hint("Makes a smaller copy by redrawing large pictures. The words stay sharp. The file you choose is not changed.")
        if (ChooseSource(app, s)) {
            val src = s.source!!
            if (src.protection == Protection.NeedsPassword) ProblemCard("This file is locked", "Open it in Leaf with its password and save a copy without it first.", onClose = s::clear)
            survey?.let { v ->
                Hint(if (v.images == 0) "This file has no pictures, so there is little to make smaller." else "${v.images} ${if (v.images == 1) "picture takes" else "pictures take"} ${sizeLabel(v.imageBytes)} of the ${sizeLabel(v.fileBytes)} file.")
            }
            SectionTitle("How small")
            ChoiceList(CompressPreset.entries.map { Triple(it, it.label, it.help) }, preset, { preset = it; s.job.reset() })
        }
    }
}

// ---- Passwords ----

@Composable
fun ProtectScreen(app: PhoneApp) {
    val s = remember { OneFile(app, app.scope) }
    var open by remember { mutableStateOf("") }
    var openAgain by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf("") }
    var print by remember { mutableStateOf(true) }
    var copy by remember { mutableStateOf(true) }
    var edit by remember { mutableStateOf(true) }
    var fill by remember { mutableStateOf(true) }
    var current by remember { mutableStateOf("") }
    val keep = rememberKeeper(app, s.job)
    val src = s.source
    val adding = src?.protection == Protection.None
    val perms = PdfPermissions(print, copy, edit, fill)
    val problem: String? = when {
        src == null -> null
        !adding -> if (current.isEmpty()) "Type the file's password." else null
        open.isEmpty() && !perms.limited -> "Type a password, or limit what people can do."
        open != openAgain -> "The two passwords are not the same."
        perms.limited && owner.isEmpty() -> "To limit what people can do, choose a second password for changing the limits."
        perms.limited && owner == open -> "The password for changing the limits must be different from the password to open."
        else -> null
    }
    ToolPage("Passwords", onBack = { if (!s.job.working) app.backFromTool() }, footer = src?.let {
        {
            ToolFooter(s.job, app, onSave = keep) {
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    problem?.let { Txt(it, Leaf.type.caption, Leaf.colors.textMuted) }
                    LeafButton(if (adding) "Make a protected copy" else "Make a copy without the password", {
                        s.job.run(if (adding) "Adding the password" else "Taking the password off") { _, _ ->
                            val out = File(app.files.runFolder(), "copy.pdf")
                            if (adding) PdfBoxTools.addPassword(src.file, open, owner, perms, out) else PdfBoxTools.removePassword(src.file, current, out)
                            ToolStage.Done(if (adding) "Protected copy ready" else "Copy without the password ready",
                                if (adding) "Keep the password somewhere safe: Leaf cannot open the copy without it. ${src.name} is unchanged." else "Anyone can open the copy. ${src.name} is unchanged.",
                                ready = out, suggest = PhoneFiles.suggested(src.name, if (adding) "protected" else "unlocked"))
                        }
                    }, Modifier.fillMaxWidth(), primary = true, enabled = problem == null)
                }
            }
        }
    }) {
        Hint("Adds a password to a copy of a PDF, or makes a copy without one. The file you choose is not changed.")
        if (ChooseSource(app, s, onChosen = { open = ""; openAgain = ""; owner = ""; current = "" })) {
            if (adding) {
                SectionTitle("Password to open")
                Field(open, { open = it; s.job.reset() }, "Password (leave empty for none)", password = true)
                Field(openAgain, { openAgain = it }, "The same password again", password = true, error = openAgain.isNotEmpty() && openAgain != open)
                if (open.isNotEmpty() && open.length < SHORT_PASSWORD) Hint("Short passwords are easy to guess. Longer is safer.")
                SectionTitle("What people may do")
                TickRow("Print", null, print, { print = it })
                TickRow("Copy words", null, copy, { copy = it })
                TickRow("Change the file", null, edit, { edit = it })
                TickRow("Fill in forms", null, fill, { fill = it })
                if (perms.limited) {
                    Field(owner, { owner = it }, "Password for changing the limits", password = true)
                    Hint("Limits are a request most PDF apps honour; they are weaker than a password to open.")
                }
            } else {
                Hint(if (src!!.protection == Protection.NeedsPassword) "This file needs a password to open." else "This file has limits on printing, copying or changing. Only its password for changing the limits takes them off.")
                Field(current, { current = it; s.job.reset() }, "The file's password", password = true)
            }
        }
    }
}

// ---- Scan to text ----

@Composable
fun OcrScreen(app: PhoneApp) {
    val s = remember { OneFile(app, app.scope) }
    var langs by remember { mutableStateOf<List<OcrLanguage>>(emptyList()) }
    val chosen = remember { mutableStateListOf("eng") }
    var quality by remember { mutableStateOf(OcrQuality.Standard) }
    var skipText by remember { mutableStateOf(true) }
    var survey by remember { mutableStateOf<OcrSurvey?>(null) }
    val keep = rememberKeeper(app, s.job)
    LaunchedEffect(Unit) { langs = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.ocrLanguages() }.getOrDefault(emptyList()) } }
    LaunchedEffect(s.source) { survey = null; s.source?.takeIf { it.protection != Protection.NeedsPassword }?.let { src -> survey = withContext(Dispatchers.IO) { runCatching { PdfBoxTools.ocrSurvey(src.file) }.getOrNull() } } }
    ToolPage("Scan to text", onBack = { if (!s.job.working) app.backFromTool() }, footer = s.source?.let { src ->
        {
            ToolFooter(s.job, app, onSave = keep) {
                val todo = survey?.let { if (skipText) it.pages - it.pagesWithText else it.pages } ?: src.pages
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Hint("About ${maxOf(1, todo * quality.secondsPerPage * PHONE_SLOWER / 60)} min for $todo ${if (todo == 1) "page" else "pages"} on a phone. You can use other apps meanwhile.")
                    LeafButton("Make it searchable", {
                        val list = chosen.toList()
                        s.job.run("Reading the words") { progress, stopped ->
                            val out = File(app.files.runFolder(), "searchable.pdf")
                            val r = PdfBoxTools.ocr(src.file, list, quality, skipText, out, progress, stopped)
                            if (!r.written) return@run ToolStage.Done(if (r.pagesSkipped > 0 && r.pagesRead == 0) "Already searchable" else "No words found",
                                if (r.pagesSkipped > 0 && r.pagesRead == 0) "Every page already has words you can search, so nothing was made." else "Leaf found no words to add (the pages may be photos without writing), so nothing was made.")
                            ToolStage.Done("Read ${r.words} words on ${r.pagesRead} ${if (r.pagesRead == 1) "page" else "pages"}", "The copy looks the same and can be searched and copied from." + (if (r.pagesSkipped > 0) " ${r.pagesSkipped} pages already had words and were left as they were." else ""),
                                ready = out, suggest = PhoneFiles.suggested(src.name, "searchable"))
                        }
                    }, Modifier.fillMaxWidth(), primary = true, enabled = chosen.isNotEmpty() && src.protection != Protection.NeedsPassword)
                }
            }
        }
    }) {
        Hint("Reads the words in scanned pages, so you can search and copy them. Leaf does it on this phone; nothing is sent anywhere.")
        if (ChooseSource(app, s)) {
            survey?.let { v -> Hint(if (v.pagesWithText == 0) "None of the ${v.pages} pages has searchable words yet." else "${v.pagesWithText} of ${v.pages} pages already have searchable words.") }
            SectionTitle("Languages in the file")
            for (l in langs) TickRow(l.name, if (l.bundled) null else "Added by you", l.code in chosen, { on -> if (on) chosen += l.code else chosen -= l.code })
            if (chosen.isEmpty()) Hint("Choose at least one language.")
            SectionTitle("Care")
            ChoiceList(OcrQuality.entries.map { Triple(it, it.label, it.help) }, quality, { quality = it })
            TickRow("Skip pages that already have words", "Faster, and leaves typed pages exactly as they are.", skipText, { skipText = it })
        }
    }
}

/** Reading words on a phone takes about this many times the Windows estimate (measured on the emulator, not the phone yet). */
private const val PHONE_SLOWER = 3

// ---- Convert ----

enum class ConvertWay(val label: String, val help: String) {
    ToPictures("PDF to pictures", "Each page becomes a PNG or JPG picture."),
    FromPictures("Pictures to PDF", "Photos or pictures become the pages of one PDF."),
    ToText("PDF to text", "The words of a PDF as a text, Markdown or web page file."),
    FromWords("Text or web page to PDF", "A text (TXT), Markdown (MD) or web page (HTML) file becomes a PDF."),
    FromComic("Comic book to PDF", "A CBZ file, which is a bundle of page pictures, becomes a PDF."),
}

@Composable
fun ConvertScreen(app: PhoneApp, startWay: ConvertWay = ConvertWay.ToPictures) {
    val s = remember { OneFile(app, app.scope) }
    var way by remember { mutableStateOf(startWay) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var shooting by remember { mutableStateOf<File?>(null) }
    var format by remember { mutableStateOf(PictureFormat.Png) }
    var detail by remember { mutableStateOf(PictureDetail.Normal) }
    var fit by remember { mutableStateOf(PageFit.A4) }
    var textFormat by remember { mutableStateOf(TextFormat.Text) }
    var markers by remember { mutableStateOf(true) }
    val pictures = remember { mutableStateListOf<Pair<String, File>>() }
    var adding by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var other by remember { mutableStateOf<Pair<String, File>?>(null) } // the comic book or words file
    var otherProblem by remember { mutableStateOf<String?>(null) }
    var paper by remember { mutableStateOf(leaf.pdf.BlankPaper.A4) }
    val pickOther = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) app.convertFrom = uri }
    LaunchedEffect(app.convertFrom) {
        val uri = app.convertFrom ?: return@LaunchedEffect
        app.convertFrom = null
        adding = true; otherProblem = null; other = null; s.job.reset()
        scope.launch {
            val name = withContext(Dispatchers.IO) { app.files.nameOf(uri) }; val kind = name.substringAfterLast('.', "").lowercase()
            val kinds = if (way == ConvertWay.FromComic) listOf("cbz", "zip") else leaf.pdf.WordsFile.EXTENSIONS
            if (kind !in kinds) otherProblem = if (way == ConvertWay.FromComic) "$name is not a comic book Leaf can read. Choose a .cbz file." else "$name is not a text, Markdown or web page file. Choose a .txt, .md or .html file."
            else runCatching { withContext(Dispatchers.IO) { app.files.copyIn(uri) } }.onSuccess { other = name to it }.onFailure { otherProblem = "Leaf could not read $name." }
            adding = false
        }
    }
    val keep = rememberKeeper(app, s.job, if (way == ConvertWay.ToText) when (textFormat) { TextFormat.Text -> "text/plain"; TextFormat.Markdown -> "text/markdown"; TextFormat.Web -> "text/html" } else "application/pdf")
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val src = s.source ?: return@rememberLauncherForActivityResult
        if (tree == null) return@rememberLauncherForActivityResult
        s.job.run("Making pictures") { progress, stopped ->
            val dir = File(app.files.runFolder(), "pictures")
            val r = PdfBoxTools.pdfToPictures(src.file, (0 until src.pages).toList(), format, detail, dir, { d, t -> progress(d, t * 2) }, stopped)
            val files = (r.folder.listFiles()?.sortedBy { it.name } ?: emptyList())
            app.files.copyOutToFolder(files, tree) { d, t -> progress(t + d, t * 2) }
            dir.parentFile?.deleteRecursively()
            ToolStage.Done("Made ${files.size} pictures", "They are in ${app.files.folderName(tree)}. ${src.name} is unchanged.")
        }
    }
    val pickPictures = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            val dir = app.files.runFolder()
            for (u in uris) runCatching { withContext(Dispatchers.IO) { app.files.nameOf(u) to app.files.copyIn(u, dir) } }.onSuccess { pictures += it }
            adding = false
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shooting; shooting = null
        if (f == null) return@rememberLauncherForActivityResult
        if (!ok) { f.delete(); return@rememberLauncherForActivityResult }
        scope.launch { if (withContext(Dispatchers.IO) { Photos.upright(f) }) pictures += "Photo ${pictures.size + 1}" to f else f.delete() }
    }
    val ready = when (way) { ConvertWay.FromPictures -> pictures.isNotEmpty() && !adding; ConvertWay.FromWords, ConvertWay.FromComic -> other != null; else -> s.source?.let { it.protection != Protection.NeedsPassword } == true }
    ToolPage("Convert", onBack = { if (!s.job.working) app.backFromTool() }, footer = if (!ready && s.job.stage is ToolStage.Choosing) null else ({
        ToolFooter(s.job, app, onSave = keep) {
            LeafButton(when (way) { ConvertWay.ToPictures -> "Make pictures and choose a folder…"; ConvertWay.FromPictures, ConvertWay.FromWords, ConvertWay.FromComic -> "Make the PDF"; ConvertWay.ToText -> "Save the words" }, {
                when (way) {
                    ConvertWay.ToPictures -> folder.launch(null)
                    ConvertWay.FromPictures -> {
                        val list = pictures.map { it.second }
                        s.job.run("Making the PDF") { progress, stopped ->
                            val out = File(app.files.runFolder(), "pictures.pdf")
                            val n = PdfBoxTools.picturesToPdf(list, fit, out, progress, stopped)
                            ToolStage.Done("Made a PDF of $n ${if (n == 1) "page" else "pages"}", "Your pictures are unchanged.", ready = out, suggest = PhoneFiles.suggested(pictures.first().first, "pictures"))
                        }
                    }
                    ConvertWay.FromWords -> other?.let { (name, file) ->
                        s.job.run("Making the PDF") { progress, stopped ->
                            val out = File(app.files.runFolder(), "words.pdf")
                            val r = PdfBoxTools.wordsToPdf(file, paper, out, progress, stopped)
                            ToolStage.Done("Made a PDF of ${r.pages} ${if (r.pages == 1) "page" else "pages"}",
                                (if (r.missing.isEmpty()) "" else "Leaf's font does not have ${r.missing.take(5).joinToString(" ")}${if (r.missing.size > 5) " and ${r.missing.size - 5} more" else ""}; they show as a question mark. ") + "$name is unchanged.",
                                ready = out, suggest = name.substringBeforeLast('.') + ".pdf")
                        }
                    }
                    ConvertWay.FromComic -> other?.let { (name, file) ->
                        s.job.run("Making the PDF") { progress, stopped ->
                            val dir = app.files.runFolder(); val out = File(app.files.runFolder(), "comic.pdf")
                            try {
                                val n = PdfBoxTools.picturesToPdf(leaf.pdf.Comics.extract(file, dir), PageFit.PictureSize, out, progress, stopped)
                                ToolStage.Done("Made a PDF of $n ${if (n == 1) "page" else "pages"}", "$name is unchanged.", ready = out, suggest = name.substringBeforeLast('.') + ".pdf")
                            } finally { dir.deleteRecursively() }
                        }
                    }
                    ConvertWay.ToText -> {
                        val src = s.source!!
                        s.job.run("Reading the words") { progress, stopped ->
                            val out = File(app.files.runFolder(), "words.${textFormat.extension}")
                            val r = PdfBoxTools.pdfToText(src.file, (0 until src.pages).toList(), textFormat, TextExportOptions(pageMarkers = markers), out, progress, stopped)
                            val scans = r.pagesWithoutText.size
                            ToolStage.Done("Saved ${r.words} words from ${r.pages} pages", if (scans > 0) "$scans ${if (scans == 1) "page is a picture" else "pages are pictures"} of text with no words of ${if (scans == 1) "its" else "their"} own: use Scan to text first to include ${if (scans == 1) "it" else "them"}." else "${src.name} is unchanged.",
                                ready = out, suggest = PhoneFiles.suggested(src.name, "words", textFormat.extension).replace(" (words)", ""))
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), primary = true, enabled = ready)
        }
    })) {
        ChoiceList(ConvertWay.entries.map { Triple(it, it.label, it.help) }, way, { way = it; other = null; otherProblem = null; s.job.reset() })
        when (way) {
            ConvertWay.FromPictures -> {
                pictures.forEachIndexed { i, (name, _) -> FileCard(name, "Page ${i + 1}", actions = { IconBtn(LeafIcons.Close, "Take $name off", { pictures.removeAt(i) }) }) }
                if (adding) Txt("Adding pictures…", Leaf.type.body, Leaf.colors.textMuted)
                LeafButton(if (pictures.isEmpty()) "Scan paper with the camera" else "Scan another page", {
                    val (file, uri) = Photos.newPhoto(ctx); shooting = file
                    try { camera.launch(uri) } catch (e: android.content.ActivityNotFoundException) { shooting = null; app.toast = "This phone has no camera app Leaf can use." }
                }, Modifier.fillMaxWidth(), primary = pictures.isEmpty(), icon = LeafIcons.Image)
                LeafButton(if (pictures.isEmpty()) "Choose pictures" else "Add more pictures", { pickPictures.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/bmp", "image/gif")) }, Modifier.fillMaxWidth(), icon = LeafIcons.FolderOpen)
                if (pictures.isEmpty()) Hint("Lay the page flat in good light and fill the photo with it. Each photo becomes one page.")
                SectionTitle("Page size")
                ChoiceList(PageFit.entries.map { Triple(it, it.label, it.help) }, fit, { fit = it })
            }
            ConvertWay.FromWords, ConvertWay.FromComic -> {
                val comic = way == ConvertWay.FromComic
                otherProblem?.let { ProblemCard("Choose another file", it, onClose = { otherProblem = null }) }
                other?.let { (name, file) -> FileCard(name, sizeLabel(file.length()), actions = { IconBtn(LeafIcons.Close, "Choose another file", { other = null; s.job.reset() }, enabled = !s.job.working) }) }
                    ?: LeafButton(if (comic) "Choose a comic book" else "Choose a file", { pickOther.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), primary = true, icon = LeafIcons.FolderOpen, enabled = !adding)
                if (adding) Txt("Reading the file…", Leaf.type.body, Leaf.colors.textMuted)
                if (comic) Hint("Each picture becomes one page, in reading order.")
                else {
                    Hint("Leaf sets the words, headings and lists on plain pages. Pictures, colours and the design of a web page are left out.")
                    SectionTitle("Page size")
                    ChoiceList(leaf.pdf.BlankPaper.entries.map { Triple(it, it.label, null) }, paper, { paper = it; s.job.reset() })
                }
            }
            else -> if (ChooseSource(app, s)) {
                if (way == ConvertWay.ToPictures) {
                    SectionTitle("Picture type")
                    ChoiceList(PictureFormat.entries.map { Triple(it, it.label, it.help) }, format, { format = it })
                    SectionTitle("Sharpness")
                    ChoiceList(PictureDetail.entries.map { Triple(it, it.label, it.help) }, detail, { detail = it })
                } else {
                    SectionTitle("File type")
                    ChoiceList(TextFormat.entries.map { Triple(it, it.label, it.help.replace("Notepad", "any notes app")) }, textFormat, { textFormat = it; s.job.reset() })
                    TickRow("Mark where each page starts", null, markers, { markers = it })
                }
            }
        }
    }
}
