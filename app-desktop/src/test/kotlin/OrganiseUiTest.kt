import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The Organise page's behaviour: choosing pages, each action's effect on the pages and on what stays chosen, saving and adding pages. */
class OrganiseUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf") // 11 pages
    private val form = File("../testdata/leaf-test-2-form.pdf") // 2 pages
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready() = AppState().also { it.open(report, wait = true); it.openOrganise() }
    private fun texts(s: AppState) = (0 until s.doc!!.view.pageCount).map { s.doc!!.view.text(it).trim() }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun clickCtrlAndShiftChoosePages() {
        val s = ready()
        s.selectPage(2); assertEquals(setOf(2), s.selection)
        s.selectPage(4, ctrl = true); assertEquals(setOf(2, 4), s.selection)
        s.selectPage(2, ctrl = true); assertEquals(setOf(4), s.selection, "ctrl-click again lets go")
        s.selectPage(6); s.selectPage(9, shift = true); assertEquals(setOf(6, 7, 8, 9), s.selection)
        s.selectPage(1, shift = true); assertEquals(setOf(1, 2, 3, 4, 5, 6), s.selection, "the range runs from the last plain click")
        s.selectAllPages(); assertEquals(11, s.selection.size); s.clearSelection(); assertTrue(s.selection.isEmpty())
        s.selectPage(50); assertTrue(s.selection.isEmpty(), "a page that does not exist is ignored")
        done(s)
    }

    @Test fun deleteRemovesTheChosenPagesAndKeepsAtLeastOne() {
        val s = ready(); val orig = texts(s)
        s.selectPage(0); s.selectPage(2, ctrl = true); s.deleteSelection(); idle(s)
        assertEquals(9, s.doc!!.view.pageCount); assertEquals(orig[1], texts(s)[0]); assertTrue(s.selection.isEmpty())
        s.selectAllPages(); s.deleteSelection(); idle(s)
        assertEquals(9, s.doc!!.view.pageCount, "not every page can go"); assertTrue(s.message!!.body.contains("at least one page"))
        s.undo(); idle(s); assertEquals(11, s.doc!!.view.pageCount)
        done(s)
    }

    @Test fun copyTurnAndTheCopiesStayChosen() {
        val s = ready(); val orig = texts(s)
        s.selectPage(1); s.duplicateSelection(); idle(s)
        assertEquals(12, s.doc!!.view.pageCount); assertEquals(orig[1], texts(s)[2]); assertEquals(setOf(2), s.selection)
        s.turnSelection(90); idle(s); assertEquals(setOf(2), s.selection); assertTrue(s.doc!!.view.pageSize(2).widthPt > s.doc!!.view.pageSize(1).widthPt, "the copy is now turned, the original is not")
        done(s)
    }

    @Test fun movingByDragAndByButtonsKeepsThePagesChosen() {
        val s = ready(); val orig = texts(s)
        s.selectPage(0); s.moveSelectionBefore(4); idle(s)
        assertEquals(orig[0], texts(s)[3]); assertEquals(setOf(3), s.selection)
        s.nudgeSelection(-1); idle(s); assertEquals(orig[0], texts(s)[2]); assertEquals(setOf(2), s.selection)
        s.nudgeSelection(1); idle(s); s.nudgeSelection(1); idle(s); assertEquals(setOf(4), s.selection)
        repeat(4) { s.undo(); idle(s) }; assertEquals(orig, texts(s)); assertFalse(s.doc!!.dirty)
        done(s)
    }

    @Test fun reverseAndBlankPage() {
        val s = ready(); val orig = texts(s)
        s.reversePages(); idle(s); assertEquals(orig.reversed(), texts(s))
        s.undo(); idle(s)
        s.selectPage(4); s.insertBlank(); idle(s)
        assertEquals(12, s.doc!!.view.pageCount); assertEquals("", texts(s)[5]); assertEquals(setOf(5), s.selection)
        done(s)
    }

    @Test fun savingTheChosenPagesAsANewFileLeavesThisOneAlone() {
        val s = ready(); s.selectPage(1); s.selectPage(2, ctrl = true)
        val out = File.createTempFile("pages", ".pdf").also { it.delete(); it.deleteOnExit() }
        s.extractSelection(out, wait = true)
        assertTrue(out.isFile); assertEquals(2, leaf.pdf.jvm.PdfBoxTools.pageCount(out)); assertFalse(s.doc!!.dirty); assertEquals("Saved 2 pages", s.message?.title)
        done(s)
    }

    @Test fun addingPagesFromAnotherFileGoesAfterTheLastChosenPage() {
        val s = ready(); s.selectPage(3)
        s.insertFromFile(form, wait = true)
        assertEquals(13, s.doc!!.view.pageCount); assertEquals(setOf(4, 5), s.selection)
        s.insertFromFile(report, wait = true); assertEquals("That is this file", s.message?.title); assertEquals(13, s.doc!!.view.pageCount)
        s.insertFromFile(File("x.txt"), wait = true); assertEquals("That is not a PDF", s.message?.title)
        done(s)
    }

    /** F042: a page shown sideways is found and chosen; nothing turns until "Turn them upright", which puts it back in one step. */
    @Test fun sidewaysPagesAreFoundThenTurnedOnRequest() {
        val s = ready()
        val upright = s.doc!!.view.pageSize(2)
        s.turnSelection(90, setOf(2)); idle(s)
        assertEquals(upright.heightPt, s.doc!!.view.pageSize(2).widthPt, 0.5f, "page 3 now shows sideways")
        s.findSidewaysPages(wait = true); idle(s)
        assertEquals(mapOf(2 to 270), s.active!!.uprightTurns); assertEquals(setOf(2), s.selection)
        assertEquals(1, s.doc!!.revision, "finding turns nothing")
        assertTrue(s.message!!.title == "Found 1 page to turn" && s.message!!.body.contains("A quarter turn left: page 3"), s.message!!.body)
        s.turnFoundUpright(); idle(s)
        assertEquals(upright.widthPt, s.doc!!.view.pageSize(2).widthPt, 0.5f); assertEquals(2, s.doc!!.revision, "one undoable step")
        s.findSidewaysPages(wait = true); idle(s)
        assertEquals("Every page is the right way up", s.message!!.title)
        done(s)
    }

    /** F047: the question after choosing the file: which pages, and where (after the chosen pages, after a page, after every few pages). */
    @Test fun addingPagesAsksWhichAndWhere() {
        val s = ready(); s.selectPage(1)
        s.askInsert(form, wait = true); idle(s)
        val a = s.insertAsk!!; assertEquals(2, a.pages)
        assertEquals(listOf(0, 1) to listOf(2), s.insertChoice().getOrThrow(), "default: all pages after the chosen page")
        s.insertRange = "5"; assertTrue(s.insertChoice().isFailure, "a page the other file does not have")
        s.insertRange = "2"; s.insertWhere = 1; assertTrue(s.insertChoice().isFailure, "no page typed yet")
        s.insertAfterPage = "0"; assertEquals(listOf(1) to listOf(0), s.insertChoice().getOrThrow())
        s.insertWhere = 2; s.insertEvery = "5"; assertEquals(listOf(1) to listOf(5, 10), s.insertChoice().getOrThrow())
        s.confirmInsert(wait = true); idle(s)
        assertEquals(null, s.insertAsk); assertEquals(13, s.doc!!.view.pageCount); assertEquals(1, s.doc!!.revision, "one undoable step")
        assertTrue(s.message!!.title.startsWith("Added 1 page 2 times"))
        s.askInsert(form, wait = true); idle(s); s.cancelInsert(); assertEquals(null, s.insertAsk); assertEquals(13, s.doc!!.view.pageCount)
        done(s)
    }

    /** F038: the chosen pages come out and the other file's pages go where the first of them was, in one undoable step. */
    @Test fun replacingTheChosenPagesWithPagesFromAnotherPdf() {
        val s = ready(); val orig = texts(s)
        s.askReplace(form, wait = true); idle(s)
        assertEquals(null, s.insertAsk, "nothing chosen: nothing to replace"); assertEquals("Choose the pages to replace", s.message!!.title)
        s.selectPage(3); s.selectPage(5, shift = true) // pages 4-6
        s.askReplace(form, wait = true); idle(s)
        assertEquals(listOf(3, 4, 5), s.insertAsk!!.replacing)
        s.insertRange = "9"; assertTrue(s.insertChoice().isFailure, "a page the other file does not have")
        s.insertRange = "2"; s.confirmInsert(wait = true); idle(s)
        assertEquals(null, s.insertAsk); assertEquals(9, s.doc!!.view.pageCount); assertEquals(1, s.doc!!.revision, "one undoable step")
        val f2 = leaf.pdf.jvm.Pdf.open(form).use { it.view.text(1).trim() }
        assertEquals(orig.subList(0, 3) + f2 + orig.subList(6, 11), texts(s))
        assertEquals(setOf(3), s.selection, "the new page is chosen"); assertEquals("Replaced 3 pages", s.message!!.title)
        s.undo(); idle(s); assertEquals(orig, texts(s))
        assertEquals("pages 4-6, 9", leaf.pdf.pageListText(listOf(5, 3, 4, 8))); assertEquals("page 1", leaf.pdf.pageListText(listOf(0)))
        done(s)
    }

    @Test fun homeCardWithNoFileAsksForOneThenOpensOrganise() {
        val s = AppState(); assertFalse(s.openOrganise())
        s.open(report, wait = true); assertTrue(s.organiseOpen, "it opens as soon as the file is open")
        done(s)
    }

    @Test fun leavingTheFileLeavesOrganiseAndEachTabKeepsItsOwnChoice() {
        val s = ready(); s.selectPage(2); s.open(form, wait = true); assertFalse(s.organiseOpen)
        assertTrue(s.selection.isEmpty()); s.show(s.tabs[0]); assertEquals(setOf(2), s.selection)
        s.openOrganise(); s.showHome(); assertFalse(s.organiseOpen)
        done(s)
    }

    @Test fun organiseEditsMakeTheFileUnsavedAndSavingWritesThem() {
        val f = File.createTempFile("org", ".pdf").also { report.copyTo(it, overwrite = true); it.deleteOnExit() }
        val s = AppState(); s.open(f, wait = true); s.openOrganise(); s.selectPage(0); s.deleteSelection(); idle(s)
        assertTrue(s.doc!!.dirty); s.save(); idle(s); assertFalse(s.doc!!.dirty); assertEquals(10, leaf.pdf.jvm.PdfBoxTools.pageCount(f))
        done(s)
    }
}
