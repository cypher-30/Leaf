import leaf.app.AppState
import leaf.app.SignatureImages
import leaf.app.SignatureStore
import leaf.pdf.NoteKind
import leaf.pdf.PagePoint
import leaf.pdf.PageRect
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Making, keeping and placing a signature: the three picture makers, the store on disk, and the panel's behaviour. */
class SignUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready() = AppState().also { it.open(report, wait = true) }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun wave() = listOf(listOf(PagePoint(10f, 40f), PagePoint(40f, 10f), PagePoint(70f, 60f), PagePoint(120f, 20f)))
    private fun decode(png: ByteArray) = ImageIO.read(png.inputStream())

    @Test fun aDrawnSignatureIsCutToItsInkWithASeeThroughBackground() {
        val png = SignatureImages.fromStrokes(wave(), 0x1F5C99, 2.5f)!!
        val img = decode(png)
        assertTrue(img.width in 440..700 && img.height in 100..400, "four times the pad size, trimmed: ${img.width}x${img.height}")
        assertEquals(0, img.getRGB(2, 2) ushr 24, "the margin is see-through")
        var ink = 0; for (y in 0 until img.height) for (x in 0 until img.width) if ((img.getRGB(x, y) ushr 24) > 200) ink++
        assertTrue(ink > 500, "there is ink: $ink")
        assertNull(SignatureImages.fromStrokes(emptyList(), 0, 2f)); assertNull(SignatureImages.fromStrokes(listOf(emptyList()), 0, 2f))
    }

    @Test fun aTypedSignatureHasInkInTheChosenColourAndBlankTextMakesNothing() {
        for (style in SignatureImages.TypedStyle.entries) {
            val img = decode(SignatureImages.fromText("  Amina   Wanjiru ", style, 0xB4372B)!!)
            var red = 0; for (y in 0 until img.height) for (x in 0 until img.width) { val p = img.getRGB(x, y); if ((p ushr 24) > 200 && ((p shr 16) and 255) > 150 && (p and 255) < 100) red++ }
            assertTrue(red > 300, "${style.label}: red ink $red")
            assertTrue(img.width > img.height, "a name is wider than tall")
        }
        assertNull(SignatureImages.fromText("   ", SignatureImages.TypedStyle.Flowing, 0))
    }

    @Test fun aPictureLosesItsWhiteBackgroundButKeepsItsInk() {
        val src = java.awt.image.BufferedImage(200, 80, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 80) for (x in 0 until 200) src.setRGB(x, y, 0xFFFFFF)
        for (x in 20 until 180) for (y in 30 until 36) src.setRGB(x, y, 0x202020)
        val f = File.createTempFile("signpic", ".png"); ImageIO.write(src, "png", f)
        val kept = decode(SignatureImages.fromPicture(f, true)!!)
        assertTrue(kept.width < 200 && kept.height < 80, "cut to the ink: ${kept.width}x${kept.height}")
        assertEquals(0, kept.getRGB(1, 1) ushr 24, "white is see-through")
        assertTrue((kept.getRGB(kept.width / 2, kept.height / 2) ushr 24) > 200, "the line is kept")
        val whole = decode(SignatureImages.fromPicture(f, false)!!)
        assertEquals(200, whole.width); assertTrue((whole.getRGB(1, 1) ushr 24) == 255, "without the option nothing is changed")
        val bad = File.createTempFile("notpic", ".png"); bad.writeBytes(byteArrayOf(1, 2, 3))
        assertNull(SignatureImages.fromPicture(bad, true)); f.delete(); bad.delete()
    }

    @Test fun theStoreKeepsListsAndDeletesOnDisk() {
        val dir = java.nio.file.Files.createTempDirectory("signstore").toFile()
        val store = SignatureStore(dir)
        assertEquals(0, store.list().size)
        val a = store.add(SignatureImages.fromText("A", SignatureImages.TypedStyle.Classic, 0)!!)
        val b = store.add(SignatureImages.fromText("B", SignatureImages.TypedStyle.Classic, 0)!!)
        assertEquals(2, SignatureStore(dir).list().size, "a new store on the same folder sees them")
        store.delete(a.id); assertEquals(listOf(b.id), store.list().map { it.id })
        dir.deleteRecursively()
    }

    @Test fun placingASignatureWritesOnePictureNoteAndUndoRemovesIt() {
        val s = ready(); assertTrue(s.openSign())
        val png = SignatureImages.fromText("Amina", SignatureImages.TypedStyle.Flowing, 0)!!
        assertTrue(s.saveSignature(png)); assertEquals(1, s.signatures.size); assertNotNull(s.active!!.signChosen)
        s.placeSignature(0, PageRect(0.5f, 0.6f, 0.8f, 0.68f)); idle(s)
        val n = s.doc!!.view.allNotes().single()
        assertEquals(NoteKind.Picture, n.kind); assertTrue(s.doc!!.dirty)
        s.undo(); idle(s); assertEquals(0, s.doc!!.view.allNotes().size)
        s.redo(); idle(s); assertEquals(1, s.doc!!.view.allNotes().size)
        assertTrue(s.active!!.pendingNotes.all { it.forRevision <= s.doc!!.revision } || s.active!!.pendingNotes.isEmpty())
        done(s)
    }

    @Test fun nothingIsPlacedWithoutAChosenSignature() {
        val s = ready(); s.openSign()
        s.placeSignature(0, PageRect(0.5f, 0.6f, 0.8f, 0.68f)); idle(s)
        assertFalse(s.doc!!.dirty)
        s.saveSignature(SignatureImages.fromText("Amina", SignatureImages.TypedStyle.Classic, 0)!!)
        s.chooseSignature(null); s.placeSignature(0, PageRect(0.5f, 0.6f, 0.8f, 0.68f)); idle(s)
        assertFalse(s.doc!!.dirty, "put down again, so a click does nothing")
        done(s)
    }

    @Test fun deletingTheChosenSignatureLetsGoOfIt() {
        val s = ready(); s.openSign()
        s.saveSignature(SignatureImages.fromText("A", SignatureImages.TypedStyle.Classic, 0)!!)
        val id = s.active!!.signChosen!!
        s.deleteSignature(id); assertTrue(s.signatures.isEmpty()); assertNull(s.active!!.signChosen)
        done(s)
    }

    @Test fun theSignPanelClosesTheOthersAndTheOtherWayRound() {
        val s = ready()
        s.openForm(); s.openSign(); assertTrue(s.signOpen); assertFalse(s.formOpen)
        s.openNotes(); assertFalse(s.signOpen); assertTrue(s.notesOpen)
        s.openSign(); assertFalse(s.notesOpen)
        s.openSearch(); assertFalse(s.signOpen)
        s.openSign(); s.closeSign(); assertFalse(s.signOpen)
        done(s)
    }

    @Test fun withNoFileTheCardAsksForOne() {
        val s = AppState()
        assertFalse(s.openSign()); s.open(report, wait = true); assertTrue(s.signOpen)
        done(s)
    }

    private fun placed(): AppState {
        val s = ready(); s.openSign()
        s.saveSignature(SignatureImages.fromText("Amina", SignatureImages.TypedStyle.Flowing, 0)!!)
        s.placeSignature(0, PageRect(0.5f, 0.6f, 0.8f, 0.68f)); idle(s)
        kotlinx.coroutines.runBlocking { s.loadPictures(s.active!!) }
        return s
    }

    @Test fun afterPlacingTheSignatureIsPutDownAndPickedSoItCanBeMoved() {
        val s = placed()
        assertNull(s.active!!.signChosen, "put down, so the next click picks it up instead of placing another")
        assertNotNull(s.active!!.pictureSelected)
        assertEquals(s.active!!.pictures!!.single().id, s.active!!.pictureSelected)
        done(s)
    }

    @Test fun movingAPlacedSignatureIsOneUndoStepAndKeepsItsSize() {
        val s = placed()
        val n = s.active!!.pictures!!.single()
        val w = n.bounds.right - n.bounds.left; val h = n.bounds.bottom - n.bounds.top
        s.movePicture(n, PageRect(0.1f, 0.2f, 0.1f + w, 0.2f + h), null); idle(s)
        kotlinx.coroutines.runBlocking { s.loadPictures(s.active!!) }
        val moved = s.active!!.pictures!!.single()
        assertTrue(kotlin.math.abs(moved.bounds.left - 0.1f) < 0.01f && kotlin.math.abs(moved.bounds.top - 0.2f) < 0.01f, "${moved.bounds}")
        assertEquals(n.id, moved.id, "the same note, so it stays picked")
        s.undo(); idle(s); kotlinx.coroutines.runBlocking { s.loadPictures(s.active!!) }
        assertTrue(kotlin.math.abs(s.active!!.pictures!!.single().bounds.left - 0.5f) < 0.01f, "one Undo puts it back")
        assertEquals(1, s.doc!!.view.allNotes().size)
        done(s)
    }

    @Test fun resizingChangesTheSizeAndEscapeLetsGo() {
        val s = placed()
        val n = s.active!!.pictures!!.single()
        val w = n.bounds.right - n.bounds.left; val h = n.bounds.bottom - n.bounds.top
        s.movePicture(n, PageRect(n.bounds.left, n.bounds.top, n.bounds.left + w * 1.5f, n.bounds.top + h * 1.5f), null); idle(s)
        kotlinx.coroutines.runBlocking { s.loadPictures(s.active!!) }
        val b = s.active!!.pictures!!.single().bounds
        assertTrue(kotlin.math.abs((b.right - b.left) - w * 1.5f) < 0.01f && kotlin.math.abs((b.bottom - b.top) - h * 1.5f) < 0.01f, "$b")
        s.selectPicture(null); assertNull(s.active!!.pictureSelected)
        done(s)
    }

    @Test fun choosingASignatureLetsGoOfThePickedOneAndDeleteRemovesIt() {
        val s = placed()
        val id = s.signatures.single().id
        s.chooseSignature(id); assertNull(s.active!!.pictureSelected)
        s.selectPicture(s.active!!.pictures!!.single().id); assertNull(s.active!!.signChosen)
        s.deleteSelectedPicture(); idle(s)
        assertEquals(0, s.doc!!.view.allNotes().size); assertNull(s.active!!.pictureSelected)
        s.undo(); idle(s); assertEquals(1, s.doc!!.view.allNotes().size)
        done(s)
    }
}
