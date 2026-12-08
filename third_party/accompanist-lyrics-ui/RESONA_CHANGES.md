# Resona changes to Accompanist Lyrics UI

Source: github.com/6xingyv/accompanist-lyrics-ui, tag `v2.0.0-rc.4`
(commit ebe07cf), Apache License 2.0 (`LICENSE` in this folder). Copied on
2026-12-08 for Resona round 15.

1. Build: Kotlin Multiplatform → Android library. `commonMain` and
   `androidMain` merged into `src/main/kotlin`; `expect` declarations removed,
   `actual` modifiers dropped (the Android implementations are used as-is).
   iOS/JVM sources, tests, sample and benchmark not copied.
2. Word styles (Resona's own code, GPL-3.0 app, file under Apache-2.0 here):
   `ui/ResonaWordStyle.kt` adds `ResonaWordStyle` (Fill, Glow, Bounce, Wave,
   Off) and `ResonaWordStyles` (state + curves). Hooks:
   - `preparation/PreparedGroup.kt`: effects pass through
     `ResonaWordStyles.adjust(...)` (Glow → glow on, Bounce/Wave → lift on,
     Fill/Off → none).
   - `internal/rendering/LyricsRowRenderer.kt`: reads the style in the draw
     phase; lift offset = `ResonaWordStyles.lift(style, elapsed)`; for Glow the
     shadow index comes from `ResonaWordStyles.glow(...)` (short flash,
     exponential decay, 0 at the word end – no afterglow).
   No recomposition per frame: all values are read while drawing.
