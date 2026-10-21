import leaf.app.AppState
import leaf.app.PrintPreset
import leaf.app.PrintPresetStore
import leaf.pdf.PdfTools
import leaf.pdf.PrintFit
import leaf.pdf.PrintOptions
import leaf.pdf.PrintSides
import leaf.pdf.PrinterInfo
import leaf.pdf.RangeResult
import leaf.pdf.jvm.PdfBoxTools
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Print page's behaviour and the saved settings, with a pretend printer so nothing is ever sent to a real one. */
class PrintUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(): File = File(Files.createTempDirectory("leaf-print-ui").toFile().also { it.deleteOnExit() }, "Plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 60_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }

    /** Printers as given, and print jobs recorded (not sent). [onPrint] can fail, wait or stop the job. */
    private class Pretend(val list: List<PrinterInfo>, val onPrint: (PrintOptions, File, () -> Boolean) -> Unit = { _, _, _ -> }) : PdfTools by PdfBoxTools {
        val jobs = ArrayList<PrintOptions>(); var snapshot: File? = null; var snapshotPages = 0
        override fun printers() = list
        override fun print(source: File, options: PrintOptions, onProgress: (Int, Int) -> Unit, cancelled: () -> Boolean) {
            jobs += options; snapshot = source; snapshotPages = PdfBoxTools.pageCount(source)
            onPrint(options, source, cancelled)
            onProgress(options.pages.size, options.pages.size)
        }
    }
    private val two = listOf(PrinterInfo("Office laser", true, canTwoSided = true, canBlackAndWhite = true), PrinterInfo("Basic inkjet", false, canTwoSided = false, canBlackAndWhite = false))

    private fun ready(p: Pretend = Pretend(two)): Pair<AppState, Pretend> {
        val s = AppState(tools = p); s.open(copy(), wait = true); s.openPrint(); s.loadPrinters(wait = true); return s to p
    }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }

    @Test fun printNeedsAnOpenFileAndFindsTheDefaultPrinter() {
        assertFalse(AppState(tools = Pretend(two)).openPrint())
        val (s, _) = ready()
        assertTrue(s.printOpen); assertEquals("Office laser", s.printerChosen); assertEquals(2, s.printers!!.size); close(s)
    }

    @Test fun pageChoicesMapToTheRightPages() {
        val (s, _) = ready()
        fun pages() = (s.printPages() as RangeResult.Pages).pages
        assertEquals((0 until 11).toList(), pages())
        s.active!!.currentPage = 3; s.printPagesMode = 1; assertEquals(listOf(3), pages())
        s.printPagesMode = 2; assertEquals(listOf(0, 2, 4, 6, 8, 10), pages()); s.printPagesMode = 3; assertEquals(listOf(1, 3, 5, 7, 9), pages())
        s.printPagesMode = 4; s.printRange = "2-4, 9"; assertEquals(listOf(1, 2, 3, 8), pages())
        s.printRange = "99"; assertTrue((s.printPages() as RangeResult.Problem).message.contains("only 11 pages"))
        s.printRange = ""; assertTrue((s.printPages() as RangeResult.Problem).message.contains("Write the pages")); close(s)
    }

    @Test fun problemsAreInPlainWords() {
        val none = Pretend(emptyList()); val (s, _) = ready(none)
        assertTrue(s.printProblem()!!.contains("found no printers"))
        close(s)
        val (t, _) = ready()
        assertNull(t.printProblem())
        t.printCopies = "0"; assertEquals("Choose between 1 and 99 copies.", t.printProblem()); t.printCopies = ""; assertEquals("Choose between 1 and 99 copies.", t.printProblem())
        t.printCopies = "2"; t.printPagesMode = 4; t.printRange = "x"; assertTrue(t.printProblem()!!.contains("is not a page")); close(t)
    }

    @Test fun printingSendsExactlyWhatWasChosenAndCleansUp() {
        val (s, p) = ready()
        s.printPagesMode = 4; s.printRange = "1-2, 5"; s.printCopies = "3"; s.printFit = PrintFit.Fit; s.printSides = PrintSides.LongEdge; s.printBlackAndWhite = true
        s.printNow(wait = true)
        val o = p.jobs.single()
        assertEquals("Office laser", o.printer); assertEquals(listOf(0, 1, 4), o.pages); assertEquals(3, o.copies); assertEquals(PrintFit.Fit, o.fit)
        assertEquals(PrintSides.LongEdge, o.sides); assertTrue(o.blackAndWhite); assertEquals("Leaf: Plan.pdf", o.jobName)
        assertEquals(11, p.snapshotPages); assertFalse(p.snapshot!!.exists(), "the temporary copy is gone")
        val d = s.printDone; assertNotNull(d); assertEquals(3, d.pages); assertEquals(3, d.copies); assertNull(s.printProgress); assertNull(s.message); close(s)
    }

    @Test fun featuresThePrinterLacksAreNeverAskedFor() {
        val (s, p) = ready()
        s.printerChosen = "Basic inkjet"; s.printSides = PrintSides.ShortEdge; s.printBlackAndWhite = true
        s.printNow(wait = true)
        assertEquals(PrintSides.One, p.jobs.single().sides); assertFalse(p.jobs.single().blackAndWhite); close(s)
    }

    @Test fun unsavedChangesArePrintedAndTheFileIsLeftAlone() {
        val f = copy(); val before = f.readBytes(); val p = Pretend(two); val s = AppState(tools = p)
        s.open(f, wait = true); s.rotate(); idle(s); s.openPrint(); s.loadPrinters(wait = true)
        assertTrue(s.doc!!.dirty); s.printNow(wait = true)
        assertEquals(1, p.jobs.size); assertTrue(before.contentEquals(f.readBytes()), "printing never writes to the file"); close(s)
    }

    @Test fun aPrinterErrorIsReportedAndNothingStaysBusy() {
        val (s, _) = ready(Pretend(two) { _, _, _ -> throw IllegalStateException("The printer did not accept the job. Check that it is on and connected.") })
        s.printNow(wait = true)
        assertEquals("Could not print", s.message?.title); assertTrue(s.message!!.body.contains("did not accept")); assertNull(s.printProgress); assertNull(s.printDone)
        assertNull(s.busy); close(s)
    }

    @Test fun stoppingCancelsTheJobAndSaysSo() {
        val (s, _) = ready(Pretend(two) { _, _, cancelled -> val end = System.nanoTime() + 10_000_000_000L; while (!cancelled() && System.nanoTime() < end) Thread.sleep(2); if (cancelled()) throw CancellationException("Stopped.") })
        val stopper = Thread { val end = System.nanoTime() + 10_000_000_000L; while (s.printProgress == null && System.nanoTime() < end) Thread.sleep(1); Thread.sleep(30); s.stopPrint() }.also { it.start() }
        s.printNow(wait = true); stopper.join()
        assertEquals("Printing stopped", s.message?.title); assertNull(s.printProgress); assertNull(s.printDone); close(s)
    }

    @Test fun presetsAreSavedAppliedReplacedDeletedAndRemembered() {
        val dir = Files.createTempDirectory("leaf-print-presets").toFile().also { it.deleteOnExit() }; val store = PrintPresetStore(dir)
        val p = Pretend(two); val s = AppState(printStore = store, tools = p); s.open(copy(), wait = true); s.openPrint(); s.loadPrinters(wait = true)
        s.printCopies = "2"; s.printFit = PrintFit.Actual; s.printSides = PrintSides.ShortEdge; s.printBlackAndWhite = true; s.printPresetName = "Handout"; s.savePrintPreset()
        assertEquals(listOf("Handout"), s.printPresets.map { it.name }); assertEquals("", s.printPresetName)
        s.printCopies = "1"; s.printFit = PrintFit.Shrink; s.printerChosen = "Basic inkjet"
        s.applyPrintPreset(s.printPresets[0])
        assertEquals("Office laser", s.printerChosen); assertEquals("2", s.printCopies); assertEquals(PrintFit.Actual, s.printFit); assertEquals(PrintSides.ShortEdge, s.printSides); assertTrue(s.printBlackAndWhite)
        s.printCopies = "5"; s.printPresetName = "handout"; s.savePrintPreset(); assertEquals(1, s.printPresets.size, "same name replaces, ignoring case"); assertEquals(5, s.printPresets[0].copies)
        assertEquals(listOf("handout"), PrintPresetStore(dir).list().map { it.name }, "a new session finds it")
        s.deletePrintPreset("HANDOUT"); assertTrue(s.printPresets.isEmpty()); assertTrue(PrintPresetStore(dir).list().isEmpty()); close(s)
    }

    @Test fun aPresetForAPrinterThatIsGoneKeepsTheCurrentOneAndAnOddFileMeansNoPresets() {
        val (s, _) = ready(); s.applyPrintPreset(PrintPreset("Old", "Gone printer", 4, PrintFit.Fit, PrintSides.One, false))
        assertEquals("Office laser", s.printerChosen); assertEquals("4", s.printCopies); close(s)
        val dir = Files.createTempDirectory("leaf-print-presets2").toFile().also { it.deleteOnExit() }; File(dir, "print-presets.properties").writeText("count=zzz\n\u0000garbage")
        assertTrue(PrintPresetStore(dir).list().isEmpty())
        val store = PrintPresetStore(dir); repeat(15) { store.save(PrintPreset("p$it", "x", 1, PrintFit.Shrink, PrintSides.One, false)) }
        assertEquals(PrintPresetStore.MAX, store.list().size); assertEquals("p14", store.list().last().name)
    }

    @Test fun otherPagesCloseThisOneAndDroppingExplains() {
        val (s, _) = ready()
        s.openBatch(); assertFalse(s.printOpen); s.openPrint(); s.openConvert(); assertFalse(s.printOpen); s.openPrint(); s.openProtect(); assertFalse(s.printOpen)
        s.openPrint(); s.openDropped(listOf(copy())); assertEquals("Printing works on the open file", s.message?.title); s.closePrint(); assertFalse(s.printOpen); close(s)
    }
}
