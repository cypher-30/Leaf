import leaf.app.AppState
import leaf.app.HOME_TASKS
import leaf.app.Jargon
import leaf.app.paletteCommands
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Plain words (F079): every task says in one sentence what it does, and every jargon term has a one-line explanation. */
class PlainWordsTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val scan = File("../testdata/leaf-test-3-scan.pdf")

    /** Words that need explaining. They may not appear in a title or description unless the sentence explains them itself. */
    private val bareJargon = listOf("OCR", "AES", "dpi", "metadata", "annotation", "flatten", "linearise", "linearize", "rasterise", "rasterize")

    @Test fun everyJargonTermHasOneShortSentence() {
        assertTrue(Jargon.terms.isNotEmpty())
        Jargon.terms.forEach { (term, sentence) ->
            assertTrue(sentence.isNotBlank(), "$term needs an explanation")
            assertFalse(sentence.contains('\n'), "$term: one line only")
            assertTrue(sentence.length <= 140, "$term: too long to read at a glance (${sentence.length})")
            assertTrue(sentence.endsWith("."), "$term: a full sentence")
        }
        assertNull(Jargon.explain("not a term"))
        assertNotNull(Jargon.explain("Owner password"))
    }

    @Test fun everyHomeCardSaysWhatItDoes() {
        HOME_TASKS.forEach { t ->
            assertTrue(t.description.isNotBlank() && t.description.endsWith("."), "${t.title}: a one-line sentence")
            assertTrue(t.description.length <= 80, "${t.title}: fits on a card")
            bareJargon.forEach { j -> assertFalse(t.description.contains(j, ignoreCase = true), "${t.title} uses '$j' without explaining it") }
        }
    }

    @Test fun everyPaletteCommandHasAPlainDescription() {
        val withFile = AppState().also { it.open(report, wait = true) }
        val without = AppState()
        try {
            val all = paletteCommands(withFile, {}, {}) + paletteCommands(without, {}, {})
            assertTrue(all.size > 20)
            all.forEach { c ->
                assertTrue(c.description.isNotBlank(), "${c.title}: needs a description")
                assertTrue(c.description.length <= 220, "${c.title}: description too long")
                bareJargon.forEach { j ->
                    assertFalse(c.title.contains(j, ignoreCase = true) || c.description.contains(j, ignoreCase = true), "${c.title} uses '$j' without explaining it")
                }
            }
            listOf(withFile, without).forEach { st ->
                val ids = paletteCommands(st, {}, {}).map { it.id }
                assertEquals(ids.size, ids.toSet().size, "command ids must be unique")
            }
        } finally { withFile.tabs.toList().forEach { it.close() } }
    }

    @Test fun aScanWithNoTextPointsToScanToTextNotToAMissingFeature() {
        val s = AppState().also { it.open(scan, wait = true) }
        try {
            s.openSearch(); s.typeQuery("beetroot")
            val end = System.nanoTime() + 60_000_000_000L
            while ((s.searching || s.searchNote == null) && System.nanoTime() < end) Thread.sleep(20)
            val note = s.searchNote ?: ""
            assertTrue(note.contains("Scan to text"), "the note should name the tool that fixes it: $note")
            assertFalse(note.contains("not in Leaf yet"), "Scan to text exists now: $note")
        } finally { s.tabs.toList().forEach { it.close() } }
    }
}
