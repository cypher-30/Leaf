import leaf.pdf.jvm.Pdf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Performance threshold "edit one word under 1 s": the check, the change (one undo step) and drawing the page again. */
class EditWordTimingTest {
    private fun copyOf(f: File) = File.createTempFile("editword-", ".pdf").also { it.deleteOnExit(); f.copyTo(it, overwrite = true) }

    private fun time(file: File, page: Int): List<Long> = Pdf.open(copyOf(file)).use { d ->
        d.view.render(page, 1000) // warm: the page has been seen before the edit, as in the app
        (0 until 5).map { i ->
            val run = d.view.textRuns(page).filter { it.text.split(' ').size >= 3 }[i]
            val words = run.text.split(' ').toMutableList(); words[1] = words[1].reversed()
            val t0 = System.nanoTime()
            val chk = d.view.checkTextEdit(page, run.id, words.joinToString(" "))
            d.editText(page, run.id, words.joinToString(" "), redraw = chk.kind == leaf.pdf.TextEditKind.Redraw)
            d.view.render(page, 1000)
            (System.nanoTime() - t0) / 1_000_000
        }
    }

    @Test fun oneWordIsChangedAndShownInUnderASecond() {
        val report = time(File("../testdata/leaf-test-1-report.pdf"), 2)
        val big = File("../spikes/testdata/text300.pdf").takeIf { it.isFile }?.let { time(it, 150) }
        println("edit one word, report page 3: $report ms" + (big?.let { "; text300 page 151: $it ms" } ?: "; text300 not present"))
        assertTrue(report.sorted()[2] < 1000, "median $report")
        big?.let { assertTrue(it.sorted()[2] < 1000, "median $it") }
    }
}
