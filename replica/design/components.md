# Components (built 2026-10-19)

Code: `ui-core/src/main/kotlin/leaf/ui/components/Components.kt`. Catalogue (every component in every state): `ui-core/.../Catalogue.kt`, rendered offscreen to `replica/design/shots/catalogue-light.png` and `catalogue-dark.png` by `gradle :app-desktop:catalogueShots`. Run the same screen in a window with `:app-desktop:run`.

Theme: `tokens.json` and `tokens.dark.json` -> `tools/gen_theme.py` -> `leaf/ui/theme/Tokens.kt` (colours, space, radius, motion, type), plus `Theme.kt` (`LeafTheme(System|Light|Dark, reduceMotion)`, fonts, selection colours). Colour names in code follow the token roles (`accentSoft`, `borderInput`, ...). Nothing in the UI hard-codes a colour.

| Component | States built | Notes |
| --- | --- | --- |
| `LeafButton` | Primary, Secondary, Quiet, Danger; rest, hover, pressed, focus, disabled; optional icon | 36 dp high, radius md; colour change over 120 ms (0 when reduce-motion) |
| `LeafTextInput` | empty (placeholder), filled, focus, error with message, disabled | focus and error use a 2 dp border; message is text, not colour alone |
| `LeafCheckbox` | checked, unchecked, focus, disabled | 18 dp box |
| `LeafToggle` | on, off, focus, disabled | thumb slides 120 ms |
| `LeafSegmented` | selected / not selected | used for System / Light / Dark |
| `LeafTab` | selected / not selected | underline 2 dp accent |
| `LeafBadge` | Neutral, Accent, Danger, Warning | text on tint uses the normal text colour except Danger/Warning (AA checked) |
| `LeafBanner` | Info, Warning, Danger | icon + title + one plain sentence |
| `LeafProgress` | 0, partial, full | animated |
| `LeafTaskCard` | rest, hover, focus | Home screen cards |
| `LeafSurfaceCard` | light shadow (none in dark; border carries the edge) | |

Keyboard focus: a 2 dp accent ring, 2 dp outside the control (`focusRing`), only for keyboard focus, from the tokens. In the catalogue the "Focus" examples force it so it can be seen.

## Not built yet (build stage, from `Leaf Components.dc.html`)
Search field with count, drop-down, context menu, slider, stepper, colour picker, list rows, tree (Contents), table, drop overlay, large-file loading state, dialogs, tooltips, toasts, the page thumbnail grid, the command palette. They are composed from the same tokens when the screen that needs them is built; each must be added to the catalogue with all states and re-screenshotted in light and dark.

## Findings during this stage
- The catalogue screenshots were viewed in light and dark. Body 400 and heading 600/700 weights differ visibly, so the variable-font cloning works on Compose Desktop 1.12.2.
- Compose Material 3 and the Material icon sets are not in the local Gradle cache, and Material Symbols is a 15 MB font. Icons are therefore stored as Material path strings (Apache-2.0) in `leaf/ui/icons/LeafIcons.kt`; only `Icon` from `compose.material` is used. Some drawn icons (for example merge) are approximations and should be replaced with the Claude Design SVG set when the toolbar is built.
- Not yet checked: 150% display scale, screen reader names (only `Role` is set), disabled-state contrast (disabled is exempt from AA but still readable in the screenshots).
