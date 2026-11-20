import leaf.app.AppState
import leaf.app.BatchAction
import leaf.app.BatchItem
import leaf.app.BatchRunner
import leaf.app.BatchSettings
import leaf.app.BatchStatus
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The copy limit in the app: every tool that copies asks for the owner password, and changing a file with limits asks for it too (B005). */
class CopyLimitUiTest {
    private val limited = File("../testdata/leaf-test-5-limited.pdf") // the report, copying off, owner password owner-key-9
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val owner = "owner-key-9"
    private fun dir(): File = Files.createTempDirectory("leaf-limit").toFile().also { it.deleteOnExit() }
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun saveAsNewAsksForTheOwnerPasswordAndTheCopyKeepsTheLimit() {
        val s = AppState(); s.open(limited, wait = true); s.openOrganise()
        val out = File(dir(), "pages.pdf")
        s.selectPage(0); s.extractSelection(out, wait = true); idle(s)
        val p = assertNotNull(s.ownerPrompt, "asks for the owner password"); assertFalse(p.wrong); assertFalse(out.exists())
        s.answerOwnerPrompt("not-it"); idle(s)
        assertTrue(assertNotNull(s.ownerPrompt, "asks again").wrong); assertFalse(out.exists())
        s.answerOwnerPrompt(owner); idle(s)
        assertNull(s.ownerPrompt); assertTrue(out.exists())
        assertTrue(PdfBoxTools.copyLimited(out), "the new file keeps the limit")
        done(s)
    }

    @Test fun addingPagesFromALimitedFileAsksFirst() {
        val s = AppState(); s.open(report, wait = true); s.openOrganise()
        val n = s.doc!!.view.pageCount
        s.insertFromFile(limited, wait = true); idle(s)
        assertNotNull(s.ownerPrompt); assertEquals(n, s.doc!!.view.pageCount, "nothing added yet")
        s.cancelOwnerPrompt(); assertNull(s.ownerPrompt)
        s.insertFromFile(limited, wait = true); idle(s); s.answerOwnerPrompt(owner); idle(s)
        assertEquals(n * 2, s.doc!!.view.pageCount)
        done(s)
    }

    @Test fun changingAFileWithLimitsAsksForTheOwnerPasswordAndThenWorks() {
        val s = AppState(); s.open(limited, wait = true); s.openOrganise()
        val w = s.doc!!.view.pageSize(0).widthPt
        s.selectPage(0); s.turnSelection(90); idle(s)
        assertNotNull(s.ownerPrompt, "B005: asks instead of failing with PDFBox's words")
        assertEquals(0, s.doc!!.revision)
        s.answerOwnerPrompt(owner); idle(s)
        assertNull(s.ownerPrompt); assertEquals(1, s.doc!!.revision)
        assertTrue(s.doc!!.view.pageSize(0).widthPt != w, "the page turned")
        done(s)
    }

    @Test fun theSharedGateBlocksUntilAPasswordIsTyped() {
        val s = AppState()
        assertTrue(s.copyLimits.loadNow(limited)); assertFalse(s.copyLimits.loadNow(report))
        assertTrue(s.copyLimits.blocksAny(listOf(report, limited)))
        assertNull(s.copyLimits.passwordFor(limited))
        s.copyLimits.setPassword(limited, owner)
        assertFalse(s.copyLimits.blocks(limited)); assertEquals(owner, s.copyLimits.passwordFor(limited))
        s.copyLimits.setPassword(report, "x"); assertNull(s.copyLimits.passwordFor(report), "an ordinary file is given no password")
    }

    @Test fun batchSkipsLimitedFilesWithoutTheOwnerPasswordAndDoesThemWithIt() {
        PdfBoxTools.dataDir = Files.createTempDirectory("leaf-limit-data").toFile()
        val d = dir()
        val a = File(d, "plain.pdf").also { report.copyTo(it) }; val b = File(d, "limited.pdf").also { limited.copyTo(it) }
        val items = listOf(BatchItem(a), BatchItem(b))
        BatchRunner.run(PdfBoxTools, items, BatchSettings(BatchAction.ToPictures), cancelled = { false })
        assertEquals(BatchStatus.Done, items[0].status)
        assertEquals(BatchStatus.Skipped, items[1].status); assertEquals(BatchRunner.COPY_SKIPPED, items[1].note)
        items.forEach { it.reset() }
        BatchRunner.run(PdfBoxTools, items, BatchSettings(BatchAction.ToPictures, ownerPassword = "not-it"), cancelled = { false })
        assertEquals(BatchStatus.Failed, items[1].status); assertEquals("That password is not right.", items[1].note)
        items.forEach { it.reset() }
        BatchRunner.run(PdfBoxTools, items, BatchSettings(BatchAction.ToPictures, ownerPassword = owner), cancelled = { false })
        assertEquals(listOf(BatchStatus.Done, BatchStatus.Done), items.map { it.status })
    }
}
