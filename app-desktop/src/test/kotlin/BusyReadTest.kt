import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `busy` is set to null by Leaf's background worker at any moment. Reading it with `!!` after a null check is a race that crashed the Merge screen
 * (found by the test driver: the screen checked `busy`, the work finished, then `state.busy!!` threw while the window was being drawn).
 */
class BusyReadTest {
    @Test fun noScreenReadsBusyWithTheDoubleBangAfterCheckingIt() {
        val bad = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (Regex("""\bbusy!!""").containsMatchIn(l)) "${f.name}:${i + 1}" else null } }.toList()
        assertTrue(bad.isEmpty(), "busy!! found at $bad: read it once into a val, or use ?: ")
    }
}
