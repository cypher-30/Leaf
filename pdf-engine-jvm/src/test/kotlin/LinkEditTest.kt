import leaf.pdf.PageMargins
import leaf.pdf.PageRect
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkEditTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.002f
    private val box = PageRect(0.2f, 0.3f, 0.5f, 0.4f)

    @Test fun readsTheRealLinksOfTheReport() {
        Pdf.open(report).use { doc ->
            val spots = doc.linkSpots()
            val annots = Loader.loadPDF(report).use { d -> d.pages.sumOf { p -> p.annotations.count { it is PDAnnotationLink } } }
            assertEquals(annots, spots.size)
            assertTrue(spots.any { it.uri == "https://www.example.org/bees" })
            assertTrue(spots.any { it.destPage != null && it.uri == null })
        }
    }

    @Test fun anAddedWebLinkLandsInTheBoxAndHasNoBorder() {
        Pdf.open(report).use { doc ->
            val before = doc.view.links(4).size
            doc.addLink(4, box, "www.example.org/new", null)
            val added = doc.view.links(4).single { it.uri == "https://www.example.org/new" }
            assertEquals(before + 1, doc.view.links(4).size)
            assertTrue(near(added.left, 0.2f) && near(added.right, 0.5f) && near(added.top, 0.3f) && near(added.bottom, 0.4f), "box was ${added.left},${added.top},${added.right},${added.bottom}")
            val spot = doc.linkSpots().single { it.uri == "https://www.example.org/new" }
            assertEquals(4, spot.page)
            // the saved file says "no line" outright
            val out = File.createTempFile("leaf-linkedit-border", ".pdf"); out.deleteOnExit()
            doc.saveCopy(out)
            Loader.loadPDF(out).use { d ->
                val l = d.getPage(4).annotations.filterIsInstance<PDAnnotationLink>().single { (it.action as? org.apache.pdfbox.pdmodel.interactive.action.PDActionURI)?.uri == "https://www.example.org/new" }
                val b = l.cosObject.getDictionaryObject(COSName.BORDER) as org.apache.pdfbox.cos.COSArray
                assertEquals(listOf(0f, 0f, 0f), (0 until 3).map { b.getInt(it).toFloat() })
            }
        }
    }

    @Test fun boxLandsRightOnEveryQuarterTurnAndAnOffsetCropBox() {
        for (turn in listOf(0, 90, 180, 270)) {
            Pdf.open(report).use { doc ->
                if (turn != 0) doc.rotatePage(1, turn)
                doc.cropPages(PageMargins(30f, 20f, 10f, 40f), listOf(1)) // the crop box no longer starts at the origin
                doc.addLink(1, box, null, 3)
                val got = doc.view.links(1).single { it.destPage == 3 && it.uri == null && near(it.left, 0.2f) && near(it.top, 0.3f) }
                assertTrue(near(got.left, 0.2f) && near(got.right, 0.5f) && near(got.top, 0.3f) && near(got.bottom, 0.4f), "turn $turn: ${got.left},${got.top},${got.right},${got.bottom}")
            }
        }
    }

    @Test fun aLinkToAPageGoesThere() {
        Pdf.open(report).use { doc ->
            doc.addLink(0, box, null, 7)
            assertEquals(7, doc.linkSpots().single { it.page == 0 && it.rect.left > 0.19f && it.rect.left < 0.21f }.destPage)
        }
    }

    @Test fun retargetingChangesOnlyThatLink() {
        Pdf.open(report).use { doc ->
            val all = doc.linkSpots()
            val ext = all.single { it.uri == "https://www.example.org/bees" }
            doc.changeLink(ext.id, null, 5)
            val after = doc.linkSpots()
            assertEquals(all.size, after.size)
            assertNull(after.firstOrNull { it.uri == "https://www.example.org/bees" })
            val moved = after.single { it.page == ext.page && near(it.rect.left, ext.rect.left) && near(it.rect.top, ext.rect.top) }
            assertEquals(5, moved.destPage); assertNull(moved.uri)
            // and back to an address
            doc.changeLink(moved.id, "mailto:a@example.org", null)
            assertEquals("mailto:a@example.org", doc.linkSpots().single { it.page == ext.page && near(it.rect.left, ext.rect.left) && near(it.rect.top, ext.rect.top) }.uri)
        }
    }

    @Test fun deletingTakesOffOneLinkAndUndoBringsItBack() {
        Pdf.open(report).use { doc ->
            val all = doc.linkSpots()
            val victim = all.first { it.page == 2 && it.uri != null }
            doc.deleteLink(victim.id)
            assertEquals(all.size - 1, doc.linkSpots().size)
            assertNull(doc.linkSpots().firstOrNull { it.uri == victim.uri })
            doc.undo()
            assertEquals(all.size, doc.linkSpots().size)
            assertNotNull(doc.linkSpots().firstOrNull { it.uri == victim.uri })
        }
    }

    @Test fun addressesAreCleanedAndBadOnesRefused() {
        Pdf.open(report).use { doc ->
            val n = doc.linkSpots().size
            for (bad in listOf("", "   ", "javascript:alert(1)", "file:///C:/x.exe", "ftp://x.org", "two words.org", "nodots", "https:", "launch:cmd")) {
                assertFailsWith<IllegalArgumentException>("should refuse \"$bad\"") { doc.addLink(0, box, bad, null) }
            }
            assertEquals(n, doc.linkSpots().size)
            assertFailsWith<IllegalArgumentException> { doc.addLink(0, box, null, 99) }
            assertFailsWith<IllegalArgumentException> { doc.addLink(0, box, null, null) }
            assertFailsWith<IllegalArgumentException> { doc.addLink(0, box, "www.a.org", 1) }
            assertFailsWith<IllegalArgumentException> { doc.addLink(0, PageRect(0.2f, 0.3f, 0.2005f, 0.3005f), "www.a.org", null) }
            doc.addLink(0, box, "  me@example.org ", null); doc.addLink(0, PageRect(0.6f, 0.3f, 0.9f, 0.4f), "HTTP://Example.org/A", null); doc.addLink(0, PageRect(0.6f, 0.5f, 0.9f, 0.6f), "localhost:8080/x", null)
            val uris = doc.linkSpots().filter { it.page == 0 }.mapNotNull { it.uri }
            assertTrue("mailto:me@example.org" in uris, "$uris")
            assertTrue("http://Example.org/A" in uris, "$uris")
            assertTrue("https://localhost:8080/x" in uris, "$uris")
        }
    }

    @Test fun aTextAddressThatIsNotALinkIsNotOffered() {
        Pdf.open(report).use { doc ->
            // PDFium also reports web addresses it finds in the text; only real link boxes may be edited
            val real = doc.linkSpots().count { it.page == 2 }
            val shown = doc.view.links(2).size
            assertTrue(real <= shown, "editable $real, shown $shown")
            assertEquals(Loader.loadPDF(report).use { d -> d.getPage(2).annotations.count { it is PDAnnotationLink } }, real)
        }
    }

    @Test fun savingKeepsTheNewLink() {
        Pdf.open(report).use { doc ->
            doc.addLink(3, box, "https://www.example.org/saved", null)
            val out = File.createTempFile("leaf-linkedit-save", ".pdf"); out.deleteOnExit()
            doc.saveCopy(out)
            Pdf.open(out).use { again -> assertTrue(again.linkSpots().any { it.uri == "https://www.example.org/saved" && it.page == 3 }) }
        }
    }
}
