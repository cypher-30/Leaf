import leaf.pdf.jvm.Pdf
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Edits run on a background thread while the UI keeps reading the document; nothing may break or show half-changed state. */
class ConcurrentReadTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")

    /** Reading an old view just after an edit replaced it fails plainly; that is expected and handled by the UI. */
    private fun expected(e: Throwable) = e is RejectedExecutionException || (e is IllegalStateException && e.message?.contains("closed") == true)

    @Test fun readingWhileEditingIsSafe() {
        val doc = Pdf.open(report)
        val unexpected = ConcurrentLinkedQueue<Throwable>()
        val reads = AtomicInteger()
        val stop = AtomicBoolean(false)
        val reader = thread {
            while (!stop.get()) {
                try {
                    doc.dirty; doc.canUndo; doc.canRedo; doc.revision
                    val v = doc.view
                    v.pageCount; v.pageSize(0); v.render(0, 150); v.links(0); v.text(0)
                    reads.incrementAndGet()
                } catch (e: Throwable) { if (!expected(e)) unexpected += e }
            }
        }
        try {
            repeat(12) { doc.rotatePage(0, 90) }
            repeat(6) { doc.undo() }
            repeat(3) { doc.redo() }
            doc.deletePage(1)
            doc.undo()
        } finally { stop.set(true); reader.join(10_000) }
        doc.close()
        assertTrue(unexpected.isEmpty(), "unexpected errors while reading during edits: ${unexpected.firstOrNull()}")
        assertTrue(reads.get() > 10, "the reader should have completed some reads (${reads.get()})")
    }

    @Test fun revisionAndStateAreConsistentAfterTheEdits() {
        Pdf.open(report).use { doc ->
            assertEquals(0, doc.revision)
            doc.rotatePage(0, 90); doc.rotatePage(0, 90)
            assertEquals(2, doc.revision)
            doc.undo()
            assertEquals(3, doc.revision, "undo is a new version too, so pages are re-rendered")
            assertTrue(doc.canUndo && doc.canRedo && doc.dirty)
            doc.undo()
            assertTrue(!doc.canUndo && doc.canRedo && !doc.dirty, "back at the original")
        }
    }
}
