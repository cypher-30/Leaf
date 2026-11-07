import leaf.app.AppState
import leaf.pdf.MeasureUnit
import leaf.pdf.distancePoints
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasureUiTest {
    private val dir = Files.createTempDirectory("leaf-meas").toFile().also { it.deleteOnExit() }
    private fun opened(n: String = "leaf-test-1-report.pdf") = AppState().also { it.open(File("../testdata/$n").copyTo(File(dir, n), overwrite = true), wait = true); it.openMeasure() }

    @Test fun unitsConvertAndWriteSensibly() {
        assertEquals("25.4 mm", MeasureUnit.Millimetres.length(72.0)); assertEquals("1.00 in", MeasureUnit.Inches.length(72.0))
        assertEquals("72.0 pt", MeasureUnit.Points.length(72.0)); assertEquals("2.54 cm", MeasureUnit.Centimetres.length(72.0))
        assertEquals("645 mm²", MeasureUnit.Millimetres.area(72.0 * 72.0))
    }
    @Test fun distanceUsesTheShownPageSize() { assertEquals(500.0, distancePoints(0f, 0f, 0.6f, 0.8f, 500f, 500f).let { Math.round(it).toDouble() }); assertEquals(300.0, distancePoints(0.1f, 0.5f, 0.6f, 0.5f, 600f, 800f), 0.01) }

    @Test fun distanceModeGivesAnExactReadingAndChangesNothing() {
        val s = opened(); val t = s.active!!; val sz = t.doc.view.pageSize(0); s.chooseMeasureMode(2)
        s.measureDrag(0, 0.1f, 0.5f, 0.6f, 0.5f)
        val pts = 0.5 * sz.widthPt; assertEquals("Distance: " + MeasureUnit.Millimetres.length(pts), t.measureText); assertFalse(t.doc.dirty)
        s.chooseMeasureUnit(MeasureUnit.Inches); assertEquals("Distance: " + MeasureUnit.Inches.length(pts), t.measureText)
    }
    @Test fun areaModeGivesWidthHeightAndArea() {
        val s = opened(); val t = s.active!!; val sz = t.doc.view.pageSize(0); s.chooseMeasureMode(3)
        s.measureDrag(0, 0.2f, 0.2f, 0.4f, 0.3f)
        assertTrue(t.measureText!!.contains("Width " + MeasureUnit.Millimetres.length(0.2 * sz.widthPt)) && t.measureText!!.contains("area "), t.measureText)
    }
    @Test fun snapshotMakesAPictureOfThatPartWithRealColours() {
        val s = opened(); val t = s.active!!; s.chooseMeasureMode(0)
        s.measureDrag(0, 0.0f, 0.0f, 1.0f, 0.12f, wait = true)   // the report's cover has a green band across the top
        val img = t.measureImage; assertNotNull(img); val p = img.getRGB(img.width / 2, 2)
        val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
        assertTrue(g > b && b > r, "the band is teal green (more blue than red); swapped channels would be olive: r=$r g=$g b=$b")
        val out = File(dir, "snap.png"); s.saveSnapshot(out); assertTrue(out.length() > 1000); assertTrue(t.measureNote!!.contains("snap.png"))
    }
    @Test fun magnifyDrawsBiggerThanSnapshot() {
        val s = opened(); val t = s.active!!; s.chooseMeasureMode(0); s.measureDrag(0, 0.2f, 0.4f, 0.4f, 0.5f, wait = true); val a = t.measureImage!!.width
        s.chooseMeasureMode(1); s.measureDrag(0, 0.2f, 0.4f, 0.4f, 0.5f, wait = true); assertTrue(t.measureImage!!.width > a, "magnify ${t.measureImage!!.width} vs snapshot $a")
    }
    @Test fun aLimitedFileRefusesSnapshotsButStillMeasures() {
        val s = opened("leaf-test-5-limited.pdf"); val t = s.active ?: return
        val end = System.nanoTime() + 20_000_000_000L; while (t.measureLimited == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } }
        s.chooseMeasureMode(0); s.measureDrag(0, 0.1f, 0.1f, 0.5f, 0.5f, wait = true); assertNull(t.measureImage); assertTrue(t.measureError!!.contains("turned off copying"))
        s.chooseMeasureMode(2); s.measureDrag(0, 0.1f, 0.1f, 0.5f, 0.5f); assertNotNull(t.measureText)
    }
    @Test fun withNoFileItAsksForOneAndEscStepsBack() {
        val a = AppState(); assertFalse(a.openMeasure()); assertTrue(a.measureAfterOpen)
        val s = opened(); s.chooseMeasureMode(2); s.measureDrag(0, 0.1f, 0.1f, 0.5f, 0.5f)
        assertTrue(s.escapePanel()); assertNull(s.active!!.measureText); assertTrue(s.measureOpen); assertTrue(s.escapePanel()); assertFalse(s.measureOpen)
    }
}
