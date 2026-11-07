import leaf.pdf.MarkupKind
import leaf.pdf.Note
import leaf.pdf.NoteInfo
import leaf.pdf.NoteKind
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import leaf.pdf.summariseNotes
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotesSummaryTest {
    private fun n(page: Int, kind: NoteKind, text: String, top: Float) = NoteInfo("x", page, kind, 0, text, PageRect(0.1f, top, 0.5f, top + 0.02f))

    @Test fun emptyListSaysThereAreNoNotes() { assertTrue(summariseNotes("a.pdf", emptyList()).contains("This PDF has no notes.")) }

    @Test fun groupsByPageInOrderAndReadingOrderWithinAPage() {
        val s = summariseNotes("r.pdf", listOf(n(2, NoteKind.Comment, "late", 0.5f), n(0, NoteKind.Highlight, "bee  \n colony", 0.6f), n(0, NoteKind.Comment, "first", 0.1f), n(0, NoteKind.Drawing, "", 0.3f)))
        val lines = s.lines()
        assertEquals("Notes in r.pdf", lines[0]); assertEquals("4 notes on 2 pages", lines[1])
        assertEquals(listOf("", "Page 1", "- Comment: first", "- Drawing", "- Highlight: bee colony", "", "Page 3", "- Comment: late"), lines.drop(2).dropLast(1))
    }

    @Test fun oneNoteIsSingular() { assertTrue(summariseNotes("a.pdf", listOf(n(0, NoteKind.Comment, "hi", 0.1f))).contains("1 note on 1 page")) }

    @Test fun realNotesMadeInLeafAppearInTheSummary() = Pdf.open(File("../testdata/leaf-test-1-report.pdf")).use { d ->
        d.addNotes(listOf(Note.Comment(0, 0xFFFF00, PagePoint(0.2f, 0.2f), "Check the dates"), Note.Markup(1, 0xFFFF00, MarkupKind.Highlight, listOf(PageRect(0.1f, 0.2f, 0.4f, 0.22f)))))
        val s = summariseNotes("report.pdf", d.view.allNotes())
        assertTrue(s.contains("Page 1") && s.contains("- Comment: Check the dates") && s.contains("Page 2"), s)
    }
}
