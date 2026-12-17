package leaf.phonetest

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner
import leaf.pdf.jvm.LeafEngine

/** Starts Leaf's engine (PDFBox's font tables, PDFium's context) before any test runs, as the app does at start. */
class LeafTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        LeafEngine.init(targetContext)
    }

    override fun onStart() {
        // a notification for the whole run, so the phone does not freeze the test app as "in the background"
        runCatching { context.startForegroundService(android.content.Intent(context, KeepAliveService::class.java)) }
        super.onStart()
    }

    override fun finish(resultCode: Int, results: Bundle?) {
        runCatching { context.stopService(android.content.Intent(context, KeepAliveService::class.java)) }
        super.finish(resultCode, results)
    }
}
