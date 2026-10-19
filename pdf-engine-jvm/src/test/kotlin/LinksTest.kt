import leaf.pdf.jvm.Pdf
import leaf.pdf.jvm.normaliseLink
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinksTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.002f

    @Test fun reportLinksMatchTheAnnotations() {
        val expected = Loader.loadPDF(report).use { d -> d.pages.map { p -> p.annotations.count { it is PDAnnotationLink } } }
        assertTrue(expected.sum() > 20, "the report should contain many links")
        Pdf.open(report).use { doc ->
            val v = doc.view
            for (i in 0 until v.pageCount) assertEquals(expected[i], v.links(i).size, "link count on page ${i + 1}")
            val ext = v.links(2).single { it.uri != null }
            assertEquals("https://www.example.org/bees", ext.uri); assertNull(ext.destPage)
            val internal = v.links(1).first { it.destPage != null }
            assertNotNull(internal.destPage); assertNull(internal.uri)
            assertTrue(internal.destPage!! in 0 until v.pageCount)
        }
    }

    /** The external link rect on page 3 is [232.03, 456.63, 322.45, 468.03] on a 595.28 x 841.89 page. */
    @Test fun externalLinkLandsWhereTheTextIs() {
        Pdf.open(report).use { doc ->
            val l = doc.view.links(2).single { it.uri != null }
            assertTrue(near(l.left, 232.0285f / 595.2756f) && near(l.right, 322.4547f / 595.2756f), "x was ${l.left}..${l.right}")
            assertTrue(near(l.top, (841.8898f - 468.0276f) / 841.8898f) && near(l.bottom, (841.8898f - 456.6276f) / 841.8898f), "y was ${l.top}..${l.bottom}")
        }
    }

    @Test fun rotatingThePageMovesTheLink() {
        Pdf.open(report).use { doc ->
            val before = doc.view.links(2).single { it.uri != null }
            doc.rotatePage(2, 90)
            val after = doc.view.links(2).single { it.uri != null }
            // Turned clockwise: (x, y) from the top-left becomes (1 - y, x).
            assertTrue(near(after.left, 1 - before.bottom) && near(after.right, 1 - before.top), "x ${after.left}..${after.right}")
            assertTrue(near(after.top, before.left) && near(after.bottom, before.right), "y ${after.top}..${after.bottom}")
        }
    }

    @Test fun rotationMathForAllQuarterTurns() {
        // A box in the top-left quarter of a page whose crop box does not start at the origin.
        fun box(rot: Int) = normaliseLink(110f, 250f, 150f, 290f, 100f, 100f, 200f, 200f, rot, "x", null)
        val r0 = box(0); assertTrue(near(r0.left, 0.05f) && near(r0.right, 0.25f) && near(r0.top, 0.05f) && near(r0.bottom, 0.25f))
        val r90 = box(90); assertTrue(near(r90.left, 0.75f) && near(r90.right, 0.95f) && near(r90.top, 0.05f) && near(r90.bottom, 0.25f))
        val r180 = box(180); assertTrue(near(r180.left, 0.75f) && near(r180.right, 0.95f) && near(r180.top, 0.75f) && near(r180.bottom, 0.95f))
        val r270 = box(270); assertTrue(near(r270.left, 0.05f) && near(r270.right, 0.25f) && near(r270.top, 0.75f) && near(r270.bottom, 0.95f))
    }
}
