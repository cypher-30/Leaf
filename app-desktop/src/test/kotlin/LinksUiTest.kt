import leaf.app.AppState
import leaf.app.linkSays
import leaf.pdf.LinkSpot
import leaf.pdf.PageRect
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Add or edit links panel's behaviour: opening, making a link from a dragged box, refusals shown in the panel, choosing, changing, taking off, Undo. */
class LinksUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(): File = File(Files.createTempDirectory("leaf-links-ui").toFile().also { it.deleteOnExit() }, "Allotment plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened() = AppState().also { it.open(copy(), wait = true); it.openLinks() }
    private fun load(s: AppState) = kotlinx.coroutines.runBlocking { s.loadLinks(s.active!!) }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-links-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openLinks()); assertTrue(s.linksAfterOpen)
        s.open(copy(), wait = true); assertTrue(s.linksOpen); assertFalse(s.linksAfterOpen); close(s)
    }

    @Test fun theBoxesAreOnlyEditableWhileThePanelIsShown() {
        val s = opened()
        assertTrue(s.linksEditing)
        s.hidePanel(); assertTrue(s.linksOpen); assertFalse(s.linksEditing, "folded away: the page's own links work again")
        s.showPanelAgain(); assertTrue(s.linksEditing)
        s.closeLinks(); assertFalse(s.linksOpen); assertFalse(s.linksEditing); close(s)
    }

    @Test fun aDraggedBoxMakesALinkToTheTypedAddress() {
        val s = opened(); val t = s.active!!; load(s)
        val n = t.linkSpots!!.size
        t.linkAddress = "www.example.org/new"
        s.addLinkBox(4, 0.2f, 0.3f, 0.5f, 0.4f); idle(s); load(s)
        assertEquals(n + 1, t.linkSpots!!.size)
        val made = t.linkSpots!!.single { it.uri == "https://www.example.org/new" }
        assertEquals(4, made.page); assertEquals("Opens https://www.example.org/new", linkSays(made))
        assertTrue(t.linkNote!!.startsWith("Link added on page 5")); assertNull(t.linkError)
        s.undo(); idle(s); load(s); assertEquals(n, t.linkSpots!!.size, "Undo takes the link off again"); close(s)
    }

    @Test fun aLinkToAPageNeedsARealPageNumber() {
        val s = opened(); val t = s.active!!; load(s)
        val n = t.linkSpots!!.size
        t.linkKind = 1
        s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); assertTrue(t.linkError!!.contains("page number"), t.linkError)
        t.linkPage = "99"; s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); assertTrue(t.linkError!!.contains("1 to 11"), t.linkError)
        t.linkPage = "0"; s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); assertTrue(t.linkError!!.contains("1 to 11"), t.linkError)
        idle(s); load(s); assertEquals(n, t.linkSpots!!.size, "nothing was made")
        s.active!!.currentPage = 6; s.linkPageHere(); assertEquals("7", t.linkPage); assertEquals(1, t.linkKind)
        s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); idle(s); load(s)
        assertEquals(n + 1, t.linkSpots!!.size); assertNull(t.linkError)
        assertEquals(6, t.linkSpots!!.single { it.page == 0 && it.rect.left > 0.19f && it.rect.left < 0.21f && it.rect.top > 0.29f && it.rect.top < 0.31f }.destPage); close(s)
    }

    @Test fun anAddressLeafWillNotLinkToIsExplainedInThePanelAndNothingIsChanged() {
        val s = opened(); val t = s.active!!; load(s)
        val n = t.linkSpots!!.size; val rev = s.revision
        t.linkAddress = ""; s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); assertTrue(t.linkError!!.startsWith("Type the web"))
        t.linkAddress = "javascript:alert(1)"; s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); idle(s)
        assertTrue(t.linkError!!.contains("javascript"), t.linkError)
        assertNull(s.message, "a refusal is shown in the panel, not as a pop-up"); assertEquals(rev, s.revision); load(s); assertEquals(n, t.linkSpots!!.size)
        t.linkAddress = "www.example.org"; s.addLinkBox(0, 0.2f, 0.3f, 0.5f, 0.4f); idle(s); assertNull(t.linkError, "a good try clears the old complaint"); close(s)
    }

    @Test fun choosingALinkShowsWhereItGoesThenItCanBeChangedOrTakenOff() {
        val s = opened(); val t = s.active!!; load(s)
        val web = t.linkSpots!!.single { it.uri == "https://www.example.org/bees" }
        s.pickLink(web.id); assertEquals(web.id, t.linkPicked); assertEquals(0, t.linkKind); assertEquals("https://www.example.org/bees", t.linkAddress)
        val inside = t.linkSpots!!.first { it.destPage != null }
        s.pickLink(inside.id); assertEquals(1, t.linkKind); assertEquals("${inside.destPage!! + 1}", t.linkPage)
        s.pickLink(inside.id); assertNull(t.linkPicked, "choosing the same one again puts it down")
        val n = t.linkSpots!!.size
        s.pickLink(web.id); t.linkKind = 1; t.linkPage = "9"; s.changePickedLink(); idle(s); load(s)
        assertEquals(n, t.linkSpots!!.size); assertNull(t.linkSpots!!.firstOrNull { it.uri == "https://www.example.org/bees" })
        assertEquals(8, t.linkSpots!!.single { it.page == web.page && kotlin.math.abs(it.rect.left - web.rect.left) < 0.003f && kotlin.math.abs(it.rect.top - web.rect.top) < 0.003f }.destPage)
        assertNull(t.linkPicked, "after a change nothing is chosen (the ids have moved)")
        val victim: LinkSpot = t.linkSpots!!.first { it.page == 1 }
        s.pickLink(victim.id); s.deletePickedLink(); idle(s); load(s)
        assertEquals(n - 1, t.linkSpots!!.size); assertTrue(t.linkNote!!.contains("Link taken off")); close(s)
    }

    @Test fun linkSaysWhatALinkDoesInPlainWords() {
        fun spot(uri: String?, dest: Int?, other: Boolean = false) = LinkSpot("x", 0, PageRect(0f, 0f, 1f, 1f), uri, dest, other)
        assertEquals("Opens https://a.org", linkSays(spot("https://a.org", null)))
        assertEquals("Writes an email to a@b.org", linkSays(spot("mailto:a@b.org", null)))
        assertEquals("Jumps to page 4", linkSays(spot(null, 3)))
        assertTrue(linkSays(spot(null, null, true)).contains("only take it off"))
    }
}
