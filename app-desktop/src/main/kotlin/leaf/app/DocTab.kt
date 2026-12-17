package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import leaf.pdf.PageLink
import leaf.pdf.PdfDocument
import java.io.File

/**
 * Everything that belongs to one open file: the document, where you were in it, its zoom, its page pictures, its Find results.
 * Switching tabs just changes which one the window shows; nothing is shared between tabs except the one background worker
 * (one edit or save at a time across the whole app) and PDFium's single thread.
 */
/** The tools that use the right-hand panel beside the pages. Only one is shown at a time (F075). */
/** One live preview to show: the words for the line [id] on [page]; [token] says which keystroke they came from. */
class DraftRequest(val page: Int, val id: String, val text: String, val token: Int)

enum class ToolPanel(val label: String) { Find("Find"), Notes("Add notes"), Form("Fill in form"), Sign("Sign"), Redact("Redact"), EditText("Edit text"), Picture("Add picture"), Details("Document details"), Sanitise("Remove hidden details"), Flatten("Make part of the page"), Marks("Watermark, header and footer"), Size("Crop and resize pages"), Links("Add or edit links"), Stamps("Stamps"), Erase("Erase text or whiteout"), Images("Pictures on the page"), FormBuild("Build a form"), Certify("Sign with a certificate"), Combine("Combine pages"), ReadBox("Read words in a box"), Compare("Compare with another PDF"), Attach("Attached files"), Summary("Notes summary"), Measure("Snapshot and measure"), Access("Accessibility check"), Speech("Read aloud") }

/** A picture chosen from a file, ready to be placed: a PNG (scaled down if it was huge). */
class ChosenPicture(val png: ByteArray)

class DocTab(val id: Int, val file: File?, val doc: PdfDocument, startZoom: Float) {
    /** Mirrors doc.revision; reading it in composables makes them refresh after an edit, undo or redo. */
    var revision by mutableStateOf(0)
    var zoom by mutableStateOf(startZoom)
    var currentPage by mutableStateOf(0)
    var scrollRequest by mutableStateOf<Int?>(0)
    /** With a scroll request: how far down the page (0..1) to bring into view, so a search hit is visible and not just its page. */
    var scrollFraction by mutableStateOf(0f)
    /** Where the page list was scrolled to when this tab was left, so coming back puts you in the same place. */
    var scrollIndex = 0
    var scrollOffset = 0

    /** Pages chosen on the Organise page (zero-based). */
    var selection by mutableStateOf<Set<Int>>(emptySet())
    /** F042: pages found sideways or upside down (page to clockwise turn), for the document version [uprightFor]; shown until the pages change. */
    var uprightTurns by mutableStateOf<Map<Int, Int>>(emptyMap())
    var uprightFor by mutableStateOf(-1)
    /** The page a Shift-click range starts from. */
    var selectAnchor = 0
    /** The page the arrow keys move from in Organise. */
    var cursor = 0

    val name: String get() = doc.sourceName

    val cache = PageCache(128L * 1024 * 1024)
    /** Links per "revision:page", loaded off the UI thread by the link layer; cleared with [cache]. */
    val linkCache = java.util.concurrent.ConcurrentHashMap<String, List<PageLink>>()

    private val scope = CoroutineScope(SupervisorJob())

    /**
     * Renders pages for this tab's reader and thumbnails, most important first (see [RenderQueue]). A request belongs to the
     * document version in its key ("revision:page:width"); one for an older version than the current one is skipped.
     */
    val renderQueue = RenderQueue<ImageBitmap>(
        scope,
        cached = { cache.get(it) },
        work = { key, index, widthPx ->
            if (key.substringBefore(':').toIntOrNull() != doc.revision) null
            else doc.view.render(index, widthPx).toImageBitmap().also { cache.put(key, it) }
        },
    )

    // ---- The right-hand tool panel (F075): at most one is shown per tab ----
    /** Which panel is shown beside the pages, or null. The five `xOpen` flags below read and write this one value. */
    var panel by mutableStateOf<ToolPanel?>(null)
    /** The tool stays on but its panel is folded away to a slim strip, so the pages get the room. */
    var panelHidden by mutableStateOf(false)
    private fun panelFlag(p: ToolPanel, on: Boolean) {
        if (on) { panel = p; panelHidden = false } else if (panel == p) { panel = null; panelHidden = false }
    }

    // ---- Find in this document (F005), one set of results per tab ----
    var searchOpen: Boolean
        get() = panel == ToolPanel.Find
        set(v) = panelFlag(ToolPanel.Find, v)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<AppState.Hit>>(emptyList())
    /** Hits grouped by page, with each hit's position in [hits], for the highlight layer. */
    var hitsByPage by mutableStateOf<Map<Int, List<Pair<Int, leaf.pdf.TextMatch>>>>(emptyMap())
    var currentHit by mutableStateOf(-1)
    var searching by mutableStateOf(false)
    /** A plain sentence about the result ("No matches", "This PDF has no text...") or null. */
    var searchNote by mutableStateOf<String?>(null)
    /** Counts up each time the search box should grab the keyboard (Ctrl+F). */
    var searchFocusTick by mutableStateOf(0)
    val searchToken = java.util.concurrent.atomic.AtomicInteger()

    // ---- Sign (F033), one set per tab ----
    /** The "Sign" panel is shown beside the pages while true. */
    var signOpen: Boolean
        get() = panel == ToolPanel.Sign
        set(v) = panelFlag(ToolPanel.Sign, v)
    // ---- Add picture (F020), one set per tab; the placed pictures themselves are the same notes the Sign tool places ----
    /** The "Add picture" panel is shown beside the pages while true. */
    var addPictureOpen: Boolean
        get() = panel == ToolPanel.Picture
        set(v) = panelFlag(ToolPanel.Picture, v)
    /** The picture chosen from a file, waiting to be placed on the page, or null. */
    var pictureChosen by mutableStateOf<ChosenPicture?>(null)
    /** A plain sentence about the last choice that did not work, or null. */
    var pictureNote by mutableStateOf<String?>(null)
    /** While cropping the picked picture: the part to keep, in fractions of the picture; null when not cropping. */
    var cropKeep by mutableStateOf<leaf.pdf.PageRect?>(null)
    /** The saved signature chosen to place (its id), or null. */
    var signChosen by mutableStateOf<String?>(null)
    /** Every picture note in the document (read after each change while the Sign panel is open), so a placed signature can be picked up. */
    var pictures by mutableStateOf<List<leaf.pdf.NoteInfo>?>(null)
    /** The placed signature picked on the page (a note id), or null. */
    var pictureSelected by mutableStateOf<String?>(null)
    /** Where a picture is being moved to, drawn until the new page picture shows it. */
    var pictureGhost by mutableStateOf<PictureGhost?>(null)

    /** The document revision a safety copy was last kept for, or -1 when there is none (read and written by the recovery timer). */
    @Volatile var keptRevision = -1

    // ---- Redact (F065), one set per tab ----
    /** The "Redact" panel is shown beside the pages while true. */
    var redactOpen: Boolean
        get() = panel == ToolPanel.Redact
        set(v) = panelFlag(ToolPanel.Redact, v)
    /** Areas marked to be blacked out. Only a copy made from them changes anything; they are not written into this file. */
    val redactMarks = androidx.compose.runtime.mutableStateListOf<RedactMark>()
    /** The document revision the marks were made on; the boxes are only right while it is unchanged. */
    var redactRevision = 0
    var redactFind by mutableStateOf("")
    var redactNote by mutableStateOf<String?>(null)
    var redactKeepText by mutableStateOf(true)
    var redactClear by mutableStateOf(true)
    var redactDone by mutableStateOf<RedactDone?>(null)
    /** (pages done, pages to do) while a redaction runs, else null. */
    var redactProgress by mutableStateOf<Pair<Int, Int>?>(null)

    // ---- Document details (F028), one set per tab ----
    /** The "Document details" panel is shown beside the pages while true. */
    var detailsOpen: Boolean
        get() = panel == ToolPanel.Details
        set(v) = panelFlag(ToolPanel.Details, v)
    /** What the file says about itself, read in the background after each change; null until the first read finishes. */
    var details by mutableStateOf<leaf.pdf.DocProperties?>(null)
    var detailsError by mutableStateOf<String?>(null)
    var detailTitle by mutableStateOf("")
    var detailAuthor by mutableStateOf("")
    var detailSubject by mutableStateOf("")
    var detailKeywords by mutableStateOf("")
    /** True once a box was typed in, so a re-read after another change does not wipe what is being typed. */
    var detailsTyped by mutableStateOf(false)
    /** A plain sentence about the last change ("Details changed. Undo with Ctrl+Z."), or null. */
    var detailsNote by mutableStateOf<String?>(null)

    // ---- Remove hidden details (F066), one set per tab ----
    /** The "Remove hidden details" panel is shown beside the pages while true. */
    var sanitiseOpen: Boolean
        get() = panel == ToolPanel.Sanitise
        set(v) = panelFlag(ToolPanel.Sanitise, v)
    /** What the file holds, read in the background after each change; null until the first read finishes. */
    var sanitiseFound by mutableStateOf<leaf.pdf.SanitiseSurvey?>(null)
    var sanitiseError by mutableStateOf<String?>(null)
    /** The kinds ticked in the panel. */
    var sanitiseChosen by mutableStateOf<Set<leaf.pdf.SanitiseItem>>(leaf.pdf.SanitiseItem.entries.filter { it.onByDefault }.toSet())
    /** What the last "Remove" did, or null. */
    var sanitiseResult by mutableStateOf<leaf.pdf.SanitiseResult?>(null)

    // ---- Make part of the page / flatten (F018), one set per tab ----
    /** The "Make part of the page" panel is shown beside the pages while true. */
    var flattenOpen: Boolean
        get() = panel == ToolPanel.Flatten
        set(v) = panelFlag(ToolPanel.Flatten, v)
    /** What the file holds, read in the background after each change; null until the first read finishes. */
    var flattenFound by mutableStateOf<leaf.pdf.FlattenSurvey?>(null)
    var flattenError by mutableStateOf<String?>(null)
    var flattenNotes by mutableStateOf(true)
    var flattenForms by mutableStateOf(true)
    /** What the last press of the button did, or null. */
    var flattenResult by mutableStateOf<leaf.pdf.FlattenResult?>(null)

    // ---- Watermark, header and footer, page numbers (F024), one set per tab ----
    /** The "Watermark, header and footer" panel is shown beside the pages while true. */
    var marksOpen: Boolean
        get() = panel == ToolPanel.Marks
        set(v) = panelFlag(ToolPanel.Marks, v)
    val marks = MarksForm()
    /** The marks Leaf added, read in the background after each change; null until the first read finishes. */
    var marksFound by mutableStateOf<leaf.pdf.PageMarkSurvey?>(null)
    /** A plain sentence about the last thing done ("Page numbers added to 11 pages..."), or null. */
    var marksNote by mutableStateOf<String?>(null)

    // ---- Stamps (F015), one set per tab ----
    var stampsOpen: Boolean
        get() = panel == ToolPanel.Stamps
        set(v) = panelFlag(ToolPanel.Stamps, v)
    /** The stamp chosen to place: "b:<n>" for the n-th ready-made one, "s:<id>" for one of the person's own, or null. */
    var stampChosen by mutableStateOf<String?>(null)
    /** Put today's date under the words of the next stamp. */
    var stampDate by mutableStateOf(false)
    /** The words and colour typed for a stamp of one's own. */
    var stampWords by mutableStateOf("")
    var stampInk by mutableStateOf(leaf.pdf.NoteColours.pens[4])

    /** True when the file on disk carries a certificate signature: Save must not write over it (that would break the signature). Worked out off the UI thread after the file opens. */
    var signedFile by mutableStateOf(false)
    /** F034: the person agreed to change this signed file (the changes can only be kept with Save a copy). Asked once per tab. */
    var signedEditAgreed by mutableStateOf(false)

    // ---- Read aloud (F007), one set per tab ----
    var speechOpen: Boolean
        get() = panel == ToolPanel.Speech
        set(v) = panelFlag(ToolPanel.Speech, v)
    var speechVoices by mutableStateOf<List<String>?>(null)
    var speechVoice by mutableStateOf<String?>(null)
    /** 0 slow, 1 normal, 2 fast. */
    var speechSpeed by mutableStateOf(1)
    var speechSpeaking by mutableStateOf(false)
    var speechWhat by mutableStateOf<String?>(null)
    var speechNote by mutableStateOf<String?>(null)
    var speechError by mutableStateOf<String?>(null)
    var speechHandle: SpeechHandle? = null

    // ---- Accessibility check (F072), one set per tab ----
    var accessOpen: Boolean
        get() = panel == ToolPanel.Access
        set(v) = panelFlag(ToolPanel.Access, v)
    var accessResults by mutableStateOf<List<leaf.pdf.AccessCheck>?>(null)
    var accessLanguage by mutableStateOf("en")
    var accessNote by mutableStateOf<String?>(null)
    var accessError by mutableStateOf<String?>(null)
    // ---- Tags (F072): the second tab of the Accessibility panel ----
    /** 0: the checks, 1: the list of tags. */
    var accessTab by mutableStateOf(0)
    var tagList by mutableStateOf<List<leaf.pdf.TagNode>?>(null)
    var tagChosen by mutableStateOf<String?>(null)
    var tagAlt by mutableStateOf("")
    var tagLang by mutableStateOf("")
    /** Marking a table: drag a box on the page; then a suggested grid is shown on it. */
    var tableMarking by mutableStateOf(false)
    var tablePage by mutableStateOf(-1)
    var tableArea by mutableStateOf<leaf.pdf.PageRect?>(null)
    var tableGrid by mutableStateOf<leaf.pdf.TableGrid?>(null)
    var tableHeaderRows by mutableStateOf(1)
    var tableHeaderColumns by mutableStateOf(0)

    // ---- Snapshot, magnifier and measure (F008), one set per tab ----
    var measureOpen: Boolean
        get() = panel == ToolPanel.Measure
        set(v) = panelFlag(ToolPanel.Measure, v)
    /** 0 Snapshot, 1 Magnify, 2 Distance, 3 Area. */
    var measureMode by mutableStateOf(0)
    var measureUnit by mutableStateOf(leaf.pdf.MeasureUnit.Millimetres)
    var measureText by mutableStateOf<String?>(null)
    var measureImage by mutableStateOf<java.awt.image.BufferedImage?>(null)
    var measurePage by mutableStateOf(0)
    /** The last drag as page fractions (x1, y1, x2, y2), kept so it stays drawn. */
    var measureDrag by mutableStateOf<List<Float>?>(null)
    var measureNote by mutableStateOf<String?>(null)
    var measureError by mutableStateOf<String?>(null)
    var measureBusy by mutableStateOf(false)
    var measureLimited by mutableStateOf<Boolean?>(null)

    // ---- Notes summary (F017), one set per tab ----
    var summaryOpen: Boolean
        get() = panel == ToolPanel.Summary
        set(v) = panelFlag(ToolPanel.Summary, v)
    var summaryText by mutableStateOf<String?>(null)
    var summaryCount by mutableStateOf(0)
    var summaryNote by mutableStateOf<String?>(null)
    var summaryError by mutableStateOf<String?>(null)

    // ---- Attached files (F016), one set per tab ----
    var attachOpen: Boolean
        get() = panel == ToolPanel.Attach
        set(v) = panelFlag(ToolPanel.Attach, v)
    var attachList by mutableStateOf<List<leaf.pdf.AttachmentInfo>?>(null)
    var attachNote by mutableStateOf<String?>(null)
    var attachError by mutableStateOf<String?>(null)
    var attachLimited by mutableStateOf<Boolean?>(null)

    // ---- Compare with another PDF (F067), one set per tab ----
    var compareOpen: Boolean
        get() = panel == ToolPanel.Compare
        set(v) = panelFlag(ToolPanel.Compare, v)
    var compareOther by mutableStateOf<java.io.File?>(null)
    var compareResult by mutableStateOf<leaf.pdf.ComparisonResult?>(null)
    var compareError by mutableStateOf<String?>(null)

    // ---- Read words in a box (F063), one set per tab ----
    var readBoxOpen: Boolean
        get() = panel == ToolPanel.ReadBox
        set(v) = panelFlag(ToolPanel.ReadBox, v)
    /** The words found in the last box dragged, or null. */
    var boxWords by mutableStateOf<String?>(null)
    /** Where those words came from: "the page's own words" or "reading the picture of the page (OCR)". */
    var boxSource by mutableStateOf<String?>(null)
    var boxPage by mutableStateOf(0)
    var boxRect by mutableStateOf<leaf.pdf.PageRect?>(null)
    var boxReading by mutableStateOf(false)
    var boxNote by mutableStateOf<String?>(null)
    var boxError by mutableStateOf<String?>(null)
    /** True when the file's owner switched off copying; null while that is being found out. */
    var boxLimited by mutableStateOf<Boolean?>(null)

    // ---- Combine pages (F043 several per sheet and booklets, F048 overlay), one set per tab ----
    var combineOpen: Boolean
        get() = panel == ToolPanel.Combine
        set(v) = panelFlag(ToolPanel.Combine, v)
    /** 0 several pages per sheet, 1 booklet, 2 put another PDF over or under these pages. */
    var combinePart by mutableStateOf(0)
    /** Index into [COMBINE_LAYOUTS]. */
    var combineLayout by mutableStateOf(0)
    var combinePaper by mutableStateOf(0)
    var combineBorder by mutableStateOf(true)
    var combineOver by mutableStateOf<java.io.File?>(null)
    var combineBehind by mutableStateOf(false)
    var combineRepeat by mutableStateOf(true)
    var combineOnlyHere by mutableStateOf(false)
    var combineNote by mutableStateOf<String?>(null)
    var combineError by mutableStateOf<String?>(null)

    // ---- Sign with a certificate (F034) and check signatures (F035), one set per tab ----
    var certOpen: Boolean
        get() = panel == ToolPanel.Certify
        set(v) = panelFlag(ToolPanel.Certify, v)
    var certPfx by mutableStateOf<java.io.File?>(null)
    var certPassword by mutableStateOf("")
    /** Who the chosen certificate belongs to, once the password was accepted. */
    var certOwner by mutableStateOf<String?>(null)
    var certReason by mutableStateOf("")
    var certPlace by mutableStateOf("")
    /** 0 = not shown on the page, 1 = a box on a page, 2 = into an empty signature box already in the file ([certField]). */
    var certWhere by mutableStateOf(0)
    /** The empty signature box chosen to sign into (its field name), when [certWhere] is 2. */
    var certField by mutableStateOf<String?>(null)
    /** The file's certificate signature boxes (F034), read with the signatures; null while reading. */
    var signatureBoxes by mutableStateOf<List<leaf.pdf.FormField>?>(null)
    var certBox by mutableStateOf<leaf.pdf.PageRect?>(null)
    var certBoxPage by mutableStateOf(0)
    var certMakeName by mutableStateOf("")
    var certMakePassword by mutableStateOf("")
    var certChecks by mutableStateOf<List<leaf.pdf.SignatureCheck>?>(null)
    var certCheckError by mutableStateOf<String?>(null)
    var certNote by mutableStateOf<String?>(null)
    var certError by mutableStateOf<String?>(null)
    /** The signed copy, once written. */
    var certDone by mutableStateOf<java.io.File?>(null)

    // ---- Build a form (F030), one set per tab ----
    var formBuildOpen: Boolean
        get() = panel == ToolPanel.FormBuild
        set(v) = panelFlag(ToolPanel.FormBuild, v)
    /** The kind of field the next dragged box makes, or null. */
    var buildKind by mutableStateOf<leaf.pdf.FieldKind?>(null)
    var buildName by mutableStateOf("")
    /** A radio button's own choice name. */
    var buildChoice by mutableStateOf("")
    /** The choices of a drop-down or list, one on each line. */
    var buildOptions by mutableStateOf("")
    var buildMultiline by mutableStateOf(false)
    var buildMultiSelect by mutableStateOf(false)
    var buildRequired by mutableStateOf(false)
    var buildDefault by mutableStateOf("")
    /** The field chosen on the page or in the list: its name and which of its places (a radio group has one per button). */
    var buildPicked by mutableStateOf<Pair<String, Int>?>(null)
    /** Places Leaf thinks are meant to be filled in (F031), shown as dashed boxes until they are added or cleared; null before a search. */
    var buildFound by mutableStateOf<List<leaf.pdf.FieldSpec>?>(null)
    var buildFinding by mutableStateOf(false)
    var buildNote by mutableStateOf<String?>(null)
    var buildError by mutableStateOf<String?>(null)
    /** The fields of the page [buildOrderPage] in Tab order. */
    var buildOrder by mutableStateOf<List<String>>(emptyList())
    var buildOrderPage by mutableStateOf(0)

    // ---- Pictures on the page (F021), one set per tab ----
    var imagesOpen: Boolean
        get() = panel == ToolPanel.Images
        set(v) = panelFlag(ToolPanel.Images, v)
    /** The pictures each page draws, read as the page is shown; cleared after every change (their ids only last until then). */
    val imageSpots = androidx.compose.runtime.mutableStateMapOf<Int, List<leaf.pdf.PageImage>>()
    /** The picture chosen on the page: its page and id. */
    var imagePicked by mutableStateOf<Pair<Int, String>?>(null)
    var imageNote by mutableStateOf<String?>(null)
    var imageError by mutableStateOf<String?>(null)
    /** The words read in the chosen picture, and true while they are being read. */
    var imageWords by mutableStateOf<String?>(null)
    var imageReading by mutableStateOf(false)
    /** True when the file's owner turned off copying: pictures cannot be saved or read for words without the owner password. Null until checked. */
    var imageLimited by mutableStateOf<Boolean?>(null)

    // ---- Erase text and whiteout (F022), one set per tab ----
    var eraseOpen: Boolean
        get() = panel == ToolPanel.Erase
        set(v) = panelFlag(ToolPanel.Erase, v)
    /** 0 takes the words out of the page, 1 covers them with a box. */
    var eraseMode by mutableStateOf(0)
    /** Whiteout colour: false matches the paper under the box, true is plain white. */
    var eraseWhite by mutableStateOf(false)
    /** A plain sentence about the last thing done, and the last thing refused. */
    var eraseNote by mutableStateOf<String?>(null)
    var eraseError by mutableStateOf<String?>(null)

    // ---- Add or edit links (F023), one set per tab ----
    var linksOpen: Boolean
        get() = panel == ToolPanel.Links
        set(v) = panelFlag(ToolPanel.Links, v)
    /** The real link boxes of the file, read after each change; null until the first read finishes. */
    var linkSpots by mutableStateOf<List<leaf.pdf.LinkSpot>?>(null)
    /** Where a new or changed link goes: 0 a web or email address, 1 another page. */
    var linkKind by mutableStateOf(0)
    var linkAddress by mutableStateOf("")
    /** The page typed for "another page" (1-based, as people count). */
    var linkPage by mutableStateOf("")
    /** The link chosen in the list or on the page (its id is only good until the next change), or null. */
    var linkPicked by mutableStateOf<String?>(null)
    /** A plain sentence about the last thing done, and the last thing refused. */
    var linkNote by mutableStateOf<String?>(null)
    var linkError by mutableStateOf<String?>(null)

    // ---- Crop and resize pages (F039), one set per tab ----
    /** The "Crop and resize pages" panel is shown beside the pages while true. */
    var sizeOpen: Boolean
        get() = panel == ToolPanel.Size
        set(v) = panelFlag(ToolPanel.Size, v)
    val sizeForm = SizeForm()
    /** The pages (zero-based) whose edges are hidden, read after each change; null until the first read finishes. */
    var sizeFound by mutableStateOf<List<Int>?>(null)
    /** A plain sentence about the last thing done, or null. */
    var sizeNote by mutableStateOf<String?>(null)

    // ---- Edit text (F019), one set per tab ----
    /** The "Edit text" panel is shown beside the pages while true. */
    var editTextOpen: Boolean
        get() = panel == ToolPanel.EditText
        set(v) = panelFlag(ToolPanel.EditText, v)
    /** The lines of text found on each page, read after each change while the panel is open; valid for [runsRevision]. */
    val textRuns = androidx.compose.runtime.mutableStateMapOf<Int, List<leaf.pdf.TextRun>>()
    var runsRevision = -1
    /** The line clicked on the page, or null. */
    var pickedRun by mutableStateOf<leaf.pdf.TextRun?>(null)
    /** What is typed in the panel for the picked line. */
    var editedText by mutableStateOf("")
    /** What Leaf found out about [editedText] (same font, redraw, or not possible); null until the check finishes or while the text is unchanged. */
    var editCheck by mutableStateOf<leaf.pdf.TextEditCheck?>(null)
    /** A plain sentence about the last change ("Line changed. Undo with Ctrl+Z."), or null. */
    var editNote by mutableStateOf<String?>(null)
    /** Counts up each time the text box should grab the keyboard (a line was picked). */
    var editFocusTick by mutableStateOf(0)
    val editToken = java.util.concurrent.atomic.AtomicInteger()
    /** The newest words still to be shown on the page as a live preview; older requests are dropped (see AppState.typeEditedText). */
    val draftWant = java.util.concurrent.atomic.AtomicReference<DraftRequest?>(null)
    /** True while the page shows a live preview that is not kept yet. */
    var draftOn by mutableStateOf(false)
    /** The words the live preview shows now. */
    @Volatile var draftShows: String? = null
    /** The words [editCheck] was worked out for; the button only works when they are the words in the box. */
    @Volatile var editCheckFor: String? = null

    // ---- Fill in form (F029), one set per tab ----
    /** The "Fill in form" panel is shown beside the pages while true. */
    var formOpen: Boolean
        get() = panel == ToolPanel.Form
        set(v) = panelFlag(ToolPanel.Form, v)
    /** Every field of the document, read in the background after each change; null until the first read finishes. */
    var formFields by mutableStateOf<List<leaf.pdf.FormField>?>(null)
    var formError by mutableStateOf<String?>(null)
    /** Tint every field so it is easy to see where to type. Never written into the file. */
    var showFields by mutableStateOf(true)
    var chosenField by mutableStateOf<String?>(null)
    /** The text field being typed, if any. */
    var formEdit by mutableStateOf<FormEdit?>(null)
    /** The dropdown or list whose choices are open, if any (the same shape as [FormEdit]). */
    var formChoice by mutableStateOf<FormEdit?>(null)
    val formPending = mutableStateListOf<PendingField>()
    /** A plain sentence about the last answers file saved or read (F032), or null. */
    var formDataNote by mutableStateOf<String?>(null)

    // ---- Add notes (F011-F014), one set per tab ----
    /** The "Add notes" panel is shown beside the pages while true. */
    var notesOpen: Boolean
        get() = panel == ToolPanel.Notes
        set(v) = panelFlag(ToolPanel.Notes, v)
    /** The tool chosen in the panel, or null when just reading. */
    var noteTool by mutableStateOf<NoteTool?>(null)
    var markerColour by mutableStateOf(leaf.pdf.NoteColours.markers[0])
    var penColour by mutableStateOf(leaf.pdf.NoteColours.pens[3])
    /** Every note in the document, read in the background after each change; null until the first read finishes. */
    var noteList by mutableStateOf<List<leaf.pdf.NoteInfo>?>(null)
    var noteListError by mutableStateOf<String?>(null)
    var noteFilter by mutableStateOf(NoteFilter.All)
    /** Line thickness of the pen and shapes, in points. */
    var penWidth by mutableStateOf(3f)
    var shapeKind by mutableStateOf(leaf.pdf.ShapeKind.Rectangle)
    var fillShape by mutableStateOf(false)
    /**
     * Pen strokes drawn but not yet written into the file. They are written together as ONE undoable step when drawing stops for a
     * moment, the tool changes, or anything else is about to change the document. Counts as unsaved work meanwhile.
     */
    val inkBuffer = androidx.compose.runtime.mutableStateListOf<InkStroke>()
    val inkToken = java.util.concurrent.atomic.AtomicInteger()
    /** The note chosen in the list; it gets an outline on its page. */
    var selectedNote by mutableStateOf<String?>(null)
    /** The comment box that is open (new or existing), or null. */
    var commentEdit by mutableStateOf<CommentEdit?>(null)
    /** The text box being typed (new or existing), or null. */
    var textEdit by mutableStateOf<TextEdit?>(null)
    /** Size of new text, in points: small 10, medium 14, large 20. */
    var textSize by mutableStateOf(14f)
    /** Characters per "revision:page", for selecting text; loaded off the UI thread by the note layer. */
    val charCache = java.util.concurrent.ConcurrentHashMap<String, leaf.pdf.PageChars>()
    /** Notes shown on the pages while the file is being rewritten with them (see [PendingNote]). */
    val pendingNotes = androidx.compose.runtime.mutableStateListOf<PendingNote>()
    /**
     * After an edit that only adds or removes notes, pages keep showing their last picture (from this revision) until the new one is
     * ready, so the page does not blank out for a moment. -1 when not in effect.
     */
    var softFrom by mutableStateOf(-1)

    fun refresh() { revision = doc.revision }

    /** Lets go of this tab's pictures (used when another tab is shown, so many open files do not add up in memory). */
    fun releaseMemory() { cache.clear(); charCache.clear() }

    /** Stops background work for this tab and closes the document. */
    fun close() {
        searchToken.incrementAndGet()
        scope.cancel()
        cache.clear(); linkCache.clear(); charCache.clear()
        doc.close()
    }
}
