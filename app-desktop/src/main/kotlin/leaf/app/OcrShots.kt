package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Scan to text page offscreen (args = outputDir testdataDir): empty, filled, working, done and nothing-to-do, light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-ocr-shot").toFile()
    leaf.pdf.jvm.PdfBoxTools.dataDir = File(work, "data")
    val scan = File(work, "Allotment scan.pdf").also { File(args[1], "leaf-test-3-scan.pdf").copyTo(it) }
    val report = File(work, "Report.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        for (stateName in listOf("empty", "filled", "working", "done", "nothing")) {
            val state = AppState().also { it.themeChoice = choice; it.openOcr() }
            if (stateName != "empty") state.setOcrSource(if (stateName == "nothing") report else scan, wait = true)
            if (stateName == "working") state.previewOcrProgress(3, 6)
            if (stateName == "done") { state.ocrQuality = leaf.pdf.OcrQuality.Fast; state.ocr(wait = true) }
            if (stateName == "nothing") state.ocr(wait = true)
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { OcrScreen(state, {}, {}, {}, {}, {}) } }
            repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "ocr-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            // each "done" run writes a copy next to the work copy; clear it so the next run names it the same
            work.listFiles { f -> f.name.contains("(searchable)") }?.forEach { it.delete() }
        }
    }
    work.deleteRecursively()
    println("ocr shots written to $out")
}
