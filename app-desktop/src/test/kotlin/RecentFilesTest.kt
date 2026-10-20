import leaf.app.AppState
import leaf.app.RecentFiles
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The recent-files list: order, duplicates, cap, damage, missing files, and that checks never touch the real list. */
class RecentFilesTest {
    private fun store(max: Int = 12) = RecentFiles(Files.createTempDirectory("leaf-recent").toFile(), max)
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private val form = File("../testdata/leaf-test-2-form.pdf")

    @Test fun newestFirstWithNoDuplicates() {
        val r = store()
        r.record(File("C:/a/one.pdf"), 3, now = 1); r.record(File("C:/a/two.pdf"), 5, now = 2); r.record(File("C:/a/one.pdf"), 4, now = 3)
        val l = r.list()
        assertEquals(listOf("one.pdf", "two.pdf"), l.map { File(it.path).name })
        assertEquals(4, l[0].pages, "the newer record replaced the older entry")
    }

    @Test fun theListIsCapped() {
        val r = store(max = 3)
        for (i in 1..6) r.record(File("C:/a/f$i.pdf"), 1, now = i.toLong())
        assertEquals(listOf("f6.pdf", "f5.pdf", "f4.pdf"), r.list().map { File(it.path).name })
    }

    @Test fun aDamagedListIsTreatedAsEmptyAndIsReplacedByTheNextRecord() {
        val dir = Files.createTempDirectory("leaf-recent").toFile()
        File(dir, "recent.txt").writeText("garbage without tabs\n\u0000\u0000\nx\ty\n")
        val r = RecentFiles(dir)
        assertEquals(0, r.list().size)
        r.record(File("C:/a/ok.pdf"), 2)
        assertEquals(1, r.list().size)
    }

    @Test fun removeTakesOneFileOff() {
        val r = store()
        r.record(File("C:/a/one.pdf"), 1); r.record(File("C:/a/two.pdf"), 1)
        r.remove(File("C:/a/one.pdf").absoluteFile.path)
        assertEquals(listOf("two.pdf"), r.list().map { File(it.path).name })
    }

    @Test fun thumbnailNameChangesWhenTheFileChanges() {
        val r = store()
        val f = File.createTempFile("thumb", ".pdf").also { it.writeText("a"); it.setLastModified(1_000_000) }
        val a = r.thumbnailFile(f)
        f.writeText("longer content"); f.setLastModified(2_000_000)
        assertFalse(a == r.thumbnailFile(f))
        f.delete()
    }

    @Test fun tidyRemovesPicturesNoOneUses() {
        val r = store()
        r.record(report, 11)
        val keep = r.thumbnailFile(report).also { it.parentFile.mkdirs(); it.writeText("x") }
        val stray = File(keep.parentFile, "stray.png").also { it.writeText("x") }
        r.tidyThumbnails()
        assertTrue(keep.exists()); assertFalse(stray.exists())
    }

    @Test fun openingRecordsOnlyAfterSuccessAndNeverWithoutAStore() {
        val r = store()
        val s = AppState(r)
        val bad = File.createTempFile("not-a-pdf", ".pdf").also { it.writeText("nope") }
        s.open(bad, wait = true)
        assertEquals(0, r.list().size, "a file that failed to open is not remembered")
        s.open(report, wait = true)
        assertEquals(1, r.list().size); assertEquals(1, s.recentList.size)
        s.doc!!.close(); bad.delete()
        val plain = AppState() // what every check and test uses: no store, so nothing is written anywhere
        plain.open(form, wait = true)
        assertEquals(0, plain.recentList.size)
        plain.doc!!.close()
    }

    @Test fun aMissingRecentFileGetsAPlainMessageAndLeavesTheList() {
        val r = store()
        val gone = File.createTempFile("gone", ".pdf")
        r.record(gone, 1); gone.delete()
        val s = AppState(r)
        s.openRecent(s.recentList.single())
        assertEquals("Leaf cannot find this file", s.message?.title)
        assertEquals(0, s.recentList.size); assertEquals(0, r.list().size)
        assertNull(s.doc)
    }

    @Test fun aThumbnailIsSavedAfterOpening() {
        val r = store()
        val s = AppState(r)
        s.open(report, wait = true)
        val png = r.thumbnailFile(report)
        val end = System.nanoTime() + 8_000_000_000L
        while (!png.isFile && System.nanoTime() < end) Thread.sleep(100)
        assertTrue(png.isFile && png.length() > 500, "page-1 picture was written")
        assertNotNull(s.thumbnailFor(s.recentList.single()))
        s.doc!!.close()
    }
}
