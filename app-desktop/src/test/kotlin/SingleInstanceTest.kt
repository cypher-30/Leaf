import leaf.app.SingleInstance
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** F083: one Leaf at a time; a second launch hands its files over through the data folder (no network). */
class SingleInstanceTest {
    private val dir = Files.createTempDirectory("leaf-single").toFile()

    @AfterTest fun done() { SingleInstance.release(); dir.deleteRecursively() }

    @Test fun theFirstLeafHoldsTheLockSoASecondCannotTakeIt() {
        assertTrue(SingleInstance.claim(dir))
        RandomAccessFile(File(dir, "instance.lock"), "rw").use { other ->
            // In another process tryLock returns null; in the same process the JVM reports the overlap. Either way: not free.
            val second = try { other.channel.tryLock() } catch (_: OverlappingFileLockException) { null }
            assertEquals(null, second, "a second Leaf must not get the lock")
        }
        SingleInstance.release()
        RandomAccessFile(File(dir, "instance.lock"), "rw").use { other -> assertNotNull(other.channel.tryLock(), "free again once Leaf ends") }
    }

    @Test fun handedOverFilesReachTheRunningLeafOnceInOrder() {
        assertTrue(SingleInstance.claim(dir))
        val got = LinkedBlockingQueue<List<File>>()
        SingleInstance.watch(dir) { got.add(it) }
        val a = File(dir, "a b.pdf"); val b = File(dir, "Ünïcode ✓.pdf")
        SingleInstance.handOver(dir, listOf(a))
        Thread.sleep(5)
        SingleInstance.handOver(dir, listOf(b, a))
        assertEquals(listOf(a.absoluteFile), got.poll(3, TimeUnit.SECONDS))
        assertEquals(listOf(b.absoluteFile, a.absoluteFile), got.poll(3, TimeUnit.SECONDS))
        Thread.sleep(800)
        assertEquals(null, got.poll(), "each request is read once")
        assertTrue(File(dir, "open-requests").listFiles()!!.isEmpty(), "nothing left behind")
    }

    @Test fun oldRequestsFromAnEarlierRunAreNotOpenedLater() {
        SingleInstance.handOver(dir, listOf(File(dir, "stale.pdf")))
        assertTrue(SingleInstance.claim(dir))
        assertEquals(emptyList(), SingleInstance.take(dir))
    }

    @Test fun anEmptyHandOverOnlyAsksForTheWindow() {
        SingleInstance.handOver(dir, emptyList())
        assertEquals(listOf(emptyList<File>()), SingleInstance.take(dir))
    }
}
