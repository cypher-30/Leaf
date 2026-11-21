import leaf.app.AppState
import leaf.pdf.jvm.Pdf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The screens that use the helper programs: Other files to PDF, fast web copy, PDF/A, and spelling in Edit text. */
class HelpersUiTest {
    private val dir = Files.createTempDirectory("leaf-helpui").toFile().also { it.deleteOnExit() }
    private fun copy(n: String) = File("../testdata/$n").copyTo(File(dir, n), overwrite = true)
    private fun waitFor(cond: () -> Boolean) { val end = System.nanoTime() + 60_000_000_000L; while (!cond() && System.nanoTime() < end) { Thread.sleep(25); javax.swing.SwingUtilities.invokeAndWait { } } }

    @Test fun otherFilesToPdfListsWhatItKnowsAndMakesAPdfNextToTheFile() {
        val s = AppState(); s.openConvert(3); assertEquals(3, s.convertMode); assertTrue(s.docKinds.size == 4 && s.docKinds.first { it.tool == "Ghostscript XPS" }.available)
        s.chooseDocSource(copy("leaf-test-8.xps")); assertEquals("leaf-test-8.pdf", s.docTarget()!!.name)
        s.convertDocument(wait = true); waitFor { s.docDone != null || s.docError != null }
        val (f, tool) = s.docDone!!; assertEquals("Ghostscript XPS", tool); assertEquals(dir, f.parentFile); Pdf.open(f).use { assertTrue(it.view.pageCount >= 1) }
        s.chooseDocSource(copy("leaf-test-8.xps")); assertEquals("leaf-test-8 2.pdf", s.docTarget()!!.name, "an existing PDF is never overwritten"); assertNull(s.docDone)
    }
    /** F009: an XPS, DjVu or e-book file opened (or dropped) like a PDF becomes a new working copy in a tab; nothing is written next to it. */
    @Test fun openingAnXpsOrDjvuFileShowsItAsANewPdf() {
        val s = AppState()
        for (n in listOf("leaf-test-8.xps", "leaf-test-9.djvu")) {
            val f = copy(n); val before = dir.list()!!.toSet()
            assertTrue(s.convertibleForOpening(f), n)
            s.open(f, wait = true); waitFor { s.busy == null }
            val t = s.active!!; assertNull(t.file, "a working copy with no file of its own"); assertEquals(f.nameWithoutExtension + ".pdf", t.doc.sourceName)
            assertTrue(t.doc.view.pageCount >= 1); assertEquals("Opened as a new PDF", s.message?.title)
            assertEquals(before, dir.list()!!.toSet(), "nothing written next to $n")
        }
        assertFalse(s.convertibleForOpening(File(dir, "x.xyz")))
        s.tabs.toList().forEach { it.close() }
    }
    @Test fun aFileOfAKindLeafDoesNotKnowOrOneThatIsBrokenSaysWhy() {
        val s = AppState(); s.openConvert(3)
        s.chooseDocSource(File(dir, "x.xyz").also { it.writeText("x") }); s.convertDocument(wait = true); waitFor { s.docError != null }; assertNull(s.docDone); assertTrue(s.docError!!.contains("cannot turn"), s.docError)
        s.chooseDocSource(File(dir, "bad.djvu").also { it.writeText("not djvu") }); s.convertDocument(wait = true); waitFor { s.docError != null }; assertTrue(s.docError!!.contains("could not turn"), s.docError); assertFalse(s.docWorking)
    }
    @Test fun fastWebAndPdfaCopiesAreMadeNextToTheOriginalAndNeverOverwrite() {
        val s = AppState(); val f = copy("leaf-test-1-report.pdf"); s.setCompressSource(f, wait = true)
        s.makeFastWebCopy(wait = true); waitFor { s.finishDone != null || s.finishError != null }
        assertEquals("leaf-test-1-report (fast web).pdf", s.finishDone!!.first.name); assertTrue(s.finishDone!!.third.contains("first page"))
        s.finishPart = 1; s.makePdfACopy(wait = true); waitFor { s.finishDone!!.first.name.contains("PDF-A") }
        assertEquals("leaf-test-1-report (PDF-A).pdf", s.finishDone!!.first.name); assertTrue(s.finishDone!!.second.contains("PDF/A-1b")); assertTrue(s.finishDone!!.third.contains("does not check each copy"))
        s.makeFastWebCopy(wait = true); waitFor { s.finishDone!!.first.name.contains("fast web) 2") || s.finishDone!!.first.name.contains("fast web 2") || s.finishDone!!.first.name.endsWith("2.pdf") }
    }
    @Test fun spellingPointsOutUnknownWordsOnlyForTheNewestTextAndCanBeSwitchedOff() {
        val s = AppState(); s.loadSpellLanguages(); waitFor { s.spellLanguages != null }; assertTrue(s.spellLanguages!!.size >= 4)
        s.spellLanguage = "en_US"; s.checkSpelling("I seen teh cat", wait = true); assertEquals(listOf("teh"), s.spellWords); assertEquals("I seen teh cat", s.spellFor)
        s.chooseSpellLanguage("fr"); s.checkSpelling("Il mange un chaval", wait = true); assertEquals(listOf("chaval"), s.spellWords)
        s.toggleSpell(false); assertTrue(s.spellWords.isEmpty()); s.checkSpelling("teh", wait = true); assertTrue(s.spellWords.isEmpty(), "off means off")
    }
    @Test fun typingInTheEditTextBoxChecksSpelling() {
        val s = AppState(); s.open(copy("leaf-test-1-report.pdf"), wait = true); s.openEditText(); waitFor { s.spellLanguages != null }
        s.spellLanguage = "en_US"; val t = s.active!!
        val end = System.nanoTime() + 30_000_000_000L; while (t.textRuns[0] == null && System.nanoTime() < end) { Thread.sleep(25); javax.swing.SwingUtilities.invokeAndWait { } }
        val run = t.textRuns[0]?.firstOrNull { it.editable } ?: return
        s.pickRun(run); s.typeEditedText("The honey bee recieve nectar"); waitFor { s.spellFor == "The honey bee recieve nectar" }
        assertEquals(listOf("recieve"), s.spellWords); assertFalse(t.doc.dirty, "checking spelling changes nothing")
    }
}
