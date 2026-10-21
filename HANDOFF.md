# Leaf handoff (updated 2026-10-21, after Home, splash, find, palette, settings, tabs, merge, split, organise pages and Add notes)

Read this, then `CLAUDE.md`, then run `python -I "%USERPROFILE%\.claude\skills\replica\project.py" replica\project.json`.

## What Leaf is
The user's own Windows PDF editor (Kotlin + Compose Desktop). It replaces **PDFgear 2.1.12** and **PDFsam Enhanced 7** and takes the best of the wider PDF field. It must look better and be much easier to understand than both. An Android phone app comes only after Windows is fully working. Logo, icon, splash and mockups come from Claude Design, which the user operates.

Scope (user decision, 2026-10-19): every must/should/could feature in `replica/features.csv` except F036, F055 and F084-F087. That is 81 of 87 rows selected.

## State
| Stage | Status |
| --- | --- |
| recon, feedback | done (public sources only; every feature row is "inferred") |
| architect | done, approved; spikes run (`replica/architecture.md`, `replica/spikes.md`) |
| design | done (tokens, theme, components catalogue, docs in `replica/design/`) |
| build | **in progress**: reader, Home, splash, Find, command palette, Settings, tabs, Merge, Split, Organise pages, Add notes (F011-F014) , Fill in form (F029), Sign (F033), Compress (F059) and Scan to text (F062) and Convert pictures (F053) are built (all `partial`); form creation,  sign, edit text, compress, OCR, convert, protect, batch are not |
| test, diff | not started (nothing is `verified`; `replica/bugs.csv` does not exist yet) |

**Built so far** (nineteen matrix rows are `partial`: F001, F003, F004, F005, F006, F037, F038, F040, F044, F045, F047, F049, F052, F073, F074, F076, F077, F080, F081; none `verified`). Per-feature detail, measurements and gaps are in `replica/build-log.md`; this list is the map.
- **Reader:** continuous scroll with PDFium, render queue (visible page first, scroll queue), zoom (buttons, Ctrl+scroll, Fit width, remembered default page size), Pages (thumbnails) and Contents panels, clickable links (internal jump; web and email only after a confirm), form fields drawn (not editable yet), rotate and delete the current page, Undo/Redo, Save (atomic) vs Save a copy, "Not saved" badge. Edits, saves and opens run on one background worker so the window never freezes.
- **Home** (`Home.kt`): task cards (Read, Organise pages, Merge, Split are live; the other seven are dimmed "Not in Leaf yet."), recent files with page-1 pictures (`RecentFiles.kt`, `%APPDATA%\Leaf`), drag-and-drop of a PDF anywhere. **Splash** (`Splash.kt`, 1.75 s, reduced-motion still logo) while PDFium warms up.
- **Find in this document** (Ctrl+F, `Find.kt`, `TextSearch.kt`): hits with snippets, highlights, Enter/Shift+Enter. Replace belongs to F019 (not built).
- **Command palette** (Ctrl+K, `Palette.kt`, `Commands.kt`, `PaletteLogic.kt`): actions, recent files, tabs, themes, go to page, tools (Organise, Merge, Split), unbuilt tools dimmed.
- **Settings** (Ctrl+comma, `Settings.kt`, `SettingsScreen.kt`, `%APPDATA%\Leaf\settings.properties`): Windows/Light/Dark, reduce motion, default page size, shortcuts list, privacy (clear recent files), about.
- **Tabs** (`DocTab.kt`, `TabStrip.kt`): one tab per open file with its own place, zoom, edit history, Find results and page pictures; opening never replaces a tab and one file is never open twice; Ctrl+W, Ctrl+Tab; closing a tab with unsaved changes asks. Side-by-side/split view not built.
- **Merge** (`MergeScreen.kt`, `MergeItem.kt`): add files (also by drop), drag or arrow reorder, page range per file, bookmark per file option, plain range errors, writes a new file through a temporary name, opens it in a tab. Not built: contents page, same page size, footer, make-form-fields-permanent, mixing two files, preview.
- **Add notes** (`NotesPanel.kt`, `NoteLayer.kt`; `Note` types in pdf-core, `Notes.kt` in the engine): right-hand panel from design screen 04. Tools: Highlight H, Underline U, Strike out K (drag over words), Comment C, Draw D, Shapes S (Shift for square, circle, 45-degree line), Text box X; Stamp T is dimmed (F015 not in this round). Notes are real PDF annotations with appearance streams. Pen strokes wait in `DocTab.inkBuffer` and are written as one undo step (pause 1.5 s, tool change, panel close, any other edit, tab switch/close, Save). Text boxes use the bundled Atkinson font embedded whole (subsetting broke in PDFBox's free-text builder, see build log); Latin alphabets only, other alphabets get a plain refusal. The ten note colours are document data in `NoteColours` (recorded exception to tokens-only).
- **Fill in form** (`FormFill.kt`; `FormField`, `PdfView.formFields`, `PdfDocument.setFormValue` in pdf-core; `Forms.kt` in the engine): panel, tinted fields, type in place, tick, radio, dropdown and list; each fill is one undo step. Flat PDFs get "no fields" (F030/F031 not built).
- **Sign** (`Signatures.kt`, `SignPanel.kt`; `Note.Picture` in pdf-core, `NotePicture` in the engine): draw, type or choose a picture, kept in `%APPDATA%\Leaf\signatures`, placed by click or drag as one undo step. A picture of a signature only; certificate signatures (F034) are not built.
- **Compress** (`CompressScreen.kt`; `CompressPreset`, `PdfTools.survey/compress` in pdf-core, `Compress.kt` in the engine): three presets, a smaller copy next to the original, nothing written if it would not be smaller. 12 s for a generated 152 MB scan.
- **Convert** (`ConvertScreen.kt`; `PictureFormat`, `PictureDetail`, `PageFit`, `PdfTools.pdfToPictures/picturesToPdf` in pdf-core, `Pictures.kt` in the engine): PDF pages to PNG/JPG in a new folder next to the original, and pictures to a PDF (A4, Letter or own size). F053 only.
- **Scan to text** (`OcrScreen.kt`; `OcrQuality`, `PdfTools.ocr` in pdf-core, `Ocr.kt` and bundled models in the engine): Tesseract through Tess4J, seven bundled languages (more by dropping `.traineddata` in `%APPDATA%\Leaf\tessdata`), searchable copy next to the original, Stop button.
- **Split** (`SplitScreen.kt`): every few pages, page ranges, after pages, odd and even, every page; name pieces (original name, number, pages); preview list; writes to a new "<name> (split)" folder next to the original. Not built: by bookmarks, size or text; custom name text; choosing the folder.
- **Organise pages** (`OrganiseScreen.kt`, `Arrange` in pdf-core): page grid; click, Ctrl and Shift choose pages; turn, earlier/later, copy, delete, save as new PDF, add blank page, add pages from another PDF, reverse, drag to move; each is one undoable step. Not built: right-click menu, replace pages, page ranges for added pages, background, crop/resize, remove blanks, N-up.

**Never tried in the real window by me** (I do not send keystrokes or clicks to the user's desktop; only offscreen renders, unit tests and `openFlowCheck`/`scrollCheck`/`freezeCheck` ran): clicking tabs, Ctrl+Tab, the Merge/Split/Organise screens (typing, dragging, file and save windows, drop), Settings, palette, Find and Home as used by hand. Ask the user to try them (checklists were given in each turn) and log what breaks in `replica/bugs.csv` (create it when testing starts).

## Test files (use these for every check)
`testdata/` (committed, made-up content, regenerate with `python -I tools/gen_testpdfs.py`; README there lists what each exercises):
- `leaf-test-1-report.pdf`: 11 pages, Georgia/Calibri embedded, nested bookmarks, printed contents, internal + external links, 4 tables, JPEG picture, 2 vector charts, two-column glossary, accents/Greek/Cyrillic, edit-test lines. For reading, search, Contents, text editing.
- `leaf-test-2-form.pdf`: 2 pages, 23 widgets (9 text, 13 check/radio, drop-down, multi-select list), typed-signature field, a non-field "office use" box. No certificate-signature field yet.
- `leaf-test-3-scan.pdf`: 6 scan-look JPEG pages at 200 dpi, noise and tilt, **no text layer**. For OCR, compress, deskew. Expected OCR words include "Hosepipes", "Greenway", "beetroot".
- Also in `spikes/testdata/` (git-ignored, regenerate with `spikes` `GenPdfs`): `text300.pdf` (300 text pages), `scan120.pdf` (409 MB, 120 scan pages), small edit-sample PDFs.
Seen so far in Leaf (offscreen renders only): all three open and render; screenshots in `replica/clone-screens/test-*.png`. The user also opened the app and confirmed it works.

## Bugs found and status (also in `replica/build-log.md`; `replica/bugs.csv` not created yet, create it when testing starts)
| Bug | Sev | Status |
| --- | --- | --- |
| Page colours wrong (red/blue swapped): PDFium returns RGBA, slice assumed BGRA; hidden by black-and-white test pages | S2 | **Fixed** (`AppState.toImageBitmap` uses RGBA_8888). Always test coloured pages. |
| Form fields (and their pre-filled values) are not drawn | S2 | **Fixed for drawing** (2026-10-20: form env + `nRenderPageToAddress`, see build-log). Fields are still not editable (F029 todo). |
| Links in documents are not clickable; Contents tree only unit-tested, not exercised in the UI | S3 | **Links: fixed in code** (2026-10-20, tested in the engine, not yet clicked in the real window by me). Contents tree still open. |

## How to run
- **Android Studio** (user's choice; "it's updated"): File > Open > `C:\Users\Alvin\DEV\Leaf` (the Gradle project is at the root). Run `:app-desktop:run` from the Gradle tool window, or `:pdf-engine-jvm:test` for tests. Needs JDK 17 (Microsoft 17.0.20.1 is installed).
- **Terminal**: `%USERPROFILE%\.gradle\wrapper\dists\gradle-9.7.1-bin\1w1c7tv4s851m17nbqdsro2tv\gradle-9.7.1\bin\gradle.bat <task>`. The wrapper in the repo points at 9.7.1 too.
  - `:app-desktop:run --args="C:\path\file.pdf"`; `:pdf-engine-jvm:test`; `:app-desktop:catalogueShots` (components, light and dark, to `replica/design/shots/`); `:app-desktop:readerShots -Ppdf=path` (reader screenshots to `replica/clone-screens/`; env `LEAF_SHOT_TABS`, `LEAF_SHOT_FIND`, `LEAF_SHOT_PALETTE`, `LEAF_SHOT_SIZE`, `LEAF_SHOT_BUSY`); `:app-desktop:homeShots`, `splashShots`, `settingsShots`, `mergeShots`, `splitShots`, `organiseShots` (each screen light and dark at 640x460 and 1280x860); real-window checks `:app-desktop:openFlowCheck`, `scrollCheck`, `freezeCheck`, `warmCheck`; `:app-desktop:bench -Ppdf=file`; `:app-desktop:createDistributable` (standalone `Leaf.exe`). Tests: `:pdf-engine-jvm:test` (62) and `:app-desktop:test` (95), all passing on 2026-10-21.
  - The desktop shortcut `Leaf.lnk` points at `app-desktop\build\compose\binaries\main\app\Leaf\Leaf.exe`; rebuild with `createDistributable` to update it. There is no installer yet (the MSI needs WiX).
- **Required file not in git:** `libs/pdfium-jvm-157.0.8100.0.jar` (22 MB; `dev.nucleusframework:pdfium-jvm:157.0.8100.0` from Maven Central; see `libs/README.md`). A copy also sits in `spikes/libs/`.
- **Network:** big downloads drop ("Connection reset"). Use `--offline` when everything is cached. Compose 1.12.2 and Kotlin 2.3.20 are what the cache holds (Material 3 and the Material icon sets are NOT cached, so icons are path strings in `LeafIcons.kt`).
- In PowerShell, quote Gradle properties: `& $g ":app-desktop:readerShots" "-Ppdf=testdata/leaf-test-1-report.pdf"` (unquoted, PowerShell splits at the dot and Gradle reports "Task '.pdf' not found"). `readerShots` needs the network the first time (runtime deps) and always writes `reader-light.png`/`reader-dark.png`; copy them before the next run.
- Git: 39 commits on `main`, nothing pushed (push only when asked). Latest feature commits: organise `c8559f1`, split `bd172a8`, merge `e24b081`, tabs `03f5f17`, settings `7d60798`, palette `1dfff3d`, find `a09b34d`. Untracked and to be left alone: `_tmp_d.txt`, `gradle/gradle-daemon-jvm.properties`, `local.properties`, Desktop `open.bat`.
- Shell notes: the Bash tool breaks on heredocs with quotes/apostrophes (even inside Kotlin comments) and collapses `\\` inside heredocs; write files with the Write/Edit tool and run Python scripts from a file (scratchpad). Pass `encoding='utf-8'` in Python. Stop the Gradle daemon (`gradle --stop`) before any timing run.

## Code map
- `pdf-core` (`PdfApi.kt`, pure Kotlin): `PdfView` (read side: render, text, outline, links, search), `PdfDocument` (edit side: rotate, delete, move, `arrange(specs)`, `extractPages`, `insertPagesFrom`, undo/redo, save, save copy), `PdfTools` (merge, split, page count: make new files from files), plus the pure logic that tests cover without any PDF library: `parsePageRange`, `planSplit`, `splitNames`, `pagesLabel`, `Arrange` (rotate/delete/duplicate/move/nudge/reverse/blank plans). Only engine modules may import PDF libraries.
- `pdf-engine-jvm`: `PdfiumNative` (reflection over the binding's JNI bridge; one native thread), `PdfiumView` (render, links, search, outline), `Documents.kt` (`Pdf.open`/`warmUp`, snapshot-based edits with PDFBox 3.0.8, undo/redo up to 20, atomic save, `edit`/`editWith`), `Tools.kt` (`PdfBoxTools`: merge and split), `TextSearch.kt`. Tests in `src/test/kotlin` (62).
- `ui-core`: `theme/Tokens.kt` is **generated** (`python -I tools/update_tokens.py` then `python -I tools/gen_theme.py` from `replica/design/claude-design-tokens.json`); `Theme.kt`, `components/Components.kt`, `icons/LeafIcons.kt` (Material path strings), `Catalogue.kt`, fonts in `resources/fonts/`.
- `app-desktop/src/main/kotlin/leaf/app/`: `Main.kt` (window, key handler, dialogs, drop, screen switching), `AppState.kt` (tabs list, forwarding to the shown tab, background worker, merge/split/organise state and actions), `DocTab.kt` (one open file's state), `TabStrip.kt`, `Reader.kt`, `Home.kt`, `Splash.kt`, `Find.kt`, `Palette*.kt`, `Commands.kt`, `Settings*.kt`, `RecentFiles.kt`, `MergeScreen.kt`/`MergeItem.kt`, `SplitScreen.kt`, `OrganiseScreen.kt`, `RenderQueue.kt`, `Links.kt`, and the shots/check mains (`*Shots.kt`, `OpenFlowCheck.kt`, `ScrollCheck.kt`, `FreezeCheck.kt`, `WarmCheck.kt`, `Bench.kt`). Tests in `app-desktop/src/test/kotlin` (95).
- `spikes/`: throwaway spike code (test data, libs, tessdata ignored).
- `replica/`: project.json (stages, decisions), features.csv, architecture.md, spikes.md, build-log.md (per-feature log and known gaps), tuning.md (measurements), design/ (tokens, assets, pages/), clone-screens/ (screenshots of every screen built), recon.md, design-gap.md.

## Decisions locked in
- Stack: Kotlin + Compose Multiplatform Desktop 1.12.2, Kotlin 2.3.20, JDK 17, Gradle 9.7.1. Engines (all permissive): PDFium (display, via nucleus binding, MIT; PDFium BSD-3/Apache), PDFBox 3.0.8 (edit), Tess4J 5.20 / Tesseract 5.5.3 (OCR), qpdf 12.4.2 (repair/linearise), LibreOffice only as an optional user-installed tool. **Not used: MuPDF, Ghostscript, iText** (AGPL/commercial; need the user's recorded approval).
- **No paywall of any kind**: no tiers, locked tools, trials, ads, upsell, accounts. Fully offline, no telemetry.
- Policy: commit per change, **push only when asked**, subagents only when asked, assets licensed-only, clean room (never inspect the installed PDFgear/PDFsam folders; the user drives them; never fabricate reviews or quotes).
- Performance thresholds (agreed): cold start under 2.5 s; 300-page first page under 1 s; 840-page/1 GB scan open under 3 s; 60 fps typical scrolling; under 600 MB with 300 pages; under 1.2 GB with the 1 GB scan; merge two 100-page files under 5 s; compress a 50 MB scan under 30 s; OCR under 6 s/page at 300 dpi; edit one word under 1 s. **None measured against the real app yet.**
- Design: tokens from Claude Design project "Leaf Design"; documents render in Georgia (system font, not bundled) on the `page` colour; Atkinson Hyperlegible Next/Mono (OFL 1.1) bundled. Contrast is checked by `contrast.py` (30 pairs, 0 failing, both modes).
- Windows first, phone later. When the phone phase starts, the user's global Android rules apply (see `~/.claude/CLAUDE.md`: transparent bars, edge-to-edge `SystemBarStyle.auto`, System/Light/Dark, light and dark screenshots).

## Known problems and open risks
1. **Large files (mostly fixed 2026-10-20):** files are memory-mapped and history is snapshot files on disk. Remaining: edits rewrite the whole file (incremental saves), files over 2 GB are refused, PDFium handle is recycled every 12 pages (see build-log).
2. **PDFium crash:** four handles rendering a big image PDF crashed the JVM inside `pdfium.dll` (spike 1). Keep ONE PDFium thread until understood.
3. **Scrolling scans:** 300 dpi scan pages take about 100-200 ms to render; stale renders are not cancelled; there is no low-resolution first pass. Needs a priority queue + progressive render + look-ahead. **Done 2026-10-20 (RenderQueue); remaining: tiles when zoomed in, decode caching.**
4. **Edit text in place (F019)** is the top risk: same-font edits worked in the spike; the fallback must redraw the whole line (first fallback was visibly wrong). Untested on Word/LibreOffice/InDesign PDFs, Type 3, RTL, ligatures, justified text. **Needs the user's sample PDFs** (asked for: one from Word, one from LibreOffice, ideally also a scan and a form).
5. **Dark pages:** PDFium paints white, so the `page` colour token is not applied to documents.
6. Cold start 1629 ms measured for the first page of a text PDF in the spike (mostly loading the native library); re-measure with PDFium preloaded during the splash.
7. OCR 4.8 s/page at 300 dpi typical but 7.6 s on a dense page (default 200 dpi suggested); compression gave 89% on a synthetic scan (flattering; no PDFgear comparison possible).
8. Icons are Material path strings and some (for example merge) are approximate; swap in the Claude Design SVGs when the toolbar is built.
9. The real window's mouse interactions were only exercised by the user, not by automated tests; there are no UI tests yet.

## Measured performance (2026-10-20, details in `replica/tuning.md`)
After the big-file memory fix: cold start about 2.0 s (limit 2.5), 300 pages 282 MB (limit 600), 409 MB scan about 295 MB (was 1.6 GB; memory no longer follows file size). Scroll queue done: fast-scrolling the 409 MB scan, the stopped page is ready in 0.5 s (old behaviour 9.4 s). Still open: scan pages need about 0.1 s each to appear (decode-bound), real frame rate is unmeasured, edits on big files take about 2 s in the background (whole-file rewrite) but no longer freeze the window (UI gap 24-30 ms, was 1.92 s), the 1 GB / 840-page file does not exist here so those thresholds are unmeasured, merge/compress/OCR/edit-word are not built. Run `:app-desktop:bench -Ppdf=<file>` for engine timings and memory; set `LEAF_TIMING=<file>` before launching `Leaf.exe` to log time to first page. The machine is noisy: compare variants in interleaved runs only.

### Tools (JVM test runs on this laptop, warm; not the packaged exe)
Merge 2x100 pages: 35 ms (text) and 321 ms (scan, 45 MB); threshold under 5 s is met with a wide margin. Split of a 120-page 45 MB scan into 120 files: 1.1 s. Reverse 120 scanned pages: 155 ms. Not measured: the 409 MB scan for these tools, thumbnails for hundreds of pages, scroll frame rate.

## Testing hand-off rule
**Before any package or launch step run `tasklist //FI "IMAGENAME eq Leaf.exe"` and read it.** If Leaf is running it is the user's session: ask them to close it (the build fails while it runs, and it may hold unsaved edits). On 2026-10-20 a launch check stopped Leaf by name and closed the user's session; never `Stop-Process -Name Leaf`. Launch the check only when none is running, use a scratch `LEAF_DATA_DIR`, and stop only what that launch started. Then: `createDistributable`, `:app-desktop:openFlowCheck`, launch the exe once to confirm a window appears, and tell the user to open Leaf from the Desktop shortcut. The shortcut `Leaf.lnk` on the Desktop already points at the exe and uses the logo icon. `createDistributable` needs a full JDK 17 with `jpackage`: the build finds `JAVA_HOME`, `leaf.jdk` in `local.properties`, or the Microsoft JDK 17 automatically (Android Studio's JBR has none). The packaged runtime must list `jdk.unsupported` (the form render uses `sun.misc.Unsafe`); without it the exe silently shows no window.

## Add notes: still open (all in `replica/build-log.md`)
Filled shapes cover text (opaque tint); each note save rewrites the whole file; no move, resize or recolour of a note; no stamp (F015), right-click menu (F041) or make-permanent; text boxes are Latin-alphabet only, one size, no bold; `LeafTextArea` and `LeafSlider` are not in the catalogue page; icons approximate. None of the mouse and keyboard behaviour was exercised in a real window by me.

## Next steps (suggested order)
1. **The user tries what is built** (Fill in form and Add notes first: highlight, comment, pen and shapes, text box, notes list, undo; then Home, Merge, Split, Organise, tabs, Find, palette, Settings) from the Desktop shortcut and reports what breaks; fix those first. Start `replica/bugs.csv` then.
2. **Next features, in `replica/architecture.md` build order:** convert to text/HTML (F054) and Office to PDF (F056), protect/redact, batch. Each: all states, light and dark screenshots, matrix row to `partial`/`implemented`, build-log line, commit. Never mark `verified` in build.
3. **Round out partial rows when convenient:** right-click menus (F041), split by bookmarks/size/text (F050, F051), merge extras (F045, F046), tab reordering and split view (F004), Replace in Find (with F019), Contents panel moved/editable (F003, F027), reduce motion following Windows "show animations".
4. **Performance still open:** real scroll frame rate, tiles when zoomed in, the 1 GB / 840-page file (does not exist here), incremental saves (edits rewrite the whole file, about 2-3 s on the 409 MB scan in the background), memory with several big files open in tabs, merge/split on the 409 MB scan.
5. **Design:** Claude Design screens "11 command palette" and the Settings page (in "Leaf Screens 2", 325 KB) were never read by me; ask the user to compare the built ones. The final app icon from Claude Design replaces the placeholder logo.
6. Android phone app only after Windows is fully working.

## Claude Design (user operates it)
Project "Leaf Design": https://claude.ai/design/p/5024848f-94ba-44df-aa93-6ee649c9db81 . Pages: Leaf Brand, Leaf Components, Leaf Screens (01-14), Leaf Screens 2 (15-34, by the user), Leaf Screens 3/4/5 (35-41, written by Claude Code from the user's request). MCP tools `mcp__claude_design__*` read and write it (writes need `finalize_plan` and its `plan_token`, valid 15 minutes). Local copies of screens 3/4/5 are in `replica/design/pages/`. Design gap list: `replica/design-gap.md` (largely superseded by screens 2-5).

## One-line resume prompt
Read `C:\Users\Alvin\DEV\Leaf\HANDOFF.md` and `CLAUDE.md`, run `project.py replica\project.json`, then read the top of `replica/build-log.md`, check `tasklist` for a running Leaf, and continue replica-build from "Next steps" (user feedback first, then annotate).
