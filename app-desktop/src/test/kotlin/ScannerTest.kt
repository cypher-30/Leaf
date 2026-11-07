import leaf.app.AppState
import leaf.app.PretendScanner
import leaf.app.RealScanner
import leaf.app.ScanResult
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Scanner input (F057). Nothing here opens Windows' scan window: the real scanner is only ever given to the app by Main.kt. */
class ScannerTest {
    private val dir = Files.createTempDirectory("leaf-scan").toFile().also { it.deleteOnExit() }

    @Test fun onlyMainKtGivesTheAppTheRealScanner() {
        val bad = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.name != "Main.kt" && it.name != "Scanner.kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (l.contains("RealScanner")) "${f.name}:${i + 1}" else null } }.toList()
        assertTrue(bad.isEmpty(), "RealScanner used outside Main.kt at $bad: tests and renders must use PretendScanner")
        assertTrue(AppState().scanner is PretendScanner, "an AppState made without being told is given the pretend scanner")
    }

    @Test fun whatWindowsSaysIsReadInPlainWords() {
        val png = File(dir, "a.png"); png.writeBytes(byteArrayOf(1, 2, 3))
        assertIs<ScanResult.Saved>(RealScanner.parse("SAVED", png))
        assertIs<ScanResult.Failed>(RealScanner.parse("SAVED", File(dir, "missing.png")))
        assertIs<ScanResult.Cancelled>(RealScanner.parse("CANCELLED\n", png))
        assertIs<ScanResult.NoScanner>(RealScanner.parse("NODEVICE", png))
        assertTrue((RealScanner.parse("ERROR: The device is busy", png) as ScanResult.Failed).why.contains("The device is busy"))
        assertIs<ScanResult.Failed>(RealScanner.parse("", png))
        assertIs<ScanResult.Failed>(RealScanner.parse("something odd", png))
        assertIs<ScanResult.Saved>(RealScanner.parse("warning text\nSAVED", png), "only the last line counts")
    }

    @Test fun scannedPagesJoinTheListInOrderAndMakeAPdf() {
        val s = AppState(); val p = s.scanner as PretendScanner
        s.openScan(); assertEquals(1, s.convertMode)
        s.scanPage(wait = true, folder = dir); s.scanPage(wait = true, folder = dir)
        assertEquals(2, p.scans); assertEquals(2, s.convertPictures.size)
        assertTrue(s.convertPictures.all { it.isFile && it.parentFile == dir }); assertTrue(s.scanNote!!.contains("Scanned page 2"), s.scanNote)
        assertTrue(s.convertPictures[0].name != s.convertPictures[1].name)
        s.picturesToPdf(wait = true)
        val done = s.pdfFromPicturesDone; assertNotNull(done); assertEquals(2, done.pages); assertEquals(dir, done.file.parentFile)
    }

    @Test fun cancelledNoScannerAndFailedLeaveTheListAloneAndSayWhy() {
        val s = AppState(); val p = s.scanner as PretendScanner; s.openScan()
        p.next = { ScanResult.Cancelled }; s.scanPage(wait = true, folder = dir)
        assertTrue(s.convertPictures.isEmpty()); assertTrue(s.scanNote!!.contains("No page was scanned"), s.scanNote); assertNull(s.message)
        p.next = { ScanResult.NoScanner }; s.scanPage(wait = true, folder = dir)
        assertTrue(s.convertPictures.isEmpty()); assertTrue(s.message!!.title.contains("cannot find a scanner")); assertTrue(s.message!!.body.contains("own program"), s.message!!.body)
        p.next = { ScanResult.Failed("The device is busy.") }; s.scanPage(wait = true, folder = dir)
        assertTrue(s.message!!.body.contains("busy")); assertTrue(s.convertPictures.isEmpty()); assertFalse(s.scanning)
        p.next = { throw IllegalStateException("boom") }; s.scanPage(wait = true, folder = dir)
        assertFalse(s.scanning); assertTrue(s.message!!.body.contains("boom"))
    }

    @Test fun aScanIsNeverSavedOverAnEarlierOne() {
        val s = AppState(); s.scanPage(wait = true, folder = dir); s.scanPage(wait = true, folder = dir)
        assertEquals(2, s.convertPictures.map { it.name }.toSet().size)
    }
}
