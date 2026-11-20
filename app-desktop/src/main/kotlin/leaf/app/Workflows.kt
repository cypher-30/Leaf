package leaf.app

import leaf.pdf.CompressPreset
import leaf.pdf.OcrQuality
import leaf.pdf.PdfTools
import leaf.pdf.PictureDetail
import leaf.pdf.PictureFormat
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One step of a saved workflow (F070): what to do and, for some steps, one choice ([option]: a compress level, an OCR care level, or "format|detail" for pictures). */
class WorkflowStep(val action: BatchAction, val option: String = "") {
    /** A plain line for the list: "Make the files smaller (Balanced)". */
    fun describe(): String = action.label + (optionLabel()?.let { " ($it)" } ?: "")
    private fun optionLabel(): String? = when (action) {
        BatchAction.Compress -> compress().label
        BatchAction.ScanToText -> quality().label
        BatchAction.ToPictures -> picture().let { "${it.first.label}, ${it.second.label}" }
        else -> MarkOptions.describe(action, option)
    }
    fun compress(): CompressPreset = CompressPreset.entries.firstOrNull { it.name == option } ?: CompressPreset.Balanced
    fun quality(): OcrQuality = OcrQuality.entries.firstOrNull { it.name == option } ?: OcrQuality.Standard
    fun picture(): Pair<PictureFormat, PictureDetail> {
        val p = option.split('|')
        return (PictureFormat.entries.firstOrNull { it.name == p.getOrNull(0) } ?: PictureFormat.Png) to (PictureDetail.entries.firstOrNull { it.name == p.getOrNull(1) } ?: PictureDetail.Normal)
    }
}

/** A named chain of steps. Each file goes through the steps in order and only the final result is kept. Passwords are never saved in it. */
class Workflow(val name: String, val steps: List<WorkflowStep>) {
    /** Why this workflow cannot be saved or run, in plain words, or null. */
    fun problem(): String? = when {
        name.isBlank() -> "Give the workflow a name."
        name.any { it in "\\/:*?\"<>|" } -> "The name cannot have any of these: \\ / : * ? \" < > |"
        steps.isEmpty() -> "Add at least one step."
        steps.any { it.action == BatchAction.Workflow } -> "A workflow cannot run another workflow."
        steps.dropLast(1).any { it.action == BatchAction.ToPictures } -> "Turning pages into pictures has to be the last step, because pictures cannot go through the other steps."
        steps.dropLast(1).any { it.action == BatchAction.ToText } -> "Saving the words has to be the last step, because a text file cannot go through the other steps."
        steps.count { it.action == BatchAction.AddPassword } + steps.count { it.action == BatchAction.RemovePassword } > 1 -> "Use at most one password step."
        else -> null
    }
}

/** Saves workflows as small text files in [dir] (one file per workflow), so they survive closing Leaf. */
class WorkflowStore(private val dir: File) {
    private fun fileFor(name: String) = File(dir, name.trim() + ".workflow")

    fun list(): List<Workflow> = (dir.listFiles { f -> f.extension == "workflow" } ?: emptyArray()).sortedBy { it.name.lowercase() }.mapNotNull { read(it) }

    private fun read(f: File): Workflow? = try {
        val lines = f.readLines(Charsets.UTF_8)
        val name = lines.firstOrNull { it.startsWith("name=") }?.removePrefix("name=")?.trim() ?: return null
        val steps = lines.filter { it.startsWith("step=") }.mapNotNull { l ->
            val body = l.removePrefix("step="); val a = BatchAction.entries.firstOrNull { it.name == body.substringBefore(':') } ?: return@mapNotNull null
            if (a == BatchAction.Workflow) null else WorkflowStep(a, body.substringAfter(':', ""))
        }
        Workflow(name, steps).takeIf { it.problem() == null }
    } catch (_: Exception) { null }

    /** Saves [w], replacing one with the same name. Throws a plain-words [IllegalArgumentException] if it is not valid. */
    fun save(w: Workflow) {
        w.problem()?.let { throw IllegalArgumentException(it) }
        try {
            dir.mkdirs()
            fileFor(w.name).writeText((listOf("name=${w.name.trim()}") + w.steps.map { "step=${it.action.name}:${it.option}" }).joinToString("\n") + "\n", Charsets.UTF_8)
        } catch (e: java.io.IOException) { throw IllegalArgumentException("Leaf could not save the workflow. Check that its folder can be written to.") }
    }

    fun delete(name: String) { fileFor(name).delete() }
    fun exists(name: String) = fileFor(name).exists()
}

/** Runs one workflow over one batch item. Intermediate files go in a temporary folder that is removed afterwards. Originals are never touched. */
object WorkflowRunner {
    fun runItem(tools: PdfTools, item: BatchItem, wf: Workflow, base: BatchSettings, cancelled: () -> Boolean) {
        wf.problem()?.let { item.status = BatchStatus.Failed; item.note = it; return }
        if (cancelled()) { item.status = BatchStatus.Stopped; item.note = "Not started."; return }
        if (BatchRunner.skipForCopyLimit(tools, item, base)) return
        item.status = BatchStatus.Working; item.progress = null; item.output = null; item.note = ""
        val dest = base.folder ?: item.file.parentFile
        val tmp = Files.createTempDirectory("leaf-workflow").toFile()
        var cur: File = item.file
        val notes = ArrayList<String>()
        try {
            for ((i, step) in wf.steps.withIndex()) {
                val last = i == wf.steps.lastIndex
                val inner = BatchItem(cur)
                val pic = step.picture()
                val s = BatchSettings(
                    action = step.action, folder = tmp, compress = step.compress(), languages = base.languages, quality = step.quality(), skipPagesWithText = base.skipPagesWithText,
                    password = base.password, format = pic.first, detail = pic.second, ownerPassword = base.ownerPassword, option = step.option, bates = base.bates,
                )
                BatchRunner.problem(s, 1)?.let { item.status = BatchStatus.Failed; item.note = "Step ${i + 1}: $it"; return }
                inner.progress = null
                BatchRunner.runItem(tools, inner, s, cancelled)
                item.progress = (i + 1f) / wf.steps.size
                when (inner.status) {
                    BatchStatus.Done -> { cur = inner.output ?: cur; notes += "${step.action.label}: ${inner.note}" }
                    BatchStatus.Skipped -> notes += "${step.action.label}: skipped. ${inner.note}"
                    BatchStatus.Stopped -> { item.status = BatchStatus.Stopped; item.note = "Stopped during step ${i + 1}. Nothing was saved for this file."; return }
                    else -> { item.status = BatchStatus.Failed; item.note = "Step ${i + 1} (${step.action.label}) did not work: ${inner.note}"; return }
                }
                if (last) break
            }
            if (cur == item.file) { item.status = BatchStatus.Skipped; item.note = "Nothing needed doing, so no copy was made. " + notes.joinToString(" "); return }
            val stem = item.file.name.removeSuffix(".pdf").removeSuffix(".PDF")
            val target = BatchRunner.freeName(dest, "$stem (${wf.name.trim()})", if (cur.isDirectory) "" else "." + cur.extension)
            if (cur.isDirectory) cur.copyRecursively(target) else Files.move(cur.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            item.output = target; item.status = BatchStatus.Done; item.note = notes.joinToString(" ")
        } catch (e: java.util.concurrent.CancellationException) {
            item.status = BatchStatus.Stopped; item.note = "Stopped. Nothing was saved for this file."
        } catch (e: Exception) {
            item.status = BatchStatus.Failed; item.note = e.message?.takeIf { it.isNotBlank() && (e is IllegalArgumentException || e is IllegalStateException) } ?: "Something went wrong while running the workflow on this file."
        } finally { item.progress = null; tmp.deleteRecursively() }
    }
}
