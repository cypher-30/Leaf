# Recon map: PDFgear + PDFsam Enhanced 7 (Windows) -> Leaf (Windows, Kotlin + Compose Desktop)

Scope: everything first. Both apps plus the wider PDF-tool field are mapped; the user then picks from the feature menu. Nothing is selected yet.
Use: personal
Date: 2026-10-18
Evidence level: **public documentation only**. No installed files were read, no app was operated. Nothing here is `seen` yet; every feature row is `inferred (official docs, URL, version)` until the user's captures (see `unknowns.md`, U01 to U24) arrive.

## Sources

| # | source | URL | date read | notes |
| --- | --- | --- | --- | --- |
| 1 | PDFgear home | https://www.pdfgear.com/ | 2026-10-18 | claims "completely free", no premium tier named |
| 2 | PDFgear for Windows | https://www.pdfgear.com/pdfgear-for-windows/ | 2026-10-18 | feature list; no version numbers |
| 3 | PDFgear user guide: introduction | https://pdfgear.com/windows-user-guide/introduction-pdfgear.htm | 2026-10-18 | 13 feature headings |
| 4 | PDFgear user guide: toolbar | https://www.pdfgear.com/windows-user-guide/pdfgear-toolbar.htm | 2026-10-18 | 7 toolbar tabs (unnamed), panels, Quick Access |
| 5 | PDFgear user guide: merge and split | https://pdfgear.com/windows-user-guide/merge-and-split-pdfs.htm | 2026-10-18 | Tools tab |
| 6 | PDFgear user guide: convert | https://www.pdfgear.com/windows-user-guide/convert-pdf-to-other-formats.htm | 2026-10-18 | |
| 7 | PDFgear What's New (changelog) | https://www.pdfgear.com/whats-new | 2026-10-18 | 2.1.4 to 3.0.0; no entries for 2.1.7, 2.1.9; platform not stated per release |
| 8 | PDFsam Enhanced product page | https://pdfsam.org/pdfsam-enhanced/ | 2026-10-18 | tiers per module |
| 9 | PDFsam Enhanced prices | https://pdfsam.org/download-pdfsam-enhanced/ | 2026-10-18 | Standard $69, Pro $89, Pro+OCR $129 per user per year; **disagrees with #8 on which tier unlocks what** |
| 10 | PDFsam Enhanced 7 user guide | https://userguide.pdfsam.org/Public/Default.aspx | 2026-10-18 | table of contents only; no URLs per chapter |
| 11 | PDFsam documentation index | https://pdfsam.org/documentation/ | 2026-10-18 | Basic and Visual pages |
| 12 | PDFsam Basic split and merge docs | https://pdfsam.org/pdf-split/ , https://pdfsam.org/pdf-merge/ | 2026-10-18 | docs only; AGPL source **not read** |
| 13 | PDF-XChange Editor | https://www.pdf-xchange.com/product/pdf-xchange-editor | 2026-10-18 | v11.1; 402 features, 257 free |
| 14 | Stirling-PDF tool list | https://docs.stirlingpdf.com/Tools/ | 2026-10-18 | open-core |
| 15 | iLovePDF | https://www.ilovepdf.com/ | 2026-10-18 | 31 tool cards, filter tabs |
| 16 | Smallpdf | https://smallpdf.com/pdf-tools | 2026-10-18 | 49 tools |
| 17 | Sejda Desktop (via search result) | https://www.sejda.com/desktop | 2026-10-18 | free-tier limits; page itself not opened |
| 18 | SumatraPDF | https://www.sumatrapdfreader.org/free-pdf-reader , /docs/Command-Palette | 2026-10-18 | |
| 19 | Okular | https://okular.kde.org/ | 2026-10-18 | |
| 20 | macOS Preview | https://support.apple.com/guide/preview/annotate-a-pdf-prvw11580/mac | 2026-10-18 | |
| 21 | Microsoft Edge PDF reader | search results, 2020-21 roadmap posts | 2026-10-18 | **possibly dated**; not opened directly |
| 22 | Adobe Acrobat, Foxit, Nitro, Master PDF Editor, Xodo | search-result summaries only | 2026-10-18 | third-party and marketing text; vendor pages not opened. Treat as lower confidence |
| 23 | Engines: Apache PDFBox | https://pdfbox.apache.org/ | 2026-10-18 | 3.0.8, 2.0.37 |
| 24 | Engines: PDFium bindings, PdfBox-Android, OCRmyPDF | search results | 2026-10-18 | licence files **not yet opened**; architecture stage must do so |
| 25 | Reviews | see `feedback-notes.md` | 2026-10-18 | |
| — | **Unreachable** | G2 (403), Reddit (blocked), Capterra (403), support-enhanced.pdfsam.org (403), Neowin (403), Microsoft Store (no listing found), SourceForge PDFsam (reviews disabled) | 2026-10-18 | |

## Core loop

Open a PDF, do one clearly named task to it, and save it without any doubt about whether the original changed.

## Screens

Derived from the user guides only. IDs are stable. "States seen" is empty on purpose: nothing has been observed yet.

| ID | screen | how to reach | purpose | key components | states seen |
| --- | --- | --- | --- | --- | --- |
| S01 | PDFgear Welcome window | launch | open a file, recent list | Open File, Contact Us, Recent list + Clear, version + Check Upgrade | none (U01) |
| S02 | PDFgear Document page | open a PDF | read and work | 7-tab top toolbar (names unknown, U02), left panel Bookmark / Thumbnail / Annotation, right Quick Access (Copilot, converter icons) | none |
| S03 | PDFgear Merge | Tools tab > Merge PDF | combine files | Add Files, per-file page range, arrow reorder, Merge | none (U06) |
| S04 | PDFgear Split | Tools tab > Split PDF | split a file | Custom range / Fixed range, Split | none (U06) |
| S05 | PDFgear Convert from PDF | Convert menu or tab | Word, Excel, PPT, image, RTF, HTML, XML, TXT | output folder, Convert | none (U06) |
| S06 | PDFgear settings / File menu | File menu (2.1.13+) | settings, recent files | unknown | none (U04) |
| S07 | PDFgear page right-click menu | right-click a page | print, merge, split, page management | unknown | none (U03) |
| S08 | PDFsam Enhanced Home page | launch | start | unknown | none (U10) |
| S09 | PDFsam Enhanced main window | open a PDF | work | Main menu, caption buttons, Quick Access Toolbar, Ribbon bar, status bar | none (U10) |
| S10 | PDFsam left panels | main window | navigate | Page preview (thumbnails), Bookmarks | none (U11) |
| S11 | PDFsam right panels | main window | search, extras, properties | Search (Search, Search and Replace, Search and Redact), Extras (Links, Attachments, Comments, Forms, Signatures, Layers), Properties | none (U11) |
| S12 | PDFsam Convert / Export dialogs | Convert ribbon | create and export | Create: new, file, scan, URL, clipboard; Export: Word, Excel, PowerPoint, image; Advanced: PDF/A, TXT, RTF, HTML | none |
| S13 | PDFsam Batch wizards | Batch feature | run a tool on many files | print, create, convert, crop, watermark, header/footer, Bates, password, permissions, OCR, compress, and removers | none (U13) |
| S14 | PDFsam OCR settings and recognise | OCR feature | OCR | settings, recognise document, scan and recognise, external image | none (U13) |
| S15 | PDFsam Compare / Redact / Sanitize | Comment and Secure features | review and clean | compare documents, search-and-redact, remove metadata, sanitize | none (U13) |
| S16 | PDFsam Options and hot keys | Options | settings | hot-key manager, language, default association | none (U15) |
| S17 | PDFsam Basic modules | Basic app | merge, split, mix, rotate, extract | per-module option panels, workspaces | none (U17) |

Hidden states to capture (all become unknowns): first run, empty and error states, dark mode in both apps, a locked (paid) tool in Enhanced (U12), very large and password-protected files, and the 125%/150% display scale. Tablet/landscape does not apply (Windows desktop).

## Flows

```
F01 Merge two files into one
    PDFgear: Tools tab -> Merge PDF -> Add Files -> set ranges -> Merge (result opens in a new window)
    happy path clicks: about 4 plus file picking (docs); edge: file name not documented
F02 Split a file by range
    PDFgear: Tools tab -> Split PDF -> pick mode -> set range -> Split (folder opens)
    happy path clicks: about 4; edge: naming not documented
F03 Convert PDF to Word
    PDFgear: Convert -> To Word (or Convert from PDF tab) -> output folder -> Convert
    happy path clicks: about 3 to 4; edge: scanned pages, long documents (review: later pages become pictures)
F04 Edit a word in a paragraph
    both: select Edit -> click text -> type -> save
    happy path clicks: unknown until captured (U05, U14); edge: reflow, fonts, Cyrillic text (review)
F05 Fill and sign a form
    PDFgear: fill fields (highlight option) -> signature -> save; Enhanced: Forms feature
    edge: crash on save (review)
```
Tap counts are placeholders from docs; Leaf's target is to match or beat them once captured.

## Components

| component | variants | states | used on |
| --- | --- | --- | --- |
| Top toolbar / ribbon | PDFgear 7 tabs; PDFsam Ribbon bar; PDF-XChange offers classic, ribbon and touch | unknown | S02, S09 |
| Thumbnail / bookmark / annotation panels | left | unknown | S02, S10 |
| Right panels (search, extras, properties) | PDFsam | unknown | S11 |
| Quick Access area | PDFgear (Copilot, converters), PDFsam (toolbar) | unknown | S02, S09 |
| Dialogs: merge, split, convert, batch | wizard-like | unknown | S03-S05, S13 |
| Right-click menus | page, text | unknown | S07 |

Leaf's own component list comes from the Claude Design export (component sheet).

## Motion, sound, haptics, 3D inventory

None recorded. Neither original documents any animation. Motion in Leaf is limited to the splash and short transitions from Claude Design (`fidelity.motion: basic`); sound, haptics and 3D are `none`.

## Fidelity checklist (explicit entry for each)

| item | decision |
| --- | --- |
| sound | none |
| haptics | none |
| launcher icon, splash | Windows icon (16 to 256 px) and animated splash with a reduce-motion static version, both from Claude Design (F081) |
| widgets, notifications | none (desktop); completion toast for batch jobs inside the app |
| tablet and landscape | not applicable; phone app later |
| system bars / theme | Theme System/Light/Dark setting (F080). The Android system-bar rules in the user's global instructions apply only to the later phone app |
| accessibility | keyboard everywhere, visible focus rings, screen-reader labels, usable at 150% scale (F071); reduce-motion honoured |
| low-power behaviour | quality tiers rather than permanent downgrades (thumbnail resolution, background OCR); to be settled in architecture |
| performance | thresholds are **not agreed yet** (`acceptance.performance_thresholds_agreed: false`); laptop is an HP 245 G10, 15.4 GB RAM, integrated Radeon |

## Widgets and system surfaces

None on Windows. File association as default PDF app (F083). Print and Send (email share) integrate with Windows.

## Inferred data model

```
Document     path, pageCount, encrypted, metadata, bookmarks[], attachments[], signatures[], dirty
             evidence: PDFgear properties (2.1.5), PDFsam Properties panel   confidence: medium
Page         index, size, rotation, thumbnail, annotations[], formFields[]
             evidence: Page feature in PDFsam guide, PDFgear page organiser   confidence: high
Annotation   type (highlight, note, ink, shape, stamp, text, link), page, rect, colour, author, popup text
             evidence: PDFgear annotator, PDFsam Comment feature             confidence: high
FormField    type, name, value, options, tab order
             evidence: PDFsam Forms feature                                  confidence: medium
Signature    kind (drawn, certificate), certificate, valid
             evidence: PDFgear 2.1.13, PDFsam Secure                         confidence: medium
Job / BatchQueue   tool, inputs[], options, progress, result paths, state
             evidence: PDFsam Batch feature, PDFgear batch convert/compress  confidence: medium
RecentFile   path, lastOpened, thumbnail
             evidence: PDFgear Welcome page                                  confidence: high
Settings     theme, language, defaults, shortcuts, default save behaviour
             evidence: both option screens                                   confidence: guess
```

## Data providers (candidates)

None. The core app needs no online data. See `architecture` stage for engines (libraries, not data sources). Translate and AI features would need online providers and are exclusion candidates.

## Feature matrix

See `features.csv` (83 rows). Must: 32, should: 29, could: 22; origin yes (in PDFgear 2.1.12 or PDFsam Enhanced 7): 62; origin no (field or Leaf-only): 21. Selected: none yet (the column is blank on purpose; `parity.py` treats a blank as selected, so ignore its score until you pick). Excluded: none yet (suggestions are in the menu). Unknown: none flagged `unknown`; all rows are `inferred` from docs. Extra columns: `in_pdfgear`, `in_pdfsam_enhanced`, `field_examples`, `paid_tier`, `effort`, `licence_cost`.

## Cannot or should not be rebuilt

- **PDFgear Copilot / Chat PDF (GPT-based), translation:** online model, costs money, reviewers distrust it; substitute: none by default. An optional bring-your-own-key assistant (as PDF-XChange 11 offers) could be added later if wanted.
- **eSign / request signatures (PDFgear 2.1.16+):** needs a server and accounts; substitute: certificate and drawn signatures only.
- **Evernote and SharePoint connectors (PDFsam Connect):** cloud accounts; out of scope for an offline personal app.
- **Office-grade PDF to Word/Excel/PowerPoint fidelity:** may need a heavy or commercial engine; decision after the architecture spike (F055).
- **XFA forms:** not supported by the free engines; accept the gap.
- **Anything proprietary in the originals** (their code, icons, wording, layouts): clean room, never copied.

## Size

Screens 17 (documented, none observed), flows 5, motion entries 0. Hard parts: (1) editing existing text in place, (2) Word/Excel/PowerPoint conversion quality, (3) true redaction and sanitising. Size: XL for the full menu; the must-haves alone are about L.
