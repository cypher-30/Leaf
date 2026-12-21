package leaf.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import leaf.ui.theme.LeafTouch
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import leaf.ui.icons.LeafIcons
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** What a tool is doing: choosing, working (with how far it got), done (with what to do next) or stopped by a problem. */
sealed class ToolStage {
    data object Choosing : ToolStage()
    class Working(val label: String, val done: Int = 0, val total: Int = 0) : ToolStage()
    /** [ready]: a file made in Leaf's cache that the person still chooses a place for ([suggest] is the name offered). */
    class Done(val title: String, val body: String, val open: android.net.Uri? = null, val ready: java.io.File? = null, val suggest: String? = null) : ToolStage()
    class Failed(val title: String, val body: String) : ToolStage()
}

/**
 * One run of a whole-file tool at a time: [run] does the work off the main thread, reports progress, and can be stopped. A stop or a
 * problem leaves nothing half-made in the place the person chose (the work happens in Leaf's cache first).
 */
class ToolJob(private val scope: CoroutineScope) {
    var stage by mutableStateOf<ToolStage>(ToolStage.Choosing)
    private val stopAsked = AtomicBoolean(false)
    private var job: Job? = null
    val working get() = stage is ToolStage.Working

    fun stop() { stopAsked.set(true) }
    fun reset() { if (!working) { (stage as? ToolStage.Done)?.ready?.delete(); stage = ToolStage.Choosing } }

    /** Copies a finished [ToolStage.Done.ready] file to [target] (from "Save as"); then the Done message offers to open it. */
    fun keep(files: PhoneFiles, target: android.net.Uri) {
        val d = stage as? ToolStage.Done ?: return
        val f = d.ready ?: return
        if (working) return
        stage = ToolStage.Working("Saving")
        job = scope.launch {
            stage = try {
                withContext(Dispatchers.IO) { files.copyOut(f, target) }
                f.delete()
                ToolStage.Done(d.title, "Saved. " + d.body, open = target)
            } catch (e: Exception) {
                ToolStage.Failed("Could not save there", "Android did not let Leaf write the file there. Choose another place.")
            }
        }
    }

    /** [work] gets a progress reporter and a "was Stop pressed" check; it returns the Done message. */
    fun run(label: String, work: (progress: (Int, Int) -> Unit, stopped: () -> Boolean) -> ToolStage.Done) {
        if (working) return
        stopAsked.set(false)
        stage = ToolStage.Working(label)
        job = scope.launch {
            stage = try {
                withContext(Dispatchers.IO) {
                    work({ d, t -> scope.launch { if (stage is ToolStage.Working) stage = ToolStage.Working(label, d, t) } }, { stopAsked.get() })
                }
            } catch (e: CancellationException) { // Stop was pressed (or the screen went away)
                ToolStage.Failed("Stopped", "Nothing was written. Change what you need and start again when you are ready.")
            } catch (e: SecurityException) {
                ToolStage.Failed("Android did not let Leaf do that", "Leaf could not read or write one of the files. Choose it again, or choose another place to save.")
            } catch (e: OutOfMemoryError) {
                ToolStage.Failed("This is too big for the phone", "The phone ran out of memory. Try fewer pages or files at once.")
            } catch (e: Exception) {
                ToolStage.Failed("Could not finish", e.message ?: "Something went wrong. Nothing was written.")
            }
        }
    }
}

/** A tool's full screen: title bar with Back, a scrolling body, and the main action at the bottom. */
@Composable
fun ToolPage(title: String, onBack: () -> Unit, footer: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) {
    val c = Leaf.colors
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(LeafTouch.topBar.dp).padding(horizontal = LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(LeafIcons.ArrowBack, "Back", onBack)
            Txt(title, Leaf.type.title, maxLines = 1, modifier = Modifier.weight(1f).padding(horizontal = LeafSpace.s2.dp).semantics { heading() })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s6.dp),
            verticalArrangement = Arrangement.spacedBy(LeafSpace.s5.dp),
            content = body,
        )
        if (footer != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Box(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s4.dp)) { footer() }
        }
    }
}

/** A section heading inside a tool. */
@Composable
fun SectionTitle(text: String) = Txt(text, Leaf.type.label, Leaf.colors.textMuted, Modifier.padding(top = LeafSpace.s3.dp, start = LeafSpace.s2.dp).semantics { heading() })

/** An on/off choice with a line explaining what it does. */
@Composable
fun TickRow(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val c = Leaf.colors
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = LeafTouch.row.dp)
            .clickable(enabled = enabled, role = Role.Checkbox) { onChange(!checked) }
            .semantics { stateDescription = if (checked) "On" else "Off" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(LeafRadius.sm.dp)
        Box(
            Modifier.size(LeafTouch.icon.dp).background(if (checked && enabled) c.accent else c.surface, shape).border(1.dp, if (enabled) c.borderInput else c.border, shape),
            contentAlignment = Alignment.Center,
        ) { if (checked) LeafIcon(LeafIcons.Check, if (enabled) c.onAccent else c.textDisabled, Modifier.size(LeafSpace.s5.dp)) }
        Column(Modifier.weight(1f).padding(start = LeafSpace.s4.dp, top = LeafSpace.s2.dp, bottom = LeafSpace.s2.dp)) {
            Txt(label, Leaf.type.body, if (enabled) c.text else c.textDisabled)
            if (detail != null) Txt(detail, Leaf.type.caption, c.textMuted)
        }
    }
}

/**
 * A phone list group: one rounded panel holding [items] as rows, with thin lines between them (as phone settings lists look), instead of
 * a bordered box for each row. Leaf's surface and border colours, as on Windows.
 */
@Composable
fun <T> ListGroup(items: List<T>, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Column(modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.border, shape).clip(shape)) {
        items.forEachIndexed { i, it ->
            if (i > 0) Box(Modifier.fillMaxWidth().padding(start = LeafSpace.s5.dp).height(1.dp).background(c.border))
            row(it)
        }
    }
}

/** One row of a [ListGroup]: an optional icon, a title and a line under it, something at the end; phone row heights. */
@Composable
fun ListRow(
    title: String, detail: String? = null, modifier: Modifier = Modifier, icon: ImageVector? = null, iconTint: Color? = null,
    selected: Boolean = false, enabled: Boolean = true, role: Role = Role.Button, onClickLabel: String? = null, detailLines: Int = 3,
    end: @Composable () -> Unit = {},
    // last, so a trailing { } block is the tap (it once landed in [end] and ran while drawing)
    onClick: (() -> Unit)? = null,
) {
    val c = Leaf.colors
    Row(
        modifier.fillMaxWidth().defaultMinSize(minHeight = (if (detail != null) LeafTouch.rowTwoLine else LeafTouch.row).dp)
            .background(if (selected) c.accentSoft else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp),
    ) {
        if (icon != null) LeafIcon(icon, if (!enabled) c.textDisabled else iconTint ?: c.accent)
        Column(Modifier.weight(1f)) {
            Txt(title, Leaf.type.body, if (enabled) c.text else c.textDisabled, maxLines = 2)
            if (detail != null) Txt(detail, Leaf.type.caption, c.textMuted, maxLines = detailLines)
        }
        end()
    }
}

/** A list of choices, one picked, each with a line saying what it does: a [ListGroup] with a round mark at the start of each row. */
@Composable
fun <T> ChoiceList(options: List<Triple<T, String, String?>>, selected: T, onSelect: (T) -> Unit) {
    val c = Leaf.colors
    ListGroup(options) { (value, label, detail) ->
        val on = value == selected
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = (if (detail != null) LeafTouch.rowTwoLine else LeafTouch.row).dp)
                .clickable(role = Role.RadioButton) { onSelect(value) }
                .semantics { stateDescription = if (on) "Chosen" else "Not chosen" }
                .padding(horizontal = LeafSpace.s5.dp, vertical = LeafSpace.s3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(LeafTouch.icon.dp).border(if (on) LeafSpace.s3.dp else leaf.ui.theme.LeafFocus.width.dp, if (on) c.accent else c.borderInput, RoundedCornerShape(LeafRadius.full.dp)))
            Column(Modifier.weight(1f).padding(start = LeafSpace.s4.dp)) {
                Txt(label, Leaf.type.body)
                if (detail != null) Txt(detail, Leaf.type.caption, c.textMuted)
            }
        }
    }
}

/** A card for a file in a tool's list: name, a detail line, and its buttons. */
@Composable
fun FileCard(name: String, detail: String, modifier: Modifier = Modifier, problem: String? = null, actions: @Composable () -> Unit = {}, extra: @Composable ColumnScope.() -> Unit = {}) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.lg.dp)
    Column(modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, if (problem != null) c.danger else c.border, shape).padding(start = LeafSpace.s4.dp, end = LeafSpace.s1.dp, top = LeafSpace.s2.dp, bottom = LeafSpace.s2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LeafIcon(LeafIcons.PictureAsPdf, c.accent)
            Column(Modifier.weight(1f).padding(horizontal = LeafSpace.s3.dp)) {
                Txt(name, Leaf.type.label, maxLines = 2)
                Txt(detail, Leaf.type.caption, c.textMuted, maxLines = 2)
            }
            actions()
        }
        Column(Modifier.padding(end = LeafSpace.s3.dp), verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), content = extra)
        if (problem != null) Txt(problem, Leaf.type.caption, c.danger, Modifier.padding(end = LeafSpace.s3.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/**
 * The footer and messages for a tool's run: a progress bar with Stop while working; the Done or problem message with what to do next;
 * otherwise the tool's main [action].
 */
@Composable
fun ToolFooter(job: ToolJob, app: PhoneApp, onSave: (ToolStage.Done) -> Unit = {}, action: @Composable () -> Unit) {
    val c = Leaf.colors
    when (val s = job.stage) {
        is ToolStage.Working -> Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(s.label + "…", Leaf.type.label, maxLines = 1)
                    Txt(if (s.total > 0) "${s.done} of ${s.total}" else "Starting", Leaf.type.caption, c.textMuted, maxLines = 1)
                }
                LeafButton("Stop", job::stop)
            }
            ProgressLine(if (s.total > 0) s.done.toFloat() / s.total else 0f)
        }
        is ToolStage.Done -> Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                LeafIcon(LeafIcons.Check, c.success)
                Column(Modifier.weight(1f).padding(start = LeafSpace.s3.dp)) {
                    Txt(s.title, Leaf.type.label)
                    Txt(s.body, Leaf.type.caption, c.textMuted)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp, Alignment.End)) {
                LeafButton(if (s.ready != null) "Don't keep it" else "Do another", job::reset)
                if (s.ready != null) LeafButton("Save it…", { onSave(s) }, primary = true)
                s.open?.let { u -> LeafButton("Open it", { job.reset(); app.open(u) }, primary = true) }
            }
        }
        is ToolStage.Failed -> Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }, verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                LeafIcon(LeafIcons.ErrorOutline, c.danger)
                Column(Modifier.weight(1f).padding(start = LeafSpace.s3.dp)) {
                    Txt(s.title, Leaf.type.label)
                    Txt(s.body, Leaf.type.caption, c.text)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { LeafButton("OK", job::reset, primary = true) }
        }
        ToolStage.Choosing -> action()
    }
}

/** A thin bar showing how far a job has got. */
@Composable
fun ProgressLine(fraction: Float) {
    val c = Leaf.colors
    val shape = RoundedCornerShape(LeafRadius.full.dp)
    Box(Modifier.fillMaxWidth().height(LeafSpace.s2.dp).background(c.border, shape).semantics { contentDescription = "${(fraction * 100).toInt()} percent" }) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(LeafSpace.s2.dp).background(c.accent, shape))
    }
}

/** A plain note under a choice (what will happen). */
@Composable
fun Hint(text: String) = Txt(text, Leaf.type.caption, Leaf.colors.textMuted)
