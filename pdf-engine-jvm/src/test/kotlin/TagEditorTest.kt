import leaf.pdf.AccessFix
import leaf.pdf.AccessStatus
import leaf.pdf.PageRect
import leaf.pdf.TagEdit
import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F072: the tag editor's changes keep the file valid PDF/UA (checked with veraPDF), and each is one undo step. */
class TagEditorTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")

    @Test fun changesAndATableStayValid() {
        val f = File.createTempFile("tagedit-", ".pdf").also { it.deleteOnExit() }
        Pdf.open(report).use { d ->
            d.autoTag("en")
            fun tags() = d.tags()
            fun byText(t: String) = tags().first { it.text == t && !it.hasParts }

            // change kind, and undo (parts of Table 2 and the chart, which have no links inside)
            d.editTags(TagEdit.Retype(byText("Egg").id, "H3")); assertEquals("H3", byText("Egg").type)
            d.undo(); assertEquals("P", byText("Egg").type); assertTrue(d.tags().isNotEmpty(), "one undo takes back only the change, not the tagging")

            // move down then up
            fun siblings(id: String) = tags().filter { it.id.substringBeforeLast('.') == id.substringBeforeLast('.') && it.id.count { c -> c == '.' } == id.count { c -> c == '.' } }.map { it.text }
            val larva = byText("Larva"); val before = siblings(larva.id)
            d.editTags(TagEdit.Move(larva.id, up = false))
            assertEquals(before.indexOf("Larva") + 1, siblings(byText("Larva").id).indexOf("Larva"))
            d.editTags(TagEdit.Move(byText("Larva").id, up = true))
            assertEquals(before, siblings(byText("Larva").id))

            // join with the next, then split back
            d.editTags(TagEdit.JoinNext(byText("Pupa (capped cell)").id))
            val joined = tags().first { it.text.startsWith("Pupa (capped cell)") && !it.hasParts }
            assertTrue(joined.text.contains("12 days"), joined.text)
            d.editTags(TagEdit.Split(joined.id))
            assertTrue(tags().any { it.text == "Pupa (capped cell)" && !it.hasParts })

            // language of one part, and decoration
            d.editTags(TagEdit.Language(byText("Total to emerge").id, "fr"))
            assertEquals("fr", byText("Total to emerge").language)
            val n = tags().size
            d.editTags(TagEdit.Decoration(byText("60").id))
            assertTrue(tags().none { it.text == "60" && !it.hasParts }); assertEquals(n - 1, tags().size)

            // a table: the area from the first header cell to the last cell of Table 1 on page 4
            val top = byText("Caste").bounds!!; val bottom = tags().first { it.text.startsWith("A few weeks") }.bounds!!
            val area = PageRect(top.left - 0.01f, top.top - 0.005f, bottom.right + 0.01f, bottom.bottom + 0.005f)
            val grid = d.tableGrid(3, area)
            assertEquals(3, grid.rows.size, "four rows: header and three castes"); assertEquals(3, grid.columns.size, "four columns")
            d.editTags(TagEdit.Table(3, area, grid.rows, grid.columns, headerRows = 1, headerColumns = 0))
            val t = tags()
            val table = t.first { it.type == "Table" }
            assertEquals(4, t.count { it.type == "TR" && it.id.startsWith(table.id + ".") })
            assertEquals(4, t.count { it.type == "TH" }); assertEquals(12, t.count { it.type == "TD" })
            assertEquals("Caste", t.first { it.type == "TH" }.text)
            assertTrue(t.none { it.type == "P" && it.text == "Caste" }, "the cell text moved into the table")

            d.editTags(TagEdit.Describe(t.first { it.type == "Figure" }.id, "Three beehives in a field under a yellow sun."))
            for (fig in tags().filter { it.type == "Figure" && it.alt.isNullOrBlank() }) d.editTags(TagEdit.Describe(fig.id, "A chart."))
            val c = d.checkAccessibility()
            assertEquals(AccessStatus.Pass, c.first { it.id == "tables" }.status)
            assertEquals(AccessFix.ClaimUa, c.first { it.id == "pdfua" }.fix, c.filter { it.status != AccessStatus.Pass }.joinToString { it.id + ": " + it.detail })
            d.fixAccessibility(AccessFix.ClaimUa)
            d.saveCopy(f)
        }
        val v = Vera.ua(f)
        assertTrue(v.compliant, "veraPDF PDF/UA-1 after editing:\n$v")
    }

    @Test fun refusalsAreInPlainWords() {
        Pdf.open(report).use { d ->
            d.autoTag("en")
            val doc = d.tags().first()
            assertTrue(runCatching { d.editTags(TagEdit.Retype(doc.id, "P")) }.exceptionOrNull()!!.message!!.contains("has other tags inside it"))
            val one = d.tags().first { it.type == "H1" }
            assertTrue(runCatching { d.editTags(TagEdit.Split(one.id)) }.exceptionOrNull()!!.message!!.contains("one piece"))
            assertTrue(runCatching { d.editTags(TagEdit.Language(one.id, "not a language")) }.isFailure)
            assertTrue(runCatching { d.editTags(TagEdit.Retype("9.9.9", "P")) }.exceptionOrNull()!!.message!!.contains("not in the file"))
        }
    }
}
