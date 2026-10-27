import leaf.app.AppState
import leaf.app.NoteTool
import leaf.app.ToolPanel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The right-hand panel (F075): one at a time, each leaving cleanly, and each tab keeps its own. */
class ToolPanelTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun ready(f: File = report) = AppState().also { it.open(f, wait = true) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun onlyOnePanelIsOpenWhicheverOrderTheyAreOpenedIn() {
        val s = ready(form)
        val t = s.active!!
        assertNull(t.panel)
        s.openSearch(); assertEquals(ToolPanel.Find, t.panel)
        s.openNotes(); assertEquals(ToolPanel.Notes, t.panel)
        s.openForm(); assertEquals(ToolPanel.Form, t.panel)
        s.openSign(); assertEquals(ToolPanel.Sign, t.panel)
        s.openRedact(); assertEquals(ToolPanel.Redact, t.panel)
        listOf(t.searchOpen, t.notesOpen, t.formOpen, t.signOpen).forEach { assertFalse(it) }
        assertTrue(t.redactOpen)
        done(s)
    }

    @Test fun theOldPanelTidiesUpWhenAnotherTakesItsPlace() {
        val s = ready()
        s.openNotes(); s.chooseTool(NoteTool.Highlight); assertEquals(NoteTool.Highlight, s.active!!.noteTool)
        s.openSearch()
        assertNull(s.active!!.noteTool, "leaving Add notes puts the tool down")
        s.openSign(); s.chooseSignature("x"); assertEquals("x", s.active!!.signChosen)
        s.openForm()
        assertNull(s.active!!.signChosen, "leaving Sign puts the chosen signature down")
        done(s)
    }

    @Test fun openingThePanelThatIsAlreadyOpenChangesNothing() {
        val s = ready()
        s.openNotes(); s.chooseTool(NoteTool.Highlight)
        assertTrue(s.openNotes())
        assertEquals(NoteTool.Highlight, s.noteTool, "the chosen tool survives a second open")
        done(s)
    }

    @Test fun aRunningRedactionCannotBeReplacedByAnotherPanel() {
        val s = ready()
        s.openRedact()
        val t = s.active!!
        t.redactProgress = 1 to 3
        s.openSearch(); assertEquals(ToolPanel.Redact, t.panel)
        s.openNotes(); assertEquals(ToolPanel.Redact, t.panel)
        s.closeRedact(); assertEquals(ToolPanel.Redact, t.panel, "closing waits for the redaction")
        t.redactProgress = null
        s.openSearch(); assertEquals(ToolPanel.Find, t.panel)
        done(s)
    }

    @Test fun closingOnePanelDoesNotCloseAnother() {
        val s = ready()
        s.openNotes()
        s.closeSearch(); assertEquals(ToolPanel.Notes, s.active!!.panel, "Find was not open")
        s.closeNotes(); assertNull(s.active!!.panel)
        done(s)
    }

    @Test fun escLetsGoOfTheChoiceFirstAndThenClosesThePanel() {
        val s = ready()
        assertFalse(s.escapePanel(), "no panel open: Esc is not ours")
        s.openNotes(); s.chooseTool(NoteTool.Highlight)
        assertTrue(s.escapePanel()); assertNull(s.noteTool); assertEquals(ToolPanel.Notes, s.active!!.panel)
        assertTrue(s.escapePanel()); assertNull(s.active!!.panel)
        s.openSign(); s.chooseSignature("x")
        assertTrue(s.escapePanel()); assertNull(s.active!!.signChosen); assertEquals(ToolPanel.Sign, s.active!!.panel)
        assertTrue(s.escapePanel()); assertNull(s.active!!.panel, "Sign closes on the second Esc too")
        s.openSearch(); assertTrue(s.escapePanel()); assertNull(s.active!!.panel)
        s.openRedact(); assertTrue(s.escapePanel()); assertNull(s.active!!.panel)
        s.openRedact(); s.active!!.redactProgress = 1 to 2
        assertTrue(s.escapePanel()); assertEquals(ToolPanel.Redact, s.active!!.panel, "a running redaction keeps its panel")
        s.active!!.redactProgress = null
        done(s)
    }

    @Test fun eachTabKeepsItsOwnPanel() {
        val s = ready()
        s.openNotes()
        s.open(form, wait = true)
        assertNull(s.active!!.panel, "a new tab starts with no panel")
        s.openSign()
        s.show(s.tabs.first()); assertEquals(ToolPanel.Notes, s.active!!.panel)
        s.show(s.tabs.last()); assertEquals(ToolPanel.Sign, s.active!!.panel)
        done(s)
    }
}
