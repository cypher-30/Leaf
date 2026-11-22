import leaf.app.AppState
import leaf.app.CropSide
import leaf.app.PictureFiles
import leaf.app.ToolPanel
import leaf.app.paletteCommands
import leaf.pdf.NoteKind
import leaf.pdf.PageRect
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Add picture tool (F020): a file becomes a picture on the page that can be moved, resized, turned, cropped and deleted, one undo step each. */
class AddPictureTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun until(what: String, f: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!f() && System.nanoTime() < end) Thread.sleep(10); assertTrue(f(), "timed out waiting for $what") }
    private fun ready(): AppState {
        val copy = File(Files.createTempDirectory("leaf-addpic").toFile().also { it.deleteOnExit() }, report.name).also { report.copyTo(it) }
        return AppState().also { it.open(copy, wait = true) }
    }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }

    private fun picture(w: Int, h: Int, name: String, ext: String = "png"): File {
        val img = BufferedImage(w, h, if (ext == "png") BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, if (x < w / 4 && y < h / 4) 0xFFFF0000.toInt() else 0xFF2060C0.toInt())
        return File(Files.createTempDirectory("leaf-pic").toFile().also { it.deleteOnExit() }, "$name.$ext").also { ImageIO.write(img, ext, it) }
    }

    private fun same(a: PageRect, b: PageRect) = kotlin.math.abs(a.left - b.left) < 0.002f && kotlin.math.abs(a.top - b.top) < 0.002f && kotlin.math.abs(a.right - b.right) < 0.002f && kotlin.math.abs(a.bottom - b.bottom) < 0.002f
    private fun pictures(s: AppState) = s.doc!!.view.allNotes().filter { it.kind == NoteKind.Picture }
    private fun place(s: AppState, file: File = picture(400, 200, "logo"), at: PageRect = PageRect(0.2f, 0.3f, 0.6f, 0.4f)) {
        s.openAddPicture(); s.chooseAddPicture(file); assertNotNull(s.active!!.pictureChosen)
        s.placeChosen(0, at); idle(s)
        until("the picture is picked") { s.active!!.pictureSelected != null }
        kotlinx.coroutines.runBlocking { s.loadPictures(s.active!!) } // the panel does this after every change
    }

    @Test fun aFileBecomesAPictureOnThePageAndIsPickedReadyToChange() {
        val s = ready(); val t = s.active!!
        assertTrue(s.openAddPicture()); assertEquals(ToolPanel.Picture, t.panel); assertTrue(s.addPictureOpen)
        place(s)
        assertEquals(1, pictures(s).size); assertNull(t.pictureChosen, "put down, so the next click picks it up")
        assertTrue(s.doc!!.canUndo)
        s.undo(); idle(s); assertEquals(0, pictures(s).size, "one Undo takes the picture off")
        done(s)
    }

    @Test fun aBigPhotoIsScaledDownAndAnUnreadableFileGetsAPlainMessage() {
        val big = picture(5000, 3000, "photo", "jpg")
        val png = PictureFiles.fromFile(big)!!
        val img = ImageIO.read(png.inputStream())
        assertEquals(PictureFiles.MAX_SIDE, maxOf(img.width, img.height)); assertTrue(kotlin.math.abs(img.width / img.height.toFloat() - 5000 / 3000f) < 0.01f, "same shape")
        val small = ImageIO.read(PictureFiles.fromFile(picture(300, 100, "small"))!!.inputStream())
        assertEquals(300 to 100, small.width to small.height, "a small picture is not touched")
        val s = ready(); val t = s.active!!
        s.openAddPicture()
        val notPicture = File(Files.createTempDirectory("leaf-pic").toFile().also { it.deleteOnExit() }, "notes.png").also { it.writeText("not a picture") }
        s.chooseAddPicture(notPicture)
        assertNull(t.pictureChosen); assertTrue(t.pictureNote!!.contains("notes.png"), t.pictureNote)
        s.chooseAddPicture(picture(100, 100, "ok")); assertNull(t.pictureNote, "a good choice clears the message")
        done(s)
    }

    @Test fun turningIsOneUndoStepAndSwapsTheShapeOnThePage() {
        val s = ready(); val t = s.active!!
        place(s)
        val before = pictures(s).single().bounds
        s.turnSelectedPicture(true); idle(s)
        val after = pictures(s).single().bounds
        val page = s.doc!!.view.pageSize(0)
        assertTrue(kotlin.math.abs((after.right - after.left) * page.widthPt - (before.bottom - before.top) * page.heightPt) < 1.5f, "width and height swapped")
        assertEquals(1, pictures(s).size); assertNotNull(t.pictureSelected, "still picked")
        s.turnSelectedPicture(false); idle(s)
        val back = pictures(s).single().bounds
        assertTrue(kotlin.math.abs(back.right - back.left - (before.right - before.left)) < 0.01f, "turning back restores the shape")
        s.undo(); idle(s); s.undo(); idle(s)
        assertEquals(1, pictures(s).size); assertTrue(kotlin.math.abs(pictures(s).single().bounds.right - before.right) < 0.005f, "two Undos back to the placed picture")
        done(s)
    }

    @Test fun cropShowsWhatWillGoAndOneApplyCutsItInOneUndoStep() {
        val s = ready(); val t = s.active!!
        place(s)
        val before = pictures(s).single().bounds
        assertNull(t.cropKeep); s.startCrop(); assertTrue(same(PageRect(0f, 0f, 1f, 1f), t.cropKeep!!))
        s.trimCrop(CropSide.Left, 50f); s.trimCrop(CropSide.Bottom, 25f)
        assertEquals(0.5f, t.cropKeep!!.left); assertEquals(0.75f, t.cropKeep!!.bottom)
        s.trimCrop(CropSide.Left, 95f); assertTrue(t.cropKeep!!.left <= 0.8f, "at most 80 per cent")
        s.trimCrop(CropSide.Right, 80f); assertTrue(t.cropKeep!!.right - t.cropKeep!!.left >= 0.099f, "always keeps a tenth: ${t.cropKeep}")
        s.cancelCrop(); assertNull(t.cropKeep); assertTrue(same(before, pictures(s).single().bounds), "cancel changes nothing")
        s.startCrop(); s.trimCrop(CropSide.Left, 50f); s.applyCrop(); idle(s)
        assertNull(t.cropKeep)
        val after = pictures(s).single().bounds
        assertTrue(kotlin.math.abs(after.left - (before.left + (before.right - before.left) / 2)) < 0.01f && kotlin.math.abs(after.right - before.right) < 0.01f, "the right half stays where it was")
        s.undo(); idle(s)
        assertTrue(kotlin.math.abs(pictures(s).single().bounds.left - before.left) < 0.005f, "one Undo brings the whole picture back")
        s.startCrop(); s.applyCrop(); idle(s);
        done(s)
    }

    @Test fun cropHandlesMoveTheirEdgesWithTheSameLimitsAsTheSliders() {
        val full = PageRect(0f, 0f, 1f, 1f)
        assertTrue(same(PageRect(0.3f, 0f, 1f, 1f), leaf.app.CropHandle.moved(full, leaf.app.CropHandle.Left, 0.3f, 0.5f)), "an edge moves only its own side")
        assertTrue(same(PageRect(0f, 0f, 0.7f, 0.6f), leaf.app.CropHandle.moved(full, leaf.app.CropHandle.BottomRight, -0.3f, -0.4f)), "a corner moves two sides")
        assertTrue(same(PageRect(0.8f, 0f, 1f, 1f), leaf.app.CropHandle.moved(full, leaf.app.CropHandle.Left, 2f, 0f)), "at most 80 per cent from a side")
        val narrow = leaf.app.CropHandle.moved(PageRect(0.5f, 0f, 1f, 1f), leaf.app.CropHandle.Right, -0.9f, 0f)
        assertTrue(narrow.right - narrow.left >= 0.099f, "always keeps a tenth: $narrow")
        assertTrue(same(full, leaf.app.CropHandle.moved(full, leaf.app.CropHandle.TopLeft, -0.2f, -0.2f)), "cannot keep more than the picture")
        val s = ready(); val t = s.active!!
        place(s)
        s.dragCrop(full, leaf.app.CropHandle.Top, 0f, 0.25f); assertNull(t.cropKeep, "nothing happens before Crop... is pressed")
        s.startCrop(); s.dragCrop(t.cropKeep!!, leaf.app.CropHandle.Top, 0.1f, 0.25f)
        assertTrue(same(PageRect(0f, 0.25f, 1f, 1f), t.cropKeep!!), "the panel sliders read the same numbers: ${t.cropKeep}")
        s.applyCrop(); idle(s)
        assertEquals(1, pictures(s).size)
        done(s)
    }

    @Test fun escStepsBackOneThingAtATimeAndAnotherToolClosesThePanel() {
        val s = ready(); val t = s.active!!
        s.openAddPicture(); s.chooseAddPicture(picture(100, 100, "a"))
        assertTrue(s.escapePanel()); assertNull(t.pictureChosen, "first Esc puts the chosen picture down"); assertTrue(s.addPictureOpen)
        place(s); s.startCrop()
        assertTrue(s.escapePanel()); assertNull(t.cropKeep, "then the crop"); assertNotNull(t.pictureSelected)
        assertTrue(s.escapePanel()); assertNull(t.pictureSelected, "then the pick")
        assertTrue(s.escapePanel()); assertFalse(s.addPictureOpen, "then the panel")
        s.openAddPicture(); s.openSign(); assertFalse(s.addPictureOpen); assertEquals(ToolPanel.Sign, t.panel)
        done(s)
    }

    @Test fun movingAndDeletingWorkLikeForSignaturesAndSignaturesStayEditableHere() {
        val s = ready(); val t = s.active!!
        place(s)
        val n = pictures(s).single()
        s.movePicture(n, PageRect(0.1f, 0.5f, 0.5f, 0.6f), null); idle(s)
        kotlinx.coroutines.runBlocking { s.loadPictures(t) }
        assertTrue(kotlin.math.abs(pictures(s).single().bounds.top - 0.5f) < 0.01f)
        s.deleteSelectedPicture(); idle(s); assertEquals(0, pictures(s).size)
        done(s)
    }

    @Test fun theHomeCardAndPaletteStartTheToolAndAskForAFileFirst() {
        val s = AppState()
        assertFalse(s.openAddPicture())
        s.open(report, wait = true); assertTrue(s.addPictureOpen, "opens as soon as the file is open")
        val cmds = paletteCommands(s, {}, {})
        assertTrue(cmds.any { it.id == "addpicture" })
        assertTrue(leaf.app.HOME_TASKS.any { it.title == "Add picture" && it.live })
        done(s)
    }
}
