package leaf.pdf.jvm

import com.tom_roush.pdfbox.pdmodel.PDDocument
import leaf.pdf.OcrLanguage
import leaf.pdf.OcrQuality
import leaf.pdf.OcrResult
import leaf.pdf.OcrSurvey
import leaf.pdf.PageTurn
import leaf.pdf.CompressPreset
import leaf.pdf.CompressResult
import leaf.pdf.CompressSurvey
import leaf.pdf.PdfView
import leaf.pdf.PrintOptions
import leaf.pdf.PrinterInfo
import java.io.File

/*
 * Phone stand-ins for the Windows engine's printing (javax.print), reading text from pictures (Tess4J) and finding upside-down
 * pages (Tess4J). Phone round 3 replaces them with Android's print screen and Tesseract4Android; until then they say so plainly.
 */

private fun later(what: String): Nothing = throw UnsupportedOperationException("$what is not on the phone yet. It comes in a later update of Leaf.")

internal object PdfPrinting {
    fun printers(): List<PrinterInfo> = emptyList()
    fun print(source: File, o: PrintOptions, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): Unit = later("Printing")
}

internal object OcrData {
    fun folder(dataDir: File): File = File(dataDir, "tessdata")
    fun languages(dataDir: File): List<OcrLanguage> = emptyList()
}

internal object PdfOcr {
    fun survey(source: File): OcrSurvey = later("Reading text from scans")
    fun readPicture(picture: ByteArray, dataDir: File, languages: List<String>): String = later("Reading text from a picture")
    fun ocr(
        source: File, dataDir: File, languages: List<String>, quality: OcrQuality, skipPagesWithText: Boolean, target: File,
        onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean, onlyPages: Set<Int>? = null, ownerPassword: String? = null,
    ): OcrResult = later("Reading text from scans")
}

internal object PageOrientation {
    fun find(d: PDDocument, view: PdfView, dataDir: File, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<PageTurn> = later("Finding upside-down pages")
}

internal object PdfCompressor {
    fun survey(file: File): CompressSurvey = later("Making files smaller")
    fun compress(source: File, preset: CompressPreset, target: File, onProgress: (Int, Int) -> Unit, ownerPassword: String? = null): CompressResult = later("Making files smaller")
}
