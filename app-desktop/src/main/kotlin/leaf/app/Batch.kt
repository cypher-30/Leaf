package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.PdfPermissions
import leaf.pdf.PdfTools
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.Protection
import leaf.pdf.sizeLabel
import java.io.File
import java.util.concurrent.CancellationException

/** What a batch does to every file in it. Each one makes new files and never changes the originals. */
enum class BatchAction(val label: String, val help: String, val suffix: String) {
    Compress("Make the files smaller", "Shrinks the pictures in each PDF, for email.", " (compressed)"),
    ScanToText("Scan to text", "Reads the words on scanned pages so each PDF can be searched.", " (searchable)"),
    AddPassword("Add a password", "Protects each PDF with the same password to open it.", " (protected)"),
    RemovePassword("Remove a password", "Makes a copy of each protected PDF without its password. You must know the password.", " (unprotected)"),
    ToPictures("Turn pages into pictures", "Saves every page of each PDF as a picture, in a new folder per PDF.", " (pictures)"),
    Watermark("Add a watermark", "Writes the same words faintly across every page, such as DRAFT or CONFIDENTIAL.", " (watermark)"),
    HeaderFooter("Add a header or footer", "Writes the same words at the top or bottom of every page. Page numbers, the date or the file name can go in them.", " (header or footer)"),
    Bates("Add Bates numbers", "Stamps a running reference such as ACME-000001 on every page, counting on from one file to the next.", " (Bates)"),
    Turn("Turn every page", "Turns all the pages of each PDF the same way, for scans that came out sideways.", " (turned)"),
    ToText("Save the words", "Saves the words of each PDF as a text, Markdown or web page file next to it.", ""),
    Workflow("Run a saved workflow", "Does several of the steps above, one after another, to each PDF. You can save the chain and use it again.", " (workflow)"),
}

enum class BatchStatus(val label: String) { Waiting("Waiting"), Working("Working"), Done("Done"), Skipped("Skipped"), Failed("Failed"), Stopped("Not done") }

/** One PDF in the batch, with what happened to it. */
class BatchItem(val file: File) {
    var status by mutableStateOf(BatchStatus.Waiting)
    /** A plain sentence about the result, or why it was skipped or failed. */
    var note by mutableStateOf("")
    /** 0..1 while this file is being worked on and the work reports it, else null. */
    var progress by mutableStateOf<Float?>(null)
    /** What was made (a file, or for pictures a folder), or null. */
    var output by mutableStateOf<File?>(null)
    fun reset() { status = BatchStatus.Waiting; note = ""; progress = null; output = null }
}

/** Everything the chosen action needs. [folder] null means each result goes next to its original. */
class BatchSettings(
    val action: BatchAction,
    val folder: File? = null,
    val compress: CompressPreset = CompressPreset.Balanced,
    val languages: List<String> = listOf("eng"),
    val quality: OcrQuality = OcrQuality.Standard,
    val skipPagesWithText: Boolean = true,
    val password: String = "",
    val format: PictureFormat = PictureFormat.Png,
    val detail: PictureDetail = PictureDetail.Normal,
    /** The chain to run when [action] is [BatchAction.Workflow]. */
    val workflow: Workflow? = null,
    /** The choices of the watermark, header/footer, Bates, turn and save-the-words actions, written as a [WorkflowStep] option (see [MarkOptions]). */
    val option: String = "",
    /** Bates numbers carry on from one file to the next through this, when the option asks for it. */
    val bates: BatesCounter = BatesCounter(),
    /** The owner password for files whose owner turned off copying (one for the whole run; never saved). Empty: such files are skipped. */
    val ownerPassword: String = "",
)

/** Runs a batch one file at a time. A file that fails does not stop the others. Nothing here touches the original files. */
object BatchRunner {
    /** A name not yet used in the destination: "<name><suffix>.pdf", then " 2", " 3"... Used for files; for pictures the same without ".pdf". */
    fun freeName(dir: File, base: String, ext: String): File {
        var f = File(dir, "$base$ext"); var n = 2
        while (f.exists()) f = File(dir, "$base $n$ext").also { n++ }
        return f
    }

    private fun stem(file: File) = file.name.removeSuffix(".pdf").removeSuffix(".PDF")

    /** Actions that copy a file's pages, words or pictures into something new, so a file whose owner turned off copying needs its owner password. */
    private val copies = setOf(BatchAction.Compress, BatchAction.ScanToText, BatchAction.ToPictures, BatchAction.ToText, BatchAction.Workflow)
    const val COPY_SKIPPED = "Copying is switched off for this file. Type its owner password above to include it."

    /** True when [item] must be skipped because its owner turned off copying and no owner password was typed. */
    fun skipForCopyLimit(tools: PdfTools, item: BatchItem, s: BatchSettings): Boolean {
        if (s.action !in copies || s.ownerPassword.isNotEmpty()) return false
        if (!runCatching { tools.copyLimited(item.file) }.getOrDefault(false)) return false
        item.status = BatchStatus.Skipped; item.note = COPY_SKIPPED
        return true
    }
    private fun owner(s: BatchSettings) = s.ownerPassword.takeIf { it.isNotEmpty() }

    /** Whether the settings are complete enough to start, in plain words, or null. */
    fun problem(settings: BatchSettings, count: Int): String? = when {
        count == 0 -> "Add at least one PDF first."
        settings.action == BatchAction.Workflow && settings.workflow == null -> "Choose a workflow, or make one."
        settings.action == BatchAction.Workflow && settings.workflow?.problem() != null -> settings.workflow.problem()
        settings.action == BatchAction.Workflow && settings.workflow!!.steps.any { it.action == BatchAction.ScanToText } && settings.languages.isEmpty() -> "Tick at least one language."
        settings.action == BatchAction.Workflow && settings.workflow!!.steps.any { it.action == BatchAction.AddPassword || it.action == BatchAction.RemovePassword } && settings.password.isEmpty() -> "Type the password first."
        settings.action == BatchAction.ScanToText && settings.languages.isEmpty() -> "Tick at least one language."
        settings.action in MarkOptions.ACTIONS -> MarkOptions.problem(settings.action, settings.option)
        settings.action == BatchAction.Workflow && settings.workflow!!.steps.any { it.action in MarkOptions.ACTIONS && MarkOptions.problem(it.action, it.option) != null } ->
            settings.workflow.steps.first { it.action in MarkOptions.ACTIONS && MarkOptions.problem(it.action, it.option) != null }.let { "${it.action.label}: ${MarkOptions.problem(it.action, it.option)}" }
        (settings.action == BatchAction.AddPassword || settings.action == BatchAction.RemovePassword) && settings.password.isEmpty() -> "Type the password first."
        else -> null
    }

    /** Works on one item and records the outcome on it. [cancelled] is checked before it starts and by the work that supports stopping. */
    fun runItem(tools: PdfTools, item: BatchItem, s: BatchSettings, cancelled: () -> Boolean) {
        if (cancelled()) { item.status = BatchStatus.Stopped; item.note = "Not started."; return }
        if (skipForCopyLimit(tools, item, s)) return
        item.status = BatchStatus.Working; item.progress = null; item.output = null; item.note = ""
        val dir = s.folder ?: item.file.parentFile
        try {
            when (s.action) {
                BatchAction.Compress -> {
                    val target = freeName(dir, stem(item.file) + s.action.suffix, ".pdf")
                    val r = tools.compress(item.file, s.compress, target, ownerPassword = owner(s))
                    if (r.written) { item.status = BatchStatus.Done; item.output = target; item.note = "${r.savedPercent}% smaller (${sizeLabel(r.beforeBytes)} to ${sizeLabel(r.afterBytes)})." }
                    else { item.status = BatchStatus.Skipped; item.note = "It would not be smaller, so no copy was made." }
                }
                BatchAction.ScanToText -> {
                    val target = freeName(dir, stem(item.file) + s.action.suffix, ".pdf")
                    val r = tools.ocr(item.file, s.languages, s.quality, s.skipPagesWithText, target, onProgress = { d, t -> item.progress = if (t == 0) null else d.toFloat() / t }, cancelled = cancelled, ownerPassword = owner(s))
                    if (r.written) { item.status = BatchStatus.Done; item.output = target; item.note = "${r.pagesRead} page${if (r.pagesRead == 1) "" else "s"} read, ${r.words} words found." }
                    else { item.status = BatchStatus.Skipped; item.note = if (r.pagesSkipped > 0 && r.pagesRead == 0) "Every page already has text." else "No words could be read, so no copy was made." }
                }
                BatchAction.AddPassword -> {
                    if (tools.protection(item.file) != Protection.None) { item.status = BatchStatus.Failed; item.note = "It already has a password or limits. Remove them first."; return }
                    val target = freeName(dir, stem(item.file) + s.action.suffix, ".pdf")
                    tools.addPassword(item.file, s.password, "", PdfPermissions(), target)
                    item.status = BatchStatus.Done; item.output = target; item.note = "Protected."
                }
                BatchAction.RemovePassword -> {
                    if (tools.protection(item.file) == Protection.None) { item.status = BatchStatus.Skipped; item.note = "It has no password."; return }
                    val target = freeName(dir, stem(item.file) + s.action.suffix, ".pdf")
                    tools.removePassword(item.file, s.password, target)
                    item.status = BatchStatus.Done; item.output = target; item.note = "Password removed."
                }
                BatchAction.Workflow -> WorkflowRunner.runItem(tools, item, s.workflow!!, s, cancelled)
                BatchAction.Watermark, BatchAction.HeaderFooter, BatchAction.Bates, BatchAction.Turn -> {
                    val target = freeName(dir, stem(item.file) + s.action.suffix, ".pdf")
                    item.note = MarkOptions.apply(item.file, target, s)
                    item.status = BatchStatus.Done; item.output = target
                }
                BatchAction.ToText -> {
                    val format = MarkOptions.textFormat(s.option)
                    val target = freeName(dir, stem(item.file), "." + format.extension)
                    val r = tools.pdfToText(item.file, (0 until tools.pageCount(item.file)).toList(), format, leaf.pdf.TextExportOptions(), target,
                        onProgress = { d, t -> item.progress = if (t == 0) null else d.toFloat() / t }, cancelled = cancelled, ownerPassword = owner(s))
                    item.status = BatchStatus.Done; item.output = target
                    item.note = "Saved as ${target.name}." + MarkOptions.wordsNote(r)
                }
                BatchAction.ToPictures -> {
                    val pages = (0 until tools.pageCount(item.file)).toList()
                    val folder = freeName(dir, stem(item.file) + s.action.suffix, "")
                    val r = tools.pdfToPictures(item.file, pages, s.format, s.detail, folder, onProgress = { d, t -> item.progress = if (t == 0) null else d.toFloat() / t }, cancelled = cancelled, ownerPassword = owner(s))
                    item.status = BatchStatus.Done; item.output = r.folder; item.note = "${r.files} picture${if (r.files == 1) "" else "s"} (${sizeLabel(r.bytes)})."
                }
            }
        } catch (e: CancellationException) {
            item.status = BatchStatus.Stopped; item.note = "Stopped. Nothing was saved for this file."
        } catch (e: Exception) {
            item.status = BatchStatus.Failed
            val msg = e.message?.takeIf { it.isNotBlank() }
            val ours = e is IllegalArgumentException || e is IllegalStateException // Leaf's own plain-words refusals
            val passwordRelated = s.action == BatchAction.AddPassword || s.action == BatchAction.RemovePassword
            item.note = when {
                ours && msg != null -> msg
                msg != null && msg.contains("password", ignoreCase = true) && !passwordRelated -> "It is protected by a password, so Leaf cannot read it. Remove the password first."
                else -> "It is damaged or not a PDF Leaf can read."
            }
        } finally { item.progress = null }
    }

    /** Runs [items] in order. [onItem] is told (index done so far, total) after each file. */
    fun run(tools: PdfTools, items: List<BatchItem>, s: BatchSettings, cancelled: () -> Boolean, onItem: (Int, Int) -> Unit = { _, _ -> }) {
        items.forEachIndexed { i, item ->
            runItem(tools, item, s, cancelled)
            onItem(i + 1, items.size)
        }
    }
}

/** Bates numbers that carry on from one file of a batch to the next: [next] is the number the next file starts at (null: the option's own start). */
class BatesCounter { @Volatile var next: Int? = null }

/**
 * The choices of the actions that change each page (watermark, header or footer, Bates numbers, turn) and of Save the words, kept as one
 * line so a saved workflow can hold them. Formats (the boxes do not take '|'):
 * Watermark "behind|words"; HeaderFooter "PLACE|words"; Bates "PLACE|digits|start|carry on|prefix|suffix"; Turn "90", "180" or "270"; ToText the TextFormat name.
 */
object MarkOptions {
    val ACTIONS = setOf(BatchAction.Watermark, BatchAction.HeaderFooter, BatchAction.Bates, BatchAction.Turn, BatchAction.ToText)
    private fun parts(o: String) = o.split('|')
    private fun place(s: String?, default: leaf.pdf.MarkPlace) = leaf.pdf.MarkPlace.entries.firstOrNull { it.name == s } ?: default

    fun watermark(o: String) = parts(o).let { p -> leaf.pdf.WatermarkSpec(p.drop(1).joinToString("|").trim(), behind = p.getOrNull(0) == "1") }
    fun headerFooter(o: String): leaf.pdf.HeaderFooterSpec {
        val p = parts(o); val text = p.drop(1).joinToString("|").trim()
        return when (place(p.getOrNull(0), leaf.pdf.MarkPlace.BottomCentre)) {
            leaf.pdf.MarkPlace.TopLeft -> leaf.pdf.HeaderFooterSpec(headerLeft = text)
            leaf.pdf.MarkPlace.TopCentre -> leaf.pdf.HeaderFooterSpec(headerCentre = text)
            leaf.pdf.MarkPlace.TopRight -> leaf.pdf.HeaderFooterSpec(headerRight = text)
            leaf.pdf.MarkPlace.BottomLeft -> leaf.pdf.HeaderFooterSpec(footerLeft = text)
            leaf.pdf.MarkPlace.BottomCentre -> leaf.pdf.HeaderFooterSpec(footerCentre = text)
            leaf.pdf.MarkPlace.BottomRight -> leaf.pdf.HeaderFooterSpec(footerRight = text)
        }
    }
    fun bates(o: String, startAt: Int? = null): leaf.pdf.BatesSpec {
        val p = parts(o)
        return leaf.pdf.BatesSpec(prefix = p.getOrNull(4).orEmpty(), digits = p.getOrNull(1)?.toIntOrNull() ?: 6, startAt = startAt ?: (p.getOrNull(2)?.toIntOrNull() ?: 1),
            suffix = p.getOrNull(5).orEmpty(), place = place(p.getOrNull(0), leaf.pdf.MarkPlace.BottomRight))
    }
    fun batesCarriesOn(o: String) = parts(o).getOrNull(3) != "0"
    fun turn(o: String) = o.toIntOrNull()?.takeIf { it in setOf(90, 180, 270) } ?: 90
    fun textFormat(o: String) = leaf.pdf.TextFormat.entries.firstOrNull { it.name == o } ?: leaf.pdf.TextFormat.Text

    /** A short plain description for a saved workflow's list. */
    fun describe(a: BatchAction, o: String): String? = when (a) {
        BatchAction.Watermark -> "\"${watermark(o).text}\"" + if (watermark(o).behind) ", behind" else ""
        BatchAction.HeaderFooter -> "\"${parts(o).drop(1).joinToString("|")}\", ${place(parts(o).getOrNull(0), leaf.pdf.MarkPlace.BottomCentre).label.lowercase()}"
        BatchAction.Bates -> bates(o).label(0) + if (batesCarriesOn(o)) ", counting on across files" else ""
        BatchAction.Turn -> when (turn(o)) { 90 -> "right"; 180 -> "upside down"; else -> "left" }
        BatchAction.ToText -> textFormat(o).label
        else -> null
    }

    /** Why these choices cannot run, in plain words, or null. */
    fun problem(a: BatchAction, o: String): String? = when (a) {
        BatchAction.Watermark -> if (watermark(o).text.isBlank()) "Type the words for the watermark." else null
        BatchAction.HeaderFooter -> if (headerFooter(o).isEmpty) "Type the words for the header or footer." else null
        BatchAction.Bates -> bates(o).let { b -> if (b.digits !in 1..9) "Use 1 to 9 digits." else if (b.startAt < 0) "Start at 0 or more." else null }
        else -> null
    }

    /** What Save the words found, for the note under a file. */
    fun wordsNote(r: leaf.pdf.TextExportResult): String =
        if (r.pagesWithoutText.isEmpty()) "" else " ${r.pagesWithoutText.size} page${if (r.pagesWithoutText.size == 1) " has" else "s have"} no words (scans): use Scan to text first."

    /**
     * Applies a page-changing action ([s].action, [s].option) to every page of [source] and writes [target]. The owner password, when given,
     * lets a file with limits be changed (the result keeps the limits). Returns a plain note.
     */
    fun apply(source: File, target: File, s: BatchSettings): String {
        leaf.pdf.jvm.Pdf.open(source).use { d ->
            if (s.ownerPassword.isNotEmpty()) d.unlockForEditing(s.ownerPassword)
            val n = d.view.pageCount; val pages = (0 until n).toList()
            val note = when (s.action) {
                BatchAction.Watermark -> { d.addWatermark(watermark(s.option), pages); "Watermark on $n page${if (n == 1) "" else "s"}." }
                BatchAction.HeaderFooter -> { d.addHeaderFooter(headerFooter(s.option), pages); "Header or footer on $n page${if (n == 1) "" else "s"}." }
                BatchAction.Bates -> {
                    val carry = batesCarriesOn(s.option)
                    val spec = bates(s.option, if (carry) s.bates.next else null)
                    d.addBatesNumbers(spec, pages)
                    if (carry) s.bates.next = spec.startAt + n
                    "${spec.label(0)} to ${spec.label(n - 1)}."
                }
                BatchAction.Turn -> { d.arrange(leaf.pdf.Arrange.rotate(n, pages.toSet(), turn(s.option)).specs); "$n page${if (n == 1) "" else "s"} turned." }
                else -> throw IllegalStateException("Not a page action.")
            }
            d.saveCopy(target)
            return note
        }
    }
}
