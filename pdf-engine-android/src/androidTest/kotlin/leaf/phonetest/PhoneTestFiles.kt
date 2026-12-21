package leaf.phonetest

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * The shared test PDFs on the phone: the Windows tests name "../testdata/<name>", which the build rewrites to this. Each file is
 * copied once from the test app's assets into the app's cache.
 */
fun phoneTestFile(name: String): File {
    val i = InstrumentationRegistry.getInstrumentation()
    val f = File(i.targetContext.cacheDir, "testdata/$name")
    if (!f.isFile) {
        f.parentFile!!.mkdirs()
        try { i.context.assets.open(name).use { input -> f.outputStream().use { input.copyTo(it) } } }
        catch (e: java.io.FileNotFoundException) { return f } // a name the test expects to be missing
    }
    return f
}

/** Where a test keeps a sample of what it made (the Windows tests use the build folder). */
fun phoneScratch(): File = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "test-output").apply { mkdirs() }
