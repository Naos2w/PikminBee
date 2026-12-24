# HWUI frame-timing baseline (#160)

This offline tool reads one explicitly collected UTF-8 `dumpsys gfxinfo PACKAGE framestats` capture. It never calls ADB or interacts with a device. Use an approved isolated test device/profile and synthetic map data. Keep source SHA, ABI, APK identity, device/OS, display mode, temperature, power, map provider, viewport, gesture procedure and network/cache conditions controlled. Record the actual collection procedure separately. Do not collect while the owner is using the device.

```sh
python scripts/frame_timing_baseline.py --package com.naos.pikminbee \
  --source-sha YOUR_FULL_SOURCE_SHA --apk-sha256 YOUR_APK_SHA256 \
  --abi arm64-v8a --variant baseline --environment device capture.txt
```

The package process header must match exactly. Select one window explicitly with `--section` (zero-based) if there are multiple profile sections. Do not merge different windows, overlapping ring-buffer snapshots or unrelated interactions. Record window selection privately. All nonzero-flag rows are excluded and counted (including first-window frames); unflagged malformed, duplicate or incomplete rows fail closed. A missing deadline column means no deadline metric, not zero late frames. A present invalid deadline rejects the capture. Median and nearest-rank P95 describe only the captured completed unflagged frames; no minimum sample count or representativeness is assumed.

The metric is `FrameCompleted - IntendedVsync`, not actual display-present timing, FPS, Android's official jank metric or the native map surface's rendering time. When available, `FrameCompleted > FrameDeadline` is reported only as a completion-after-deadline proxy, not jank. Use Perfetto/FrameTimeline and controlled map interaction tracing to validate native surfaces, presentation and time to interactive map independently. See [Android CTS framestats format](https://android.googlesource.com/platform/cts/+/master/hostsidetests/dumpsys/src/android/dumpsys/cts/GfxInfoDumpsysTest.java).

JSON includes declared build/environment metadata and aggregate timing only, not raw capture text, PIDs, window names, filenames or timestamps. APK provenance, device conditions, map rendering and acceptance remain unverified. Use `synthetic` or `emulator` when appropriate; never promote these to physical-device results. Test with synthetic fixtures only.

## Compare two controlled windows

```sh
python scripts/compare_frame_timing_baselines.py baseline.txt optimized.txt \
  --package com.naos.pikminbee \
  --baseline-source-sha BASELINE_FULL_SHA --optimized-source-sha OPTIMIZED_FULL_SHA \
  --baseline-apk-sha256 BASELINE_APK_SHA256 --optimized-apk-sha256 OPTIMIZED_APK_SHA256 \
  --abi arm64-v8a --environment device --scenario scroll
```

Independently verify each source SHA and APK identity; keep package, ABI, device and conditions equivalent. Use `--source-sha` alone for builds from identical source (e.g. packaging variants). Otherwise provide both variant SHAs, never a mixture. Reports always include both variant SHAs; the legacy `source_sha` is null when they differ. A different SHA does not isolate which change caused a measured difference. Choose `scroll`, `zoom` or `ui` to label the controlled interaction; select the intended windows independently with `--baseline-section` and `--optimized-section` if needed. Identical file identities/content or APK hashes, invalid captures and incompatible deadline-column availability are rejected. Both legacy captures without deadlines may be compared for duration alone.

The comparator recomputes both summaries directly from the captures. It reports median/P95/min/max signed changes (optimized minus baseline), individual frame and flagged-exclusion counts, and percentage-point change in the deadline proxy if available. It does not require or imply equal frame counts, representative samples, independently verified APK provenance, matching actual conditions, statistical significance, native map FPS or device acceptance. Repeat equivalent non-overlapping windows and retain the private collection evidence separately; never use a copied or overlapping snapshot as independent evidence.

## Repeated favourites tab switching (#160)

For an owner-approved physical profiling session, preserve the installed data and use equivalent synthetic collections on both builds. Hold device, refresh rate, thermal/power conditions, cache state, viewport, theme and font scale fixed. Record APK hashes and exact source SHAs independently.

- Reproduce the prior 0.36.7 scenario: five separate trials, four place/route tab-switch pairs per trial, 650 ms between taps, recording the initial tab and interaction order. Reset frame counters before each trial; capture each intended window immediately afterward. Compare equivalent warm trials independently; cold first-entry measurements belong to a separate scenario.
- Record per-trial frame count, Android-reported janky frames, P50/P95 and PSS. Report pooled jank count/total plus individual trial distributions; do not equate Android-reported jank with the offline deadline proxy.
- Capture a separate Perfetto/FrameTimeline trace to distinguish main-thread composition/layout, image decoding, render-thread work and native map rendering. Use private synthetic fixtures; review traces locally and do not attach raw traces with user data to public artifacts.
- Prioritize a change only when the trace supports the suspected bottleneck. Repeat equivalent trials on the optimized APK; check that tabs, search, sorting, menu actions and accessibility remain correct. Do not claim CPU, memory or visual smoothness improvements from synthetic parser tests alone.

The instrumented favourites UI exposes fixed-name app trace sections (enable app tracing for the tested package in the local trace session):

- `Bee.Favourites.placeSort`, `placeFilter`, `countryGroup`, `routeSort`, `routeFilter`: cached list derivations, only when their remember keys invalidate.
- `Bee.Favourites.routeRowKeys`: route item identity preparation when route rows enter/rebuild.
- `Bee.Favourites.flagDecode`: packaged image decode on cache miss, not cache hits.

All names have the `Bee.Favourites.` prefix; no user names, coordinates, searches or identifiers are embedded. Inspect these synchronous sections alongside actual frame deadlines, main-thread and render-thread slices. They do not measure full Compose recomposition, draw time or presentation; absence of a slice is not proof of zero total UI work. Use a separate trace from the uninstrumented timing scenario when measuring tracing overhead.

The name-sort work-count regression compares the previous per-comparison lowercase operation against a single normalized key per entry. This is a synthetic operation count (not latency, CPU, memory or FPS). Temporary decorated pairs add allocations; validate elapsed time and memory on the device before claiming a net win. The place category and query filter now performs one combined traversal, while keeping stable ordering and the prior matching semantics.
