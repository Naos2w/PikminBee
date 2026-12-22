# PikminBee — DESIGN.md

> Draft 1.0 · 2026-12-22 · for owner visual review, not implemented.
> Product-specific application of Naos Universal UI/UX Design System, not a new token system.
> Installed reference: UAT 0.36.4 / code 1394 / staging `404d07a9936e2ee36ac3b41a69c7920da4424ebc`. Review: [#140](https://github.com/Naos2w/PikminBee/issues/140). [A/B design boards](docs/uiux/AB-0364.md).
> GitHub Issues remain the sole source of requirements, decisions and acceptance. This document is a design contract, not a parallel task ledger.

## 1. Design intent

**Quiet map-first utility.** 地圖是工作空間，控制層應該像輕量工具，而非主角。採用礦石霧藍 Mineral / Regular 的既有設計語言；自然、清楚、留白適度、少裝飾。以一致性、可辨認性和資訊密度為優先，不照搬其他產品的介面。
- 保留既有三個底部入口、全幅地圖、收藏、操作／設定功能、固定簽章與資料相容性。沒有新需求不得新增模式或改變既有動作。
- 一個畫面只有一個最主要的視覺焦點，次要操作集中在語意清楚的入口；不把重要功能藏在純圖示或說明裡。
- 先顯示使用者現在看到或正在做的事，再顯示必要資訊、下一個可選動作。清楚區分選取、草稿、預覽、已提交、錯誤。
- UI 僅反映真實狀態及既有合法測試資訊。不得改造遊戲自動化、反偵測、測試定位機制或健康資料生成與同步。保留 Android 權限、身分核准、健康資料來源及私隱界線。
- Android / LAN Web / Overlay 共用語意和圖示，不強求三種不同尺寸的版面完全相同。

## 2. Color and material

Canonical implementation: `app/src/main/java/com/naos/pikminbee/ui/NaosDesignSystem.kt`; shared Naos Universal theme tokens and material settings remain authoritative. No new theme family and no default change. Existing user settings and palettes persist.

| Role | Mineral light (A) | Mineral dark (A) | Proposed B use |
|---|---|---|---|
| bg | #F1F5F6 | #161D21 | page canvas |
| surface | #FFFFFF | #253238 | groups, sheets |
| ink | #243338 | #EEF4F5 | headings, essential content |
| muted | #778990 | #A7BAC0 | decoration only if contrast insufficient; readable secondary text below |
| accent | #4D737E | #B3CCD4 | selection / primary |
| onAccent | #FFFFFF | #1B3037 | text on primary |
| stroke | #DBE4E7 | #3C5057 | nonessential separators; stronger boundary where needed |
| soft | #E5EDF0 | #32464E | low prominence fill |
| tone | #C3D4D8 | #4C6872 | non-text tint |

B proposed local role `secondaryReadable`: light #586B73 (5.58:1 on white, 5.08:1 on #F1F5F6); dark use existing #A7BAC0 (6.55:1 on #253238). Existing muted light yields 3.64:1 / 3.32:1 respectively; do not use it for essential text. Ratios calculated from sRGB relative luminance, not screenshot measurements. Keep canonical palette unchanged; if a shared token change is desirable, propose upstream separately. Validate other backgrounds (especially composited map glass) and all exposed themes individually. General text >=4.5:1; essential interactive boundaries/icons >=3:1; disabled controls visually distinct, never hide the reason for blocking an action. No status communicated through hue alone.

Regular material is default. Solid or near-solid surfaces for dense text, sheets, privacy/confirmation. Map chrome can use existing bounded translucent rendering only if it passes contrast over light and dark map tiles. Avoid nested blur, wide animated blur, extra render passes or continuous decorative motion; leave attribution visible. No new optical effect without measured benefit.

## 3. Type, geometry and responsive behavior

Use Android system font and Web system fallback stack; no new font download. Respect OS font scaling; no forced shrinking to fit.
| Role | Android sp / line height | Web CSS rem (16px root) | Weight |
|---|---|---|---|
| Page title | 22/28 | 1.375 | 600 |
| Section title | 16/22 | 1 | 600 |
| Main row / body | 14/20 | .875 | 400–500 |
| Action label | 14/20 | .875 | 600 |
| Auxiliary / metadata | 12/18 | .75 | 400 |
| Numeric summary | 20/26 | 1.25 | 600; tabular figures where available |
Critical status and coordinates use body rather than tiny decorative type. Text wraps and row expands if fonts increase. Full accessible names and meaningful labels.

Proposed 4dp spacing scale: 4, 8, 12, 16, 20, 24, 32. Standard page/sheet inset 16dp (12dp compact); section gap 20–24dp; related rows 0–8dp. Use 12dp controls, 16dp group cards, 24dp major sheets, pill only for true segment selection / existing floating nav. Avoid card-in-card, gratuitous large headings, numbering and badges. Android hit targets >=48dp; handles may be visually smaller but must have >=48dp touch area without overlap. Web interactive targets >=44px; visible keyboard focus, no clipped menus. Respect status / navigation / cutout / IME insets. Narrow 320dp and landscape: wrap optional value onto next line instead of reducing hit area. Web wide layout: map flexible, constrained panel; narrow view uses same content order; no horizontal overflow. Overlay: preserve actual usable viewport, compact content, avoid hiding underlying app attribution/controls.

## 4. Component contract

| Element | Behavior / appearance |
|---|---|
| Floating bottom nav | Existing three entries, icon + label, stable order, selected accent fill + explicit semantics; no redundant mode label if already clearly shown. |
| Top map controls | Owner approved (2026-12-22): retain direct coordinate editing in the existing top input row; no additional sheet, dialog, secondary input page or new interaction step. Use an inline field-specific error near the same field; keep editing and confirmation distinct; inactive controls show reason; selected/actual/test data must be clearly labeled according to source. |
| Sheet | Distinct handle, title + context action; closing, collapsing and back are not the same as stopping a session or deleting a draft. Content scrolls; header or required controls stay reachable. |
| Settings row | Leading semantic icon, title, optional state/value, trailing chevron only for navigation; switches for immediate toggle. Group related rows with separators, not one heavy card per row. |
| Segmented selection | selected + unselected states, accessible labels, equal visual weight when possible; wrap rather than clip. |
| List row | Primary label; meaningful metadata aligned, wrap with increased font; row select distinct from overflow/edit/delete. |
| Buttons | Primary filled; secondary tonal/outlined; tertiary text or known icon; unavailable visible and explained; delete/destructive differentiated and explicit confirmation. |
| Dialog | Title/action impact, concrete confirmation label, safe cancel, scope/count for bulk changes; no default destructive action and no promise of Undo unless genuinely implemented. |
| Help | Contextual '?' for details; short action hints, risk, errors, permissions stay visible. |
| Empty/loading/error | Explain actual state, one relevant next step; retry only when supported. Do not present missing data as zero/success. |
| Status | text + icon; connection vs service vs permission vs stale source distinguished. Never label server enabled as client connected. |

Semantic icon mapping: edit=pencil, copy=copy, select/locate=target, bookmark=bookmark, remove=trash, more=ellipsis, navigate=chevron, cancel=x, expand/collapse=chevron, help=circle-help, permission=shield, health=heart-pulse, network=wifi, diagnostic=activity, settings=gear. Map to current glyph library (not necessarily these literal names); cross-platform same action same accessible name. Preserve existing native icons and behavior where already intelligible. No action trigger on UI-only navigation.

## 5. Screen structure and explicit preservation

- Main: top coordinate/context bar; map as canvas; own existing map controls; floating bottom nav. No permanent extra dashboard. Do not obscure map attribution or status bars.
- Route workspace: keep current draft/preview/status panels; identify draft vs preview vs active vs stopped using actual state. Clear/back/close semantic distinction. Existing route options, editing and confirmation remain unchanged; no new execution path.
- Favourites: approved two-line four-field location row (flag, name, local date/time, six-decimal coordinates; more menu outside data fields). Row selection does not execute changes. Keep date format `MM/dd HH:mm`, 24h, year for cross-year; unknown `—/— —:—`. No saved-date display. Keep sorting, search, legacy metadata, GPX and approved operations. Name may ellipsize only if complete accessible text is available; narrow rows may wrap. Counts are explicitly result/total during filtering, no redundant location labels.
- Settings: group general (appearance, provider conditional), defaults (existing quick controls including current saved value), device/connection (overlay, tips/tutorial, Wi-Fi, permissions), data/diagnostics (health, diagnostic, backup entry if approved), about. Frequent controls remain direct where valuable; subpage routing proposed only. No duplicate switches for route-estimate health data, no changed defaults or permission semantics. Preserve return scroll position and existing help.
- Health: real sensor vs existing estimate/manual provenance and legacy history distinct; never sum incorrectly or label as measured. Keep source/read permission/error clear; no health mechanism or authorization changes.
- Diagnostic: source label, last available result, unavailable/unknown, reported vs planned distinction; no adjustment of test provider behavior.
- Network: UI mirrors actual authorization and session lifecycle; offline, expired and revoked distinct. No auto-approval, port exposure, scope change, real-location sharing or session extension. Privacy warning remains.
- Overlay: same semantic glyph/labels, clear collapse vs close vs stopped, optional expanded details only when invoked. No change to actions or background behavior.
- Web: same meaning of selection, saved lists, errors and session state; map-first with responsive controls; no duplicated or broadened data access.
- Backup/import: existing format and metadata retention; clear scope and results; only existing confirmed actions. A backup destination in settings is a proposed discoverability change, not a new feature. Preserve entry in collection until approved.

## 6. Motion and feedback

Existing canonical FAST=160 ms, NORMAL=280 ms, PANEL=420 ms, STAGGER=50 ms. B proposal: 160 ms fade/selection feedback, 280 ms sheet/navigation transition where already supported, up to 420 ms for existing panel expand only if necessary. Motion communicates change of context, never delays interaction, never loops decoratively. Respect reduced animation/system scale; immediate or fade-only fallback. Do not introduce stagger animations on long lists, animate map geometry solely for aesthetics or allocate layers per row. No new animation dependency or actual performance claims from static mockups.

## 7. Evidence and review gate

[AB-0364.md](docs/uiux/AB-0364.md) fixes the A/B design experiment. Existing Issues #141–#150, #18, #26, #160 remain canonical. Do not mark any complete from this document. All proposed B changes need owner visual review; no change to source, app/version, signing, device or data in the design-only PR. Real rendering, functional regression and UAT are separate gates.

- Compare same anonymous fixtures, screen dimensions, theme, font scale, device class and baseline SHA; evaluate first-use comprehension, legibility, visible map area, steps for ordinary non-destructive UI actions, no state ambiguity or clipping. A is current source/screenshot-informed reference; B is a proposed design, not a performance result.
- Test empty, long text, error, permission denied, offline, loading and selected states. Use 320/360/390dp + landscape; Web widths per #18 including 320/360/390/690/740/830/1280/1360/1600px; system scale 100% and 130%/200% where supported. Confirm keyboard/focus/accessibility semantics; actual screen-reader scope follows owner-approved Issue.
- #160 baseline: compare identical build type, ABI, source fixture, device and settings; twenty cold starts / median and P95, frame timing/jank, PSS, CPU, map/overlay state integrity. Any thresholds in experiment are proposed screening gates, not measured improvements. No APK until separate approval.
