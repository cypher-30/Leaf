import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.File
import javax.imageio.ImageIO

fun main(args: Array<String>) {
    val files = File("testdata/edited").listFiles { x -> x.extension == "pdf" }!!.toList() + File("testdata/edit-kerned.pdf") + File("testdata/edit-subset-latin.pdf")
    for (f in files) {
        Loader.loadPDF(f).use { d ->
            val img = PDFRenderer(d).renderImageWithDPI(0, 110f)
            val crop = img.getSubimage(0, 0, img.width, 260)
            ImageIO.write(crop, "png", File(f.parentFile, f.nameWithoutExtension + ".png"))
        }
    }
}
