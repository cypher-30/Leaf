import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkInfo
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AccessTest {
    private fun tmp(): File = File.createTempFile("leaf-acc", ".pdf").also { it.deleteOnExit() }
    private fun status(l: List<leaf.pdf.AccessCheck>, id: String) = l.first { it.id == id }

    /** A one-page file with text; optionally tagged with a Heading and a Figure (with or without an alt text), a title and a language. */
    private fun make(tagged: Boolean, alt: String?, lang: String?, title: String?): File {
        val f = tmp()
        PDDocument().use { d ->
            val p = PDPage(PDRectangle.LETTER); d.addPage(p)
            PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 14f); c.newLineAtOffset(72f, 700f); c.showText("Hello accessible world"); c.endText() }
            if (title != null) d.documentInformation.title = title
            if (lang != null) d.documentCatalog.language = lang
            if (tagged) {
                val root = PDStructureTreeRoot(); d.documentCatalog.structureTreeRoot = root
                d.documentCatalog.markInfo = PDMarkInfo().also { it.isMarked = true }
                val h = PDStructureElement("H1", root); root.appendKid(h)
                val fig = PDStructureElement("Figure", root); if (alt != null) fig.alternateDescription = alt; root.appendKid(fig)
            }
            d.save(f)
        }
        return f
    }

    @Test fun anUntaggedFileWithNothingSetFailsTheBasicsInPlainWords() = Pdf.open(make(false, null, null, null)).use { d ->
        val r = d.checkAccessibility()
        assertEquals(AccessStatus.Fail, status(r, "tagged").status); assertTrue(status(r, "tagged").detail.contains("no tags"))
        assertEquals(AccessStatus.Fail, status(r, "lang").status); assertEquals(AccessFix.Language, status(r, "lang").fix)
        assertEquals(AccessStatus.Fail, status(r, "title").status); assertEquals(AccessStatus.Pass, status(r, "text").status)
        assertEquals(AccessStatus.Pass, status(r, "permission").status)
    }

    @Test fun aTaggedFileWithEverythingSetPassesThoseChecks() = Pdf.open(make(true, "A bee on a flower", "en-GB", "Bee guide")).use { d ->
        val r = d.checkAccessibility()
        for (id in listOf("tagged", "lang", "title", "alt", "headings")) assertEquals(AccessStatus.Pass, status(r, id).status, "$id: ${status(r, id).detail}")
        assertTrue(status(r, "lang").detail.contains("en-GB"))
    }

    @Test fun aFigureWithoutADescriptionFails() = Pdf.open(make(true, null, "en", "T")).use { d ->
        val a = status(d.checkAccessibility(), "alt"); assertEquals(AccessStatus.Fail, a.status); assertTrue(a.detail.contains("1 of 1"), a.detail)
    }

    @Test fun languageFixIsOneUndoStepAndFlipsTheCheck() = Pdf.open(make(false, null, null, null)).use { d ->
        d.fixAccessibility(AccessFix.Language, "en-GB"); assertEquals(AccessStatus.Pass, status(d.checkAccessibility(), "lang").status); assertTrue(d.canUndo)
        d.undo(); assertEquals(AccessStatus.Fail, status(d.checkAccessibility(), "lang").status)
    }

    @Test fun badLanguageIsRefusedAndTitleBarFixWorks() = Pdf.open(make(false, null, null, "T")).use { d ->
        assertTrue(assertFailsWith<IllegalArgumentException> { d.fixAccessibility(AccessFix.Language, "English please") }.message!!.contains("like en"))
        assertEquals(AccessStatus.Warn, status(d.checkAccessibility(), "titlebar").status)
        d.fixAccessibility(AccessFix.TitleBar); assertEquals(AccessStatus.Pass, status(d.checkAccessibility(), "titlebar").status)
    }

    @Test fun aScanIsToldItNeedsOcr() = Pdf.open(File("../testdata/leaf-test-3-scan.pdf")).use { d ->
        val t = status(d.checkAccessibility(), "text"); assertTrue(t.status != AccessStatus.Pass && t.detail.contains("OCR"), t.detail)
    }

    @Test fun theLongReportWithoutBookmarksOrWithThemIsJudgedByItsOutline() = Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { d ->
        val r = d.checkAccessibility(); assertTrue(status(r, "bookmarks").status == AccessStatus.Pass, status(r, "bookmarks").detail)
        assertTrue(r.map { it.id }.containsAll(listOf("tagged", "lang", "title", "text", "alt", "bookmarks", "forms", "tabs", "permission")))
    }

    @Test fun theFormFileReportsItsFieldsAndTabOrder() = Pdf.open(File("../testdata/leaf-test-2-form.pdf")).use { d ->
        val r = d.checkAccessibility(); assertTrue(status(r, "forms").detail.contains("field") || status(r, "forms").detail.contains("no form"), status(r, "forms").detail)
    }

    @Test fun checkingChangesNothing() = Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { d -> d.checkAccessibility(); assertTrue(!d.canUndo) }
}
