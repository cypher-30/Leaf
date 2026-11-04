# Leaf

The user's own Windows PDF editor (Kotlin + Compose Desktop) replacing PDFgear 2.1.12 and PDFsam Enhanced 7. Must look better and be much easier to understand. Android phone app only after Windows is fully working. Read `HANDOFF.md` first for state, how to run, risks and next steps.

## Rules (from the user)
- Commit per change. **Push only when asked.** Subagents only when asked.
- **No paywall of any kind**: no tiers, locked tools, trials, ads, upsell, accounts, telemetry. Fully offline. Free tools first; ask before anything paid, and before any AGPL/commercial library (MuPDF, Ghostscript, iText are not approved).
- Clean room: never inspect the installed PDFgear or PDFsam folders (the user drives them). Never fabricate reviews, quotes or measurements. Assets licensed-only.
- Scope is in `replica/features.csv` (81 selected rows; excluded F036, F055, F084-F087). Mark rows `partial`/`implemented` when built; only the test stage sets `verified` (37 are, from driver evidence only).
- Tokens only in UI: no raw colours or sizes in components. Tokens come from `replica/design/claude-design-tokens.json`; regenerate with `python -I tools/update_tokens.py` then `python -I tools/gen_theme.py`; check contrast with `~/.claude/skills/replica-design/contrast.py`. Never edit `Tokens.kt` by hand.
- Plain-language UI text: say what will happen, no jargon without a one-line explanation. Every state: loading, empty, filled, error, disabled, light and dark, reduce-motion.
- Report honestly: say what was and was not checked (for example offscreen render vs real window), and keep known gaps in `replica/build-log.md`.
- Android work (later): the user's global rules apply (transparent status/nav bars, `enableEdgeToEdge` with `SystemBarStyle.auto`, System/Light/Dark setting, light and dark screenshots with no grey band).

## Testing hand-off (user rule, 2026-10-20)
- **Before packaging or launching, run `tasklist //FI "IMAGENAME eq Leaf.exe"`.** A running Leaf is the user's own session: ask them to close it; never stop Leaf by name (it did close their session once, 2026-10-20). Launch checks only when none is running, with a scratch `LEAF_DATA_DIR`, stopping only what you started.
- Every time you ask the user to test, first run `:app-desktop:createDistributable` so the desktop shortcut `Leaf.lnk` (it points at `app-desktop\build\compose\binaries\main\app\Leaf\Leaf.exe`) opens the NEW build, then launch the exe once yourself to confirm a window appears. Tell the user to open Leaf from that shortcut.
- The Leaf logo (`replica/design/assets/leaf-icon-32-48.svg`, rendered to `app-desktop/icons/leaf.ico` and `src/main/resources/leaf-icon.png`) is the app and window icon for now; Claude Design supplies the final one later.

## Test driver (MCP), 2026-11-04
- `leaf-test` MCP server (`.mcp.json`) drives Leaf offscreen with real pointer and key input; guide in `replica/test-driver.md`, short version `tools/agent/README.md`. Build the launcher with `:app-desktop:writeAgentLauncher`, run scenarios with `python -I tools/agent/scenarios/<name>.py`. Results go to `replica/test-results.csv` and `replica/bugs.csv`.
- Every new feature gets a scenario in the same commit. File dialogs only through `LeafPickers` / `LocalPickers.current` (`PickerGuardTest`); never `busy!!` (`BusyReadTest`); the driver runs on the Microsoft JDK 17, not Android Studio's.
- It does not replace the user's real-window testing: say so in every report.

## Layout
- `pdf-core` interfaces only; `pdf-engine-jvm` is the only module allowed to import PDFBox/PDFium/Tess4J; `ui-core` theme + components + catalogue; `app-desktop` the app. Details in `HANDOFF.md` and `replica/architecture.md`.
- PDFium: ONE native thread (multi-handle rendering crashed the JVM); called through `PdfiumNative` by reflection. Editing: PDFBox. Keep this separation so Android can reuse `pdf-core`.
- The PDFium jar is not in git: `libs/pdfium-jvm-157.0.8100.0.jar` (see `libs/README.md`).

## Build and run
- Versions: Kotlin 2.3.20, Compose Multiplatform 1.12.2, Gradle 9.7.1, JDK 17. Open the repo root in Android Studio and run `:app-desktop:run`, or use the Gradle path in `HANDOFF.md` from a terminal.
- Tests: `:pdf-engine-jvm:test` and `:app-desktop:test`. Screenshots: `:app-desktop:catalogueShots`, `readerShots -Ppdf=<file>` (env `LEAF_SHOT_LAYOUT`, `LEAF_SHOT_GOTO`, `LEAF_SHOT_FULL`, `LEAF_SHOT_TAG` for page layouts), `homeShots`, `splashShots`, `settingsShots`, `mergeShots` (states empty, filled, error, mix), `splitShots`, `organiseShots`, `ocrShots`, `convertShots`, `protectShots`, `batchShots`, `printShots`, `recoveryShots`, `menuShots`, `accessShots` (150% scale), `contentsShots` (Contents list panel on its own: reading, editing, chosen, no list); notes states via `readerShots` with env `LEAF_SHOT_NOTES=empty|marked|comments|newcomment|draw|shapes|text|textedit|textpicked`; Edit text states with `LEAF_SHOT_EDITTEXT=empty|picked|live|onpage|onpageempty|redraw|cannot|done`; Add picture with `LEAF_SHOT_PICTURE=empty|picked|crop|turned`; folded panels and reading view with `LEAF_SHOT_VIEW=reading|leftfolded|panelfolded|bothfolded`. Document details with `LEAF_SHOT_DETAILS=filled|typed|done`; Remove hidden details with `LEAF_SHOT_SANITISE=found|done` (use `testdata/leaf-test-4-hidden.pdf`); Make part of the page with `LEAF_SHOT_FLATTEN=found|done` (use `testdata/leaf-test-2-form.pdf`); Watermark, header and footer with `LEAF_SHOT_MARKS=watermark|header|numbers|done`; Crop and resize pages with `LEAF_SHOT_PAGESIZE=crop|trim|resize|done` (`LEAF_SHOT_SIZE` is the window size, WxH). The offscreen render sometimes fails with a Compose threading exception (blank picture or no file): rerun it and never use a blank render as evidence. Real-window checks: `openFlowCheck`, `scrollCheck`, `freezeCheck`. Standalone exe: `:app-desktop:createDistributable` (desktop shortcut `Leaf.lnk` points at it).
- The network drops large downloads; use `--offline` when cached. Material 3 and the Material icon sets are not cached, so icons are path strings in `LeafIcons.kt`.
- Do not send keystrokes or screen captures to the user's live desktop; only offscreen renders and reading window titles. Real mouse and keyboard behaviour is verified by the user, so say so in every report.
- Windows/Git Bash quirks: heredocs with apostrophes break; write files with the editor tool; Python escapes mangle backslash paths (put scripts in files, use raw strings); pass `encoding='utf-8'`.

## Performance thresholds (agreed; measure before claiming)
Cold start under 2.5 s; 300-page first page under 1 s; 1 GB scan open under 3 s; 60 fps scrolling; under 600 MB with 300 pages; under 1.2 GB with the 1 GB scan; merge 2x100 pages under 5 s; compress 50 MB scan under 30 s; OCR under 6 s/page at 300 dpi; edit one word under 1 s.

## Workflow
Use the replica skill pack (`replica`, `replica-build`, `replica-test`, `replica-diff`). Run `python -I "%USERPROFILE%\.claude\skills\replica\project.py" replica\project.json` at every resume. Log decisions in `replica/project.json`.
