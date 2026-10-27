import leaf.app.AppState
import leaf.app.SettingsStore
import leaf.app.ToolPanel
import leaf.app.paletteCommands
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Folding panels away and the reading view: more room for the pages without losing the tool or the file. */
class PanelCollapseTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private fun ready(f: File = report) = AppState().also { it.open(f, wait = true) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun foldingAPanelAwayKeepsTheToolAndAnyWayBackShowsItAgain() {
        val s = ready(); val t = s.active!!
        s.openNotes(); s.chooseTool(leaf.app.NoteTool.Highlight)
        s.hidePanel()
        assertTrue(t.panelHidden); assertEquals(ToolPanel.Notes, t.panel, "the tool is still on"); assertEquals(leaf.app.NoteTool.Highlight, s.noteTool, "and so is its chosen pen")
        s.showPanelAgain(); assertFalse(t.panelHidden)
        s.hidePanel(); s.openNotes(); assertFalse(t.panelHidden, "choosing the same tool again shows it")
        s.hidePanel(); s.openSearch(); assertFalse(t.panelHidden); assertEquals(ToolPanel.Find, t.panel, "another tool brings its own panel")
        s.hidePanel(); s.closeSearch(); assertFalse(t.panelHidden); assertNull(t.panel, "closing resets it")
        s.hidePanel(); assertFalse(t.panelHidden, "nothing to hide when no tool is on")
        done(s)
    }

    @Test fun eachTabFoldsItsOwnPanel() {
        val s = ready(); s.openNotes(); s.hidePanel()
        s.open(form, wait = true); s.openSign()
        assertFalse(s.active!!.panelHidden, "the second file's panel is its own")
        s.show(s.tabs.first()); assertTrue(s.active!!.panelHidden)
        done(s)
    }

    @Test fun readingViewClearsTheToolsAndAnyToolThatNeedsItsPanelEndsIt() {
        val s = ready()
        s.openNotes(); s.enterReadingView()
        assertTrue(s.readingView); assertNull(s.active!!.panel, "the tool was closed, its pen put down")
        s.openSearch(); assertFalse(s.readingView, "Find needs its panel")
        s.toggleReadingView(); assertTrue(s.readingView); s.toggleReadingView(); assertFalse(s.readingView)
        done(s)
    }

    @Test fun escLeavesReadingViewBeforeAnythingElse() {
        val s = ready(); s.enterReadingView()
        assertTrue(s.escapePanel()); assertFalse(s.readingView)
        assertFalse(s.escapePanel(), "nothing left for Esc to do")
        done(s)
    }

    @Test fun readingViewNeedsAFile() {
        val s = AppState(); s.enterReadingView(); assertFalse(s.readingView)
    }

    @Test fun aRunningRedactionKeepsItsToolWhenTheReadingViewFoldsItAway() {
        val s = ready(); s.openRedact(); val t = s.active!!
        t.redactProgress = 1 to 3
        s.enterReadingView()
        assertEquals(ToolPanel.Redact, t.panel, "it could not be closed while running"); assertTrue(t.panelHidden); assertTrue(s.readingView)
        t.redactProgress = null; done(s)
    }

    @Test fun theFoldedPageListIsRememberedForNextTime() {
        val dir = Files.createTempDirectory("leaf-fold").toFile().also { it.deleteOnExit() }
        val a = AppState(settings = SettingsStore(dir)); assertFalse(a.pagesPanelHidden)
        a.pagesPanelHidden = true
        assertTrue(AppState(settings = SettingsStore(dir)).pagesPanelHidden, "kept in settings.properties")
        a.pagesPanelHidden = false
        assertFalse(AppState(settings = SettingsStore(dir)).pagesPanelHidden)
    }

    @Test fun thePaletteOffersReadingViewAndTheFoldedPageList() {
        val s = ready()
        val cmds = paletteCommands(s, {}, {}).associateBy { it.id }
        assertEquals("Reading view", cmds["reading"]!!.title); assertEquals("Hide the page list", cmds["pagelist"]!!.title)
        cmds["reading"]!!.run(); assertTrue(s.readingView); assertEquals("Leave reading view", paletteCommands(s, {}, {}).first { it.id == "reading" }.title)
        cmds["pagelist"]!!.run(); assertTrue(s.pagesPanelHidden); assertEquals("Show the page list", paletteCommands(s, {}, {}).first { it.id == "pagelist" }.title)
        assertTrue(paletteCommands(AppState(), {}, {}).none { it.id == "reading" }, "no file, no reading view")
        done(s)
    }
}
