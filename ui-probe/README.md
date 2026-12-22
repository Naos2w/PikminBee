# Isolated UI graphics experiment

A standalone Compose sample, not linked to the main application. It contains
only synthetic display data; no app data, permissions, networking or location
integration. Package `com.naos.uigraphicsprobe` is independent.

- A: Material3 ModalBottomSheet (separate modal window).
- B: same-window panel (visual-only candidate, not production modal parity).

The content, rounded surface, scrim, row list, measured content height and
underlying synthetic scene are shared. A and B still differ in window insets,
focus, back and drag semantics; do not infer production parity from this
experiment. It tests whether the window strategy changes idle render-target
allocation on the same Android device. No prototype is integrated into the
main runtime.

To compile the source locally, run `./gradlew :ui-probe:lintDebug`. If
separately authorised, build the independent debug APK with
`./gradlew :ui-probe:assembleDebug`. Never install over the main app.

For comparison: use matching device and orientation, same process, close each
panel, wait for idle, capture the explicitly selected package's meminfo and
gfxinfo, alternate A/B at least three times, and record the capture provenance.
Use `scripts/ui_graphics_compare.py` for aggregate comparison. Do not add the
Skia render-target counter and Graphics PSS; they have different semantics.
No raw dumps need be committed. A positive result is a prototype signal,
not main-app performance acceptance.
