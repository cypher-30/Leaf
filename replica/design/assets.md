# Assets and licences

| Asset | Where | Licence / origin |
| --- | --- | --- |
| Atkinson Hyperlegible Next (variable) | `ui-core/src/main/resources/fonts/AtkinsonHyperlegibleNext.ttf` | SIL Open Font License 1.1, text in `OFL-AtkinsonHyperlegibleNext.txt`; from github.com/google/fonts, read 2026-10-19 |
| Atkinson Hyperlegible Mono (variable) | `.../fonts/AtkinsonHyperlegibleMono.ttf` | SIL OFL 1.1, text in `OFL-AtkinsonHyperlegibleMono.txt` |
| Georgia | not bundled | Windows system font; used only for document preview text. Falls back to the platform serif if missing. |
| Logo, symbol, wordmark, lockups, adaptive icon (11 SVGs) | `replica/design/assets/` | Made for the user in Claude Design; the user owns them |
| UI icons | `leaf/ui/icons/LeafIcons.kt` | Material Design icon path data, Apache-2.0 (path strings only; no icon library) |
| Windows app icon (.ico) | not made yet | to be rendered from `leaf-icon-32-48.svg` / `leaf-icon-16-24.svg` at build time |

Licence notices: the OFL texts ship inside the app resources; a "Licences" page (Settings > About) must list Compose Multiplatform (Apache-2.0), Skiko (Apache-2.0), PDFBox (Apache-2.0), PDFium (BSD-3 and Apache-2.0), the nucleus binding (MIT), Tess4J and Tesseract (Apache-2.0), qpdf (Apache-2.0), the fonts above and the icon paths.
