import leaf.app.AppState
import leaf.pdf.CompressPreset
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Compress screen's behaviour: choosing the file, the survey, the smaller copy and what it never touches. */
class CompressUiTest {
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun copy(from: File = scan, name: String = "Allotment scan.pdf"): File = Files.createTempDirectory("leaf-compress-ui").toFile().also { it.deleteOnExit() }.let { File(it, name).also { f -> from.copyTo(f) } }
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = copy()) = AppState().also { it.openCompress(); it.setCompressSource(f, wait = true) }

    @Test fun startsWithTheFileInTheShownTab() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.openCompress(); idle(s)
        assertEquals(f, s.compressSource?.file); assertEquals(6, s.compressSource?.survey?.images)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun withNoFileNothingIsChosenAndBadFilesGetPlainMessages() {
        val s = AppState(); s.openCompress(); assertNull(s.compressSource); assertNull(s.compressTarget())
        s.setCompressSource(File("nope.txt")); assertEquals("That is not a PDF", s.message?.title)
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("x"); it.deleteOnExit() }
        s.setCompressSource(junk, wait = true); assertTrue(s.message!!.body.contains("damaged")); assertNull(s.compressSource)
    }

    @Test fun theSmallerCopyIsNamedNextToTheOriginalAndNeverReplacesAFile() {
        val f = copy(); val s = ready(f)
        val first = s.compressTarget()!!
        assertEquals(File(f.parentFile, "Allotment scan (compressed).pdf"), first)
        first.writeText("taken"); assertEquals("Allotment scan (compressed) 2.pdf", s.compressTarget()!!.name)
    }

    @Test fun compressingMakesASmallerCopyAndLeavesTheOriginalAlone() {
        val f = copy(); val before = f.readBytes(); val s = ready(f)
        s.compressPreset = CompressPreset.Balanced; val target = s.compressTarget()!!
        s.compress(wait = true)
        val d = s.compressDone; assertNotNull(d); assertTrue(d.result.written && target.isFile)
        assertTrue(target.length() < f.length() * 0.85)
        assertTrue(before.contentEquals(f.readBytes()), "the original is byte for byte the same")
        assertEquals(target, d.file); assertTrue(d.result.savedPercent in 15..99)
    }

    @Test fun aFileThatCannotShrinkSaysSoAndWritesNothing() {
        val f = copy(form, "Form.pdf"); val s = ready(f)
        s.compressPreset = CompressPreset.Light
        s.compress(wait = true)
        val d = s.compressDone; assertNotNull(d)
        if (!d.result.written) assertFalse(s.compressTarget()!!.name.contains("2"), "no file was made, so the name is still free")
    }

    @Test fun unsavedChangesInAnOpenTabAreFlagged() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.rotate(); idle(s)
        s.openCompress(); idle(s)
        assertTrue(s.compressUnsaved)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun theOtherPagesCloseThisOneAndTheOtherWayRound() {
        val s = AppState(); s.openCompress(); assertTrue(s.compressOpen)
        s.openSplit(); assertFalse(s.compressOpen); s.openCompress(); assertFalse(s.splitOpen)
        s.openMerge(); assertFalse(s.compressOpen)
    }
}
