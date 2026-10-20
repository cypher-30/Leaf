import leaf.app.AppState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Find in this document, driven through the same calls the panel makes. */
class AppStateSearchTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")

    private fun until(what: String, ms: Long = 15_000, cond: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!cond()) { check(System.nanoTime() < end) { "timed out waiting for $what" }; Thread.sleep(10) }
    }
    private fun waitIdle(s: AppState) = until("idle") { s.busy == null }
    private fun finished(s: AppState) = until("search to finish") { !s.searching }

    @Test fun typingFindsMatchesSelectsTheFirstAndAsksTheReaderToScrollThere() {
        val s = AppState(); s.open(report, wait = true)
        s.openSearch(); assertTrue(s.searchOpen)
        s.typeQuery("honey")
        until("hits") { s.hits.isNotEmpty() }; finished(s)
        val expected = (0 until s.doc!!.view.pageCount).sumOf { s.doc!!.view.search(it, "honey").matches.size }
        assertEquals(expected, s.hits.size); assertTrue(expected > 3)
        assertEquals(0, s.currentHit)
        assertNull(s.searchNote)
        assertEquals(s.hits[0].page, s.hitsByPage.entries.minOf { it.key })
        s.doc!!.close()
    }

    @Test fun nextAndPreviousWrapAroundAndMoveTheScrollTarget() {
        val s = AppState(); s.open(report, wait = true)
        s.typeQuery("bee"); until("hits") { s.hits.size > 2 }; finished(s)
        val n = s.hits.size
        s.previousHit(); assertEquals(n - 1, s.currentHit)
        s.nextHit(); assertEquals(0, s.currentHit)
        s.nextHit(); assertEquals(1, s.currentHit)
        assertEquals(s.hits[1].page, s.scrollRequest)
        s.selectHit(n - 1); assertEquals(s.hits[n - 1].page, s.scrollRequest)
        assertTrue(s.scrollFraction in 0f..1f)
        s.doc!!.close()
    }

    @Test fun noMatchAndNoTextEachGetAPlainSentence() {
        val s = AppState(); s.open(report, wait = true)
        s.typeQuery("zzzqqqxxx"); until("note") { s.searchNote != null }; finished(s)
        assertTrue(s.searchNote!!.startsWith("No matches")); assertEquals(0, s.hits.size)
        s.doc!!.close()
        val t = AppState(); t.open(scan, wait = true)
        t.typeQuery("the"); until("note") { t.searchNote != null }; finished(t)
        assertTrue(t.searchNote!!.contains("no text")); t.doc!!.close()
    }

    @Test fun clearingTheBoxClearsEverythingAndClosingStopsASearch() {
        val s = AppState(); s.open(report, wait = true)
        s.typeQuery("bee"); until("hits") { s.hits.isNotEmpty() }; finished(s)
        s.typeQuery(""); assertEquals(0, s.hits.size); assertEquals(-1, s.currentHit); assertNull(s.searchNote)
        s.typeQuery("bee"); s.closeSearch(); Thread.sleep(600)
        assertFalse(s.searchOpen); assertEquals(0, s.hits.size, "a closed panel must not fill in late results")
        s.doc!!.close()
    }

    @Test fun anEditScansAgainAndKeepsTheResultsInStep() {
        val s = AppState(); s.open(report, wait = true)
        s.openSearch(); s.typeQuery("bee"); until("hits") { s.hits.isNotEmpty() }; finished(s)
        val before = s.hits.size
        s.deletePage(); waitIdle(s)
        finished(s)
        assertTrue(s.hits.size <= before)
        assertTrue(s.hits.all { it.page < s.doc!!.view.pageCount })
        s.doc!!.close()
    }

    @Test fun eachTabKeepsItsOwnSearch() {
        val s = AppState(); s.open(report, wait = true)
        s.openSearch(); s.typeQuery("bee"); until("hits") { s.hits.isNotEmpty() }; finished(s)
        val n = s.hits.size
        s.open(form); until("open") { s.doc?.sourceName == "leaf-test-2-form.pdf" }
        assertFalse(s.searchOpen); assertEquals("", s.query); assertEquals(0, s.hits.size, "the new tab starts with no search")
        s.show(s.tabs[0])
        assertTrue(s.searchOpen); assertEquals("bee", s.query); assertEquals(n, s.hits.size, "the first tab still has its results")
        s.tabs.toList().forEach { it.close() }
    }
}
