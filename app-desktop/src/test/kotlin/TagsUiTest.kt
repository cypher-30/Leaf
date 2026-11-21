import leaf.app.AppState
import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.pdf.PageRect
import leaf.pdf.TagEdit
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F072: the Tags tab: tag the file, describe its picture, mark a table, then mark the file as meeting PDF/UA. */
class TagsUiTest {
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5); javax.swing.SwingUtilities.invokeAndWait { } }

    @Test fun tagDescribeTableAndClaim() {
        val s = AppState(); s.open(File("../testdata/leaf-test-1-report.pdf"), wait = true)
        val t = s.active!!
        assertTrue(s.openAccess()); s.showTags(); s.loadTags(t, wait = true)
        assertEquals(emptyList(), t.tagList, "no tags yet: the tab offers Tag this file")
        s.autoTag(wait = true); idle(s)
        assertEquals(1, t.accessTab); assertTrue(t.tagList!!.size > 50); assertTrue(t.accessNote!!.startsWith("Leaf tagged"))
        assertTrue(s.doc!!.canUndo)

        // the check about pictures points at the picture's tag
        s.loadAccess(t, wait = true)
        val alt = t.accessResults!!.first { it.id == "alt" }
        assertEquals(AccessStatus.Fail, alt.status)
        s.showTag(alt.tag!!); idle(s); Thread.sleep(300); idle(s)
        assertEquals(alt.tag, t.tagChosen)
        assertEquals(t.tagList!!.first { it.id == alt.tag }.page, t.scrollRequest, "the reader is asked to show the picture's page")
        s.editTag(TagEdit.Describe(alt.tag!!, "Three beehives in a field under a yellow sun."), wait = true); idle(s)
        assertEquals("Three beehives in a field under a yellow sun.", t.tagList!!.first { it.id == alt.tag }.alt)

        // mark Table 1 on page 4
        val l = t.tagList!!
        val top = l.first { it.text == "Caste" }.bounds!!; val bottom = l.first { it.text.startsWith("A few weeks") }.bounds!!
        s.startTable(); assertTrue(t.tableMarking)
        s.tableBox(3, PageRect(top.left - 0.01f, top.top - 0.005f, bottom.right + 0.01f, bottom.bottom + 0.005f), wait = true)
        assertEquals(3, t.tableGrid!!.rows.size)
        s.confirmTable(wait = true); idle(s)
        assertTrue(!t.tableMarking); assertNull(t.tableGrid)
        assertTrue(t.tagList!!.any { it.type == "Table" } && t.tagList!!.count { it.type == "TH" } == 4)

        // the charts on later pages are pictures too: describe them, then the claim is offered
        for (f in t.tagList!!.filter { it.type == "Figure" && it.alt.isNullOrBlank() }) { s.editTag(TagEdit.Describe(f.id, "A chart."), wait = true); idle(s) }
        s.loadAccess(t, wait = true)
        val ua = t.accessResults!!.first { it.id == "pdfua" }
        assertEquals(AccessFix.ClaimUa, ua.fix, t.accessResults!!.filter { it.status != AccessStatus.Pass }.joinToString { it.id })
        s.fixAccess(AccessFix.ClaimUa); idle(s); s.loadAccess(t, wait = true)
        assertEquals(AccessStatus.Pass, t.accessResults!!.first { it.id == "pdfua" }.status)
        s.closeAccess(); assertNull(t.tagList)
        s.tabs.toList().forEach { it.close() }
    }
}
