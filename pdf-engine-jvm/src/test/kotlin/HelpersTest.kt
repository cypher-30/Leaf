import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The helper programs: fast web view (qpdf), PDF/A (Ghostscript), other formats to PDF, and spelling (hunspell). These run the real programs. */
class HelpersTest {
    private val dir = Files.createTempDirectory("leaf-helpers").toFile().also { it.deleteOnExit() }
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun kind(tool: String) = PdfBoxTools.documentKinds().first { it.tool == tool }
    private fun text(f: File) = PdfBoxTools.pageTexts(f).joinToString(" ")

    @Test fun fastWebCopyIsLinearizedKeepsEveryPageAndLeavesTheOriginal() {
        val before = report.readBytes(); val out = File(dir, "fast.pdf")
        PdfBoxTools.makeFastWebCopy(report, out)
        assertTrue(out.readBytes().take(2048).toByteArray().toString(Charsets.ISO_8859_1).contains("/Linearized"))
        Pdf.open(out).use { assertEquals(11, it.view.pageCount) }; assertTrue(before.contentEquals(report.readBytes()))
        assertTrue(text(out).contains("Honey Bee"))
    }

    @Test fun fastWebCopyRefusesJunkAndProtectedFilesPlainly() {
        val junk = File(dir, "junk.pdf").also { it.writeText("nope") }
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.makeFastWebCopy(junk, File(dir, "j.pdf")) }.message!!.contains("could not make"))
        assertFalse(File(dir, "j.pdf").exists())
        val locked = File(dir, "locked.pdf"); PdfBoxTools.addPassword(report, "pw", "", leaf.pdf.PdfPermissions(), locked)
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.makeFastWebCopy(locked, File(dir, "l.pdf")) }.message!!.contains("password"))
    }

    @Test fun pdfaCopyIsMarkedHasAnOutputIntentEmbedsItsFontsAndKeepsTheText() {
        val out = File(dir, "a.pdf"); val r = PdfBoxTools.makePdfA(report, out, 2)
        assertEquals(2, r.part)
        Loader.loadPDF(out).use { d ->
            val xmp = d.documentCatalog.metadata!!.exportXMPMetadata().readBytes().toString(Charsets.UTF_8)
            assertTrue(Regex("pdfaid:part=['\"]2['\"]").containsMatchIn(xmp) && Regex("pdfaid:conformance=['\"]B['\"]").containsMatchIn(xmp), "XMP says PDF/A-2b: $xmp")
            assertTrue(d.documentCatalog.outputIntents.isNotEmpty(), "has an output intent")
            val fonts = d.pages.flatMap { p -> p.resources.fontNames.map { p.resources.getFont(it) } }
            assertTrue(fonts.isNotEmpty() && fonts.all { it.isEmbedded }, "every font is embedded")
            assertEquals(11, d.numberOfPages)
        }
        assertTrue(text(out).contains("Honey Bee"))
    }

    @Test fun pdfaRefusesBadPartAndJunk() {
        assertFailsWith<IllegalArgumentException> { PdfBoxTools.makePdfA(report, File(dir, "x.pdf"), 7) }
        val junk = File(dir, "j2.pdf").also { it.writeText("not a pdf") }
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.makePdfA(junk, File(dir, "y.pdf"), 2) }.message!!.contains("could not make"))
    }

    @Test fun xpsBecomesAPdfWithPages() {
        val out = File(dir, "t.pdf"); assertEquals("Ghostscript XPS", PdfBoxTools.convertDocument(File("../testdata/leaf-test-8.xps"), out))
        Pdf.open(out).use { assertTrue(it.view.pageCount >= 1) }
    }

    @Test fun djvuBecomesAPdf() {
        val out = File(dir, "d.pdf"); assertEquals("DjVuLibre", PdfBoxTools.convertDocument(File("../testdata/leaf-test-9.djvu"), out)); Pdf.open(out).use { assertEquals(1, it.view.pageCount) }
    }

    @Test fun officeAndWebAndTextFilesBecomePdfsWithTheirWords() {
        assumeTrue(kind("LibreOffice").available, "LibreOffice is not installed here")
        val txt = File(dir, "note.txt").also { it.writeText("The honey bee visits many flowers.\nSecond line here.") }
        val html = File(dir, "page.html").also { it.writeText("<html><body><h1>Bee page</h1><p>Nectar and pollen.</p></body></html>") }
        val docx = File(dir, "memo.docx"); ZipOutputStream(docx.outputStream()).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
            put("_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
            put("word/document.xml", "<?xml version=\"1.0\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>Quarterly memo about hives</w:t></w:r></w:p></w:body></w:document>")
        }
        for ((f, word) in listOf(txt to "honey bee", html to "Nectar", docx to "Quarterly memo")) {
            val out = File(dir, f.nameWithoutExtension + ".pdf"); assertEquals("LibreOffice", PdfBoxTools.convertDocument(f, out)); assertTrue(text(out).contains(word), "${f.name}: ${text(out)}")
        }
    }

    @Test fun anEbookBecomesAPdfWhenCalibreIsThere() {
        assumeTrue(kind("Calibre").available, "Calibre is not installed here")
        val out = File(dir, "book.pdf"); assertEquals("Calibre", PdfBoxTools.convertDocument(File("../testdata/leaf-test-10.epub"), out)); assertTrue(text(out).contains("honey bee"))
    }

    @Test fun unknownTypesAndEmptyFilesAreRefusedInPlainWords() {
        val e = assertFailsWith<IllegalArgumentException> { PdfBoxTools.convertDocument(File(dir, "x.xyz").also { it.writeText("x") }, File(dir, "x.pdf")) }; assertTrue(e.message!!.contains("cannot turn .xyz"))
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.convertDocument(File(dir, "empty.xps").also { it.writeText("") }, File(dir, "e.pdf")) }.message!!.contains("empty"))
        val broken = File(dir, "broken.djvu").also { it.writeText("this is not a djvu") }
        assertTrue(assertFailsWith<IllegalArgumentException> { PdfBoxTools.convertDocument(broken, File(dir, "b.pdf")) }.message!!.contains("could not turn"))
        assertFalse(File(dir, "b.pdf").exists())
    }

    @Test fun spellingFindsUnknownWordsInTheRightLanguageAndKeepsAccents() {
        val langs = PdfBoxTools.spellLanguages().map { it.code }; assertTrue(langs.containsAll(listOf("en_US", "en_GB", "es_ES", "fr")), langs.toString())
        assertEquals(listOf("teh", "recieve"), PdfBoxTools.misspelledWords("I seen teh cat and teh dog but did not recieve it", "en_US"))
        assertTrue(PdfBoxTools.misspelledWords("The colour of the neighbour's favourite", "en_GB").isEmpty()); assertTrue(PdfBoxTools.misspelledWords("colour", "en_US").contains("colour"))
        assertEquals(listOf("chaval"), PdfBoxTools.misspelledWords("Il mange une pomme éléphant et un chaval", "fr"))
        assertTrue(PdfBoxTools.misspelledWords("", "en_US").isEmpty()); assertFailsWith<IllegalArgumentException> { PdfBoxTools.misspelledWords("hello", "xx_XX") }
    }
}
