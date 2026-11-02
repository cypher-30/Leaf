package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/** Renders the Merge page offscreen (args = outputDir testdataDir): light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val data = File(args[1])
    val out = File(args[0]).also { it.mkdirs() }
    val report = File(args[1], "leaf-test-1-report.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        val dir = Files.createTempDirectory("leaf-merge-shot").toFile()
        val recent = RecentFiles(dir).also { it.record(report, 11) }
        for (stateName in listOf("empty", "filled", "error", "mix")) {
            val state = AppState(recent, SettingsStore(dir)).also { it.themeChoice = choice; it.openMerge() }
            if (stateName == "mix") { state.addMergeFiles(listOf(report, File(data, "leaf-test-3-scan.pdf")), wait = true); state.mergeMix = true }
            else if (stateName != "empty") state.addMergeFiles(listOf(report, File(data, "leaf-test-2-form.pdf"), File(data, "leaf-test-3-scan.pdf")), wait = true)
            if (stateName == "error") state.mergeItems[1].range = "4-2"
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { MergeScreen(state, {}, {}) } }
            repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "merge-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
    }
    println("merge shots written to $out")
}
