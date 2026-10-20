import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Merge screen's behaviour: building the list, ordering, page ranges, and writing the result. */
class MergeUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private fun loaded(vararg f: File) = AppState().also { it.openMerge(); it.addMergeFiles(f.toList(), wait = true) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }

    @Test fun addingFilesReadsPageCountsAndKeepsOrder() {
        val s = loaded(report, form, scan)
        assertEquals(listOf("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf"), s.mergeItems.map { it.file.name })
        assertEquals(11, s.mergeItems[0].pageCount); assertEquals(s.mergeItems.sumOf { it.pageCount }, s.mergePageTotal)
    }

    @Test fun notPdfsAndDamagedFilesAreSkippedWithAPlainMessage() {
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("nope"); it.deleteOnExit() }
        val txt = File.createTempFile("note", ".txt").also { it.deleteOnExit() }
        val s = loaded(report, junk, txt)
        assertEquals(1, s.mergeItems.size)
        assertTrue(s.message!!.body.contains(junk.name) && s.message!!.body.contains("not PDFs"), s.message!!.body)
        val t = loaded(txt); assertEquals("That is not a PDF", t.message!!.title); assertEquals(0, t.mergeItems.size)
    }

    @Test fun movingAndRemovingChangeTheOrder() {
        val s = loaded(report, form, scan)
        s.moveMergeItem(0, 2); assertEquals(listOf("leaf-test-2-form.pdf", "leaf-test-3-scan.pdf", "leaf-test-1-report.pdf"), s.mergeItems.map { it.file.name })
        s.moveMergeItem(2, 99); assertEquals("leaf-test-1-report.pdf", s.mergeItems.last().file.name, "dropping past the end puts it last")
        s.moveMergeItem(1, -5); assertEquals("leaf-test-3-scan.pdf", s.mergeItems.first().file.name)
        s.removeMergeItem(s.mergeItems[0]); assertEquals(2, s.mergeItems.size)
    }

    @Test fun aBadRangeBlocksTheMergeAndNamesTheProblem() {
        val s = loaded(report, form)
        s.mergeItems[0].range = "3-1"; assertNull(s.mergePageTotal); assertTrue(s.mergeItems[0].problem!!.contains("backwards"))
        val out = File.createTempFile("blocked", ".pdf"); out.delete()
        s.merge(out, wait = true); assertFalse(out.exists(), "nothing is written while a range is wrong")
        s.mergeItems[0].range = "1-3"; assertEquals(3 + s.mergeItems[1].pageCount, s.mergePageTotal)
    }

    @Test fun mergingWritesTheFileOpensItAndClearsTheList() {
        val s = loaded(report, form)
        s.mergeItems[0].range = "1-2"
        val out = File.createTempFile("result", ".pdf").also { it.delete(); it.deleteOnExit() }
        s.merge(out, wait = true)
        assertTrue(out.isFile); assertEquals(0, s.mergeItems.size); assertFalse(s.mergeOpen)
        val end = System.nanoTime() + 20_000_000_000L
        while (s.doc?.sourceName != out.name && System.nanoTime() < end) Thread.sleep(20)
        assertEquals(out.name, s.doc!!.sourceName, "the result opens in a tab")
        assertEquals(2 + s.tabs[0].doc.view.pageCount - 2, s.doc!!.view.pageCount); assertEquals(4, s.doc!!.view.pageCount, "report pages 1-2 plus the two-page form")
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun failureLeavesTheListAndSaysWhy() {
        val s = loaded(report, form)
        s.merge(File(report.path), wait = true)
        assertTrue(s.message!!.body.contains("different name")); assertEquals(2, s.mergeItems.size); assertTrue(s.mergeOpen)
    }

    @Test fun droppingFilesOnTheMergeScreenAddsThemInsteadOfOpeningTabs() {
        val s = loaded(report)
        s.openDropped(listOf(form)); idle(s)
        assertEquals(2, s.mergeItems.size); assertEquals(0, s.tabs.size)
    }

    @Test fun unsavedChangesInAnOpenTabAreFlagged() {
        val s = AppState(); s.open(report, wait = true); s.rotate(); idle(s)
        s.openMerge(); s.addMergeFiles(listOf(report, form), wait = true)
        assertEquals(listOf("leaf-test-1-report.pdf"), s.mergeUnsavedNames)
        s.tabs.toList().forEach { it.close() }
    }
}
