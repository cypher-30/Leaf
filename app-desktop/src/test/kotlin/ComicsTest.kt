import leaf.app.AppState
import leaf.app.Comics
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ComicsTest {
    private val dir = Files.createTempDirectory("leaf-cbz").toFile().also { it.deleteOnExit() }
    private fun png(): ByteArray { val b = ByteArrayOutputStream(); ImageIO.write(BufferedImage(60, 90, BufferedImage.TYPE_INT_RGB), "png", b); return b.toByteArray() }
    private fun cbz(name: String, vararg entries: Pair<String, ByteArray>): File = File(dir, name).also { f -> ZipOutputStream(f.outputStream()).use { z -> for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } } }

    @Test fun pagesComeOutInReadingOrderWithNumbersCompared() {
        val f = cbz("c.cbz", "page10.png" to png(), "page2.png" to png(), "page1.png" to png(), "notes.txt" to "x".toByteArray(), "__MACOSX/page1.png" to png(), "sub/.hidden.png" to png())
        val out = Comics.extract(f, File(dir, "out")); assertEquals(3, out.size); assertEquals(listOf("0001.png", "0002.png", "0003.png"), out.map { it.name })
        assertTrue(Comics.natural.compare("page2.png", "page10.png") < 0)
    }
    @Test fun namesInsideTheZipNeverDecideWhereFilesGo() {
        val f = cbz("evil.cbz", "../../evil.png" to png(), "/abs/evil2.png" to png())
        val out = Comics.extract(f, File(dir, "out2")); assertEquals(2, out.size); assertTrue(out.all { it.canonicalPath.startsWith(File(dir, "out2").canonicalPath) })
        assertTrue(!File(dir, "evil.png").exists() && !File(dir.parentFile, "evil.png").exists())
    }
    @Test fun refusalsAreInPlainWords() {
        assertTrue(assertFailsWith<IllegalArgumentException> { Comics.extract(cbz("empty.cbz", "readme.txt" to "x".toByteArray()), File(dir, "o")) }.message!!.contains("no page pictures"))
        assertTrue(assertFailsWith<IllegalArgumentException> { Comics.extract(File(dir, "x.cbr").also { it.writeText("x") }, File(dir, "o")) }.message!!.contains(".cbr"))
        assertTrue(assertFailsWith<IllegalArgumentException> { Comics.extract(File(dir, "bad.cbz").also { it.writeText("not a zip") }, File(dir, "o")) }.message!!.contains("damaged"))
    }
    @Test fun theStateAddsThePagesAndTheyMakeAPdf() {
        PdfBoxToolsData.set(dir)
        val s = AppState(); s.addComic(cbz("book.cbz", "1.png" to png(), "2.png" to png(), "3.png" to png()), wait = true)
        assertEquals(3, s.convertPictures.size); assertTrue(s.message!!.title.contains("3 pages"))
        val target = File(dir, "book.pdf"); s.picturesToPdf(wait = true, target = target)
        leaf.pdf.jvm.Pdf.open(target).use { assertEquals(3, it.view.pageCount) }
    }
}

private object PdfBoxToolsData { fun set(d: File) { leaf.pdf.jvm.PdfBoxTools.dataDir = d } }
