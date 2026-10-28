package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Renders the Convert page offscreen (args = outputDir testdataDir): both modes in every state, light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-convert-shot").toFile()
    val pdf = File(work, "Allotment report.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    val pics = listOf("Plot photo 1.jpg" to Color(0x5A9E6F), "Plot photo 2.png" to Color(0xC9A24A), "Shed.png" to Color(0x6B8FB5)).map { (n, col) ->
        val img = BufferedImage(160, 100, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.color = col; g.fillRect(0, 0, 160, 100); g.dispose()
        File(work, n).also { ImageIO.write(img, n.substringAfterLast('.').replace("jpeg", "jpg"), it) }
    }
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) {
        for (stateName in listOf("pdf-empty", "pdf-filled", "pdf-error", "pdf-working", "pdf-done", "pic-empty", "pic-filled", "pic-working", "pic-done", "pic-error", "txt-empty", "txt-filled", "txt-working", "txt-done", "txt-error", "txt-scan")) {
            val state = AppState().also { it.themeChoice = choice; it.openConvert() }
            if (stateName.startsWith("pic")) state.chooseConvertMode(1)
            if (stateName.startsWith("txt")) state.chooseConvertMode(2)
            when (stateName) {
                "pdf-filled", "pdf-working", "pdf-done", "pdf-error" -> state.setConvertSource(pdf, wait = true)
            }
            if (stateName == "txt-scan") state.setConvertSource(File(work, "Scanned letters.pdf").also { File(args[1], "leaf-test-3-scan.pdf").copyTo(it, overwrite = true) }, wait = true)
            if (stateName in listOf("txt-filled", "txt-working", "txt-done", "txt-error")) state.setConvertSource(pdf, wait = true)
            if (stateName.startsWith("txt") && stateName != "txt-empty") kotlinx.coroutines.runBlocking { state.previewTextSurvey() }
            if (stateName == "txt-filled" || stateName == "txt-done") state.textFormat = leaf.pdf.TextFormat.Markdown
            if (stateName == "txt-error") state.convertRange = "40"
            if (stateName == "txt-working") state.previewConvertProgress(4, 11)
            if (stateName == "txt-done") { state.convertRange = "1-6"; state.pdfToText(wait = true) }
            if (stateName == "pdf-error") state.convertRange = "40"
            if (stateName == "pdf-working") state.previewConvertProgress(4, 11)
            if (stateName == "pdf-done") { state.convertRange = "1-3"; state.pictureDetail = leaf.pdf.PictureDetail.Small; state.pagesToPictures(wait = true) }
            if (stateName.startsWith("pic") && stateName != "pic-empty") state.addPictures(pics)
            if (stateName == "pic-working") state.previewConvertProgress(2, 3)
            if (stateName == "pic-done") state.picturesToPdf(wait = true)
            if (stateName == "pic-error") state.addPictures(listOf(File(work, "notes.txt").also { it.writeText("x") }))
            val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { ConvertScreen(state, {}, {}, {}, {}, {}, {}, {}) } }
            repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
            File(out, "convert-$stateName-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            // clear what a "done" run wrote so the next run names it the same
            work.listFiles { f -> (f.name.endsWith(".pdf") || f.name.endsWith(".md") || f.name.endsWith(".txt") || f.name.endsWith(".html")) && f != pdf || f.isDirectory }?.forEach { it.deleteRecursively() }
        }
    }
    work.deleteRecursively()
    println("convert shots written to $out")
}
