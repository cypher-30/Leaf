package leaf.app.agent

import leaf.app.AppState
import leaf.app.DefaultPdfApp
import leaf.app.LeafPickers
import leaf.app.PrintPresetStore
import leaf.app.RecentFiles
import leaf.app.RecoveryStore
import leaf.app.SettingsStore
import leaf.app.SignatureStore
import leaf.app.StampStore
import leaf.app.RegistryRunner
import leaf.app.paletteCommands
import leaf.ui.theme.ThemeChoice
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintStream
import java.util.Base64

/** Answers the file and folder dialogs from a script, so no dialog ever opens and nothing outside the scratch folder is chosen. */
class ScriptedPickers(private val allowed: (File, Boolean) -> Boolean) : LeafPickers {
    val answers = ArrayDeque<List<File>>()
    val asked = ArrayList<String>()
    private fun next(title: String, save: Boolean): List<File> {
        val a = answers.removeFirstOrNull()
        val kept = a?.filter { allowed(it, save) } ?: emptyList()
        asked += "$title -> ${if (a == null) "no answer queued (cancelled)" else "${kept.size} of ${a.size} accepted"}"
        return kept
    }
    override fun file(title: String, save: Boolean, suggested: String?, folder: File?) = next(title + (if (save) " [save]" else ""), save).firstOrNull()
    override fun files(title: String) = next(title, false)
    override fun folder(title: String) = next(title, true).firstOrNull()
    override fun pictures(title: String) = next(title, false)
    override fun comic(title: String) = next(title, false).firstOrNull()
    override fun anyFile(title: String) = next(title, false).firstOrNull()
    override fun show(f: File) { asked += "show ${f.path}" }
}

private class Tool(val name: String, val description: String, val props: Map<String, Pair<String, String>>, val required: List<String>, val run: (Map<String, Any?>) -> Any?) {
    fun schema(): Map<String, Any?> = linkedMapOf(
        "name" to name, "description" to description,
        "inputSchema" to linkedMapOf("type" to "object", "properties" to props.mapValues { (_, v) -> linkedMapOf<String, Any?>("type" to v.first, "description" to v.second).let { m -> if (v.first == "array") m.also { it["items"] = mapOf("type" to "string") } else m } }, "required" to required),
    )
}

/** An image result: the picture itself plus where it was saved. */
private class Shot(val png: ByteArray, val path: File)

/**
 * The MCP server (JSON-RPC over stdin and stdout) that lets an AI agent use Leaf for testing. It runs the real app in an offscreen scene
 * ([SceneHost]); it never opens a window, never sends input to the Windows desktop, never uses the network, and only opens or writes files inside its
 * own scratch folder (copies of testdata are made there). It refuses to start unless LEAF_DATA_DIR names a scratch folder, so it can never touch
 * the user's own Leaf data.
 */
class AgentServer(private val data: File, private val repo: File) {
    private val work = File(data, "work").also { it.mkdirs() }
    private val shots = File(data, "shots").also { it.mkdirs() }
    private val testdata = File(repo, "testdata")
    private val replica = File(repo, "replica")

    private fun inside(f: File, root: File) = runCatching { f.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()) }.getOrDefault(false)
    private fun readable(f: File) = inside(f, work) || inside(f, testdata)
    private val pickers = ScriptedPickers { f, save -> if (save) inside(f, work) || (f.parentFile?.let { inside(it, work) } == true) else readable(f) }

    /** A pretend registry: the real one is never written while testing. */
    private class PretendRegistry : RegistryRunner {
        val keys = HashSet<String>()
        override fun run(args: List<String>): Pair<Int, String> = when (args[0]) {
            "add" -> { keys += args[1] + "|" + args.getOrElse(3) { "" }; 0 to "" }
            "delete" -> { val had = keys.removeAll { it.startsWith(args[1]) }; (if (had) 0 else 1) to "" }
            else -> (if (keys.any { it.startsWith(args[1]) }) 0 else 1) to (if (keys.any { it.contains("command") }) "(Default) REG_SZ \"C:\\\\pretend\\\\Leaf.exe\" \"%1\"" else "")
        }
    }

    private var state = newState()
    private var host = SceneHost(state, pickers).also { it.start() }
    private var settingsNote = ""

    private fun newState(): AppState {
        val pretend = DefaultPdfApp(PretendRegistry(), { File("C:\\pretend\\Leaf.exe") }, windows = true, launch = { pickers.asked += "launch ${it.last()}" }, notifyShell = {})
        return AppState(RecentFiles(data), SettingsStore(data), SignatureStore(data), PrintPresetStore.default(), recoveryStore = RecoveryStore.default(), stampStore = StampStore(data), pdfApp = pretend)
            // Scenarios were measured with pages at Fit width; the app itself opens files at 68% (DEFAULT_ZOOM) since 2026-11-22.
            .also { it.themeChoice = ThemeChoice.Light; it.defaultZoom = 1f }
    }

    private fun resetAll() {
        host.close(); state.tabs.toList().forEach { runCatching { it.close() } }
        data.listFiles()?.filter { it.name != "work" && it.name != "shots" }?.forEach { it.deleteRecursively() }
        pickers.answers.clear(); pickers.asked.clear()
        state = newState(); host = SceneHost(state, pickers).also { it.start() }
    }

    private fun checked(path: String?, what: String): File {
        require(!path.isNullOrBlank()) { "$what needs a path." }
        val f = File(path)
        require(readable(f)) { "$path is outside the test folders. Use scratch_copy to make a copy of a testdata file, and use files inside the scratch folder (${work.path})." }
        return f
    }

    private fun stateMap(): Map<String, Any?> {
        val t = state.active
        val screen = listOf("settings" to state.settingsOpen, "merge" to state.mergeOpen, "split" to state.splitOpen, "compress" to state.compressOpen, "ocr" to state.ocrOpen, "convert" to state.convertOpen,
            "print" to state.printOpen, "batch" to state.batchOpen, "protect" to state.protectOpen, "organise" to state.organiseOpen).firstOrNull { it.second }?.first
            ?: if (state.doc == null) "home" else "reader"
        return linkedMapOf(
            "screen" to screen, "palette_open" to state.paletteOpen, "busy" to state.busy,
            "message" to state.message?.let { mapOf("title" to it.title, "body" to it.body, "danger" to it.danger) },
            "dialogs" to listOfNotNull(if (state.askDiscard != null) "discard-changes" else null, state.askOpenLink?.let { "open-link:$it" }, state.passwordPrompt?.let { "password:${it.file.name}" }, state.ownerPrompt?.let { "owner-password:${it.file.name}" }, state.askSignedEdit?.let { "signed-edit:${it.name}" }, state.insertAsk?.let { "insert:${it.file.name}" }),
            "tabs" to state.tabs.map { mapOf("id" to it.id, "name" to it.doc.sourceName, "unsaved" to it.doc.dirty, "active" to (it.id == state.activeId), "beside" to (it.id == state.sideTab?.id)) },
            "file" to t?.file?.path, "page" to t?.currentPage?.plus(1), "pages" to state.doc?.view?.pageCount, "zoom" to t?.zoom, "scroll_row" to t?.scrollIndex, "scroll_px" to t?.scrollOffset,
            "panel" to t?.panel?.label, "panel_folded" to t?.panelHidden,
            "can_undo" to state.doc?.canUndo, "can_redo" to state.doc?.canRedo, "unsaved" to state.doc?.dirty, "revision" to state.revision,
            "theme" to state.themeChoice.name, "layout" to runCatching { state.pageLayout.name }.getOrNull(), "default_zoom" to state.defaultZoom, "reduce_motion" to state.reduceMotion, "reading_view" to state.readingView, "full_screen" to state.fullscreen,
            "merge_files" to state.mergeItems.map { it.file.name }, "window" to "${host.width}x${host.height}@${host.density}", "scratch_folder" to work.path,
            "scene_errors" to host.sceneErrors.toList().takeLast(3), "keys_seen" to host.keysSeen.toList().takeLast(6), "pickers_asked" to pickers.asked.takeLast(8), "pickers_waiting_answers" to pickers.answers.size,
        )
    }

    private fun shot(name: String?): Shot {
        val png = host.screenshot()
        val f = File(shots, (name?.replace(Regex("[^A-Za-z0-9._-]"), "_")?.takeIf { it.isNotBlank() } ?: "shot-${System.currentTimeMillis()}").removeSuffix(".png") + ".png")
        f.writeBytes(png)
        return Shot(png, f)
    }

    private fun csvAppend(file: File, header: String, row: List<String>) {
        file.parentFile.mkdirs()
        if (!file.exists()) file.writeText(header + "\n", Charsets.UTF_8)
        file.appendText(row.joinToString(",") { "\"" + it.replace("\"", "\"\"").replace("\n", " ") + "\"" } + "\n", Charsets.UTF_8)
    }

    private fun nextBugId(f: File): String {
        val n = if (f.exists()) f.readLines().drop(1).count { it.isNotBlank() } else 0
        return "B%03d".format(n + 1)
    }

    private fun nodeMatches(n: UiNode, text: String, exact: Boolean): Boolean {
        val hay = listOf(n.text, n.description).filter { it.isNotBlank() }
        return hay.any { if (exact) it.equals(text, true) else it.contains(text, true) }
    }

    private fun findNode(args: Map<String, Any?>): UiNode {
        val text = args.str("text") ?: error("text is required.")
        val exact = args.bool("exact") ?: false
        val nth = args.int("nth") ?: 0
        val all = host.nodes().filter { nodeMatches(it, text, exact) }
        val clickable = all.filter { it.clickable || it.editable }.ifEmpty { all }
        return clickable.getOrNull(nth) ?: error("Nothing on screen matches \"$text\"" + (if (all.isEmpty()) "" else " at position $nth (${all.size} matches)") + ". Call ui_tree to see what is there.")
    }

    private fun inspect(f: File, page: Int?): Map<String, Any?> {
        val doc = leaf.pdf.jvm.Pdf.open(f)
        try {
            val v = doc.view
            val notes = doc.view.allNotes()
            val links = doc.linkSpots()
            return linkedMapOf(
                "file" to f.path, "bytes" to f.length(), "pages" to v.pageCount, "page1_size_pt" to v.pageSize(0).let { "${it.widthPt}x${it.heightPt}" },
                "notes_by_kind" to notes.groupingBy { it.kind.name }.eachCount(),
                "links" to links.map { mapOf("page" to it.page + 1, "uri" to it.uri, "to_page" to it.destPage?.plus(1)) }.take(60), "link_count" to links.size,
                "outline_top" to v.outline().take(30).map { it.title + (it.pageIndex?.let { p -> " (p${p + 1})" } ?: "") },
                "text" to (page ?: 1).let { p -> if (p in 1..v.pageCount) v.text(p - 1).take(4000) else null },
                "properties" to doc.properties().let { mapOf("title" to it.title, "author" to it.author, "producer" to it.producer) },
            )
        } finally { doc.close() }
    }

    private fun tools(): List<Tool> = listOf(
        Tool("get_state", "What Leaf is showing now: screen, tabs, page, panel, busy, any message or dialog, undo and unsaved flags, theme, window size.", emptyMap(), emptyList()) { stateMap() },
        Tool("scratch_copy", "Copy a file from testdata/ (or already in the scratch folder) into the scratch folder and return the new path. Always open copies, never originals. testdata names: leaf-test-1-report.pdf, leaf-test-2-form.pdf, leaf-test-3-scan.pdf, leaf-test-4-hidden.pdf.", mapOf("name" to ("string" to "File name in testdata, or a path inside the scratch folder"), "as" to ("string" to "Optional new file name")), listOf("name")) { a ->
            val src = File(testdata, a.str("name")!!).takeIf { it.isFile } ?: checked(a.str("name"), "scratch_copy")
            require(src.isFile) { "No such file: ${src.path}" }
            val dir = File(work, "t" + System.currentTimeMillis()).also { it.mkdirs() }
            File(dir, a.str("as") ?: src.name).also { src.copyTo(it); }.path
        },
        Tool("list_scratch", "List the files in the scratch folder (outputs of tools such as Compress, Split, Merge).", emptyMap(), emptyList()) { work.walkTopDown().filter { it.isFile }.map { mapOf("path" to it.path, "bytes" to it.length()) }.toList() },
        Tool("open_file", "Open a PDF from the scratch folder in Leaf (as a new tab).", mapOf("path" to ("string" to "Path inside the scratch folder")), listOf("path")) { a -> state.open(checked(a.str("path"), "open_file"), wait = true); host.settle(); stateMap() },
        Tool("list_commands", "The command palette (Ctrl+K) entries now, with whether each is available. Optional query filters by words.", mapOf("query" to ("string" to "Words to filter by")), emptyList()) { a ->
            val q = a.str("query")?.lowercase().orEmpty()
            paletteCommands(state, { }, { }).filter { q.isEmpty() || (it.id + " " + it.title + " " + it.description + " " + it.synonyms.joinToString(" ")).lowercase().contains(q) }.map { mapOf("id" to it.id, "title" to it.title, "group" to it.group, "available" to it.available, "note" to it.note) }
        },
        Tool("run_command", "Run a palette command by id or exact title (same as choosing it in Ctrl+K).", mapOf("command" to ("string" to "Command id or title")), listOf("command")) { a ->
            val k = a.str("command")!!
            val c = paletteCommands(state, { pickers.asked += "open-file-dialog" }, { pickers.asked += "save-copy-dialog" }).firstOrNull { it.id == k || it.title.equals(k, true) } ?: error("No command \"$k\". Use list_commands.")
            check(c.available) { "\"${c.title}\" is not available: ${c.note ?: "not built yet"}" }
            c.run(); host.settle(); stateMap()
        },
        Tool("ui_tree", "What is on screen now, from the accessibility tree: every node with text, description, role, centre x/y, size, clickable, enabled, selected, editable, focused. Use filter to narrow by text.", mapOf("filter" to ("string" to "Only nodes whose text or description contains this"), "limit" to ("integer" to "Maximum nodes (default 120)")), emptyList()) { a ->
            val f = a.str("filter")
            host.nodes().filter { f == null || nodeMatches(it, f, false) }.take(a.int("limit") ?: 120).map { it.toMap() }
        },
        Tool("click_text", "Click the control whose text or description matches (prefers clickable ones). nth picks among several matches (0 = first).", mapOf("text" to ("string" to "Words on or describing the control"), "exact" to ("boolean" to "Match the whole text, not part"), "nth" to ("integer" to "Which match, from 0"), "right" to ("boolean" to "Right-click"), "ctrl" to ("boolean" to "Hold Ctrl"), "shift" to ("boolean" to "Hold Shift")), listOf("text")) { a ->
            val n = findNode(a); host.click(n.cx, n.cy, a.bool("right") ?: false, 1, a.bool("ctrl") ?: false, a.bool("shift") ?: false); host.settle(extraMs = 300); mapOf("clicked" to n.toMap(), "state" to stateMap())
        },
        Tool("click", "Click at window coordinates (pixels, from ui_tree or a screenshot).", mapOf("x" to ("number" to "x"), "y" to ("number" to "y"), "right" to ("boolean" to "Right-click"), "double" to ("boolean" to "Double-click"), "ctrl" to ("boolean" to "Hold Ctrl"), "shift" to ("boolean" to "Hold Shift"), "middle" to ("boolean" to "Middle button (the wheel)")), listOf("x", "y")) { a ->
            host.click(a.dbl("x")!!.toFloat(), a.dbl("y")!!.toFloat(), a.bool("right") ?: false, if (a.bool("double") == true) 2 else 1, a.bool("ctrl") ?: false, a.bool("shift") ?: false, a.bool("middle") ?: false); host.settle(extraMs = 300); stateMap()
        },
        Tool("move", "Move the pointer to window coordinates without pressing anything (hover, autoscroll).", mapOf("x" to ("number" to "x"), "y" to ("number" to "y")), listOf("x", "y")) { a ->
            host.move(a.dbl("x")!!.toFloat(), a.dbl("y")!!.toFloat()); host.settle(extraMs = 100); stateMap()
        },
        Tool("drag", "Press at (x1,y1), move to (x2,y2) in steps, release. For drawing boxes, moving and resizing things, selecting words.", mapOf("x1" to ("number" to "start x"), "y1" to ("number" to "start y"), "x2" to ("number" to "end x"), "y2" to ("number" to "end y")), listOf("x1", "y1", "x2", "y2")) { a ->
            host.drag(a.dbl("x1")!!.toFloat(), a.dbl("y1")!!.toFloat(), a.dbl("x2")!!.toFloat(), a.dbl("y2")!!.toFloat()); host.settle(extraMs = 300); stateMap()
        },
        Tool("scroll", "Scroll the mouse wheel at a point (positive dy scrolls down; with ctrl held use press_key instead).", mapOf("x" to ("number" to "x"), "y" to ("number" to "y"), "dy" to ("number" to "wheel clicks, e.g. 3 or -3"), "ctrl" to ("boolean" to "Hold Ctrl (zoom)")), listOf("x", "y", "dy")) { a ->
            host.scroll(a.dbl("x")!!.toFloat(), a.dbl("y")!!.toFloat(), a.dbl("dy")!!.toFloat(), a.bool("ctrl") ?: false); host.settle(extraMs = 300); stateMap()
        },
        Tool("go_to_page", "Scroll the open document to a page (from 1), as the Pages list or Go to page would. A shortcut, not a UI test: use click on a thumbnail to test the list itself.", mapOf("page" to ("integer" to "Page number from 1")), listOf("page")) { a -> state.goToPage(a.int("page")!! - 1); host.settle(extraMs = 600); stateMap() },
        Tool("type_text", "Type text into whatever has the keyboard (click a text box first).", mapOf("text" to ("string" to "Text to type")), listOf("text")) { a -> host.type(a.str("text")!!); host.pump(200); stateMap() },
        Tool("press_key", "Press a key or chord: ctrl+k, ctrl+shift+s, escape, enter, tab, delete, pagedown, f11, a (a plain letter also types it).", mapOf("key" to ("string" to "Chord such as ctrl+z")), listOf("key")) { a ->
            check(host.press(a.str("key")!!)) { "Unknown key \"${a.str("key")}\"." }; host.settle(extraMs = 300); stateMap()
        },
        Tool("wait", "Let Leaf keep working and draw for a while (milliseconds), e.g. for page pictures after zooming.", mapOf("ms" to ("integer" to "Milliseconds (max 20000)")), listOf("ms")) { a -> host.pump((a.int("ms") ?: 500).coerceIn(0, 20_000)); stateMap() },
        Tool("screenshot", "A picture of the window now (also saved under the scratch folder). Look at it to judge layout, colours and states.", mapOf("name" to ("string" to "Optional file name")), emptyList()) { a -> host.settle(extraMs = 200); shot(a.str("name")) },
        Tool("set_theme", "Switch colours: light or dark.", mapOf("theme" to ("string" to "light or dark")), listOf("theme")) { a ->
            state.themeChoice = if (a.str("theme").equals("dark", true)) ThemeChoice.Dark else ThemeChoice.Light; host.pump(300); stateMap()
        },
        Tool("set_window", "Resize the window and set display scale (1.0 = 100%, 1.5 = 150%). Minimum window is about 640x460.", mapOf("width" to ("integer" to "Pixels"), "height" to ("integer" to "Pixels"), "scale" to ("number" to "Display scale, default 1.0")), listOf("width", "height")) { a ->
            host.resize(a.int("width")!!.coerceIn(320, 3000), a.int("height")!!.coerceIn(240, 3000), (a.dbl("scale") ?: 1.0).toFloat().coerceIn(0.5f, 3f)); host.settle(); stateMap()
        },
        Tool("answer_dialogs", "Queue what the next file/folder dialogs will answer (Leaf's Open, Save as, Add files, Choose folder). One call = one dialog. Paths must be inside the scratch folder (or testdata for opening). An empty list = cancel.", mapOf("paths" to ("array" to "Paths to answer with (several for an 'add files' dialog)")), listOf("paths")) { a ->
            val ps = (a["paths"] as? List<*>)?.map { File(it.toString()) } ?: emptyList()
            pickers.answers.addLast(ps); mapOf("queued" to pickers.answers.size)
        },
        Tool("read_pdf", "Inspect a PDF file on disk (inside the scratch folder or testdata): pages, size, notes by kind, links, outline, text of a page (default 1), title/author/producer. Use it to prove a tool's output is right.", mapOf("path" to ("string" to "PDF path"), "page" to ("integer" to "Page to read the text of, from 1")), listOf("path")) { a -> inspect(checked(a.str("path"), "read_pdf"), a.int("page")) },
        Tool("read_open_document", "Inspect the document open in Leaf right now, including unsaved changes (it is saved to a temporary copy first). Same output as read_pdf.", mapOf("page" to ("integer" to "Page to read the text of, from 1")), emptyList()) { a ->
            val d = state.doc ?: error("No document is open."); val tmp = File(work, "peek-${System.nanoTime()}.pdf"); d.saveCopy(tmp); inspect(tmp, a.int("page"))
        },
        Tool("log_bug", "Append a bug to replica/bugs.csv with the next id (B001...). severity S1 (crash or data loss) to S4 (cosmetic).", mapOf(
            "severity" to ("string" to "S1, S2, S3 or S4"), "feature" to ("string" to "Feature id, e.g. F023"), "title" to ("string" to "One line"), "steps" to ("string" to "Steps to reproduce"),
            "expected" to ("string" to "What should happen"), "actual" to ("string" to "What happened"), "screenshot" to ("string" to "Path of a screenshot, optional")), listOf("severity", "feature", "title", "steps", "expected", "actual")) { a ->
            val f = File(replica, "bugs.csv"); val id = nextBugId(f)
            csvAppend(f, "id,severity,feature,title,steps,expected,actual,screenshot,status,found", listOf(id, a.str("severity")!!, a.str("feature")!!, a.str("title")!!, a.str("steps")!!, a.str("expected")!!, a.str("actual")!!, a.str("screenshot").orEmpty(), "open", java.time.LocalDate.now().toString()))
            mapOf("logged" to id)
        },
        Tool("record_result", "Append a test result to replica/test-results.csv: test id, feature id, result (pass, fail, blocked, not-run), a note, and evidence (screenshot or output path).", mapOf(
            "test" to ("string" to "Test id, e.g. T-F023-03"), "feature" to ("string" to "Feature id"), "result" to ("string" to "pass, fail, blocked or not-run"), "note" to ("string" to "What was done and seen"), "evidence" to ("string" to "Screenshot or file path")), listOf("test", "feature", "result", "note")) { a ->
            csvAppend(File(replica, "test-results.csv"), "test,feature,result,note,evidence,date", listOf(a.str("test")!!, a.str("feature")!!, a.str("result")!!, a.str("note")!!, a.str("evidence").orEmpty(), java.time.LocalDate.now().toString()))
            "recorded"
        },
        Tool("reset", "Start Leaf afresh: closes every tab and wipes the scratch settings, recent list, signatures and stamps (scratch copies in work/ are kept).", emptyMap(), emptyList()) { resetAll(); stateMap() },
    )

    private fun content(r: Any?): List<Map<String, Any?>> = when (r) {
        is Shot -> listOf(mapOf("type" to "image", "data" to Base64.getEncoder().encodeToString(r.png), "mimeType" to "image/png"), mapOf("type" to "text", "text" to "saved: ${r.path.path}"))
        is String -> listOf(mapOf("type" to "text", "text" to r))
        else -> listOf(mapOf("type" to "text", "text" to MiniJson.write(r)))
    }

    fun serve(input: BufferedReader, out: PrintStream) {
        val tools = tools().associateBy { it.name }
        fun send(m: Map<String, Any?>) { out.println(MiniJson.write(m)); out.flush() }
        while (true) {
            val line = input.readLine() ?: break
            if (line.isBlank()) continue
            val msg = try { MiniJson.parse(line).obj() } catch (e: Exception) { send(mapOf("jsonrpc" to "2.0", "id" to null, "error" to mapOf("code" to -32700, "message" to "Parse error"))); continue }
            val id = msg["id"]; val method = msg.str("method") ?: continue
            if (id == null) continue // a notification such as initialized: no reply
            when (method) {
                "initialize" -> send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to mapOf(
                    "protocolVersion" to (msg["params"].obj().str("protocolVersion") ?: "2024-11-05"), "capabilities" to mapOf("tools" to mapOf<String, Any?>()),
                    "serverInfo" to mapOf("name" to "leaf-test-driver", "version" to "0.1"),
                    "instructions" to "Drives Leaf offscreen for testing. Start with scratch_copy and open_file, then ui_tree/click_text/screenshot. Never touches the user's desktop or files outside the scratch folder.")))
                "ping" -> send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to mapOf<String, Any?>()))
                "tools/list" -> send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to mapOf("tools" to tools.values.map { it.schema() })))
                "tools/call" -> {
                    val p = msg["params"].obj(); val tool = tools[p.str("name")]
                    if (tool == null) { send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32602, "message" to "Unknown tool ${p.str("name")}"))); continue }
                    val result = try { mapOf("content" to content(tool.run(p["arguments"].obj()))) }
                    catch (e: Throwable) { mapOf("isError" to true, "content" to listOf(mapOf("type" to "text", "text" to (e.message ?: e.javaClass.simpleName)))) }
                    send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
                }
                else -> send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32601, "message" to "Method not found: $method")))
            }
        }
        host.close()
    }
}

/** Entry point: `java -cp ... leaf.app.agent.AgentMainKt` with LEAF_DATA_DIR set to a scratch folder whose name contains "leaf-agent". */
fun main() {
    val protocol = System.out
    System.setOut(System.err) // anything the app prints must not corrupt the protocol
    val dataEnv = System.getenv("LEAF_DATA_DIR")
    if (dataEnv == null || !File(dataEnv).name.contains("leaf-agent")) {
        System.err.println("Refusing to start: LEAF_DATA_DIR must be a scratch folder whose name contains \"leaf-agent\" (run-agent.cmd sets it).")
        kotlin.system.exitProcess(2)
    }
    val data = File(dataEnv).also { it.mkdirs() }
    // Anything that saves "in Documents" goes to the scratch folder instead.
    System.setProperty("user.home", File(data, "work").also { it.mkdirs() }.path)
    leaf.pdf.jvm.PdfBoxTools.dataDir = data
    val repo = File(System.getProperty("user.dir"))
    AgentServer(data, repo).serve(BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8)), PrintStream(protocol, true, Charsets.UTF_8))
    // the watch window (LEAF_WATCH=1) would otherwise keep this process alive after the client leaves
    kotlin.system.exitProcess(0)
}
