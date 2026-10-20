package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.pdf.jvm.Pdf
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/**
 * Renders Home offscreen: args = outputDir testdataDir. Light and dark, at the smallest window and the start size, in three
 * states: nothing opened yet, files in the list, and files in the list where one has been moved or deleted.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val data = File(args[1])
    val pdfs = listOf("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf").map { File(data, it) }
    val now = System.currentTimeMillis()
    val min = 60_000L; val day = 24 * 60 * min

    fun store(withFiles: Boolean, withMissing: Boolean): RecentFiles {
        val r = RecentFiles(Files.createTempDirectory("leaf-home-shot").toFile())
        if (withFiles) {
            val ghost = File(Files.createTempDirectory("leaf-ghost").toFile(), "Lost-invoice.pdf")
            val entries = pdfs.mapIndexed { i, f -> Triple(f, 11 - i, now - listOf(10 * min, day, 3 * day)[i]) } +
                (if (withMissing) listOf(Triple(ghost, 2, now - 8 * day)) else emptyList())
            for ((f, pages, at) in entries.reversed()) {
                r.record(f, pages, at)
                if (f.isFile) Pdf.open(f).use { d -> r.thumbnailFile(f).also { it.parentFile.mkdirs() }.writeBytes(d.view.render(0, 300).toPng()) }
            }
        }
        return r
    }

    val states = listOf("empty" to store(false, false), "filled" to store(true, false), "missing" to store(true, true))
    val sizes = listOf("small" to (640 to 460), "start" to (1280 to 860))
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((stateName, recent) in states) for ((sizeName, wh) in sizes) {
        val state = AppState(recent).also { it.themeChoice = choice }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice) { Home(state) {} } }
        repeat(12) { scene.render(it * 50_000_000L); Thread.sleep(40) } // lets the thumbnails load off the UI thread
        File(out, "home-$stateName-$sizeName-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    println("home shots written to $out")
}
