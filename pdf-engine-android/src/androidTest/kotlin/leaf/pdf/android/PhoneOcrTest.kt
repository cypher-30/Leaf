package leaf.pdf.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.jvm.PdfBoxTools
import leaf.phonetest.phoneTestFile
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 3 on the phone: reading words in a scan with Tesseract4Android, and making a scan smaller. */
@RunWith(AndroidJUnit4::class)
class PhoneOcrTest {
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    private fun out(name: String) = File(cache, "ocr-$name-${System.nanoTime()}.pdf")
    private val scan get() = phoneTestFile("leaf-test-3-scan.pdf")

    @Test fun theSevenBundledLanguagesAreReady() {
        val codes = PdfBoxTools.ocrLanguages().filter { it.bundled }.map { it.code }
        assertEquals(listOf("eng", "swa", "fra", "deu", "spa", "por", "ita"), codes)
        codes.forEach { assertTrue(File(PdfBoxTools.dataDir, "tessdata/$it.traineddata").length() > 1000, "$it copied out of the app") }
    }

    @Test fun aScanBecomesSearchableWithItsOwnWords() {
        assertEquals(0, PdfBoxTools.ocrSurvey(scan).pagesWithText, "the sample scan has no words to start with")
        val target = out("searchable")
        val r = PdfBoxTools.ocr(scan, listOf("eng"), OcrQuality.Standard, true, target)
        assertTrue(r.written && r.pagesRead >= 1 && r.words > 20, "words read: ${r.words} on ${r.pagesRead} pages")
        val text = PDDocument.load(target).use { PDFTextStripper().getText(it) }
        assertTrue(listOf("Hosepipes", "Greenway", "beetroot").any { text.contains(it, ignoreCase = true) }, "a word of the scan is searchable: ${text.take(300)}")
        assertEquals(6, PDDocument.load(target).use { it.numberOfPages }, "no page lost")
        target.delete()
    }

    @Test fun stoppingWritesNothing() {
        val target = out("stopped")
        assertFailsWith<CancellationException> { PdfBoxTools.ocr(scan, listOf("eng"), OcrQuality.Standard, true, target, cancelled = { true }) }
        assertFalse(target.exists()); assertFalse(File(target.path + ".leaf-tmp").exists())
    }

    @Test fun aScanIsMadeSmallerAndKeepsItsPages() {
        val target = out("smaller")
        val r = PdfBoxTools.compress(scan, CompressPreset.Strong, target)
        assertTrue(r.written && r.afterBytes < r.beforeBytes, "smaller: ${r.beforeBytes} -> ${r.afterBytes}")
        assertEquals(6, PDDocument.load(target).use { it.numberOfPages })
        target.delete()
    }
}
