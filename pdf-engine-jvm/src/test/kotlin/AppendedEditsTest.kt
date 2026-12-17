import leaf.pdf.FieldKind
import leaf.pdf.FieldSpec
import leaf.pdf.Note
import leaf.pdf.OutlineItem
import leaf.pdf.PageMargins
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.pdf.SanitiseItem
import leaf.pdf.WatermarkSpec
import leaf.pdf.jvm.LeafDocument
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Big files: edits that only add or rearrange are written as an appended (incremental) version; edits that take something away are always
 * written whole, so nothing removed stays inside the file. "Big" is lowered to 0 bytes here so the test files count.
 */
class AppendedEditsTest {
    private val dir = Files.createTempDirectory("leaf-append").toFile().also { it.deleteOnExit() }
    private fun copy(name: String = "leaf-test-1-report.pdf"): File = File("../testdata/$name").copyTo(File(dir, "${System.nanoTime()}-$name"))
    private fun bytes(doc: leaf.pdf.PdfDocument): ByteArray { val f = File(dir, "out-${System.nanoTime()}.pdf"); doc.saveCopy(f); return f.readBytes() }
    private fun eofs(b: ByteArray): Int { val s = String(b, Charsets.ISO_8859_1); var n = 0; var i = s.indexOf("%%EOF"); while (i >= 0) { n++; i = s.indexOf("%%EOF", i + 1) }; return n }
    private fun startsWith(b: ByteArray, prefix: ByteArray) = b.size > prefix.size && prefix.indices.all { b[it] == prefix[it] }
    private fun LeafDocument.appendedCleanly() { assertTrue(lastEditAppended, "appended"); assertNull(lastAppendFailure, "no fall-back: ${lastAppendFailure?.message}") }

    @BeforeTest fun everyFileIsBig() { System.setProperty("leaf.appendFrom", "0") }
    @AfterTest fun back() { System.clearProperty("leaf.appendFrom") }

    @Test fun addingEditsAreAppendedAfterTheOldBytesAndReadBackRight() {
        val src = copy(); val orig = src.readBytes()
        Pdf.open(src).use { doc ->
            doc as LeafDocument
            doc.rotatePage(1, 90); doc.appendedCleanly()
            val one = bytes(doc)
            assertTrue(startsWith(one, orig), "the old bytes come first, untouched"); assertEquals(eofs(orig) + 1, eofs(one), "one update section added")
            assertTrue(one.size - orig.size < 20_000, "only the changed objects are added (${one.size - orig.size} bytes)")

            doc.addNotes(listOf(Note.Comment(0, 0xF4C430, PagePoint(0.5f, 0.5f), "Appended comment"))); doc.appendedCleanly()
            doc.addWatermark(WatermarkSpec("DRAFT"), listOf(2)); doc.appendedCleanly()
            doc.addLink(3, PageRect(0.1f, 0.1f, 0.3f, 0.15f), "https://example.org", null); doc.appendedCleanly()
            doc.addFormField(FieldSpec(FieldKind.Text, "Appended field", 4, PageRect(0.1f, 0.8f, 0.5f, 0.84f))); doc.appendedCleanly()
            doc.cropPages(PageMargins(10f, 10f, 10f, 10f), listOf(5)); doc.appendedCleanly()
            doc.movePage(7, 9); doc.appendedCleanly()
            doc.insertPagesFrom(copy("leaf-test-2-form.pdf"), listOf(0), 0); doc.appendedCleanly()

            val all = bytes(doc)
            assertTrue(startsWith(all, orig)); assertEquals(eofs(orig) + 8, eofs(all), "eight edits, eight update sections")
            Loader.loadPDF(all).use { d ->
                assertEquals(12, d.numberOfPages, "a page was put in front")
                assertEquals(90, d.getPage(2).rotation, "the turned page (now third)")
                assertTrue(d.getPage(1).annotations.any { it.contents == "Appended comment" })
                assertTrue(d.getPage(4).annotations.any { it.subtype == "Link" }, "the link (its page is now fifth)")
                assertTrue(d.documentCatalog.acroForm!!.getField("Appended field") != null)
            }
            // the page pictures come from the appended file too
            assertEquals(12, doc.view.pageCount)
            assertTrue(doc.view.pageSize(2).let { it.widthPt > it.heightPt }, "PDFium sees the turn")
            // undo steps back through the versions as before
            doc.undo(); assertEquals(11, doc.view.pageCount); doc.redo(); assertEquals(12, doc.view.pageCount)
        }
    }

    @Test fun takingSomethingAwayAlwaysWritesTheWholeFileSoNoEarlierVersionStaysInside() {
        val src = copy(); val orig = src.readBytes()
        Pdf.open(src).use { doc ->
            doc as LeafDocument
            doc.addNotes(listOf(Note.Comment(0, 0xF4C430, PagePoint(0.5f, 0.5f), "Private remark"))); doc.appendedCleanly()
            assertTrue(String(bytes(doc), Charsets.ISO_8859_1).contains("Private remark"))
            val id = doc.view.allNotes().first { it.text == "Private remark" }.id
            doc.deleteNote(id); assertFalse(doc.lastEditAppended)
            val after = bytes(doc)
            // one version only, and PDFBox finds no trace of the comment (raw-byte searches cannot fail after a whole rewrite: objects are compressed)
            assertEquals(1, eofs(after), "one version only")
            Loader.loadPDF(after).use { d -> assertTrue(d.pages.none { pg -> pg.annotations.any { it.contents == "Private remark" } }, "the removed comment is gone") }

            doc.rotatePage(0, 90); doc.appendedCleanly()
            doc.deletePage(10); assertFalse(doc.lastEditAppended); assertEquals(1, eofs(bytes(doc)))

            // renaming a contents entry replaces its title: the old title must not stay in the file
            doc.setOutline(listOf(OutlineItem("Secret chapter title", 0, emptyList()))); assertFalse(doc.lastEditAppended)
            doc.rotatePage(0, 90); doc.appendedCleanly()
            doc.setOutline(listOf(OutlineItem("Chapter one", 0, emptyList()))); assertFalse(doc.lastEditAppended)
            val renamed = bytes(doc)
            // one version only (a whole rewrite compresses objects, so searching the raw bytes would prove nothing): the file holds just the new list
            assertEquals(1, eofs(renamed), "one version only")
            Loader.loadPDF(renamed).use { d -> assertEquals(listOf("Chapter one"), d.documentCatalog.documentOutline.children().map { it.title }) }

            doc.rotatePage(0, 90); doc.appendedCleanly()
            doc.sanitise(setOf(SanitiseItem.Details)); assertFalse(doc.lastEditAppended); assertEquals(1, eofs(bytes(doc)))

            doc.rotatePage(0, 90); doc.appendedCleanly()
            doc.eraseText(2, PageRect(0.0f, 0.0f, 1.0f, 0.5f)); assertFalse(doc.lastEditAppended); assertEquals(1, eofs(bytes(doc)))
            assertFalse(startsWith(bytes(doc), orig))
        }
    }

    @Test fun oldVersionsAreLetGoSoTheWorkFolderIsRemovedOnClose() {
        // Appending reads the old version memory-mapped; on Windows a file still mapped cannot be deleted, so a leak would leave the folder behind.
        val root = File(System.getProperty("java.io.tmpdir"), "leaf-work")
        val pid = ProcessHandle.current().pid().toString()
        fun mine() = root.listFiles().orEmpty().filter { it.name.startsWith("$pid-") }.map { it.name }.toSet()
        val before = mine()
        Pdf.open(copy()).use { doc ->
            doc as LeafDocument
            doc.rotatePage(0, 90); doc.appendedCleanly()
            doc.rotatePage(1, 90); doc.appendedCleanly()
            doc.undo(); doc.rotatePage(2, 90); doc.appendedCleanly() // drops the undone version: its file is deleted now
        }
        assertEquals(before, mine(), "no work folder is left after closing")
    }

    @Test fun smallFilesAreWrittenWholeAsBefore() {
        System.clearProperty("leaf.appendFrom") // the real limit (50 MB): the 11-page report is far below it
        val src = copy()
        Pdf.open(src).use { doc ->
            doc as LeafDocument
            doc.rotatePage(0, 90); assertFalse(doc.lastEditAppended); assertEquals(1, eofs(bytes(doc)))
        }
    }

    @Test fun savingAnAppendedVersionOverTheFileKeepsItReadable() {
        val src = copy(); val orig = src.readBytes()
        Pdf.open(src).use { doc ->
            doc.rotatePage(0, 90); doc.addNotes(listOf(Note.Comment(1, 0xF4C430, PagePoint(0.4f, 0.4f), "Kept")))
            doc.save()
        }
        val saved = src.readBytes()
        assertTrue(startsWith(saved, orig)); assertEquals(eofs(orig) + 2, eofs(saved))
        Pdf.open(src).use { d -> assertTrue(d.view.pageSize(0).let { it.widthPt > it.heightPt }); assertTrue(d.view.allNotes().any { it.text == "Kept" }) }
    }
}
