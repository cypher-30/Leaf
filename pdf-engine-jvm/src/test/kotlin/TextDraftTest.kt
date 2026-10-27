import leaf.pdf.jvm.Pdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The live preview of a text change: one undo step however many keystrokes, and a draft is never saved or kept as part of the file. */
class TextDraftTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy() = File(Files.createTempDirectory("leaf-draft").toFile().also { it.deleteOnExit() }, "report.pdf").also { report.copyTo(it) }
    private fun titles(d: leaf.pdf.PdfDocument) = d.view.textRuns(0).filter { it.fontSize == 40f }.map { it.text }

    @Test fun manyDraftsReplaceEachOtherAndKeepingThemIsOneUndoStep() {
        Pdf.open(copy()).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            assertFalse(d.hasDraft)
            for (t in listOf("The", "The Bee", "The Bee Honey", "Bee Honey Bee")) d.draftText(0, id, t, redraw = false) // the same id every time: it comes from the version before the draft
            assertTrue(d.hasDraft); assertEquals(listOf("Bee Honey Bee"), titles(d))
            d.commitDraft(); assertFalse(d.hasDraft)
            assertTrue(d.canUndo); d.undo()
            assertEquals(listOf("The Honey Bee"), titles(d), "one Undo went back past every keystroke"); assertFalse(d.canUndo)
        }
    }

    @Test fun cancellingGoesBackAndLeavesNothingToRedo() {
        Pdf.open(copy()).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            d.draftText(0, id, "The Bee", false); d.draftText(0, id, "The Bee Honey", false)
            d.cancelDraft()
            assertFalse(d.hasDraft); assertEquals(listOf("The Honey Bee"), titles(d)); assertFalse(d.dirty, "back to exactly what was opened")
            assertFalse(d.canUndo); assertFalse(d.canRedo, "Redo must not offer a half-typed draft")
            d.cancelDraft() // nothing to cancel is not an error
        }
    }

    @Test fun undoDuringADraftDropsItAndAnotherChangeKeepsItAsTheStepBefore() {
        Pdf.open(copy()).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            d.draftText(0, id, "The Bee", false)
            d.undo(); assertFalse(d.hasDraft); assertEquals(listOf("The Honey Bee"), titles(d)); assertFalse(d.canRedo, "Redo must not offer a half-typed draft")
            d.draftText(0, id, "The Bee", false)
            d.rotatePage(1, 90)                                    // a different change: the draft is kept, then rotated
            assertFalse(d.hasDraft); assertEquals(listOf("The Bee"), titles(d))
            d.undo(); assertEquals(listOf("The Bee"), titles(d), "first Undo takes back the turn only")
            d.undo(); assertEquals(listOf("The Honey Bee"), titles(d), "the second takes back the text change")
        }
    }

    @Test fun savingWritesTheVersionBeforeTheDraftUntilTheDraftIsKept() {
        val f = copy()
        Pdf.open(f).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            d.draftText(0, id, "The Bee Honey", false)
            d.save()
            assertEquals(listOf("The Honey Bee"), Pdf.open(f).use { titles(it) }, "the draft is not in the file")
            assertTrue(d.dirty, "the draft is still unsaved"); assertTrue(d.hasDraft)
            val kept = File(f.parentFile, "kept.pdf"); d.keepCopy(kept)
            assertEquals(listOf("The Honey Bee"), Pdf.open(kept).use { titles(it) }, "nor in the safety copy")
            d.commitDraft(); d.save()
            assertEquals(listOf("The Bee Honey"), Pdf.open(f).use { titles(it) }); assertFalse(d.dirty)
        }
    }

    @Test fun aDraftThatCannotBeShownGoesBackToThePageAndSaysWhy() {
        Pdf.open(copy()).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            assertEquals(leaf.pdf.TextEditKind.SameFont, d.draftText(0, id, "The Bee", redraw = false).kind); assertTrue(d.hasDraft)
            val needsRedraw = d.draftText(0, id, "The Honey Bee Café", redraw = false)
            assertEquals(leaf.pdf.TextEditKind.Redraw, needsRedraw.kind)
            assertFalse(d.hasDraft, "a redraw is not shown unless it was allowed"); assertEquals(listOf("The Honey Bee"), titles(d)); assertFalse(d.dirty)
            assertEquals(leaf.pdf.TextEditKind.Impossible, d.draftText(0, "t99999", "x", redraw = true).kind)
            assertFalse(d.hasDraft); assertFalse(d.canUndo)
        }
    }

    @Test fun aRedrawDraftWorksTheSameWayAndALaterDraftCanGoBackToSameFont() {
        Pdf.open(copy()).use { d ->
            val id = d.view.textRuns(0).first { it.text == "The Honey Bee" }.id
            d.draftText(0, id, "The Honey Bee Caf\u00e9", redraw = true)
            assertEquals(listOf("The Honey Bee Caf\u00e9"), titles(d))
            d.draftText(0, id, "The Bee", redraw = false) // typed the letter away again: same font once more
            assertEquals(listOf("The Bee"), titles(d))
            d.cancelDraft(); assertEquals(listOf("The Honey Bee"), titles(d))
        }
    }
}
