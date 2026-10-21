package leaf.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Batch page offscreen (args = outputDir testdataDir): empty, filled with each action's options, running, finished and an error, light and dark, at two sizes. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-batch-shot").toFile()
    val names = listOf("Invoice March.pdf", "Invoice April.pdf", "Scanned contract.pdf", "Old statement.pdf")
    val files = names.map { n -> File(work, n).also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) } }
    val states = listOf("empty", "compress", "scan", "password", "pictures", "folder", "running", "finished", "dropped")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) for (st in states) {
        val state = AppState().also { it.themeChoice = choice; it.openBatch() }
        if (st != "empty") state.addBatchFiles(files)
        when (st) {
            "scan" -> state.chooseBatchAction(BatchAction.ScanToText)
            "password" -> { state.chooseBatchAction(BatchAction.AddPassword); state.batchPassword = "garden-gate-7"; state.batchPasswordRepeat = "garden-gate" }
            "pictures" -> state.chooseBatchAction(BatchAction.ToPictures)
            "folder" -> state.batchFolder = File("C:/Users/Alvin/Documents/Results")
            "dropped" -> state.addBatchFiles(listOf(File(work, "notes.txt").also { it.writeText("x") }, files[0]))
            "running" -> {
                state.batchItems[0].status = BatchStatus.Done; state.batchItems[0].note = "38% smaller (4.1 MB to 2.5 MB)."
                state.batchItems[1].status = BatchStatus.Working; state.batchItems[1].progress = 0.4f
                state.previewBatchRunning(true)
            }
            "finished" -> {
                state.batchItems[0].status = BatchStatus.Done; state.batchItems[0].note = "38% smaller (4.1 MB to 2.5 MB)."; state.batchItems[0].output = File(work, "Invoice March (compressed).pdf")
                state.batchItems[1].status = BatchStatus.Skipped; state.batchItems[1].note = "It would not be smaller, so no copy was made."
                state.batchItems[2].status = BatchStatus.Failed; state.batchItems[2].note = "It is protected by a password, so Leaf cannot read it. Remove the password first."
                state.batchItems[3].status = BatchStatus.Stopped; state.batchItems[3].note = "Not started."
            }
        }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) { LeafTheme(choice, state.reduceMotion) { BatchScreen(state, {}, {}, {}) } }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
        File(out, "batch-$st-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
    work.deleteRecursively()
    println("batch shots written to $out")
}
