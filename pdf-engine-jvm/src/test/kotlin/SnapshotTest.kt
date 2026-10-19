import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Snapshot files, Save, Undo and cleanup: the places a memory-mapped file can break on Windows. */
class SnapshotTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun tempCopy(): Pair<File, File> {
        val dir = Files.createTempDirectory("leaf-snap").toFile()
        return dir to report.copyTo(File(dir, "a.pdf"))
    }
    private fun rotationOnDisk(f: File) = Loader.loadPDF(f).use { it.getPage(0).rotation }
    private fun leafWorkDirs() = File(System.getProperty("java.io.tmpdir"), "leaf-work").listFiles { f -> f.name.startsWith("${ProcessHandle.current().pid()}-") }?.size ?: 0

    @Test fun saveUndoSaveNeverShowsOrWritesTheWrongContent() {
        val (dir, f) = tempCopy()
        Pdf.open(f).use { doc ->
            doc.rotatePage(0, 90)
            doc.save()
            assertEquals(90, rotationOnDisk(f), "first Save writes the rotation")
            assertFalse(doc.dirty)
            doc.undo() // back to the original, which was the file itself before the Save replaced it
            assertTrue(doc.dirty)
            assertTrue(doc.view.render(0, 300).width == 300, "the original version still renders after the file was replaced")
            doc.save()
            assertEquals(0, rotationOnDisk(f), "second Save writes the original (unrotated) page back")
            doc.redo(); doc.save()
            assertEquals(90, rotationOnDisk(f))
            assertTrue(doc.view.render(0, 300).width == 300)
        }
        assertFalse(File(dir, "a.pdf.leaf-tmp").exists(), "no temp file left")
        assertTrue(dir.deleteRecursively(), "everything is unmapped and closed, so the folder can be deleted")
    }

    @Test fun theUsersFileIsNotLockedAfterSaveAndStaysIntactWithoutSave() {
        val (dir, f) = tempCopy()
        val before = f.readBytes()
        Pdf.open(f).use { doc ->
            doc.rotatePage(0, 90); doc.deletePage(1); doc.undo(); doc.undo(); doc.redo()
            assertTrue(f.readBytes().contentEquals(before), "edits never touch the file until Save")
        }
        assertTrue(dir.deleteRecursively())
    }

    @Test fun workFolderIsRemovedOnClose() {
        val before = leafWorkDirs()
        val doc = Pdf.open("t.pdf", report.readBytes())
        doc.rotatePage(0, 90)
        assertEquals(before + 1, leafWorkDirs())
        doc.close()
        assertEquals(before, leafWorkDirs(), "snapshot files are deleted when the document closes")
    }

    @Test fun aClosedViewFailsPlainlyInsteadOfCrashing() {
        val doc = Pdf.open("t.pdf", report.readBytes())
        val v = doc.view
        doc.close()
        assertFailsWith<Exception> { v.render(0, 200) }
        assertFailsWith<Exception> { v.links(0) }
    }

    @Test fun historyIsLimitedToTwentySteps() {
        Pdf.open("t.pdf", report.readBytes()).use { doc ->
            repeat(25) { doc.rotatePage(0, 90) }
            var steps = 0
            while (doc.canUndo) { doc.undo(); steps++ }
            assertEquals(20, steps)
        }
    }

    @Test fun aNonPdfOrEmptyFileIsRefusedAndLeavesNothingBehind() {
        val before = leafWorkDirs()
        assertFailsWith<Exception> { Pdf.open("x.pdf", ByteArray(0)) }
        assertFailsWith<Exception> { Pdf.open("x.pdf", "not a pdf".toByteArray()) }
        assertEquals(before, leafWorkDirs())
    }
}
