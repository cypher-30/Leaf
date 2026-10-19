# Leaf handoff (updated 2026-10-19, end of design stage)

## What was asked
Build **Leaf**, my own PDF editor that replaces **PDFgear** and **PDFsam Enhanced 7** (both installed on this laptop) and takes the best of other PDF tools. It must look better and be easier to understand than they are. Windows app first; a phone app only after the Windows app is fully working. Logo, icon, animated splash and mockups come from Claude Design, which I (the user) operate myself.

Progress is tracked with the replica skill pack in `replica\`. Run `python -I "$HOME\.claude\skills\replica\project.py" replica\project.json` at every resume.

## What is done
- Stage 1 `replica-recon` and stage 2 `replica-feedback` are **done from public sources only** (`project.json` stages set to done).
- Files in `replica\`:
  - `recon.md` (sources, 17 documented screens, 5 flows, fidelity checklist, data model, cannot-rebuild list)
  - `features.csv` (83 rows: 32 must, 29 should, 22 could; extra columns `in_pdfgear`, `in_pdfsam_enhanced`, `field_examples`, `paid_tier`, `effort`, `licence_cost`)
  - `feature-menu.md` (the menu to choose from, generated from the CSV)
  - `unknowns.md` (U01 to U24; U01 to U20 need your captures)
  - `reviews.csv` (49 verified quotes), `review-labels.csv`, `themes-pdf.json`, `feedback.md` (generated), `feedback-notes.md` (caveats, keep list, improvement menu)
  - `architecture-stage-plan.md` (what to verify before choosing engines, Android reuse, design-token pipeline)
  - `screens\` (empty, waiting for your captures)
- Nothing is `seen` yet: every feature row is `inferred` from official docs. **`selected` is blank on all 83 rows on purpose**; `parity.py` treats blank as selected, so ignore its score until you choose.

## Next step
1. **You:** capture PDFgear 2.1.12 (`G-…` files), then PDFsam Enhanced (`S-…`), then update PDFgear to 3.0 and capture only the changed screens (`G3-…`). Exact file names and what to show are in `unknowns.md`. Also tell me which tier of PDFsam Enhanced you have (U12) and which features you use weekly (U18).
2. **You:** choose scope from `feature-menu.md` (ids or whole areas; "all must-haves plus F046, F050 and all of Merge" style is fine).
3. Then run stage 3 `replica-architect`, following `architecture-stage-plan.md`. The riskiest part is editing existing text in place (F019); do the spike before the build order.
4. Claude Design runs from `PROMPT-claude-design.md` in parallel; put exports in `replica\design\`.

## Decisions locked in
- Stack: Kotlin + Compose Desktop, IntelliJ IDEA Community 2025.1 (Android Studio 2026.1 can open it). Engine libraries are NOT chosen; architect stage verifies licence, maintenance and cost first.
- Name Leaf; folder `C:\Users\Alvin\DEV\Leaf`.
- Policy: commit per change, push only when asked, subagents only when asked, assets licensed-only. **The folder is not a git repository yet** (asked in chat whether to run `git init`).
- Windows first, phone later; keep PDF logic separable.
- Clean room: nothing was read from the installed apps' folders; PDFsam Basic source (AGPL) was not opened, only its public docs.
- **No paywall of any kind in Leaf** (no tiers, locked tools, trials, ads, upsell, accounts). Hard rule.
- Confirmed improvements: T1 text editing, T2 crashes/lost work, T3 slow scrolling, T4 paywalls, T5 tabs, T6 conversion, T8 missing basics. Guard against T9 bloat. T7 not confirmed.
- Keep: free with no nonsense, fast on old PCs, Mix for double-sided scans, reliable offline split and merge of big files.
- Capture PDFgear in both versions (2.1.12 and 3.0).
- Design (logo, icon, splash, mockups) comes from Claude Design; the build session reads the exported tokens and assets.

## Update 2026-10-19: scope chosen, design imported
- Scope: all must/should/could selected (81 of 87 rows) except F036, F055, F084-F087. See `replicaeature-menu.md`.
- Design imported into `replica\design\` (tokens, tokens.dark, claude-design-tokens.json, 11 SVGs in assets). Contrast passes AA, light and dark. Design shows 18 of 81 features fully, 20 partly, 43 missing: `replica\design-gap.md`. The user will add the missing ones in Claude Design.
- Open: the design shows "Convert to Word" but F055 is excluded. User must choose: change the design copy, or re-include F055.
- Not done: architecture stage (no app code yet). Still needs: tokens for disabled/hover/pressed/etc. added by Claude Design (`extra` in tokens.json).

## Update 2026-10-19 (later): architecture, spikes and design stages done
- Architecture approved (all five questions answered yes); `replica/architecture.md` and `replica/spikes.md` hold the engines, thresholds, risks and measured spike results. Open risks: PDFium crashes with several handles on a large image PDF (use one PDFium thread), the nucleus binding is read-only and loads the whole file (write an own file-based wrapper), fallback text edit must redraw the whole line, real-world edit untested (needs your sample PDFs).
- Design stage done: Gradle project at the repo root (`ui-core`, `app-desktop`), Kotlin 2.3.20, Compose 1.12.2, Gradle 9.7.1, JDK 17. Theme is generated (`python -I tools/update_tokens.py` then `python -I tools/gen_theme.py`). Catalogue of components in light and dark: `replica/design/shots/`. Docs: `replica/design/components.md`, `motion.md`, `assets.md`.
- Build with: `%USERPROFILE%\.gradle\wrapper\dists\gradle-9.7.1-bin\1w1c7tv4s851m17nbqdsro2tv\gradle-9.7.1\bin\gradle.bat :app-desktop:run` (add `--offline` once dependencies are cached; the network drops big downloads). `:app-desktop:catalogueShots` renders the screenshots.
- Next: stage `replica-build`, vertical slice first (open, render, thumbnails, Contents, undo/redo, Save vs Save a copy, theme, splash). Still to do from design: view Leaf Screens 3/4/5 (screens 35-41) in Claude Design (never viewed), read the Brand page for the splash keyframes, build the remaining components listed in `components.md`.

## Things to know
- PDFgear 2.1.12 (Jan 2025) is older than the docs: redaction, OCR, certificate signing, erase text, page resize, attachments arrived in 2.1.13 (Oct 2025); eSign in 2.1.16 to 2.1.20; 3.0.0 (2026-10-12) added tabs and a new home screen. Rows say which version has what.
- PDFsam's product page and prices page disagree about which tier unlocks which module; U12 settles it.
- Correction made while writing the CSV: Links are **not** paid-only (PDFgear's Edit PDF page lists links), so the plan's F023 "paid-only" mark was dropped.
- Sources not reached: G2, Reddit, Capterra, Microsoft Store, support-enhanced.pdfsam.org, Neowin (blocked or not found). Reviews were read in your own Chrome, one page at a time; a bot-check page cleared by itself and I did not interact with it. I did not guess URLs.
- Trustpilot samples are skewed positive; complaint counts are not rates. PDFgear's own reply on one review says compression works offline.

## Known landmines
- Laptop: HP 245 G10, Windows 11 Home, 15.4 GB RAM, AMD Radeon integrated GPU only. Agree performance thresholds with me before measuring.
- JDK 17 installed; no standalone Gradle or kotlinc (the IDE bundles them). Rust, Flutter and Go are not installed.
- AGPL or commercial libraries (for example MuPDF, iText, Ghostscript) need my explicit approval recorded in `project.json` before use.
- Python edits: pass `encoding='utf-8'`. Shell is PowerShell; Git Bash needs `MSYS_NO_PATHCONV=1` for adb paths (phone phase only).
- When the phone phase starts, my Android rules apply: transparent status and navigation bars, edge-to-edge with `SystemBarStyle.auto`, System/Light/Dark setting, light and dark screenshot check.

## One-line resume prompt
Read `C:\Users\Alvin\DEV\Leaf\HANDOFF.md` and `replica\project.json`, run `project.py`, check which captures are in `replica\screens\`, then run replica-architect from `replica\architecture-stage-plan.md` once I have chosen scope from `replica\feature-menu.md`.
