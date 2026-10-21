package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders Home with the "get your work back" card offscreen (args = outputDir): one file, two files, and busy, light and dark, at two sizes. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val now = System.currentTimeMillis()
    fun item(name: String, minutesAgo: Long) = Recoverable(name, File("C:/Users/you/Documents/$name"), 0L, now - minutesAgo * 60_000, File("x.pdf"), File("x.properties"))
    val sets = mapOf("one" to listOf(item("Allotment plan.pdf", 12)), "two" to listOf(item("Allotment plan.pdf", 12), item("Tenancy agreement signed.pdf", 190)))
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((size, wh) in listOf("small" to (640 to 560), "start" to (1280 to 860))) for ((name, list) in sets) {
        val state = AppState().also { it.themeChoice = choice; it.previewRecoverables(list) }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { Home(state) {} } }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(30) }
        File(out, "recovery-$name-$size-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    println("recovery shots written to $out")
}
