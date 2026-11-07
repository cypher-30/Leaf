import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class AttachmentsTest {
    private fun open() = Pdf.open(File("../testdata/leaf-test-1-report.pdf"))

    @Test fun aPlainFileHasNoAttachments() { open().use { assertTrue(it.attachments().isEmpty()) } }

    @Test fun addedFileComesBackWithSameBytesAndDescription() = open().use { d ->
        val data = ByteArray(3000) { (it * 7).toByte() }
        d.addAttachment("data.bin", data, "Raw numbers")
        val l = d.attachments(); assertEquals(1, l.size); assertEquals("data.bin", l[0].name); assertEquals(3000, l[0].sizeBytes); assertEquals("Raw numbers", l[0].description)
        assertContentEquals(data, d.attachmentBytes(l[0].key)); assertTrue(d.canUndo)
    }

    @Test fun sameNameGetsANumberAndRemoveTakesOnlyThatOne() = open().use { d ->
        d.addAttachment("a.txt", "one".toByteArray()); d.addAttachment("a.txt", "two".toByteArray())
        val l = d.attachments(); assertEquals(listOf("a.txt", "a (2).txt"), l.map { it.name }.sorted().let { listOf(it.first { n -> n == "a.txt" }, it.first { n -> n != "a.txt" }) })
        d.removeAttachment(l.first { it.name == "a.txt" }.key)
        assertEquals(listOf("two"), d.attachments().map { String(d.attachmentBytes(it.key)) })
    }

    @Test fun undoTakesTheAttachmentOffAgain() = open().use { d -> d.addAttachment("x.txt", "x".toByteArray()); d.undo(); assertTrue(d.attachments().isEmpty()) }

    @Test fun survivesSaveAndReopen() = open().use { d ->
        d.addAttachment("keep.txt", "kept".toByteArray())
        val out = File.createTempFile("leaf-att", ".pdf").also { it.deleteOnExit() }; d.saveCopy(out)
        Pdf.open(out).use { r -> assertEquals("kept", String(r.attachmentBytes(r.attachments().single().key))) }
    }

    @Test fun missingKeyGivesAPlainMessage() = open().use { d ->
        val e = assertFailsWith<IllegalArgumentException> { d.removeAttachment("nope") }; assertTrue(e.message!!.contains("no longer"))
    }

    @Test fun theFileStillRendersAfterAdding() = open().use { d -> d.addAttachment("x.txt", "x".toByteArray()); assertEquals(11, d.view.pageCount) }
}
