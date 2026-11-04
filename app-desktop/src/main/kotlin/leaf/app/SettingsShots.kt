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
    // "Open PDFs with Leaf" in each state (a pretend registry, so nothing real is read or written): tall render so the whole page shows.
    val exe = File(args[1], "leaf-test-1-report.pdf") // any real file stands in for Leaf.exe
    for (status in DefaultPdfStatus.entries) for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) {
        val registry = RegistryRunner { a ->
            val text = a.joinToString(" ")
            when {
                "RegisteredApplications" in text -> (if (status == DefaultPdfStatus.NotListed) 1 else 0) to ""
                "shell\\open\\command" in text -> 0 to (if (status == DefaultPdfStatus.ListedElsewhere) "(Default)  REG_SZ  \"D:\\old\\Leaf.exe\" \"%1\"" else "(Default)  REG_SZ  \"${exe.path}\" \"%1\"")
                "UserChoice" in text -> if (status == DefaultPdfStatus.Default) 0 to "ProgId    REG_SZ    Leaf.PDF" else 1 to ""
                else -> 0 to ""
            }
        }
        val dir = Files.createTempDirectory("leaf-settings-shot").toFile()
        val app = DefaultPdfApp(registry, { if (status == DefaultPdfStatus.CannotHere) null else exe }, windows = true)
        val state = AppState(RecentFiles(dir), SettingsStore(dir), pdfApp = app).also { it.themeChoice = choice; it.settingsOpen = true }
        if (status == DefaultPdfStatus.Listed) state.pdfAppNote = "Leaf is now in the list. Windows needs one click from you to make it the default: on the page that opened, find Leaf and press \"Set default\"."
        val scene = ImageComposeScene(1280, 1500, Density(1f)) { LeafTheme(choice, state.reduceMotion) { SettingsScreen(state, {}) } }
        repeat(8) { scene.render(it * 50_000_000L); Thread.sleep(60) }
        File(out, "settings-pdfapp-${status.name.lowercase()}-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    println("settings shots written to $out")
}
