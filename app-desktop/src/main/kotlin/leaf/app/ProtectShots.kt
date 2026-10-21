package leaf.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import leaf.pdf.PdfPermissions
import leaf.pdf.jvm.PdfBoxTools
import leaf.ui.theme.LeafTheme
import leaf.ui.theme.ThemeChoice
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders the Protect page and the password window offscreen (args = outputDir testdataDir), light and dark, at the smallest window and the start size. */
fun main(args: Array<String>) {
    val out = File(args[0]).also { it.mkdirs() }
    val work = java.nio.file.Files.createTempDirectory("leaf-protect-shot").toFile()
    val plain = File(work, "Plot plan.pdf").also { File(args[1], "leaf-test-1-report.pdf").copyTo(it) }
    val locked = File(work, "Tax papers.pdf").also { PdfBoxTools.addPassword(plain, "garden-gate-7", "", PdfPermissions(), it) }
    val limited = File(work, "Brochure.pdf").also { PdfBoxTools.addPassword(plain, "", "owner-key-9", PdfPermissions(print = false, copyText = false), it) }
    val states = listOf("add-empty", "add-filled", "add-limits", "add-mismatch", "add-already", "add-done", "remove-needs", "remove-limits", "remove-none", "remove-wrong", "remove-done", "prompt", "prompt-wrong")
    for (choice in listOf(ThemeChoice.Light, ThemeChoice.Dark)) for ((name, wh) in listOf("small" to (640 to 460), "start" to (1280 to 860))) for (st in states) {
        val state = AppState().also { it.themeChoice = choice; it.openProtect() }
        when (st) {
            "add-filled" -> { state.setProtectSource(plain, wait = true); state.protectPassword = "garden-gate-7"; state.protectRepeat = "garden-gate-7" }
            "add-limits" -> { state.setProtectSource(plain, wait = true); state.protectLimit = true; state.protectCanPrint = false; state.protectCanCopy = false; state.protectOwner = "owner-key-9"; state.protectPassword = "short"; state.protectRepeat = "short"; state.protectShow = true }
            "add-mismatch" -> { state.setProtectSource(plain, wait = true); state.protectPassword = "garden-gate-7"; state.protectRepeat = "garden-gate-" }
            "add-already" -> state.setProtectSource(locked, wait = true)
            "add-done" -> { state.setProtectSource(plain, wait = true); state.protectPassword = "garden-gate-7"; state.protectRepeat = "garden-gate-7"; state.addPassword(wait = true) }
            "remove-needs" -> { state.chooseProtectMode(1); state.setProtectSource(locked, wait = true); state.protectRemoveWith = "garden" }
            "remove-limits" -> { state.chooseProtectMode(1); state.setProtectSource(limited, wait = true) }
            "remove-none" -> { state.chooseProtectMode(1); state.setProtectSource(plain, wait = true) }
            "remove-wrong" -> { state.chooseProtectMode(1); state.setProtectSource(locked, wait = true); state.protectRemoveWith = "wrong"; state.removePassword(wait = true) }
            "remove-done" -> { state.chooseProtectMode(1); state.setProtectSource(locked, wait = true); state.protectRemoveWith = "garden-gate-7"; state.removePassword(wait = true) }
            "prompt" -> { state.closeProtect(); state.open(locked, wait = true) }
            "prompt-wrong" -> { state.closeProtect(); state.open(locked, wait = true); state.openWithPassword(locked, "nope", wait = true) }
        }
        val scene = ImageComposeScene(wh.first, wh.second, Density(1f)) {
            LeafTheme(choice, state.reduceMotion) {
                Box(Modifier.fillMaxSize()) {
                    ProtectScreen(state, {}, {}, {})
                    state.passwordPrompt?.let { PasswordDialog(state, it) }
                }
            }
        }
        repeat(6) { scene.render(it * 50_000_000L); Thread.sleep(40) }
        File(out, "protect-$st-$name-${choice.name.lowercase()}.png").writeBytes(scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        work.listFiles { f -> f.name.contains("(protected)") || f.name.contains("(unprotected)") }?.forEach { it.delete() }
    }
    work.deleteRecursively()
    println("protect shots written to $out")
}
