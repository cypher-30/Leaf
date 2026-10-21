package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.pdf.PrintFit
import leaf.pdf.PrintSides
import leaf.pdf.PrinterInfo
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Print page offscreen (args = outputDir testdataDir): loading, no printers, filled, typed pages with a mistake, a basic printer, saved settings, sending, sent and an error, light and dark, at two sizes. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-print-shot").toFile()
    val pdf = File(work, "Allotment plan.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    val printers = listOf(PrinterInfo("Office laser (HP LaserJet 4001)", true, true, true), PrinterInfo("Microsoft Print to PDF", false, false, false), PrinterInfo("Brother inkjet", false, true, false))
    val states = listOf("loading", "none", "filled", "pages", "basic", "presets", "working", "done", "error")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) for (st in states) {
        val store = PrintPresetStore(File(work, "presets-$st").also { it.mkdirs() })
        if (st == "presets") { store.save(PrintPreset("Double sided", printers[0].name, 1, PrintFit.Shrink, PrintSides.LongEdge, false)); store.save(PrintPreset("Handout x20", printers[0].name, 20, PrintFit.Fit, PrintSides.One, true)) }
        val state = AppState(printStore = store).also { it.themeChoice = choice; it.open(pdf, wait = true); it.openPrint() }
        Thread.sleep(300) // the real printer lookup started by openPrint is replaced below
        when (st) {
            "loading" -> {}
            "none" -> state.previewPrinters(emptyList())
            else -> state.previewPrinters(printers)
        }
        when (st) {
            "pages" -> { state.printPagesMode = 4; state.printRange = "3-1"; state.printCopies = "3" }
            "basic" -> { state.printerChosen = printers[1].name }
            "working" -> state.previewPrintProgress(3, 11)
            "done" -> state.previewPrintDone(printers[0].name, 11, 2)
            "error" -> state.message = AppState.Message("Could not print", "The printer did not accept the job. Check that it is on and connected.", true)
        }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { PrintScreen(state, {}) } }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
        File(out, "print-$st-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close(); state.tabs.toList().forEach { it.close() }
    }
    work.deleteRecursively()
    println("print shots written to $out")
}
