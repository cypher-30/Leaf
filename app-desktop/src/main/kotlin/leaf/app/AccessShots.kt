package leaf.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the main screens at 150% display scale (args = outputDir testdataDir) at the size the window opens at (1280x860 real pixels) and at the
 * smallest it can be (640x460), so text that no longer fits, buttons pushed off screen and overlaps show up. Light only.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-access-shot").toFile()
    val pdf = File(work, "Allotment plan.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    val scale = (System.getenv("LEAF_SHOT_SCALE") ?: "1.5").toFloat()
    val tag = if (scale == 1.5f) "150" else "${(scale * 100).toInt()}"
    for ((size, wh) in listOf("start" to (1280 to 860), "min" to (640 to 460))) {
        val screens = listOf<Pair<String, (AppState) -> Unit>>(
            "home" to { _ -> },
            "reader" to { s -> s.open(pdf, wait = true) },
            "notes" to { s -> s.open(pdf, wait = true); s.openNotes() },
            "organise" to { s -> s.open(pdf, wait = true); s.openOrganise() },
            "print" to { s -> s.open(pdf, wait = true); s.openPrint(); s.previewPrinters(listOf(leaf.pdf.PrinterInfo("Office laser (HP LaserJet 4001)", true, true, true), leaf.pdf.PrinterInfo("Microsoft Print to PDF", false, false, false))) },
            "settings" to { s -> s.settingsOpen = true },
            "merge" to { s -> s.openMerge() },
        )
        for ((name, prep) in screens) {
            val state = AppState().also { it.themeChoice = ThemeChoice.Light; prep(it) }
            val scene = ImageComposeScene(wh.first, wh.second, Density(scale)) {
                LeafTheme(ThemeChoice.Light, state.reduceMotion) {
                    Box(Modifier.fillMaxSize()) {
                        when {
                            state.settingsOpen -> SettingsScreen(state, {})
                            state.mergeOpen -> MergeScreen(state, {}, {})
                            state.printOpen -> PrintScreen(state, {})
                            state.organiseOpen -> OrganiseScreen(state, {}, {})
                            state.doc != null -> Column { Box(Modifier.weight(1f)) { Reader(state, onHome = {}, onOpen = {}, onSaveCopy = {}) } }
                            else -> Home(state) {}
                        }
                    }
                }
            }
            repeat(10) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "access$tag-$name-$size-light.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close(); state.tabs.toList().forEach { it.close() }
        }
    }
    work.deleteRecursively()
    println("access shots written to $out")
}
