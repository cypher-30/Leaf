# Leaf

A free, offline PDF editor for Windows, written in Kotlin with Compose Desktop. It aims to be easier to understand than the usual PDF tools: plain words, one right-hand panel per task, and every state (loading, empty, error, light, dark, reduced motion) designed.

> **Status: work in progress, personal project.** Windows only. An Android app is planned for after the Windows app is finished. 79 of the 81 planned features are verified (by an automated test driver or by hands-on testing in a real window). Empty signature boxes are built and waiting for hands-on testing; editing existing text still needs testing on files made by other programs. Nothing here is a finished release.

## Principles

- **Fully offline.** No accounts, no telemetry, no ads, no trials, no paywall, no locked tools. A test fails the build if network or tracking code appears.
- **Your files stay yours.** Tools write a new file or one undo step. Originals are not changed unless you save over them.
- **Plain language.** Buttons say what will happen. Jargon gets a one-line explanation.

## What it does

| Area | Tools |
|---|---|
| Read | Continuous and page layouts, zoom (opens at a comfortable 68%), smooth wheel scrolling and wheel-click autoscroll, tabs in the title row, thumbnails, contents, find, links, reading view, full screen, read aloud with Windows voices |
| Mark up | Highlight, underline, strike out, comment, draw, shapes, text boxes, stamps, note summary, measure |
| Edit | Change words in a line of text, erase or white out, add and edit pictures, links, watermark, header and footer, page numbers, Bates numbers, crop and resize pages |
| Forms and signing | Fill in forms, build form fields, find fields on a flat PDF, import and export form data, draw/type/picture signatures, certificate signing and checking |
| Pages | Organise (reorder, turn, copy, delete, insert), merge, split (by page, size, bookmarks, text), find and remove blank pages, compare two files |
| Convert | PDF to pictures or text, pictures or comic books (.cbz) to PDF, scan paper to PDF, Office, web, XPS, DjVu and e-books to PDF |
| Output | Compress, repair a damaged file, fast web copy, PDF/A archive copy, print, batch and saved workflows |
| Privacy | Passwords and permissions, redact, remove hidden details, document details, accessibility check |
| Text | Scan to text (OCR) in many languages, spell check while editing |

The full feature list with status is in `replica/features.csv`. Known gaps are in `replica/build-log.md`.

## Build and run

Requirements: Windows, JDK 17, and the project's Gradle wrapper (Gradle 9.9.1, Kotlin 2.4.20, Compose Multiplatform 1.12.2). Open the repository root in Android Studio or IntelliJ, or use a terminal.

1. **Fetch the PDF rendering library** (not in git, 22 MB): place `pdfium-jvm-157.0.8100.0.jar` in `libs/`. Source and licence are in `libs/README.md`.
2. **Run:** `gradlew :app-desktop:run`
3. **Tests:** `gradlew :pdf-engine-jvm:test :app-desktop:test`
4. **Standalone app:** `gradlew :app-desktop:createDistributable` (output in `app-desktop/build/compose/binaries/main/app/Leaf/`).

### Optional helper programs

Some tools run separate free programs. Leaf works without them and says plainly when one is missing. To use them from source or in a packaged build, fetch them into `libs/resources/common/tools` (instructions and licences in `libs/README.md`):

| Needed for | Program |
|---|---|
| Fast web copy | qpdf (Apache-2.0) |
| PDF/A archive copy | Ghostscript (AGPL-3.0, run as a separate program) |
| XPS to PDF | ghostxps (AGPL-3.0) |
| DjVu to PDF | DjVuLibre (GPL-2.0) |
| Spell check | hunspell and its dictionaries |
| Office files to PDF | LibreOffice, if you have it installed |
| e-books to PDF | Calibre, if you have it installed |

## Project layout

| Module | Role |
|---|---|
| `pdf-core` | Interfaces and plain data types only. Shared with the future Android app. |
| `pdf-engine-jvm` | The only module that uses PDFBox, PDFium, Tess4J and BouncyCastle. Editing uses PDFBox; rendering uses PDFium on one native thread. |
| `ui-core` | Theme, design tokens and the component catalogue. No raw colours or sizes in screens. |
| `app-desktop` | The Windows app, plus the screenshot tasks and the test driver. |
| `replica/` | Feature matrix, design tokens, architecture notes, build log and test results. |
| `testdata/` | Made-up sample files (see `testdata/README.md`). Safe to share. |
| `tools/` | Token generators, sample-file generators and the driver scenarios. |

## Testing

- Unit and engine tests run with the Gradle command above.
- **Test driver:** an MCP server (`.mcp.json`, guide in `replica/test-driver.md`) runs Leaf offscreen with real pointer and key events so an AI agent or a script can use it. Build its launcher with `gradlew :app-desktop:writeAgentLauncher`, then run a scenario such as `python -I tools/agent/scenarios/f075_folding.py`. Set `LEAF_WATCH=1` to see a view-only mirror window.
- The driver does not replace testing in a real window: real mouse and keyboard feel, a real printer, a real scanner, a screen reader and crash recovery still need a person.
- Screenshot tasks (`catalogueShots`, `readerShots`, `homeShots` and more) render screens offscreen for light and dark review.

## Licence

Leaf is free software under the GNU General Public License, version 3 (`LICENSE`). Third-party components keep their own licences; they are listed in `THIRD-PARTY-NOTICES.txt`, which also ships inside the app (Settings > About). The helper programs above are not part of this repository; how to fetch them and their licences are in `libs/README.md`.
