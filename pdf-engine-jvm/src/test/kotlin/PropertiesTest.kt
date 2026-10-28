import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDMetadata
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PropertiesTest {
    private val xmp = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:pdf="http://ns.adobe.com/pdf/1.3/" pdf:Keywords="old">
<dc:title><rdf:Alt><rdf:li xml:lang="x-default">Old title</rdf:li></rdf:Alt></dc:title>
<dc:creator><rdf:Seq><rdf:li>Old author</rdf:li></rdf:Seq></dc:creator>
</rdf:Description></rdf:RDF></x:xmpmeta><?xpacket end="w"?>"""

    private fun sample(withXmp: Boolean, badXmp: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            d.addPage(PDPage(PDRectangle.A4))
            d.documentInformation.title = "Old title"; d.documentInformation.author = "Old author"; d.documentInformation.creator = "Test maker"
            if (withXmp) d.documentCatalog.metadata = PDMetadata(d).also { it.importXMPMetadata((if (badXmp) "<not xml" else xmp).toByteArray()) }
            d.save(out)
        }
        return out.toByteArray()
    }

    private fun xmpOf(file: File): String = Loader.loadPDF(file).use { d -> d.documentCatalog.metadata!!.createInputStream().use { String(it.readBytes(), Charsets.UTF_8) } }

    @Test fun readsTheDetailsOfAFile() {
        Pdf.open("t.pdf", sample(false)).use { doc ->
            val p = doc.properties()
            assertEquals("Old title", p.title); assertEquals("Old author", p.author); assertEquals("Test maker", p.madeWith)
            assertEquals(1, p.pageCount); assertEquals(595f, p.firstPageWidthPt, 1f)
            assertTrue(p.fileBytes > 0); assertTrue(!p.hasForm && !p.hasNotes && !p.hasBookmarks)
            assertEquals("A4 (210 x 297 mm)", pageSizeLabel(p.firstPageWidthPt, p.firstPageHeightPt))
        }
    }

    @Test fun savedChangesSurviveAFreshLoadAndUndoBringsTheOldOnesBack() {
        val dir = File.createTempFile("props", "").apply { delete(); mkdirs() }
        try {
            Pdf.open("t.pdf", sample(false)).use { doc ->
                assertNull(doc.setProperties("Αναφορά Отчёт", "Ana", "About bees", "bees, honey"))
                val copy = File(dir, "copy.pdf"); doc.saveCopy(copy)
                Loader.loadPDF(copy).use { d ->
                    assertEquals("Αναφορά Отчёт", d.documentInformation.title)
                    assertEquals("bees, honey", d.documentInformation.keywords)
                    assertNotNull(d.documentInformation.modificationDate)
                }
                assertEquals("Ana", doc.properties().author)
                doc.undo()
                assertEquals("Old title", doc.properties().title)
                doc.redo()
                assertEquals("About bees", doc.properties().subject)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun blankClearsADetail() {
        Pdf.open("t.pdf", sample(false)).use { doc ->
            doc.setProperties("", "  ", "", "")
            val p = doc.properties()
            assertEquals("", p.title); assertEquals("", p.author)
        }
    }

    @Test fun infoAndXmpAgreeAfterAChange() {
        val dir = File.createTempFile("props", "").apply { delete(); mkdirs() }
        try {
            Pdf.open("t.pdf", sample(true)).use { doc ->
                assertNull(doc.setProperties("Новый Title", "New <author> & co", "", "k1; k2"))
                val copy = File(dir, "copy.pdf"); doc.saveCopy(copy)
                val x = xmpOf(copy)
                assertTrue(x.contains("Новый Title")); assertTrue(!x.contains("Old title"))
                assertTrue(x.contains("New &lt;author&gt; &amp; co")); assertTrue(!x.contains("Old author"))
                assertTrue(x.contains("k1; k2")); assertTrue(!x.contains("\"old\""))
                assertTrue(x.contains("ModifyDate"))
                assertTrue(x.contains("xpacket")) // the wrapper programs look for is kept
                Loader.loadPDF(copy).use { assertEquals("Новый Title", it.documentInformation.title) }
            }
        }  finally { dir.deleteRecursively() }
    }

    @Test fun anXmpThatCannotBeReadIsLeftAloneAndSaysSo() {
        Pdf.open("t.pdf", sample(true, badXmp = true)).use { doc ->
            assertEquals(PdfPropertiesNote.text, doc.setProperties("T", "", "", ""))
            assertEquals("T", doc.properties().title) // the Info details were still changed
        }
    }

    @Test fun tooLongIsRefusedInPlainWords() {
        Pdf.open("t.pdf", sample(false)).use { doc ->
            val e = kotlin.runCatching { doc.setProperties("x".repeat(2001), "", "", "") }.exceptionOrNull()
            assertTrue(e is IllegalArgumentException && e.message!!.contains("at most"))
            assertEquals("Old title", doc.properties().title)
        }
    }
}

private object PdfPropertiesNote {
    val text = "The title, author and other details were changed, but the second copy of them inside this file could not be updated, so some programs may still show the old ones."
}
