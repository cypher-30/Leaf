import leaf.pdf.jvm.Pdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Safety copies and reopening them: the unsaved changes come back, the file on disk is untouched until Save. */
class RecoveredDocumentTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun dir() = Files.createTempDirectory("leaf-recovered").toFile().also { it.deleteOnExit() }
    private fun copy(d: File = dir()) = File(d, "plan.pdf").also { report.copyTo(it) }

    @Test fun aKeptCopyHasTheUnsavedChangesAndSurvivesTheDocumentClosing() {
        val f = copy(); val kept = File(dir(), "recovery/keep.pdf")
        Pdf.open(f).use { d ->
            d.deletePage(0); d.deletePage(0)
            assertTrue(d.dirty); d.keepCopy(kept)
            assertTrue(kept.isFile)
            d.deletePage(0); d.keepCopy(kept) // replaces the earlier copy
        }
        assertEquals(8, Pdf.open(kept).use { it.view.pageCount }, "three pages gone from 11, kept after the document was closed and its work folder removed")
        assertEquals(11, Pdf.open(f).use { it.view.pageCount }, "the file on disk was never touched")
        assertFalse(File(kept.path + ".tmp").exists())
    }

    @Test fun reopeningARecoveredCopyIsDirtyWritesIntoTheOriginalOnSaveAndUndoGoesBackToTheDisk() {
        val f = copy(); val kept = File(dir(), "keep.pdf")
        Pdf.open(f).use { d -> d.rotatePage(1, 90); d.deletePage(0); d.keepCopy(kept) }
        val before = f.readBytes()
        Pdf.openRecovered(f, kept, f.name).use { r ->
            assertTrue(r.dirty, "shows as having unsaved changes"); assertEquals(10, r.view.pageCount); assertEquals(f.name, r.sourceName)
            assertTrue(before.contentEquals(f.readBytes()), "opening it changed nothing on disk")
            assertTrue(r.canUndo); r.undo(); assertEquals(11, r.view.pageCount); assertFalse(r.dirty, "undo goes back to exactly what is on disk"); r.redo(); assertTrue(r.dirty)
            r.save(); assertFalse(r.dirty)
        }
        assertEquals(10, Pdf.open(f).use { it.view.pageCount }, "Save wrote the recovered changes into the original")
    }

    @Test fun withNoOriginalItOpensAsAWorkingCopy() {
        val kept = File(dir(), "keep.pdf"); Pdf.open(copy()).use { d -> d.deletePage(0); d.keepCopy(kept) }
        Pdf.openRecovered(null, kept, "Plan.pdf").use { r ->
            assertEquals(10, r.view.pageCount); assertEquals("Plan.pdf", r.sourceName)
            val e = runCatching { r.save() }.exceptionOrNull(); assertTrue(e != null, "no file to save into")
            val out = File(dir(), "out.pdf"); r.saveCopy(out); assertEquals(10, Pdf.open(out).use { it.view.pageCount })
        }
    }

    @Test fun theRecoveredCopyFileIsNotConsumedByOpeningIt() {
        val kept = File(dir(), "keep.pdf"); Pdf.open(copy()).use { d -> d.deletePage(0); d.keepCopy(kept) }
        Pdf.openRecovered(null, kept, "Plan.pdf").use { it.deletePage(0) }
        assertTrue(kept.isFile); assertEquals(10, Pdf.open(kept).use { it.view.pageCount })
    }
}
