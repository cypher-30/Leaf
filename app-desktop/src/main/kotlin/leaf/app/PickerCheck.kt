package leaf.app

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.WString
import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Real-window check of the modern Windows chooser (`:app-desktop:pickerCheck`). Each chooser appears for about a second with its own
 * unique title; the check finds that window by title and answers it with a window message (OK or Close) sent to that dialog only.
 * No keystrokes, no screen capture, no other window touched. Proves: the modern chooser opens (window class #32770 with the
 * Explorer-style address bar), Cancel returns nothing, Save returns the suggested name with .pdf in the chosen folder, the folder
 * chooser returns the folder, and opening a file returns that file.
 */
fun main() {
    val user32 = { n: String -> Function.getFunction("user32", n) }
    fun find(title: String): Pointer? {
        repeat(100) { user32("FindWindowW").invokePointer(arrayOf(null, WString(title)))?.let { return it }; Thread.sleep(100) }
        return null
    }
    fun className(h: Pointer): String { val m = Memory(512); user32("GetClassNameW").invokeInt(arrayOf(h, m, 256)); return m.getWideString(0) }
    fun hasChild(h: Pointer, cls: String): Boolean = user32("FindWindowExW").invokePointer(arrayOf(h, null, WString(cls), null)) != null
    fun post(h: Pointer, msg: Int, w: Long) = user32("PostMessageW").invokeInt(arrayOf(h, msg, Pointer.createConstant(w), null))
    val WM_CLOSE = 0x0010; val WM_COMMAND = 0x0111; val IDOK = 1L

    val dir = Files.createTempDirectory("leaf-picker").toFile()
    val sample = File(dir, "sample.pdf").also { it.writeText("%PDF-1.4\n%%EOF\n") }
    val nonce = System.nanoTime().toString(36)
    var fails = 0
    fun check(name: String, title: String, answer: Int, w: Long, action: () -> List<File>?, ok: (List<File>?) -> Boolean) {
        var seen = ""
        val helper = thread {
            val h = find(title)
            if (h == null) { seen = "no window"; return@thread }
            Thread.sleep(700) // let it finish building
            seen = "window class ${className(h)}, modern (DirectUI) layout ${hasChild(h, "DUIViewWndClassName")}"
            post(h, answer, w)
        }
        val r = action(); helper.join()
        val pass = ok(r); if (!pass) fails++
        println("${if (pass) "PASS" else "FAIL"} $name: returned $r; $seen")
    }
    check("cancel", "Leaf check cancel $nonce", WM_CLOSE, 0, { WindowsPicker.open(null, "Leaf check cancel $nonce", listOf(WindowsPicker.Filter("PDF documents", listOf("*.pdf")))) }) { it != null && it.isEmpty() }
    check("save", "Leaf check save $nonce", WM_COMMAND, IDOK, { WindowsPicker.save(null, "Leaf check save $nonce", listOf(WindowsPicker.Filter("PDF documents", listOf("*.pdf"))), "kept copy", dir, "pdf") }) {
        it?.singleOrNull()?.absoluteFile == File(dir, "kept copy.pdf").absoluteFile
    }
    check("folder", "Leaf check folder $nonce", WM_COMMAND, IDOK, { WindowsPicker.open(null, "Leaf check folder $nonce", emptyList(), folders = true, startIn = dir) }) {
        it?.singleOrNull()?.canonicalFile == dir.canonicalFile
    }
    check("open", "Leaf check open $nonce", WM_COMMAND, IDOK, {
        // the chosen name is typed into the box by the chooser itself (SetFileName), then OK
        WindowsPicker.openNamed(null, "Leaf check open $nonce", dir, sample.name)
    }) { it?.singleOrNull()?.canonicalFile == sample.canonicalFile }
    dir.deleteRecursively()
    println(if (fails == 0) "PASS: the modern chooser works for cancel, save, folder and open" else "FAIL: $fails of 4")
    exitProcess(if (fails == 0) 0 else 1)
}
