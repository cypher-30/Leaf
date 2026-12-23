package leaf.pdf.jvm

import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.mixOrder
import leaf.pdf.PdfTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.multipdf.PDFMergerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Make-a-new-file operations on PDFBox. */
object PdfBoxTools : PdfTools {
    /** Where Leaf keeps its own data (language files for scanning to text). The app sets this at start; tests set a temporary folder. */
    @Volatile var dataDir: File = File(System.getProperty("java.io.tmpdir"), "leaf-engine-data")

    override fun printers(): List<leaf.pdf.PrinterInfo> = PdfPrinting.printers()

    override fun print(source: File, options: leaf.pdf.PrintOptions, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean) = PdfPrinting.print(source, options, onProgress, cancelled)

    override fun redact(source: File, boxes: List<leaf.pdf.RedactBox>, options: leaf.pdf.RedactOptions, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): leaf.pdf.RedactResult =
        PdfRedact.redact(source, boxes, options, dataDir, target, onProgress, cancelled)

    override fun protection(file: File): leaf.pdf.Protection = PdfProtect.protection(file)

    override fun addPassword(source: File, openPassword: String, ownerPassword: String, permissions: leaf.pdf.PdfPermissions, target: File) =
        PdfProtect.add(source, openPassword, ownerPassword, permissions, target)

    override fun removePassword(source: File, password: String, target: File) = PdfProtect.remove(source, password, target)

    override fun passwordWorks(file: File, password: String): Boolean = PdfProtect.works(file, password)

    override fun copyLimited(file: File, ownerPassword: String): Boolean = PdfProtect.copyLimited(file, ownerPassword)
    override fun makeCertificate(name: String, password: String, out: File) = PdfCertSign.make(name, password, out)
    override fun certificateOwner(pfx: File, password: String): String = PdfCertSign.owner(pfx, password)
    override fun signFile(input: File, output: File, pfx: File, password: String, page: Int, rect: leaf.pdf.PageRect?, reason: String, location: String, field: String?) = PdfCertSign.sign(input, output, pfx, password, page, rect, reason, location, field)
    override fun checkSignatures(file: File): List<leaf.pdf.SignatureCheck> = PdfCertSign.check(file)
    override fun hasSignatures(file: File): Boolean = PdfCertSign.hasSignatures(file)

    override fun readPictureText(picture: ByteArray, languages: List<String>): String = PdfOcr.readPicture(picture, dataDir, languages)

    override fun pdfToPictures(source: File, pages: List<Int>, format: leaf.pdf.PictureFormat, detail: leaf.pdf.PictureDetail, folder: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, ownerPassword: String?): leaf.pdf.PicturesResult =
        PdfPictures.toPictures(source, pages, format, detail, folder, onProgress, cancelled, ownerPassword)

    override fun pdfToText(source: File, pages: List<Int>, format: leaf.pdf.TextFormat, options: leaf.pdf.TextExportOptions, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, ownerPassword: String?): leaf.pdf.TextExportResult =
        PdfTextExport.export(source, pages, format, options, target, onProgress, cancelled, ownerPassword)

    override fun wordsToPdf(source: File, paper: leaf.pdf.BlankPaper, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): leaf.pdf.WordsPdfResult =
        WordsToPdf.make(source, paper, target, onProgress, cancelled)

    override fun picturesToPdf(pictures: List<File>, fit: leaf.pdf.PageFit, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): Int =
        PdfPictures.fromPictures(pictures, fit, target, onProgress, cancelled)

    override fun ocrLanguages(): List<leaf.pdf.OcrLanguage> = OcrData.languages(dataDir)

    override fun ocrSurvey(file: File): leaf.pdf.OcrSurvey = PdfOcr.survey(file)

    override fun ocr(source: File, languages: List<String>, quality: leaf.pdf.OcrQuality, skipPagesWithText: Boolean, target: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, ownerPassword: String?): leaf.pdf.OcrResult {
        require(source.canonicalFile != target.canonicalFile) { "The searchable copy cannot replace the original. Choose a different name." }
        return PdfOcr.ocr(source, dataDir, languages, quality, skipPagesWithText, target, onProgress, cancelled, ownerPassword = ownerPassword)
    }

    override fun pageCount(file: File): Int = Loader.loadPDF(file).use { it.numberOfPages }

    override fun survey(file: File): leaf.pdf.CompressSurvey = PdfCompressor.survey(file)

    override fun compress(source: File, preset: leaf.pdf.CompressPreset, target: File, onProgress: (Int, Int) -> Unit, ownerPassword: String?): leaf.pdf.CompressResult {
        require(source.canonicalFile != target.canonicalFile) { "The smaller copy cannot replace the original. Choose a different name." }
        return PdfCompressor.compress(source, preset, target, onProgress, ownerPassword)
    }

    override fun blankPdf(paper: leaf.pdf.BlankPaper, pages: Int, target: File) {
        require(pages in 1..1000) { "A new PDF needs between 1 and 1000 pages." }
        require(!target.exists()) { "${target.name} already exists, so Leaf did not replace it." }
        val tmp = File(target.path + ".leaf-tmp")
        try {
            PDDocument().use { d ->
                repeat(pages) { d.addPage(org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle(paper.widthPt, paper.heightPt))) }
                d.save(tmp)
            }
            Files.move(tmp.toPath(), target.toPath())
        } finally { if (tmp.exists()) tmp.delete() }
    }

    override fun merge(inputs: List<MergeInput>, options: MergeOptions, target: File, onProgress: (Int, Int) -> Unit): Int {
        require(inputs.isNotEmpty()) { "Nothing to merge." }
        require(options.mix == null || inputs.size == 2) { "Mixing pages needs exactly two files: the fronts in one and the backs in the other." }
        val bookmarks = options.bookmarkPerFile && options.mix == null
        val targetPath = target.canonicalFile
        require(inputs.none { it.file.canonicalFile == targetPath }) { "The new file cannot replace one of the files being merged. Choose a different name." }
        val tmp = File(target.path + ".leaf-tmp")
        val opened = ArrayList<PDDocument>()
        try {
            val dest = PDDocument()
            opened += dest
            val merger = PDFMergerUtility()
            val outline = PDDocumentOutline()
            var written = 0
            val parts = ArrayList<MergeExtras.Part>()
            var limits: Pair<Int, String>? = null // the first input with limits: the merged file keeps them
            inputs.forEachIndexed { i, input ->
                val password = PdfProtect.requireMayCopy(input.file, input.ownerPassword)
                val src = Loader.loadPDF(RandomAccessReadBufferedFile(input.file), password)
                opened += src
                if (limits == null && src.isEncrypted) limits = src.encryption.permissions to password
                val keep = input.pages.toSet()
                require(keep.isNotEmpty()) { "${input.file.name}: no pages chosen." }
                require(keep.all { it in 0 until src.numberOfPages }) { "${input.file.name} has ${src.numberOfPages} pages, so the chosen pages do not fit." }
                for (p in src.numberOfPages - 1 downTo 0) if (p !in keep) src.removePage(p)
                val firstIndex = dest.numberOfPages
                merger.appendDocument(dest, src)
                parts += MergeExtras.Part(input.file.name.removeSuffix(".pdf").removeSuffix(".PDF"), firstIndex, keep.size)
                if (bookmarks) {
                    val item = PDOutlineItem()
                    item.title = input.file.name.removeSuffix(".pdf").removeSuffix(".PDF")
                    item.destination = PDPageFitDestination().also { it.page = dest.getPage(firstIndex) }
                    outline.addLast(item)
                }
                written += keep.size
                onProgress(i + 1, inputs.size)
            }
            // Bookmarks copied from the sources can point at pages that were left out, so the result gets only Leaf's own (or none).
            options.mix?.let { mix ->
                val all = (0 until dest.numberOfPages).map { dest.getPage(it) }
                val firstCount = inputs[0].pages.toSet().size
                for (p in all.size - 1 downTo 0) dest.removePage(p)
                mixOrder(firstCount, all.size - firstCount, mix).forEach { dest.addPage(all[it]) }
            }
            if (bookmarks) { outline.openNode(); dest.documentCatalog.documentOutline = outline } else dest.documentCatalog.documentOutline = null
            if (options.flattenForms) PdfFlatten.apply(dest, notes = false, forms = true)
            if (options.samePageSize) MergeExtras.samePageSize(dest)
            if (options.mix == null) {
                val front = if (options.contentsPage) MergeExtras.contents(dest, parts) else 0
                if (options.footer) MergeExtras.footer(dest, parts.map { MergeExtras.Part(it.title, it.first + front, it.count) })
                written += front
            }
            limits?.let { (p, pw) -> PdfProtect.keepLimits(dest, p, pw) }
            dest.save(tmp)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return written
        } finally {
            opened.forEach { runCatching { it.close() } }
            if (tmp.exists()) tmp.delete()
        }
    }

    override fun pageTexts(source: File): List<String> = org.apache.pdfbox.Loader.loadPDF(source).use { d ->
        val strip = org.apache.pdfbox.text.PDFTextStripper()
        (1..d.numberOfPages).map { p -> strip.startPage = p; strip.endPage = p; strip.getText(d).trim() }
    }
    override fun repair(source: File, target: File) = PdfRepair.repair(source, target)
    override fun makeFastWebCopy(source: File, target: File) = PdfLinearize.linearize(source, target)
    override fun makePdfA(source: File, target: File, part: Int, cancelled: () -> Boolean) = PdfArchive.convert(source, target, part, cancelled)
    override fun documentKinds() = DocumentConvert.kinds()
    override fun convertDocument(source: File, target: File, cancelled: () -> Boolean) = DocumentConvert.convert(source, target, cancelled)
    override fun spellLanguages() = SpellCheck.languages()
    override fun misspelledWords(text: String, language: String) = SpellCheck.misspelled(text, language)
    override fun comparePdfs(a: File, b: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean) = PdfCompare.compare(a, b, onProgress, cancelled)
    override fun bookmarks(source: File): List<leaf.pdf.BookmarkEntry> = PdfSplitPlanning.bookmarks(source)
    override fun planSplitBySize(source: File, maxBytes: Long, cancelled: () -> Boolean): leaf.pdf.SizeSplitPlan = PdfSplitPlanning.bySize(source, maxBytes, cancelled)

    override fun split(source: File, pieces: List<List<Int>>, names: List<String>, folder: File, onProgress: (Int, Int) -> Unit, ownerPassword: String?): List<File> {
        require(pieces.isNotEmpty() && pieces.size == names.size) { "Nothing to split." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val madeFolder = !folder.exists()
        folder.mkdirs()
        require(folder.isDirectory) { "Leaf could not create the folder ${folder.path}." }
        val written = ArrayList<File>()
        try {
            pieces.forEachIndexed { i, pages ->
                var target = File(folder, names[i] + ".pdf"); var n = 2
                while (target.exists()) target = File(folder, names[i] + "-" + n++ + ".pdf")
                val tmp = File(target.path + ".leaf-tmp")
                try {
                    // A fresh copy per piece keeps forms and links inside the piece; PDFBox saves only what the kept pages use.
                    Loader.loadPDF(RandomAccessReadBufferedFile(source), password).use { d ->
                        val keep = pages.toSet()
                        require(keep.all { it in 0 until d.numberOfPages }) { "${source.name} has ${d.numberOfPages} pages, so the chosen pages do not fit." }
                        PdfSplitPrune.keepOnly(d, keep)
                        PdfProtect.keepLimits(d, password)
                        d.save(tmp)
                    }
                    Files.move(tmp.toPath(), target.toPath())
                } finally { if (tmp.exists()) tmp.delete() }
                written += target
                onProgress(i + 1, pieces.size)
            }
        } catch (e: Exception) {
            written.forEach { it.delete() } // a split that stops half way leaves nothing behind
            if (madeFolder && folder.list()?.isEmpty() == true) folder.delete()
            throw e
        }
        return written
    }
}
