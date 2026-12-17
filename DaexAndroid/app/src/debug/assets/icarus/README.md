`maps.png` is the Icarus drawing from DAEX-Desk (`tui/assets/maps.png`). Per pixel it holds tone (R),
estimated depth (G) and body part (B / 6); `ui/icarus/IcarusFigure.kt` stipples the falling figure from it.

Debug builds only: the drawing's rights are unresolved (DAEX-Desk ADR-0005), which blocks distributing it
but not private builds. Release and benchmark builds don't carry it, and the chat keeps its plain aura.
Move it to `src/main/assets` only once the rights are settled.
