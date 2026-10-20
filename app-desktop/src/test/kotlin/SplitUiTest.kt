import leaf.app.AppState
import leaf.pdf.SplitMode
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Split screen's behaviour: choosing the file, the plan that follows the options, and writing the new files. */
class SplitUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private fun copy(): File = Files.createTempDirectory("leaf-split-ui").toFile().also { it.deleteOnExit() }.let { File(it, "Report.pdf").also { f -> report.copyTo(f) } }
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = copy()) = AppState().also { it.openSplit(); it.setSplitSource(f, wait = true) }

    @Test fun startsWithTheFileInTheShownTab() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.openSplit(); idle(s)
        assertEquals(f, s.splitSource?.file); assertEquals(11, s.splitSource?.pageCount)
        s.tabs.toList().forEach { it.close() }
    }

    @Test fun withNoFileThePlanIsEmptyUntilOneIsChosen() {
        val s = AppState(); s.openSplit(); assertNull(s.splitSource); assertNull(s.splitPlan)
        s.setSplitSource(File("nope.txt")); assertEquals("That is not a PDF", s.message?.title)
        val junk = File.createTempFile("junk", ".pdf").also { it.writeText("x"); it.deleteOnExit() }
        s.setSplitSource(junk, wait = true); assertTrue(s.message!!.body.contains("damaged")); assertNull(s.splitSource)
    }

    @Test fun thePlanAndNamesFollowTheChoices() {
        val s = ready()
        s.splitMode = SplitMode.EveryFewPages; s.splitFew = "4"
        assertEquals(3, s.splitPlan!!.pieces.size); assertEquals(listOf("Report-1", "Report-2", "Report-3"), s.splitNameList)
        s.nameUsePages = true; assertEquals("Report-1-p1-4", s.splitNameList[0])
        s.nameUseName = false; s.nameUseNumber = false; assertEquals("p1-4", s.splitNameList[0])
        s.splitFew = "abc"; assertNotNull(s.splitPlan!!.problem)
        s.splitMode = SplitMode.AfterPages; s.splitAfter = "3, 7"; assertEquals(3, s.splitPlan!!.pieces.size)
    }

    @Test fun splittingWritesIntoANewFolderNextToTheOriginalAndNeverReusesOne() {
        val f = copy(); val s = ready(f); val before = f.length()
        s.splitMode = SplitMode.EveryFewPages; s.splitFew = "5"
        assertEquals("Report (split)", s.splitFolder()!!.name)
        s.split(wait = true)
        val done = s.splitDone!!
        assertEquals(3, done.count); assertEquals(listOf("Report-1.pdf", "Report-2.pdf", "Report-3.pdf"), done.folder.list()!!.sorted())
        assertEquals(f.parentFile, done.folder.parentFile); assertEquals(before, f.length(), "the original is not changed")
        assertEquals("Report (split) 2", s.splitFolder()!!.name, "a second split goes to a new folder")
    }

    @Test fun aProblemMeansNothingIsWritten() {
        val f = copy(); val s = ready(f); s.splitMode = SplitMode.PageRanges; s.splitRanges = "4-2"
        s.split(wait = true)
        assertNull(s.splitDone); assertFalse(File(f.parentFile, "Report (split)").exists())
    }

    @Test fun droppingAFileOnTheSplitScreenChoosesIt() {
        val s = AppState(); s.openSplit(); val f = copy()
        s.openDropped(listOf(f)); idle(s)
        assertEquals(f, s.splitSource?.file); assertEquals(0, s.tabs.size)
        s.openDropped(listOf(f, f)); assertEquals("Drop one PDF at a time", s.message?.title)
    }

    @Test fun mergeAndSplitDoNotShowTogether() {
        val s = AppState(); s.openSplit(); s.openMerge(); assertTrue(s.mergeOpen); assertFalse(s.splitOpen)
        s.openSplit(); assertTrue(s.splitOpen); assertFalse(s.mergeOpen)
    }

    @Test fun unsavedChangesInTheTabAreFlagged() {
        val f = copy(); val s = AppState(); s.open(f, wait = true); s.rotate(); idle(s); s.openSplit(); idle(s)
        assertTrue(s.splitUnsaved)
        s.tabs.toList().forEach { it.close() }
    }
}
