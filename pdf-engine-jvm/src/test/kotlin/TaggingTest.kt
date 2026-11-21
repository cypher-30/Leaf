import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.pdf.TagEdit
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F072: automatic tags, the tag editor and the PDF/UA claim, checked with veraPDF's PDF/UA-1 rules. */
class TaggingTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun out() = File.createTempFile("tagged-", ".pdf").also { it.deleteOnExit() }

    @Test fun theReportPassesPdfUaOnceItsPictureIsDescribed() {
        val f = out()
        Pdf.open(report).use { d ->
            val made = d.autoTag("en")
            assertTrue(made > 20, "tagged $made parts")
            val tags = d.tags()
            println(tags.joinToString("\n") { "  ".repeat(it.depth) + "${it.id} ${it.type} p${it.page} \"${it.text.take(50)}\"" })
            assertEquals("Document", tags.first().type)
            assertTrue(tags.any { it.type == "H1" }, "a first-level heading")
            assertTrue(tags.count { it.type == "P" } > 10, "paragraphs")
            val fig = tags.first { it.type == "Figure" }
            val before = d.checkAccessibility()
            assertEquals(AccessStatus.Fail, before.first { it.id == "alt" }.status)
            assertEquals(fig.id, before.first { it.id == "alt" }.tag, "the check points at the picture's tag")
            assertEquals(AccessStatus.Warn, before.first { it.id == "pdfua" }.status); assertEquals(null, before.first { it.id == "pdfua" }.fix, "no claim while a check fails")
            d.editTags(TagEdit.Describe(fig.id, "A drawing of green hills under a yellow sun, with three beehives in a field."))
            val after = d.checkAccessibility()
            val failing = after.filter { it.status != AccessStatus.Pass && it.id != "bookmarks" && it.id != "pdfua" }
            assertTrue(failing.isEmpty(), failing.joinToString("\n") { "${it.id}: ${it.detail}" })
            assertEquals(AccessFix.ClaimUa, after.first { it.id == "pdfua" }.fix)
            d.fixAccessibility(AccessFix.ClaimUa)
            assertEquals(AccessStatus.Pass, d.checkAccessibility().first { it.id == "pdfua" }.status)
            d.saveCopy(f)
        }
        val v = Vera.ua(f)
        assertTrue(v.compliant, "veraPDF PDF/UA-1:\n$v")
    }

    @Test fun aFormIsTaggedButItsFontsAreNotEmbedded() {
        val f = out()
        Pdf.open(File("../testdata/leaf-test-2-form.pdf")).use { d ->
            d.autoTag("en")
            val c = d.checkAccessibility()
            assertEquals(AccessStatus.Fail, c.first { it.id == "fonts" }.status, "Leaf sees what veraPDF sees")
            assertEquals(AccessStatus.Pass, c.first { it.id == "annots" }.status, c.first { it.id == "annots" }.detail)
            assertEquals(AccessStatus.Pass, c.first { it.id == "content" }.status, c.first { it.id == "content" }.detail)
            d.saveCopy(f)
        }
        val v = Vera.ua(f).failures.map { it.substringBefore(':') }.toSet()
        assertEquals(setOf("5-1", "7.21.4.1-1"), v, "only the claim (not made) and the fonts")
    }

    @Test fun refusals() {
        Pdf.open(report).use { d ->
            d.autoTag("en")
            assertTrue(runCatching { d.autoTag("en") }.exceptionOrNull()!!.message!!.contains("already has tags"))
            assertTrue(runCatching { d.autoTag("not a language") }.isFailure)
        }
    }
}
