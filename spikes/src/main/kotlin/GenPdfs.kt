import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random

val LOREM = ("The tenant may grow fruit vegetables and flowers for personal use. Selling produce from the plot requires " +
    "written consent from the association. Structures such as sheds cold frames and water butts may be placed on the plot " +
    "provided they do not exceed two metres in height and are kept in good repair. Hosepipes may be used only between " +
    "6 pm and 9 am during the summer season and never during an official water restriction.").split(" ")

fun wrap(words: List<String>, per: Int) = words.chunked(per).map { it.joinToString(" ") }

fun main() {
    val out = File("testdata").apply { mkdirs() }
    val t0 = System.nanoTime()

    // 1. 300-page text PDF, standard font (simple Tj)
    PDDocument().use { doc ->
        val font = PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN)
        repeat(300) { p ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText(); cs.setFont(font, 11f); cs.setLeading(15f); cs.newLineAtOffset(56f, 780f)
                cs.showText("Page ${p + 1} - Greenway allotment rules"); cs.newLine(); cs.newLine()
                repeat(44) { l ->
                    val rot = LOREM.drop((l * 3 + p) % LOREM.size) + LOREM
                    cs.showText(rot.take(13).joinToString(" ")); cs.newLine()
                }
                cs.endText()
            }
        }
        doc.save(File(out, "text300.pdf"))
    }
    println("text300.pdf ${File(out, "text300.pdf").length() / 1024} KB")

    // 2. scan-like PDF: noisy A4 300dpi JPEGs (~2-3 MB each)
    val rnd = Random(1)
    val pages = 120
    PDDocument().use { doc ->
        repeat(pages) { p ->
            val img = BufferedImage(2480, 3508, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.color = java.awt.Color(240, 238, 232); g.fillRect(0, 0, img.width, img.height)
            g.color = java.awt.Color(30, 30, 30); g.font = java.awt.Font("Georgia", java.awt.Font.PLAIN, 56)
            for (l in 0 until 40) g.drawString(LOREM.drop((l * 5 + p) % LOREM.size).take(9).joinToString(" "), 200, 300 + l * 78)
            g.dispose()
            for (y in 0 until img.height step 1) for (x in 0 until img.width step 1) {
                val n = rnd.nextInt(60) - 30
                val c = img.getRGB(x, y)
                val r = ((c shr 16 and 255) + n).coerceIn(0, 255); val gg = ((c shr 8 and 255) + n).coerceIn(0, 255); val b = ((c and 255) + n).coerceIn(0, 255)
                img.setRGB(x, y, (r shl 16) or (gg shl 8) or b)
            }
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            val pdImg = JPEGFactory.createFromImage(doc, img, 0.85f, 300)
            PDPageContentStream(doc, page).use { it.drawImage(pdImg, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height) }
            if (p % 20 == 0) println("scan page $p")
        }
        doc.save(File(out, "scan120.pdf"))
    }
    println("scan120.pdf ${File(out, "scan120.pdf").length() / (1024 * 1024)} MB")

    // 3. text PDFs for the edit spike: standard font, TJ kerning, embedded subset Latin, embedded subset Cyrillic
    val arial = File("C:/Windows/Fonts/arial.ttf")
    fun editSample(name: String, build: (PDDocument, PDPageContentStream) -> Unit) {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { build(doc, it) }
            doc.save(File(out, name))
        }
    }
    val para = listOf("The tenant may grow fruit and flowers for personal use.", "Selling produce from the plot requires written consent.", "Structures may be placed on the plot if kept in good repair.")
    editSample("edit-std.pdf") { _, cs ->
        val f = PDType1Font(Standard14Fonts.FontName.HELVETICA)
        cs.beginText(); cs.setFont(f, 12f); cs.setLeading(18f); cs.newLineAtOffset(56f, 760f)
        para.forEach { cs.showText(it); cs.newLine() }; cs.endText()
    }
    editSample("edit-kerned.pdf") { _, cs ->
        val f = PDType1Font(Standard14Fonts.FontName.HELVETICA)
        cs.beginText(); cs.setFont(f, 12f); cs.newLineAtOffset(56f, 760f)
        // words split across TJ array elements with kerning numbers between them
        for (line in para) {
            val parts = ArrayList<Any>()
            line.split(" ").forEachIndexed { i, w -> parts.add(if (i == 0) w else " $w"); parts.add(-20f) }
            cs.showTextWithPositioning(parts.toTypedArray())
            cs.newLineAtOffset(0f, -18f)
        }
        cs.endText()
    }
    if (arial.exists()) {
        editSample("edit-subset-latin.pdf") { doc, cs ->
            val f = PDType0Font.load(doc, arial.inputStream(), true)
            cs.beginText(); cs.setFont(f, 12f); cs.setLeading(18f); cs.newLineAtOffset(56f, 760f)
            para.forEach { cs.showText(it); cs.newLine() }; cs.endText()
        }
        editSample("edit-subset-cyrillic.pdf") { doc, cs ->
            val f = PDType0Font.load(doc, arial.inputStream(), true)
            cs.beginText(); cs.setFont(f, 12f); cs.setLeading(18f); cs.newLineAtOffset(56f, 760f)
            listOf("Арендатор может выращивать фрукты и цветы для личного пользования.", "Продажа продукции требует письменного согласия.", "Постройки допускаются при хорошем состоянии.").forEach { cs.showText(it); cs.newLine() }
            cs.endText()
        }
    } else println("arial.ttf not found: skipping embedded-font samples")
    println("done in ${(System.nanoTime() - t0) / 1_000_000} ms")
}
