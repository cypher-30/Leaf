import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepairTest {
    private val dir = Files.createTempDirectory("leaf-repair").toFile().also { it.deleteOnExit() }
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun out(n: String = "fixed.pdf") = File(dir, n)

    private fun threePages(): File {
        val f = File(dir, "three.pdf")
        PDDocument().use { d -> val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (i in 1..3) { val p = PDPage(PDRectangle.LETTER); d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 700f); c.showText("Page number $i"); c.endText() } }
            d.save(f) }
        return f
    }

    @Test fun aCleanFileIsRewrittenWithAllPages() {
        val r = PdfBoxTools.repair(report, out()); assertEquals(11, r.pagesFound); assertEquals(11, r.pagesKept); assertTrue(r.lostPages.isEmpty())
        Pdf.open(out()).use { assertEquals(11, it.view.pageCount) }
    }

    @Test fun aFileWithItsIndexBrokenIsRebuilt() {
        val bytes = threePages().readBytes(); val text = String(bytes, Charsets.ISO_8859_1)
        val bad = text.replace(Regex("startxref\\s+\\d+"), "startxref\n999999").toByteArray(Charsets.ISO_8859_1)   // the pointer to the index is wrong
        val f = File(dir, "badindex.pdf").also { it.writeBytes(bad) }
        val r = PdfBoxTools.repair(f, out()); assertEquals(3, r.pagesKept)
        Pdf.open(out()).use { assertEquals(3, it.view.pageCount) }
        assertTrue(Pdf.open(out()).use { d -> PdfBoxTools.pageTexts(out()).joinToString(" ").contains("Page number 3") })
    }

    @Test fun aFileCutShortKeepsWhatCanBeRead() {
        val all = report.readBytes(); val f = File(dir, "cut.pdf").also { it.writeBytes(all.copyOf(all.size * 6 / 10)) }
        val r = try { PdfBoxTools.repair(f, out("cut-fixed.pdf")) } catch (e: IllegalArgumentException) { assertTrue(e.message!!.isNotBlank()); return }
        assertTrue(r.pagesKept in 1..11, "kept ${r.pagesKept}"); assertEquals(r.pagesFound - r.lostPages.size, r.pagesKept)
        Pdf.open(out("cut-fixed.pdf")).use { assertEquals(r.pagesKept, it.view.pageCount) }
    }

    @Test fun anUnreadablePictureComesOffButItsPageStays() {
        val src = threePages(); val f = File(dir, "badpic.pdf")
        Loader.loadPDF(src).use { d ->
            val p = d.getPage(1); val res = p.resources ?: org.apache.pdfbox.pdmodel.PDResources().also { p.resources = it }
            val bogus = org.apache.pdfbox.cos.COSStream(); bogus.setItem(COSName.TYPE, COSName.XOBJECT); bogus.setItem(COSName.SUBTYPE, COSName.getPDFName("Bogus"))
            val xo = org.apache.pdfbox.cos.COSDictionary(); xo.setItem(COSName.getPDFName("X1"), bogus); res.cosObject.setItem(COSName.XOBJECT, xo)
            d.save(f)
        }
        val r = PdfBoxTools.repair(f, out()); assertEquals(3, r.pagesKept); assertTrue(r.lostPages.isEmpty()); assertEquals(1, r.removedParts)
        val texts = PdfBoxTools.pageTexts(out()); assertTrue(texts[1].contains("Page number 2"), texts.toString())
    }

    @Test fun aPageEntryThatIsNotAPageStillGivesAFileThatOpens() {
        val src = threePages(); val f = File(dir, "notapage.pdf")
        Loader.loadPDF(src).use { d ->
            val kids = d.documentCatalog.cosObject.getCOSDictionary(COSName.PAGES)!!.getCOSArray(COSName.KIDS)!!
            kids.set(1, org.apache.pdfbox.cos.COSInteger.get(7)); d.save(f)
        }
        val r = try { PdfBoxTools.repair(f, out()) } catch (e: IllegalArgumentException) { throw AssertionError("repair refused: ${e.message}") }
        assertTrue(r.pagesKept in 1..3 && r.pagesKept == r.pagesFound - r.lostPages.size, "kept ${r.pagesKept} of ${r.pagesFound}"); Pdf.open(out()).use { assertEquals(r.pagesKept, it.view.pageCount) }
        if (r.lostPages.isNotEmpty()) assertEquals(listOf(1), r.lostPages, "page 2 is the broken one")
        val words = PdfBoxTools.pageTexts(out()).joinToString(" "); assertTrue("Page number 1" in words && "Page number 3" in words, words)
    }

    @Test fun aPageListThatSaysItIsEmptyStillGivesItsPages() {
        val src = threePages(); val f = File(dir, "nocount.pdf")
        Loader.loadPDF(src).use { d ->
            val list = d.documentCatalog.cosObject.getDictionaryObject(COSName.PAGES) as org.apache.pdfbox.cos.COSDictionary
            list.setInt(COSName.COUNT, 0)
            // the page size comes from the list, not from the pages themselves
            list.setItem(COSName.MEDIA_BOX, PDRectangle.A5.cosArray); val kids = list.getDictionaryObject(COSName.KIDS) as org.apache.pdfbox.cos.COSArray
            for (i in 0 until kids.size()) (kids.getObject(i) as org.apache.pdfbox.cos.COSDictionary).removeItem(COSName.MEDIA_BOX)
            d.save(f)
        }
        val r = PdfBoxTools.repair(f, out()); assertEquals(3, r.pagesKept); assertTrue(r.lostPages.isEmpty())
        Pdf.open(out()).use { assertEquals(3, it.view.pageCount); assertEquals(PDRectangle.A5.width, it.view.pageSize(2).widthPt, 0.5f) }
    }

    @Test fun notAPdfGivesAPlainMessageAndNoFile() {
        val f = File(dir, "junk.pdf").also { it.writeText("this is just some text, not a PDF") }
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.repair(f, out("junk-fixed.pdf")) }
        assertTrue(e.message!!.contains("too damaged") || e.message!!.contains("nothing to rebuild") || e.message!!.contains("not a PDF"), e.message); assertFalse(out("junk-fixed.pdf").exists())
    }

    @Test fun aPasswordProtectedFileIsRefusedPlainly() {
        val src = File(dir, "locked.pdf"); PdfBoxTools.addPassword(report, "pw", "", leaf.pdf.PdfPermissions(), src)
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.repair(src, out("locked-fixed.pdf")) }; assertTrue(e.message!!.contains("password") || e.message!!.contains("protected"), e.message)
    }

    @Test fun theOriginalIsNeverChanged() {
        val f = threePages(); val before = f.readBytes(); PdfBoxTools.repair(f, out()); assertTrue(before.contentEquals(f.readBytes()))
    }
}
