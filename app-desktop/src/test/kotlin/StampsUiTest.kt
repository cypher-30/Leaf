import leaf.app.AppState
import leaf.app.SavedStamp
import leaf.app.StampImages
import leaf.app.StampStore
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Stamps panel: choosing, placing as one undoable picture, today's date, stamps of one's own (kept on this PC), and the Esc steps. */
class StampsUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(): File = File(Files.createTempDirectory("leaf-stamps-ui").toFile().also { it.deleteOnExit() }, "Plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened() = AppState().also { it.open(copy(), wait = true); it.openStamps() }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun pictures(s: AppState) = s.doc!!.view.allNotes().filter { it.kind == NoteKind.Picture }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-stamps-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openStamps()); assertTrue(s.stampsAfterOpen)
        s.open(copy(), wait = true); assertTrue(s.stampsOpen); assertFalse(s.stampsAfterOpen); close(s)
    }

    @Test fun theNotesStampToolOpensTheStampsPanel() {
        val s = AppState(); s.open(copy(), wait = true); s.openNotes()
        s.chooseTool(leaf.app.NoteTool.Stamp); assertTrue(s.stampsOpen); assertNull(s.noteTool); close(s)
    }

    @Test fun everyReadyMadeStampDrawsAPictureWithSeeThroughBackground() {
        for (b in StampImages.builtIn) {
            val png = StampImages.make(b.words, b.rgb, false)!!
            val img = ImageIO.read(png.inputStream())
            assertTrue(img.width > img.height, "${b.words} is wider than tall")
            assertEquals(0, img.getRGB(2, 2) ushr 24, "${b.words}: corner is see-through")
            var ink = 0; for (y in 0 until img.height step 3) for (x in 0 until img.width step 3) if ((img.getRGB(x, y) ushr 24) > 128) ink++
            assertTrue(ink > 200, "${b.words} has ink")
        }
        assertNull(StampImages.make("   ", 0, false), "blank words make no stamp")
    }

    @Test fun theDateIsWrittenInEnglishAndAddsALine() {
        assertEquals("4 NOV 2026", StampImages.dateText(LocalDate.of(2026, 11, 4)))
        val plain = ImageIO.read(StampImages.make("Approved", 0x2F7A4A, false, LocalDate.of(2026, 11, 4))!!.inputStream())
        val dated = ImageIO.read(StampImages.make("Approved", 0x2F7A4A, true, LocalDate.of(2026, 11, 4))!!.inputStream())
        assertTrue(dated.height > plain.height, "a date line makes it taller")
        val other = StampImages.make("Approved", 0x2F7A4A, true, LocalDate.of(2026, 12, 25))!!
        assertNotEquals(StampImages.make("Approved", 0x2F7A4A, true, LocalDate.of(2026, 11, 4))!!.toList(), other.toList(), "another day, another picture")
        assertNotNull(StampImages.make(null, 0x1F5C99, true), "the date-only stamp")
    }

    @Test fun aChosenStampIsPlacedAsOnePictureAndUndoTakesItOff() {
        val s = opened(); val t = s.active!!
        assertNull(s.stampPng(t)); s.chooseStamp("b:0"); assertNotNull(s.stampPng(t))
        val before = pictures(s).size
        s.placeChosen(2, PageRect(0.3f, 0.3f, 0.6f, 0.4f)); idle(s)
        val now = pictures(s); assertEquals(before + 1, now.size); assertEquals(2, now.last().page)
        assertNull(t.stampChosen, "put down, so the next click picks the placed stamp up")
        assertEquals(now.last().id, t.pictureSelected)
        s.undo(); idle(s); assertEquals(before, pictures(s).size); close(s)
    }

    @Test fun theDateToggleChangesWhatWouldBePlaced() {
        val s = opened(); val t = s.active!!; s.chooseStamp("b:1")
        val plain = s.stampPng(t)!!; t.stampDate = true; val dated = s.stampPng(t)!!
        assertNotEquals(plain.toList(), dated.toList()); close(s)
    }

    @Test fun choosingTheSameStampAgainPutsItDownAndEscClimbsDownTheSteps() {
        val s = opened(); val t = s.active!!
        s.chooseStamp("b:3"); s.chooseStamp("b:3"); assertNull(t.stampChosen)
        s.chooseStamp("b:3"); assertTrue(s.escapePanel()); assertNull(t.stampChosen); assertTrue(s.stampsOpen, "first Esc puts the stamp down")
        assertTrue(s.escapePanel()); assertFalse(s.stampsOpen, "the next closes the panel"); close(s)
    }

    @Test fun stampsOfOneOwnAreKeptChosenAndDeleted() {
        val s = opened(); val t = s.active!!
        t.stampWords = "   "; assertFalse(s.saveStamp())
        t.stampWords = "  Checked   by Sam "; t.stampInk = 0x1F5C99
        assertTrue(s.saveStamp()); val mine = s.stamps.single()
        assertEquals("Checked by Sam", mine.words); assertEquals("s:${mine.id}", t.stampChosen); assertEquals("", t.stampWords)
        assertNotNull(s.stampPng(t))
        s.deleteStamp(mine.id); assertTrue(s.stamps.isEmpty()); assertNull(t.stampChosen); close(s)
    }

    @Test fun theStoreKeepsWordsAndColourBetweenRuns() {
        val dir = Files.createTempDirectory("leaf-stamp-store").toFile().also { it.deleteOnExit() }
        val a = StampStore(dir); val one = a.add("Paid in full", 0x2F7A4A); a.add("Zażółć ✓", 0xB4372B)
        val again: List<SavedStamp> = StampStore(dir).list()
        assertEquals(2, again.size)
        assertEquals("Paid in full", again.first { it.id == one.id }.words); assertEquals(0x2F7A4A, again.first { it.id == one.id }.rgb)
        assertTrue(again.any { it.words == "Zażółć ✓" && it.rgb == 0xB4372B }, "non-English words survive")
        a.delete(one.id); assertEquals(1, StampStore(dir).list().size)
    }
}
