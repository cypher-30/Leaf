package leaf.app

import leaf.ui.icons.LeafIcons
import leaf.ui.theme.ThemeChoice
import java.io.File

/** Other words people use for the tools that are not built yet, so a search for "combine" still finds Merge and says so plainly. */
private val TOOL_SYNONYMS = mapOf(
    "Edit text" to listOf("change", "words", "type", "rewrite", "typewriter", "replace"),
    "Add notes" to listOf("highlight", "comment", "annotate", "underline", "draw", "stamp", "markup"),
    "Add picture" to listOf("image", "photo", "logo", "insert", "stamp", "picture", "jpg", "png", "crop"),
    "Fill and sign" to listOf("form", "fill", "type in", "tick", "checkbox", "complete", "application"),
    "Merge" to listOf("combine", "join", "append", "together", "unite"),
    "Split" to listOf("divide", "separate", "extract", "cut", "break"),
    "Convert" to listOf("export", "word", "image", "images", "jpg", "png", "text", "docx", "markdown", "html", "txt"),
    "Compress" to listOf("shrink", "smaller", "reduce", "size", "optimise", "optimize", "email"),
    "Protect" to listOf("password", "lock", "encrypt", "private", "secure"),
    "Scan to text" to listOf("ocr", "scanned", "recognise", "recognize", "searchable"),
)

/**
 * Everything the palette can do right now, in the order it is shown when nothing is typed. What is offered depends on what is open:
 * page tools only with a document, Save only when there is something to save. [onOpen] and [onSaveCopy] show the file pickers.
 */
fun paletteCommands(state: AppState, onOpen: () -> Unit, onSaveCopy: () -> Unit): List<PaletteCommand> {
    val out = ArrayList<PaletteCommand>()
    val doc = state.doc
    val idle = state.busy == null
    val busyNote = if (idle) null else "Leaf is busy. Try again in a moment."

    out += PaletteCommand("open", "Open a PDF", "Choose a PDF file on this PC to read.", LeafIcons.FolderOpen, "Actions", "Ctrl+O",
        listOf("file", "browse", "read", "load"), idle, busyNote) { onOpen() }
    if (doc != null) {
        out += PaletteCommand("find", "Find in this document", "Look for a word or phrase on every page.", LeafIcons.Search, "Actions", "Ctrl+F",
            listOf("search", "locate", "text", "word")) { state.openSearch() }
        out += PaletteCommand("save", "Save", "Save your changes into this file.", LeafIcons.Save, "Actions", "Ctrl+S",
            listOf("keep", "write"), doc.dirty && idle, if (!doc.dirty) "No changes to save." else busyNote) { state.save() }
        out += PaletteCommand("savecopy", "Save a copy", "Keep this file as it is and save your changes as a new file.", LeafIcons.Save, "Actions", "Ctrl+Shift+S",
            listOf("save as", "export", "duplicate", "new file"), idle, busyNote) { onSaveCopy() }
        out += PaletteCommand("undo", "Undo", "Take back your last change.", LeafIcons.Undo, "Actions", "Ctrl+Z",
            listOf("revert", "back"), doc.canUndo && idle, if (!doc.canUndo) "Nothing to undo." else busyNote) { state.undo() }
        out += PaletteCommand("redo", "Redo", "Put back the change you just took back.", LeafIcons.Redo, "Actions", "Ctrl+Y",
            listOf("again", "forward"), doc.canRedo && idle, if (!doc.canRedo) "Nothing to redo." else busyNote) { state.redo() }
        out += PaletteCommand("rotate", "Turn this page right", "Turn the page you are on a quarter turn clockwise.", LeafIcons.RotateRight, "Actions", null,
            listOf("rotate", "sideways", "upside down", "orientation"), idle, busyNote) { state.rotate() }
        out += PaletteCommand("delete", "Delete this page", "Remove the page you are on. You can undo it.", LeafIcons.Delete, "Actions", null,
            listOf("remove", "discard", "erase"), doc.view.pageCount > 1 && idle, if (doc.view.pageCount <= 1) "A PDF needs at least one page." else busyNote) { state.deletePage() }
        out += PaletteCommand("zoomin", "Zoom in", "Make the pages bigger.", LeafIcons.ZoomIn, "Actions", "Ctrl+scroll up",
            listOf("bigger", "larger", "magnify", "enlarge")) { state.zoom = (state.zoom * 1.2f).coerceAtMost(5f) }
        out += PaletteCommand("zoomout", "Zoom out", "Make the pages smaller.", LeafIcons.ZoomOut, "Actions", "Ctrl+scroll down",
            listOf("smaller", "shrink", "reduce")) { state.zoom = (state.zoom / 1.2f).coerceAtLeast(0.25f) }
        out += PaletteCommand("fit", "Fit page to width", "Make the page exactly as wide as the window.", LeafIcons.ZoomIn, "Actions", null,
            listOf("reset", "zoom", "100")) { state.zoom = 1f }
        out += PaletteCommand("home", "Back to Home", "Go to the Home screen. Your files stay open in their tabs.", LeafIcons.ArrowBack, "Actions", null,
            listOf("start", "main", "tasks")) { state.showHome() }
        out += PaletteCommand("closetab", "Close this tab", "Close this file. If it has unsaved changes Leaf asks first.", LeafIcons.Close, "Actions", "Ctrl+W",
            listOf("close", "file", "shut", "quit"), idle, busyNote) { state.closeActiveTab() }
    }
    if (state.tabs.size > 1) {
        out += PaletteCommand("nexttab", "Next tab", "Show the next open file.", LeafIcons.ChevronRight, "Open files", "Ctrl+Tab", listOf("switch", "forward")) { state.cycleTab(1) }
        out += PaletteCommand("prevtab", "Previous tab", "Show the previous open file.", LeafIcons.ArrowBack, "Open files", "Ctrl+Shift+Tab", listOf("switch", "back")) { state.cycleTab(-1) }
    }
    for (t in state.tabs.filter { it.id != state.activeId }) {
        out += PaletteCommand("tab-${t.id}", "Switch to ${t.name}", if (t.doc.dirty) "Has changes that are not saved." else "Show this open file.", LeafIcons.PictureAsPdf, "Open files", null,
            listOf("tab", "open", "show")) { state.show(t) }
    }
    for (t in ThemeChoice.entries) {
        val (title, desc, syn) = when (t) {
            ThemeChoice.Light -> Triple("Use light colours", "Light background with dark text.", listOf("theme", "day", "bright", "white"))
            ThemeChoice.Dark -> Triple("Use dark colours", "Dark background, easier on the eyes at night.", listOf("theme", "night", "black"))
            ThemeChoice.System -> Triple("Match Windows colours", "Follow the light or dark setting of Windows.", listOf("theme", "automatic", "system", "default"))
        }
        out += PaletteCommand("theme-$t", title, desc, if (t == ThemeChoice.Dark) LeafIcons.DarkMode else LeafIcons.LightMode, "Settings", null, syn,
            state.themeChoice != t, "Already in use.") { state.themeChoice = t }
    }
    out += PaletteCommand("settings", "Open settings", "Colours, motion, page size, shortcuts and privacy.", LeafIcons.Settings, "Settings", "Ctrl+,",
        listOf("preferences", "options", "configure", "language", "privacy", "shortcuts", "keyboard")) { state.settingsOpen = true }
    out += PaletteCommand("defaultpdf", "Make Leaf open PDFs", "Add Leaf to the programs Windows offers for PDF files, then open Windows' page where you press Set default.", LeafIcons.Settings, "Settings", null,
        listOf("default", "default app", "open with", "pdf app", "file association", "double-click", "associate", "set default"), idle, busyNote) { state.settingsOpen = true; state.makePdfApp() }
    out += PaletteCommand("motion", if (state.reduceMotion) "Allow animation" else "Reduce motion", if (state.reduceMotion) "Turn animation back on." else "Turn off animation, such as the start-up logo.", LeafIcons.Settings, "Settings", null,
        listOf("animation", "animations", "accessibility", "still", "calm", "splash")) { state.reduceMotion = !state.reduceMotion }
    if (state.recentList.isNotEmpty()) {
        out += PaletteCommand("clear-recent", "Clear recent files", "Forget the list of recent files and their pictures. Your files are not touched.", LeafIcons.Delete, "Settings", null,
            listOf("history", "privacy", "forget", "remove", "erase")) { state.clearRecent() }
    }
    for (e in state.recentList.take(8)) {
        val f = File(e.path)
        out += PaletteCommand("recent-${e.path}", f.name, f.parentFile?.name?.let { "Recent file in $it" } ?: "Recent file", LeafIcons.PictureAsPdf, "Recent files", null,
            listOf("recent", "file"), idle, busyNote) { state.openRecent(e) }
    }
    out += PaletteCommand("organise", "Organise pages", "See every page as a picture, then move, turn, copy, delete or add pages.", LeafIcons.GridView, "Tools", null,
        listOf("pages", "reorder", "rearrange", "arrange", "reverse", "duplicate", "extract", "insert", "blank", "grid", "thumbnails", "sort"), idle, busyNote) { if (!state.openOrganise()) onOpen() }
    out += PaletteCommand("edittext", "Edit text", "Click a line of text on the page and change its words. Leaf says how it will make the change before it does.", LeafIcons.Title, "Tools", null,
        TOOL_SYNONYMS["Edit text"].orEmpty() + listOf("edit", "text", "correct", "typo", "fix"), idle, busyNote) { if (!state.openEditText()) onOpen() }
    out += PaletteCommand("notes", "Add notes", "Highlight, underline and strike out words on the page. Comments, drawing and text boxes are coming.", LeafIcons.Highlighter, "Tools", null,
        TOOL_SYNONYMS["Add notes"].orEmpty() + listOf("note", "marker", "strikethrough", "strike", "mark up"), idle, busyNote) { if (!state.openNotes()) onOpen() }
    out += PaletteCommand("form", "Fill in form", "Type into form fields, tick boxes and choose answers. Fields are tinted so you can see where to type.", LeafIcons.Edit, "Tools", null,
        TOOL_SYNONYMS["Fill and sign"].orEmpty(), idle, busyNote) { if (!state.openForm()) onOpen() }
    out += PaletteCommand("addpicture", "Add picture", "Put a picture from a file on a page, then move, resize, turn or crop it.", LeafIcons.Image, "Tools", null,
        TOOL_SYNONYMS["Add picture"].orEmpty() + listOf("add image", "insert picture", "insert image"), idle, busyNote) { if (!state.openAddPicture()) onOpen() }
    out += PaletteCommand("details", "Document details", "See and change the title, author, subject and keywords, and see the page size, file size and PDF version.", LeafIcons.InfoOutline, "Tools", null,
        listOf("properties", "metadata", "info", "information", "author", "title", "keywords", "subject", "page size", "file size", "version"), idle, busyNote) { if (!state.openDetails()) onOpen() }
    out += PaletteCommand("sanitise", "Remove hidden details", "Find and remove what a PDF keeps out of sight: author details, scripts, attached files, hidden layers.", LeafIcons.Redact, "Tools", null,
        listOf("sanitise", "sanitize", "clean", "scrub", "metadata", "privacy", "javascript", "scripts", "attachments", "hidden", "layers", "remove metadata", "strip", "anonymise", "anonymize"), idle, busyNote) { if (!state.openSanitise()) onOpen() }
    out += PaletteCommand("flatten", "Make part of the page", "Turn notes and form answers into part of the page so nobody can move, change or delete them.", LeafIcons.Stamp, "Tools", null,
        listOf("flatten", "burn in", "lock", "lock form", "merge notes", "print to pdf", "fix", "permanent", "stamp"), idle, busyNote) { if (!state.openFlatten()) onOpen() }
    out += PaletteCommand("marks", "Watermark, header and footer", "Put a watermark, words at the top or bottom, or page numbers on many pages at once. You can take them off again.", LeafIcons.Stamp, "Tools", null,
        listOf("watermark", "header", "footer", "page numbers", "number pages", "bates", "draft", "confidential", "stamp", "date on every page", "paginate"), idle, busyNote) { if (!state.openMarks()) onOpen() }
    out += PaletteCommand("cropresize", "Crop and resize pages", "Cut away the edges of pages, or change the paper size (A4, Letter and others). Cropping can be undone even after saving.", LeafIcons.Crop, "Tools", null,
        listOf("crop", "trim", "margins", "resize", "page size", "paper size", "a4", "letter", "a5", "a3", "legal", "cut", "white space", "scale", "shrink"), idle, busyNote) { if (!state.openSize()) onOpen() }
    out += PaletteCommand("stamps", "Stamps", "Put a stamp such as Approved, Draft or Paid on a page, with the date if you like. Make stamps of your own with your own words.", LeafIcons.Stamp, "Tools", null,
        listOf("stamp", "stamps", "approved", "draft", "confidential", "paid", "received", "date stamp", "rubber stamp", "reviewed", "void", "final"), idle, busyNote) { if (!state.openStamps()) onOpen() }
    out += PaletteCommand("links", "Add or edit links", "Make words or a picture open a web address, an email or another page. Change where a link goes, or take one off.", LeafIcons.Link, "Tools", null,
        listOf("link", "links", "hyperlink", "url", "web address", "email link", "jump to page", "clickable", "anchor", "edit link", "remove link"), idle, busyNote) { if (!state.openLinks()) onOpen() }
    out += PaletteCommand("erase", "Erase text or whiteout", "Take words out of a page, or cover part of a page with a plain box. Drag a box over what you want gone.", LeafIcons.Eraser, "Tools", null,
        listOf("erase", "eraser", "delete text", "remove text", "rub out", "whiteout", "white out", "correction", "blank out", "cover", "hide text", "tipp-ex"), idle, busyNote) { if (!state.openErase()) onOpen() }
    out += PaletteCommand("images", "Pictures on the page", "See the pictures on a page. Save one as a file, swap it for another picture, take it off, or read the words in it.", LeafIcons.Image, "Tools", null,
        listOf("image", "images", "picture", "pictures", "photo", "extract image", "save image", "replace image", "swap picture", "remove image", "delete image", "ocr image", "text in picture"), idle, busyNote) { if (!state.openImages()) onOpen() }
    out += PaletteCommand("pdfa", "Archive copy (PDF/A) and fast web copy", "Make a PDF/A copy for long-term keeping, or a fast web view copy for a website. The original is not changed.", LeafIcons.Compress, "Tools", null,
        listOf("pdf/a", "archive", "pdfa", "long term", "linearize", "linearise", "fast web view", "optimize for web", "optimise"), idle, busyNote) { state.openCompress() }
    out += PaletteCommand("repair", "Repair a damaged PDF", "Try to rebuild a PDF that will not open or has pages missing, into a clean copy. The original is not changed.", LeafIcons.Subject, "Tools", null,
        listOf("fix pdf", "corrupt pdf", "broken pdf", "recover pdf", "cannot open pdf", "damaged file", "rebuild"), idle, busyNote) { state.openCompress() }
    out += PaletteCommand("readaloud", "Read aloud", "Have this page, or the rest of the file, read out loud by a voice already on your computer. Works offline.", LeafIcons.Subject, "Tools", null,
        listOf("text to speech", "speak", "listen", "narrate", "tts", "read to me", "voice"), idle, busyNote) { if (!state.openSpeech()) onOpen() }
    out += PaletteCommand("accessibility", "Accessibility check", "See whether people who use a screen reader can read this PDF: tags, language, title, text, pictures and form fields. Fixes a few things for you.", LeafIcons.Subject, "Tools", null,
        listOf("accessible", "screen reader", "pdf/ua", "alt text", "tagged pdf", "wcag", "language of document"), idle, busyNote) { if (!state.openAccess()) onOpen() }
    out += PaletteCommand("tags", "Tags for screen readers", "Add tags to a file that has none, see them in reading order, describe pictures, mark tables and fix what is wrong, so the file meets PDF/UA.", LeafIcons.Subject, "Tools", null,
        listOf("tags", "tag pdf", "auto tag", "pdf/ua", "alt text", "describe picture", "reading order", "structure", "mark table", "accessible pdf", "screen reader"), idle, busyNote) { if (!state.openAccess()) onOpen() else state.showTags() }
    out += PaletteCommand("measure", "Snapshot, magnifier and measure", "Drag on a page to copy a picture of that part, zoom in on it, or measure a distance or an area in millimetres, centimetres, inches or points.", LeafIcons.Subject, "Tools", null,
        listOf("snapshot", "screenshot", "magnifier", "magnify", "zoom in on area", "measure distance", "measure area", "ruler", "copy as image", "crop to image"), idle, busyNote) { if (!state.openMeasure()) onOpen() }
    out += PaletteCommand("notessummary", "Notes summary", "List every comment and highlight in this PDF by page, to copy or save as a text file.", LeafIcons.Subject, "Tools", null,
        listOf("comment summary", "export comments", "list comments", "export notes", "annotations list", "review comments", "summarize annotations"), idle, busyNote) { if (!state.openSummary()) onOpen() }
    out += PaletteCommand("attachments", "Attached files", "See the files carried inside this PDF, save them out, attach another file or take one out.", LeafIcons.Subject, "Tools", null,
        listOf("attach file", "embedded files", "attachments", "paperclip", "add file to pdf", "extract attachment"), idle, busyNote) { if (!state.openAttach()) onOpen() }
    out += PaletteCommand("beside", "Show two files side by side", "Show another open PDF next to this one, to read both at once. It can scroll together with this one.", LeafIcons.SwapHoriz, "View", null,
        listOf("side by side", "split view", "split screen", "two documents", "compare view", "parallel", "dual view", "beside"), idle, busyNote) { if (!state.showBesideNext()) onOpen() }
    out += PaletteCommand("compare", "Compare with another PDF", "Choose a second PDF and see which pages and words are different. Neither file changes.", LeafIcons.Subject, "Tools", null,
        listOf("diff", "compare documents", "what changed", "differences", "compare versions", "spot the difference"), idle, busyNote) { if (!state.openCompare()) onOpen() }
    out += PaletteCommand("readbox", "Read words in a box", "Drag a box over words on a page and Leaf gives you the words to copy. Works on scans and pictures of text too (it reads the picture).", LeafIcons.Subject, "Tools", null,
        listOf("ocr region", "copy text from image", "read text", "grab text", "extract text from area", "snip text", "text from picture", "copy words", "select area ocr"), idle, busyNote) { if (!state.openReadBox()) onOpen() }
    out += PaletteCommand("combine", "Several pages per sheet, booklet, overlay", "Put 2, 4, 6 or 9 pages on each sheet, order pages for a folded booklet, or put another PDF on top of or behind these pages (for letterheads and stamps).", LeafIcons.GridView, "Tools", null,
        listOf("n-up", "nup", "pages per sheet", "2 up", "4 up", "booklet", "imposition", "overlay", "letterhead", "background pdf", "put pdf on top", "handout", "thumbnails sheet"), idle, busyNote) { if (!state.openCombine()) onOpen() }
    out += PaletteCommand("certify", "Sign with a certificate", "Sign the file with a certificate so anyone can check who signed it and that nothing changed afterwards. Also checks the signatures a file already has.", LeafIcons.Edit, "Tools", null,
        listOf("certificate", "digital signature", "sign certificate", "pfx", "p12", "verify signature", "check signature", "signed", "who signed", "signature valid"), idle, busyNote) { if (!state.openCert()) onOpen() }
    out += PaletteCommand("formbuild", "Build a form", "Add fill-in boxes to a page: text lines, tick boxes, radio buttons, drop-down lists. Then anyone can fill the form in.", LeafIcons.TextBox, "Tools", null,
        listOf("form", "build form", "create form", "form field", "text field", "check box", "tick box", "radio button", "drop-down", "dropdown", "combo", "fillable", "tab order", "add field"), idle, busyNote) { if (!state.openFormBuild()) onOpen() }
    out += PaletteCommand("pagenumbers", "Add page numbers", "Number the pages: choose where, how it reads and which pages.", LeafIcons.Stamp, "Tools", null,
        listOf("number", "numbers", "pages", "page number", "paginate", "numbering"), idle, busyNote) { if (!state.openMarks(2)) onOpen() }
    out += PaletteCommand("sign", "Sign a PDF", "Draw, type or choose a picture of your signature, then place it on the page.", LeafIcons.Signature, "Tools", null,
        listOf("signature", "sign", "initial", "autograph", "my name"), idle, busyNote) { if (!state.openSign()) onOpen() }
    if (doc != null) {
        out += PaletteCommand("reading", if (state.readingView) "Leave reading view" else "Reading view", "Hide the side panels and tools so the pages fill the window, like a PDF opened in a browser. Press Esc to come back.", LeafIcons.MenuBook, "Actions", "Ctrl+Shift+R",
            listOf("read", "reader", "focus", "distraction", "big", "bigger", "clean", "panels", "hide", "collapse", "sidebar"), true, null) { state.toggleReadingView() }
        out += PaletteCommand("pagelist", if (state.pagesPanelHidden) "Show the page list" else "Hide the page list", "Fold the pages and contents list on the left away, or bring it back.", LeafIcons.GridView, "Actions", null,
            listOf("pages", "thumbnails", "contents", "sidebar", "collapse", "panel"), true, null) { state.pagesPanelHidden = !state.pagesPanelHidden }
        out += PaletteCommand("fullscreen", "Full screen", "Hide everything except the pages. Press Esc or F11 to come back.", LeafIcons.Fullscreen, "Actions", "F11",
            listOf("full screen", "fullscreen", "present", "presentation", "maximise", "reading mode"), true, null) { state.toggleFullscreen() }
        PageLayout.entries.forEach { l ->
            out += PaletteCommand("layout-${l.name}", "Show pages: ${l.label}", l.help, LeafIcons.PageLayout, "Actions", null,
                listOf("layout", "page layout", "view", "spread", "facing", "book", "single", "two pages", "continuous"), true, null) { state.chooseLayout(l) }
        }
    }
    if (doc != null) out += PaletteCommand("print", "Print", "Send pages to a printer: choose the pages, copies and paper size.", LeafIcons.Print, "Actions", "Ctrl+P",
        listOf("print", "printer", "paper", "copies", "pdf printer"), idle, busyNote) { state.openPrint() }
    out += PaletteCommand("batch", "Batch", "Do the same thing to many PDFs in one go: make them smaller, scan to text, add or remove a password, or turn pages into pictures.", LeafIcons.GridView, "Tools", null,
        listOf("batch", "many", "all files", "bulk", "folder", "several", "multiple", "queue"), idle, busyNote) { state.openBatch() }
    out += PaletteCommand("redact", "Redact", "Black out private details for good: drag boxes over them or find words, then make a copy where they are really gone.", LeafIcons.Redact, "Tools", null,
        listOf("redact", "black out", "blackout", "hide", "censor", "private", "confidential", "remove text", "obscure"), idle, busyNote) { if (!state.openRedact()) onOpen() }
    out += PaletteCommand("protect", "Protect", "Add a password to a PDF, limit what people can do with it, or remove a password you know.", LeafIcons.Lock, "Tools", null,
        TOOL_SYNONYMS["Protect"].orEmpty() + listOf("add password", "remove password", "unlock", "encrypt", "decrypt", "password protect"), idle, busyNote) { state.openProtect() }
    out += PaletteCommand("convert", "Convert", "Save PDF pages as PNG or JPG pictures, or put pictures together into a PDF.", LeafIcons.SwapHoriz, "Tools", null,
        TOOL_SYNONYMS["Convert"].orEmpty() + listOf("pdf to jpg", "pdf to png", "images to pdf", "pictures to pdf", "photo to pdf", "jpg to pdf"), idle, busyNote) { state.openConvert() }
    out += PaletteCommand("officetopdf", "Office and other files to PDF", "Turn a Word, Excel, PowerPoint, web page, text, XPS, DjVu or e-book file into a PDF.", LeafIcons.PictureAsPdf, "Tools", null,
        listOf("word to pdf", "docx to pdf", "excel to pdf", "powerpoint to pdf", "html to pdf", "txt to pdf", "xps to pdf", "djvu to pdf", "epub to pdf", "ebook to pdf", "convert document"), idle, busyNote) { state.openConvert(3) }
    out += PaletteCommand("scan", "Scan paper to PDF", "Scan pages with your scanner through Windows and put them together into a PDF.", LeafIcons.Image, "Tools", null,
        listOf("scanner", "scan", "scan page", "scan document", "paper to pdf", "wia", "scan to pdf"), idle, busyNote) { state.openScan() }
    out += PaletteCommand("totext", "Save the words as text, Markdown or a web page", "Save the words of a PDF as a .txt, .md or .html file you can edit or paste. The PDF is not changed.", LeafIcons.Subject, "Tools", null,
        listOf("pdf to text", "pdf to txt", "pdf to markdown", "pdf to html", "export text", "extract text", "save text", "copy all text", "markdown", "html", "txt", "web page", "words"), idle, busyNote) { state.openConvert(2) }
    out += PaletteCommand("ocr", "Scan to text", "Read the words on scanned pages and make a copy you can search and copy text from. It all happens on this PC.", LeafIcons.Subject, "Tools", null,
        TOOL_SYNONYMS["Scan to text"].orEmpty() + listOf("ocr", "read scan", "make searchable", "text from picture"), idle, busyNote) { state.openOcr() }
    out += PaletteCommand("compress", "Compress a PDF", "Make a smaller copy of a PDF, for example to send by email. The original is not changed.", LeafIcons.Compress, "Tools", null,
        TOOL_SYNONYMS["Compress"].orEmpty() + listOf("smaller", "shrink", "reduce size", "email"), idle, busyNote) { state.openCompress() }
    out += PaletteCommand("merge", "Merge PDFs", "Join several PDFs into one new file. The originals are not changed.", LeafIcons.CallMerge, "Tools", null,
        TOOL_SYNONYMS["Merge"].orEmpty() + listOf("merge", "concatenate", "combine files"), idle, busyNote) { state.openMerge() }
    out += PaletteCommand("split", "Split a PDF", "Break one PDF into several smaller files. The original is not changed.", LeafIcons.CallSplit, "Tools", null,
        TOOL_SYNONYMS["Split"].orEmpty() + listOf("split", "separate", "extract pages", "odd even", "split by bookmark", "split chapters", "chapters", "split by size", "email size", "too big to email", "MB", "smaller files"), idle, busyNote) { state.openSplit() }
    out += PaletteCommand("newblank-a4", "New blank PDF (A4)", "Make a new PDF with one empty A4 page, saved in your Documents folder. Add more pages later in Organise pages.", LeafIcons.Add, "Tools", null,
        listOf("new pdf", "blank pdf", "empty pdf", "create pdf", "blank page", "new document", "a4"), idle, busyNote) { state.newBlankPdf(leaf.pdf.BlankPaper.A4) }
    out += PaletteCommand("newblank-letter", "New blank PDF (US Letter)", "Make a new PDF with one empty US Letter page, saved in your Documents folder. Add more pages later in Organise pages.", LeafIcons.Add, "Tools", null,
        listOf("new pdf", "blank pdf", "empty pdf", "create pdf", "blank page", "new document", "letter", "us letter"), idle, busyNote) { state.newBlankPdf(leaf.pdf.BlankPaper.Letter) }
    out += PaletteCommand("clipboard-pdf", "PDF from the picture on the clipboard", "Turn a screenshot or copied picture into a one-page PDF, saved in your Documents folder.", LeafIcons.PictureAsPdf, "Tools", null,
        listOf("clipboard", "paste", "screenshot", "screen shot", "picture to pdf", "image to pdf", "paste picture"), idle, busyNote) { state.pdfFromClipboard() }
    for (t in HOME_TASKS.filter { !it.live }) {
        out += PaletteCommand("tool-${t.title}", t.title, t.description, t.icon, "Not in Leaf yet", null, TOOL_SYNONYMS[t.title].orEmpty(), false, "Not in Leaf yet.")
    }
    return out
}

/** "Go to page 12" when the query is a page number inside the open document, else null. */
fun pageJumpCommand(state: AppState, query: String): PaletteCommand? {
    val doc = state.doc ?: return null
    val n = parsePageJump(query) ?: return null
    val count = doc.view.pageCount
    return if (n in 1..count) PaletteCommand("page-$n", "Go to page $n", "Jump to page $n of $count.", LeafIcons.ChevronRight, "Pages", null) { state.goToPage(n - 1) }
    else PaletteCommand("page-$n", "Go to page $n", "Jump to page $n.", LeafIcons.ChevronRight, "Pages", null, available = false, note = "This document has $count pages.")
}
