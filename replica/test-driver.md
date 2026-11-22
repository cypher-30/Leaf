# Leaf test driver (MCP) — everything about it

Written 2026-11-04. Short version is `tools/agent/README.md`; this is the full guide.

## What it is
A small program that runs the real Leaf screens **offscreen** (no window, nothing on the user's desktop) and lets an AI agent or a script use them with real pointer and keyboard events, read what is on screen, take screenshots and check the PDFs Leaf wrote. It follows the Model Context Protocol (MCP) over standard input and output, written by hand (`MiniJson.kt`, no new libraries, fully offline).

It replaces "ask the user to click through everything" for logic and layout. It does **not** replace the user's own testing of the real window.

## Where the code is
| Piece | Path |
| --- | --- |
| MCP server (tools, JSON-RPC, picker answers) | `app-desktop/src/main/kotlin/leaf/app/agent/AgentServer.kt` (main class `leaf.app.agent.AgentServerKt`) |
| Offscreen scene (`ImageComposeScene`), pointer and key input, UI tree, frames | `app-desktop/src/main/kotlin/leaf/app/agent/SceneHost.kt` |
| Tiny JSON reader and writer | `app-desktop/src/main/kotlin/leaf/app/agent/MiniJson.kt` |
| The app root the scene shows | `LeafRoot`, `leafKeyHandler`, `LeafPickers`, `LocalPickers` in `app-desktop/src/main/kotlin/leaf/app/Main.kt` (the real window uses the same ones, so rules cannot drift) |
| Launcher builder | Gradle task `:app-desktop:writeAgentLauncher` -> `app-desktop/build/agent/run-agent.cmd` |
| MCP registration | `.mcp.json` at the repo root (server name `leaf-test`) |
| Python client | `tools/agent/leafdrive.py` |
| Scenarios | `tools/agent/scenarios/*.py` |
| Results | `replica/test-results.csv` (every numbered test, with date), `replica/bugs.csv` (S1-S4), screenshots in `%TEMP%\leaf-agent-data\shots` |

## How to start it
1. `gradle --offline :app-desktop:writeAgentLauncher` (Gradle path in `HANDOFF.md`). It writes `run-agent.cmd`, which uses the **Microsoft JDK 17** first (`C:\Program Files\Microsoft\jdk-17...`), `-Xmx1g`, and sets `LEAF_DATA_DIR=%TEMP%\leaf-agent-data` so the user's real settings, recent files and recovery folder are never touched.
2. **From Claude Code:** `.mcp.json` lists `leaf-test`; a new Claude Code session in this repo connects to it and the tools appear as `mcp__leaf-test__*`.
3. **From a script:** `python -I tools/agent/scenarios/<name>.py` (for example `tools.py`). `leafdrive.Leaf("title")` starts the launcher, talks JSON-RPC to it and prints `title: N passed, M failed` at the end.

Rebuild the launcher after changing app code; it runs the compiled classes, not the installed exe. The server never writes to standard output except protocol messages (System.out is pointed at stderr); its log is `%TEMP%\leaf-agent-stderr.log`.

## Tools (what an agent can call)
| Tool | What it does |
| --- | --- |
| `scratch_copy` | Copies a file from `testdata/` into the scratch folder and returns the copy. Always work on copies. |
| `open_file`, `run_command` | Open a PDF in a tab; run a palette command by id (`list_commands` lists them: merge, split, organise, notes, form, sign, stamps, marks, details, sanitise, redact, protect, convert, ocr, compress, batch, links, settings ...). |
| `ui_tree` | Every control on screen: role, text or description, x, y, size, enabled, editable. Find controls by what they say. |
| `click_text`, `click`, `drag`, `scroll`, `move`, `press_key`, `type_text` | Real pointer and key events (right-click, middle button, Ctrl, Shift supported; `move` hovers without pressing). Keys go through the same handler as the window. |
| `answer_dialogs` | Queues the file paths the next file picker will be given (open, save, folder, pictures). `get_state.pickers_asked` shows what was asked and "-> N of M accepted". |
| `get_state` | Screen, tabs, page, zoom, scroll position (`scroll_row`, `scroll_px`), panel, busy, message, dialogs, layout, theme, reduce motion, scene errors, keys seen, scratch folder. |
| `read_open_document`, `read_pdf` | Read the open document's notes by kind, text, outline, properties; or any PDF file Leaf wrote (pages, text of a page, bookmarks, properties). This is how outputs are checked. |
| `screenshot`, `set_theme`, `set_window`, `go_to_page`, `wait`, `reset` | Pictures (light and dark), window size, navigation, let Leaf work, and put the app back to a clean state between tests. |
| `record_result`, `log_bug`, `list_scratch` | Write a numbered result to `replica/test-results.csv`, a bug to `replica/bugs.csv`, list scratch files. |

## Writing a scenario
```python
from leafdrive import Leaf
with Leaf("my tests") as L:
    rep = L.copy("leaf-test-1-report.pdf"); L.open(rep); L.cmd("merge")
    L.t("T-F044-01", "F044", "two files are listed", lambda: L.has("leaf-test-2-form.pdf"), "t-f044-files")
```
`L.t(id, feature, what, fn, screenshot_name)`: `fn` returns True or `(ok, note)`. Use real numbered ids, a plain sentence for what is checked, and check the **output file** with `read_pdf`, not only the screen.

## Rules and gotchas learned
- **Every file dialog must go through `LeafPickers`** (`LocalPickers.current` inside panels). A direct `FileDialog` froze the driver and could pop a real dialog on the desktop. `PickerGuardTest` fails the build if any file other than `Main.kt` uses `FileDialog` or `JFileChooser`.
- **Never read `busy` with `!!`.** The background worker clears it at any moment (`BusyReadTest`).
- **Use the Microsoft JDK, not Android Studio's.** On Android Studio's runtime Tesseract (OCR, Redact) died with "Invalid memory access". That was the runtime, not Leaf.
- Call `reset` between tool groups in one session; edits from earlier tests otherwise leak into later ones.
- A click right after opening a file can be lost while the page is still loading: wait, retry, and check the result.
- Label guesses go wrong: use `ui_tree` to see the real text (for example "Make a redacted copy", "Rename" before a contents title is changed, "Change the line").
- The offscreen scene can throw "LayoutNode not found" for one frame while screens swap; the driver skips that frame and logs it in `scene_errors`.
- Scenario output accumulates in the scratch folder: count only files newer than the run's start (`fresh()` in `tools.py`).
- Do not use the driver to send keystrokes or capture the user's real desktop; it never does, by design.

## What it covers and does not
Covered (2026-11-04 pass): reader, layouts, zoom, Find, themes, undo and save, palette, Settings, notes (highlight, underline, strike, comment, draw, shape, text box), links (F023), Merge, Split (all modes), Compress, Convert, Protect (including the password prompt), Scan to text, Batch listing, Organise pages, tabs, forms, watermark and page numbers, crop, details, remove hidden details, redact, stamps, signature creation, edit text, add picture, contents editing. Scenario files: `reader`, `notes`, `f023_links`, `tools`, `organise`, `panels`, `edit`, `smoke`, `debug_keys`.

Not covered, so the user checks them in the real window: real mouse and keyboard feel, real printer (F010), screen reader (F071), crash recovery after a real crash (F078), the registry write for default PDF app (F083), 150% screen scale, scroll frame rate and memory (measure with the real exe), and anything needing the user's own sample PDFs (F019, F020).

## Next for the driver
Done 2026-11-08: `f075_folding.py` (F075, F004 tabs), `pass3.py` (F041 right-click menus, F071 every button has a name on five screens, F079 no bare jargon on Home or in palette titles, F082 no sign-in or upgrade wording). Set `LEAF_WATCH=1` to see a watch-only mirror window of the offscreen app (no input goes to the desktop). Scenarios still to write: F004 split view (not built), F010 print dialog states, F078 recovery offer, F081 splash (the driver skips it), F083 default app (with the pretend registry), F033 placing a signature, F042 blank-page results. Every new feature gets a scenario in the same commit.
