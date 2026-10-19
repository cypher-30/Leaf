# Motion

Tokens (from `claude-design-tokens.json`, generated into `LeafMotion`): fast 120 ms, base 200 ms, slow 320 ms, splash 1750 ms, splash with reduced motion 1300 ms. Easings: standard cubic-bezier(0.4, 0, 0.2, 1) for most changes, decelerate (0.2, 0, 0, 1) for things entering, accelerate (0.3, 0, 1, 1) for things leaving.

Rules:
1. Colour and state changes (hover, press, toggle, progress) use fast, standard easing. Panels, dialogs and page transitions use base or slow.
2. **Reduce motion** (Settings, plus the Windows "Show animations" setting when it can be read): every transition above becomes instant (0 ms), the toggle thumb jumps, and the splash is a static logo held for 1300 ms. Implemented as `LocalReduceMotion` in `LeafTheme`; components read it through one `motion()` helper.
3. No motion carries information alone; progress also shows text, errors also show words.
4. The window must be usable while the splash plays (PDFium and fonts load during it; see `architecture.md`). The splash never delays opening a file past the cold-start threshold; if loading finishes first, the splash is cut short.
5. No sound and no haptics (desktop).

Splash sequence: the full keyframes belong to the Claude Design Brand page (`Leaf Brand.dc.html`). They are not copied here because I have not re-read that page this session; the build stage must read it and implement the 1750 ms sequence against the symbol SVG in `assets/`, then add a 1300 ms static variant.

Status: tokens and the reduce-motion switch are built and used by the components; splash, panel and page transitions are not built.
