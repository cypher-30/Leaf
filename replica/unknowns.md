# Unknowns: PDFgear + PDFsam Enhanced 7 (rebuilt as Leaf)

One row per thing that could not be established from public sources. A row stays here until something
observed resolves it. Save captures into `C:\Users\Alvin\DEV\Leaf\replica\screens\`.
**rec** = screen recording (Win+Alt+R with Xbox Game Bar, or the Snipping Tool's video mode); everything else is a still screenshot (Win+Shift+S).
PDFgear is captured twice: `G-` files from 2.1.12 (installed), then, after you update yourself, `G3-` files for only the screens that changed in 3.0.

| id | question | affects | confidence now | what would resolve it | who acts | status | resolved by |
| --- | --- | --- | --- | --- | --- | --- | --- |
| U01 | What does the PDFgear 2.1.12 Welcome window look like and contain? | S01 | inferred (guide text only) | `G-welcome.png`: whole window | user | open | |
| U02 | What are the names of PDFgear's 7 toolbar tabs and the buttons in each? The user guide gives no names. | F001-F070 | unknown | `G-tab-1.png` to `G-tab-7.png`: a PDF open, one screenshot per tab, whole toolbar visible | user | open | |
| U03 | What do the right-click menus offer in PDFgear 2.1.12 (on a page, on text, on a thumbnail)? | F041, F037 | inferred (2.1.10 release note only) | `G-rightclick-page.png`, `G-rightclick-text.png`, `G-rightclick-thumb.png` | user | open | |
| U04 | What settings exist in PDFgear 2.1.12 (the File menu and settings arrived in 2.1.13, so 2.1.12 may differ)? | F080 | unknown | `G-settings-*.png`: every settings page or dialog, scrolled to the bottom | user | open | |
| U05 | How does PDFgear 2.1.12 edit text when one word in the middle of a paragraph changes: does the paragraph reflow, and do fonts change? | F019 | inferred (user reviews report broken reflow) | `G-edit-text.png` before and after, plus **rec** `G-edit-text.mp4` (30 s): change one word mid-paragraph, then save and reopen | user | open | |
| U06 | What do the Merge, Split, Compress and Convert dialogs offer (all options, defaults, output naming, can output go next to the original)? | F044, F049, F059, F053, F055 | inferred (guide gives steps only) | `G-merge.png`, `G-split.png`, `G-compress.png`, `G-convert.png`: each dialog with advanced options expanded | user | open | |
| U07 | What does the annotation toolbar, comments panel, stamp picker and signature dialog look like and offer? | F011-F015, F033 | inferred | `G-annotate.png` (toolbar plus comments panel), `G-stamp.png`, `G-sign.png` | user | open | |
| U08 | Can PDFgear 2.1.12 create form fields, or only fill them? | F029, F030 | unknown | `G-forms.png`: a form with fields highlighted; note any "add field" tool | user | open | |
| U09 | How smooth is scrolling and zoom on a large file on this laptop (baseline for the performance budget)? | F001 | unknown | **rec** `G-scroll-large.mp4` (20 s): scroll and zoom a 300+ page PDF, task manager showing memory in the corner. Tell me the file size. | user | open | |
| U10 | What does PDFsam Enhanced 7's Home page and ribbon look like (tab names, buttons)? | F001-F070 | inferred (user guide lists a ribbon bar, no tab names) | `S-home.png`, then `S-ribbon-<tabname>.png` for every ribbon tab | user | open | |
| U11 | How do the left and right panels (Page preview, Bookmarks, Search, Extras, Properties) behave? | F003, F005 | inferred (TOC only) | `S-panels.png`: all panels open on a PDF with bookmarks | user | open | |
| U12 | Which PDFsam Enhanced tier do you have, and what happens when you click a tool outside it? The product page and the prices page disagree on which tier unlocks which feature. | paid_tier column, F030, F062, F065, F067 | unknown | Tell me the tier. `S-locked.png`: what a locked tool looks like | user | open | |
| U13 | What do the Batch wizard, OCR settings, Compare, Redact and Sanitize screens look like? | F062, F065, F066, F067, F068, F069 | inferred | `S-batch-*.png` (every wizard step), `S-ocr-settings.png`, `S-compare.png`, `S-redact.png`, `S-sanitize.png` | user | open | |
| U14 | How does PDFsam Enhanced edit text when one word mid-paragraph changes? | F019 | inferred | `S-edit-text.png` before and after plus **rec** `S-edit-text.mp4` (30 s): the same word change as U05 on the same file | user | open | |
| U15 | What options and hot keys does PDFsam Enhanced 7 have? | F080 | inferred | `S-options-*.png` (every Options page, scrolled to the bottom), `S-hotkeys.png` | user | open | |
| U16 | What does form Quick Start (auto-detect) produce on a flat form? | F031 | inferred | `S-forms-quickstart.png`: before and after on a scanned or flat form | user | open | |
| U17 | What are the options in PDFsam Basic's Merge, Split and Mix screens (if you have Basic; skip if not)? | F045, F046, F050, F052 | inferred (public docs read) | `B-merge.png`, `B-split.png`, `B-mix.png`: options panels only | user | open | |
| U18 | Which features do you use weekly in each app, and what moments annoyed you? | menu priorities | unknown | A short list in chat. It counts as first-hand feedback, labelled "user" in `reviews.csv`. | user | open | |
| U19 | After updating PDFgear to 3.0: what changed in tabs, home screen, convert workspace, redaction, OCR, signing and settings, and is there any paywall, "Pro" label or upgrade prompt? | F004, F055, F062, F065, F034 | inferred (release notes only) | `G3-home.png`, `G3-tabs.png`, `G3-convert.png`, `G3-redact.png`, `G3-ocr.png`, `G3-sign.png`, `G3-settings-*.png`, and every upgrade prompt as `G3-paywall-*.png` | user | open | |
| U20 | Do the Microsoft Store, G2, Capterra and Reddit reviews say anything the reached sources did not? Those pages blocked or did not return from the fetch tool. | feedback.md | unknown | Send the links to the PDFgear and PDFsam Microsoft Store listings, or paste threads you trust. I will not guess URLs. | user | open | |
| U21 | Is PDFgear 2.1.12 the version your Trustpilot reviewers used? Dates on the reviews run through October 2026, so many describe 2.1.13 to 3.0. | feedback.md, T1-T3 | inferred | The review text rarely names a version. Treat reviews as "recent PDFgear", not "2.1.12". Your U05 and U09 captures give the 2.1.12 truth. | agent | open | |
| U22 | Do the Trustpilot "free except it isn't" and "charged me" PDFgear reviews describe PDFgear itself or look-alike sites? | T4 | unknown | Check each review's text for the product and price; read the PDFgear terms page. | agent | open | |
| U23 | What is PDFgear's current stated plan for paid features after the HN-quoted statement "In the future, most features will remain free, but there will be a fee for some advanced options"? | T4, F082 | inferred | Read pdfgear.com pricing, terms and FAQ pages; check the 3.0 captures (U19) | agent | open | |
| U24 | Which free versus licensed split applies to each PDF-XChange feature? | menu paid_tier column | inferred (402 features: 257 free, 145 licensed) | The vendor's feature chart | agent | open | |

Rules

- `confidence now`: `seen` (you watched it), `inferred` (reasoned from other evidence, say which), `unknown`.
- `who acts`: `user` when it needs the original running on their device or account, `agent` when public pages or docs can answer it.
- `resolved by`: a file in `replica\screens\`, a URL, or a recording with a timestamp. Then flip the matching `features.csv` row to `seen`.
- A selected feature whose row is still `unknown` is warned about by `parity.py`. Resolve it or deselect it before building it.
