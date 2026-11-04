import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every file dialog goes through `LeafPickers` (Main.kt) so the test driver can answer it. Add picture and Sign once opened their own Windows
 * dialog, which froze the offscreen driver and would have popped a real dialog on the user's desktop.
 */
class PickerGuardTest {
    @Test fun onlyMainKtOpensFileDialogs() {
        val bad = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.name != "Main.kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (Regex("""FileDialog|JFileChooser""").containsMatchIn(l)) "${f.name}:${i + 1}" else null } }.toList()
        assertTrue(bad.isEmpty(), "file dialog opened directly at $bad: use LocalPickers.current instead")
    }
}
