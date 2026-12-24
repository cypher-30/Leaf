package leaf.phone

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import leaf.ui.theme.LeafTouch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteColours
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.pdf.ShapeKind
import leaf.pdf.nearestChar
import leaf.pdf.selectionRects
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** The phone's tools for changing a page. [hint] is shown while the tool is chosen and says what a finger does. [taps]: a tap places something. */
enum class PhoneTool(val label: String, val icon: ImageVector, val hint: String, val markup: MarkupKind? = null, val taps: Boolean = false) {
    Highlight("Highlight", LeafIcons.Highlighter, "Drag across words to highlight them. Two fingers move the page.", MarkupKind.Highlight),
    Underline("Underline", LeafIcons.FormatUnderlined, "Drag across words to underline them. Two fingers move the page.", MarkupKind.Underline),
    Strike("Strike out", LeafIcons.Strikethrough, "Drag across words to cross them out. Two fingers move the page.", MarkupKind.Strike),
    Draw("Draw", LeafIcons.Draw, "Draw with one finger. Your lines are kept when you pause. Two fingers move the page."),
    Shapes("Shapes", LeafIcons.Shapes, "Drag to draw the shape. Two fingers move the page."),
    Comment("Comment", LeafIcons.ChatBubble, "Tap the page where the comment belongs.", taps = true),
    TextBox("Text box", LeafIcons.TextBox, "Tap the page where the words go.", taps = true),
    Stamp("Stamp", LeafIcons.Stamp, "Tap the page where the stamp goes.", taps = true),
    Sign("Sign", LeafIcons.Signature, "Choose how to sign.", taps = true),
    Picture("Picture", LeafIcons.Image, "Tap the page where the picture goes.", taps = true),
    EditText("Edit text", LeafIcons.Title, "Tap a line of the page's own words to change it.", taps = true),
    Erase("Erase", LeafIcons.Eraser, "Drag over what should go. Undo brings it back."),
    Link("Link", LeafIcons.Link, "Drag over the words that should open a web page or another page."),
    BlackOut("Black out", LeafIcons.Redact, "Drag over what must go for good. Nothing changes until you press Black out."),
    /** Started from More > Form fields, not shown in the bar's groups (a form is built rarely; the bar stays at six tools a group). */
    Field("Form field", LeafIcons.Edit, "Tap the page where the new field goes, or a field to move it.", taps = true),
    /** Started from More > Measure; nothing in the file changes. */
    Measure("Measure", LeafIcons.LineShape, "Drag across the page to measure. Nothing in the file changes."),
    /** Started from More > Read words in an area; nothing in the file changes. */
    ReadWords("Read words", LeafIcons.Subject, "Drag a box over the words you want, on a scan too. Nothing in the file changes.");

    /** The group the tool sits in on the phone's tool bar (each group fits across the screen). */
    val group: ToolGroup get() = ToolGroup.entries.firstOrNull { this in it.tools } ?: if (this == Measure || this == ReadWords) ToolGroup.Mark else ToolGroup.Add

    /** Tools that put down a picture the person chooses or makes first. */
    val picks get() = this == Stamp || this == Sign || this == Picture
}

/** The tool bar's three groups: marking what is there, adding something new, and changing the page's own content. */
enum class ToolGroup(val label: String) {
    Mark("Mark"), Add("Add"), Change("Change");
    val tools: List<PhoneTool> get() = when (this) {
        Mark -> listOf(PhoneTool.Highlight, PhoneTool.Underline, PhoneTool.Strike, PhoneTool.Draw, PhoneTool.Shapes)
        Add -> listOf(PhoneTool.Comment, PhoneTool.TextBox, PhoneTool.Stamp, PhoneTool.Sign, PhoneTool.Picture, PhoneTool.Link)
        Change -> listOf(PhoneTool.EditText, PhoneTool.Erase, PhoneTool.BlackOut)
    }
}

/** A picture ready to be put down with a tap: [png], what it is ([label]: Stamp or Picture), its width over height, and how wide it lands. */
class Ready(val png: ByteArray, val label: String, val aspect: Float, val widthFrac: Float)

/** Where a new comment or text box goes, while its words are typed. */
class Placing(val tool: PhoneTool, val page: Int, val at: PagePoint)

/**
 * What a finger is doing with the chosen tool right now, drawn over the page until it becomes a note. One per open file.
 * Page points are fractions of the page (0..1 across and down).
 */
class ToolState(private val app: PhoneApp, private val file: OpenFile) {
    private var chosen by mutableStateOf<PhoneTool?>(null)
    /** The tool in use; changing it keeps any lines just drawn and drops a half-made mark. */
    var tool: PhoneTool?
        get() = chosen
        set(v) { if (chosen != v) { flushInk(); ready = null }; chosen = v; v?.let { group = it.group; if (it != PhoneTool.Sign) spot = null }; clear(); choosing = v?.picks == true }
    /** The picture the next tap puts down (Stamp, Sign and Picture tools), and whether its chooser is open. */
    var ready by mutableStateOf<Ready?>(null)
    var choosing by mutableStateOf(false)
    /** The empty spot of the page last tapped while editing (page, across, down), marked on the page: a signature lands there. */
    var spot by mutableStateOf<Triple<Int, Float, Float>?>(null)
    /** Finding out what the last tap was on; [spot] is known when it ends. */
    var looking: kotlinx.coroutines.Job? = null
    /** The signature being drawn or placed (Signing.kt). */
    val sign = SignState(app, file, this)
    /** The group shown in the tool bar; choosing a tool shows its group. */
    var group by mutableStateOf(ToolGroup.Mark)
    /** Colour of pens, shapes and words (0xRRGGBB), and of highlights. Document colours, the same choices as on Windows. */
    var pen by mutableStateOf(NoteColours.pens[3])
    var marker by mutableStateOf(NoteColours.markers[0])
    var shape by mutableStateOf(ShapeKind.Rectangle)
    /** The page the finger is on, what it has marked (highlight tools), its line so far (draw) and the shape's corners. */
    var page by mutableStateOf(-1); private set
    var marked by mutableStateOf<List<PageRect>>(emptyList()); private set
    var stroke by mutableStateOf<List<PagePoint>>(emptyList()); private set
    /** Lines drawn but not yet kept as a note (kept together after a pause), and their page. */
    var inkPage by mutableStateOf(-1); private set
    var strokes by mutableStateOf<List<List<PagePoint>>>(emptyList()); private set
    var from by mutableStateOf<PagePoint?>(null); private set
    var to by mutableStateOf<PagePoint?>(null); private set
    /** A comment or text box being typed. */
    var placing by mutableStateOf<Placing?>(null)
    /** Areas chosen to black out (redact), kept until they are blacked out into a new copy or cleared. */
    val blackBoxes = androidx.compose.runtime.mutableStateListOf<leaf.pdf.RedactBox>()
    /** The person pressed Black out: the question and the run are shown (BlackOut.kt). */
    var blackOutAsked by mutableStateOf(false)
    /** Erase: take the page's own words out (true), or cover the area with the paper's colour (false: the words stay in the file). */
    var eraseWords by mutableStateOf(true)
    /** Measure: a straight distance (false) or a box's width, height and area (true), in [measureUnit]; the last thing measured stays shown. */
    var measureArea by mutableStateOf(false)
    var measureUnit by mutableStateOf(if (java.util.Locale.getDefault().country in setOf("US", "LR", "MM")) leaf.pdf.MeasureUnit.Inches else leaf.pdf.MeasureUnit.Millimetres)
    var measured by mutableStateOf<Triple<Int, PagePoint, PagePoint>?>(null)
    /** What [measured] comes to on paper, in words. */
    val measureText: String? get() {
        val (p, a, b) = measured ?: return null
        val sz = runCatching { file.doc.view.pageSize(p) }.getOrNull() ?: return null
        val u = measureUnit
        return if (!measureArea) "Distance: " + u.length(leaf.pdf.distancePoints(a.x, a.y, b.x, b.y, sz.widthPt, sz.heightPt))
        else {
            val w = abs(b.x - a.x).toDouble() * sz.widthPt; val h = abs(b.y - a.y).toDouble() * sz.heightPt
            "Width " + u.length(w) + ", height " + u.length(h) + ", area " + u.area(w * h)
        }
    }
    /** Read words in an area: what the last box held. */
    val words = WordsState(app, file)
    /** A dragged area waiting to be told where its link goes (LinkDialog). */
    var linkDraft by mutableStateOf<LinkDraft?>(null)
    private var chars: leaf.pdf.PageChars? = null
    private var first = -1
    private var inkJob: kotlinx.coroutines.Job? = null

    /** A finger went down on [page] at ([x], [y]) and started moving. Returns false when the tool cannot start there. */
    suspend fun start(page: Int, x: Float, y: Float): Boolean {
        val t = tool ?: return false
        if (t.markup != null) {
            val c = file.reader.chars(page)
            if (c == null) { app.toast = "This page is a picture, so there are no words to mark. Use Draw instead."; return false }
            chars = c; this.page = page
            first = nearestChar(c, x, y, file.reader.aspect(page))
            marked = selectionRects(c, first, first)
            return first >= 0
        }
        when (t) {
            PhoneTool.Draw -> {
                inkJob?.cancel()
                if (inkPage >= 0 && inkPage != page) { flushInk(); if (strokes.isNotEmpty()) { app.toast = "Leaf is still keeping your last lines. Try again in a moment."; return false } }
                this.page = page; inkPage = page; stroke = listOf(PagePoint(x, y)); return true
            }
            PhoneTool.Shapes, PhoneTool.BlackOut, PhoneTool.Link, PhoneTool.Erase, PhoneTool.ReadWords -> { this.page = page; from = PagePoint(x, y); to = PagePoint(x, y); return true }
            PhoneTool.Measure -> { this.page = page; from = PagePoint(x, y); to = PagePoint(x, y); measured = Triple(page, from!!, to!!); return true }
            else -> return false
        }
    }

    fun move(x: Float, y: Float) {
        when (tool) {
            PhoneTool.Draw -> if (stroke.isNotEmpty()) stroke = stroke + PagePoint(x, y)
            PhoneTool.Shapes, PhoneTool.BlackOut, PhoneTool.Link, PhoneTool.Erase, PhoneTool.ReadWords -> if (from != null) to = PagePoint(x, y)
            PhoneTool.Measure -> if (from != null) { to = PagePoint(x, y); measured = Triple(page, from!!, to!!) }
            else -> {
                val c = chars ?: return
                marked = selectionRects(c, first, nearestChar(c, x, y, file.reader.aspect(page)))
            }
        }
    }

    /** The finger lifted: what it made becomes a note, saved as one step that Undo takes back (lines: after a short pause). */
    fun end() {
        val t = tool
        when (t) {
            PhoneTool.Draw -> {
                if (stroke.size > 1) strokes = strokes + listOf(stroke)
                stroke = emptyList(); page = -1
                inkJob?.cancel()
                inkJob = app.scope.launch { delay(INK_PAUSE_MS); flushInk() }
                return
            }
            PhoneTool.Measure -> { clear(); return } // [measured] stays on the page until the next drag
            PhoneTool.Erase -> {
                val a = from; val b = to; val p = page
                clear()
                if (a == null || b == null || p < 0 || abs(a.x - b.x) < MIN_SHAPE || abs(a.y - b.y) < MIN_SHAPE) return
                val r = leaf.pdf.PageRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                if (eraseWords) {
                    var gone = ""
                    app.edit("Erasing the words", { gone = it.eraseText(p, r) }, after = { app.toast = "Took out “${gone.take(60)}${if (gone.length > 60) "…" else ""}”. Undo brings it back." })
                } else app.edit("Covering the area", { it.whiteout(p, r) }, after = { app.toast = "Covered with the paper's colour. The words under it are still in the file: use Black out to remove them for good." })
                return
            }
            PhoneTool.ReadWords -> {
                val a = from; val b = to; val p = page
                clear()
                if (a == null || b == null || p < 0 || abs(a.x - b.x) < MIN_SHAPE || abs(a.y - b.y) < MIN_SHAPE) return
                words.read(p, leaf.pdf.PageRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)))
                return
            }
            PhoneTool.Link -> {
                val a = from; val b = to; val p = page
                clear()
                if (a == null || b == null || p < 0 || abs(a.x - b.x) < MIN_SHAPE || abs(a.y - b.y) < MIN_SHAPE) return
                linkDraft = LinkDraft(p, leaf.pdf.PageRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)))
                return
            }
            PhoneTool.BlackOut -> {
                val a = from; val b = to; val p = page
                clear()
                if (a == null || b == null || p < 0 || abs(a.x - b.x) < MIN_SHAPE || abs(a.y - b.y) < MIN_SHAPE) return
                blackBoxes += leaf.pdf.RedactBox(p, minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                return
            }
            PhoneTool.Shapes -> {
                val a = from; val b = to; val p = page
                clear()
                if (a == null || b == null || p < 0 || (abs(a.x - b.x) < MIN_SHAPE && abs(a.y - b.y) < MIN_SHAPE)) return
                val note = Note.Shape(p, pen, shape, a, b, PEN_WIDTH_PT, filled = false)
                app.edit("Adding the ${shape.name.lowercase()}", { it.addNotes(listOf(note)) })
                return
            }
            else -> {}
        }
        val rects = marked; val p = page
        clear()
        if (t?.markup == null || rects.isEmpty() || p < 0) return
        val note = Note.Markup(p, marker, t.markup, rects)
        app.edit("Adding the ${t.label.lowercase()}", { it.addNotes(listOf(note)) })
    }

    /** Keeps the lines drawn so far as one drawing (called after a pause, on another page, or when the tool changes). */
    fun flushInk() {
        inkJob?.cancel(); inkJob = null
        if (strokes.isNotEmpty() && app.file === file && app.busy != null) { // another change is being made: the lines wait, they are not dropped
            inkJob = app.scope.launch { delay(INK_PAUSE_MS); flushInk() }
            return
        }
        val list = strokes; val p = inkPage
        strokes = emptyList(); inkPage = -1
        if (list.isEmpty() || p < 0 || app.file !== file) return
        val note = Note.Ink(p, pen, list, PEN_WIDTH_PT)
        app.edit("Keeping your drawing", { it.addNotes(listOf(note)) })
    }

    /** A tap on [page] at ([x], [y]) with a tool that places something: opens the box to type its words. */
    fun tap(page: Int, x: Float, y: Float) {
        val t = tool ?: return
        if (t.picks) {
            val r = ready ?: run { choosing = true; return }
            // centred on the tap, the chosen width, the picture's own shape, kept on the page
            val w = r.widthFrac.coerceAtMost(1f)
            val h = (w * file.reader.aspect(page) / r.aspect).coerceAtMost(1f)
            val left = (x - w / 2).coerceIn(0f, 1f - w); val top = (y - h / 2).coerceIn(0f, 1f - h)
            val note = Note.Picture(page, PageRect(left, top, left + w, top + h), r.png, r.label)
            ready = null; tool = null
            app.edit("Putting down the ${r.label.lowercase()}", { it.addNotes(listOf(note)) }, after = { app.toast = "${r.label} added. Undo takes it off." })
            return
        }
        if (t.taps) placing = Placing(t, page, PagePoint(x, y))
    }

    /** Writes the comment or text box being typed. Blank words just close it. Returns a problem to show, or null when done. */
    fun finishPlacing(text: String, sizePt: Float): String? {
        val pl = placing ?: return null
        val clean = text.trim()
        if (clean.isEmpty()) { placing = null; return null }
        if (pl.tool == PhoneTool.TextBox) {
            file.doc.noteTextProblem(clean)?.let { return it }
            val w = TEXT_BOX_W.coerceAtMost(1f - pl.at.x).coerceAtLeast(MIN_SHAPE * 4)
            val left = minOf(pl.at.x, 1f - w)
            val rect = PageRect(left, pl.at.y, left + w, minOf(1f, pl.at.y + TEXT_BOX_H))
            val note = Note.TextBox(pl.page, pen, rect, clean, sizePt)
            placing = null
            app.edit("Adding the text box", { it.addNotes(listOf(note)) })
        } else {
            val note = Note.Comment(pl.page, pen, pl.at, clean)
            placing = null
            app.edit("Adding the comment", { it.addNotes(listOf(note)) })
        }
        return null
    }

    /**
     * Makes a form field where the person tapped: a text box about a third of the page wide, a tick box, or a choice list, one line high.
     * Returns a problem to show (a name in use, a full stop in the name), or null when it is on its way.
     */
    fun finishField(kind: leaf.pdf.FieldKind, name: String, options: List<String>, required: Boolean, multiline: Boolean): String? {
        val pl = placing ?: return null
        val clean = name.trim()
        if (clean.isEmpty()) return "Give the field a name, such as Surname. It is how the answers are told apart."
        if ('.' in clean) return "Leave full stops out of the name."
        if (runCatching { file.doc.view.formFields() }.getOrDefault(emptyList()).any { it.name.equals(clean, true) }) return "This file already has a field called $clean. Choose another name."
        if (kind == leaf.pdf.FieldKind.Radio) return finishRadio(pl, clean, options, required)
        if ((kind == leaf.pdf.FieldKind.Dropdown || kind == leaf.pdf.FieldKind.List) && options.size < 2) return "Type at least two choices, one per line."
        val size = file.doc.view.pageSize(pl.page)
        val lineH = (if (multiline) 60f else 22f) / size.heightPt
        val (w, h) = when (kind) {
            leaf.pdf.FieldKind.Check -> (16f / size.widthPt) to (16f / size.heightPt)
            leaf.pdf.FieldKind.Dropdown -> 0.3f to lineH
            leaf.pdf.FieldKind.List -> 0.3f to ((options.size.coerceIn(2, 6) * 16f + 6f) / size.heightPt)
            else -> 0.4f to lineH
        }
        val left = pl.at.x.coerceIn(0f, 1f - w); val top = (pl.at.y - h / 2).coerceIn(0f, 1f - h)
        val spec = leaf.pdf.FieldSpec(kind, clean, pl.page, PageRect(left, top, left + w, top + h), options = options, multiline = multiline, required = required)
        placing = null
        app.edit("Adding the field", { it.addFormField(spec) }, after = { app.toast = "Field $clean added. Tap again for another, or Done when finished." })
        return null
    }

    /** A group of round buttons, one under another from the tap, one for each choice: a single undo step. */
    private fun finishRadio(pl: Placing, name: String, options: List<String>, required: Boolean): String? {
        if (options.size < 2) return "Type at least two choices, one per line."
        if (options.any { it == "Off" }) return "A choice cannot be called Off: that word means no button is chosen."
        val size = file.doc.view.pageSize(pl.page)
        val w = 16f / size.widthPt; val h = 16f / size.heightPt; val step = 24f / size.heightPt; val tall = step * (options.size - 1) + h
        if (tall > 1f) return "That is more buttons than fit on the page. Use a choice list instead."
        val left = pl.at.x.coerceIn(0f, 1f - w); val top = (pl.at.y - h / 2).coerceIn(0f, 1f - tall)
        val specs = options.mapIndexed { i, o -> leaf.pdf.FieldSpec(leaf.pdf.FieldKind.Radio, name, pl.page, PageRect(left, top + i * step, left + w, top + i * step + h), options = listOf(o), required = required) }
        placing = null
        app.edit("Adding the buttons", { it.addFormFields(specs) }, after = { app.toast = "${options.size} round buttons added. Tap one to move it." })
        return null
    }

    /** A second finger came down (the person is moving the page): drop what this finger was making. */
    fun cancel() { stroke = emptyList(); clear() }

    private fun clear() { marked = emptyList(); page = -1; chars = null; first = -1; from = null; to = null }

    /** How many matches the open search has (Find), for "black out every match". */
    val foundCount: Int get() = file.reader.hits.size

    /** Adds a black-out box over every match of the open search, a little larger than the words; returns how many were added. */
    fun addFound(): Int {
        val pad = 0.002f
        val add = file.reader.hits.flatMap { h -> h.match.rects.map { r -> leaf.pdf.RedactBox(h.page, (r.left - pad).coerceAtLeast(0f), (r.top - pad).coerceAtLeast(0f), (r.right + pad).coerceAtMost(1f), (r.bottom + pad).coerceAtMost(1f)) } }
        blackBoxes += add
        return add.size
    }

    companion object {
        const val PEN_WIDTH_PT = 3f
        const val TEXT_SIZE_PT = 14f
        const val INK_PAUSE_MS = 1200L
        const val MIN_SHAPE = 0.01f
        const val TEXT_BOX_W = 0.45f
        const val TEXT_BOX_H = 0.05f
    }
}

/** The row of tools at the bottom of the reader while editing, with the chosen tool's hint above it. */
@Composable
fun ToolBar(tools: ToolState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Column(modifier.fillMaxWidth()) {
        // what the chosen tool needs (hint, colour, shape...) floats just above the bar
        Column(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
            tools.tool?.let { t ->
                Column(
                    Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.border, shape).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp),
                    verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
                ) {
                    val hint = if (t.picks && tools.ready == null) "Choose what to put on the page first." else t.hint
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(hint, Leaf.type.caption, c.textMuted, maxLines = 3, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                        if (t.picks) LeafButton(if (tools.ready == null) "Choose" else "Change", { tools.choosing = true })
                    }
                    if (t == PhoneTool.Shapes) Segmented(ShapeKind.entries.map { it to shapeLabel(it) }, tools.shape, { tools.shape = it })
                    if (t == PhoneTool.BlackOut) BlackOutControls(tools)
                    if (t == PhoneTool.Measure) {
                        Segmented(listOf(false to "Distance", true to "Box and area"), tools.measureArea, { tools.measureArea = it })
                        Segmented(leaf.pdf.MeasureUnit.entries.map { it to it.short }, tools.measureUnit, { tools.measureUnit = it })
                        Txt(tools.measureText ?: "Sizes are as printed at 100%. For a drawing to a scale such as 1:50, multiply by the scale.", if (tools.measureText != null) Leaf.type.heading else Leaf.type.caption,
                            if (tools.measureText != null) Leaf.colors.text else Leaf.colors.textMuted, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (t == PhoneTool.Erase) Segmented(listOf(true to "Take the words out", false to "Cover with paper colour"), tools.eraseWords, { tools.eraseWords = it })
                    val markerTool = t.markup == MarkupKind.Highlight
                    if (!t.picks && t != PhoneTool.BlackOut && t != PhoneTool.Link && t != PhoneTool.Erase && t != PhoneTool.Measure && t != PhoneTool.Field && t != PhoneTool.ReadWords) ColourRow(if (markerTool) NoteColours.markers else NoteColours.pens, if (markerTool) tools.marker else tools.pen) { if (markerTool) tools.marker = it else tools.pen = it }
                }
            }
        }
        // the bar itself, docked at the bottom like the tab bar: the three groups, then the group's tools, all on screen at once
        Column(Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
                for (g in ToolGroup.entries) {
                    val on = g == tools.group
                    Box(
                        Modifier.weight(1f).defaultMinSize(minHeight = LeafSpace.s9.dp)
                            .background(if (on) c.accentSoft else c.surface, RoundedCornerShape(LeafRadius.full.dp))
                            .clickable(role = Role.Tab, onClickLabel = "Show the ${g.label} tools") { tools.group = g }
                            .semantics { selected = on; contentDescription = "${g.label} tools" + if (on) ", shown" else "" },
                        contentAlignment = Alignment.Center,
                    ) { Txt(g.label, Leaf.type.label, if (on) c.accent else c.textMuted, maxLines = 1) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = LeafSpace.s2.dp).padding(bottom = LeafSpace.s2.dp)) {
                // a tool started from More (Form field, Measure) shows on its own; tapping it puts it down and the group's tools come back
                val alone = tools.tool?.takeIf { it !in tools.group.tools && it.group == tools.group }
                for (t in alone?.let { listOf(it) } ?: tools.group.tools) {
                    val on = tools.tool == t
                    val itemShape = RoundedCornerShape(LeafRadius.md.dp)
                    Column(
                        Modifier.weight(1f).defaultMinSize(minHeight = LeafTouch.rowTwoLine.dp)
                            .background(if (on) c.accentSoft else c.surface, itemShape)
                            .clickable(role = Role.Tab, onClickLabel = if (on) "Stop using ${t.label}" else "Use ${t.label}") { tools.tool = if (on) null else t }
                            .semantics { selected = on }
                            .padding(horizontal = LeafSpace.s1.dp, vertical = LeafSpace.s2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        LeafIcon(t.icon, if (on) c.accent else c.text)
                        Txt(t.label, Leaf.type.caption, if (on) c.accent else c.text, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun shapeLabel(k: ShapeKind) = when (k) { ShapeKind.Line -> "Line"; ShapeKind.Arrow -> "Arrow"; ShapeKind.Rectangle -> "Box"; ShapeKind.Ellipse -> "Oval" }

/** Colour names said aloud, in the order of Leaf's note colours (the swatches show the colour itself). */
private fun colourName(rgb: Int): String {
    val r = (rgb shr 16) and 255; val g = (rgb shr 8) and 255; val b = rgb and 255
    return when {
        r > 200 && g > 200 && b < 120 -> "Yellow"
        r < 90 && g < 90 && b < 90 -> "Black"
        g > r && g > b -> "Green"
        b > r && r > g -> "Purple"
        b > r && b > g -> "Blue"
        r > 200 && g > 120 && b < 120 -> "Orange"
        r > g && r > b && b > 120 -> "Pink"
        r > g && r > b -> "Red"
        else -> "Grey"
    }
}

/** The note colours to choose from. The swatches are the colours the note will have in the file, so they are document colours, not theme colours. */
@Composable
internal fun ColourRow(colours: List<Int>, chosen: Int, onPick: (Int) -> Unit) {
    val c = Leaf.colors
    Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (rgb in colours) {
            val on = rgb == chosen
            Box(
                Modifier.size(LeafSpace.s10.dp).clickable(role = Role.RadioButton, onClickLabel = colourName(rgb)) { onPick(rgb) }
                    .semantics { selected = on; contentDescription = colourName(rgb) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size((LeafSpace.s6 + LeafSpace.s1).dp).background(androidx.compose.ui.graphics.Color(0xFF000000.toInt() or rgb), androidx.compose.foundation.shape.CircleShape)
                        .border(if (on) 3.dp else 1.dp, if (on) c.accent else c.border, androidx.compose.foundation.shape.CircleShape),
                )
            }
        }
    }
}

/** Typing the words of a new comment or text box. The note is written when the person taps Add. */
@Composable
fun PlacingDialog(tools: ToolState) {
    val pl = tools.placing ?: return
    if (pl.tool == PhoneTool.Field) { FieldDialog(tools); return }
    val box = pl.tool == PhoneTool.TextBox
    var text by remember(pl) { mutableStateOf("") }
    var size by remember(pl) { mutableStateOf(ToolState.TEXT_SIZE_PT) }
    var problem by remember(pl) { mutableStateOf<String?>(null) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(pl) { focus.requestFocus() }
    LeafDialog(if (box) "Add a text box" else "Add a comment", { tools.placing = null }, content = {
        Field(text, { text = it; problem = null }, if (box) "Words to show on the page" else "Your comment", focus = focus, lines = 4, error = problem != null)
        if (box) Segmented(listOf(10f to "Small", 14f to "Medium", 20f to "Large"), size, { size = it })
        if (!box) Txt("A comment shows as a small sign on the page. Tap it to read it.", Leaf.type.caption, Leaf.colors.textMuted)
        problem?.let { Txt(it, Leaf.type.caption, Leaf.colors.danger, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
    }) {
        LeafButton("Cancel", { tools.placing = null })
        LeafButton("Add", { problem = tools.finishPlacing(text, size) }, primary = true, enabled = text.isNotBlank())
    }
}

/** What kind of field to make where the person tapped, its name, and for a choice list its choices. */
@Composable
private fun FieldDialog(tools: ToolState) {
    val pl = tools.placing ?: return
    var kind by remember(pl) { mutableStateOf(leaf.pdf.FieldKind.Text) }
    var name by remember(pl) { mutableStateOf("") }
    var choices by remember(pl) { mutableStateOf("") }
    var required by remember(pl) { mutableStateOf(false) }
    var multiline by remember(pl) { mutableStateOf(false) }
    var problem by remember(pl) { mutableStateOf<String?>(null) }
    LeafDialog("Add a form field", { tools.placing = null }, content = {
        ChoiceList(listOf(
            Triple(leaf.pdf.FieldKind.Text, "Text", "A box to type in."),
            Triple(leaf.pdf.FieldKind.Check, "Tick box", "Ticked or not."),
            Triple(leaf.pdf.FieldKind.Dropdown, "Choice list", "Pick one answer from a list that opens."),
            Triple(leaf.pdf.FieldKind.List, "Open list", "The choices are always in view."),
            Triple(leaf.pdf.FieldKind.Radio, "Round buttons", "Only one of them can be chosen."),
        ), kind, { kind = it; problem = null })
        Field(name, { name = it.take(60); problem = null }, "Name, for example Surname", label = "Name of the field", error = problem != null)
        val lists = kind == leaf.pdf.FieldKind.Dropdown || kind == leaf.pdf.FieldKind.List || kind == leaf.pdf.FieldKind.Radio
        if (lists) Field(choices, { choices = it; problem = null }, "Choices, one per line", lines = 4)
        if (kind == leaf.pdf.FieldKind.Radio) Hint("One button for each choice, one under another from where you tapped. Leaf adds only the buttons, not the words beside them.")
        if (kind == leaf.pdf.FieldKind.Text) TickRow("Several lines", "For longer answers, such as an address.", multiline, { multiline = it })
        TickRow("Must be filled in", null, required, { required = it })
        problem?.let { Txt(it, Leaf.type.caption, Leaf.colors.danger, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
    }) {
        LeafButton("Cancel", { tools.placing = null })
        LeafButton("Add", { problem = tools.finishField(kind, name, choices.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct(), required, multiline && kind == leaf.pdf.FieldKind.Text) }, primary = true, enabled = name.isNotBlank())
    }
}

/** The questions and messages any screen can raise: unsaved changes, a save Android refused, a problem while editing, "Saved". */
@Composable
fun AppDialogs(app: PhoneApp) {
    val c = Leaf.colors
    val f = app.file
    val createCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null) app.saveCopy(uri) }
    val copyName = f?.name?.let { n -> n.removeSuffix(".pdf").removeSuffix(".PDF") + " (edited).pdf" } ?: "Edited.pdf"

    if (app.askLeave && f != null) LeafDialog("Save your changes to ${f.name}?", app::stayOnFile, content = {
        Txt(if (f.locked) "This file was opened with a password, so your changes are saved as a new copy without the password." else if (f.separate) "These are the changes Leaf brought back. They are saved as a new copy; if you do not save, they are lost." else if (f.signed) "This file is signed, and saving over it would break its signature. Your changes are saved as a new copy, which is not signed." else "If you do not save, your changes are lost.", Leaf.type.body)
    }) {
        LeafButton("Cancel", app::stayOnFile)
        LeafButton("Don't save", { app.leave(save = false) }, danger = true)
        LeafButton(if (f.copyOnly) "Save a copy" else "Save", { if (f.copyOnly) { app.stayOnFile(); app.copyFor = f; createCopy.launch(copyName) } else app.leave(save = true) }, primary = true)
    }

    app.saveRefused?.let { r ->
        LeafDialog("Save a copy instead?", { app.saveRefused = null }, content = { Txt(r.reason, Leaf.type.body) }) {
            LeafButton("Cancel", { app.saveRefused = null })
            LeafButton("Save a copy", { app.saveRefused = null; app.copyFor = f; createCopy.launch(copyName) }, primary = true)
        }
    }

    if (app.screen != Screen.Home) app.problem?.let { p ->
        LeafDialog(p.title, { app.problem = null }, content = { Txt(p.body, Leaf.type.body) }) {
            LeafButton("OK", { app.problem = null }, primary = p.repair == null)
            p.repair?.let { u -> LeafButton("Try to repair it", { app.tryRepair(u) }, primary = true) }
        }
    }

    app.toast?.let { t ->
        LaunchedEffect(t) { delay(TOAST_MS); if (app.toast == t) app.toast = null }
        Box(Modifier.fillMaxSize().padding(bottom = (LeafSpace.s10 * 3).dp), contentAlignment = Alignment.BottomCenter) {
            val shape = RoundedCornerShape(LeafRadius.full.dp)
            Box(
                Modifier.navigationBarsPadding().background(c.text, shape).clickable { app.toast = null }
                    .padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp).semantics { liveRegion = LiveRegionMode.Polite },
            ) { Txt(t, Leaf.type.label, c.bg, maxLines = 3) }
        }
    }
}

/** A small bar saying what Leaf is doing (saving, adding a note) while the person waits. */
@Composable
fun BusyBar(label: String, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.full.dp)
    Row(
        modifier.background(c.surface, shape).border(1.dp, c.border, shape).padding(horizontal = LeafSpace.s4.dp, vertical = LeafSpace.s2.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp),
    ) {
        Txt("$label…", Leaf.type.label, maxLines = 1)
    }
}

private const val TOAST_MS = 3000L
