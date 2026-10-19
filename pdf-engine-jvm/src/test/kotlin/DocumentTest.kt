import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocumentTest {
    /** Three pages, each saying "Page N", with an outline Chapter 1 > Section 1.1 on pages 1 and 3. */
    private fun sample(): ByteArray {
        val d = PDDocument()
        repeat(3) { i ->
            val p = PDPage(); d.addPage(p)
            PDPageContentStream(d, p).use { cs ->
                cs.beginText(); cs.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 24f)
                cs.newLineAtOffset(72f, 700f); cs.showText("Page ${i + 1}"); cs.endText()
            }
        }
        val o = PDDocumentOutline(); d.documentCatalog.documentOutline = o
        val c = PDOutlineItem().apply { title = "Chapter 1"; destination = PDPageFitDestination().also { it.page = d.getPage(0) } }
        val s = PDOutlineItem().apply { title = "Section 1.1"; destination = PDPageFitDestination().also { it.page = d.getPage(2) } }
        c.addLast(s); o.addLast(c)
        return ByteArrayOutputStream().also { d.save(it); d.close() }.toByteArray()
    }

    @Test fun rendersTextAndOutline() {
        Pdf.open("t.pdf", sample()).use { doc ->
            val v = doc.view
            assertEquals(3, v.pageCount)
            assertContains(v.text(1), "Page 2")
            val bmp = v.render(0, 300)
            assertEquals(300, bmp.width)
            assertTrue(bmp.bgra.any { it != 0.toByte() && it != 0xFF.toByte() }, "page should contain some ink")
            val o = v.outline()
            assertEquals("Chapter 1", o[0].title); assertEquals(0, o[0].pageIndex)
            assertEquals(2, o[0].children[0].pageIndex)
        }
    }

    @Test fun editUndoRedo() {
        Pdf.open("t.pdf", sample()).use { doc ->
            assertFalse(doc.dirty)
            doc.deletePage(0)
            assertEquals(2, doc.view.pageCount); assertContains(doc.view.text(0), "Page 2"); assertTrue(doc.dirty)
            doc.movePage(0, 2)
            assertContains(doc.view.text(1), "Page 2")
            doc.rotatePage(0, 90)
            doc.undo(); doc.undo(); doc.undo()
            assertEquals(3, doc.view.pageCount); assertContains(doc.view.text(0), "Page 1")
            assertFalse(doc.dirty, "back at the saved state")
            assertTrue(doc.canRedo)
            doc.redo()
            assertEquals(2, doc.view.pageCount)
            doc.rotatePage(0, 90) // new edit clears redo
            assertFalse(doc.canRedo)
        }
    }

    @Test fun saveVersusSaveCopy() {
        val dir = java.nio.file.Files.createTempDirectory("leaf").toFile()
        val f = File(dir, "a.pdf").also { it.writeBytes(sample()) }
        val before = f.readBytes()
        Pdf.open(f).use { doc ->
            doc.rotatePage(1, 90)
            val copy = File(dir, "b.pdf")
            doc.saveCopy(copy)
            assertTrue(f.readBytes().contentEquals(before), "Save a copy must not touch the source")
            Loader.loadPDF(copy).use { assertEquals(90, it.getPage(1).rotation) }
            assertTrue(doc.dirty, "saving a copy leaves the document unsaved")
            doc.save()
            assertFalse(doc.dirty)
            Loader.loadPDF(f).use { assertEquals(90, it.getPage(1).rotation) }
            assertFalse(File(dir, "a.pdf.leaf-tmp").exists())
        }
        dir.deleteRecursively()
    }

    @Test fun cannotDeleteLastPage() {
        Pdf.open("t.pdf", sample()).use { doc ->
            doc.deletePage(0); doc.deletePage(0)
            kotlin.test.assertFailsWith<IllegalArgumentException> { doc.deletePage(0) }
        }
    }

    @Test fun badFileGivesError() {
        kotlin.test.assertFailsWith<Exception> { Pdf.open("x.pdf", "not a pdf".toByteArray()) }
    }
}
