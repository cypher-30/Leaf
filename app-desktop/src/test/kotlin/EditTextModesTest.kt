import kotlinx.coroutines.runBlocking
import leaf.app.AppState
import leaf.app.EditTextStage
import leaf.app.ToolPanel
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Edit text button: first click works on the page, second shows the panel, third turns it off. */
class EditTextModesTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun until(what: String, f: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!f() && System.nanoTime() < end) Thread.sleep(10); assertTrue(f(), "timed out waiting for $what") }
    private fun ready(): AppState {
        val copy = File(Files.createTempDirectory("leaf-modes").toFile().also { it.deleteOnExit() }, report.name).also { report.copyTo(it) }
        return AppState().also { it.open(copy, wait = true) }
    }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun theButtonTurnsEditTextOnAndASecondClickGoesBackToReading() {
        val s = ready(); val t = s.active!!
        assertEquals(EditTextStage.Off, s.editTextStage)
        s.cycleEditText()
        assertEquals(EditTextStage.OnPage, s.editTextStage); assertEquals(ToolPanel.EditText, t.panel); assertTrue(t.panelHidden, "no side panel on the first click")
        s.cycleEditText()
        assertEquals(EditTextStage.Off, s.editTextStage, "the second click is back to reading"); assertNull(t.panel); assertFalse(s.editTextOpen)
        s.cycleEditText(); s.showPanelAgain(); assertEquals(EditTextStage.Panel, s.editTextStage, "the strip on the right shows the panel")
        s.cycleEditText(); assertEquals(EditTextStage.Off, s.editTextStage, "and the button turns it off from the panel too")
        s.cycleEditText(); assertEquals(EditTextStage.OnPage, s.editTextStage, "and round again")
        done(s)
    }

    @Test fun theLineAndTheWordsSurviveTheSwitchBetweenPageAndPanel() {
        val s = ready(); val t = s.active!!
        s.cycleEditText()
        runBlocking { s.loadRuns(t, 0) }
        s.pickRun(t.textRuns[0]!!.first { it.text == "The Honey Bee" })
        s.typeEditedText("The Bee Honey"); until("the preview") { t.draftOn && t.editCheckFor == "The Bee Honey" }
        s.showPanelAgain() // to the panel
        assertEquals("The Honey Bee", t.pickedRun!!.text); assertEquals("The Bee Honey", t.editedText); assertTrue(t.draftOn, "the page still shows the preview")
        assertNotNull(t.editCheck)
        s.hidePanel() // the panel's own hide arrow goes back to the page
        assertEquals(EditTextStage.OnPage, s.editTextStage); assertTrue(t.draftOn)
        done(s)
    }

    @Test fun theFoldArrowOfThePanelIsTheWayBackToTheOnPageBox() {
        val s = ready(); val t = s.active!!
        s.cycleEditText(); s.showPanelAgain(); assertEquals(EditTextStage.Panel, s.editTextStage)
        s.hidePanel(); assertEquals(EditTextStage.OnPage, s.editTextStage); assertEquals(ToolPanel.EditText, t.panel)
        s.showPanelAgain(); assertEquals(EditTextStage.Panel, s.editTextStage)
        done(s)
    }

    @Test fun openingFromTheHomeCardOrPaletteStartsOnThePageAndAsksForAFileFirst() {
        val s = AppState()
        assertFalse(s.openEditText())
        s.open(report, wait = true)
        assertEquals(EditTextStage.OnPage, s.editTextStage, "opened by the card: on the page")
        assertTrue(s.openEditText(), "choosing it again from the palette shows the panel"); assertEquals(EditTextStage.Panel, s.editTextStage)
        done(s)
    }

    @Test fun switchingToAnotherToolEndsEditTextAndKeepsAPreview() {
        val s = ready(); val t = s.active!!
        s.cycleEditText()
        runBlocking { s.loadRuns(t, 0) }
        s.pickRun(t.textRuns[0]!!.first { it.text == "The Honey Bee" })
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn }
        s.openSearch()
        until("kept") { !t.draftOn && t.doc.dirty }
        assertEquals(EditTextStage.Off, s.editTextStage); assertFalse(t.panelHidden, "the next tool shows its own panel")
        done(s)
    }

    @Test fun escOnThePageCancelsThePreviewThenTurnsTheToolOff() {
        val s = ready(); val t = s.active!!
        s.cycleEditText()
        runBlocking { s.loadRuns(t, 0) }
        s.pickRun(t.textRuns[0]!!.first { it.text == "The Honey Bee" })
        s.typeEditedText("The Bee"); until("the preview") { t.draftOn }
        assertTrue(s.escapePanel()); until("cancelled") { !t.draftOn }
        assertFalse(t.doc.dirty); assertNull(t.pickedRun); assertEquals(EditTextStage.OnPage, s.editTextStage)
        assertTrue(s.escapePanel()); assertEquals(EditTextStage.Off, s.editTextStage)
        done(s)
    }
}
