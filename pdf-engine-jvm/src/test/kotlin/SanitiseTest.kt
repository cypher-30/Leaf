import leaf.pdf.*
import leaf.pdf.jvm.Pdf
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSObject
import org.apache.pdfbox.cos.COSStream
import org.apache.pdfbox.cos.COSString
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import org.apache.pdfbox.pdmodel.PDJavascriptNameTreeNode
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDMetadata
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.common.PDStream
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentProperties
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript
import org.apache.pdfbox.pdmodel.interactive.action.PDActionLaunch
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.action.PDFormFieldAdditionalActions
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SanitiseTest {
    private fun n(s: String) = COSName.getPDFName(s)

    private class Opt(val mixed: Boolean = false, val unbalanced: Boolean = false, val plainOpen: Boolean = false)

    /** A page with: visible text, a hidden layer, a shown layer, a hidden membership dictionary, a hidden form XObject, and every kind of other detail. */
    private fun fixture(o: Opt = Opt()): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { d ->
            val page = PDPage(PDRectangle(300f, 400f)); d.addPage(page)
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            val res = PDResources(); res.put(n("F1"), font); page.resources = res
            val hiddenG = PDOptionalContentGroup("Secret layer"); val shownG = PDOptionalContentGroup("Shown layer")
            val ocp = PDOptionalContentProperties(); ocp.addGroup(hiddenG); ocp.addGroup(shownG); ocp.setGroupEnabled(hiddenG, false)
            d.documentCatalog.ocProperties = ocp
            fun ocmd(vararg g: PDOptionalContentGroup) = COSDictionary().also { m ->
                m.setName(COSName.TYPE, "OCMD"); m.setItem(n("OCGs"), COSArray().also { a -> g.forEach { a.add(it.cosObject) } }); m.setName(n("P"), "AnyOn")
            }
            val props = COSDictionary()
            props.setItem(n("MC0"), hiddenG.cosObject); props.setItem(n("MC1"), shownG.cosObject)
            props.setItem(n("MC2"), ocmd(hiddenG)); props.setItem(n("MC3"), ocmd(shownG, hiddenG))
            res.cosObject.setItem(n("Properties"), props)

            val form = PDStream(d); val fs = form.cosObject
            fs.setName(COSName.TYPE, "XObject"); fs.setName(n("Subtype"), "Form")
            fs.setItem(n("BBox"), PDRectangle(0f, 0f, 300f, 400f).cosObject)
            fs.setItem(n("Resources"), PDResources().also { it.put(n("F1"), font) }.cosObject)
            fs.setItem(n("OC"), hiddenG.cosObject)
            form.createOutputStream(COSName.FLATE_DECODE).use { it.write("BT /F1 14 Tf 50 150 Td (HIDDENFORM) Tj ET".toByteArray()) }
            res.cosObject.setItem(n("XObject"), COSDictionary().also { it.setItem(n("X0"), fs) })

            val sb = StringBuilder()
            sb.append("BT /F1 14 Tf 50 350 Td (VISIBLE TEXT) Tj ET\n")
            sb.append("/OC /MC0 BDC BT /F1 14 Tf 50 300 Td (SECRETLAYER) Tj ET EMC\n")
            sb.append("/OC /MC1 BDC BT /F1 14 Tf 50 250 Td (SHOWNLAYER) Tj ET EMC\n")
            sb.append("/OC /MC2 BDC BT /F1 14 Tf 50 200 Td (OCMDSECRET) Tj ET EMC\n/X0 Do\n")
            if (o.mixed) sb.append("/OC /MC3 BDC BT /F1 14 Tf 50 100 Td (MIXEDVISIBLE) Tj ET EMC\n")
            if (o.unbalanced) sb.append("/OC /MC0 BDC q BT /F1 14 Tf 50 60 Td (UNBALANCED) Tj ET EMC Q\n")
            val cs = PDStream(d); cs.createOutputStream(COSName.FLATE_DECODE).use { it.write(sb.toString().toByteArray()) }
            page.setContents(cs)

            if (o.plainOpen) d.documentCatalog.openAction = PDPageFitDestination().also { it.page = page }
            else d.documentCatalog.openAction = PDActionJavaScript("app.alert('open');")
            val names = PDDocumentNameDictionary(d.documentCatalog); d.documentCatalog.names = names
            names.setJavascript(PDJavascriptNameTreeNode().also { it.names = mapOf("startup" to PDActionJavaScript("app.alert('names');")) })
            val spec = PDComplexFileSpecification(); spec.file = "secret-attachment.txt"
            spec.embeddedFile = PDEmbeddedFile(d, ByteArrayInputStream("TOP SECRET ATTACHMENT".toByteArray()))
            names.embeddedFiles = PDEmbeddedFilesNameTreeNode().also { it.names = mapOf("secret-attachment.txt" to spec) }

            val launch = PDAnnotationLink().also { it.rectangle = PDRectangle(10f, 10f, 40f, 20f); it.action = PDActionLaunch().also { a -> a.cosObject.setString(n("F"), "evil.exe") } }
            val web = PDAnnotationLink().also { it.rectangle = PDRectangle(60f, 10f, 40f, 20f); it.action = PDActionURI().also { a -> a.uri = "https://example.org/bees" } }
            val acro = PDAcroForm(d); d.documentCatalog.acroForm = acro
            acro.defaultResources = PDResources().also { it.put(COSName.HELV, font) }; acro.defaultAppearance = "/Helv 10 Tf 0 g"
            val tf = PDTextField(acro); tf.partialName = "total"; acro.fields = listOf(tf)
            tf.widgets[0].also { it.rectangle = PDRectangle(120f, 10f, 80f, 20f); it.page = page }
            tf.actions = PDFormFieldAdditionalActions().also { it.c = PDActionJavaScript("event.value = 1 + 1;") }
            page.annotations = mutableListOf(launch, web, tf.widgets[0])

            page.cosObject.setItem(n("Thumb"), PDStream(d).also { it.createOutputStream().use { s -> s.write(0) } }.cosObject)
            d.documentCatalog.cosObject.setItem(n("PieceInfo"), COSDictionary().also { it.setString(n("Maker"), "Secret Maker Tool") })
            d.documentInformation.title = "Garden club plans"; d.documentInformation.author = "Amina Wanjiru"
            d.documentCatalog.metadata = PDMetadata(d).also { it.importXMPMetadata("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray()) }
            d.save(out)
        }
        return out.toByteArray()
    }

    /** Every name, text and decoded stream reachable from the file's root, as one string: what a person digging in the file could find. */
    private fun everything(d: PDDocument): String {
        val sb = StringBuilder(); val seen: MutableSet<COSBase> = Collections.newSetFromMap(IdentityHashMap())
        fun walk(b0: COSBase?) {
            val b = if (b0 is COSObject) b0.getObject() else b0
            if (b == null || !seen.add(b)) return
            when (b) {
                is COSStream -> { sb.append(runCatching { String(b.createInputStream().use { it.readBytes() }, Charsets.ISO_8859_1) }.getOrDefault("")).append(' '); for ((k, v) in b.entrySet()) { sb.append('/').append(k.name).append(' '); walk(v) } }
                is COSDictionary -> for ((k, v) in b.entrySet()) { sb.append('/').append(k.name).append(' '); walk(v) }
                is COSArray -> for (i in 0 until b.size()) walk(b.get(i))
                is COSName -> sb.append('/').append(b.name).append(' ')
                is COSString -> sb.append(b.string).append(' ')
            }
        }
        walk(d.document.trailer)
        return sb.toString()
    }

    private fun everything(file: File): String = Loader.loadPDF(file).use { everything(it) }
    private fun everything(bytes: ByteArray): String = Loader.loadPDF(bytes).use { everything(it) }

    /** Share of pixels that differ visibly between two renders (0 = identical). */
    private fun difference(a: PageBitmap, b: PageBitmap): Double {
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        var diff = 0
        for (i in a.bgra.indices step 4) if ((0..2).any { k -> kotlin.math.abs((a.bgra[i + k].toInt() and 255) - (b.bgra[i + k].toInt() and 255)) > 24 }) diff++
        return diff.toDouble() / (a.width * a.height)
    }

    private val everythingButNotes = SanitiseItem.entries.filter { it != SanitiseItem.Notes }.toSet()

    private fun tempDir() = File.createTempFile("sanitise", "").apply { delete(); mkdirs() }

    @Test fun theSurveyCountsEachKindOfDetail() {
        Pdf.open("t.pdf", fixture()).use { doc ->
            val s = doc.sanitiseSurvey()
            assertTrue(s.count(SanitiseItem.Details) >= 3, "details ${s.count(SanitiseItem.Details)}")
            assertEquals(2, s.count(SanitiseItem.Scripts)) // the open action and the document script
            assertEquals(1, s.count(SanitiseItem.FieldScripts))
            assertEquals(1, s.count(SanitiseItem.Attachments))
            assertEquals(1, s.count(SanitiseItem.Launch))
            assertEquals(1, s.count(SanitiseItem.HiddenLayers))
            assertEquals(2, s.count(SanitiseItem.Leftovers)) // the page picture and the program data
            assertEquals(0, s.count(SanitiseItem.Notes))
        }
    }

    @Test fun everythingChosenIsReallyGoneFromTheSavedCopyButWhatPeopleSeeStays() {
        val dir = tempDir()
        try {
            val bytes = fixture()
            val before = everything(bytes)
            for (word in listOf("JavaScript", "/JS ", "Launch", "evil.exe", "secret-attachment", "TOP SECRET", "SECRETLAYER", "OCMDSECRET", "HIDDENFORM", "Secret layer", "Garden club", "Secret Maker")) assertTrue(before.contains(word), "the fixture should contain $word")
            Pdf.open("t.pdf", bytes).use { doc ->
                val shotBefore = doc.view.render(0, 300)
                val r = doc.sanitise(everythingButNotes)
                assertEquals(0, r.notRemoved)
                assertEquals(1, r.removed[SanitiseItem.HiddenLayers])
                val copy = File(dir, "clean.pdf"); doc.saveCopy(copy)
                val after = everything(copy)
                for (word in listOf("JavaScript", "/JS ", "Launch", "evil.exe", "secret-attachment", "TOP SECRET", "SECRETLAYER", "OCMDSECRET", "HIDDENFORM", "Secret layer", "Garden club", "Amina", "Secret Maker", "/Thumb", "/AA ")) assertFalse(after.contains(word), "$word is still in the saved copy")
                for (word in listOf("VISIBLE TEXT", "SHOWNLAYER", "Shown layer", "/OCProperties", "https://example.org/bees")) assertTrue(after.contains(word), "$word should stay")
                Pdf.open(copy).use { assertTrue(difference(shotBefore, it.view.render(0, 300)) < 0.002, "the page looks different") }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun aLayerAlsoUsedByVisibleContentStaysListedButItsHiddenWordsGo() {
        val dir = tempDir()
        try {
            Pdf.open("t.pdf", fixture(Opt(mixed = true))).use { doc ->
                val shotBefore = doc.view.render(0, 300)
                val r = doc.sanitise(everythingButNotes)
                assertTrue(r.notRemoved >= 1)
                val copy = File(dir, "clean.pdf"); doc.saveCopy(copy)
                val after = everything(copy)
                assertFalse(after.contains("SECRETLAYER")); assertFalse(after.contains("HIDDENFORM")); assertFalse(after.contains("OCMDSECRET"))
                assertTrue(after.contains("MIXEDVISIBLE")); assertTrue(after.contains("Secret layer"), "the group must stay, or visible content would change")
                Pdf.open(copy).use { assertTrue(difference(shotBefore, it.view.render(0, 300)) < 0.002, "the page looks different") }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun aBlockThatCannotBeCutCleanlyIsLeftAloneAndCounted() {
        val dir = tempDir()
        try {
            Pdf.open("t.pdf", fixture(Opt(unbalanced = true))).use { doc ->
                val shotBefore = doc.view.render(0, 300)
                val r = doc.sanitise(everythingButNotes)
                assertTrue(r.notRemoved >= 1)
                assertEquals(null, r.removed[SanitiseItem.HiddenLayers])
                val copy = File(dir, "clean.pdf"); doc.saveCopy(copy)
                val after = everything(copy)
                assertTrue(after.contains("UNBALANCED")); assertTrue(after.contains("Secret layer")) // still there, still hidden
                assertFalse(after.contains("SECRETLAYER")) // the clean blocks were cut anyway
                Pdf.open(copy).use { assertTrue(difference(shotBefore, it.view.render(0, 300)) < 0.002, "the page looks different") }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun anOpenAtPageActionAndWebLinksAreKept() {
        val dir = tempDir()
        try {
            Pdf.open("t.pdf", fixture(Opt(plainOpen = true))).use { doc ->
                assertEquals(1, doc.sanitiseSurvey().count(SanitiseItem.Scripts)) // only the document script now
                doc.sanitise(everythingButNotes)
                val copy = File(dir, "clean.pdf"); doc.saveCopy(copy)
                Loader.loadPDF(copy).use { d ->
                    assertTrue(d.documentCatalog.cosObject.containsKey(n("OpenAction")), "the open-at-page action must stay")
                    assertTrue(everything(d).contains("https://example.org/bees"))
                    assertFalse(everything(d).contains("evil.exe"))
                }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun theDefaultsKeepFormScriptsAndLeafsOwnNotes() {
        val png = ByteArrayOutputStream().also { o -> javax.imageio.ImageIO.write(java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", o) }.toByteArray()
        Pdf.open("t.pdf", fixture()).use { doc ->
            doc.addNotes(listOf(Note.Picture(0, PageRect(0.1f, 0.1f, 0.3f, 0.2f), png, "Leaf picture"), Note.Comment(0, NoteColours.markers[0], PagePoint(0.5f, 0.5f), "Check this")))
            assertEquals(2, doc.view.notes(0).size)
            doc.sanitise(SanitiseItem.entries.filter { it.onByDefault }.toSet())
            assertEquals(2, doc.view.notes(0).size, "Leaf's pictures and comments must survive")
            assertEquals(1, doc.sanitiseSurvey().count(SanitiseItem.FieldScripts), "form scripts are not removed unless chosen")
            assertEquals(2, doc.sanitiseSurvey().count(SanitiseItem.Notes))
            doc.sanitise(setOf(SanitiseItem.Notes))
            assertEquals(0, doc.view.notes(0).size)
        }
    }

    @Test fun undoBringsEverythingBack() {
        Pdf.open("t.pdf", fixture()).use { doc ->
            val first = doc.sanitiseSurvey().found
            doc.sanitise(everythingButNotes)
            assertEquals(0, doc.sanitiseSurvey().let { it.count(SanitiseItem.Scripts) + it.count(SanitiseItem.Attachments) + it.count(SanitiseItem.HiddenLayers) })
            doc.undo()
            assertEquals(first, doc.sanitiseSurvey().found)
        }
    }

    /** Writes the sample used for the screenshots (testdata/leaf-test-4-hidden.pdf) when LEAF_WRITE_SAMPLE names the file; does nothing otherwise. */
    @Test fun writeTheSampleWhenAsked() { System.getenv("LEAF_WRITE_SAMPLE")?.let { File(it).writeBytes(fixture(Opt(mixed = true))) } }

    @Test fun aFileWithNothingHiddenSaysSo() {
        val bytes = ByteArrayOutputStream().also { o -> PDDocument().use { d -> d.addPage(PDPage()); d.save(o) } }.toByteArray()
        Pdf.open("t.pdf", bytes).use { doc -> assertEquals(0, doc.sanitiseSurvey().total) }
    }
}
