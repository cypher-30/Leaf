package leaf.pdf.jvm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import leaf.pdf.OcrLanguage
import leaf.pdf.OcrQuality
import leaf.pdf.OcrResult
import leaf.pdf.OcrSurvey
import leaf.pdf.android.PdfiumAndroidView
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException

/*
 * Reading words from pictures, PHONE version: Tesseract through Tesseract4Android (Apache 2.0) instead of Tess4J, pages drawn by PDFium.
 * Same names and results as pdf-engine-jvm/src/main/kotlin/leaf/pdf/jvm/Ocr.kt, the same seven bundled languages, and the same
 * invisible word layer written over each page. One page at a time (a phone has less memory than a PC).
 */

/** One word Tesseract read: its text, how sure it is (0 to 100) and its box in the picture's pixels. */
internal class OcrWord(val text: String, val confidence: Float, val box: Rect)

internal object OcrData {
    val bundled = listOf("eng" to "English", "swa" to "Swahili", "fra" to "French", "deu" to "German", "spa" to "Spanish", "por" to "Portuguese", "ita" to "Italian")

    /** `tessdata` inside [dataDir]. The bundled models are copied there once (a language already there is left alone); files the person adds sit beside them. */
    fun folder(dataDir: File): File {
        val dir = File(dataDir, "tessdata").also { it.mkdirs() }
        for (code in bundled.map { it.first }) {
            val target = File(dir, "$code.traineddata")
            if (target.isFile && target.length() > 0) continue
            val res = OcrData::class.java.getResourceAsStream("/tessdata/$code.traineddata") ?: continue
            val tmp = File(dir, "$code.traineddata.part")
            res.use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
            tmp.renameTo(target)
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
    /** Tesseract's code for "one word" when walking its results. */
    private const val RIL_WORD = 3

    private fun pageHasText(stripper: PDFTextStripper, d: PDDocument, page: Int): Boolean = try {
        stripper.startPage = page + 1; stripper.endPage = page + 1
        stripper.getText(d).count { !it.isWhitespace() } >= MIN_TEXT_CHARS
    } catch (_: Exception) { false }

    fun survey(source: File): OcrSurvey = PDDocument.load(source).use { d ->
        val stripper = PDFTextStripper()
        OcrSurvey(d.numberOfPages, (0 until d.numberOfPages).count { pageHasText(stripper, d, it) })
    }

    private fun tesseract(dataDir: File, languages: List<String>, dpi: Int): TessBaseAPI {
        val t = TessBaseAPI()
        // Tesseract4Android wants the folder that holds "tessdata"
        if (!t.init(OcrData.folder(dataDir).parentFile!!.absolutePath, languages.joinToString("+"))) {
            t.recycle(); throw IllegalStateException("Leaf could not start reading words in ${languages.joinToString(" and ")}.")
        }
        t.setVariable("user_defined_dpi", dpi.toString())
        return t
    }

    /** The words Tesseract read in [img], most doubtful ones dropped. */
    private fun read(t: TessBaseAPI, img: Bitmap): List<OcrWord> {
        t.setImage(img)
        t.getUTF8Text() // runs the recognition
        val out = ArrayList<OcrWord>()
        val it = t.getResultIterator() ?: return out
        try {
            it.begin()
            do {
                val text = it.getUTF8Text(RIL_WORD) ?: continue
                val conf = it.confidence(RIL_WORD)
                val box = it.getBoundingRect(RIL_WORD)
                if (text.isNotBlank() && conf >= MIN_CONFIDENCE) out += OcrWord(text, conf, box)
            } while (it.next(RIL_WORD))
        } finally { it.delete(); t.clear() }
        return out
    }

    private fun checkLanguages(dataDir: File, languages: List<String>) {
        require(languages.isNotEmpty()) { "Choose at least one language." }
        val folder = OcrData.folder(dataDir)
        val missing = languages.filter { !File(folder, "$it.traineddata").isFile }
        require(missing.isEmpty()) { "Leaf has no language data for ${missing.joinToString()}." }
    }

    /** The words in one picture file, line by line. */
    fun readPicture(picture: ByteArray, dataDir: File, languages: List<String>): String {
        checkLanguages(dataDir, languages)
        val img = BitmapFactory.decodeByteArray(picture, 0, picture.size) ?: throw IllegalArgumentException(PdfImages.NOT_READABLE)
        // Tesseract does better on a picture that is not tiny: small ones are enlarged to about 1200 pixels on the long side, on white
        val long = maxOf(img.width, img.height)
        val use = if (long < 1200) {
            val k = 1200.0 / long
            Bitmap.createBitmap((img.width * k).toInt(), (img.height * k).toInt(), Bitmap.Config.ARGB_8888).also { o ->
                o.eraseColor(Color.WHITE)
                Canvas(o).drawBitmap(img, null, Rect(0, 0, o.width, o.height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        } else img
        val t = tesseract(dataDir, languages, 300)
        val words = try { read(t, use) } finally { t.recycle() }.filter { w -> w.text.any { it.isLetterOrDigit() } }
        // lines: words are put in a line while their middle is within half a word's height of the line's first word
        val lines = ArrayList<MutableList<OcrWord>>(); var lineMid = -1.0; var lineHigh = 0.0
        for (w in words.sortedBy { it.box.top }) {
            val mid = w.box.top + w.box.height() / 2.0
            if (lines.isNotEmpty() && kotlin.math.abs(mid - lineMid) <= 0.5 * lineHigh) lines.last() += w
            else { lines += mutableListOf(w); lineMid = mid; lineHigh = w.box.height().toDouble() }
        }
        return lines.joinToString("\n") { l -> l.sortedBy { it.box.left }.joinToString(" ") { it.text } }.trim()
    }

    fun ocr(
        source: File, dataDir: File, languages: List<String>, quality: OcrQuality, skipPagesWithText: Boolean, target: File,
        onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, onlyPages: Set<Int>? = null, ownerPassword: String? = null,
    ): OcrResult {
        checkLanguages(dataDir, languages)
        val password = PdfProtect.requireMayCopy(source, ownerPassword)
        val tmp = File(target.path + ".leaf-tmp")
        try {
            var pagesRead = 0; var words = 0; var skipped = 0
            (if (password == null) PDDocument.load(source) else PDDocument.load(source, password)).use { d ->
                val total = d.numberOfPages
                val stripper = PDFTextStripper()
                val todo = (0 until total).filter { (onlyPages == null || it in onlyPages) && !(skipPagesWithText && pageHasText(stripper, d, it)) }
                skipped = (0 until total).count { it !in todo && (onlyPages == null || it in onlyPages) }
                if (todo.isEmpty()) return OcrResult(0, skipped, 0, written = false)
                val font = NoteText.bundledFont.inputStream().use { PDType0Font.load(d, it, false) }
                val t = tesseract(dataDir, languages, quality.dpi)
                try {
                    PdfiumAndroidView.openFile(LeafEngine.context, source).use { view ->
                        todo.forEachIndexed { k, pageIndex ->
                            if (cancelled()) throw CancellationException("Stopped.")
                            val size = view.pageSize(pageIndex)
                            val img = view.renderBitmap(pageIndex, (size.widthPt / 72f * quality.dpi).toInt().coerceIn(100, MAX_SIDE_PX))
                            val list = try { read(t, img) } finally { img.recycle() }
                            if (list.isNotEmpty()) { words += writeWords(d, d.getPage(pageIndex), font, list, img.width, img.height); pagesRead++ }
                            onProgress(k + 1, todo.size)
                        }
                    }
                } finally { t.recycle() }
                if (words == 0) return OcrResult(0, skipped, 0, written = false)
                PdfProtect.keepLimits(d, password)
                d.save(tmp)
                require(PDDocument.load(tmp).use { it.numberOfPages } == total) { "The searchable copy lost pages, so Leaf did not keep it." }
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return OcrResult(pagesRead, skipped, words, written = true)
        } finally { if (tmp.exists()) tmp.delete() }
    }

    /**
     * Writes [list] as invisible text (render mode 3) over [page], each word placed and stretched to cover the box Tesseract found,
     * so selecting and searching land on the right words. Letters the font cannot draw are left out. Returns how many words were written.
     */
    private fun writeWords(d: PDDocument, page: PDPage, font: PDFont, list: List<OcrWord>, imageWidth: Int, imageHeight: Int): Int {
        val frame = PageFrame(page)
        var written = 0
        PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.setRenderingMode(RenderingMode.NEITHER)
            for (w in list) {
                val text = w.text.trim().filter { ch -> try { font.encode(ch.toString()); true } catch (_: Exception) { false } }
                if (text.isEmpty()) continue
                val b = w.box
                val fx0 = b.left.toFloat() / imageWidth; val fx1 = b.right.toFloat() / imageWidth
                val fy0 = b.top.toFloat() / imageHeight; val fy1 = b.bottom.toFloat() / imageHeight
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

    /** The longest side of a page picture given to Tesseract (300 dpi on A4 is about 3500): keeps memory in bounds on big pages. */
    private const val MAX_SIDE_PX = 4200
}
