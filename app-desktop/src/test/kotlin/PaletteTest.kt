import leaf.app.AppState
import leaf.app.RecentFiles
import leaf.app.nextSelectable
import leaf.app.pageJumpCommand
import leaf.app.paletteCommands
import leaf.app.parsePageJump
import leaf.app.rankCommands
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The command palette: what is offered, how words are matched, and that choosing a command really does the thing. */
class PaletteTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 20_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun cmds(s: AppState) = paletteCommands(s, {}, {})
    private fun titles(s: AppState, q: String) = rankCommands(cmds(s), q).map { it.title }

    @Test fun withNothingOpenOnlyOpenAndThemeAndUnbuiltToolsExist() {
        val s = AppState()
        val ids = cmds(s).map { it.id }
        assertTrue("open" in ids); assertFalse("find" in ids); assertFalse("rotate" in ids); assertFalse("save" in ids)
    }

    @Test fun otherWordsFindTheToolAndSayItIsNotThereYet() {
        val s = AppState()
        for ((word, tool) in listOf("shrink" to "Compress", "ocr" to "Scan to text", "password" to "Protect", "divide" to "Split", "signature" to "Fill and sign")) {
            val hit = rankCommands(cmds(s), word).first { it.title == tool }
            assertFalse(hit.available, "$tool is not built"); assertEquals("Not in Leaf yet.", hit.note)
        }
    }

    @Test fun combineFindsMergeWhichIsBuilt() {
        val hit = rankCommands(cmds(AppState()), "combine").first()
        assertEquals("Merge PDFs", hit.title); assertTrue(hit.available)
    }

    @Test fun theTitleBeatsASynonymAndEveryWordMustMatch() {
        val s = AppState(); s.open(report, wait = true)
        assertEquals("Save a copy", titles(s, "save copy").first())
        assertEquals("Save", titles(s, "save").first(), "a title that is just the word comes first")
        assertTrue(titles(s, "save zzzz").isEmpty())
        assertEquals("Find in this document", titles(s, "search").first())
        s.doc!!.close()
    }

    @Test fun saveOnlyWorksWhenThereIsSomethingToSave() {
        val s = AppState(); s.open(report, wait = true)
        assertFalse(cmds(s).first { it.id == "save" }.available)
        s.rotate(); idle(s)
        assertTrue(cmds(s).first { it.id == "save" }.available)
        assertTrue(cmds(s).first { it.id == "undo" }.available)
        s.doc!!.close()
    }

    @Test fun choosingCommandsDoesTheWork() {
        val s = AppState(); s.open(report, wait = true)
        cmds(s).first { it.id == "rotate" }.run(); idle(s); assertEquals(1, s.revision)
        cmds(s).first { it.id == "undo" }.run(); idle(s); assertFalse(s.doc!!.dirty)
        cmds(s).first { it.id == "find" }.run(); assertTrue(s.searchOpen)
        val z = s.zoom; cmds(s).first { it.id == "zoomin" }.run(); assertTrue(s.zoom > z)
        cmds(s).first { it.id == "theme-Dark" }.run(); assertEquals(leaf.ui.theme.ThemeChoice.Dark, s.themeChoice)
        assertFalse(cmds(s).first { it.id == "theme-Dark" }.available, "already in use")
        s.doc!!.close()
    }

    @Test fun pageNumbersBecomeGoToPage() {
        assertEquals(12, parsePageJump("12")); assertEquals(12, parsePageJump("page 12")); assertEquals(3, parsePageJump("Go to page 3")); assertEquals(7, parsePageJump("p. 7"))
        assertNull(parsePageJump("page")); assertNull(parsePageJump("12 apples")); assertNull(parsePageJump(""))
        val s = AppState(); assertNull(pageJumpCommand(s, "3"), "no document, no page jump")
        s.open(report, wait = true)
        val ok = pageJumpCommand(s, "page 3")!!; assertTrue(ok.available); ok.run(); assertEquals(2, s.scrollRequest)
        val far = pageJumpCommand(s, "9999")!!; assertFalse(far.available); assertTrue(far.note!!.contains("pages"))
        s.doc!!.close()
    }

    @Test fun recentFilesAreListedAndOpenable() {
        val dir = Files.createTempDirectory("leaf-pal").toFile()
        val r = RecentFiles(dir); r.record(report, 11)
        val s = AppState(r)
        val c = cmds(s).first { it.group == "Recent files" }
        assertEquals("leaf-test-1-report.pdf", c.title)
        c.run(); idle(s); assertEquals("leaf-test-1-report.pdf", s.doc!!.sourceName)
        assertEquals("leaf-test-1-report.pdf", titles(s, "report").first())
        s.doc!!.close()
    }

    @Test fun arrowKeysSkipCommandsThatCannotBeChosenAndWrap() {
        val a = listOf(false, true, false, true, true)
        assertEquals(1, nextSelectable(a, -1, 1)); assertEquals(3, nextSelectable(a, 1, 1)); assertEquals(1, nextSelectable(a, 4, 1))
        assertEquals(4, nextSelectable(a, 1, -1)); assertEquals(-1, nextSelectable(listOf(false, false), 0, 1))
    }

    @Test fun settingsCommandsWork() {
        val s = AppState()
        cmds(s).first { it.id == "settings" }.run(); assertTrue(s.settingsOpen)
        assertEquals("Reduce motion", cmds(s).first { it.id == "motion" }.title)
        cmds(s).first { it.id == "motion" }.run(); assertTrue(s.reduceMotion)
        assertEquals("Allow animation", cmds(s).first { it.id == "motion" }.title)
        assertTrue("clear-recent" !in cmds(s).map { it.id }, "nothing to clear")
        assertEquals("Open settings", titles(s, "preferences").first())
    }

    @Test fun anEmptyQueryKeepsTheBuildOrder() {
        val s = AppState()
        assertEquals(cmds(s).map { it.id }, rankCommands(cmds(s), "").map { it.id })
    }
}
