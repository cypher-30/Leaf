package leaf.pdf.android

import android.content.Context
import android.graphics.Color
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Runs on the phone: PDFium on Android behind Leaf's PdfView, with the same test files Windows uses. */
@RunWith(AndroidJUnit4::class)
class PdfiumAndroidViewTest {
    private val testCtx: Context = InstrumentationRegistry.getInstrumentation().context
    private val appCtx: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun file(name: String): File = File(appCtx.cacheDir, name).also { f ->
        testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private fun open(name: String, password: String? = null) =
        PdfiumAndroidView.open(appCtx, ParcelFileDescriptor.open(file(name), ParcelFileDescriptor.MODE_READ_ONLY), password)

    @Test fun theReportOpensWithItsPagesSizesAndContents() = open("leaf-test-1-report.pdf").use { v ->
        assertEquals(11, v.pageCount)
        val s = v.pageSize(0)
        assertEquals(595f, s.widthPt, 2f); assertEquals(842f, s.heightPt, 2f) // A4 upright
        val top = v.outline()
        assertTrue(top.isNotEmpty() && top.all { it.title.isNotBlank() }, "contents list")
        assertEquals(24, generateSequence(top) { l -> l.flatMap { it.children }.takeIf { it.isNotEmpty() } }.sumOf { it.size }, "24 entries on two levels, as on Windows")
    }

    @Test fun aPageIsDrawnWithInk() = open("leaf-test-1-report.pdf").use { v ->
        val b = v.renderBitmap(0, 600)
        var ink = 0
        for (y in 0 until b.height step 6) for (x in 0 until b.width step 6) if (b.getPixel(x, y) != Color.WHITE) ink++
        assertEquals(600, b.width); assertTrue(b.height in 840..860, "height ${b.height}")
        assertTrue(ink > 100, "ink $ink")
        val part = v.renderPart(0, 1800f, 300, 300, 400, 300) // zoomed-in piece
        assertEquals(400, part.width); assertEquals(300, part.height)
    }

    @Test fun searchFindsWordsWithBoxesOnThePage() = open("leaf-test-1-report.pdf").use { v ->
        var hits = 0
        for (i in 0 until v.pageCount) {
            val r = v.search(i, "COLONY")
            hits += r.matches.size
            for (m in r.matches) for (b in m.rects) assertTrue(b.left in 0f..1f && b.right > b.left && b.bottom > b.top && b.bottom <= 1f, "box on page")
        }
        assertEquals(30, hits, "same count as PDFium's own find on the phone (spike)")
        val first = (0 until v.pageCount).firstNotNullOf { i -> v.search(i, "colony").matches.firstOrNull() }
        assertTrue(first.snippet.substring(first.matchStart, first.matchEnd).equals("colony", ignoreCase = true), first.snippet)
    }

    @Test fun aScanPageSaysItHasNoText() = open("leaf-test-3-scan.pdf").use { v ->
        val r = v.search(0, "Hosepipes")
        assertTrue(!r.hasText && r.matches.isEmpty())
    }

    @Test fun linksPointInsideAndOutside() = open("leaf-test-1-report.pdf").use { v ->
        val all = (0 until v.pageCount).flatMap { v.links(it) }
        assertTrue(all.isNotEmpty())
        assertTrue(all.any { it.destPage != null } || all.any { it.uri != null })
        for (l in all) assertTrue(l.left in 0f..1f && l.right >= l.left && l.bottom >= l.top)
    }

    @Test fun charsComeInReadingLines() = open("leaf-test-1-report.pdf").use { v ->
        val c = v.chars(0)
        assertTrue(c.count > 50)
        assertTrue(c.lines.filter { it >= 0 }.zipWithNext().all { (a, b) -> b >= a }, "line numbers only grow down the page")
    }

    @Test fun aLockedFileAsksForItsPassword() {
        val missing = assertFailsWith<PasswordNeeded> { open("leaf-test-11-password.pdf") }
        assertTrue(!missing.wrong)
        val wrong = assertFailsWith<PasswordNeeded> { open("leaf-test-11-password.pdf", "nope") }
        assertTrue(wrong.wrong)
        open("leaf-test-11-password.pdf", "leaf-open").use { assertEquals(11, it.pageCount) }
    }

    @Test fun aFileWithLimitsOpensWithoutAPassword() = open("leaf-test-5-limited.pdf").use { v -> assertTrue(v.pageCount > 0) }

    @Test fun closingTwiceIsHarmless() { val v = open("leaf-test-2-form.pdf"); v.close(); v.close() }
}
