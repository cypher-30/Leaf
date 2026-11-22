package leaf.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.ui.components.*
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.ThemeChoice
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One card on Home. [live] cards do something today; the rest are shown dimmed with a plain "Not in Leaf yet." */
class HomeTask(val title: String, val description: String, val icon: ImageVector, val live: Boolean)

val HOME_TASKS = listOf(
    HomeTask("Read", "Open a PDF and move through it.", LeafIcons.MenuBook, true),
    HomeTask("Edit text", "Change the words in a line of text.", LeafIcons.Title, true),
    HomeTask("Add notes", "Highlight, comment, draw and stamp.", LeafIcons.Highlighter, true),
    HomeTask("Add picture", "Put a picture on a page, then move, resize, turn or crop it.", LeafIcons.Image, true),
    HomeTask("Fill and sign", "Type into forms, tick boxes and add your signature.", LeafIcons.Edit, true),
    HomeTask("Organise pages", "Reorder, turn, copy, delete and add pages.", LeafIcons.GridView, true),
    HomeTask("Merge", "Join several PDFs into one file.", LeafIcons.CallMerge, true),
    HomeTask("Split", "Break one PDF into smaller files.", LeafIcons.CallSplit, true),
    HomeTask("Convert", "Turn a PDF into images or text, and back.", LeafIcons.SwapHoriz, true),
    HomeTask("Compress", "Make the file smaller for email.", LeafIcons.Compress, true),
    HomeTask("Redact", "Black out private details for good.", LeafIcons.Redact, true),
    HomeTask("Protect", "Add or remove a password, or limit what people can do.", LeafIcons.Lock, true),
    HomeTask("Batch", "Do the same thing to many PDFs at once.", LeafIcons.GridView, true),
    HomeTask("Scan to text", "Make text in scanned pages searchable.", LeafIcons.Subject, true),
)

/** "10 min ago", "Yesterday", "3 days ago", then a date. Plain words, local time. */
fun agoText(openedAt: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (now - openedAt) / 60_000
    if (minutes < 1) return "Just now"
    if (minutes < 60) return "$minutes min ago"
    val day = Instant.ofEpochMilli(openedAt).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(day, today)
    return when {
        days <= 0L -> "${minutes / 60} h ago"
        days == 1L -> "Yesterday"
        days < 7L -> "$days days ago"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == LocalDate.now(zone).year) "d MMM" else "d MMM yyyy", Locale.getDefault()))
    }
}

/** Lays [items] out in rows of [cols] equal-width cells of equal height; the last row is padded so cells keep their width. */
@Composable
private fun <T> Grid(items: List<T>, cols: Int, gap: Dp, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        items.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { Box(Modifier.weight(1f).fillMaxHeight()) { cell(it) } }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun Home(state: AppState, onOpen: () -> Unit) {
    val c = Leaf.colors
    // High filtering: the 256 px logo is drawn at 24 dp, and plain filtering makes that much shrinking look jagged
    val logo = remember { BitmapPainter(useResource("leaf-icon.png", ::loadImageBitmap), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
    androidx.compose.runtime.LaunchedEffect(Unit) { state.noteHomeShown() }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).border(1.dp, c.border).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
        ) {
            Image(logo, null, Modifier.size(24.dp))
            Txt("leaf", Leaf.type.heading)
            Spacer(Modifier.weight(1f))
            PaletteButton(state, Modifier.widthIn(max = 280.dp), compact = windowWidthDp() < NARROW_DP)
            LeafIconButton(LeafIcons.Settings, "Settings (Ctrl+,)", { state.settingsOpen = true })
            ThemeSwitch(state)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val gap = LeafSpace.s4.dp
            val side = LeafSpace.s8.dp
            val width = (maxWidth - side * 2).coerceAtMost(1120.dp)
            val taskCols = ((width + gap) / (250.dp + gap)).toInt().coerceIn(1, 4)
            val recentCols = ((width + gap) / (150.dp + gap)).toInt().coerceIn(2, 6)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(width).padding(top = LeafSpace.s9.dp, bottom = LeafSpace.s9.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s8.dp)) {
                    state.message?.let { LeafBanner(it.title, it.body, if (it.danger) BannerKind.Danger else BannerKind.Info, Modifier.fillMaxWidth()) }
                    RecoveryCard(state)
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                        Txt("What do you want to do?", Leaf.type.display)
                        Txt("Pick a task. You can also drop a PDF anywhere on this window.", Leaf.type.body, c.textMuted)
                    }
                    Grid(HOME_TASKS + null, taskCols, gap) { task ->
                        if (task == null) DropCard(onOpen, Modifier.fillMaxSize())
                        else LeafTaskCard(task.title, task.description, task.icon, when (task.title) { "Merge" -> ({ state.openMerge() }); "Split" -> ({ state.openSplit() }); "Organise pages" -> ({ if (!state.openOrganise()) onOpen() }); "Compress" -> ({ state.openCompress() }); "Scan to text" -> ({ state.openOcr() }); "Convert" -> ({ state.openConvert() }); "Protect" -> ({ state.openProtect() }); "Batch" -> ({ state.openBatch() }); "Add notes" -> ({ if (!state.openNotes()) onOpen() }); "Edit text" -> ({ if (!state.openEditText()) onOpen() }); "Redact" -> ({ if (!state.openRedact()) onOpen() }); "Add picture" -> ({ if (!state.openAddPicture()) onOpen() }); "Fill and sign" -> ({ if (!state.openForm()) onOpen() }); else -> onOpen }, Modifier.fillMaxSize(), enabled = task.live, note = "Not in Leaf yet.")
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp), verticalAlignment = Alignment.Bottom) {
                            Txt("Recent files", Leaf.type.heading)
                            Txt("Kept on this PC only", Leaf.type.label, c.textMuted)
                        }
                        if (state.recentList.isEmpty()) {
                            Txt("Files you open will show up here, so you can get back to them quickly.", Leaf.type.body, c.textMuted)
                        } else {
                            Grid(state.recentList.take(recentCols * 2), recentCols, gap) { RecentCard(it, state, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
    }
}

/** The dashed "drop a PDF here" cell; it is also a button that opens the file picker. */
@Composable
private fun DropCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Row(
        modifier.focusRing(focused, c.accent, LeafRadius.lg).clip(shape).background(if (hovered) c.hover else androidx.compose.ui.graphics.Color.Transparent)
            .drawBehind {
                drawRoundRect(
                    c.borderInput, cornerRadius = CornerRadius(LeafRadius.lg.dp.toPx()),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))),
                )
            }
            .hoverable(src).focusable(true, src).clickable(src, null, role = Role.Button, onClick = onOpen)
            .padding(LeafSpace.s5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        Icon(LeafIcons.UploadFile, null, Modifier.size(28.dp), tint = c.textMuted)
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt("Drop a PDF here", Leaf.type.heading)
            Txt("or choose a file (Ctrl+O)", Leaf.type.label, c.textMuted)
        }
    }
}

@Composable
private fun RecentCard(entry: RecentFiles.Entry, state: AppState, modifier: Modifier = Modifier) {
    val c = Leaf.colors
    val file = remember(entry.path) { File(entry.path) }
    val thumb by produceState<ImageBitmap?>(null, entry.path, entry.openedAt) {
        value = withContext(Dispatchers.IO) { state.thumbnailFor(entry)?.let { f -> runCatching { f.inputStream().use(::loadImageBitmap) }.getOrNull() } }
    }
    val exists by produceState(true, entry.path) { value = withContext(Dispatchers.IO) { file.isFile } }
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(LeafRadius.md.dp)
    val folder = file.parentFile?.name?.takeIf { it.isNotBlank() }
    val meta = if (!exists) "Moved or deleted" else listOfNotNull(folder, agoText(entry.openedAt)).joinToString(" · ")
    Column(
        modifier.focusRing(focused, c.accent, LeafRadius.md).clip(shape).background(if (hovered) c.hover else c.surface)
            .border(1.dp, if (hovered) c.borderInput else c.border, shape)
            .hoverable(src).focusable(true, src).clickable(src, null, role = Role.Button) { state.openRecent(entry) }
            .semantics { contentDescription = "Open ${file.name}" }
            .padding(LeafSpace.s3.dp),
        verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(LeafRadius.sm.dp)).background(c.canvas), contentAlignment = Alignment.Center) {
            val img = thumb
            if (img != null && exists) {
                Image(img, null, Modifier.padding(LeafSpace.s3.dp).fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Box(Modifier.size(92.dp, 120.dp).background(c.page), contentAlignment = Alignment.Center) {
                    Icon(LeafIcons.PictureAsPdf, null, Modifier.size(28.dp), tint = c.pageTextMuted)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s1.dp)) {
            Txt(file.name, Leaf.type.label, if (exists) c.text else c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Txt(meta, Leaf.type.caption, c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
