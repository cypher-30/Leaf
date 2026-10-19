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
