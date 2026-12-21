package leaf.phone

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.PageImage
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import java.io.File

/**
 * The pictures on the page on screen: each one shown small with its size, and Save it (Android's Save-as), Swap it for another picture
 * (fitted inside the same box) or Take it off. Swap and take off are one step each that Undo takes back; same engine as Windows.
 */
@Composable
fun PicturesPage(app: PhoneApp, file: OpenFile, onClose: () -> Unit) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    val page = file.reader.currentPage
    var list by remember { mutableStateOf<List<PageImage>?>(null) }
    var target by remember { mutableStateOf<PageImage?>(null) }
    var removing by remember { mutableStateOf<PageImage?>(null) }
    var saving by remember { mutableStateOf<Pair<File, String>?>(null) }
    var reading by remember { mutableStateOf<String?>(null) } // null: not asked; "": reading now; otherwise the words found
    LaunchedEffect(file.revision, page) { list = withContext(Dispatchers.IO) { runCatching { file.doc.pageImages(page) }.getOrDefault(emptyList()) } }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { uri ->
        val (f, _) = saving ?: return@rememberLauncherForActivityResult
        saving = null
        if (uri == null) { f.delete(); return@rememberLauncherForActivityResult }
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { app.files.copyOut(f, uri) }.isSuccess.also { f.delete() } }
            app.toast = if (ok) "Picture saved." else "Android did not let Leaf write the picture there. Choose another place."
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val t = target; target = null
        if (uri == null || t == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
            if (bytes == null) { app.toast = "Leaf could not read that picture."; return@launch }
            app.edit("Swapping the picture", { it.replaceImage(t.page, t.id, bytes) }, after = { app.toast = "Picture swapped. Undo puts the old one back." })
        }
    }
    ToolPage("Pictures on page ${page + 1}", onBack = onClose) {
        val l = list
        when {
            l == null -> Txt("Looking for pictures…", Leaf.type.body, c.textMuted)
            l.isEmpty() -> {
                Txt("This page has no pictures.", Leaf.type.heading)
                Hint("Go to another page and open this again. Pages made by a scanner are usually one picture each.")
            }
            else -> {
                Hint("Pictures on the page on screen. Swapping fits the new picture inside the same box; it is not stretched.")
                for ((i, im) in l.withIndex()) PictureRow(app, file, im, i + 1,
                    onSave = {
                        app.scope.launch {
                            val ex = withContext(Dispatchers.IO) { runCatching { file.doc.extractImage(im.page, im.id) }.getOrNull() }
                            if (ex == null) { app.toast = "Leaf could not take that picture out."; return@launch }
                            val f = File(app.files.runFolder(), "picture.${ex.extension}").apply { writeBytes(ex.bytes) }
                            saving = f to ex.extension
                            saveAs.launch(PhoneFiles.suggested(file.name, "picture ${i + 1} page ${page + 1}", ex.extension))
                        }
                    },
                    onSwap = { target = im; pick.launch("image/*") },
                    onRead = {
                        reading = ""
                        app.scope.launch {
                            val words = withContext(Dispatchers.IO) {
                                runCatching { leaf.pdf.jvm.PdfBoxTools.readPictureText(file.doc.extractImage(im.page, im.id).bytes, listOf("eng")) }.getOrElse { "\u0000" + (it.message ?: "Leaf could not read this picture.") }
                            }
                            reading = words
                        }
                    },
                    onRemove = { removing = im })
            }
        }
    }
    reading?.let { words ->
        val ctxClip = LocalContext.current
        val failed = words.startsWith("\u0000")
        LeafDialog(if (words.isEmpty()) "Reading the picture…" else "Words in the picture", { if (words.isNotEmpty()) reading = null }, content = {
            when {
                words.isEmpty() -> Txt("Leaf is reading it on this phone. This can take a few seconds.", Leaf.type.body)
                failed -> Txt(words.drop(1), Leaf.type.body)
                words.isBlank() -> Txt("Leaf found no words in this picture.", Leaf.type.body)
                else -> Txt(words.trim().take(4000), Leaf.type.body, modifier = Modifier.heightIn(max = (LeafSpace.s10 * 8).dp).verticalScroll(rememberScrollState()))
            }
        }) {
            if (words.isNotBlank() && !failed) LeafButton("Copy", {
                val cm = ctxClip.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Words in the picture", words.trim())); app.toast = "Copied."
            })
            if (words.isNotEmpty()) LeafButton("Close", { reading = null }, primary = true)
        }
    }
    removing?.let { im ->
        LeafDialog("Take this picture off?", { removing = null }, content = { Txt("It goes from page ${im.page + 1} only; other pages that show the same picture keep it. Undo puts it back.", Leaf.type.body) }) {
            LeafButton("Cancel", { removing = null })
            LeafButton("Take it off", { removing = null; app.edit("Taking the picture off", { it.deleteImage(im.page, im.id) }, after = { app.toast = "Picture taken off. Undo puts it back." }) }, primary = true, danger = true)
        }
    }
}

@Composable
private fun PictureRow(app: PhoneApp, file: OpenFile, im: PageImage, n: Int, onSave: () -> Unit, onSwap: () -> Unit, onRemove: () -> Unit, onRead: () -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val thumb by produceState<ImageBitmap?>(null, im.id, file.revision) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val ex = file.doc.extractImage(im.page, im.id)
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(ex.bytes, 0, ex.bytes.size, o)
                var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= THUMB_SIDE_PX) s *= 2
                BitmapFactory.decodeByteArray(ex.bytes, 0, ex.bytes.size, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Column(Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.border, shape).padding(LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Box(Modifier.size((LeafSpace.s10 * 2).dp).background(c.page, shape), contentAlignment = Alignment.Center) {
                thumb?.let { Image(it, "Picture $n", Modifier.size((LeafSpace.s10 * 2).dp), contentScale = ContentScale.Fit) }
            }
            Column(Modifier.weight(1f)) {
                Txt("Picture $n", Leaf.type.label)
                Txt("${im.pixelsWide} × ${im.pixelsHigh} pixels, ${im.format.uppercase()}", Leaf.type.caption, c.textMuted)
                im.cannotEdit?.let { Txt(it, Leaf.type.caption, c.textMuted) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton("Save it…", onSave, Modifier.weight(1f))
            LeafButton("Read its words", onRead, Modifier.weight(1f))
        }
        if (im.cannotEdit == null) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            LeafButton("Swap it…", onSwap, Modifier.weight(1f), enabled = app.busy == null)
            LeafButton("Take off", onRemove, Modifier.weight(1f), enabled = app.busy == null, danger = true)
        }
    }
}

private const val THUMB_SIDE_PX = 256
