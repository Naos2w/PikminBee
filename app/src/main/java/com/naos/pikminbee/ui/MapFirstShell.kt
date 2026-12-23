package com.naos.pikminbee.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import android.graphics.Bitmap
import com.naos.pikminbee.domain.WalkingProgressSnapshot
import com.naos.pikminbee.domain.RoutePointDraft
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.AlertDialog
import com.naos.pikminbee.lan.LanStatus
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pixel-diff reference: PikminBee-V4-A-Naos-LiquidGlassV3-20261120.fig
 * Naos Universal V1.0 tokens · iOS Liquid Glass V3 optical reference.
 *
 * The map owns the entire viewport. No navigation drawer, full-screen drag
 * detector, or BottomSheetScaffold over the map's gesture area. Only dedicated
 * controls consume touches. Glass captures the map's own idle screenshot,
 * never another app's pixels. Uses opaque Compose controls for fluid map gestures.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapFirstShell(
    dark: Boolean,
    controlsVisible: Boolean = true,
    modeIndex: Int,
    modeTitle: String,
    routeHint: String,
    locationWarning: String?,
    message: String,
    coordinateInput: String,
    coordinateInputDismissToken: Int = 0,
    onCoordinateChange: (String) -> Unit,
    onCoordinateTeleport: () -> Unit,
    onCurrentLocation: () -> Unit,
    onFavourites: () -> Unit,
    openDetailsRequest: Int = 0,
    closeDetailsRequest: Int = 0,
    onMode: (Int) -> Unit,
    onSettings: () -> Unit,
    onWifiSettings: () -> Unit,
    overlayVisible: Boolean,
    onToggleOverlay: () -> Unit,
    onPermissions: () -> Unit,
    mapExplore: Boolean,
    onCloseExplore: () -> Unit,
    mapContent: @Composable (focusScrollYPx: Int) -> Unit,
    modeContent: @Composable () -> Unit,
    backdrop: Bitmap? = null,
    routeStopsCount: Int = 0,
    walkingProgress: WalkingProgressSnapshot = WalkingProgressSnapshot(),
    walkEstimatedSteps: Long = 0L,
    walkStopped: Boolean = false,
    routeArrivalConfirmed: Boolean = false,
    routeSpeedKmh: Double = 0.0,
    routeActive: Boolean = false,
    routePaused: Boolean = false,
    routeCameraAvailable: Boolean = false,
    routeCameraFollowing: Boolean = false,
    onToggleRouteCameraFollow: () -> Unit = {},
    routePreviewReady: Boolean = false,
    routePreviewStale: Boolean = false,
    onReverseDraft: (() -> Unit)? = null,
    restoreDraftLabel: String = "復原載入前的草稿",
    onRestoreDraft: (() -> Unit)? = null,
    routePlanning: Boolean = false,
    routeSnapMetres: Double = 0.0,
    onSaveDraft: () -> Unit,
    onRouteUndo: () -> Unit = {},
    onRoutePrimary: () -> Unit = {},
    onRouteStop: () -> Unit = {},
) {
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var helpOpen by rememberSaveable { mutableStateOf(false) }
    val lan by LanStatus.display.collectAsState()
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            detailsOpen = false
            helpOpen = false
        }
    }
    LaunchedEffect(openDetailsRequest) {
        if (controlsVisible && openDetailsRequest > 0) detailsOpen = true
    }
    LaunchedEffect(closeDetailsRequest) {
        if (closeDetailsRequest > 0) detailsOpen = false
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val detailsScrollState = rememberScrollState()
    LaunchedEffect(modeIndex, detailsOpen) {
        // A page change inside the open details sheet starts at the top.
        if (detailsOpen) detailsScrollState.scrollTo(0)
    }
    val p = NaosDesignSystem.palette(LocalNaosVisualState.current.family, dark)
    val configuration = LocalConfiguration.current
    val heightDp = configuration.screenHeightDp
    val active = modeIndex.coerceIn(0, 1)
    // Ongoing walking must remain controllable even after changing map tabs.
    val routePanel = active == 1
    val showQuick = routePanel || routeActive
    val routeExpanded = routePanel && detailsOpen
    val shortRouteLayout = routePanel && heightDp < 360 && configuration.screenWidthDp >= 460
    val toolbarVisible = !shortRouteLayout || !routeExpanded
    BackHandler(enabled = controlsVisible && routeExpanded) { detailsOpen = false }
    val density = LocalDensity.current
    val cameraFollowControl: @Composable (Modifier) -> Unit = { modifier ->
        IconButton(
            onClick = onToggleRouteCameraFollow,
            modifier = modifier
                .background(if (routeCameraFollowing) p.accent else Color.Transparent,
                    RoundedCornerShape(16.dp))
                .semantics {
                    contentDescription = if (routeCameraFollowing)
                        "停止跟隨目前位置" else "跟隨目前位置（僅移動地圖）"
                },
        ) {
            Text(if (routeCameraFollowing) "跟隨中" else "跟隨", maxLines = 1,
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = if (routeCameraFollowing) Color.White else p.ink)
        }
    }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        var toolbarHeight by remember { mutableIntStateOf(0) }
        var dockHeight by remember { mutableIntStateOf(0) }
        var walkCardHeight by remember { mutableIntStateOf(0) }
        val bottomControls = if (showQuick) maxOf(dockHeight, walkCardHeight) else dockHeight
        val topControls = if (toolbarVisible) toolbarHeight else 0
        mapContent(if (controlsVisible) (bottomControls - topControls) / 2 else 0)
        if (controlsVisible && (!detailsOpen || routePanel)) {

        // Bottom dock: 14dp side margins, 78dp body. The map remains fully
        // interactive above and to either side of the visible controls.
        MapGlass(
            dark, Modifier.align(Alignment.BottomCenter)
                .onSizeChanged { dockHeight = it.height }
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            backdrop,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)) {
                if (!routePanel) Box(
                    Modifier.fillMaxWidth().height(28.dp)
                        .pointerInput(Unit) {
                            var movement = 0f
                            detectVerticalDragGestures(
                                onDragStart = { movement = 0f },
                                onVerticalDrag = { change, drag ->
                                    movement += drag
                                    if (movement < -14.dp.toPx()) {
                                        change.consume()
                                        detailsOpen = true
                                    }
                                },
                            )
                        }
                        .clickable { detailsOpen = true }
                        .semantics { contentDescription = "向上展開模式詳細設定" },
                    contentAlignment = Alignment.Center,
                ) {
                    PanelChevron(up = true, color = p.readableSecondary)
                }
                MapModeTabs(
                    active = active,
                    palette = p,
                    onMode = { index -> if (index != active) detailsOpen = false; onMode(index) },
                    onSettings = onSettings,
                    height = if (shortRouteLayout) 48.dp else 55.dp,
                )
                locationWarning?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }

        if (showQuick) {
            val compactHeight = when {
                routeActive || walkStopped -> 162.dp
                shortRouteLayout -> 100.dp
                else -> 118.dp
            }
            val expandedHeight = (heightDp.dp * (if (shortRouteLayout) .62f else .48f))
                .coerceAtLeast(compactHeight)
            var dragHeight by remember(active, controlsVisible) { mutableStateOf<Dp?>(null) }
            val panelHeight by animateDpAsState(
                targetValue = dragHeight ?: if (routeExpanded) expandedHeight else compactHeight,
                animationSpec = if (dragHeight != null) androidx.compose.animation.core.snap()
                    else androidx.compose.animation.core.tween(NaosDesignSystem.FAST_MS),
                label = "route-panel-height",
            )
            val activeWalking = routeActive
            val modeStopsCount = routeStopsCount
            MapGlass(
                dark,
                Modifier.align(Alignment.BottomCenter).onSizeChanged { walkCardHeight = it.height }
                    .padding(start = 15.dp, end = 15.dp, bottom = with(density) { dockHeight.toDp() })
                    .then(if (routePanel) (if (routeExpanded || dragHeight != null) Modifier.height(panelHeight) else Modifier.heightIn(min = panelHeight)) else Modifier),
                backdrop,
            ) {
                Column(Modifier.fillMaxWidth().pointerInput(Unit) { /* Keep blank panel space above the map in hit testing. */ }.padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (routePanel) {
                    val handle = Modifier.fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                dragHeight = ((dragHeight ?: panelHeight) - with(density) { delta.toDp() })
                                    .coerceIn(compactHeight, expandedHeight)
                            },
                            onDragStopped = { velocity ->
                                val height = dragHeight
                                if (height != null) detailsOpen = when {
                                    velocity < -with(density) { 220.dp.toPx() } -> true
                                    velocity > with(density) { 220.dp.toPx() } -> false
                                    else -> height > (compactHeight + expandedHeight) / 2
                                }
                                dragHeight = null
                            },
                        )
                        .clickable { detailsOpen = !detailsOpen }
                        .semantics { contentDescription = if (detailsOpen) "收合路徑面板" else "展開路徑面板" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).then(handle).height(if (routeExpanded) 48.dp else 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Spacer(Modifier.size(32.dp, 4.dp).background(p.muted, RoundedCornerShape(2.dp)))
                            if (routeExpanded) Text("路徑草稿 · ${routeStopsCount} 個路點", color = p.ink,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (routeExpanded) {
                            onRestoreDraft?.let { restore ->
                                TextButton(onClick = restore,
                                    modifier = Modifier.semantics { contentDescription = restoreDraftLabel }) {
                                    Text("復原", fontSize = 12.sp)
                                }
                            }
                            IconButton(onClick = onSaveDraft, enabled = !routePlanning && !routeActive && routeStopsCount > 0,
                                modifier = Modifier.semantics { contentDescription = "收藏路線" }) {
                                NaosModeIcon(3, p.ink)
                            }
                            var menuOpen by remember { mutableStateOf(false) }
                            Box {
                                TextButton(onClick = { menuOpen = true },
                                    modifier = Modifier.semantics { contentDescription = "更多路徑操作" }) { Text("⋯") }
                                androidx.compose.material3.DropdownMenu(menuOpen, { menuOpen = false }) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("反轉方向") },
                                        leadingIcon = { NaosActionIcon(NaosActionGlyph.REVERSE, if (onReverseDraft != null) p.ink else p.muted) },
                                        enabled = onReverseDraft != null,
                                        onClick = { menuOpen = false; onReverseDraft?.invoke() },
                                    )
                                    for ((title, action) in listOf(
                                        "操作說明" to { helpOpen = true },
                                        (if (overlayVisible) "隱藏懸浮控制" else "開啟懸浮控制") to onToggleOverlay,
                                        "檢查權限" to onPermissions,
                                    )) androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(title) }, onClick = { menuOpen = false; action() })
                                }
                            }
                        }
                    }
                }
                if (routeExpanded) {
                    modeContent()
                } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f).then(if (routePanel) Modifier.clickable { detailsOpen = true } else Modifier)) {
                        if (!shortRouteLayout || activeWalking || walkStopped) Text(
                            when {
                                activeWalking && routePaused -> "已暫停 · 本次估算"
                                activeWalking -> "行走中 · 本次估算"
                                walkStopped && routeArrivalConfirmed -> "已抵達終點 · 本次估算"
                                walkStopped -> "已結束 · 本次估算"
                                else -> "路線草稿"
                            },
                            color = p.readableSecondary, fontSize = 11.sp, maxLines = 1,
                        )
                        Text(
                            when {
                                activeWalking || walkStopped -> "${walkEstimatedSteps} 步"
                                routePlanning -> "正在規劃…"
                                routePreviewReady -> "已規劃 · 請確認"
                                else -> "${modeStopsCount} 個路點"
                            },
                            color = if (activeWalking) Color(
                                if (routePaused) BeeActionColors.PAUSED_BLUE
                                else BeeActionColors.START_GREEN
                            ) else p.ink,
                            fontSize = if (activeWalking || walkStopped) 17.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.semantics {
                                if (activeWalking || walkStopped) {
                                    contentDescription = "本次模擬行走估算 ${walkEstimatedSteps} 步"
                                }
                            },
                        )
                    }
                    Surface(
                        onClick = if (activeWalking) onRouteStop else onRouteUndo,
                        enabled = activeWalking || (!routePlanning && modeStopsCount > 0),
                        shape = RoundedCornerShape(13.dp),
                        color = if (activeWalking)
                            Color(BeeActionColors.STOP_RED) else p.soft,
                        contentColor = if (activeWalking)
                            Color(BeeActionColors.ON_DANGER) else p.ink,
                        modifier = Modifier.size(48.dp).semantics {
                            contentDescription = if (activeWalking) "停止" else "撤銷最後加入的路點"
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            NaosActionIcon(
                                if (activeWalking) NaosActionGlyph.STOP else NaosActionGlyph.UNDO,
                                if (activeWalking) Color(BeeActionColors.ON_DANGER) else p.ink,
                            )
                        }
                    }
                    Surface(
                        onClick = onRoutePrimary,
                        enabled = activeWalking || routePlanning || modeStopsCount > 0,
                        shape = RoundedCornerShape(13.dp),
                        color = if (activeWalking && !routePaused) Color(BeeActionColors.PAUSE_AMBER)
                            else if (!activeWalking && !routePreviewReady) p.accent
                            else Color(BeeActionColors.START_GREEN),
                        contentColor = if (!activeWalking && !routePreviewReady) p.onAccent
                            else Color(BeeActionColors.ON_BRIGHT),
                        modifier = if (activeWalking) Modifier.size(48.dp).semantics {
                            contentDescription = if (routePaused) "繼續" else "暫停"
                        } else Modifier.height(48.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                            val controlInk = if (!activeWalking && !routePreviewReady) p.onAccent
                                else Color(BeeActionColors.ON_BRIGHT)
                            NaosActionIcon(
                                when {
                                    activeWalking && !routePaused -> NaosActionGlyph.PAUSE
                                    activeWalking || routePreviewReady -> NaosActionGlyph.PLAY
                                    else -> NaosActionGlyph.PLAN
                                },
                                controlInk,
                            )
                            if (!activeWalking) Text(when {
                                routePlanning -> "取消規劃"
                                routePreviewReady -> "開始"
                                routePreviewStale -> "重新規劃"
                                else -> "規劃"
                            }, color = controlInk,
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                onRestoreDraft?.let { restore ->
                    androidx.compose.material3.TextButton(onClick = restore) { Text(restoreDraftLabel) }
                }
                if (!activeWalking && walkStopped && routeArrivalConfirmed) {
                    Text("路線已完成 · 手機已確認抵達終點", color = Color(BeeActionColors.START_GREEN),
                        fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                if (!activeWalking && routePreviewReady && routeSnapMetres > 40.0) {
                    Text("路點最大吸附 ${routeSnapMetres.toInt()} 公尺 · 開始前會再次確認",
                        color = p.readableSecondary, fontSize = 11.sp, maxLines = 1)
                } else if (!activeWalking && message.isNotBlank()) {
                    Text(message, color = if (message.contains("失敗") || message.contains("無法"))
                        Color(BeeActionColors.STOP_RED) else p.readableSecondary,
                        fontSize = 11.sp, maxLines = if (shortRouteLayout) 1 else 3)
                }
                if (activeWalking && walkingProgress.totalMetres > 0.0) {
                    val total = walkingProgress.totalMetres / 1000.0
                    val done = walkingProgress.travelledMetres / 1000.0
                    Text(
                        "路段 ${walkingProgress.activeLegLabel} · " +
                            String.format(Locale.US, "%.2f / %.2f km", done, total),
                        color = p.ink, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2,
                    )
                    Text(
                        "${walkingProgress.waypointCount.coerceAtLeast(modeStopsCount)} 點 · " +
                            (com.naos.pikminbee.domain.RouteSurfaceStatusPolicy.appliedRouteSpeedLabel(
                                if (routePaused) com.naos.pikminbee.domain.WalkPhase.PAUSED
                                else com.naos.pikminbee.domain.WalkPhase.MOVING, routeSpeedKmh)
                                ?: "速度待確認") +
                            (if (routeSpeedKmh.isFinite() && routeSpeedKmh > 0.0)
                                (if (routePaused) " · 繼續後約需 " else " · 剩餘約 ") +
                                    "${(walkingProgress.remainingSeconds + 59L) / 60L} 分鐘"
                            else " · ETA 待確認"),
                        color = p.readableSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2,
                    )
                    Box(Modifier.fillMaxWidth().height(4.dp)
                        .background(p.soft, RoundedCornerShape(4.dp))) {
                        Box(Modifier.fillMaxWidth(walkingProgress.fraction).height(4.dp)
                            .background(p.accent, RoundedCornerShape(4.dp)))
                    }
                }
                }
                }
            }
        }

        if (toolbarVisible) CoordinateTopBar(
            value = coordinateInput,
            onValueChange = onCoordinateChange,
            onTeleport = onCoordinateTeleport,
            onFavourites = onFavourites,
            teleportEnabled = active == 0,
            dismissEditingToken = coordinateInputDismissToken,
            editingBlocked = detailsOpen,
            modeTitle = modeTitle,
            routeHint = routeHint,
            onToggleOverlay = onToggleOverlay,
            overlayVisible = overlayVisible,
            dark = dark,
            modifier = Modifier.align(Alignment.TopCenter)
                .onSizeChanged { toolbarHeight = it.height }
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            backdrop = backdrop,
            trailingActions = {
                if (shortRouteLayout) {
                    if (routeCameraAvailable) cameraFollowControl(Modifier.size(48.dp))
                    IconButton(
                        onClick = { detailsOpen = false; onCurrentLocation() },
                        modifier = Modifier.size(48.dp).semantics {
                            contentDescription = "地圖移至目前位置，不會瞬移"
                        },
                    ) { NaosModeIcon(4, p.ink, Modifier.size(24.dp)) }
                }
            },
        )

        if (toolbarVisible && (lan.active || lan.connection.phase.name == "ERROR")) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding()
                    .padding(top = 85.dp, end = 16.dp).clickable { onWifiSettings() },
                color = p.surface, shape = RoundedCornerShape(12.dp),
            ) {
                Text("電腦遙控 · " + lan.connection.label, color = p.ink,
                    fontSize = 11.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
            }
        }

        if (!routeExpanded && !shortRouteLayout) Column(
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp,
                    bottom = if (showQuick && walkCardHeight > 0) with(density) { walkCardHeight.toDp() } + 4.dp
                    else maxOf(132.dp, with(density) { dockHeight.toDp() } + 4.dp)),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (routeCameraAvailable) {
                MapGlass(dark, Modifier.size(52.dp), backdrop) {
                    cameraFollowControl(Modifier.fillMaxSize())
                }
            }
            CurrentLocationMapButton(
                onClick = { detailsOpen = false; onCurrentLocation() },
                dark = dark,
                backdrop = backdrop,
            )
        }
        }
    }

    if (controlsVisible && helpOpen) AlertDialog(
        onDismissRequest = { helpOpen = false },
        title = { Text("$modeTitle 操作說明") },
        text = { Text(if (active == 0)
            "在地圖選點或貼上 DD、DMS、DDM 座標，確認後才會瞬移。書籤可收藏位置；恢復真實 GPS 會停止模擬。"
            else "依序點地圖加入路點，最多 ${RoutePointDraft.MAX_STOPS} 點，循環 ${RoutePointDraft.MAX_LOOP_STOPS} 點。先規劃道路並確認預覽，再開始。長按左側手柄拖移路點，點座標查看，右側刪除。規劃、行走或暫停時路點唯讀。") },
        confirmButton = { TextButton(onClick = { helpOpen = false }) { Text("關閉") } },
    )
    if (controlsVisible && detailsOpen && !routePanel) {
        ModalBottomSheet(
            onDismissRequest = { detailsOpen = false },
            sheetState = sheetState,
            contentWindowInsets = {
                if (active == 1) WindowInsets(0, 0, 0, 0)
                else androidx.compose.material3.BottomSheetDefaults.windowInsets
            },
            dragHandle = {
                IconButton(onClick = { scope.launch {
                    sheetState.hide()
                    if (!sheetState.isVisible) detailsOpen = false
                } }, modifier = Modifier.size(48.dp).semantics { contentDescription = "收合面板，返回地圖" }) {
                    PanelChevron(up = false, color = p.readableSecondary)
                }
            },
            containerColor = p.surface,
            contentColor = p.ink,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(modeTitle,
                    modifier = Modifier.weight(1f), color = p.ink,
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { helpOpen = true },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "目前模式操作說明" }) {
                    Text("?", fontSize = 20.sp, color = p.ink)
                }
                IconButton(
                    onClick = onToggleOverlay,
                    modifier = Modifier.size(48.dp)
                        .background(if (overlayVisible) p.soft else Color.Transparent,
                            RoundedCornerShape(14.dp))
                        .semantics { contentDescription = if (overlayVisible)
                            "隱藏懸浮控制" else "開啟懸浮控制" },
                ) { NaosBeeHomeIcon(if (overlayVisible) p.accent else p.ink) }
                IconButton(
                    onClick = { detailsOpen = false; onPermissions() },
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "檢查權限" },
                ) { NaosUtilityIcon(1, p.ink) }
            }
            Column(
                Modifier.fillMaxWidth()
                    // Size the scrolling content, leaving the modal window anchored to the bottom.
                    .then(if (active == 1) Modifier.height((heightDp - 240).coerceIn(64, 580).dp)
                        else Modifier.heightIn(max = (heightDp - 230).coerceIn(175, 580).dp))
                    // Horizontal swipe switches the sheet's functional page.
                    // Map swipes are left to the map surface outside this sheet.
                    .swipeModes(active, onMode)
                    .verticalScroll(detailsScrollState)
                    .padding(horizontal = 17.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { modeContent() }
            // Three swipeable modes + tap-only Settings, shared with the map dock.
            MapModeTabs(
                active = active,
                palette = p,
                onMode = onMode,
                onSettings = { detailsOpen = false; onSettings() },
                modifier = Modifier.then(if (active == 1) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 12.dp, vertical = 3.dp),
                height = 64.dp,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PanelChevron(up: Boolean, color: Color) {
    Canvas(Modifier.size(24.dp, 12.dp)) {
        val edge = size.height * if (up) .8f else .2f
        val middle = Offset(center.x, size.height - edge)
        drawLine(color, Offset(2.dp.toPx(), edge), middle, 2.dp.toPx(), StrokeCap.Round)
        drawLine(color, middle, Offset(size.width - 2.dp.toPx(), edge), 2.dp.toPx(), StrokeCap.Round)
    }
}
