package leaf.pdf.jvm

import leaf.pdf.OcrLanguage
import leaf.pdf.OcrQuality
import leaf.pdf.OcrResult
import leaf.pdf.OcrSurvey
import net.sourceforge.tess4j.ITessAPI
import net.sourceforge.tess4j.Tesseract
import net.sourceforge.tess4j.Word
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdfwriter.compress.CompressParameters
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.util.Matrix
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors

/** Languages Leaf ships with (fast Tesseract models, Apache-2.0), and where they are kept so users can add more. */
internal object OcrData {
    val bundled = listOf("eng" to "English", "swa" to "Swahili", "fra" to "French", "deu" to "German", "spa" to "Spanish", "por" to "Portuguese", "ita" to "Italian")

    /** The folder Tesseract reads from: `tessdata` inside [dataDir]. The bundled models are copied there on first use, and files added by the user sit beside them. */
    fun folder(dataDir: File): File {
        val dir = File(dataDir, "tessdata").also { it.mkdirs() }
        // osd: the page-orientation model (F042), shipped inside Tess4J itself
        for (code in bundled.map { it.first } + "osd") {
            val target = File(dir, "$code.traineddata")
            val res = OcrData::class.java.getResourceAsStream("/tessdata/$code.traineddata") ?: continue
            res.use { input ->
                val bytes = input.readBytes()
                if (!target.isFile || target.length() != bytes.size.toLong()) target.writeBytes(bytes)
            }
        }
        return dir
    }

    fun languages(dataDir: File): List<OcrLanguage> {
        val dir = folder(dataDir)
        val shipped = bundled.map { (code, name) -> OcrLanguage(code, name, true) }
        val extra = dir.listFiles { f -> f.name.endsWith(".traineddata") }.orEmpty().map { it.name.removeSuffix(".traineddata") }
            .filter { code -> bundled.none { it.first == code } && code != "osd" }.sorted().map { OcrLanguage(it, it, false) }
        return shipped + extra
    }
}

internal object PdfOcr {
    private const val MIN_TEXT_CHARS = 20
    private const val MIN_CONFIDENCE = 25f

    private fun pageHasText(stripper: PDFTextStripper, d: PDDocument, page: Int): Boolean = try {
        stripper.startPage = page + 1; stripper.endPage = page + 1
        stripper.getText(d).count { !it.isWhitespace() } >= MIN_TEXT_CHARS
    } catch (_: Exception) { false }

    fun survey(source: File): OcrSurvey = Loader.loadPDF(RandomAccessReadBufferedFile(source)).use { d ->
        val stripper = PDFTextStripper()
        OcrSurvey(d.numberOfPages, (0 until d.numberOfPages).count { pageHasText(stripper, d, it) })
    }

    private fun tesseract(folder: File, languages: List<String>, dpi: Int): Tesseract = Tesseract().apply {
        setDatapath(folder.absolutePath)
        setLanguage(languages.joinToString("+"))
        setVariable("user_defined_dpi", dpi.toString())
        setVariable("debug_file", "NUL")
    }

    /** The words Tesseract read on one rendered page, most doubtful ones dropped. */
    private fun read(t: Tesseract, img: java.awt.image.BufferedImage): List<Word> =
        t.getWords(img, ITessAPI.TessPageIteratorLevel.RIL_WORD).filter { it.text.isNotBlank() && it.confidence >= MIN_CONFIDENCE }

    /** The words in one picture file, line by line. */
    fun readPicture(picture: ByteArray, dataDir: File, languages: List<String>): String {
        require(languages.isNotEmpty()) { "Choose at least one language." }
        val folder = OcrData.folder(dataDir)
        val missing = languages.filter { !File(folder, "$it.traineddata").isFile }
        require(missing.isEmpty()) { "Leaf has no language data for ${missing.joinToString()}." }
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(picture)) ?: throw IllegalArgumentException(PdfImages.NOT_READABLE)
        // Tesseract does better on a picture that is not tiny: small ones are enlarged to about 1200 pixels on the long side
        val grow = if (maxOf(img.width, img.height) < 1200) 1200.0 / maxOf(img.width, img.height) else 1.0
        val use = if (grow > 1.0) java.awt.image.BufferedImage((img.width * grow).toInt(), (img.height * grow).toInt(), java.awt.image.BufferedImage.TYPE_INT_RGB).also { o ->
            o.createGraphics().apply { setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC); color = java.awt.Color.WHITE; fillRect(0, 0, o.width, o.height); drawImage(img, 0, 0, o.width, o.height, null); dispose() }
        } else img
        val t = tesseract(folder, languages, 300)
        val words = read(t, use).filter { w -> w.text.any { it.isLetterOrDigit() } } // lone marks from specks and punch holes are not words
        // lines: words are put in a line while their middle is within half a word's height of the line's first word
        val lines = ArrayList<MutableList<Word>>(); var lineMid = -1.0; var lineHigh = 0.0
        for (w in words.sortedBy { it.boundingBox.y }) {
            val mid = w.boundingBox.y + w.boundingBox.height / 2.0
            if (lines.isNotEmpty() && kotlin.math.abs(mid - lineMid) <= 0.5 * lineHigh) lines.last() += w
            else { lines += mutableListOf(w); lineMid = mid; lineHigh = w.boundingBox.height.toDouble() }
        }
        return lines.joinToString("\n") { l -> l.sortedBy { it.boundingBox.x }.joinToString(" ") { it.text } }.trim()
    }

    fun ocr(
        source: File, dataDir: File, languages: List<String>, quality: OcrQuality, skipPagesWithText: Boolean, target: File,
        onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, onlyPages: Set<Int>? = null, ownerPassword: String? = null,
    ): OcrResult {
        require(languages.isNotEmpty()) { "Choose at least one language." }
        val folder = OcrData.folder(dataDir)
        val missing = languages.filter { !File(folder, "$it.traineddata").isFile }
        require(missing.isEmpty()) { "Leaf has no language data for ${missing.joinToString()}." }
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val tmp = File(target.path + ".leaf-tmp")
        try {
            var pagesRead = 0; var words = 0; var skipped = 0
            Loader.loadPDF(RandomAccessReadBufferedFile(source), password).use { d ->
                val total = d.numberOfPages
                val stripper = PDFTextStripper()
                val todo = (0 until total).filter { (onlyPages == null || it in onlyPages) && !(skipPagesWithText && pageHasText(stripper, d, it)) }
                skipped = (0 until total).count { it !in todo && (onlyPages == null || it in onlyPages) }
                if (todo.isEmpty()) return OcrResult(0, skipped, 0, written = false)
                val font = PDType0Font.load(d, NoteText.bundledFont.inputStream(), false)
                val renderer = PDFRenderer(d)
                val workers = minOf(4, maxOf(1, Runtime.getRuntime().availableProcessors() / 2), todo.size)
                val pool = Executors.newFixedThreadPool(workers) { r -> Thread(r, "leaf-ocr").also { it.isDaemon = true } }
                val engines = ThreadLocal.withInitial { tesseract(folder, languages, quality.dpi) }
                try {
                    val done = ExecutorCompletionService<Triple<Int, Pair<Int, Int>, List<Word>>>(pool)
                    var submitted = 0; var finished = 0
                    fun collect() {
                        val (pageIndex, size, list) = done.take().get()
                        finished++
                        if (list.isNotEmpty()) { words += writeWords(d, d.getPage(pageIndex), font, list, size.first, size.second); pagesRead++ }
                        onProgress(finished, todo.size)
                    }
                    for (pageIndex in todo) {
                        if (cancelled()) throw CancellationException("Stopped.")
                        // keep at most one page per worker waiting, so memory stays small on big scans
                        while (submitted - finished >= workers) collect()
                        val img = renderer.renderImageWithDPI(pageIndex, quality.dpi.toFloat(), ImageType.GRAY)
                        done.submit { Triple(pageIndex, img.width to img.height, read(engines.get(), img)) }
                        submitted++
                    }
                    while (finished < submitted) { if (cancelled()) throw CancellationException("Stopped."); collect() }
                } finally { pool.shutdownNow() }
                if (words == 0) return OcrResult(0, skipped, 0, written = false)
                PdfProtect.keepLimits(d, password)
                d.save(tmp, CompressParameters.DEFAULT_COMPRESSION)
                require(Loader.loadPDF(tmp).use { it.numberOfPages } == total) { "The searchable copy lost pages, so Leaf did not keep it." }
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return OcrResult(pagesRead, skipped, words, written = true)
        } finally { if (tmp.exists()) tmp.delete() }
    }

    /**
     * Writes [list] as invisible text (render mode 3) over [page], each word placed and stretched to cover the box Tesseract found,
     * so selecting and searching land on the right words. Letters the font cannot draw are left out. Returns how many words were written.
     */
    private fun writeWords(d: PDDocument, page: PDPage, font: PDFont, list: List<Word>, imageWidth: Int, imageHeight: Int): Int {
        val frame = PageFrame(page)
        var written = 0
        PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.setRenderingMode(RenderingMode.NEITHER)
            for (w in list) {
                val text = w.text.trim().filter { ch -> try { font.encode(ch.toString()); true } catch (_: Exception) { false } }
                if (text.isEmpty()) continue
                val b = w.boundingBox
                val fx0 = b.x.toFloat() / imageWidth; val fx1 = (b.x + b.width).toFloat() / imageWidth
                val fy0 = b.y.toFloat() / imageHeight; val fy1 = (b.y + b.height).toFloat() / imageHeight
                val heightPt = (fy1 - fy0) * frame.displayedHeight; val widthPt = (fx1 - fx0) * frame.displayedWidth
                if (heightPt < 1f || widthPt < 1f) continue
                val size = heightPt * 0.8f
                val natural = font.getStringWidth(text) / 1000f * size
                if (natural <= 0f) continue
                val baseline = fy1 - (fy1 - fy0) * 0.2f
                val (ox, oy) = frame.point(fx0, baseline)
                // a page turned clockwise by /Rotate needs its text turned the other way round in the file to read upright
                val angle = Math.toRadians(frame.turn.toDouble())
                cs.beginText()
                cs.setFont(font, size)
                cs.setHorizontalScaling((widthPt / natural * 100f).coerceIn(5f, 600f))
                cs.setTextMatrix(Matrix.getRotateInstance(angle, ox, oy))
                cs.showText(text)
                cs.endText()
                written++
            }
        }
        return written
    }
}
