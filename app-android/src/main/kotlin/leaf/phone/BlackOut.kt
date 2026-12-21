package leaf.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import leaf.pdf.RedactOptions
import leaf.pdf.jvm.PdfBoxTools
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace
import java.io.File

/** Under the Black out tool's hint: how many areas are chosen, take the last one back, add every search match, and Black out. */
@Composable
fun BlackOutControls(tools: ToolState) {
    val n = tools.blackBoxes.size
    Txt(if (n == 0) "No areas chosen yet." else "$n ${if (n == 1) "area" else "areas"} chosen.", Leaf.type.label)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (n > 0) LeafButton("Take the last back", { tools.blackBoxes.removeAt(tools.blackBoxes.size - 1) })
        if (tools.foundCount > 0) LeafButton("Every match (${tools.foundCount})", { tools.addFound() })
        LeafButton("Black out…", { tools.blackOutAsked = true }, primary = true, enabled = n > 0)
    }
}

/**
 * Black out (redact) into a NEW copy: every page with an area is redrawn as a picture with the areas painted black, so nothing under them
 * can be got back, then read again so it stays searchable. The open file is not changed. Same engine as Windows (PdfTools.redact).
 */
@Composable
fun BlackOutFlow(app: PhoneApp, file: OpenFile, tools: ToolState) {
    if (!tools.blackOutAsked) return
    val job = remember(file) { ToolJob(app.scope) }
    var searchable by remember { mutableStateOf(true) }
    var clearDetails by remember { mutableStateOf(true) }
    val keep = rememberKeeper(app, job)
    val close = { if (!job.working) { if (job.stage is ToolStage.Done) tools.blackBoxes.clear(); job.reset(); tools.blackOutAsked = false } }
    // the areas as they were when the question opened: the list empties once they are blacked out, the dialog keeps its count
    val boxes = remember { tools.blackBoxes.toList() }
    val pages = boxes.map { it.page }.distinct().size
    LeafDialog(if (job.stage is ToolStage.Choosing) "Black out ${boxes.size} ${if (boxes.size == 1) "area" else "areas"}?" else "Black out", close, content = {
        Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
            if (job.stage is ToolStage.Choosing) {
                Txt("Leaf makes a new copy. On the $pages ${if (pages == 1) "page" else "pages"} with an area, everything under the black is gone for good: words, pictures, notes and form answers. Those pages become pictures. Your open file is not changed.", Leaf.type.body)
                TickRow("Keep the rest of those pages searchable", "Leaf reads the words again (not the black parts). Takes a little longer.", searchable, { searchable = it })
                TickRow("Also clear the title, author and other details", null, clearDetails, { clearDetails = it })
            }
            ToolFooter(job, app, onSave = keep) {}
        }
    }) {
        if (job.stage is ToolStage.Choosing) {
            LeafButton("Cancel", close)
            LeafButton("Black out", {
                job.run("Blacking out") { progress, stopped ->
                    val dir = app.files.runFolder()
                    val src = File(dir, "source.pdf").also { file.doc.saveCopy(it) }
                    val out = File(dir, "redacted.pdf")
                    val r = PdfBoxTools.redact(src, boxes, RedactOptions(keepSearchableText = searchable, clearDetails = clearDetails), out, progress, stopped)
                    src.delete()
                    ToolStage.Done("Blacked out ${r.boxes} ${if (r.boxes == 1) "area" else "areas"} on ${r.pages} ${if (r.pages == 1) "page" else "pages"}",
                        "Check the copy before you share it. Your open file still shows everything.", ready = out, suggest = PhoneFiles.suggested(file.name, "blacked out"))
                }
            }, primary = true, danger = true)
        } else if (!job.working) LeafButton("Close", close)
    }
}

