import leaf.app.AppState
import leaf.pdf.BlankPaper
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** New blank PDF and PDF from the clipboard picture (F057). The real clipboard is not touched: a picture is handed in. */
class NewPdfTest {
    private fun folder() = Files.createTempDirectory("leaf-new").toFile().also { it.deleteOnExit() }
    private fun waitIdle(s: AppState) { var n = 0; while ((s.busy != null || s.tabs.isEmpty()) && n++ < 500) { Thread.sleep(10); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun blankPdfHasOneEmptyPageOfTheChosenPaperAndOpens() {
        val dir = folder(); val s = AppState()
        s.newBlankPdf(BlankPaper.Letter, wait = true, folder = dir); waitIdle(s)
        val made = dir.listFiles()!!.single()
        assertTrue(made.name.contains("Letter"), made.name)
        val tab = assertNotNull(s.active)
        assertEquals(1, tab.doc.view.pageCount)
        assertEquals(612f, tab.doc.view.pageSize(0).widthPt); assertEquals(792f, tab.doc.view.pageSize(0).heightPt)
        assertTrue(tab.doc.blankPages().contains(0), "the new page shows only paper")
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun aSecondBlankPdfNeverReplacesTheFirst() {
        val dir = folder(); val s = AppState()
        s.newBlankPdf(BlankPaper.A4, wait = true, folder = dir); waitIdle(s)
        s.tabs.toList().forEach { it.close() }; val s2 = AppState()
        s2.newBlankPdf(BlankPaper.A4, wait = true, folder = dir); waitIdle(s2)
        assertEquals(2, dir.listFiles()!!.size)
        s2.tabs.toList().forEach { it.close() }
    }

    @Test fun clipboardPictureBecomesAnA4PdfWithThePicture() {
        val dir = folder(); val s = AppState()
        val pic = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).also { g -> g.createGraphics().also { it.color = Color.RED; it.fillRect(0, 0, 400, 300); it.dispose() } }
        s.pdfFromClipboard(wait = true, folder = dir, picture = pic); waitIdle(s)
        assertEquals(1, dir.listFiles()!!.size)
        val tab = assertNotNull(s.active)
        assertEquals(1, tab.doc.view.pageCount)
        assertFalse(tab.doc.blankPages().contains(0), "the picture is on the page")
        s.tabs.toList().forEach { it.close() }
    }
}
