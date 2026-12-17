package dev.leaf.spike

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File
import kotlin.concurrent.thread

/** One check of the phone spike: what was tried, whether it worked, and what was measured. */
class Check(val name: String, val ok: Boolean, val detail: String)

/** Leaf's own colours (from the design tokens), so the system-bar check looks at the real background. */
private val lightBg = androidx.compose.ui.graphics.Color(0xFFF7F4EC)
private val darkBg = androidx.compose.ui.graphics.Color(0xFF171814)
private val lightText = androidx.compose.ui.graphics.Color(0xFF22211D)
private val darkText = androidx.compose.ui.graphics.Color(0xFFECE9DF)
private val accent = androidx.compose.ui.graphics.Color(0xFF2F7A4A)
private val danger = androidx.compose.ui.graphics.Color(0xFFB4372B)

enum class ThemeChoice { System, Light, Dark }

class MainActivity : ComponentActivity() {
    private val checks = mutableStateListOf<Check>()
    private val pictures = mutableStateListOf<Pair<String, Bitmap>>()
    private val theme = mutableStateOf(ThemeChoice.System)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // adb can pick the look for the light and dark screenshots: am start ... --es theme light|dark
        intent?.getStringExtra("theme")?.let { t -> ThemeChoice.entries.firstOrNull { it.name.equals(t, true) }?.let { theme.value = it } }
        setContent {
            val dark = when (theme.value) { ThemeChoice.System -> isSystemInDarkTheme(); ThemeChoice.Light -> false; ThemeChoice.Dark -> true }
            // Global rule: bars follow the APP's light/dark choice (not only the phone's), re-applied when it changes
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
                onDispose { }
            }
            Screen(dark)
        }
        if (savedInstanceState == null) thread(name = "leaf-spike") { runChecks() }
    }

    @Composable
    private fun Screen(dark: Boolean) {
        val bg = if (dark) darkBg else lightBg; val fg = if (dark) darkText else lightText
        val body = TextStyle(color = fg, fontSize = 15.sp); val small = TextStyle(color = fg.copy(alpha = 0.75f), fontSize = 13.sp)
        Column(
            Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText("Leaf phone spike", style = TextStyle(color = fg, fontSize = 22.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in ThemeChoice.entries) BasicText(
                    c.name, style = TextStyle(color = if (theme.value == c) accent else fg, fontSize = 14.sp),
                    modifier = Modifier.border(1.dp, if (theme.value == c) accent else fg.copy(alpha = 0.4f), RoundedCornerShape(8.dp)).clickable { theme.value = c }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (checks.isEmpty()) BasicText("Running checks...", style = small)
            for (c in checks) Column {
                BasicText((if (c.ok) "PASS  " else "FAIL  ") + c.name, style = body.copy(color = if (c.ok) accent else danger))
                BasicText(c.detail, style = small)
            }
            for ((label, bmp) in pictures) {
                BasicText(label, style = small)
                Image(bmp.asImageBitmap(), label, Modifier.fillMaxWidth().border(1.dp, fg.copy(alpha = 0.3f)))
            }
        }
    }

    private fun add(c: Check) { Log.i(TAG, (if (c.ok) "PASS " else "FAIL ") + c.name + " | " + c.detail); runOnUiThread { checks += c } }
    private fun picture(label: String, b: Bitmap) { runOnUiThread { pictures += label to b } }

    private inline fun check(name: String, body: () -> String) {
        val t0 = SystemClock.elapsedRealtime()
        try { val d = body(); add(Check(name, true, "$d (${SystemClock.elapsedRealtime() - t0} ms)")) }
        catch (e: Throwable) { Log.e(TAG, name, e); add(Check(name, false, "${e.javaClass.simpleName}: ${e.message}")) }
    }

    private fun asset(name: String): File = File(cacheDir, name).also { f -> if (!f.exists()) assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }

    private fun runChecks() {
        val report = asset("leaf-test-1-report.pdf"); val form = asset("leaf-test-2-form.pdf"); val scan = asset("leaf-test-3-scan.pdf")
        val rt = Runtime.getRuntime()

        check("pdf-core runs unchanged on the phone") {
            val r = leaf.pdf.parsePageRange("1-3, 5", 11)
            require(r is leaf.pdf.RangeResult.Pages && r.pages == listOf(0, 1, 2, 4)) { "wrong pages" }
            "parsePageRange(\"1-3, 5\") = pages 1, 2, 3, 5"
        }

        val core = PdfiumCore(this)
        check("PDFium opens and draws page 1 of the report") {
            ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                core.newDocument(fd).use { doc ->
                    require(doc.getPageCount() == 11) { "pages ${doc.getPageCount()}" }
                    val t = SystemClock.elapsedRealtime()
                    val bmp = doc.openPage(0)!!.use { p ->
                        val w = 1080; val h = (w * p.getPageHeightPoint().toFloat() / p.getPageWidthPoint()).toInt()
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.renderPageBitmap(b, 0, 0, w, h, true, false, 0, 0) }
                    }
                    val ms = SystemClock.elapsedRealtime() - t
                    var ink = 0; for (y in 0 until bmp.height step 8) for (x in 0 until bmp.width step 8) if (bmp.getPixel(x, y) != Color.WHITE) ink++
                    require(ink > 50) { "the page came out blank" }
                    picture("Page 1 drawn by PDFium on the phone", bmp)
                    "11 pages; page 1 at 1080 px wide in $ms ms; $ink inked sample points"
                }
            }
        }
        check("PDFium reads text, finds words, links and the contents list") {
            ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                core.newDocument(fd).use { doc ->
                    val text = doc.openPage(0)!!.use { p -> p.openTextPage().use { tp -> tp.textPageGetText(0, tp.textPageCountChars()) } }.orEmpty()
                    require("Honey Bee" in text) { "page 1 text: ${text.take(80)}" }
                    var hits = 0
                    for (i in 0 until doc.getPageCount()) doc.openPage(i)!!.use { p -> p.openTextPage().use { tp ->
                        tp.findStart("colony", emptySet(), 0)?.use { f -> while (f.findNext()) hits++ }
                    } }
                    require(hits > 0) { "no hits for colony" }
                    val links = (0 until doc.getPageCount()).sumOf { i -> doc.openPage(i)!!.use { it.getPageLinks().size } }
                    val toc = doc.getTableOfContents()
                    require(links > 0 && toc.isNotEmpty()) { "links $links, contents ${toc.size}" }
                    "page 1 text has \"Honey Bee\"; \"colony\" found $hits times; $links links; ${toc.size} top contents entries"
                }
            }
        }
        check("PDFium draws a 200 dpi scan page") {
            ParcelFileDescriptor.open(scan, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                core.newDocument(fd).use { doc ->
                    val t = SystemClock.elapsedRealtime()
                    doc.openPage(0)!!.use { p -> val w = 1080; val h = (w * p.getPageHeightPoint().toFloat() / p.getPageWidthPoint()).toInt()
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { p.renderPageBitmap(it, 0, 0, w, h, true, false, 0, 0) }.recycle() }
                    "${doc.getPageCount()} pages; page 1 in ${SystemClock.elapsedRealtime() - t} ms"
                }
            }
        }

        PDFBoxResourceLoader.init(applicationContext)
        val edited = File(cacheDir, "edited.pdf")
        check("PdfBox-Android turns a page and adds a note; PDFium sees both") {
            PDDocument.load(report).use { d ->
                d.getPage(0).rotation = 90
                d.getPage(1).annotations.add(PDAnnotationText().also { it.rectangle = PDRectangle(100f, 600f, 20f, 20f); it.contents = "Note from the phone" })
                d.save(edited)
            }
            val notes = PDDocument.load(edited).use { d -> d.getPage(1).annotations.count { it.contents == "Note from the phone" } }
            ParcelFileDescriptor.open(edited, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> core.newDocument(fd).use { doc ->
                val s = doc.openPage(0)!!.use { it.getPageWidthPoint() to it.getPageHeightPoint() }
                require(notes == 1 && s.first > s.second) { "notes $notes, page 1 ${s.first}x${s.second}" }
                "saved ${edited.length() / 1024} KB; page 1 now ${s.first} x ${s.second} pt (turned); the note reads back"
            } }
        }
        check("PdfBox-Android appends an edit (incremental save)") {
            val appended = File(cacheDir, "appended.pdf")
            PDDocument.load(report).use { d ->
                val p = d.getPage(2); p.rotation = 180
                // PDFBox 2 only writes objects reached through a chain marked for update, from the catalog down
                p.cosObject.isNeedToBeUpdated = true
                d.documentCatalog.cosObject.isNeedToBeUpdated = true
                d.documentCatalog.pages.cosObject.isNeedToBeUpdated = true
                appended.outputStream().use { d.saveIncremental(it) }
            }
            val grew = appended.length() - report.length()
            val prefixSame = report.readBytes().let { o -> val n = appended.readBytes(); o.indices.all { o[it] == n[it] } }
            val turned = PDDocument.load(appended).use { it.getPage(2).rotation }
            val pdfiumSees = ParcelFileDescriptor.open(appended, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> core.newDocument(fd).use { doc -> doc.openPage(2)!!.use { it.getPageRotation() } } }
            require(prefixSame && grew > 0 && turned == 180) { "grew $grew, prefix kept $prefixSame, page 3 turn read back $turned" }
            "old bytes kept, $grew bytes appended; page 3 reads back turned 180 (PDFium rotation code $pdfiumSees). PDFBox 2 needs the catalog, page list and page marked by hand"
        }
        check("PdfBox-Android fills a form field") {
            val filled = File(cacheDir, "filled.pdf")
            val name = PDDocument.load(form).use { d ->
                val f = d.documentCatalog.acroForm.fieldTree.first { it is com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField }
                f.setValue("Wanjiru Kamau"); d.save(filled); f.fullyQualifiedName
            }
            val back = PDDocument.load(filled).use { it.documentCatalog.acroForm.getField(name).valueAsString }
            require(back == "Wanjiru Kamau") { "read back \"$back\"" }
            "field \"$name\" holds \"$back\" after saving"
        }

        check("Tesseract reads the scan page on the phone") {
            val data = File(filesDir, "ocr"); File(data, "tessdata").mkdirs()
            File(data, "tessdata/eng.traineddata").let { f -> if (!f.exists()) assets.open("tessdata/eng.traineddata").use { i -> f.outputStream().use { i.copyTo(it) } } }
            val bmp = ParcelFileDescriptor.open(scan, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> core.newDocument(fd).use { doc -> doc.openPage(0)!!.use { p ->
                val w = (p.getPageWidthPoint() * 200 / 72); val h = (p.getPageHeightPoint() * 200 / 72)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.renderPageBitmap(it, 0, 0, w, h, true, false, 0, 0) }
            } } }
            val t = SystemClock.elapsedRealtime()
            val tess = TessBaseAPI()
            try {
                require(tess.init(data.absolutePath, "eng")) { "Tesseract would not start" }
                tess.setImage(bmp)
                val words = tess.utF8Text.orEmpty()
                val found = listOf("Hosepipes", "Greenway", "beetroot", "Allotment").filter { it in words }
                require(found.isNotEmpty()) { "read: ${words.take(120)}" }
                "found ${found.joinToString()} at 200 dpi in ${SystemClock.elapsedRealtime() - t} ms (${words.length} letters)"
            } finally { tess.recycle(); bmp.recycle() }
        }

        add(Check("Memory", true, "Java heap in use ${(rt.totalMemory() - rt.freeMemory()) shr 20} MB of ${rt.maxMemory() shr 20} MB"))
        Log.i(TAG, "DONE")
    }

    companion object { const val TAG = "LeafSpike" }
}
