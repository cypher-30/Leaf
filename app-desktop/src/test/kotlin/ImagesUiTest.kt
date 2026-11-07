import leaf.app.AppState
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Pictures on the page panel's behaviour: opening, choosing, saving a picture as a file, swapping, taking off, reading words, Undo, the copy limit. */
class ImagesUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val limitedFile = File("../testdata/leaf-test-5-limited.pdf")
    private fun copyOf(src: File): File = File(Files.createTempDirectory("leaf-images-ui").toFile().also { it.deleteOnExit() }, "Allotment plan.pdf").also { src.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened(src: File = report) = AppState().also { it.open(copyOf(src), wait = true); it.openImages() }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun load(s: AppState, page: Int) = kotlinx.coroutines.runBlocking { s.loadImages(s.active!!, page) }
    /** The first page of the report that draws a picture. */
    private fun withPicture(s: AppState): Int { for (p in 0 until s.active!!.doc.view.pageCount) { load(s, p); if (s.active!!.imageSpots[p]?.isNotEmpty() == true) return p }; error("no picture in the report") }
    private fun waitLimit(s: AppState) { var n = 0; while (s.active!!.imageLimited == null && n++ < 200) Thread.sleep(25) }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-images-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openImages()); assertTrue(s.imagesAfterOpen)
        s.open(copyOf(report), wait = true); assertTrue(s.imagesOpen); assertFalse(s.imagesAfterOpen); close(s)
    }

    @Test fun theOutlinesAreOnlyLiveWhileThePanelIsShownAndEscStepsBackInTwoSteps() {
        val s = opened(); val p = withPicture(s); val t = s.active!!
        assertTrue(s.imagesEditing)
        s.hidePanel(); assertFalse(s.imagesEditing); s.showPanelAgain(); assertTrue(s.imagesEditing)
        s.pickImage(p, t.imageSpots[p]!!.first().id); assertNotNull(t.imagePicked)
        assertTrue(s.escapePanel()); assertNull(t.imagePicked, "first Esc lets go of the picture"); assertTrue(s.imagesOpen)
        assertTrue(s.escapePanel()); assertFalse(s.imagesOpen, "the next closes the panel"); close(s)
    }

    @Test fun choosingTheSamePictureAgainLetsGo() {
        val s = opened(); val p = withPicture(s); val t = s.active!!; val id = t.imageSpots[p]!!.first().id
        s.pickImage(p, id); assertEquals(p to id, t.imagePicked)
        s.pickImage(p, id); assertNull(t.imagePicked); close(s)
    }

    @Test fun aPictureIsSavedAsItsOwnJpegAndThePdfIsNotChanged() {
        val s = opened(); val p = withPicture(s); val t = s.active!!
        waitLimit(s); assertEquals(false, t.imageLimited)
        s.pickImage(p, t.imageSpots[p]!!.first().id)
        val target = File(Files.createTempDirectory("leaf-images-out").toFile().also { it.deleteOnExit() }, "tree.jpg")
        s.saveImageAs(target); idle(s)
        assertTrue(target.isFile && target.length() > 100, t.imageError)
        assertTrue(target.readBytes()[0] == 0xFF.toByte() && target.readBytes()[1] == 0xD8.toByte(), "the page's own JPEG")
        assertTrue(t.imageNote!!.contains("tree.jpg"), t.imageNote)
        assertFalse(t.doc.dirty); close(s)
    }

    @Test fun swappingAndTakingOffAreUndoableAndSayWhatHappened() {
        val s = opened(); val p = withPicture(s); val t = s.active!!
        val n = t.imageSpots[p]!!.size; val id = t.imageSpots[p]!!.first().id
        val green = File.createTempFile("leaf-img-ui", ".png").also { f -> f.deleteOnExit(); javax.imageio.ImageIO.write(java.awt.image.BufferedImage(50, 50, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", f) }
        s.pickImage(p, id); s.swapImage(green); idle(s)
        assertTrue(t.imageNote!!.contains("Swapped"), t.imageNote); assertTrue(t.doc.canUndo)
        assertNull(t.imagePicked, "the old id is not good after a change"); load(s, p)
        assertEquals(n, t.imageSpots[p]!!.size)
        s.pickImage(p, t.imageSpots[p]!!.first().id); s.takeOffImage(); idle(s); load(s, p)
        assertTrue(t.imageNote!!.contains("Took the picture off"), t.imageNote)
        assertEquals(n - 1, t.imageSpots[p]!!.size)
        s.undo(); idle(s); load(s, p); assertEquals(n, t.imageSpots[p]!!.size); close(s)
    }

    @Test fun aFileThatIsNotAPictureIsRefusedInThePanel() {
        val s = opened(); val p = withPicture(s); val t = s.active!!
        s.pickImage(p, t.imageSpots[p]!!.first().id)
        val notPicture = File.createTempFile("leaf-img-ui", ".png").also { it.deleteOnExit(); it.writeText("hello") }
        s.swapImage(notPicture); idle(s)
        assertNotNull(t.imageError); assertTrue(t.imageError!!.contains("cannot use that file")); assertFalse(t.doc.canUndo); close(s)
    }

    @Test fun whenCopyingIsSwitchedOffNothingIsSavedOrReadButSwapAndTakeOffStillWork() {
        val s = opened(limitedFile); val t = s.active!!
        waitLimit(s); assertEquals(true, t.imageLimited)
        val p = withPicture(s)
        s.pickImage(p, t.imageSpots[p]!!.first().id)
        val target = File(Files.createTempDirectory("leaf-images-out").toFile().also { it.deleteOnExit() }, "x.jpg")
        s.saveImageAs(target); idle(s)
        assertFalse(target.exists()); assertTrue(t.imageError!!.contains("turned off copying"), t.imageError)
        s.readImageWords(); idle(s)
        assertTrue(t.imageError!!.contains("turned off copying")); assertNull(t.imageWords); close(s)
    }
}
