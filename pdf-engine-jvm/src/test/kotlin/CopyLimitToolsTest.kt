import leaf.pdf.CompressPreset
import leaf.pdf.MergeInput
import leaf.pdf.MergeOptions
import leaf.pdf.OcrQuality
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every tool that makes something new out of a file's pages, words or pictures follows the same rule as PDF to text: a file whose owner
 * turned off copying needs its owner password. Without it the tool refuses in plain words; a wrong one is "That password is not right.";
 * nothing is written on refusal; the right one works. Ordinary files need no password.
 */
class CopyLimitToolsTest {
    private val d = File.createTempFile("copylimit", "").apply { delete(); mkdirs() }
    private val limited = File("../testdata/leaf-test-5-limited.pdf").also { require(it.exists()) { "missing ${it.absolutePath}" } }
    private val plain = File("../testdata/leaf-test-1-report.pdf")
    private val owner = "owner-key-9"
    @AfterTest fun clean() { d.deleteRecursively() }

    /** The new file keeps the limit, and the same owner password still lifts it. */
    private fun keepsLimit(f: File) {
        assertTrue(PdfBoxTools.copyLimited(f), "${f.name} still limits copying")
        assertFalse(PdfBoxTools.copyLimited(f, owner), "${f.name}: the owner password still works")
    }

    /** [run] with no password must say "owner password", with a wrong one "That password is not right.", and leave [out] (and [d]) untouched. */
    private fun refuses(out: File, run: (String?) -> Unit) {
        val before = d.listFiles()!!.map { it.name }.toSet()
        val none = runCatching { run(null) }
        assertTrue(none.isFailure && none.exceptionOrNull()!!.message!!.contains("owner password"), "no password: $none")
        val wrong = runCatching { run("not-it") }
        assertEquals("That password is not right.", wrong.exceptionOrNull()?.message)
        assertFalse(out.exists(), "nothing written")
        assertEquals(before, d.listFiles()!!.map { it.name }.toSet(), "no stray files")
    }

    @Test fun merge() {
        val out = File(d, "m.pdf")
        refuses(out) { pw -> PdfBoxTools.merge(listOf(MergeInput(plain, listOf(0)), MergeInput(limited, listOf(0, 1), pw)), MergeOptions(), out) }
        assertEquals(3, PdfBoxTools.merge(listOf(MergeInput(plain, listOf(0)), MergeInput(limited, listOf(0, 1), owner)), MergeOptions(), out))
        assertEquals(3, PdfBoxTools.pageCount(out)); keepsLimit(out)
    }

    @Test fun split() {
        val folder = File(d, "pieces")
        refuses(folder) { pw -> PdfBoxTools.split(limited, listOf(listOf(0), listOf(1)), listOf("a", "b"), folder, ownerPassword = pw) }
        PdfBoxTools.split(limited, listOf(listOf(0), listOf(1)), listOf("a", "b"), folder, ownerPassword = owner).also { assertEquals(2, it.size) }.forEach { keepsLimit(it) }
    }

    @Test fun compress() {
        val out = File(d, "c.pdf")
        refuses(out) { pw -> PdfBoxTools.compress(limited, CompressPreset.Balanced, out, ownerPassword = pw) }
        val r = PdfBoxTools.compress(limited, CompressPreset.Balanced, out, ownerPassword = owner) // may decide it would not be smaller; must not refuse
        if (r.written) keepsLimit(out)
    }

    @Test fun pictures() {
        val folder = File(d, "pics")
        refuses(folder) { pw -> PdfBoxTools.pdfToPictures(limited, listOf(0), PictureFormat.Png, PictureDetail.entries.first(), folder, ownerPassword = pw) }
        assertEquals(1, PdfBoxTools.pdfToPictures(limited, listOf(0), PictureFormat.Png, PictureDetail.entries.first(), folder, ownerPassword = owner).files)
    }

    @Test fun scanToText() {
        PdfBoxTools.dataDir = File(d, "data")
        val out = File(d, "o.pdf")
        // only the refusal is checked here: reading every page of the report would make this test slow
        val before = d.listFiles()!!.map { it.name }.toSet()
        val none = runCatching { PdfBoxTools.ocr(limited, listOf("eng"), OcrQuality.entries.first(), true, out) }
        assertTrue(none.isFailure && none.exceptionOrNull()!!.message!!.contains("owner password"), "no password: $none")
        val wrong = runCatching { PdfBoxTools.ocr(limited, listOf("eng"), OcrQuality.entries.first(), true, out, ownerPassword = "not-it") }
        assertEquals("That password is not right.", wrong.exceptionOrNull()?.message)
        assertFalse(out.exists()); assertEquals(before + "data", d.listFiles()!!.map { it.name }.toSet())
    }

    @Test fun organiseSaveAsNewAndAddPagesFrom() {
        Pdf.open(limited).use { doc ->
            val out = File(d, "x.pdf")
            refuses(out) { pw -> doc.extractPages(listOf(0), out, pw) }
            doc.extractPages(listOf(0, 2), out, owner)
            assertEquals(2, PdfBoxTools.pageCount(out)); keepsLimit(out)
        }
        Pdf.open(plain).use { doc ->
            val n = doc.view.pageCount
            val r = runCatching { doc.insertPagesFrom(limited, listOf(0), n) }
            assertTrue(r.isFailure && r.exceptionOrNull()!!.message!!.contains("owner password"), r.toString())
            assertEquals(n, doc.view.pageCount, "nothing added")
            doc.insertPagesFrom(limited, listOf(0), n, owner)
            assertEquals(n + 1, doc.view.pageCount)
        }
    }

    @Test fun ordinaryFilesNeedNoPassword() {
        val out = File(d, "m.pdf")
        PdfBoxTools.merge(listOf(MergeInput(plain, listOf(0)), MergeInput(plain, listOf(1))), MergeOptions(), out)
        assertEquals(2, PdfBoxTools.pageCount(out))
        // a password typed for a file that does not need one is ignored
        PdfBoxTools.split(plain, listOf(listOf(0)), listOf("a"), File(d, "s"), ownerPassword = "anything")
    }

    /** B005: changing a file with limits used to fail with PDFBox's own words. Now it asks for the owner password and keeps the limits. */
    @Test fun aFileWithLimitsCanBeChangedWithItsOwnerPasswordAndKeepsThem() {
        Pdf.open(limited).use { doc ->
            assertEquals(leaf.pdf.EDIT_LIMITED, runCatching { doc.rotatePage(0, 90) }.exceptionOrNull()?.message)
            assertFalse(doc.unlockForEditing("not-it"))
            assertTrue(doc.unlockForEditing(owner))
            doc.rotatePage(0, 90); doc.rotatePage(1, 90)
            assertEquals(2, doc.revision)
            val copy = File(d, "sc.pdf"); doc.saveCopy(copy)
            keepsLimit(copy)
            doc.undo(); doc.undo()
        }
        Pdf.open(plain).use { doc -> doc.rotatePage(0, 90); assertEquals(1, doc.revision) } // ordinary files need nothing
    }
}
