import {parseCoordinate} from "/coordinate-format.mjs";
import {installSavedLibrary} from "/saved-library.mjs";
import { BRIGHT_STYLE_URL, samePosition, samePointSequence, currentPosition, createCameraFocus, visibleMapPadding, countryFlagPath, createDestinationTimeBatch, refreshDestinationClocks, routePresentation, appliedSpeedLabel, createRouteArrivalNotice, routeCameraPoint, routeLegGeometry, renderChangedRouteLegs, sessionRenewalPrompt } from "/map-ui-policy.mjs";
const $ = id => document.getElementById(id);
let token = null;
let sessionDeadlineMs = 0;
const browserSessionKey = "pikminbee-lan-session";
let renewingSession = false;
let renewalPromptDismissed = false;
let mode = "TELEPORT";
let settingsOpen = false;
let savedRecords = null;
const initialCenter = {lat: 25.033, lon: 121.5654};
let routeMapPick = null;
let chosen = null; // A map centre is not a user-selected teleport destination.
let current = null;
let latest = null;
let speedEditing = false;
let connected = false;
let remoteLinkHealthy = true;
let refreshing = false;
let routeMutationPending = false, routeStateVersion = 0;
let reverseUndoRevision = null;
let routeDrag = null;
let routeDragFrame = 0;
let map = null, maplibre = null;
let mapStyleReady = false, mapWatchdog = null, mapResizeObserver = null;
let mapLastError = "";
let positionMarker = null, realMarker = null, originMarker = null, selectionMarker = null;
let routeMarkers = [];
let lastStops = null, lastLine = null, lastLegs = null, lastDraft = null, lastStopsRevision = null;
let lastOrderKey = "";
let focusRealWhenReady = false;
const cameraFocus = createCameraFocus();
let routeCameraFollowing = false, lastFollowPoint = null;
function setRouteCameraFollow(enabled) {
  if (routeCameraFollowing !== enabled) {
    routeCameraFollowing = enabled;
    lastFollowPoint = null;
    cameraFocus.clear();
  }
  const button = $("route-follow");
  button.setAttribute("aria-pressed", String(routeCameraFollowing));
  const label = routeCameraFollowing ? "停止跟隨目前位置" : "跟隨目前位置（僅移動地圖）";
  button.title = label;
  button.setAttribute("aria-label", label);
}
function updateRouteCameraControl() {
  const point = routeCameraPoint(latest, connected && remoteLinkHealthy && !settingsOpen && mode === "ROUTE");
  if (!point) setRouteCameraFollow(false);
  $("route-follow").classList.toggle("hidden", !point);
  return point;
}
function renderRouteCameraFollow() {
  const point = updateRouteCameraControl();
  if (!routeCameraFollowing || !point || !map) return;
  if (!lastFollowPoint) {
    cameraFocus.request(point, 15);
    if (flushMapFocus()) lastFollowPoint = {...point};
  } else if (point.lat !== lastFollowPoint.lat || point.lon !== lastFollowPoint.lon) {
    // Camera only; keep the user's zoom and the existing safe map padding.
    map.jumpTo({center:[point.lon,point.lat]});
    lastFollowPoint = {...point};
  }
}
$("route-follow").addEventListener("click", () => {
  if (!updateRouteCameraControl()) return;
  setRouteCameraFollow(!routeCameraFollowing);
  renderRouteCameraFollow();
});
let teleportBusy = false, pendingTeleportConfirmation = null;
let mapContextSelection = null;
const mapContextActions = [
  ["primary","map-context-action"], ["view","map-context-view"],
  ["origin","map-context-origin"], ["copy","map-context-copy"], ["save","map-context-save"]
];
const routeArrivalNotice = createRouteArrivalNotice();
function hideRouteArrivalNotice() { $("route-arrival-notice").classList.add("hidden"); }
function resetRouteArrivalNotice() {
  routeArrivalNotice.reset();
  hideRouteArrivalNotice();
}
function renderRouteArrivalNotice(state) {
  const action = routeArrivalNotice.observe(state);
  if (action === "hide") hideRouteArrivalNotice();
  if (action === "show") $("route-arrival-notice").classList.remove("hidden");
  $("route-arrival-detail").textContent = "手機已確認抵達終點";
}
$("route-arrival-dismiss").addEventListener("click", hideRouteArrivalNotice);
let brightDarkPalette = null, originalBrightPaint = new Map();
const loops = {ROUTE: false};
const setMessage = value => { $("message").textContent = value; };
const setPairMessage = value => { $("pairmessage").textContent = value; };
const offlineNotice = "連線恢復後可在原分頁繼續。關閉分頁或授權失效後，請重新配對。";
const pause = ms => new Promise(resolve => setTimeout(resolve, ms));
function showConnection(label, online = false) {
  const status = $("connection");
  if (status.textContent !== label) status.textContent = label;
  status.parentElement.classList.toggle("is-online", online);
}

function saveBrowserSession() {
  // Scope the existing phone-approved token to this browser tab and origin.
  try {
    if (token && sessionDeadlineMs > Date.now()) {
      sessionStorage.setItem(browserSessionKey, JSON.stringify({token, deadline:sessionDeadlineMs}));
    } else sessionStorage.removeItem(browserSessionKey);
  } catch (_) { /* Pairing still works when browser storage is unavailable. */ }
}

function revealPairedControls() {
  document.body.classList.add("remote-active");
  applyResponsiveLayout();
  $("pin").value = "";
  $("pairbox").style.display = "none";
  $("controls").classList.add("is-visible");
}

function restoreBrowserSession() {
  let saved;
  try { saved = JSON.parse(sessionStorage.getItem(browserSessionKey)); } catch (_) { return; }
  if (typeof saved?.token !== "string" || !saved.token ||
      !Number.isFinite(saved.deadline) || saved.deadline <= Date.now()) {
    saveBrowserSession();
    return;
  }
  token = saved.token;
  sessionDeadlineMs = saved.deadline;
  connected = true;
  remoteLinkHealthy = false;
  $("connect").disabled = true;
  showConnection("正在恢復連線");
  setPairMessage("正在確認手機上的配對授權…");
  void refresh();
}

function endBrowserSession(label, message) {
  token = null; connected = false; remoteLinkHealthy = false;
  closeSavedLibrary();
  if ($("saved-dialog").open) $("saved-dialog").close();
  savedRecords = null;
  renderSaved();
  reverseUndoRevision = null;
  setRouteCameraFollow(false);
  updateRouteCameraControl();
  resetRouteArrivalNotice();
  closeMapContextMenu();
  sessionDeadlineMs = 0;
  saveBrowserSession();
  renewalPromptDismissed = false;
  latest = null; // Clear in-memory physical location when authorization ends.
  current = null;
  cameraFocus.clear();
  pendingTeleportConfirmation = null;
  focusRealWhenReady = false;
  $("app-version").textContent = "版本待確認";
  updateSessionExpiry();
  updateCompactWalkControls();
  document.body.classList.remove("remote-active");
  $("controls").classList.remove("is-visible");
  $("pairbox").style.display = "block";
  $("connect").disabled = false;
  showConnection(label);
  setPairMessage(message);
  renderMap();
}

function updateSessionExpiry() {
  const visible = !!token;
  $("session-panel").classList.toggle("hidden", !visible);
  if (!visible) {
    $("renewal-notice").classList.add("hidden");
    return;
  }
  const remaining = Math.max(0, Math.ceil((sessionDeadlineMs - Date.now()) / 1000));
  if (sessionDeadlineMs > 0 && remaining === 0) {
    endBrowserSession("已到期 · 重新配對", "控制授權時間已到，請從手機取得配對碼。");
    return;
  }
  const hours = String(Math.floor(remaining / 3600)).padStart(2, "0");
  const minutes = String(Math.floor(remaining % 3600 / 60)).padStart(2, "0");
  const seconds = String(remaining % 60).padStart(2, "0");
  $("session-expiry").textContent = remaining === 0
    ? "授權已到期"
    : (remaining <= 600 ? "快到期 " : "剩餘 ") + hours + ":" + minutes + ":" + seconds;
  $("session-expiry").title = remaining === 0
    ? "控制授權時間已到，請重新配對"
    : remaining <= 600 ? "控制授權即將到期，請在手機核准續期" : "控制授權剩餘時間";
  $("session-panel").classList.toggle("is-urgent", remaining <= 600);
  $("session-renew").disabled = renewingSession || !remoteLinkHealthy || remaining <= 0;
  $("session-renew").textContent = renewingSession
    ? "等待核准…" : "續期";
  $("session-renew").title = "從手機核准延長 2 小時";
  const renewal = sessionRenewalPrompt(remaining, renewalPromptDismissed, renewingSession, remoteLinkHealthy);
  $("renewal-notice").classList.toggle("hidden", !renewal.visible);
  $("renewal-confirm").disabled = !renewal.canRequest;
  $("renewal-decline").disabled = renewingSession;
  $("renewal-confirm").textContent = renewingSession ? "待手機核准…" : "申請延長";
  $("renewal-countdown").textContent = renewingSession
    ? "已送出續期要求，請在手機確認；原授權到期後仍會失效。"
    : "剩餘 " + minutes + ":" + seconds + "，是否申請延長 2 小時？" +
      (remoteLinkHealthy ? "" : "（暫時離線，待網路恢復再申請。）");
}
$("renewal-confirm").addEventListener("click", () => $("session-renew").click());
$("renewal-decline").addEventListener("click", () => {
  renewalPromptDismissed = true;
  updateSessionExpiry();
});

async function call(path, method = "GET", body = null, useToken = true, binary = false) {
  const headers = {};
  const requestToken = useToken ? token : null;
  if (method === "POST") headers["Content-Type"] = "application/json";
  if (useToken && requestToken) headers["X-PikminBee-Token"] = requestToken;
  let response;
  try {
    response = await fetch(path, {
      method, headers, body: body == null ? undefined : JSON.stringify(body),
      credentials: "omit", cache: "no-store", redirect: "error"
    });
  } catch (_) { throw Error("無法連接手機，請確認私人 Wi-Fi 與網頁控制服務"); }
  if (response.ok && binary) return response.blob();
  const data = await response.json().catch(() => ({}));
  if (response.status === 401 && useToken) {
    // An old in-flight poll may finish after a phone-approved token rotation.
    // Never tear down the newer session because an older token was rejected.
    if (requestToken !== token || (renewingSession && path === "/api/state"))
      throw Error("等待續期完成，忽略舊狀態");
    endBrowserSession("請重新配對", "目前配對已失效，請從手機重新取得配對碼。");
    throw Error("配對已失效");
  }
  if (!response.ok) throw Object.assign(Error(data.error || "手機拒絕這項操作"), {status: response.status});
  return data;
}

$("connect").addEventListener("click", async () => {
  $("connect").disabled = true;
  try {
    const pin = $("pin").value.trim();
    if (!/^\d{6}$/.test(pin)) throw Error("請輸入手機上的六位數配對碼");
    const platform = navigator.userAgentData?.platform || navigator.platform || "Browser";
    const paired = await call("/api/pair", "POST", {
      pin, deviceName: platform.slice(0, 32)
    }, false);
    if (!paired.pendingId) throw Error("無法建立手機配對要求");
    showConnection("待核准");
    setPairMessage("手機已收到要求，請在 PikminBee 點選「核准」…");
    let approved;
    for (let i = 0; i < 42; i++) {
      await pause(2000);
      const response = await fetch("/api/pair/status", {
        headers: {"X-PikminBee-Pending": paired.pendingId},
        cache:"no-store", credentials:"omit", redirect:"error"
      });
      const answer = await response.json();
      if (response.status === 401 || response.status === 403) {
        throw Error(answer.error || "手機拒絕配對或配對已過期");
      }
      if (!response.ok) throw Error(answer.error || "無法讀取配對狀態");
      if (answer.token) { approved = answer; break; }
    }
    if (!approved?.token) throw Error("等待手機核准逾時");
    token = approved.token; connected = true; remoteLinkHealthy = false;
    setRouteCameraFollow(false);
    resetRouteArrivalNotice();
    renewalPromptDismissed = false;
    sessionDeadlineMs = Date.now() + Math.max(0, approved.expiresInSeconds || 0) * 1000;
    updateSessionExpiry();
    saveBrowserSession();
    revealPairedControls();
    showConnection("已核准 · 等待瀏覽器");
    updateStatus();
    await refresh();
    await initialiseMap();
  } catch (error) {
    if (!token && $("connection").textContent === "待核准") showConnection("等待配對");
    setPairMessage(error.message || "無法建立連線");
  } finally { $("connect").disabled = false; }
});
$("pin").addEventListener("keydown", event => {
  if (event.key === "Enter") $("connect").click();
});

$("session-renew").addEventListener("click", async () => {
  if (!token || renewingSession || !remoteLinkHealthy || sessionDeadlineMs <= Date.now()) return;
  renewingSession = true;
  updateSessionExpiry();
  try {
    const requestedToken = token;
    const pending = await call("/api/session/renew", "POST", {});
    if (!pending.pendingId) throw Error("無法建立續期要求");
    setMessage("續期要求已送往手機，請在 PikminBee 設定中點「核准續期」");
    for (let attempt = 0; attempt < 42; attempt++) {
      await pause(2000);
      if (token !== requestedToken) throw Error("工作階段已更換，請重新確認");
      const result = await call("/api/session/renew/status", "POST",
        {pendingId:pending.pendingId});
      if (token !== requestedToken) return;
      if (!result.token) continue;
      token = result.token;
      setRouteCameraFollow(false);
      // Same explicitly reapproved browser: keep the arrival event de-duplication state.
      renewalPromptDismissed = false;
      sessionDeadlineMs = Date.now() + Math.max(0, result.expiresInSeconds || 0) * 1000;
      saveBrowserSession();
      // A renewed token must not inherit the previous precise GPS sharing grant.
      latest = null;
      current = null;
      updateRouteCameraControl();
      cameraFocus.clear();
      pendingTeleportConfirmation = null;
      focusRealWhenReady = false;
      connected = true;
      remoteLinkHealthy = false;
      updateCompactWalkControls();
      document.body.classList.add("remote-active");
      $("pairbox").style.display = "none";
      $("controls").classList.add("is-visible");
      showConnection("已核准 · 等待瀏覽器");
      updateStatus();
      renderMap();
      updateSessionExpiry();
      await refresh();
      setMessage("手機已核准續期，控制權限再延長 2 小時；真實 GPS 分享需重新授權");
      return;
    }
    throw Error("手機核准逾時，請重新要求續期");
  } catch (error) {
    setMessage(error.message || "續期失敗，請使用原工作階段或重新配對");
  } finally {
    renewingSession = false;
    updateSessionExpiry();
  }
});

function showCoordinate(point) {
  if (!Number.isFinite(point?.lat) || !Number.isFinite(point?.lon)) return;
  routeMapPick = null;
  chosen = point;
  updateMapPickAction();
  $("coordinate").value = point.lat.toFixed(6) + ", " + point.lon.toFixed(6);
  updateClearCoordinate();
  $("selected").textContent = "地圖選取草稿（不會自動瞬移） · " +
    point.lat.toFixed(6) + ", " + point.lon.toFixed(6);
  updateExternalMapLink(point);
}
function updateClearCoordinate() {
  $("clear-coordinate").disabled = !chosen && !$("coordinate").value;
}
$("coordinate").addEventListener("input", updateClearCoordinate);
$("clear-coordinate").addEventListener("click", () => {
  chosen = null;
  routeMapPick = null;
  $("coordinate").value = "";
  $("selected").textContent = "尚未選取位置 · 點地圖或輸入座標";
  $("coordinate").focus();
  updateClearCoordinate();
  updateMapPickAction();
  updateExternalMapLink();
  renderMap();
});
function updateExternalMapLink(point = chosen || latest?.position || initialCenter) {
  const lat = Math.max(-85, Math.min(85, Number.isFinite(point?.lat) ? point.lat : initialCenter.lat));
  const lon = Math.max(-180, Math.min(180, Number.isFinite(point?.lon) ? point.lon : initialCenter.lon));
  $("external-map").href = "https://www.openstreetmap.org/#map=15/" +
    lat.toFixed(5) + "/" + lon.toFixed(5);
}
updateExternalMapLink();

function readCoordinate() {
  const point = parseCoordinate($("coordinate").value);
  if (!point) throw Error("經緯度格式或範圍無效（支援 DD、DMS、DDM）");
  showCoordinate(point);
  renderMap();
  return point;
}

function closeMapContextMenu() {
  mapContextSelection = null;
  $("map-context-menu").classList.add("hidden");
}
function contextActionTarget(selection, action = "primary") {
  if (!selection || selection.mode !== mode || settingsOpen ||
      !token || token !== selection.session || !connected || !remoteLinkHealthy ||
      !latest || Date.now() >= sessionDeadlineMs) return null;
  if (action === "copy") return $("map-context-copy");
  if (action === "save") return $("map-context-save");
  if (routeEditingBusy()) return null;
  if (mode === "ROUTE") {
    if (selection.revision !== latest.routeRevision || !Number.isSafeInteger(selection.revision)) return null;
    if (action === "view") return $("map-context-view");
    if (action === "origin") return $("set-origin").disabled ? null : $("set-origin");
    return $("add").disabled ? null : $("add");
  }
  // Camera inspection is independent of permission to change device position.
  if (action === "view" && mode === "TELEPORT") return $("map-context-view");
  if (action === "primary" && mode === "TELEPORT" && latest.mockPermissionReady && !$("teleport").disabled)
    return $("teleport");
  return null;
}
function availableContextActions(selection) {
  return mapContextActions.filter(([action]) => contextActionTarget(selection, action));
}
function updateMapContextMenu() {
  if (!mapContextSelection) return;
  const actions = availableContextActions(mapContextSelection);
  if (!actions.length) { closeMapContextMenu(); return; }
  for (const [action,id] of mapContextActions)
    $(id).classList.toggle("hidden", !actions.some(([available]) => available === action));
}
function openMapContextMenu(event) {
  const original = event.originalEvent;
  if (!original || original.button !== 2 || settingsOpen ||
      original.target?.closest?.(".maplibregl-control-container, .maplibregl-popup")) return;
  original.preventDefault();
  closeMapContextMenu();
  const point = parseCoordinate(event.lngLat.lat + ", " + event.lngLat.wrap().lng);
  if (!point) return;
  const selection = {point, mode, session:token, revision:latest?.routeRevision};
  const actions = availableContextActions(selection);
  if (!actions.length) return;
  mapContextSelection = selection;
  updateMapContextMenu();
  const menu = $("map-context-menu");
  $("map-context-coordinate").textContent = point.lat.toFixed(6) + ", " + point.lon.toFixed(6);
  $("map-context-label").textContent = mode === "ROUTE" ? "加入路點" : "瞬移至此";
  $("map-context-icon").setAttribute("d", mode === "ROUTE" ?
    "M12 5v14M5 12h14" : "m3 11 19-9-9 19-2-8Z");
  menu.style.left = "8px";
  menu.style.top = "8px";
  menu.classList.remove("hidden");
  const rect = menu.getBoundingClientRect();
  menu.style.left = Math.max(8, Math.min(original.clientX, window.innerWidth - rect.width - 8)) + "px";
  menu.style.top = Math.max(8, Math.min(original.clientY, window.innerHeight - rect.height - 8)) + "px";
  $(actions[0][1]).focus({preventScroll:true});
}
$("map-context-copy").addEventListener("click", async () => {
  const selection = mapContextSelection;
  const valid = contextActionTarget(selection, "copy");
  closeMapContextMenu();
  if (!valid) return;
  const {lat,lon} = selection.point;
  if (await copyCoordinate(lat.toFixed(6) + ", " + lon.toFixed(6), document.body))
    setMessage("已複製座標");
});
$("map-context-save").addEventListener("click", () => {
  const selection = mapContextSelection;
  const valid = contextActionTarget(selection, "save");
  closeMapContextMenu();
  if (!valid) return;
  openSavedPlaces();
  const {lat,lon}=selection.point;
  void savePlace({lat:Number(lat.toFixed(6)),lon:Number(lon.toFixed(6))});
});
$("map-context-action").addEventListener("click", () => {
  const selection = mapContextSelection;
  const target = contextActionTarget(selection);
  closeMapContextMenu();
  if (!target) return;
  showCoordinate(selection.point);
  renderMap();
  // Reuse the existing explicit confirmation/permission or revision-checked
  // route editor. Opening the menu never changes coordinates or sends a command.
  target.click();
});
$("map-context-view").addEventListener("click", () => {
  const selection = mapContextSelection;
  const valid = contextActionTarget(selection, "view");
  closeMapContextMenu();
  if (valid) focusMapPosition(selection.point, 16);
});
$("map-context-origin").addEventListener("click", async () => {
  const selection = mapContextSelection;
  const valid = contextActionTarget(selection, "origin");
  closeMapContextMenu();
  if (!valid) return;
  if (!confirm("將此位置設為路線起點？舊預覽會清除，不會移動 GPS。")) return;
  if (!contextActionTarget(selection, "origin")) return;
  showCoordinate(selection.point);
  const point = readCoordinate();
  if (await act("/api/origin", {...point,expectedRevision:selection.revision}))
    focusMapPosition(point, 16);
});
document.addEventListener("pointerdown", event => {
  if (!$("map-context-menu").contains(event.target)) closeMapContextMenu();
});
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && mapContextSelection) {
    event.preventDefault();
    closeMapContextMenu();
    map?.getCanvas().focus({preventScroll:true});
  }
});
window.addEventListener("resize", closeMapContextMenu, {passive:true});
window.addEventListener("blur", closeMapContextMenu);

function updateModeView() {
  closeMapContextMenu();
  updateMapPickAction();
  document.body.dataset.mode = settingsOpen ? "settings" : mode.toLowerCase();
  for (const [id,value] of [
    ["mode-teleport","TELEPORT"],["mode-route","ROUTE"]
  ]) {
    const tab = $(id);
    const active = !settingsOpen && mode === value;
    tab.classList.toggle("mode-active", active);
    tab.setAttribute("aria-pressed", active ? "true" : "false");
  }
  $("mode-settings").classList.toggle("mode-active", settingsOpen);
  $("mode-settings").setAttribute("aria-pressed", settingsOpen ? "true" : "false");
  $("location-panel").classList.toggle("hidden", settingsOpen);
  $("teleport-panel").classList.toggle("hidden", settingsOpen || mode !== "TELEPORT");
  $("route-panel").classList.toggle("hidden", settingsOpen || mode !== "ROUTE");
  $("web-settings").classList.toggle("hidden", !settingsOpen);
  $("mode-panel-title").textContent = settingsOpen ? "設定" :
    ({TELEPORT:"瞬移",ROUTE:"路線"}[mode] || "瞬移");
}
// V2: the actual map canvas fills the viewport; these controls only change
// overlays, not the map's view, GPS provider or current route.
let sheetState = "collapsed";
let sideOpen = false;
let sideUserOverride = false;
let lastDevice = "";
function deviceKind() {
  // Use the design-approved 690×920 portrait tablet layout without
  // forcing ordinary narrower handsets (or short 700px phones) into a drawer.
  const w = window.innerWidth, h = window.innerHeight;
  if ((w <= 600 && h >= w) || (w <= 760 && h <= 800 && h > w) || w <= 480) return "mobile";
  // Short landscape screens use the compact floating side panel, not a sheet.
  if (w <= 1060) return "tablet";
  return "desktop";
}
function setSheetState(next) {
  if (!["collapsed","half","expanded"].includes(next)) return;
  sheetState = next;
  $("control-panel").dataset.sheet = next;
  $("sheet-handle").setAttribute("aria-expanded", String(next !== "collapsed"));
  $("sheet-summary").textContent = (settingsOpen ? "設定" :
    ({TELEPORT:"瞬移",ROUTE:"路線"}[mode] || "瞬移")) +
    (next === "collapsed" ? " · 向上展開" : " · 向下收合");
  updateCompactWalkControls();
  // A sheet is an overlay. It must not resize or pan the existing map.
  requestAnimationFrame(flushMapFocus);
}
function setSidePanel(open, userAction = false) {
  sideOpen = !!open;
  if (userAction) sideUserOverride = true;
  $("control-panel").dataset.panel = sideOpen ? "open" : "closed";
  $("panel-toggle").setAttribute("aria-expanded", String(sideOpen));
  $("panel-toggle").textContent = sideOpen ? "❯" : "❮";
  $("panel-toggle").title = sideOpen ? "收合控制面板" : "展開控制面板";
  // Do not reposition the map or the tools when opening/closing the panel.
  requestAnimationFrame(flushMapFocus);
}
function applyResponsiveLayout() {
  const kind = deviceKind();
  document.body.dataset.device = kind;
  // Respect a deliberate user override even when a tablet is rotated.
  if (kind !== lastDevice) {
    if (kind === "mobile") setSheetState("collapsed");
    else if (!sideUserOverride) setSidePanel(false);
  }
  lastDevice = kind;
  requestAnimationFrame(() => { map?.resize(); flushMapFocus(); });
}
function selectMode(next, userAction = true) {
  if (!["TELEPORT","ROUTE"].includes(next)) return;
  const wasCurrent = !settingsOpen && mode === next;
  if (mode !== next) routeMapPick = null;
  mode = next;
  settingsOpen = false;
  updateModeView();
  if (mode === "ROUTE") $("loop").value = String(loops.ROUTE);
  $("confirm-snap").checked = false;
  updateRouteControls();
  renderMap();
  if (userAction) {
    if (deviceKind() === "mobile") {
      setSheetState(wasCurrent && sheetState !== "collapsed" ? "collapsed" : "half");
    } else setSidePanel(!(wasCurrent && sideOpen), true);
  }
}
for (const [id,value] of [
  ["mode-teleport","TELEPORT"],["mode-route","ROUTE"]
]) $(id).addEventListener("click", () => selectMode(value));
$("mode-settings").addEventListener("click", () => {
  const wasCurrent = settingsOpen;
  settingsOpen = !settingsOpen;
  updateRouteCameraControl();
  updateModeView();
  if (deviceKind() === "mobile") {
    setSheetState(wasCurrent && sheetState !== "collapsed" ? "collapsed" : "half");
  } else setSidePanel(!(wasCurrent && sideOpen), true);
});
$("web-settings-close").addEventListener("click", () => {
  settingsOpen = false;
  updateRouteCameraControl();
  updateModeView();
  if (deviceKind() === "mobile") setSheetState("collapsed");
});
$("mode-help").addEventListener("click",()=>{
  $("mode-help-heading").textContent=settingsOpen?"設定說明":mode==="ROUTE"?"路線操作說明":"瞬移操作說明";
  $("mode-help-body").textContent=settingsOpen?"外觀設定只套用到目前瀏覽器。手機專屬設定在 Android App 管理；真實位置需手機明確同意，快照有效 30 分鐘。Wi-Fi 僅限可信私人網路，HTTP 未加密。":mode==="ROUTE"?"選取起點及路點，按加入、規劃並確認道路，再開始。最多 "+routeLimit(false)+" 點，循環 "+routeLimit(true)+" 點；行走中路點唯讀。按住路點左側手柄拖移；點座標查看、右側刪除；地圖路點可重新選擇。":"地圖選點或貼上 DD、DMS、DDM 座標。選點只改變選取位置，確認後才瞬移；恢復真實 GPS 會停止模擬。";
  $("mode-help-dialog").showModal();
});
$("close-mode-help").addEventListener("click",()=>$("mode-help-dialog").close());
$("panel-toggle").addEventListener("click", () => setSidePanel(!sideOpen, true));
let ignoreNextHandleClick = false, handlePointerY = null;
$("sheet-handle").addEventListener("pointerdown", event => {
  handlePointerY = event.clientY;
  $("sheet-handle").setPointerCapture?.(event.pointerId);
});
$("sheet-handle").addEventListener("pointerup", event => {
  if (handlePointerY == null) return;
  const dy = event.clientY - handlePointerY;
  handlePointerY = null;
  if (Math.abs(dy) < 32) return;
  ignoreNextHandleClick = true;
  if (dy < 0) setSheetState(sheetState === "collapsed" ? "half" : "expanded");
  else setSheetState(sheetState === "expanded" ? "half" : "collapsed");
});
$("sheet-handle").addEventListener("click", () => {
  if (ignoreNextHandleClick) { ignoreNextHandleClick = false; return; }
  setSheetState(sheetState === "collapsed" ? "half" : "collapsed");
});
window.addEventListener("resize", applyResponsiveLayout, {passive:true});
selectMode("TELEPORT", false);
applyResponsiveLayout();
// Horizontal swipe switches only Teleport and Route, never Settings or the map.
const swipeArea = $("mode-content");
const modeOrder = ["TELEPORT", "ROUTE"];
let swipeStart = null;
swipeArea.addEventListener("touchstart", event => {
  swipeStart = null;
  if (event.touches.length !== 1 ||
      event.target.closest("button, input, select, textarea, a, summary, label")) return;
  swipeStart = {x:event.touches[0].clientX,y:event.touches[0].clientY};
}, {passive:true});
swipeArea.addEventListener("touchend", event => {
  const start = swipeStart;
  swipeStart = null;
  if (!start || event.changedTouches.length !== 1) return;
  const dx = event.changedTouches[0].clientX - start.x;
  const dy = event.changedTouches[0].clientY - start.y;
  if (Math.abs(dx) < 72 || Math.abs(dx) <= Math.abs(dy) * 1.4) return;
  const index = modeOrder.indexOf(mode);
  const next = index + (dx < 0 ? 1 : -1);
  if (next >= 0 && next < modeOrder.length) selectMode(modeOrder[next]);
}, {passive:true});
$("loop").addEventListener("change", async () => {
  if (mode !== "ROUTE") return;
  const loop = $("loop").value === "true";
  $("confirm-snap").checked = false;
  if (!await act("/api/route/options",{loop,expectedRevision:latest?.routeRevision}))
    $("loop").value = String(loops.ROUTE);
  else loops.ROUTE = typeof latest?.routeLoop === "boolean" ? latest.routeLoop : loop;
  $("loop").value = String(loops.ROUTE);
  updateRouteControls();
  renderMap();
});
$("confirm-snap").addEventListener("change", updateRouteControls);

function flushMapFocus() {
  try {
    // No layout work during polling/overlay toggles unless a focus is pending.
    // Use exact rendered overlay bounds, not guessed sidebar widths.
    return cameraFocus.flush(map, viewport => {
      const elements = document.querySelectorAll(
        ".head,.tabs,#control-panel,#map-locations,#map-locations[open] .location-details," +
        "#show-saved,#map-status,.map-quick-tools,#compact-walk-controls,#message:not(:empty)," +
        ".maplibregl-ctrl-bottom-right,#map-warning:not(.hidden)"
      );
      const overlays = [...elements].filter(el=>getComputedStyle(el).display!=="none")
        .map(el=>el.getBoundingClientRect()).filter(r=>r.width>0 && r.height>0);
      return visibleMapPadding(viewport, overlays);
    });
  } catch (_) { return false; }
}
function focusMapPosition(point, zoom = 15, collapse = true) {
  if (!point || !Number.isFinite(point.lat) || !Number.isFinite(point.lon)) return false;
  setRouteCameraFollow(false);
  // Keep the full map canvas. Collapse the mobile sheet on explicit focus,
  // and use the unobstructed region of that canvas for camera centring.
  $("map-locations").open = false;
  if (collapse && deviceKind() === "mobile") setSheetState("collapsed");
  cameraFocus.request(point, zoom);
  return flushMapFocus();
}
function reconcileTeleport(state) {
  const expected = pendingTeleportConfirmation;
  if (!expected) return;
  if (expected.session !== token) {
    pendingTeleportConfirmation = null;
    return;
  }
  if (state?.mockActive && samePosition(state.position,expected.point,8)) {
    pendingTeleportConfirmation = null;
    setMessage("已確認手機瞬移至目標位置");
  } else if (Date.now() >= expected.deadline) {
    pendingTeleportConfirmation = null;
    setMessage("地圖已移至目標，但手機尚未確認定位變更；請檢查手機狀態");
  }
}
async function act(path, body, note = "") {
  const editsRoute = path.startsWith("/api/points/") ||
    ["/api/origin", "/api/saved/load", "/api/route/options", "/api/route/preview", "/api/route/cancel-preview"].includes(path);
  if (editsRoute) {
    if (routeMutationPending) return false;
    routeMutationPending = true;
    routeStateVersion++;
    // Clear the stale preview immediately; do not let a pre-edit poll restore it.
    if (latest) latest = {...latest, previews:path === "/api/route/cancel-preview" ? latest.previews : {}, planning:true};
    $("confirm-snap").checked = false;
    updateRouteControls();
    renderMap();
  }
  try {
    const reply = await call(path, "POST", body);
    setMessage(reply.message || note || "指令已送出");
    if (!editsRoute) await refresh();
    return true;
  } catch (error) {
    if ((error.message || "").includes("無法連接手機")) {
      remoteLinkHealthy = false;
      updateCompactWalkControls();
    }
    setMessage(error.message || "手機無法完成操作");
    return false;
  } finally {
    if (editsRoute) {
      routeMutationPending = false;
      await refresh();
    }
  }
}
$("teleport").addEventListener("click", async () => {
  if (teleportBusy) return;
  teleportBusy = true;
  $("teleport").disabled = true;
  try {
    if (latest?.phase === "MOVING" || latest?.phase === "PAUSED") {
      if (!confirm("目前路線尚未停止，先停止行走才能瞬移。")) return;
      if (!await act("/api/control",{action:"stop"})) return;
      // Android applies Stop asynchronously. Do not send teleport while the
      // route service still reports MOVING/PAUSED (the server will reject it).
      for (let attempt = 0; attempt < 10 &&
          ["MOVING","PAUSED"].includes(latest?.phase); attempt++) {
        await pause(300);
        await refresh();
      }
      if (["MOVING","PAUSED"].includes(latest?.phase)) {
        setMessage("路線尚未停止，請確認停止後再瞬移");
        return;
      }
    }
    if (!confirm("確定將手機模擬位置瞬移到所選座標？")) return;
    const destination = readCoordinate();
    const session = token;
    // Do not use act() here: it awaits a state refresh after HTTP acceptance.
    // Move the camera synchronously after the accepted command, not after polling.
    await call("/api/teleport","POST",destination);
    if (!token || token !== session) return;
    pendingTeleportConfirmation = {point:destination,session,deadline:Date.now()+15000};
    const acceptedAt = performance.now();
    setMessage("瞬移指令已接受；等待手機確認 GPS 位置");
    if (focusMapPosition(destination,15)) {
      // Local-only performance measurements, not analytics or telemetry.
      performance.clearMeasures("pikminbee-teleport-camera");
      performance.measure("pikminbee-teleport-camera",{start:acceptedAt,end:performance.now()});
      requestAnimationFrame(() => {
        performance.clearMeasures("pikminbee-teleport-camera-frame");
        performance.measure("pikminbee-teleport-camera-frame",{start:acceptedAt,end:performance.now()});
      });
    }
    void refresh();
  } catch (error) {
    if ((error.message || "").includes("無法連接手機")) {
      remoteLinkHealthy = false;
      updateCompactWalkControls();
    }
    setMessage(error.message || "瞬移指令失敗");
  } finally {
    teleportBusy = false;
    updateRouteControls();
  }
});
$("set-origin").addEventListener("click", async () => {
  try { await act("/api/origin", {...readCoordinate(),expectedRevision:latest?.routeRevision}); }
  catch (error) { setMessage(error.message); }
});
function updateMapPickAction() {
  const visible = routeMapPick && mode === "ROUTE" && !settingsOpen && connected && remoteLinkHealthy &&
    !$("add").disabled && !latest?.routeStops?.some(point => samePosition(point, routeMapPick, 1));
  $("add-map-selection").classList.toggle("hidden", !visible);
}
$("add-map-selection").addEventListener("click", async () => {
  const point = routeMapPick;
  if (!point || $("add").disabled || !remoteLinkHealthy) return;
  const added = await act("/api/points/add", {mode, ...point, expectedRevision: latest?.routeRevision});
  if (added && routeMapPick === point) routeMapPick = null;
  updateMapPickAction();
});
$("add").addEventListener("click", async () => {
  try { await act("/api/points/add", {mode,...readCoordinate(),expectedRevision:latest?.routeRevision}); }
  catch (error) { setMessage(error.message); }
});
$("undo").addEventListener("click", () => act("/api/points/undo",{mode,expectedRevision:latest?.routeRevision}));
$("clear").addEventListener("click", async () => {
  const expectedRevision=latest?.routeRevision;
  if (confirm("要清除全部路點嗎？此操作不會移動 GPS。"))
    await act("/api/points/clear",{mode,expectedRevision});
});
function showSpeedFields() {
  const choice = $("speed").value;
  $("speed-extra").classList.toggle("hidden", !["FIXED","RANGE"].includes(choice));
  $("speed-fixed-wrap").classList.toggle("hidden", choice !== "FIXED");
  $("speed-range-wrap").classList.toggle("hidden", choice !== "RANGE");
  $("make-speed-default").disabled = choice === "RANGE";
}
function speedPayload() {
  const selected = $("speed").value;
  if (["WALK","FAST","BIKE"].includes(selected))
    return {speedMode:"PRESET",speedPreset:selected};
  const finite = text => {
    const raw = text.trim();
    const value = Number(raw);
    if (!raw || !Number.isFinite(value) || value < 0.8 || value > 20)
      throw Error("速度必須介於 0.8–20 km/h");
    return value;
  };
  if (selected === "FIXED")
    return {speedMode:"FIXED",speedKmh:finite($("speed-fixed").value)};
  if (selected === "RANGE") {
    const min = finite($("speed-min").value), max = finite($("speed-max").value);
    if (min >= max) throw Error("區間最低速度必須小於最高速度");
    return {speedMode:"RANGE",speedMinKmh:min,speedMaxKmh:max};
  }
  throw Error("請選擇有效速度");
}
$("speed").addEventListener("change", async () => {
  showSpeedFields();
  if (!["WALK","FAST","BIKE"].includes($("speed").value)) {
    speedEditing = true; return;
  }
  speedEditing = false;
  await act("/api/speed",speedPayload());
});
for (const id of ["speed-fixed","speed-min","speed-max"])
  $(id).addEventListener("input", () => {speedEditing = true;});
$("apply-speed").addEventListener("click", async () => {
  try {
    const payload = speedPayload();
    if (await act("/api/speed", payload)) speedEditing = false;
  } catch (error) { setMessage(error.message); }
});
$("make-speed-default").addEventListener("click", () => {
  try {
    const profile = speedPayload();
    if (profile.speedMode !== "RANGE") act("/api/speed/default", profile);
  } catch (error) { setMessage(error.message); }
});
$("plan").addEventListener("click", async () => {
  $("confirm-snap").checked = false;
  $("plan").disabled = true;
  try {
    await act("/api/route/preview",{mode,loop:$("loop").value === "true"});
  } finally { updateRouteControls(); }
});
$("cancel-plan").addEventListener("click", () => act("/api/route/cancel-preview",{}));
$("start").addEventListener("click", async () => {
  const prepared = routePresentation(latest, mode, $("loop").value === "true").prepared;
  if (!prepared?.id || prepared.canStart === false) { setMessage("請先預覽路線，再按開始"); return; }
  if (prepared.loop !== ($("loop").value === "true")) {
    setMessage("循環設定已改變，請重新規劃"); return;
  }
  if (prepared.maxSnapMetres > 40 && !$("confirm-snap").checked) {
    setMessage("請先確認道路吸附位置"); return;
  }
  if (!confirm("已確認路線預覽。現在開始從手機模擬行走？")) return;
  let selectedSpeed;
  try { selectedSpeed = speedPayload(); }
  catch (error) { setMessage(error.message); return; }
  $("start").disabled = true;
  const accepted = await act("/api/route/start",{
    mode, previewId: prepared.id, ...selectedSpeed,
    loop:$("loop").value === "true", confirmSnap:$("confirm-snap").checked
  });
  if (accepted) { speedEditing = false; setMessage("已將開始行走指令送給手機；請查看最新狀態"); }
  updateRouteControls();
});
for (const [id,action] of [["pause","pause"],["resume","resume"],["stop","stop"]]) {
  $(id).addEventListener("click", async () => {
    if (action === "stop" && !confirm("確定停止行走，將定位保留在目前位置？")) return;
    await act("/api/control",{action});
  });
}
let restoreRealBusy = false;
$("real").addEventListener("click", async () => {
  if (restoreRealBusy) return;
  if (!confirm("確定停止模擬 GPS，讓手機恢復真實定位？網頁控制連線仍會保留。")) return;
  const restoreToken = token;
  const sessionValid = () => !!restoreToken && token === restoreToken &&
    connected && remoteLinkHealthy && Date.now() < sessionDeadlineMs;
  if (!sessionValid()) { setMessage("手機連線或配對授權已失效"); return; }
  restoreRealBusy = true;
  focusRealWhenReady = false;
  let restored = false;
  const readState = async () => {
    if (!sessionValid()) throw Error("手機連線或配對授權已失效");
    const state = await call("/api/state");
    if (!sessionValid() || !(state.sessionExpiresInSeconds > 0) ||
        state.connectionPhase !== "CONNECTED") throw Error("手機連線或配對授權已失效");
    latest = state;
    return state;
  };
  try {
    if (!await act("/api/control",{action:"restore-real"})) return;
    // Only the phone's explicit stopped state confirms restoration.
    let state;
    for (let i = 0; i < 8; i++) {
      await pause(500);
      state = await readState();
      if (state.mockActive === false && state.position == null) {
        restored = true;
        break;
      }
    }
    if (!restored) {
      setMessage("已送出恢復指令，但手機尚未確認關閉模擬定位");
      return;
    }
    updateStatus(); renderMap();
    if (state.realLocationSharingApproved !== true) {
      setMessage("已恢復真實 GPS；此瀏覽器尚未取得真實位置分享授權，地圖未移動");
      return;
    }
    // Reuse the existing phone-authorised, non-mock position request.
    // Never focus an earlier historical snapshot.
    if (!sessionValid()) throw Error("手機連線或配對授權已失效");
    await call("/api/location/real","POST",{});
    setMessage("已恢復真實 GPS；正在取得手機授權的真實位置…");
    for (let i = 0; i < 26; i++) {
      state = await readState();
      if (state.mockActive !== false || state.position != null) {
        setMessage("手機 GPS 狀態已改變，取消地圖同步");
        return;
      }
      if (state.realLocationSharingApproved !== true) {
        updateStatus(); renderMap();
        setMessage("已恢復真實 GPS；真實位置分享授權已失效，地圖未移動");
        return;
      }
      const point = trustedRealPosition(state);
      if (state.realGpsState === "ready" && point?.historical === false &&
          Math.abs(point.lat) <= 90 && Math.abs(point.lon) <= 180 &&
          sessionValid()) {
        updateStatus(); renderMap();
        if (focusMapPosition(point,16)) {
          setMessage("已恢復真實 GPS，地圖已移至手機授權的真實位置");
        } else {
          // Do not leave a precise automatic focus queued after this request.
          cameraFocus.clear();
          setMessage("已恢復真實 GPS，但地圖尚未就緒，請稍後查看真實位置");
        }
        return;
      }
      if (["unavailable","locked","mock"].includes(state.realGpsState)) break;
      await pause(1000);
    }
    setMessage("已恢復真實 GPS，但尚未取得有效的近期真實位置，地圖未移動");
  } catch (error) {
    setMessage((restored ? "已恢復真實 GPS；地圖同步未完成：" : "無法確認 GPS 恢復狀態：") +
      (error.message || "手機連線或定位失敗"));
  } finally {
    restoreRealBusy = false;
  }
});

const darkQuery = matchMedia("(prefers-color-scheme: dark)");
const webThemeStoreKey = "pikminbee-web-theme";
const webThemes = ["auto","light","dark"];
const savedWebTheme = localStorage.getItem(webThemeStoreKey) || "auto";
$("web-appearance").value = webThemes.includes(savedWebTheme) ? savedWebTheme : "auto";
document.documentElement.dataset.webTheme = $("web-appearance").value;
function updateThemeOptions() {
  document.querySelectorAll("[data-web-theme-option]").forEach(button =>
    button.setAttribute("aria-pressed", String(button.dataset.webThemeOption === $("web-appearance").value)));
}
updateThemeOptions();
function webThemeIsDark() {
  const chosenTheme = $("web-appearance").value;
  return chosenTheme === "dark" || (chosenTheme === "auto" && darkQuery.matches);
}
// The retired individual basemap preferences are no longer needed.
localStorage.removeItem("pikminbee-map-appearance");
function styleUrl() { return BRIGHT_STYLE_URL; }
async function loadBrightPalette() {
  if (brightDarkPalette) return;
  const response = await fetch("/bright-dark-palette.json",{cache:"no-store"});
  if (!response.ok) throw Error("無法載入地圖明暗配色");
  brightDarkPalette = await response.json();
}
function applyBrightPalette() {
  if (!map || !mapStyleReady || !brightDarkPalette) return;
  const dark = webThemeIsDark();
  // Recolour only original Bright paint; preserve layout/filters/zoom/source.
  // Capture the original values once so a light/dark switch does not reload tiles.
  for (const group of brightDarkPalette) {
    for (const id of group.layers) {
      if (!map.getLayer(id)) continue;
      const key = id + "|" + group.property;
      if (!originalBrightPaint.has(key))
        originalBrightPaint.set(key,map.getPaintProperty(id,group.property));
      const value = dark ? group.value : originalBrightPaint.get(key);
      if (value !== undefined || dark) map.setPaintProperty(id,group.property,value);
      else map.setPaintProperty(id,group.property,null);
    }
  }
}
/** Trust only the phone-authorised, time-bounded physical snapshot. The
 * browser can never infer real GPS from its own geolocation or mock provider. */
function trustedRealPosition(state = latest) {
  const point = state?.realPosition;
  if (!state?.realLocationSharingApproved || !point ||
      !Number.isFinite(point.lat) || !Number.isFinite(point.lon) ||
      !Number.isFinite(point.capturedAtMillis) ||
      !Number.isFinite(point.expiresAtMillis) ||
      Date.now() >= point.expiresAtMillis) return null;
  return point;
}
function clearExpiredRealSnapshot() {
  if (!latest?.realPosition || trustedRealPosition()) return;
  latest.realPosition = null;
  updateStatus();
  renderMap();
}
const MAP_LOAD_TIMEOUT_MS = 15000;
let mapWaitTimer = null;
function setMapStatus(state, description = "") {
  $("map-status").dataset.state = state;
  $("map-status").textContent = state === "ready" ? "地圖已載入" :
    state === "error" ? "地圖載入失敗" : "正在載入地圖";
  $("map-warning").classList.toggle("hidden", state !== "error");
  if (state === "error") {
    $("map-warning-text").textContent = description ||
      "無法載入道路或地圖圖磚。可重試或改用手動輸入經緯度。";
  }
}
function clearMapWait() {
  if (mapWaitTimer !== null) clearTimeout(mapWaitTimer);
  mapWaitTimer = null;
}
function armMapWait() {
  clearMapWait();
  setMapStatus("loading");
  mapLastError = "";
  mapWaitTimer = setTimeout(() => {
    const ready = map && mapStyleReady && !mapLastError &&
      (typeof map.areTilesLoaded !== "function" || map.areTilesLoaded());
    if (!ready) {
      setMapStatus("error",
        "地圖樣式或圖磚沒有完成載入。請確認網路可連至 tiles.openfreemap.org，" +
        "再試一次；如果手機可連上但仍空白，可能是瀏覽器渲染或資源授權問題。");
    }
  }, MAP_LOAD_TIMEOUT_MS);
}
function reloadMap() {
  if (map) {
    try { map.remove(); } catch (_) { /* partially initialised MapLibre */ }
  }
  if (mapResizeObserver) { mapResizeObserver.disconnect(); mapResizeObserver = null; }
  clearMapWait();
  map = null; mapStyleReady = false; mapLastError = "";
  positionMarker = null; realMarker = null; originMarker = null; selectionMarker = null;
  routeMarkers = []; lastLine = null; lastLegs = null; lastDraft = null; lastStops = null;
  $("map").replaceChildren();
  initialiseMap();
}
$("retry-map").addEventListener("click", reloadMap);
$("map-zoom-in").addEventListener("click",()=>map?.zoomIn({duration:120}));
$("map-zoom-out").addEventListener("click",()=>map?.zoomOut({duration:120}));
function chooseWebAppearance() {
  const choice = $("web-appearance").value;
  const selectedTheme = webThemes.includes(choice) ? choice : "auto";
  document.documentElement.dataset.webTheme = selectedTheme;
  localStorage.setItem(webThemeStoreKey, selectedTheme);
  updateThemeOptions();
  applyBrightPalette();
}
$("web-appearance").addEventListener("change", chooseWebAppearance);
document.querySelectorAll("[data-web-theme-option]").forEach(button =>
  button.addEventListener("click", () => {
    $("web-appearance").value = button.dataset.webThemeOption;
    chooseWebAppearance();
  }));
darkQuery.addEventListener?.("change", () => {
  if ($("web-appearance").value === "auto") applyBrightPalette();
});
async function initialiseMap() {
  if (map) return;
  armMapWait();
  try {
    await loadBrightPalette();
    maplibre = await import("/vendor/maplibre-gl.mjs");
    // Use the packaged MapLibre 6.18.0 worker. Auto-detection otherwise
    // requests a missing /vendor/maplibre-gl-worker.mjs?v=6.18.0 file.
    maplibre.setWorkerUrl("/vendor/maplibre-gl-worker.mjs");
    const center = chosen || latest?.position || trustedRealPosition() || initialCenter;
    map = new maplibre.Map({
      container:"map",style:styleUrl(),center:[center.lon,center.lat],
      zoom:13.5,attributionControl:true,
      // The PC has a larger viewport; preserve resources on slower phones.
      maxTileCacheSize: 45
    });
    // Zoom/location actions share a permanent bottom-right overlay.
    // Native attribution remains visible and is never covered by the tools.
    map.on("dragstart", () => { setRouteCameraFollow(false); cameraFocus.clear(); });
    for (const event of ["zoomstart", "rotatestart", "pitchstart"])
      map.on(event, e => { if (e.originalEvent) setRouteCameraFollow(false); });
    map.on("movestart", closeMapContextMenu);
    map.on("contextmenu", openMapContextMenu);
    map.on("click", e => {
      setRouteCameraFollow(false);
      closeMapContextMenu();
      showCoordinate({lat:e.lngLat.lat,lon:e.lngLat.lng});
      if (mode === "ROUTE") routeMapPick = chosen;
      updateMapPickAction();
      renderMap();
    });
    map.on("style.load", () => {
      mapStyleReady = true;
      originalBrightPaint = new Map();
      applyBrightPalette();
      lastLine = null; lastLegs = null; lastDraft = null;
      renderMap();
      flushMapFocus();
    });
    map.on("error", event => {
      const message = String(event?.error?.message || event?.message || "");
      if (!/(tile|load|fetch|network|cors|glyph|sprite|worker|403|404|429|503|image)/i.test(message))
        return;
      mapLastError = message;
      setMapStatus("error",
        "地圖圖磚或字型載入失敗。請檢查手機網路與 OpenFreeMap 的連線，" +
        "可按重新載入地圖；無法載入時仍可手動輸入座標。");
    });
    map.on("load", () => {
      // Changing display:none to a grid/flex layout may require recalculation.
      map.resize();
      renderMap();
      flushMapFocus();
      if (!mapLastError) { clearMapWait(); setMapStatus("ready"); }
    });
    map.on("idle", () => {
      if (mapStyleReady && !mapLastError) {
        clearMapWait();
        setMapStatus("ready");
      }
    });
    map.on("webglcontextlost", () => {
      setMapStatus("error", "瀏覽器地圖繪圖中斷，請按重新載入地圖。");
    });
    if ("ResizeObserver" in window) {
      const attribution = $("map").querySelector(".maplibregl-ctrl-bottom-right");
      mapResizeObserver = new ResizeObserver(entries => {
        for (const entry of entries) {
          if (entry.target === attribution) {
            document.documentElement.style.setProperty("--attribution-height", Math.ceil(attribution.getBoundingClientRect().height) + "px");
          } else if (map) {
            map.resize(); flushMapFocus();
          }
        }
      });
      if (attribution) mapResizeObserver.observe(attribution);
      mapResizeObserver.observe($("map"));
    }
    requestAnimationFrame(() => { if (map) { map.resize(); flushMapFocus(); } });
  } catch (error) {
    clearMapWait();
    setMapStatus("error",
      "無法啟動地圖元件，請檢查瀏覽器是否支援 WebGL，或改用手動輸入座標。");
    setMessage("地圖初始化失敗：" + (error?.message || "未知原因"));
  }
}
function ordinalPin(label, variant = "") {
  const pin = document.createElement("div");
  pin.className = "ordinal-pin" + (variant ? " " + variant : "");
  pin.textContent = String(label);
  pin.setAttribute("aria-label", "路點 " + label);
  return pin;
}

// Match the native RoutePinBitmap.current() dot: 24dp footprint, white ring,
// blue real GPS / orange simulated GPS. Labels remain in accessible tooltips.
function currentPositionDot(simulated) {
  const pin = document.createElement("div");
  pin.className = "position-dot " + (simulated ? "virtual" : "real");
  // Preserve MapLibre's absolute positioning (never put markers in normal flow).
  pin.style.position = "absolute";
  pin.setAttribute("role", "img");
  pin.setAttribute("aria-label", simulated
    ? "手機目前模擬 GPS 位置" : "手機最後驗證的真實 GPS 位置（非即時）");
  return pin;
}

function routeOriginPin() {
  const pin = document.createElement("div");
  pin.className = "route-origin-pin";
  pin.setAttribute("role", "img");
  pin.setAttribute("aria-label", "路線起點");
  return pin;
}

function renderMap() {
  if (!map) return;
  const virtual = latest?.mockActive ? latest.position : null;
  if (virtual) {
    const p = virtual;
    if (!positionMarker) positionMarker = new maplibre.Marker({
      element:currentPositionDot(true),anchor:"center"
    }).setLngLat([p.lon,p.lat])
      .setPopup(new maplibre.Popup().setText("手機模擬 GPS")).addTo(map);
    else positionMarker.setLngLat([p.lon,p.lat]);
  } else if (positionMarker) { positionMarker.remove(); positionMarker = null; }
  // Physical and virtual phone locations must never share a marker or source.
  const physical = trustedRealPosition();
  if (physical && !samePosition(physical,virtual)) {
    const when = new Date(physical.capturedAtMillis).toLocaleTimeString("zh-TW",
      {hour:"2-digit",minute:"2-digit"});
    const historical = !!physical.historical || !!latest?.mockActive;
    const label = (historical ? "最後真實 GPS（歷史快照） · " : "最近真實 GPS · ") + when;
    if (!realMarker) realMarker = new maplibre.Marker({
      element:currentPositionDot(false),anchor:"center"
    }).setLngLat([physical.lon,physical.lat])
      .setPopup(new maplibre.Popup().setText(label)).addTo(map);
    else {
      realMarker.setLngLat([physical.lon,physical.lat]);
      realMarker.getPopup()?.setText(label);
    }
    realMarker.getElement().dataset.historical = String(historical);
    realMarker.getElement().setAttribute("aria-label",label);
  } else if (realMarker) { realMarker.remove(); realMarker = null; }
  const origin = latest?.origin;
  // Do not pile an origin icon on top of the actual current-position dot.
  const showOrigin = origin && !samePosition(origin,virtual) &&
    !samePosition(origin,physical);
  if (showOrigin) {
    if (!originMarker) originMarker = new maplibre.Marker({
      element:routeOriginPin(),anchor:"center"
    }).setLngLat([origin.lon,origin.lat])
      .setPopup(new maplibre.Popup().setText("路線起點")).addTo(map);
    else originMarker.setLngLat([origin.lon,origin.lat]);
  } else if (originMarker) { originMarker.remove(); originMarker = null; }
  if (chosen && !samePosition(chosen,virtual) && !samePosition(chosen,physical)) {
    if (!selectionMarker) selectionMarker = new maplibre.Marker({color:"#527887"})
      .setLngLat([chosen.lon,chosen.lat])
      .setPopup(new maplibre.Popup().setText("目前選取位置")).addTo(map);
    else selectionMarker.setLngLat([chosen.lon,chosen.lat]);
  } else if (selectionMarker) {
    selectionMarker.remove();
    selectionMarker = null;
  }

  const stops = mode === "ROUTE" ? (latest?.routeStops || []) : [];
  const revision=latest?.routeRevision;
  if (revision !== lastStopsRevision || !samePointSequence(lastStops, stops)) {
    function waypointPopup(index) {
      const content=document.createElement("div");
      const label=document.createElement("span");label.textContent="路點 "+(index+1);content.append(label);
      const button=document.createElement("button");button.type="button";
      button.className="waypoint-reselect";button.textContent="以選取位置重選";
      button.addEventListener("click",async()=>{
        if(routeEditingBusy() || revision!==latest?.routeRevision) {
          setMessage("路點已變更或目前無法編輯，請重新確認");return;
        }
        try {
          const target=readCoordinate();
          if(confirm("以目前選取的座標重選第 "+(index+1)+" 點？"))
            await act("/api/points/replace",{mode:"ROUTE",index,...target,expectedRevision:revision});
        } catch(error){setMessage(error.message);}
      });
      content.append(button);
      if(index===0) {
        const promote=document.createElement("button");promote.type="button";
        promote.className="waypoint-reselect waypoint-promote-origin";promote.textContent="第一點設為起點";
        promote.addEventListener("click",()=>promoteFirstOrigin(revision));
        content.append(promote);
      }
      return content;
    }
    routeMarkers.forEach(marker => marker.remove());
    routeMarkers = stops.map((item,i) =>
      new maplibre.Marker({element:ordinalPin(i + 1,
        i === 0 ? "first" : i === stops.length - 1 ? "last" : "via"),anchor:"center"})
        .setLngLat([item.lon,item.lat])
        .setPopup(new maplibre.Popup().setDOMContent(waypointPopup(i)))
        .addTo(map));
    lastStops = stops;
    lastStopsRevision = revision;
  }
  // Match Android: only moving/paused geometry is active. A parked road must
  // never hide the new draft, and the summary uses the same valid preview.
  const {road, draft} = routePresentation(latest, mode, $("loop").value === "true");
  if (mapStyleReady && !samePointSequence(lastDraft, draft)) {
    const guide = {type:"FeatureCollection",features:draft.length >= 2 ? [{
      type:"Feature",properties:{},
      geometry:{type:"LineString",coordinates:draft.map(p=>[p.lon,p.lat])}
    }] : []};
    if (map.getSource("bee-draft")) map.getSource("bee-draft").setData(guide);
    else {
      map.addSource("bee-draft",{type:"geojson",data:guide});
      map.addLayer({id:"bee-draft-order",type:"line",source:"bee-draft",
        paint:{"line-color":"#436e85","line-width":3,
          "line-opacity":.9,"line-dasharray":[2,2]}});
    }
    lastDraft = draft;
  }
  if (!mapStyleReady) return;
  if (!samePointSequence(lastLine, road)) {
  const coords = road.map(point => [point.lon,point.lat]);
  const data = {type:"FeatureCollection",features:coords.length>=2?[{
    type:"Feature",properties:{},geometry:{type:"LineString",coordinates:coords}
  }]:[]};
  if (map.getSource("bee-walk")) map.getSource("bee-walk").setData(data);
  else {
    map.addSource("bee-walk",{type:"geojson",data});
    map.addLayer({id:"bee-walk-line",type:"line",source:"bee-walk",
      paint:{"line-color":"#d39339","line-width":5,"line-opacity":.95}});
  }
  lastLine = road;
  }
  const legs = routeLegGeometry(latest, mode, connected && remoteLinkHealthy && Date.now() < sessionDeadlineMs);

  function renderLeg(id, points, layers) {
    const data = {type:"FeatureCollection",features:points.length>=2?[{
      type:"Feature",properties:{},geometry:{type:"LineString",coordinates:points.map(p=>[p.lon,p.lat])}
    }]:[]};
    if (map.getSource(id)) map.getSource(id).setData(data);
    else {
      map.addSource(id,{type:"geojson",data});
      for(const layer of layers) map.addLayer({id:layer.id,type:"line",source:id,
        layout:{"line-cap":"round","line-join":"round"},paint:layer.paint});
    }
  }
  renderChangedRouteLegs(lastLegs,legs,(kind,points)=>{
    if(kind==="completed") {
      renderLeg("bee-completed-leg",points,[{id:"bee-completed-leg-line",paint:{"line-color":"#8996a3","line-width":5}}]);
    } else {
      renderLeg("bee-active-leg",points,[
        {id:"bee-active-leg-halo",paint:{"line-color":"#ffffff","line-width":12}},
        {id:"bee-active-leg-line",paint:{"line-color":"#087be6","line-width":8}}
      ]);
    }
  });
  lastLegs = legs;
}
function formatDistance(metres) {
  return metres >= 1000 ? (metres/1000).toFixed(2) + " 公里" :
    Math.round(metres) + " 公尺";
}
function routeEditingBusy() {
  return routeMutationPending || !!latest?.planning || ["MOVING","PAUSED"].includes(latest?.phase);
}
function routeIcon(name) {
  const svg=document.createElementNS("http://www.w3.org/2000/svg","svg");
  svg.setAttribute("viewBox","0 0 24 24");
  svg.setAttribute("aria-hidden","true");
  const path=document.createElementNS(svg.namespaceURI,"path");
  path.setAttribute("d",{
    grip:"M9 5h.01 M15 5h.01 M9 12h.01 M15 12h.01 M9 19h.01 M15 19h.01",
    delete:"M4 6h16 M9 3h6 M6 6l1.5 14h9L18 6 M10 10v6 M14 10v6",
    origin:"M12 21s-7-6.2-7-12a7 7 0 1114 0c0 5.8-7 12-7 12z M12 7a2 2 0 100 4 2 2 0 000-4z"
  }[name]);
  path.setAttribute("stroke-width",name==="grip"?"3":"1.8");
  svg.append(path);
  return svg;
}
function renderStopNumbers(rows) {
  rows.forEach((row,i)=>{
    const label="第 "+(i+1)+" 點";
    const number=row.querySelector(".stop-number");
    number.textContent=String(i+1);
    number.className="stop-number "+(i===0?"first":i===rows.length-1?"last":"via");
    number.setAttribute("aria-label",label);
    const handle=row.querySelector(".stop-grip");
    if(handle) {
      handle.setAttribute("aria-label","拖移"+label+"；亦可使用上下方向鍵");
      handle.title="拖移"+label;
    }
    const remove=row.querySelector(".stop-delete");
    if(remove) {remove.title="刪除"+label;remove.setAttribute("aria-label","刪除"+label);}
  });
}
function clearRouteDrag() {
  const drag=routeDrag;
  routeDrag=null;
  cancelAnimationFrame(routeDragFrame);
  routeDragFrame=0;
  if(drag) {
    drag.row.classList.remove("stop-dragging");
    if(drag.list.hasPointerCapture(drag.pointerId)) drag.list.releasePointerCapture(drag.pointerId);
  }
  return drag;
}
function cancelRouteDrag() {
  if(!clearRouteDrag()) return;
  lastOrderKey="";
  renderRouteOrder();
}
function updateRouteDrag() {
  const drag=routeDrag;
  if(!drag) return;
  const rows=[...drag.list.querySelectorAll(".stop-item[data-index]")];
  if(!rows.length) return;
  let target=0, distance=Infinity;
  for(let i=0;i<rows.length;i++) {
    const bounds=rows[i].getBoundingClientRect();
    const delta=Math.abs(drag.y-(bounds.top+bounds.height/2));
    if(delta<distance){distance=delta;target=i;}
  }
  const current=rows.indexOf(drag.row);
  if(current<0) return;
  if(target!==current) {
    if(target>current) rows[target].after(drag.row);
    else rows[target].before(drag.row);
    drag.to=target;
    renderStopNumbers([...drag.list.querySelectorAll(".stop-item[data-index]")]);
  }
}
function routeDragTick() {
  const drag=routeDrag;
  if(!drag) return;
  const bounds=drag.list.getBoundingClientRect(), edge=32;
  const dy=drag.y<bounds.top+edge?-8:drag.y>bounds.bottom-edge?8:0;
  const beforeScroll=drag.list.scrollTop;
  if(dy) drag.list.scrollTop=beforeScroll+dy;
  if(drag.pointerMoved || drag.list.scrollTop!==beforeScroll) {
    drag.pointerMoved=false;
    updateRouteDrag();
  }
  routeDragFrame=requestAnimationFrame(routeDragTick);
}
function beginRouteDrag(event,row,index,revision) {
  if(routeDrag || routeEditingBusy() || !Number.isSafeInteger(revision) || event.button!==0) return;
  if(latest?.routeRevision!==revision) return;
  event.preventDefault();
  const list=$("route-order");
  routeDrag={row,list,from:index,to:index,revision,pointerId:event.pointerId,y:event.clientY,pointerMoved:false};
  row.classList.add("stop-dragging");
  list.setPointerCapture(event.pointerId);
  routeDragFrame=requestAnimationFrame(routeDragTick);
}
const routeList=$("route-order");
routeList.addEventListener("pointermove",event=>{
  if(routeDrag?.pointerId!==event.pointerId) return;
  event.preventDefault();
  if(routeDrag.y!==event.clientY) {
    routeDrag.y=event.clientY;
    routeDrag.pointerMoved=true;
  }
});
routeList.addEventListener("pointerup",event=>{
  if(routeDrag?.pointerId!==event.pointerId) return;
  // Release can arrive before the next frame has processed the final position.
  if(routeDrag.pointerMoved || routeDrag.y!==event.clientY) {
    routeDrag.y=event.clientY;
    updateRouteDrag();
  }
  const drag=clearRouteDrag();
  lastOrderKey="";
  if(drag.from!==drag.to && !routeEditingBusy() && latest?.routeRevision===drag.revision) {
    void act("/api/points/reorder",{mode:"ROUTE",from:drag.from,to:drag.to,expectedRevision:drag.revision});
  } else renderRouteOrder();
});
for(const type of ["pointercancel","lostpointercapture"]) routeList.addEventListener(type,event=>{
  if(routeDrag?.pointerId===event.pointerId) cancelRouteDrag();
});
document.addEventListener("keydown",event=>{
  if(event.key==="Escape"&&routeDrag){event.preventDefault();cancelRouteDrag();}
});

function renderRouteOrder() {
  const stops = mode === "ROUTE" ? (latest?.routeStops || []) : [];
  const origin = latest?.origin;
  const revision = latest?.routeRevision;
  const busy = routeEditingBusy() || !Number.isSafeInteger(revision);
  const key = mode + "|" + JSON.stringify(stops) + "|" + JSON.stringify(origin) + "|" + busy + "|" + revision;
  if (key === lastOrderKey) return;
  clearRouteDrag();
  lastOrderKey = key;
  const list = $("route-order");
  list.replaceChildren();
  if (mode !== "ROUTE") return;
  function iconButton(glyph, label, click) {
    const button=document.createElement("button");button.type="button";
    button.className="stop-icon";button.append(routeIcon(glyph));button.title=label;
    button.setAttribute("aria-label",label);if(click)button.addEventListener("click",click);return button;
  }
  function addRow(point,index) {
    const li=document.createElement("li");li.className="stop-item";
    const label=index<0?"路線起點":"第 "+(index+1)+" 點";
    if(index>=0) li.dataset.index=String(index);
    if (index >= 0 && !busy) {
      const grip=iconButton("grip","拖移"+label);
      grip.classList.add("stop-grip");
      grip.addEventListener("pointerdown",event=>beginRouteDrag(event,li,index,revision));
      grip.addEventListener("keydown",event=>{
        if(!["ArrowUp","ArrowDown"].includes(event.key)||routeEditingBusy()) return;
        event.preventDefault();
        const to=index+(event.key==="ArrowUp"?-1:1);
        if(to>=0&&to<stops.length) void act("/api/points/reorder",{
          mode:"ROUTE",from:index,to,expectedRevision:revision
        });
      });
      li.append(grip);
    } else {
      const spacer=document.createElement("span");spacer.className="stop-spacer";li.append(spacer);
    }
    const num=document.createElement("span");
    num.className="stop-number"+(index<0?" is-origin":index===0?" first":index===stops.length-1?" last":" via");
    if(index<0)num.append(routeIcon("origin"));
    else num.textContent=String(index+1);
    num.setAttribute("aria-label",label);
    const detail=document.createElement(point?"button":"span");detail.className="stop-detail";
    detail.textContent=point?point.lat.toFixed(6)+", "+point.lon.toFixed(6):"尚未指定起點";
    if(point) {
      detail.type="button";detail.title="在地圖查看"+label;
      detail.setAttribute("aria-label","在地圖查看"+label+" "+detail.textContent);
      detail.addEventListener("click",()=>{if(!routeDrag)focusMapPosition(point,16);});
    }
    li.append(num,detail);
    if (index >= 0 && !busy) {
      const remove=iconButton("delete","刪除"+label,()=>{
        if(!routeDrag&&!routeEditingBusy()) void act("/api/points/remove",{mode:"ROUTE",index,expectedRevision:revision});
      });
      remove.classList.add("stop-delete");li.append(remove);
    }
    list.append(li);
  }
  addRow(origin,-1);stops.forEach((point,index)=>addRow(point,index));
  if(!stops.length){const empty=document.createElement("li");empty.className="muted";empty.textContent="選取位置後加入路點";list.append(empty);}
}

async function promoteFirstOrigin(revision) {
  if(mode!=="ROUTE" || !connected || !remoteLinkHealthy || !token || Date.now()>=sessionDeadlineMs ||
      routeEditingBusy() || !Number.isSafeInteger(revision) || revision!==latest?.routeRevision ||
      !latest?.routeStops?.length) {
    setMessage("路線已變更或目前無法編輯，請重新確認");return;
  }
  const first={...latest.routeStops[0]};
  if(!confirm("將第一個路點設為起點？其餘路點將重新編號，並清除舊道路預覽。此操作不會移動 GPS。"))return;
  if(await act("/api/points/promote-origin",{mode:"ROUTE",index:0,expectedRevision:revision})) {
    if(latest?.origin && latest.origin.lat===first.lat && latest.origin.lon===first.lon) {
      focusMapPosition(first,16);
      setMessage(latest.routeStops?.length?"已將第一點設為起點；其餘路點重新編號，請重新規劃":"已設定新起點，請加入下一個路點");
    }
  }
}
$("promote-first-origin").addEventListener("click",()=>promoteFirstOrigin(latest?.routeRevision));

function canReverseRoute() {
  return mode==="ROUTE" && connected && remoteLinkHealthy && !!token && Date.now()<sessionDeadlineMs &&
    !routeEditingBusy() && latest?.canReverseRoute === true && Number.isSafeInteger(latest.routeRevision);
}
async function reverseRoute(undo) {
  if (!canReverseRoute()) return;
  const revision = latest.routeRevision;
  if (undo && revision !== reverseUndoRevision) return;
  const session = token;
  if (!await act("/api/points/reverse", {mode:"ROUTE", expectedRevision:revision}) || token !== session) return;
  // Reversal is its own inverse. The same version check protects undo from newer edits.
  reverseUndoRevision = undo ? null : revision + 1;
  if (undo) setMessage("已復原原本的路線草稿");
  updateRouteControls();
  if (undo && !$("reverse-route").disabled) $("reverse-route").focus();
}
$("reverse-route").addEventListener("click", () => reverseRoute(false));
$("undo-route-reversal").addEventListener("click", () => reverseRoute(true));

// Server capability is authoritative; retain compatibility with older server snapshots.
function routeLimit(loop) {
  const limit = loop ? latest?.routeMaxLoopStops : latest?.routeMaxStops;
  return Number.isSafeInteger(limit) && limit > 0 ? limit : (loop ? 14 : 15);
}
function updateRouteControls() {
  updateRouteCameraControl();
  const navigating = mode === "ROUTE";
  const stops = latest?.routeStops || [];
  const prepared = routePresentation(latest, mode, $("loop").value === "true").prepared;
  const hasOrigin = !!latest?.origin;
  const moving = latest?.phase === "MOVING";
  const paused = latest?.phase === "PAUSED";
  const busy = moving || paused || !!latest?.planning;
  const loop = $("loop").value === "true";
  const hasPreview = !!prepared?.id && prepared.loop === loop;
  const ready = hasPreview && prepared.canStart !== false;
  const needSnap = ready && prepared.maxSnapMetres > 40;
  const max = routeLimit(loop);
  $("pointcount").textContent = stops.length + " / " + max + " 個路點";
  renderRouteOrder();
  $("originlabel").textContent = hasOrigin ? "目前起點：" +
    latest.origin.lat.toFixed(6) + ", " + latest.origin.lon.toFixed(6) :
    "尚未指定起點 · 在地圖選擇後按「設為起點」";
  $("add").disabled = !navigating || busy || stops.length >= max;
  updateMapPickAction();
  $("set-origin").disabled = !navigating || busy;
  $("promote-first-origin").disabled = !navigating || !connected || !remoteLinkHealthy || routeEditingBusy() ||
    !stops.length || !Number.isSafeInteger(latest?.routeRevision);
  if (reverseUndoRevision !== null && latest?.routeRevision > reverseUndoRevision) reverseUndoRevision = null;
  const canReverse = canReverseRoute();
  const canSeeReverseUndo = navigating && reverseUndoRevision !== null && reverseUndoRevision === latest?.routeRevision;
  $("reverse-route").disabled = !canReverse;
  $("route-reverse-feedback").classList.toggle("hidden", !canSeeReverseUndo);
  $("undo-route-reversal").disabled = !canReverse;
  $("undo").disabled = !navigating || busy || stops.length === 0;
  $("clear").disabled = !navigating || busy || stops.length === 0;
  $("plan").disabled = !navigating || busy || !hasOrigin || stops.length === 0 || stops.length > max;
  $("plan-label").textContent = hasPreview ? "重新規劃" : "規劃路線";
  $("loop").disabled = !navigating || busy;
  $("save-route").disabled = !navigating || busy || !stops.length || !hasOrigin;
  $("cancel-plan").classList.toggle("hidden", !navigating || !latest?.planning);
  $("cancel-plan").disabled = routeMutationPending;
  $("start").closest(".row").classList.toggle("hidden",!ready);
  $("start").disabled = !navigating || busy || !ready ||
    (needSnap && !$("confirm-snap").checked) ||
    !latest?.mockPermissionReady;
  $("snapconfirmrow").classList.toggle("hidden",!needSnap);
  $("previewinfo").classList.toggle("hidden",!hasPreview);
  if (hasPreview) {
    $("previewinfo").textContent = "路線預覽 · " +
      formatDistance(prepared.distanceMetres) + " · 最大道路吸附 " +
      Math.round(prepared.maxSnapMetres) + " 公尺。" +
      (ready ? "請確認後再開始。" : "起點已變動，預覽保留；請重新規劃。 ");
  }
  $("routehint").textContent = moving || paused
    ? "行走中路點暫時為唯讀；需修改請先確認停止路線。"
    : !hasOrigin ? "先在地圖選取起點，再按「設為起點」。"
    : stops.length === 0 ? "加入目的地，規劃只會預覽不會移動 GPS。"
    : latest?.planning ? "正在查詢步行道路，不會移動手機。"
    : latest?.planningError ? latest.planningNotice
    : hasPreview && !ready ? "起點已變動，請重新規劃；原預覽保留。"
    : ready ? "路線已預覽。確認道路和起點後可開始。"
    : "請先按「規劃路線」。";
  if (navigating && !latest?.mockPermissionReady && ready) {
    $("routehint").textContent += " 開始前仍需在手機設定精確定位及模擬位置 App。";
  }
  $("pause").disabled = !moving;
  $("resume").disabled = !paused;
  $("stop").disabled = !moving && !paused;
  $("teleport").disabled = teleportBusy || !connected || !remoteLinkHealthy || moving || paused;
  updateMapContextMenu();
}
function updateCompactWalkControls() {
  updateMapContextMenu();
  const phase = latest?.phase || "IDLE";
  const active = phase === "MOVING" || phase === "PAUSED";
  // A running walk must remain controllable even with the mobile sheet half-open,
  // or when a tablet/desktop drawer is closed. Never require scrolling to Stop.
  const show = connected && active;
  $("compact-walk-controls").classList.toggle("hidden", !show);
  const step = Number(latest?.progress?.estimatedSteps || 0);
  $("compact-walk-summary").textContent = !remoteLinkHealthy
    ? "連線中斷 · 請在手機操作暫停或停止"
    : (phase === "PAUSED" ? "已暫停" : "行走中") + " · " +
      appliedSpeedLabel(latest) + " · 本次估算 " + step + " 步";
  $("compact-pause").classList.toggle("hidden", phase !== "MOVING");
  $("compact-resume").classList.toggle("hidden", phase !== "PAUSED");
  $("compact-pause").disabled = !remoteLinkHealthy || phase !== "MOVING";
  $("compact-resume").disabled = !remoteLinkHealthy || phase !== "PAUSED";
  $("compact-stop").disabled = !remoteLinkHealthy;
  document.body.classList.toggle("has-compact-walk", show);
}
for (const [id,action] of [["compact-pause","pause"],
    ["compact-resume","resume"],["compact-stop","stop"]]) {
  $(id).addEventListener("click", async () => {
    if (action === "stop" &&
        !confirm("確定停止行走並保留目前位置？")) return;
    await act("/api/control", {action});
  });
}
function updateStatus() {
  updateRouteCameraControl();
  const phase = latest?.phase || "IDLE";
  const names = {MOVING:"行走中", PAUSED:"已暫停", PARKED:"已停止", IDLE:"待命"};
  const progress = latest?.progress || {};
  const count = Number(progress.estimatedSteps || 0);
  $("stepstatus").textContent = (names[phase] || phase) +
    " · 本次估算 " + count + " 步";
  $("legstatus").textContent = (progress.activeLeg || "") +
    (progress.totalMetres > 0 ? " · " +
      formatDistance(progress.travelledMetres || 0) + " / " +
      formatDistance(progress.totalMetres) + " · " +
      Math.round((progress.fraction||0)*100) + "%" : "");
  $("progressbar").style.width = Math.round(Math.min(1, Math.max(0, progress.fraction || 0))*100) + "%";
  $("status").textContent = latest?.status || "待命";
  $("mobile-state").textContent = names[phase] || "手機待命";
  $("mobile-steps").textContent = "本次估算 " + count + " 步";
  const real = trustedRealPosition();
  const gpsState = latest?.realGpsState || "locked";
  $("virtual-location-status").textContent = latest?.mockActive && latest?.position ?
    "目前虛擬 GPS · " + latest.position.lat.toFixed(6) + ", " +
      latest.position.lon.toFixed(6) + "（模擬定位中）" :
    "虛擬 GPS 未啟用 · 不代表已有真實衛星定位";
  const activePosition = currentPosition(latest,real);
  $("current-position-icon").dataset.mode = !activePosition || !remoteLinkHealthy ? "unknown" :
    activePosition.simulated ? "mock" : "real";
  $("current-location-label").textContent = !remoteLinkHealthy ? "連線中斷" :
    !activePosition ? (latest?.mockActive ? "模擬位置待確認" : "真實位置待確認") :
    activePosition.simulated ? "目前模擬位置" :
      activePosition.historical ? "最後真實位置（歷史）" : "最近真實位置";
  $("current-coordinate").textContent = activePosition && remoteLinkHealthy ?
    activePosition.point.lat.toFixed(6) + ", " + activePosition.point.lon.toFixed(6) : "—";
  const locationStatus = $("real-location-status");
  locationStatus.dataset.state = real ? "ready" :
    gpsState === "unavailable" ? "error" : gpsState;
  if (real) {
    const captured = new Date(real.capturedAtMillis).toLocaleTimeString("zh-TW",
      {hour:"2-digit",minute:"2-digit"});
    locationStatus.textContent = (real.historical ? "最後真實位置（歷史快照） · " :
      "最近真實位置（手機授權） · ") +
      real.lat.toFixed(6) + ", " + real.lon.toFixed(6) +
      " · " + captured + " 取得" +
      (Number.isFinite(real.accuracy) ?
        " · 精度約 " + Math.round(real.accuracy) + " 公尺" : " · 精度未知");
  } else if (!latest?.realLocationSharingApproved) {
    locationStatus.textContent =
      "真實 GPS 未分享 · 請先在手機 Wi-Fi 控制設定中授權此配對瀏覽器";
  } else if (gpsState === "mock") {
    locationStatus.textContent =
      "目前為模擬 GPS，無可信真實快照。請先切回真實模式取得";
  } else if (gpsState === "locating") {
    locationStatus.textContent = "正在取得經手機授權的非模擬真實位置…";
  } else {
    locationStatus.textContent =
      "真實 GPS 尚無有效快照或已逾 30 分鐘；請返回真實模式重新取得";
  }
  // Keep these tools discoverable even before sharing/locating. The handlers
  // explain the required permission, and never alter the device GPS themselves.
  $("find-real").disabled = !connected || !remoteLinkHealthy;
  $("follow").disabled = !connected || !remoteLinkHealthy;
  $("find-real").title = latest?.realLocationSharingApproved ?
    "查看手機授權的真實位置（不停止模擬）" : "請先於手機 Wi-Fi 設定授權真實位置分享";
  const activeWalk = phase === "MOVING" || phase === "PAUSED";
  $("motion-controls").classList.toggle("is-active", activeWalk);
  document.body.classList.toggle("has-active-controls", activeWalk);
  $("pause").classList.toggle("is-current-action", phase === "MOVING");
  $("resume").classList.toggle("is-current-action", phase === "PAUSED");
  updateCompactWalkControls();
  updateExternalMapLink();
  if (latest?.note && /失敗|無法/.test(latest.note)) setMessage(latest.note);
}
async function refresh() {
  if (!token || refreshing || routeMutationPending) return;
  refreshing = true;
  const requestedRouteVersion = routeStateVersion;
  try {
    const activeToken = token;
    const nextState = await call("/api/state");
    if (token !== activeToken || requestedRouteVersion !== routeStateVersion) return;
    latest = nextState;
    if (typeof latest.routeLoop === "boolean") {
      loops.ROUTE = latest.routeLoop;
      $("loop").value = String(loops.ROUTE);
    }
    remoteLinkHealthy = true;
    if ($("message").textContent === offlineNotice) setMessage("");
    renderRouteArrivalNotice(latest);
    const nextDeadline = Date.now() +
      Math.max(0, Number(latest.sessionExpiresInSeconds) || 0) * 1000;
    const deadlineChanged = Math.abs(nextDeadline - sessionDeadlineMs) > 1500;
    sessionDeadlineMs = nextDeadline;
    updateSessionExpiry();
    if (!token) return;
    if (deadlineChanged) saveBrowserSession();
    if (!document.body.classList.contains("remote-active")) {
      saveBrowserSession();
      revealPairedControls();
      setPairMessage("");
      void initialiseMap();
    }
    showConnection(latest.connectionLabel || "確認連線中",
      latest.connectionPhase === "CONNECTED" && !!latest.connectionLabel);
    $("settings-app-version").textContent=latest.appVersionDisplay||"版本待確認";
    current = latest.mockActive ? latest.position : null;
    $("app-version").textContent = typeof latest.appVersionDisplay === "string" ?
      latest.appVersionDisplay : "版本待確認";
    $("app-version").title = latest.appVersionCode != null ?
      "手機 App 版本碼：" + latest.appVersionCode : "手機 App 版本";
    if (!speedEditing) {
      const profile = latest.speedMode || "PRESET";
      // Older clients may still report the retired 0.8 km/h preset.
      // Show its actual value as custom, without sending or changing anything.
      $("speed").value = profile === "FIXED" || profile === "RANGE"
        ? profile : latest.speedPreset === "SLOW" ? "FIXED"
        : (["WALK","FAST","BIKE"].includes(latest.speedPreset) ? latest.speedPreset : "WALK");
      if (Number.isFinite(latest.speedKmh)) $("speed-fixed").value = latest.speedKmh.toFixed(1);
      else if (profile === "PRESET" && latest.speedPreset === "SLOW") $("speed-fixed").value = "0.8";
      if (Number.isFinite(latest.speedMinKmh)) $("speed-min").value = latest.speedMinKmh.toFixed(1);
      if (Number.isFinite(latest.speedMaxKmh)) $("speed-max").value = latest.speedMaxKmh.toFixed(1);
    }
    showSpeedFields();
    const labels = {SLOW:"慢走 0.8",WALK:"走路 1.4",FAST:"快走 10.8",BIKE:"騎腳踏車 15"};
    $("default-speed").textContent = "預設：" +
      (latest.defaultSpeedDisplay || ((labels[latest.defaultSpeedPreset] || labels.WALK) + " km/h"));
    $("make-speed-default").disabled =
      $("speed").value === "RANGE" ||
      (!speedEditing && latest.speedMode === "PRESET" &&
       latest.defaultSpeedMode !== "FIXED" && latest.speedPreset === latest.defaultSpeedPreset);
    $("speed-applied").textContent = appliedSpeedLabel(latest);
    updateStatus();
    updateRouteControls();
    renderMap();
    renderRouteCameraFollow();
    reconcileTeleport(latest);
    refreshSavedClocks();
    if (focusRealWhenReady && trustedRealPosition()) {
      const p = trustedRealPosition();
      focusRealWhenReady = false;
      setMessage("已移至手機授權的最近真實位置，沒有變更 GPS");
      focusMapPosition(p,16);
    }
    if (focusRealWhenReady && ["unavailable","mock","locked"].includes(latest?.realGpsState))
      focusRealWhenReady = false;
  } catch (error) {
    if (token) {
      if (renewingSession && error.message === "等待續期完成，忽略舊狀態")
        return;
      remoteLinkHealthy = false;
      // A previously confirmed completion is still a fact during temporary loss
      // of network. Keep an undismissed notice, but mark it as last confirmed.
      if (!$("route-arrival-notice").classList.contains("hidden"))
        $("route-arrival-detail").textContent = "最後已確認抵達終點 · 網頁暫時離線";
      updateSessionExpiry();
      if (!token) return;
      cameraFocus.clear();
      focusRealWhenReady = false;
      showConnection("暫時離線");
      if (!document.body.classList.contains("remote-active"))
        setPairMessage("暫時連不到手機，恢復連線後會繼續確認配對。");
      // Never continue to show previously received precise physical coordinates
      // after the authorised session or network connection is lost.
      if (latest) {
        latest.realPosition = null;
        latest.realLocationSharingApproved = false;
        latest.realGpsState = "locked";
      }
      updateStatus();
      renderMap();
      setMessage(offlineNotice);
    }
  } finally {
    refreshing = false;
    if (requestedRouteVersion !== routeStateVersion && !routeMutationPending && token)
      void refresh();
  }
}
async function focusTrustedReal() {
  if (!connected || !remoteLinkHealthy || !token) {
    setMessage("手機未連線，無法取得位置");
    return;
  }
  if (!latest?.realLocationSharingApproved) {
    setMessage("請先在手機 Wi-Fi 控制設定核准此瀏覽器的真實 GPS 分享");
    return;
  }
  const cached = trustedRealPosition();
  if (cached) {
    setMessage(cached.historical ?
      "查看最後真實位置（歷史快照），沒有變更手機 GPS" :
      "查看手機最近真實位置，沒有變更 GPS");
    focusMapPosition(cached,16);
    return;
  }
  if (latest?.mockActive) {
    setMessage("模擬定位中，沒有有效的真實位置快照；可手動恢復真實 GPS 後再取得");
    return;
  }
  focusRealWhenReady = true;
  if (!await act("/api/location/real",{})) focusRealWhenReady = false;
}
$("find-real").addEventListener("click", focusTrustedReal);
$("follow").addEventListener("click", async () => {
  if (latest?.mockActive && latest.position && remoteLinkHealthy) {
    setMessage("已回到目前模擬位置，沒有瞬移");
    focusMapPosition(latest.position,15);
  } else {
    await focusTrustedReal();
  }
});

function labelledText(textValue, tag = "small") {
  const element = document.createElement(tag);
  element.textContent = textValue;
  return element;
}
function countryFlag(countryCode) {
  const path = countryFlagPath(countryCode);
  const placeholder = () => {
    const missing=labelledText("—","span"); missing.className="saved-flag-missing";
    missing.setAttribute("aria-label","國旗未知");return missing;
  };
  if (!path) return placeholder();
  const image = document.createElement("img");
  image.className = "saved-country-flag";
  image.alt = String(countryCode).toUpperCase();
  image.addEventListener("error",()=>image.replaceWith(placeholder()),{once:true});
  image.src = path;
  return image;
}
function refreshSavedClocks() {
  if (!$("saved-dialog").open) return;
  refreshDestinationClocks($("saved-list").querySelectorAll(".saved-clock"),new Date());
}
let savedTab="places";
const savedSorts={places:"newest",routes:"existing"};
const savedSortMenu=$("saved-sort");
const savedSortTrigger=savedSortMenu.querySelector("summary");
const savedSortPopup=savedSortMenu.querySelector(".saved-sort-options");
const savedSortOptions=[...savedSortMenu.querySelectorAll("button[data-sort]")];
let savedPlacesGroupedByCountry=false;
const savedCategories={places:null,routes:null};
let visibleSavedItems={library:"places",items:[]};
const closeSavedLibrary=installSavedLibrary({
  request:call,
  visibleItems:()=>visibleSavedItems,
  refresh:refreshSaved,
  note:value=>{$("saved-enrich-status").textContent=value;},
});
function positionSavedSort() {
  if(!savedSortMenu.open) return;
  const gap=5, viewportPadding=8;
  const trigger=savedSortTrigger.getBoundingClientRect();
  const viewportHeight=document.documentElement.clientHeight;
  const below=viewportHeight-trigger.bottom-gap-viewportPadding;
  const above=trigger.top-gap-viewportPadding;
  const height=Math.min(savedSortPopup.scrollHeight+2,viewportHeight-2*viewportPadding);
  const preferredTop=below<height && above>below ? trigger.top-gap-height : trigger.bottom+gap;
  const top=Math.max(viewportPadding,Math.min(preferredTop,viewportHeight-viewportPadding-height));
  savedSortPopup.style.right=document.documentElement.clientWidth-trigger.right+"px";
  savedSortPopup.style.top=top+"px";
  savedSortPopup.style.maxHeight=height+"px";
}
function selectSavedTab(tab) {
  savedTab=tab==="routes"?"routes":"places";
  savedSortMenu.open=false;
  const addLabel=savedTab==="routes"?"收藏目前路線":"收藏目前模擬位置";
  $("saved-add-button").title=addLabel;
  $("saved-add-button").setAttribute("aria-label",addLabel);
  $("saved-list").scrollTop=0;
  renderSaved();
}
function compareSavedNames(first,second) {
  const a=(first.name||"").toLowerCase(), b=(second.name||"").toLowerCase();
  return a<b ? -1 : a>b ? 1 : 0;
}
function savedAction(text,handler) {
  const button=document.createElement("button");button.type="button";
  button.textContent=text;button.addEventListener("click",handler);return button;
}
async function copyCoordinate(value, container) {
  try {
    if (!navigator.clipboard?.writeText) throw Error("Clipboard unavailable on LAN");
    await navigator.clipboard.writeText(value);
  } catch (_) {
    // Plain local HTTP cannot always use the async Clipboard API.
    const field=document.createElement("textarea");field.value=value;
    field.style.position="fixed";field.style.opacity="0";
    container.append(field);field.select();
    let copied=false;try{copied=document.execCommand("copy");}catch(_){}
    field.remove();
    if(!copied){prompt("請複製座標",value);return false;}
  }
  return true;
}
async function copySavedCoordinate(value) {
  if (await copyCoordinate(value, $("saved-dialog")))
    $("saved-enrich-status").textContent="已複製座標";
}
function renderSaved() {
  const list = $("saved-list");
  const previousScroll=list.scrollTop;
  const openRouteIds=new Set([...list.querySelectorAll(".saved-route-card details[open]")].map(el=>el.dataset.routeId));
  const openMenus=new Set([...list.querySelectorAll(".saved-place-actions:not(.hidden)")].map(el=>el.dataset.placeId));
  list.replaceChildren();
  const query = $("saved-search").value.trim().toLocaleLowerCase();
  const categoryNames=[...new Set((savedRecords?.[savedTab] || [])
    .map(item=>item.category).filter(name=>typeof name==="string"&&name.trim()))].sort();
  const categoryMenu=$("saved-categories");
  if (!categoryNames.includes(savedCategories[savedTab])) savedCategories[savedTab]=null;
  categoryMenu.replaceChildren();
  categoryMenu.classList.toggle("hidden",categoryNames.length===0);
  if (categoryNames.length) {
    for (const name of [null,...categoryNames]) {
      const option=savedAction(name || "所有分類",()=>{
        savedCategories[savedTab]=name;
        savedSortMenu.open=false;
        list.scrollTop=0;
        renderSaved();
        savedSortTrigger.focus();
      });
      option.setAttribute("aria-pressed",String(savedCategories[savedTab]===name));
      categoryMenu.append(option);
    }
  }
  const places = (savedRecords?.places || []).filter(item =>
    (!savedCategories.places||item.category===savedCategories.places) &&
    [item.name,item.countryName,item.city,item.countryCode]
      .some(value=>String(value||"").toLocaleLowerCase().includes(query)));
  const routes = (savedRecords?.routes||[]).filter(item=>
    (!savedCategories.routes||item.category===savedCategories.routes) &&
    String(item.name||"").toLocaleLowerCase().includes(query));
  visibleSavedItems={library:savedTab,items:savedTab==="places" ? places : routes};
  $("saved-manage").disabled=!visibleSavedItems.items.length;
  $("saved-tab-places").textContent="地點（"+places.length+"）";
  $("saved-tab-routes").textContent="路線（"+routes.length+"）";
  for(const [tab,items] of [["places",places],["routes",routes]]) {
    const sort=savedSorts[tab];
    if(sort==="newest") items.sort((a,b)=>(b.createdAtMillis||0)-(a.createdAtMillis||0));
    if(sort==="name") items.sort(compareSavedNames);
    $("saved-tab-"+tab).setAttribute("aria-pressed",String(savedTab===tab));
  }
  for(const option of savedSortOptions) {
    const sort=option.dataset.sort;
    option.classList.toggle("hidden",sort==="existing"&&savedTab==="places");
    option.setAttribute("aria-pressed",String(sort===savedSorts[savedTab]));
  }
  $("saved-group-country").classList.toggle("hidden",savedTab!=="places");
  $("saved-group-country").setAttribute("aria-pressed",String(savedPlacesGroupedByCountry));
  if (!savedRecords) {list.textContent="正在讀取收藏…";return;}
  if(savedTab==="places") {
    const countryHeadings=new Map();
    if(savedPlacesGroupedByCountry) {
      const groups=new Map();
      for(const place of places) {
        const code=String(place.countryCode||"").trim();
        const country=/^[A-Za-z]{2}$/.test(code) ? code.toUpperCase() : "";
        if(!groups.has(country)) groups.set(country,[]);
        groups.get(country).push(place);
      }
      const knownGroups=[...groups.entries()].filter(([code])=>code);
      if(groups.has("")) knownGroups.push(["",groups.get("")]);
      places.length=0;
      for(const [code,group] of knownGroups) {
        const heading=code ? group.find(item=>typeof item.countryName==="string"&&item.countryName.trim())?.countryName.trim() || code
          : "未知國家或地區";
        countryHeadings.set(group[0].id,heading);
        places.push(...group);
      }
    }
    const formatClock = createDestinationTimeBatch();
    for (const place of places) {
      if (!Number.isFinite(place?.position?.lat) ||
          !Number.isFinite(place?.position?.lon)) continue;
      const countryHeading=countryHeadings.get(place.id);
      if(countryHeading) {
        const heading=labelledText(countryHeading,"h3");
        heading.className="saved-country-heading";
        list.append(heading);
      }
      const card=document.createElement("article"); card.className="saved-card saved-place-card";
      const name=place.name||"未命名位置";
      const coordinate=place.position.lat.toFixed(6)+", "+place.position.lon.toFixed(6);
      const view=document.createElement("button");view.type="button";view.className="saved-place-select";
      view.setAttribute("aria-label","在地圖選取「"+name+"」，不會移動手機 GPS");
      const top=document.createElement("span");top.className="saved-place-top";
      top.append(countryFlag(place.countryCode));
      const title=labelledText(name,"strong");title.className="saved-place-name";title.title=name;top.append(title);
      const clockRow=document.createElement("span");clockRow.className="saved-clock-row";
      const icon=labelledText("◷","span");icon.setAttribute("aria-hidden","true");
      const clock=labelledText(formatClock(place.timeZoneId,place.countryCode),"span");
      clock.className="saved-clock";clock.dataset.timeZone=place.timeZoneId||"";
      clock.dataset.countryCode=place.countryCode||"";clock.title="收藏地點當地日期及時間";
      clockRow.append(icon,clock);top.append(clockRow);
      const bottom=labelledText(coordinate,"span");bottom.className="saved-place-coordinate";
      view.append(top,bottom);
      view.addEventListener("click",()=>{
        showCoordinate(place.position);selectMode("TELEPORT");
        $("saved-dialog").close();focusMapPosition(place.position,15);
        setMessage("已選取收藏位置；沒有自動瞬移");
      });
      const more=document.createElement("button");more.type="button";more.className="saved-place-more";
      more.textContent="⋯";more.setAttribute("aria-label",name+" 的更多操作");
      const actions=document.createElement("div");actions.className="saved-place-actions";
      actions.dataset.placeId=String(place.id);
      const expanded=openMenus.has(String(place.id));actions.classList.toggle("hidden",!expanded);
      more.setAttribute("aria-expanded",String(expanded));
      more.addEventListener("click",()=>{
        const open=actions.classList.contains("hidden");
        list.querySelectorAll(".saved-place-actions").forEach(el=>el.classList.add("hidden"));
        list.querySelectorAll(".saved-place-more").forEach(el=>el.setAttribute("aria-expanded","false"));
        actions.classList.toggle("hidden",!open);more.setAttribute("aria-expanded",String(open));
      });
      actions.append(savedAction("改名",async()=>{
        const proposed=prompt("修改收藏地點名稱",name);
        if(proposed===null)return;
        const next=proposed.trim();
        if(!next||next.length>80){$("saved-enrich-status").textContent="地點名稱需為 1 到 80 字";return;}
        if(await act("/api/saved/place/rename",{id:place.id,name:next}))await refreshSaved();
      }),savedAction("複製座標",()=>copySavedCoordinate(coordinate)));
      if(!place.countryCode||!place.countryName||!place.city||!place.timeZoneId||clock.textContent==="—/— —:—")
        actions.append(savedAction("補齊此地點資料",()=>enrichSavedPlaces(place.id)));
      const remove=savedAction("刪除",async()=>{
        if(!confirm("確定刪除「"+name+"」？不會變更 GPS"))return;
        if(await act("/api/saved/place/delete",{id:place.id}))await refreshSaved();
      });
      remove.classList.add("danger");actions.append(remove);card.append(view,more,actions);list.append(card);
    }
    if (!places.length) list.append(labelledText("沒有符合條件的收藏地點"));
  } else {
    for(const route of routes){
      const card=document.createElement("article");card.className="saved-card saved-route-card";
      const name=route.name||"未命名路線";
      const info=document.createElement("div");info.className="saved-route-info";
      info.append(labelledText(name,"strong"),labelledText((route.stops||[]).length+" 個路點","small"));
      const more=document.createElement("details");
      more.name="saved-route-options";more.dataset.routeId=String(route.id);
      more.open=openRouteIds.has(more.dataset.routeId);
      const toggle=labelledText("⋯","summary");toggle.setAttribute("aria-label",name+" 的更多操作");
      const actions=document.createElement("div");actions.className="saved-route-actions";
      more.append(toggle,actions);
      card.append(info,savedAction("載入",async()=>{
        if (!confirm("從手機目前位置載入「"+name+"」，並替換目前路線草稿？")) return;
        if(await act("/api/saved/load",{id:route.id,expectedRevision:latest?.routeRevision})){
          $("saved-dialog").close();selectMode("ROUTE");
          setMessage("收藏路線已載入，請先預覽步行道路");
        }
      }),more);
      const originalStart = route.origin || route.stops?.[0];
      if (originalStart) actions.append(savedAction("選取原起點",()=>{
        $("saved-dialog").close();
        selectMode("TELEPORT");
        showCoordinate(originalStart);
        focusMapPosition(originalStart);
        setMessage("已選取收藏的原起點，按瞬移並確認後即可前往");
      }));
      actions.append(savedAction("改名",async()=>{
        const proposed=prompt("修改收藏路線名稱",name);
        if(proposed===null)return;
        const next=proposed.trim();
        if(!next||next.length>60){$("saved-enrich-status").textContent="路線名稱需為 1 到 60 字";return;}
        await changeSavedRoute("rename",{id:route.id,name:next});
      }));
      const remove=savedAction("刪除",async()=>{
        if(confirm("確定刪除「"+name+"」？不會變更目前草稿或定位。")) await changeSavedRoute("delete",{id:route.id});
      });remove.classList.add("danger");actions.append(remove);
      list.append(card);
    }
    if (!routes.length) list.append(labelledText("沒有符合條件的收藏路線"));
  }
  list.scrollTop=previousScroll;
}
async function refreshSaved() {
  if (!token || !$("saved-dialog").open) return;
  const session=token;
  if (!savedRecords) $("saved-list").textContent="正在讀取收藏…";
  try {
    const records=await call("/api/saved");
    if (session!==token || !$("saved-dialog").open) return;
    savedRecords=records;
    renderSaved();
    $("saved-enrich-status").textContent=savedRecords.enrichmentNote||"";
    $("saved-enrich-button").disabled=!!savedRecords.enrichmentBusy;
  } catch(error) {
    if (session===token && $("saved-dialog").open)
      $("saved-enrich-status").textContent=error.message||"無法讀取收藏";
  }
}
let pendingSavedPoint=null, savedLookupId=null, savedLookupGeneration=0;
let savingRoute=false;
async function changeSavedRoute(action,body) {
  try {
    const result=await call("/api/saved/route/"+action,"POST",body);
    if($("saved-dialog").open) {
      await refreshSaved();
      $("saved-enrich-status").textContent=result.message||"已更新收藏路線";
    }
    setMessage(result.message||"已更新收藏路線");
    return true;
  } catch(error) {
    const text=error.message||"無法更新收藏路線";
    if($("saved-dialog").open)$("saved-enrich-status").textContent=text;
    setMessage(text);return false;
  }
}
async function saveCurrentRoute() {
  if(savingRoute||routeEditingBusy()||!latest?.routeStops?.length||!latest?.origin){setMessage("請先設定起點及路點，再收藏路線");return;}
  const expectedRevision=latest.routeRevision;
  const value=prompt("收藏路線名稱（儲存起點、路點與循環設定）","");
  if(value===null)return;
  const name=value.trim();
  if(!name||name.length>60){setMessage("路線名稱需為 1 到 60 字");return;}
  savingRoute=true;
  try {await changeSavedRoute("add",{name,expectedRevision});}
  finally{savingRoute=false;}
}
$("save-route").addEventListener("click",saveCurrentRoute);
$("saved-add-button").addEventListener("click",async()=>{
  if ($("saved-add-button").disabled) return;
  if(savedTab==="routes"){await saveCurrentRoute();return;}
  await savePlace();
});
async function savePlace(point = null) {
  if ($("saved-add-button").disabled) return;
  pendingSavedPoint=null;savedLookupId=null;
  $("saved-editor").classList.add("hidden");
  const button = $("saved-add-button");
  const previousLabel = button.textContent;
  const generation=++savedLookupGeneration;
  const isCurrent=()=>generation===savedLookupGeneration&&$("saved-dialog").open;
  button.disabled = true;
  button.textContent = "…";
  try {
    if (!point) {
      const state=await call("/api/state");
      if (!isCurrent()) return;
      if (!state.mockActive || !Number.isFinite(state.position?.lat) ||
          !Number.isFinite(state.position?.lon)) {
        $("saved-enrich-status").textContent="目前沒有模擬位置，可在地圖按右鍵收藏指定地點";
        return;
      }
      point=state.position;
    }
    pendingSavedPoint={lat:point.lat,lon:point.lon};
    const fallback="位置 "+point.lat.toFixed(5)+", "+point.lon.toFixed(5);
    $("saved-new-position").textContent="GPS: "+point.lat.toFixed(6)+", "+point.lon.toFixed(6);
    $("saved-new-name").value=fallback;
    selectSavedTab("places");
    $("saved-enrich-status").textContent = "正在查詢地標、國家、城市與時區；完成後自動收藏";
    const request=await call("/api/saved/place/lookup","POST",point);
    if(!isCurrent()) return;
    savedLookupId=request.lookupId;
    for(let i=0;i<24;i++){
      await pause(800);
      if(!isCurrent()) return;
      const result=await call("/api/saved/place/lookup/status","POST",{
        lookupId:savedLookupId
      });
      if(!isCurrent()) return;
      if(result.status!=="ready")continue;
      const name=String(result.name||fallback).trim().slice(0,80)||fallback;
      await call("/api/saved/place/add","POST",{
        ...point,name,lookupId:savedLookupId
      });
      if(!isCurrent()) return;
      pendingSavedPoint=null;savedLookupId=null;
      await refreshSaved();
      if(!isCurrent()) return;
      const placeDetails=[result.countryName || result.countryCode,
        result.city].filter(Boolean).join(" · ");
      $("saved-enrich-status").textContent = name===fallback
        ? "已用座標名稱收藏；可用「補齊舊收藏資訊」再查地名"
        : "已自動命名並收藏「"+name+"」"+(placeDetails?" · "+placeDetails:"");
      return;
    }
    // Only a genuinely failed/timed-out lookup needs the manual fallback.
    savedLookupId=null;
    $("saved-editor").classList.remove("hidden");
    $("saved-new-status").textContent="地名查詢尚未完成，可改名或用座標收藏";
    $("saved-enrich-status").textContent="未取得地名；請確認備用名稱後儲存";
  }catch(error){
    if (!isCurrent()) return;
    if (pendingSavedPoint && token) {
      savedLookupId=null;
      $("saved-editor").classList.remove("hidden");
      $("saved-new-status").textContent=error.message||"地名查詢失敗，可手動輸入";
    } else {
      $("saved-enrich-status").textContent=error.message||
        "無法取得目前的模擬位置";
    }
  }finally{
    button.disabled=false;
    button.textContent=previousLabel;
  }
}
$("saved-cancel").addEventListener("click",()=>{
  savedLookupGeneration++;
  pendingSavedPoint=null;savedLookupId=null;
  $("saved-editor").classList.add("hidden");
});
$("saved-save").addEventListener("click",async()=>{
  if(!pendingSavedPoint){
    $("saved-new-status").textContent="請先選取收藏座標";return;
  }
  const name=$("saved-new-name").value.trim();
  if(!name||name.length>80){
    $("saved-new-status").textContent="收藏名稱必須介於 1 到 80 字";return;
  }
  $("saved-save").disabled=true;
  try {
    await call("/api/saved/place/add","POST",{
      ...pendingSavedPoint,name,lookupId:savedLookupId
    });
    savedLookupGeneration++;
    pendingSavedPoint=null;savedLookupId=null;
    $("saved-editor").classList.add("hidden");
    await refreshSaved();
    $("saved-enrich-status").textContent="已儲存收藏，不會改變手機 GPS";
  } catch(error){
    $("saved-new-status").textContent=error.message||"儲存失敗";
  }finally{$("saved-save").disabled=false;}
});
$("saved-enrich-button").addEventListener("click",()=>enrichSavedPlaces());
async function enrichSavedPlaces(id){
  if($("saved-enrich-button").disabled)return;
  $("saved-enrich-button").disabled=true;
  try {
    const result=await call("/api/saved/place/enrich","POST",id==null?{}:{id});
    $("saved-enrich-status").textContent=result.message||
      "正在補齊缺少的國家、城市與時區";
    // Bound polling. Preserve scroll and expanded cards while metadata updates.
    for(let i=0;i<50&&$("saved-dialog").open;i++){
      await pause(1500);
      savedRecords=await call("/api/saved");
      renderSaved();
      $("saved-enrich-status").textContent=savedRecords.enrichmentNote||"";
      if(!savedRecords.enrichmentBusy)break;
    }
  }catch(error){
    $("saved-enrich-status").textContent=error.message||"資料補齊失敗";
  }finally{$("saved-enrich-button").disabled=false;}
}
function openSavedPlaces() {
  savedRecords=null;
  savedLookupGeneration++;
  pendingSavedPoint=null;savedLookupId=null;
  $("saved-editor").classList.add("hidden");
  $("saved-enrich-status").textContent="";
  $("saved-dialog").showModal();
  $("saved-search").value="";
  $("saved-help").classList.add("hidden");
  $("saved-help-toggle").setAttribute("aria-expanded","false");
  selectSavedTab("places");
  refreshSaved();
}
$("show-saved").addEventListener("click",openSavedPlaces);
$("close-saved").addEventListener("click",()=>$("saved-dialog").close());
$("saved-search").addEventListener("input",renderSaved);
$("saved-tab-places").addEventListener("click",()=>selectSavedTab("places"));
$("saved-tab-routes").addEventListener("click",()=>selectSavedTab("routes"));
savedSortMenu.addEventListener("toggle",positionSavedSort);
window.addEventListener("resize",positionSavedSort);
$("saved-dialog").addEventListener("close",()=>{savedSortMenu.open=false;});
for(const option of savedSortOptions) option.addEventListener("click",()=>{
  savedSorts[savedTab]=option.dataset.sort;
  savedSortMenu.open=false;
  $("saved-list").scrollTop=0;
  renderSaved();
  savedSortTrigger.focus();
});
$("saved-group-country").addEventListener("click",()=>{
  savedPlacesGroupedByCountry=!savedPlacesGroupedByCountry;
  savedSortMenu.open=false;
  $("saved-list").scrollTop=0;
  renderSaved();
  savedSortTrigger.focus();
});
$("saved-dialog").addEventListener("pointerdown",event=>{
  if(!savedSortMenu.contains(event.target)) savedSortMenu.open=false;
});
$("saved-dialog").addEventListener("cancel",event=>{
  if(!savedSortMenu.open) return;
  event.preventDefault();
  savedSortMenu.open=false;
  savedSortTrigger.focus();
});
$("saved-help-toggle").addEventListener("click",()=>{
  const open=$("saved-help").classList.toggle("hidden")===false;
  $("saved-help-toggle").setAttribute("aria-expanded",String(open));
});
// Update at the actual minute boundary without rebuilding the list.
function scheduleSavedClockRefresh() {
  setTimeout(()=>{if(!document.hidden)refreshSavedClocks();scheduleSavedClockRefresh();},
    60000-Date.now()%60000);
}
scheduleSavedClockRefresh();
restoreBrowserSession();
setInterval(() => { updateSessionExpiry(); clearExpiredRealSnapshot(); },1000);
setInterval(() => { if (!document.hidden && connected && token) refresh(); }, 2000);
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) {
    clearExpiredRealSnapshot();
    refreshSavedClocks();
    if (token) refresh();
  }
});
