package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/** Renders the Settings page offscreen (args = outputDir testdataDir): light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val report = File(args[1], "leaf-test-1-report.pdf")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        val dir = Files.createTempDirectory("leaf-settings-shot").toFile()
        val recent = RecentFiles(dir).also { it.record(report, 11) }
        val state = AppState(recent, SettingsStore(dir)).also { it.themeChoice = choice; it.settingsOpen = true }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { SettingsScreen(state, {}) } }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
        File(out, "settings-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    println("settings shots written to $out")
}
