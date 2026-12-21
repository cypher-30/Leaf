package leaf.phone

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.pdf.PagePoint
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import java.io.File

/** Signatures kept on this phone, in Leaf's own folder (never shared): one PNG each, newest first. */
class PhoneSignatures(context: Context) {
    private val dir = File(context.filesDir, "signatures").apply { mkdirs() }
    fun list(): List<File> = dir.listFiles { f -> f.name.endsWith(".png") }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun keep(png: ByteArray): File = File(dir, "${System.currentTimeMillis()}.png").also { it.writeBytes(png) }
    fun delete(f: File) { f.delete() }
}

/** The person's own stamps on this phone, one small text file each (first line the colour, then the words), the same format as Windows. */
class PhoneStamps(context: Context) {
    private val dir = File(context.filesDir, "stamps")
    class Own(val id: String, val stamp: BuiltInStamp)
    fun list(): List<Own> = dir.listFiles { f -> f.extension == "txt" }?.sortedBy { it.lastModified() }?.mapNotNull { f ->
        runCatching { val l = f.readLines(Charsets.UTF_8); val words = l.drop(1).joinToString(" ").trim(); if (words.isEmpty()) null else Own(f.nameWithoutExtension, BuiltInStamp(words, l[0].trim().toInt(16))) }.getOrNull()
    } ?: emptyList()
    fun add(words: String, rgb: Int): Own {
        dir.mkdirs()
        val id = java.util.UUID.randomUUID().toString().take(12)
        File(dir, "$id.txt").writeText("%06X\n%s".format(rgb and 0xFFFFFF, words), Charsets.UTF_8)
        return Own(id, BuiltInStamp(words, rgb))
    }
    fun delete(id: String) { File(dir, "$id.txt").delete() }
}

private fun ByteArray.toImage(): ImageBitmap? = BitmapFactory.decodeByteArray(this, 0, size)?.asImageBitmap()

/** The chooser for the Stamp, Sign or Picture tool, while [ToolState.choosing]. Closing it without a choice puts the tool down. */
@Composable
fun Choosers(app: PhoneApp, tools: ToolState) {
    if (!tools.choosing) return
    val close = { tools.choosing = false; if (tools.ready == null) tools.tool = null }
    when (tools.tool) {
        PhoneTool.Stamp -> StampChooser(tools, close)
        PhoneTool.Sign -> SignChooser(app, tools, close)
        PhoneTool.Picture -> PictureChooser(app, tools, close)
        else -> tools.choosing = false
    }
}

@Composable
private fun StampChooser(tools: ToolState, close: () -> Unit) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    val store = remember { PhoneStamps(ctx) }
    val own = remember { mutableStateListOf<PhoneStamps.Own>().also { it.addAll(store.list()) } }
    var withDate by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf("") }
    var ink by remember { mutableStateOf(PhoneImages.stamps[0].rgb) }
    fun use(png: ByteArray) { tools.ready = Ready(png, "Stamp", PhoneImages.aspect(png) ?: 3f, STAMP_WIDTH); tools.choosing = false }
    if (making) {
        val clean = words.trim().replace(Regex("\\s+"), " ")
        val preview = remember(clean, ink, withDate) { if (clean.isEmpty()) null else PhoneImages.stamp(BuiltInStamp(clean, ink), withDate) }
        LeafDialog("Make your own stamp", { making = false }, content = {
            Field(words, { words = it.take(40) }, "Words on the stamp, for example Checked by HR", label = "Words on the stamp")
            Txt("Ink", Leaf.type.label)
            ColourRow(PhoneImages.stamps.map { it.rgb }.distinct(), ink) { ink = it }
            Segmented(listOf(false to "Words only", true to "With today's date"), withDate, { withDate = it })
            val shape = RoundedCornerShape(LeafRadius.md.dp)
            Box(Modifier.fillMaxWidth().height((LeafSpace.s10 + LeafSpace.s6).dp).background(c.page, shape).border(1.dp, c.border, shape).padding(LeafSpace.s2.dp), contentAlignment = Alignment.Center) {
                val img = remember(preview) { preview?.toImage() }
                if (img != null) Image(img, "How the stamp will look", contentScale = ContentScale.Fit) else Txt("Type the words to see the stamp.", Leaf.type.caption, c.textMuted)
            }
            Hint("Kept on this phone for next time. Each stamp is the words, in capitals, in a double frame.")
        }) {
            LeafButton("Cancel", { making = false })
            LeafButton("Save and use", {
                own += store.add(clean, ink); words = ""; making = false
                use(PhoneImages.stamp(BuiltInStamp(clean, ink), withDate))
            }, primary = true, enabled = clean.isNotEmpty())
        }
        return
    }
    val pictures = remember(withDate) { PhoneImages.stamps.map { it to PhoneImages.stamp(it, withDate) } }
    val ownPictures = remember(withDate, own.size) { own.map { it to PhoneImages.stamp(it.stamp, withDate) } }
    LeafDialog("Choose a stamp", close, content = {
        Segmented(listOf(false to "Words only", true to "With today's date"), withDate, { withDate = it })
        LeafButton("Make your own…", { making = true }, Modifier.fillMaxWidth(), icon = LeafIcons.Add)
        Column(Modifier.heightIn(max = (LeafSpace.s10 * 9).dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            if (ownPictures.isNotEmpty()) {
                SectionTitle("Your stamps")
                for (row in ownPictures.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    for ((o, png) in row) Box(Modifier.weight(1f)) {
                        StampTile(png, PhoneImages.stampWords(o.stamp) + if (withDate) " with today's date" else "") { use(png) }
                        Box(Modifier.align(Alignment.TopEnd)) { IconBtn(LeafIcons.Close, "Delete your stamp ${o.stamp.words}", { store.delete(o.id); own.remove(o) }) }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
                SectionTitle("Leaf's stamps")
            }
            for (row in pictures.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                for ((s, png) in row) Box(Modifier.weight(1f)) { StampTile(png, PhoneImages.stampWords(s) + if (withDate && s.words != null) " with today's date" else "") { use(png) } }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }) { LeafButton("Cancel", close) }
}

@Composable
private fun StampTile(png: ByteArray, words: String, onUse: () -> Unit) {
    val c = Leaf.colors
    val img = remember(png) { png.toImage() }
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    Box(
        Modifier.fillMaxWidth().height((LeafSpace.s10 + LeafSpace.s6).dp).background(c.page, shape).border(1.dp, c.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Use this stamp", onClick = onUse)
            .semantics { contentDescription = words }
            .padding(LeafSpace.s2.dp),
        contentAlignment = Alignment.Center,
    ) { img?.let { Image(it, null, contentScale = ContentScale.Fit) } }
}

private enum class SignWay(val label: String) { Saved("Saved"), Draw("Draw"), Type("Type"), Photo("Photo") }

@Composable
private fun SignChooser(app: PhoneApp, tools: ToolState, close: () -> Unit) {
    val c = Leaf.colors
    val ctx = LocalContext.current
    val store = remember { PhoneSignatures(ctx) }
    val saved = remember { mutableStateListOf<File>().also { it.addAll(store.list()) } }
    var way by remember { mutableStateOf(if (saved.isEmpty()) SignWay.Draw else SignWay.Saved) }
    val strokes = remember { mutableStateListOf<List<PagePoint>>() }
    var typed by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(PhoneImages.TypedStyle.Flowing) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val penPx = with(density) { 3.dp.toPx() }

    fun use(png: ByteArray, keep: Boolean) {
        if (keep) runCatching { store.keep(png) }
        tools.ready = Ready(png, "Signature", PhoneImages.aspect(png) ?: 3f, SIGN_WIDTH)
        tools.choosing = false
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val png = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { PhoneImages.fromPicture(it, removeWhite = true) } }.getOrNull() }
            if (png == null) problem = "Leaf could not read that picture, or it has no dark ink on it. Try a clearer photo of your signature on white paper."
            else use(png, keep = true)
        }
    }

    LeafDialog("Your signature", close, content = {
        Segmented(SignWay.entries.filter { it != SignWay.Saved || saved.isNotEmpty() }.map { it to it.label }, way, { way = it; problem = null })
        when (way) {
            SignWay.Saved -> Column(Modifier.heightIn(max = (LeafSpace.s10 * 8).dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                for (f in saved.toList()) {
                    val png = remember(f) { runCatching { f.readBytes() }.getOrNull() }
                    val img = remember(png) { png?.toImage() } ?: continue
                    val shape = RoundedCornerShape(LeafRadius.md.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.weight(1f).height((LeafSpace.s10 + LeafSpace.s4).dp).background(c.page, shape).border(1.dp, c.border, shape)
                                .clickable(role = Role.Button, onClickLabel = "Use this signature") { use(png!!, keep = false) }
                                .semantics { contentDescription = "A saved signature" }.padding(LeafSpace.s2.dp),
                            contentAlignment = Alignment.Center,
                        ) { Image(img, null, contentScale = ContentScale.Fit) }
                        IconBtn(LeafIcons.Delete, "Remove this saved signature from the phone", { store.delete(f); saved.remove(f); if (saved.isEmpty()) way = SignWay.Draw })
                    }
                }
            }
            SignWay.Draw -> {
                Txt("Sign with your finger in the box.", Leaf.type.caption, c.textMuted)
                val shape = RoundedCornerShape(LeafRadius.md.dp)
                var current by remember { mutableStateOf<List<PagePoint>>(emptyList()) }
                Canvas(
                    Modifier.fillMaxWidth().aspectRatio(2.4f).background(c.page, shape).border(1.dp, c.borderInput, shape)
                        .semantics { contentDescription = "Signature box. Draw your signature here with one finger." }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown()
                                    current = listOf(PagePoint(down.position.x, down.position.y))
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) break
                                        current = current + PagePoint(ch.position.x, ch.position.y); ch.consume()
                                    }
                                    strokes.add(current); current = emptyList(); problem = null
                                }
                            }
                        },
                ) {
                    val ink = Color(0xFF000000.toInt() or tools.pen)
                    fun draw(s: List<PagePoint>) {
                        if (s.isEmpty()) return
                        val path = Path().apply { moveTo(s[0].x, s[0].y); s.drop(1).forEach { lineTo(it.x, it.y) } }
                        drawPath(path, ink, style = Stroke(penPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    strokes.forEach(::draw); draw(current)
                    drawLine(c.border, Offset(size.width * 0.08f, size.height * 0.75f), Offset(size.width * 0.92f, size.height * 0.75f), 1.dp.toPx())
                }
            }
            SignWay.Type -> {
                Field(typed, { typed = it; problem = null }, "Type your name")
                Segmented(PhoneImages.TypedStyle.entries.map { it to it.label }, style, { style = it })
                val preview = remember(typed, style) { PhoneImages.fromText(typed, style, tools.pen)?.toImage() }
                val shape = RoundedCornerShape(LeafRadius.md.dp)
                Box(Modifier.fillMaxWidth().height((LeafSpace.s10 + LeafSpace.s6).dp).background(c.page, shape).border(1.dp, c.border, shape).padding(LeafSpace.s2.dp), contentAlignment = Alignment.Center) {
                    if (preview != null) Image(preview, "Your typed signature", contentScale = ContentScale.Fit) else Txt("Your signature shows here", Leaf.type.caption, c.textMuted)
                }
            }
            SignWay.Photo -> {
                Txt("Choose a photo of your signature on white paper. Leaf keeps the ink and makes the paper see-through.", Leaf.type.body)
                LeafButton("Choose a photo", { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, icon = LeafIcons.Image)
            }
        }
        if (way != SignWay.Saved) Txt("Leaf keeps your signature on this phone only, so you can use it again.", Leaf.type.caption, c.textMuted)
        problem?.let { Txt(it, Leaf.type.caption, c.danger) }
    }) {
        LeafButton("Cancel", close)
        if (way == SignWay.Draw) LeafButton("Clear", { strokes.clear() }, enabled = strokes.isNotEmpty())
        if (way == SignWay.Draw || way == SignWay.Type) LeafButton("Use", {
            val png = if (way == SignWay.Draw) PhoneImages.fromStrokes(strokes.toList(), tools.pen, penPx) else PhoneImages.fromText(typed, style, tools.pen)
            if (png == null) problem = if (way == SignWay.Draw) "Draw your signature in the box first." else "Type your name first." else use(png, keep = true)
        }, primary = true, enabled = if (way == SignWay.Draw) strokes.isNotEmpty() else typed.isNotBlank())
    }
}

@Composable
private fun PictureChooser(app: PhoneApp, tools: ToolState, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) { close(); return@rememberLauncherForActivityResult }
        scope.launch {
            val png = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { PhoneImages.fromPicture(it, removeWhite = false) } }.getOrNull() }
            if (png == null) { app.toast = "Leaf could not read that picture. Try a JPEG or PNG photo."; close() }
            else { tools.ready = Ready(png, "Picture", PhoneImages.aspect(png) ?: 1f, PICTURE_WIDTH); tools.choosing = false }
        }
    }
    LaunchedEffect(Unit) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

private const val STAMP_WIDTH = 0.3f
private const val SIGN_WIDTH = 0.3f
private const val PICTURE_WIDTH = 0.5f
