# Leaf handoff (updated 2026-10-19, after the first slice, test files and the colour fix)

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
| build | **in progress**: first slice works, user opened the app and confirmed it works |
| test, diff | not started |

Built so far (nineteen matrix rows are `partial`: F001, F003, F004, F005, F006, F037, F038, F040, F044, F045, F047, F049, F052, F073, F074, F076, F077, F080, F081): open a PDF, continuous scroll with PDFium, zoom (buttons, Ctrl+scroll, Fit width), Pages (thumbnails) and Contents panels with jump, rotate and delete the current page, Undo/Redo, Save (atomic) vs Save a copy, "Not saved" badge, discard prompt, System/Light/Dark switch, plain-language error banners. Details and gaps: `replica/build-log.md`.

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
| Links in documents are not clickable; Contents tree only unit-tested, not exercised in the UI | S3 | **Links: fixed in code** (2026-10-20, tested in the engine, not yet clicked in the real window). Contents tree still open. |

## How to run
- **Android Studio** (user's choice; "it's updated"): File > Open > `C:\Users\Alvin\DEV\Leaf` (the Gradle project is at the root). Run `:app-desktop:run` from the Gradle tool window, or `:pdf-engine-jvm:test` for tests. Needs JDK 17 (Microsoft 17.0.20.1 is installed).
- **Terminal**: `%USERPROFILE%\.gradle\wrapper\dists\gradle-9.7.1-bin\1w1c7tv4s851m17nbqdsro2tv\gradle-9.7.1\bin\gradle.bat <task>`. The wrapper in the repo points at 9.7.1 too.
  - `:app-desktop:run --args="C:\path\file.pdf"`; `:pdf-engine-jvm:test`; `:app-desktop:catalogueShots` (components, light and dark, to `replica/design/shots/`); `:app-desktop:readerShots -Ppdf=path` (reader screenshots to `replica/clone-screens/`); `:app-desktop:createDistributable` (standalone `Leaf.exe`).
  - The desktop shortcut `Leaf.lnk` points at `app-desktop\build\compose\binaries\main\app\Leaf\Leaf.exe`; rebuild with `createDistributable` to update it. There is no installer yet (the MSI needs WiX).
- **Required file not in git:** `libs/pdfium-jvm-157.0.8100.0.jar` (22 MB; `dev.nucleusframework:pdfium-jvm:157.0.8100.0` from Maven Central; see `libs/README.md`). A copy also sits in `spikes/libs/`.
- **Network:** big downloads drop ("Connection reset"). Use `--offline` when everything is cached. Compose 1.12.2 and Kotlin 2.3.20 are what the cache holds (Material 3 and the Material icon sets are NOT cached, so icons are path strings in `LeafIcons.kt`).
- In PowerShell, quote Gradle properties: `& $g ":app-desktop:readerShots" "-Ppdf=testdata/leaf-test-1-report.pdf"` (unquoted, PowerShell splits at the dot and Gradle reports "Task '.pdf' not found"). `readerShots` needs the network the first time (runtime deps) and always writes `reader-light.png`/`reader-dark.png`; copy them before the next run.
- Git: 14 commits on `main`, nothing pushed (push only when asked); the working tree was clean after the last handoff commit.
- Shell notes: the Bash tool breaks on heredocs with quotes/apostrophes and Python escapes eat backslashes in paths; write files with the editor/Write tool and Python scripts from a file. Pass `encoding='utf-8'` in Python.

## Code map
- `pdf-core`: `PdfApi.kt` interfaces (`PdfView` read side, `PdfDocument` edit side, `PageBitmap`, `OutlineItem`). Pure Kotlin. Only engine modules may import PDF libraries.
- `pdf-engine-jvm`: `PdfiumNative` (reflection over the binding's JNI bridge, one place), `PdfiumView` (one dedicated PDFium thread, outline via PDFBox), `Documents.kt` (`Pdf.open`, snapshot-based edits with PDFBox 3.0.8, undo/redo up to 20, atomic save). Tests in `src/test/kotlin/DocumentTest.kt` (5 pass).
- `ui-core`: `theme/Tokens.kt` is **generated** (`python -I tools/update_tokens.py` then `python -I tools/gen_theme.py` from `replica/design/claude-design-tokens.json`); `Theme.kt` (variable Atkinson fonts via Skia clones per weight), `components/Components.kt`, `icons/LeafIcons.kt`, `Catalogue.kt`, fonts + OFL texts in `resources/fonts/`.
- `app-desktop`: `Main.kt` (window, shortcuts, dialogs, drag-and-drop), `Home.kt` (Home screen), `RecentFiles.kt` (recent list and page-1 pictures in %APPDATA%\Leaf), `AppState.kt` (state, page cache), `Reader.kt` (scroller, thumbnails, Contents, toolbar), `Shots.kt`/`ReaderShots.kt` (offscreen renders).
- `spikes/`: throwaway spike code (git-tracked source; test data, libs, tessdata ignored).
- `replica/`: project.json (stages, decisions, policy), features.csv, architecture.md, spikes.md, build-log.md, design/ (tokens, assets, components.md, motion.md, assets.md, pages/), clone-screens/, recon.md, feedback files.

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

## Testing hand-off rule
Before asking the user to test: `createDistributable`, then launch the exe once to confirm it opens. The shortcut `Leaf.lnk` on the Desktop already points at the exe and uses the logo icon. `createDistributable` needs a full JDK 17 with `jpackage`: the build finds `JAVA_HOME`, `leaf.jdk` in `local.properties`, or the Microsoft JDK 17 automatically (Android Studio's JBR has none). The packaged runtime must list `jdk.unsupported` (the form render uses `sun.misc.Unsafe`); without it the exe silently shows no window.

## Next steps (suggested order)
0. Quick wins first: try Open, scroll, Contents, rotate, delete, undo, Save a copy on each test file in the real window and log what breaks; then fix the form-field drawing gap (blocks F029) and make links clickable.
1. Measure the real app against the thresholds (cold start, scroll fps, memory) on `text300.pdf` and `scan120.pdf` (in `spikes/testdata/`, regenerate with `spikes` `GenPdfs` if missing). Record in `replica/tuning.md` / build-log.
2. Fix the remaining structural issues: render queue with cancellation and progressive scans (done), edits off the UI thread with a busy state (done), incremental saves. (File-based loading and snapshot history are done.)
3. Home is done as far as the app can do today (F073 partial: only Read and Organise pages work; the other cards are dimmed). Splash is done too (F081 partial; `Splash.kt`, warm-up of PDFium during it) and Find in this document (F005 partial; `Find.kt`, `TextSearch.kt`) and the command palette (F074 partial; `Palette.kt`, `Commands.kt`, `PaletteLogic.kt`). Settings is done as far as it can be today (F080 partial; `Settings.kt`, `SettingsScreen.kt`). Tabs are done (F004 partial; `DocTab.kt`, `TabStrip.kt`; split view not built). Merge is done as far as listed in build-log (F044, F045 partial; `MergeScreen.kt`, `MergeItem.kt`, `Tools.kt`). Split is done as far as listed in build-log (F049, F052 partial; `SplitScreen.kt`). Organise pages is done as far as listed in build-log (F037 F038 F040 F047 partial; `OrganiseScreen.kt`, `Arrange` in pdf-core). Next: annotate (highlight, notes, draw), then forms and sign (build order below).
4. Then feature by feature in the build order in `replica/architecture.md` (merge/split/organise, annotate, forms, sign, compress, OCR, convert, redact, batch...). Each feature: all states, light and dark screenshots, matrix row to `partial`/`implemented`, build-log line, commit. Never mark `verified` in build (that is `replica-test`).
5. Ask the user to view Claude Design pages "Leaf Screens 3/4/5" (screens 35-41) once more if anything looks off; the user opened them and said "it's okay for now".

## Claude Design (user operates it)
Project "Leaf Design": https://claude.ai/design/p/5024848f-94ba-44df-aa93-6ee649c9db81 . Pages: Leaf Brand, Leaf Components, Leaf Screens (01-14), Leaf Screens 2 (15-34, by the user), Leaf Screens 3/4/5 (35-41, written by Claude Code from the user's request). MCP tools `mcp__claude_design__*` read and write it (writes need `finalize_plan` and its `plan_token`, valid 15 minutes). Local copies of screens 3/4/5 are in `replica/design/pages/`. Design gap list: `replica/design-gap.md` (largely superseded by screens 2-5).

## One-line resume prompt
Read `C:\Users\Alvin\DEV\Leaf\HANDOFF.md` and `CLAUDE.md`, run `project.py replica\project.json`, then continue replica-build from "Next steps" (measure first, then fix large-file loading, then splash/Home/search).
