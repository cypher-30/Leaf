# Build log

One line per feature or screen: id, date, status, what is missing, what was harder than expected.

## Setup and vertical slice, 2026-10-19
- **Project setup** done. Modules: `pdf-core` (interfaces), `pdf-engine-jvm` (PDFium by reflection through the nucleus bridge, PDFBox for edits and outline), `ui-core` (theme, components, catalogue), `app-desktop`. Kotlin 2.3.20, Compose 1.12.2, Gradle 9.7.1. `libs/pdfium-jvm-157.0.8100.0.jar` is git-ignored (see `libs/README.md`).
- **Engine tests**: `gradle :pdf-engine-jvm:test` runs 5 tests, all pass: render and text, outline, edit with undo/redo back to the clean state, Save vs Save a copy (copy leaves the source byte-identical; no temp file left), last page cannot be deleted, a non-PDF gives an error.
- **F001 partial.** Continuous scroll over PDFium renders, page sizes read up front so the scroll area is laid out before pages render. Zoom: buttons, Ctrl+scroll, Fit width. Page bitmaps cached by revision, page and width (256 MB cap).
- **F003 partial.** Thumbnails (click to jump, current page highlighted) and Contents tree with expand/collapse and jump. Contents tree not yet checked on a PDF that has an outline in the UI (only in the engine test).
- **F037 partial.** Rotate and delete the current page from the toolbar. `movePage` exists in the engine but has no UI.
- **F076 partial / F077 partial.** Undo, redo, Save (temp file in the same folder, then atomic replace), Save a copy, "Not saved" badge, discard prompt on open/close/exit, error banners in plain words.
- **F006 partial.** System/Light/Dark switch in the toolbar; reader screenshots viewed in both modes (`replica/clone-screens/reader-light.png`, `reader-dark.png`).
- Real app launched with a PDF argument: window title "text300.pdf - Leaf", no errors on stderr, about 328 MB working set with 300 text pages.

### Known gaps in the slice (not hidden)
- Whole file is a `ByteArray`, and undo history keeps full copies (max 20). Fine for small files, wrong for a 1 GB scan. Replace with the own file-based loader and incremental history.
- Stale page renders are not cancelled: fast scrolling through scans (197 ms/page) will queue work. Needs a priority queue plus a low-resolution first pass.
- PDFium paints white pages, so the `page` colour token (off-white in dark) is not applied to the document.
- Not done: splash, Home with recent files and drag-and-drop, command palette, tabs, search, keyboard-only checks, 150% scale check, screen-reader labels beyond icon buttons.
- Not measured yet: cold start, scroll fps, memory against the thresholds in `architecture.md`. That is the next step before more features.
- Clicking in the real window was not exercised by me (no GUI automation); only launch and offscreen renders were checked. Please try Open, scroll, Contents, rotate, delete, undo, Save a copy on your own PDFs and tell me what breaks.

## Test files and two bugs found, 2026-10-19
- Generated three test PDFs in `testdata/` (`tools/gen_testpdfs.py`, README there): report (11 pages), form (2 pages, 23 widgets), scan (6 pages, no text layer).
- **Bug fixed (S2):** page colours were wrong (red and blue swapped) because PDFium returns RGBA bytes and the slice assumed BGRA. Black-and-white test pages hid it; the coloured report and the scan showed it. Fixed in `AppState.toImageBitmap` (RGBA_8888). Lesson: always test coloured pages.
- **Open (S2, F029):** form fields are not drawn. The form PDF has 23 widgets with appearance streams, yet the page shows only the printed labels. The bridge has `nInitFormEnv` but no draw call; either find the right native call or draw widgets in Leaf from PDFBox data.
- Not yet run in the UI: Contents tree (report has nested bookmarks), searching accented/Greek/Cyrillic, rotate/delete on each file, Save a copy on each.

## Form fields drawn, 2026-10-20
- **Bug fixed (S2):** form fields and their pre-filled values were not drawn. Cause: `nRenderPage` has no form handle. Leaf now opens a PDFium form environment per document view (`nInitFormEnv`, closed before the document) and renders with `nRenderPageToAddress(page, form, addr, w, h, FPDF_ANNOT)` into Unsafe-allocated native memory; PDFium writes BGRA there, so the engine swaps to RGBA once (`PdfiumNative.renderWithForm`).
- Tests (`FormAndColourTest`): header bar of the report reads #2F7A4A (rejects red/blue swap); the pre-filled `full_name` value is drawn as dark pixels inside its widget rectangle. 7 engine tests pass.
- Screenshots viewed in light and dark: `replica/clone-screens/test-2-form-light.png`, `test-2-form-dark.png` (text fields, values, a ticked checkbox).
- **Not done:** F029 stays todo. Fields are drawn, not yet clickable or editable. Not checked: radio buttons, drop-down and list box on page 2 in a screenshot; the real window.

## Clickable links, 2026-10-20
- **Bug fixed in code (S3), not yet clicked by me:** links in documents are now hit areas over each page (`PageLinkLayer` in `app-desktop/.../Links.kt`). Engine: `PdfView.links(index)` returns `PageLink` (fractions 0..1 of the displayed page, top-left origin). PDFium reports raw user-space boxes (checked against PDFBox annotation rects), so `normaliseLink` applies CropBox origin and `/Rotate`. Web addresses PDFium finds in plain text are dropped when a real link annotation covers the same spot.
- Click behaviour: internal link jumps to the page; external link opens only http, https or mailto, and only after an "Open this link?" dialog showing the full address; any other kind (file:, javascript:, launch) shows a plain info banner and is never opened. Hand cursor and a tooltip ("Go to page N" or the address).
- Tests (`LinksTest`, 4): link count on every report page equals PDFBox's annotation count; the external link has uri https://www.example.org/bees and lands at the expected fractions; rotating page 3 by 90 degrees through the real edit path moves the box as expected; the four quarter turns on a crop box that does not start at the origin. 11 engine tests pass in total.
- Checked: offscreen render of the report in light and dark still correct (`replica/clone-screens/test-1-report-{light,dark}.png`); `:app-desktop:run` on the report for 40 s with no exceptions and no `hs_err` file.
- **Not checked:** actually clicking a link, the hover tooltip, the confirm dialog and the blocked-link banner in the real window (no GUI automation). Contents tree is still not exercised in the UI.


## Icon, packaging fix and first performance run, 2026-10-20
- The Leaf logo is now the window icon (`leaf-icon.png`) and the exe icon (`app-desktop/icons/leaf.ico`, rendered from `leaf-icon-32-48.svg`). Temporary until Claude Design supplies the final icon.
- **Bug found and fixed (S1 for the shortcut):** the packaged `Leaf.exe` showed no window because the jlink runtime lacked `jdk.unsupported` (needed by `sun.misc.Unsafe` in the new form render). Found only by launching the real exe. Fixed with `modules("jdk.unsupported")`. Build also now finds a JDK 17 with `jpackage` (the daemon JVM was Android Studio's JBR, which has none).
- Added `:app-desktop:bench` and an opt-in `LEAF_TIMING` first-page log. Results and the threshold table are in `replica/tuning.md`: cold start and 300-page memory pass; big-scan memory fails by projection; scans will not hold 60 fps; four thresholds cannot be measured because the features are not built.

## Window size and small windows, 2026-10-20
- **Bug fixed (S2):** the window opened at a fixed 1280x860, bigger than the user's screen (1280x720 at 150% scaling), so the bottom-right was off screen. It now opens at 80% of the usable screen (at most 1280x860), centred, with a 640x460 minimum. Checked in the real exe with and without a PDF: 1536x864 px at (192,108) on a 1920x1080 display, fully visible.
- The reader toolbar is a wrapping row: in a narrow window it moves to a second line instead of running off the right edge; the file name (already in the title bar) only shows in wide windows. Offscreen renders checked at 1024x540 and 660x480, light and dark.
- The window now asks for keyboard focus at start so Ctrl+O works on the Home screen. Not verified in the real window.
- Shortcut `Leaf.lnk` icon now points at `app-desktop/icons/leaf.ico`.
- **Open question from the user:** "the shortcut says open pdf but it does not open the pdf". Not reproduced or understood yet; asked the user what they click and what happens.
- My automated check tried Ctrl+O but the keystroke went to another window because Windows did not let Leaf take the foreground. Lesson: do not send keystrokes to the live desktop; check window geometry only.

## "I chose a PDF and nothing happens", 2026-10-20
- **Bug fixed (S1):** after picking a PDF in the Open dialog the app stayed on the start screen. Cause: `main()` created `AppState()` without `remember`, and the window title reads `state.doc`, so opening a file re-ran that scope and replaced the state (and the open PDF) with a new empty one. Launching with a PDF argument hid it because that line also re-ran and re-opened the file each time. Theme and zoom choices were reset the same way.
- Fix: `remember` the state and open the argument file once. New check `:app-desktop:openFlowCheck` starts the real app, simulates the picker result from another thread and reads the real window title. Verified it FAILS with the old code (title stays "Leaf") and PASSES with the fix. Not verified: the native file picker itself and the real mouse click (no safe way to automate those on the user's desktop); the user should confirm.
- Lesson: my earlier launch tests all passed a PDF on the command line, which skipped the Open dialog path entirely. Always test the no-argument shortcut path too.

## Big-file memory fix (memory-mapped files, snapshot history, PDFBox page sizes), 2026-10-20
- **Problem (from the performance run):** the 409 MB scan used 1.6 GB in the app, about 4x the file, because the file was a heap byte array, PDFium kept its own copy, and undo kept full copies.
- **Fix:** `PdfiumView` memory-maps the file and PDFium reads it in place (`nOpenDocumentFromMemory`, address and length). The document keeps each version as a file in `<temp>/leaf-work/<pid>-<n>/` (undo 20 steps, 2 GB cap) instead of byte arrays; the folder is deleted on close and leftovers from crashed runs are swept at the next start. Close order is form, document, stop the PDFium thread, then unmap; a call on a closed view fails with a plain error instead of crashing.
- **Save over the original is safe:** before the replace, any older version that is the user's own file is kept under another name (hard link, or a copy across drives), so Undo back to the original shows the original and the replace is never blocked by a mapped file. Tests: Save, Undo, Save, Redo, Save on a real file, the file is not locked afterwards, no `.leaf-tmp` left.
- **Found by measuring, not guessing:** reading all page sizes through PDFium's `loadPage` made PDFium cache every scan image (+820 MB working set). Sizes now come from PDFBox (checked equal to PDFium's on all test files and after a rotate), and the PDFium handle is re-opened every 12 pages touched. A test checks a page looks identical after many recycles.
- Result in the real app, 409 MB scan: about 295 MB working set (was 1.6 GB), 2 MB heap after open (was 412 MB), first page 2.1-2.25 s from launch (was 2.7 s). 23 engine tests pass; `openFlowCheck` passes; the no-argument launch works.
- **Known gaps (not hidden):** every edit rewrites the whole file on the UI thread (rotate on the 409 MB scan freezes the window for 1.7 s); scan page renders are 20% slower (102 ms vs 82 ms median) because of the recycling; files over 2 GB are refused with a plain message; the cross-drive copy path of Save is untested; the 1 GB file itself is untested; the real window, mouse and file picker were not exercised by me.

## Scroll queue, 2026-10-20
- **Problem:** every page that flew past while scrolling still got a render queued on the single PDFium thread (60-100 ms each on scans), so the page you stopped on waited behind seconds of stale work (9.4 s in the check below). Thumbnails competed on equal terms.
- **Fix:** `RenderQueue` (app-desktop): one worker, priority Visible > Ahead > Thumbnail, first-asked first within a priority, a request cancelled before it starts is dropped, duplicates join, a started render finishes and still fills the cache. The reader renders two pages ahead and one behind (not when zoomed beyond 2400 px wide), thumbnails go last, and a request for an older document version is skipped.
- **Also fixed (S2):** changing the zoom never re-rendered pages (the old code only rendered when it had no image yet), so zoomed pages just stretched and blurred. Now the old picture stays, stretched, until the new size is ready.
- **Measured, not assumed:** a low-resolution first pass was rejected (200 px render 67 ms vs 100 ms at 1600 px; JPEG decode dominates). `:app-desktop:scrollCheck` drives the real app window (state changes on the UI thread, no keys or clicks): 50 jumps through the 409 MB scan, stop on page 101. Old behaviour 9.4 s and 133-139 renders; queue 0.47-0.48 s and 15 renders (two runs each).
- Tests: 6 `RenderQueueTest` cases (priority order, the 100-stale-pages flood, cache hit, shared request with one cancelled waiter, priority raise, failed render); the flood test was verified to FAIL when the drop-on-cancel line is disabled. 29 tests pass in total.
- Note: the offscreen `ImageComposeScene` throws a Compose runtime error when `scrollToItem` is driven repeatedly; the real window does not, so offscreen scenes are not used for scroll checks.
- **Not checked / still open:** real scroll frame rate; the real mouse wheel and thumbnail clicks (no safe automation); pages on scans still take about 0.1 s to appear after you stop; zoomed-in pages render whole (needs tiles); edits still freeze the window on big files.

## Edits and opening off the UI thread, 2026-10-20
- **Problem:** rotating a page of the 409 MB scan blocked the window for 1.9 s (open, edit, undo, redo and save all ran on the UI thread).
- **Fix:** `AppState` runs open, rotate, delete, undo, redo, save and save-a-copy on one background worker (`busy` holds the plain-words label, for example "Turning the page"). One operation at a time: clicks and shortcuts while busy are ignored (buttons are dimmed). The old version stays visible and scrollable until the new one is ready. A "Working" notice appears only if it takes over 0.3 s, as an overlay so nothing shifts. The page an edit applies to is captured when it is clicked. Closing the window mid-operation waits for the operation (`runWhenIdle`, race-free under one lock). An unreadable file leaves the open document alone; unsaved edits still raise the discard prompt. Startup and offscreen tools open synchronously (`open(file, wait = true)`).
- **Real bug found by the new stress test (S1, native crash):** every document version had its own PDFium thread, so during an edit the old and the new version could call PDFium at once and crashed the JVM inside `pdfium.dll` (`nLoadPage`, 2 of 3 runs). PDFium must be called from ONE thread process-wide: all views now share `PdfiumThread`. 8 of 8 stress runs pass after the fix, no crash files. (The old synchronous code made this rare, which is why it went unseen.)
- **Document state is thread-safe:** `LeafDocument` changes its state only under a lock and the UI reads it under the same lock; the slow work (PDFBox rewrite, mapping the new file) is outside the lock.
- Result (real window, 409 MB scan, two runs each): UI freeze during rotate 1.92 s -> 24-30 ms; the call returns in 1 ms; the edit still takes about 2-3 s in the background.
- Tests: `ConcurrentReadTest` (reading while editing, 2), `AppStateBackgroundTest` (7: returns at once and a second click is ignored, edits consistent, unreadable file, replace and close old, discard prompt, close-mid-edit, an exit request at 25 different moments around the end of an edit is never lost). 36 tests in total pass; `openFlowCheck`, `scrollCheck`, `freezeCheck` pass.
- **Not checked / open:** real mouse clicks, keyboard shortcuts while busy, and the working notice in the real window (seen only in an offscreen render, light and dark); the edit still rewrites the whole file (incremental saves); a 3.3 s cold-start outlier was seen once in eight runs; the 1 GB file does not exist here.

## Home screen, recent files, drag and drop (F073, partial), 2026-10-20
- Built from the Claude Design "Leaf Screens" 01 Home: "What do you want to do?", 11 task cards plus a dashed drop cell, Recent files with page-1 pictures, Light/Dark/System at the top right. **Order note:** Home was done before the splash (F081); both are still on the list.
- **Only Read and Organise pages work** (both open a PDF; the reader already turns and deletes pages). The other nine cards are dimmed, have no hover or click, and say "Not in Leaf yet." so nothing looks clickable and does nothing. `LeafTaskCard` got `enabled` and `note` (catalogue shows rest, hover, off).
- **Left out on purpose until they exist:** the "Find a tool or file (Ctrl K)" box (F074) and the settings gear (F080); the design's own minimise/maximise/close buttons (the app keeps the normal Windows title bar, so the window sizing fix stays).
- **Recent files** (`RecentFiles`): `%APPDATA%\Leaf\recent.txt` (override with `LEAF_DATA_DIR`), newest first, no duplicates, 12 kept, written beside then swapped in one step, recorded only after the file opened. Checks and tests build `AppState()` without a store, so they never write the real list. A missing file gets a plain message and leaves the list. Pictures are small PNGs of page 1 saved 1.5 s after a file opens (after the page the user waits for), named by path + size + modified time; Home only reads those PNGs and shows a paper placeholder otherwise. Nothing is sent anywhere.
- **Drag and drop:** drop a PDF anywhere on the window; a "Drop to open" card shows while dragging. One PDF only; several files or a non-PDF get a plain message; a drop over unsaved edits shows the discard prompt; a drop while Leaf is busy says "Leaf is busy" (this also applies to Open and Recent clicks, which used to be ignored silently).
- **Back to Home:** a "Home" button at the left of the reader toolbar (asks about unsaved changes).
- Tests: `RecentFilesTest` 9, `HomeTextTest` 3 (time wording), `DropTest` 5. `:app-desktop:homeShots` renders empty / filled / one-file-missing, light and dark, at 640x460 and 1280x860 (viewed: nothing cut off, small window scrolls).
- **Not checked / open:** a real drag from Explorer and real mouse clicks on Home (no safe automation; only the logic and offscreen renders); the small window scrolls to reach Recent files; no way yet to remove one file from the list by hand; Home hover/focus looks seen only in the catalogue; Windows "Recent" jump list is not touched.

## Splash (F081, partial), 2026-10-20
- Implemented from the Brand page timing table (2e): page grows in 0-400 ms, corner folds 350-750, flap turns into the leaf 700-950, midrib draws 900-1150, "leaf" rises 1000-1400, hold, fade into Home 1550-1750 (the fold uses the page's own reflection formula). Reduced motion: the finished logo fades in, holds and fades out, 1300 ms, nothing scales, folds or moves. Colours come from tokens (light and dark checked offscreen, `:app-desktop:splashShots`).
- Plays only when Leaf starts with no file; a PDF given on the command line goes straight to the reader. It takes no clicks, so Home is usable underneath, and it vanishes if a file opens first.
- While it plays, `Pdf.warmUp()` loads PDFium, PDFBox and the work folder on a background thread: first open plus first page in a fresh process 187-214 ms -> 36-40 ms (`:app-desktop:warmCheck`, 3 pairs).
- Real exe check (LEAF_TIMING): Home shown at 1.25-1.31 s, "splash finished" 1.77-1.78 s later; launching with a PDF unchanged (1.7-2.3 s, no splash).
- Tests: `SplashTest` 5 (lengths, order of the sequence, fold geometry, reduced motion).
- **Not checked / open:** how the animation looks in the real window (I do not capture your desktop; only offscreen frames were viewed and the real run was timed); no Windows "show animations" detection and no Settings switch yet, so reduced motion is only used when the app state says so (Settings F080 will add it); the Windows app icon is still the placeholder logo until Claude Design supplies the final one (F081 stays partial for that reason).
