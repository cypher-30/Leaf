import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepairUiTest {
    private val dir = Files.createTempDirectory("leaf-repui").toFile().also { it.deleteOnExit() }
    private fun damaged(): File {
        val text = String(File("../testdata/leaf-test-1-report.pdf").readBytes(), Charsets.ISO_8859_1)
        return File(dir, "broken.pdf").also { it.writeBytes(text.replace(Regex("startxref\\s+\\d+"), "startxref\n1").toByteArray(Charsets.ISO_8859_1)) }
    }

    @Test fun aDamagedFileIsRepairedIntoACopyNextToIt() {
        val s = AppState(); val f = damaged(); val before = f.readBytes()
        s.chooseRepairFile(f); assertEquals("broken (repaired).pdf", s.repairTarget()!!.name)
        s.repair(wait = true)
        val (out, r) = s.repairDone!!; assertEquals(f.parentFile, out.parentFile); assertEquals("broken (repaired).pdf", out.name); assertEquals(11, r.pagesKept); assertNull(s.repairError)
        assertTrue(before.contentEquals(f.readBytes()), "the original is not changed")
    }
    @Test fun aSecondRepairDoesNotOverwriteTheFirst() {
        val s = AppState(); s.chooseRepairFile(damaged()); s.repair(wait = true); val first = s.repairDone!!.first
        s.repair(wait = true); assertTrue(first.exists()); assertEquals("broken (repaired) 2.pdf", s.repairDone!!.first.name)
    }
    @Test fun notAPdfIsRefusedAtChoosing() {
        val s = AppState(); s.chooseRepairFile(File(dir, "x.txt").also { it.writeText("hi") }); assertNull(s.repairFile); assertTrue(s.repairError!!.contains("not a PDF"))
    }
    @Test fun aFileThatCannotBeRepairedSaysWhyAndMakesNothing() {
        val s = AppState(); val f = File(dir, "junk.pdf").also { it.writeText("not a pdf at all") }
        s.chooseRepairFile(f); s.repair(wait = true); assertNull(s.repairDone); assertNotNull(s.repairError); assertFalse(File(dir, "junk (repaired).pdf").exists())
    }
}
