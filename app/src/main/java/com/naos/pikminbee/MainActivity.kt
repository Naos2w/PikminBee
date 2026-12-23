package com.naos.pikminbee

import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.naos.pikminbee.ui.ExperimentalVisualSheet
import com.naos.pikminbee.ui.VisualSheetPolicy
import com.naos.pikminbee.ui.rememberNativeVisualSheetRequired
import com.naos.pikminbee.data.AppPreferences
import com.naos.pikminbee.data.PlaceLookup
import com.naos.pikminbee.data.PlaceSuggestion
import com.naos.pikminbee.data.PlaceSuggestionPolicy
import com.naos.pikminbee.data.SavedPlaceMetadataPolicy
import com.naos.pikminbee.data.SavedPlaceListPolicy
import com.naos.pikminbee.flower.FlowerCatalogStore
import com.naos.pikminbee.flower.FlowerJsonCodec
import com.naos.pikminbee.data.MapAppearance
import com.naos.pikminbee.data.MapProvider
import com.naos.pikminbee.data.MapBasemapPolicy
import com.naos.pikminbee.data.RouteDraftState
import com.naos.pikminbee.data.RoutePlanningNotice
import com.naos.pikminbee.data.PreparedRouteState
import com.naos.pikminbee.data.WalkSpeedState
import com.naos.pikminbee.domain.WalkSpeedPreset
import com.naos.pikminbee.domain.WalkSpeedProfile
import com.naos.pikminbee.domain.MockGpsJitterLevel
import com.naos.pikminbee.data.SavedRouteState
import com.naos.pikminbee.data.SavedPlaceState
import com.naos.pikminbee.data.SavedRoute
import com.naos.pikminbee.data.SavedRouteListPolicy
import com.naos.pikminbee.gpx.GpxCodec
import com.naos.pikminbee.gpx.GpxImport
import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.MapCameraGeometry
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.PreparedWalkingRoute
import com.naos.pikminbee.domain.WalkMode
import com.naos.pikminbee.domain.WalkPhase
import com.naos.pikminbee.domain.WalkingGeometry
import com.naos.pikminbee.route.ValhallaPlanner
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.naos.pikminbee.location.LocationStatus
import com.naos.pikminbee.location.OverlayMapSelection
import com.naos.pikminbee.location.CheckpointStatus
import com.naos.pikminbee.location.SessionJournal
import com.naos.pikminbee.location.MockLocationService
import com.naos.pikminbee.ui.LocationMap
import com.naos.pikminbee.ui.VerifiedPhysicalFixState
import com.naos.pikminbee.ui.rememberDeviceLocation
import com.naos.pikminbee.ui.MapCameraRequest
import com.naos.pikminbee.ui.MapViewport
import com.naos.pikminbee.ui.JourneyControls
import com.naos.pikminbee.ui.RouteLibraryPanel
import com.naos.pikminbee.ui.FavouritesPanel
import com.naos.pikminbee.ui.WifiControlPanel
import com.naos.pikminbee.ui.BackgroundSessionPanel
import com.naos.pikminbee.ui.MapFirstShell
import com.naos.pikminbee.ui.WalkStopUiPolicy
import com.naos.pikminbee.ui.BeeSettingsScreen
import com.naos.pikminbee.ui.BeePermissionWizard
import com.naos.pikminbee.ui.PikminBeeThemeColors
import com.naos.pikminbee.ui.NaosThemeFamily
import com.naos.pikminbee.ui.NaosGlassMaterial
import com.naos.pikminbee.ui.NaosActionIcon
import com.naos.pikminbee.ui.NaosActionGlyph
import com.naos.pikminbee.ui.NaosModeIcon
import com.naos.pikminbee.ui.NaosVisualState
import com.naos.pikminbee.ui.NaosDesignSystem
import com.naos.pikminbee.ui.OverlayGuideDialog
import com.naos.pikminbee.ui.LocalNaosVisualState
import com.naos.pikminbee.ui.BeePermissions
import kotlinx.coroutines.flow.MutableStateFlow

private val navy = Color(0xFF18263A)
private val honey = Color(0xFF9F5E0C)
private val lightGlass = Color.White.copy(alpha = 0.975f)
private val darkGlass = Color(0xFF1E2B3C).copy(alpha = 0.985f)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_SETTINGS = "com.naos.pikminbee.OPEN_SETTINGS"
        const val EXTRA_OPEN_WIFI_SETTINGS = "com.naos.pikminbee.OPEN_WIFI_SETTINGS"
        const val EXTRA_OPEN_MODE = "com.naos.pikminbee.OPEN_MODE"
        val settingsRequests = MutableStateFlow(0L)
        val wifiSettingsRequests = MutableStateFlow(0L)
        val mapModeRequests = MutableStateFlow(-1)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_WIFI_SETTINGS, false))
            wifiSettingsRequests.value++
        else if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false))
            settingsRequests.value++
        val selectedMode = intent.getIntExtra(EXTRA_OPEN_MODE, -1)
        if (selectedMode in 0..3) mapModeRequests.value = selectedMode
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PikminBeeScreen() }
    }
}

private enum class BeePage { MAP, SETTINGS, PERMISSIONS }

private enum class ToolTab(val label: String) {
    TELEPORT("瞬移"), ROUTE("路線")
}

@Composable
private fun FrostedCard(dark: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = if (dark) darkGlass else lightGlass),
        border = BorderStroke(1.dp, if (dark) Color.White.copy(alpha = .24f) else Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 7.dp),
    ) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PikminBeeScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { AppPreferences(context) }
    val placeLookup = remember(context) { PlaceLookup(context) }
    val flowerCatalog = remember(context) { FlowerCatalogStore(context) }
    remember(context) { SessionJournal(context).also { it.read() } }
    val checkpoint by CheckpointStatus.last.collectAsState()
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    var provider by remember { mutableStateOf(prefs.provider()) }
    var appearance by remember { mutableStateOf(prefs.appearance()) }
    val naosFamily = NaosThemeFamily.MINERAL
    val naosMaterial = NaosGlassMaterial.REGULAR
    val dark = when (appearance) {
        MapAppearance.SYSTEM -> systemDark
        MapAppearance.LIGHT -> false
        MapAppearance.DARK -> true
    }
    val semantic = NaosDesignSystem.palette(naosFamily, dark)
    val foreground = semantic.ink
    val muted = semantic.readableSecondary

    var selected by remember { mutableStateOf(Coordinate(25.0330, 121.5654)) }
    var selectionExplicit by remember { mutableStateOf(false) }
    val preparedRoute by PreparedRouteState.route.collectAsState()
    val routeRoadPreview = preparedRoute?.geometry.orEmpty()
    var routeEditingStopIndex by remember { mutableStateOf<Int?>(null) }
    var routeStopActionIndex by remember { mutableStateOf<Int?>(null) }
    var routeStopActionRevision by remember { mutableStateOf<Long?>(null) }
    var promoteFirstStopRevision by remember { mutableStateOf<Long?>(null) }
    var confirmTeleport by remember { mutableStateOf<Coordinate?>(null) }
    var pendingTeleport by remember { mutableStateOf<Coordinate?>(null) }
    var mapExplore by remember { mutableStateOf(false) }
    var cameraSerial by remember { mutableIntStateOf(0) }
    var cameraRequest by remember { mutableStateOf<MapCameraRequest?>(null) }
    var routeCameraFollowing by remember { mutableStateOf(false) }
    var mapViewport by remember { mutableStateOf<MapViewport?>(null) }
    var initiallyFocusedOnPhone by remember { mutableStateOf(false) }
    val controlsScroll = rememberScrollState()
    var latitudeText by remember { mutableStateOf(selected.latitude.toString()) }
    var longitudeText by remember { mutableStateOf(selected.longitude.toString()) }
    var tab by rememberSaveable {
        val requestedMode = (context as? MainActivity)?.intent
            ?.getIntExtra(MainActivity.EXTRA_OPEN_MODE, -1) ?: -1
        mutableStateOf(
            when {
                requestedMode in 0..1 -> ToolTab.entries[requestedMode]
                requestedMode == 2 -> ToolTab.ROUTE
                else -> ToolTab.TELEPORT
            },
        )
    }
    LaunchedEffect(tab) { controlsScroll.scrollTo(0) }
    var showWifiPanel by rememberSaveable {
        mutableStateOf((context as? MainActivity)?.intent
            ?.getBooleanExtra(MainActivity.EXTRA_OPEN_WIFI_SETTINGS, false) == true)
    }
    val places by SavedPlaceState.places.collectAsState()
    var mapContextPoint by remember { mutableStateOf<Coordinate?>(null) }
    var showFavourites by rememberSaveable { mutableStateOf(false) }
    var preferSameWindowSheet by remember { mutableStateOf(false) }
    val nativeSheetRequired = rememberNativeVisualSheetRequired()
    val allowVisualSheetExperiment = VisualSheetPolicy.canExperiment(BuildConfig.DEBUG, nativeSheetRequired, BuildConfig.APPLICATION_ID.endsWith(".uat"))
    var favouritePlaceSort by rememberSaveable { mutableStateOf(SavedPlaceListPolicy.Sort.NEWEST) }
    var favouritePlacesGrouped by rememberSaveable { mutableStateOf(false) }
    var favouriteRouteSort by rememberSaveable { mutableStateOf(SavedRouteListPolicy.Sort.EXISTING) }
    var backfillingPlaces by remember { mutableStateOf(false) }
    var backfillResult by remember { mutableStateOf("") }
    var lastBatchPlaceId by rememberSaveable { mutableStateOf<Long?>(null) }
    var savingPlace by remember { mutableStateOf(false) }
    var placeSaveMessage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("地圖點一下就能選擇位置") }
    val routeDraft by RouteDraftState.routeSnapshot.collectAsState()
    var replacedDraft by remember { mutableStateOf<com.naos.pikminbee.data.RouteDraftSnapshot?>(null) }
    var restoreIsReversal by remember { mutableStateOf(false) }
    val roadStops by remember { derivedStateOf { routeDraft.stops } }
    val savedRoutes by SavedRouteState.routes.collectAsState()
    val planning by RouteDraftState.planning.collectAsState()
    val planningNotice by RouteDraftState.planningNotice.collectAsState()
    var routePlanJob by remember { mutableStateOf<Job?>(null) }
    var saveRouteRevision by remember { mutableStateOf<Long?>(null) }
    var saveRouteName by remember { mutableStateOf("") }
    var confirmStopWalk by remember { mutableStateOf(false) }
    val speedPreset by WalkSpeedState.selected.collectAsState()
    val speedProfile by WalkSpeedState.profile.collectAsState()
    val appliedSpeedKmh by LocationStatus.appliedSpeedKmh.collectAsState()
    val defaultSpeedProfile by WalkSpeedState.preferredProfile.collectAsState()
    var mockGpsJitterLevel by remember { mutableStateOf(prefs.mockGpsJitterLevel()) }
    var virtualStrideMetres by remember { mutableStateOf(prefs.virtualStrideMetres()) }
    val work = rememberCoroutineScope()
    val mockStatus by LocationStatus.display.collectAsState()
    val mockPosition by LocationStatus.selected.collectAsState()
    val walkPhase by LocationStatus.phase.collectAsState()
    val walkMode by LocationStatus.mode.collectAsState()
    val roadLine by LocationStatus.geometry.collectAsState()
    val walkingProgress by LocationStatus.progress.collectAsState()
    val routeArrivalId by LocationStatus.routeArrivalId.collectAsState()
    val walkEstimatedSteps by LocationStatus.walkEstimatedSteps.collectAsState()
    val overlayVisible by LocationStatus.overlayVisible.collectAsState()
    LaunchedEffect(walkPhase) {
        if (!WalkStopUiPolicy.canRequest(walkMode, walkPhase))
            confirmStopWalk = false
    }
    fun commitDraft(expected: Long, points: List<Coordinate>): Boolean {
        if (LocationStatus.phase.value in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) ||
            !prefs.saveRouteDraftIfCurrent(expected, points)) {
            message = "路點已變更，或目前無法編輯，請重新確認"
            return false
        }
        return true
    }
    // The draft store invalidates previews atomically with a committed edit.
    LaunchedEffect(routeDraft.revision) {
        routeEditingStopIndex = null
        routeStopActionIndex = null
        routeStopActionRevision = null
        promoteFirstStopRevision = null
    }

    var phoneLocationRefresh by remember { mutableIntStateOf(0) }
    val requestLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        phoneLocationRefresh++
        val pending = pendingTeleport
        pendingTeleport = null
        if (granted && pending != null &&
            LocationStatus.phase.value in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
            confirmTeleport = pending
        } else if (granted && pending != null) {
            runCatching {
                ContextCompat.startForegroundService(
                    context, MockLocationService.teleportIntent(context, pending))
            }.onSuccess {
                cameraSerial++
                cameraRequest = MapCameraRequest(
                    cameraSerial, MapCameraGeometry.fitPoints(listOf(pending)))
                message = "已要求瞬移至 ${pending.label()}"
            }.onFailure { message = "無法啟動瞬移：${it.message}" }
        } else {
            message = if (granted) "定位授權已取得" else "請先授予精確定位權限"
        }
    }
    val phonePosition by rememberDeviceLocation(phoneLocationRefresh)
    LaunchedEffect(selected, selectionExplicit) {
        if (selectionExplicit) OverlayMapSelection.picked.value = selected
    }
    LaunchedEffect(phonePosition) {
        OverlayMapSelection.deviceFix.value = phonePosition
        OverlayMapSelection.deviceFixTimestampMillis.value =
            if (phonePosition != null) System.currentTimeMillis() else 0L
    }
    val overlaySettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            runCatching {
                context.startService(MockLocationService.command(
                    context, MockLocationService.ACTION_SHOW_OVERLAY))
            }.onSuccess { message = "懸浮權限已授予，正在顯示蜜蜂控制" }
                .onFailure { message = "無法開啟懸浮蜜蜂：${it.message}" }
        } else {
            message = "尚未授權顯示在其他應用程式上層，可稍後再開啟"
        }
    }

    fun requestOverlayEnabled() {
        if (!Settings.canDrawOverlays(context)) {
            message = "需要「顯示在其他應用程式上層」權限，返回後將自動開啟"
            val overlayPermission = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"))
            runCatching { overlaySettings.launch(overlayPermission) }.onFailure {
                message = "無法開啟系統懸浮權限頁面，請由應用程式設定授權"
            }
        } else runCatching {
            context.startService(MockLocationService.command(context,
                MockLocationService.ACTION_SHOW_OVERLAY))
            message = "正在顯示極簡蜜蜂控制，點圖示可展開"
        }.onFailure { message = "無法開啟懸浮蜜蜂：${it.message}" }
    }

    var importDraftToken by rememberSaveable { mutableStateOf<String?>(null) }
    var exportRouteId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSimplifiedGpx by remember { mutableStateOf<Pair<GpxImport, String?>?>(null) }

    var routeLibraryFeedback by rememberSaveable { mutableStateOf("") }
    fun reportRouteLibrary(result: String) {
        routeLibraryFeedback = result
        message = result
    }

    fun acceptImportedGpx(imported: GpxImport, draftToken: String?) {
        val expectedRevision = RouteDraftState.revisionForImport(draftToken)
        runCatching {
            // Legacy flower-tagged GPX remains usable as an ordinary route.
            prefs.addSavedRoute(imported.name, WalkMode.ROUTE, imported.stops, imported.origin, imported.loop)
        }.onSuccess { route ->
            val loaded = runCatching {
                expectedRevision != null &&
                    LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) &&
                    prefs.loadSavedRouteDraftIfCurrent(expectedRevision, route, mockPosition ?: phonePosition)
            }.getOrDefault(false)
            if (!loaded) {
                reportRouteLibrary("已收藏「" + route.name + "」，目前草稿已保留。可稍後從收藏載入。")
                return
            }
            tab = ToolTab.ROUTE
            reportRouteLibrary("已匯入並收藏「" + route.name + "」，共 " + route.stops.size + " 個路點")
        }.onFailure {
            reportRouteLibrary("GPX 匯入失敗：" + (it.message ?: "無法儲存收藏"))
        }
    }

    // Both pickers use Android's Storage Access Framework. No broad storage permission.
    val importGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val draftToken = importDraftToken
        importDraftToken = null
        if (uri != null) work.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("無法讀取選擇的 GPX 檔案")
                    stream.use { GpxCodec.decode(it) }
                }
                if (imported.simplified) {
                    pendingSimplifiedGpx = imported to draftToken
                    message = "此 GPX 軌跡需要簡化路點，請確認是否匯入"
                } else acceptImportedGpx(imported, draftToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: GpxCodec.GpxException) {
                reportRouteLibrary("GPX 匯入失敗：" + e.message)
            } catch (_: Exception) {
                reportRouteLibrary("無法讀取 GPX。請確認檔案可以開啟，再重新選檔。")
            }
        }
    }

    val exportGpx = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        val selectedRouteId = exportRouteId
        exportRouteId = null
        if (uri != null) {
            val route = savedRoutes.firstOrNull { it.id == selectedRouteId }
            if (route == null) reportRouteLibrary("找不到要匯出的收藏路線")
            else work.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalArgumentException("無法寫入選取的位置")
                        stream.use { it.write(GpxCodec.encode(route)) }
                    }
                    reportRouteLibrary("已匯出「" + route.name + "」為 GPX")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    reportRouteLibrary("GPX 未完成匯出。請確認儲存空間，或改選其他位置再試。")
                }
            }
        }
    }

    val exportFlowers = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/geo+json")
    ) { uri ->
        if (uri != null) work.launch {
            try {
                val snapshot = flowerCatalog.all()
                val contents = withContext(Dispatchers.Default) {
                    FlowerJsonCodec.encodeGeoJson(snapshot)
                }
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalArgumentException("無法寫入選取的位置")
                    stream.use { it.write(contents) }
                }
                message = "已匯出 " + snapshot.size + " 個使用者記錄的候選花點"
            } catch (e: Exception) {
                message = "花點匯出失敗：" + (e.message ?: "檔案無法寫入")
            }
        }
    }

    fun saveRoute(name: String, expectedRevision: Long): Boolean =
        runCatching {
            val item = synchronized(RouteDraftState) {
                val draft = RouteDraftState.snapshot()
                check(draft.revision == expectedRevision && !RouteDraftState.planning.value) {
                    "路線已變更，請重新確認收藏"
                }
                val savedOrigin = draft.origin ?: preparedRoute?.takeIf {
                    it.matchesDraft(draft.stops, draft.loop)
                }?.origin ?: mockPosition ?: phonePosition
                prefs.addSavedRoute(name, WalkMode.ROUTE, draft.stops, savedOrigin, draft.loop)
            }
            message = "已收藏「" + item.name + "」，共 " + item.stops.size + " 個路點"
        }.onFailure { message = "無法收藏路線：" + (it.message ?: "儲存錯誤") }.isSuccess

    fun renameRoute(route: SavedRoute, name: String): Boolean =
        runCatching {
            check(prefs.renameSavedRoute(route.id, name)) { "路線已不存在" }
            message = "已修改路線名稱"
        }.onFailure { message = "無法改名：" + (it.message ?: "儲存錯誤") }.isSuccess

    fun loadRoute(routeId: String) {
        val previous = routeDraft
        if (LocationStatus.phase.value in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
            reportRouteLibrary("請先停止目前的路線，再載入收藏。")
            return
        }
        if (RouteDraftState.planning.value) {
            reportRouteLibrary("請等規劃完成或取消後，再載入收藏。")
            return
        }
        val route = prefs.savedRoutes().firstOrNull { it.id == routeId }
        if (route == null) {
            reportRouteLibrary("這筆收藏已不存在，請選另一條路線。")
            return
        }
        val currentPosition = mockPosition ?: phonePosition
        val loaded = runCatching { prefs.loadSavedRouteDraftIfCurrent(previous.revision, route, currentPosition) }
            .getOrElse { error ->
                reportRouteLibrary(if (error is IllegalArgumentException)
                    error.message ?: "無法載入路線" else "無法儲存路線草稿，請稍後再試。")
                return
            }
        if (!loaded) {
            reportRouteLibrary("草稿已變更或正在規劃，請再試一次。")
            return
        }
        replacedDraft = previous.takeIf { it.stops.isNotEmpty() &&
            previous.revision != RouteDraftState.snapshot().revision }
        restoreIsReversal = false
        showFavourites = false
        tab = ToolTab.ROUTE
        message = if (route.mode == WalkMode.FLOWERS) {
            // Migrate only the *draft*, never mutate/delete the user's saved legacy route.
            "舊尋花收藏已載入一般路線草稿；原收藏保留，請重新預覽道路"
        } else if (currentPosition != null) "已從目前位置載入「" + route.name + "」"
        else "已載入「" + route.name + "」，取得目前位置後即可規劃"
    }

    fun deleteRoute(route: SavedRoute) {
        message = if (prefs.deleteSavedRoute(route.id)) "已刪除「" + route.name + "」"
            else "找不到要刪除的路線"
    }

    LaunchedEffect(selected) {
        latitudeText = selected.latitude.toString()
        longitudeText = selected.longitude.toString()
    }

    val activeRouteWalk = walkMode == WalkMode.ROUTE &&
        walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)
    val routePlanOrigin = routeDraft.origin ?: mockPosition ?: phonePosition
    val routePreviewShown = preparedRoute?.matchesDraft(roadStops, routeDraft.loop) == true
    // Retain a valid drawing, but never relax the existing start-position check.
    val routePreviewReady = preparedRoute?.canStartAt(mockPosition ?: phonePosition, roadStops, routeDraft.loop) == true
    val routePreviewStale = routePreviewShown && !routePreviewReady
    val displayedRoad = if (tab == ToolTab.ROUTE) {
        if (activeRouteWalk) roadLine
        else if (routePreviewShown) routeRoadPreview else emptyList()
    } else emptyList()
    val displayedSegments = remember(roadLine, activeRouteWalk, tab,
        walkingProgress.activeLegStartMetres, walkingProgress.activeLegEndMetres) {
        if (tab == ToolTab.ROUTE && activeRouteWalk)
            com.naos.pikminbee.domain.RouteMapSegments.from(roadLine, walkingProgress)
        else com.naos.pikminbee.domain.RouteMapSegments()
    }
    fun chooseSpeedProfile(next: WalkSpeedProfile) {
        prefs.setWalkSpeedProfile(next)
        val moving = mockPosition != null &&
            walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)
        if (moving) {
            runCatching {
                context.startService(MockLocationService.speedIntent(context, next))
            }.onFailure {
                message = "速度已儲存，但無法即時套用：${it.message}"
                return
            }
        }
        message = "速度已選擇：${next.display}" +
            if (moving) " · 行走中已要求更新" else " · 下次行走時使用"
    }
    fun setDefaultWalkSpeed(next: WalkSpeedProfile) {
        prefs.setDefaultWalkSpeedProfile(next)
        message = "已將 ${next.display} 設為下次開啟 App 的預設速度"
    }
    fun setMockGpsJitter(next: MockGpsJitterLevel) {
        prefs.setMockGpsJitterLevel(next)
        mockGpsJitterLevel = next
        message = if (next == MockGpsJitterLevel.OFF)
            "模擬定位微幅漂移已關閉"
        else "模擬定位微幅漂移設定為 ${next.metres} 公尺（僅影響回報座標）"
    }
    fun moveMapCamera(target: MapCameraGeometry.ViewTarget) {
        if (!target.hasAny) return
        cameraSerial++
        cameraRequest = MapCameraRequest(cameraSerial, target)
        if (target.crossesDateLine) {
            message = "路線跨越國際換日線，暫先聚焦起點；可手動縮放地圖"
        }
    }
    // Focus the first available actual fix once; do not chase GPS updates
    // or interrupt subsequent user-driven map exploration.
    LaunchedEffect(mockPosition, phonePosition) {
        val firstFix = mockPosition ?: phonePosition
        if (!initiallyFocusedOnPhone && firstFix != null) {
            initiallyFocusedOnPhone = true
            moveMapCamera(MapCameraGeometry.fitPoints(listOf(firstFix)))
        }
    }
    fun stopRouteCameraFollow() {
        if (routeCameraFollowing) {
            routeCameraFollowing = false
            cameraRequest = null
        }
    }
    fun fitCurrentRoute() {
        stopRouteCameraFollow()
        val target = if (tab == ToolTab.ROUTE)
            MapCameraGeometry.forRoute(mockPosition ?: phonePosition, roadStops, displayedRoad)
        else MapCameraGeometry.fitPoints(listOf(selected))
        mapExplore = true
        moveMapCamera(if (target.hasAny) target
            else MapCameraGeometry.fitPoints(listOf(selected)))
    }
    fun focusMapPoint(point: Coordinate) {
        stopRouteCameraFollow()
        mapExplore = true
        moveMapCamera(MapCameraGeometry.fitPoints(listOf(point)))
    }

    var activePage by rememberSaveable {
        mutableStateOf(if ((context as? MainActivity)?.intent?.let {
                it.getBooleanExtra(MainActivity.EXTRA_OPEN_SETTINGS, false) ||
                    it.getBooleanExtra(MainActivity.EXTRA_OPEN_WIFI_SETTINGS, false) ||
                    it.getIntExtra(MainActivity.EXTRA_OPEN_MODE, -1) == 3
            } == true) BeePage.SETTINGS
            else if (prefs.setupCompleted()) BeePage.MAP else BeePage.PERMISSIONS)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                resumed = false
                LocationStatus.overlayTemporarilySuppressed.value = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            LocationStatus.overlayTemporarilySuppressed.value = false
        }
    }
    SideEffect {
        LocationStatus.overlayTemporarilySuppressed.value = resumed &&
            (activePage != BeePage.MAP || showFavourites || mapContextPoint != null)
    }
    LaunchedEffect(activePage, tab) { mapContextPoint = null }
    val routeCameraAvailable = activeRouteWalk && tab == ToolTab.ROUTE &&
        activePage == BeePage.MAP && mockPosition != null
    LaunchedEffect(routeCameraAvailable, routeCameraFollowing, mockPosition) {
        if (!routeCameraAvailable) {
            stopRouteCameraFollow()
        } else if (routeCameraFollowing) {
            // Only move the map camera to the already displayed test-route position.
            mockPosition?.let { moveMapCamera(MapCameraGeometry.fitPoints(listOf(it))) }
        }
    }
    var mapMounted by remember { mutableStateOf(activePage == BeePage.MAP) }
    LaunchedEffect(activePage) {
        if (activePage == BeePage.MAP) mapMounted = true
    }
    val settingsRequest by MainActivity.settingsRequests.collectAsState()
    val wifiSettingsRequest by MainActivity.wifiSettingsRequests.collectAsState()
    val modeRequest by MainActivity.mapModeRequests.collectAsState()
    var showOverlayGuide by remember { mutableStateOf(false) }
    var showOverlayAfterGuide by remember { mutableStateOf(false) }
    var openDetailsRequest by remember { mutableIntStateOf(0) }
    var closeDetailsRequest by remember { mutableIntStateOf(0) }
    var guideEnabled by remember { mutableStateOf(prefs.overlayFirstUseGuideEnabled()) }
    var holdHints by remember { mutableStateOf(prefs.overlayLongPressTips()) }
    fun toggleOverlayControl() {
        when {
            overlayVisible -> runCatching {
                context.startService(MockLocationService.command(
                    context, MockLocationService.ACTION_HIDE_OVERLAY))
                message = "正在關閉懸浮蜜蜂（不停止行走）"
            }.onFailure { message = "無法關閉懸浮蜜蜂：${it.message}" }
            guideEnabled && !prefs.overlayGuideSeen() -> {
                showOverlayAfterGuide = true
                showOverlayGuide = true
            }
            else -> requestOverlayEnabled()
        }
    }

    var confirmStartMode by remember { mutableStateOf<WalkMode?>(null) }

    fun startPreparedWalk(mode: WalkMode) {
        if (mode != WalkMode.ROUTE) {
            message = "尋花模式已移除；請使用一般路線"
            return
        }
        val ready = PreparedRouteState.get(WalkMode.ROUTE)
        val start = mockPosition ?: phonePosition
        val stops = roadStops
        val loop = false
        if (RouteDraftState.planning.value || routeDraft.loop || ready == null || !ready.isCurrent(start, stops, loop)) {
            message = "路點或起點已變更，請先重新規劃"
            return
        }
        when {
            ContextCompat.checkSelfPermission(context,
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED -> {
                message = "開始行走前請授予精確定位權限"
                requestLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            !BeePermissions.inspect(context).selectedMockApp ->
                message = "請先將 PikminBee 設為模擬位置應用程式"
            else -> runCatching {
                ContextCompat.startForegroundService(context,
                    MockLocationService.routeIntent(context, ready.geometry,
                        WalkSpeedState.profile.value.nominalMps, mode, loop))
            }.onSuccess {
                message = "已使用預覽道路開始路線行走"
            }.onFailure {
                message = "無法開始行走：" + (it.message ?: "請檢查系統權限")
            }
        }
    }

    /** One preview → confirm → start/pause/resume command for both main modes. */
    fun requestStopWalk() {
        if (WalkStopUiPolicy.canRequest(walkMode, walkPhase))
            confirmStopWalk = true
    }

    fun handleJourneyPrimary() {
        if (walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
            runCatching {
                context.startService(MockLocationService.command(context,
                    if (walkPhase == WalkPhase.PAUSED)
                        MockLocationService.ACTION_RESUME_ROUTE
                    else MockLocationService.ACTION_PAUSE_ROUTE))
            }.onFailure { message = "無法切換行走狀態：${it.message}" }
            return
        }
        if (tab != ToolTab.ROUTE) {
            message = "請先切換到路線模式"
            return
        }
        val mode = WalkMode.ROUTE
        val origin = routePlanOrigin
        val stops = roadStops
        val loop = routeDraft.loop
        val ready = PreparedRouteState.get(mode)
        when {
            planning -> {
                RouteDraftState.cancelPlanning()
                routePlanJob?.cancel()
                message = "已取消規劃"
            }
            origin == null -> message = "請先取得定位或在地圖設定起點"
            stops.isEmpty() -> message = "請先在地圖選取至少一個路點"
            routePreviewReady && ready != null -> {
                if (ready.requiresSnapConfirmation) confirmStartMode = mode
                else startPreparedWalk(mode)
            }
            else -> {
                val capturedStops = stops.toList()
                val capturedOrigin = origin
                val capturedLoop = loop
                val capturedRevision = routeDraft.revision
                val owner = RouteDraftState.beginPlanning(capturedRevision)
                    ?: run { message = "路點已變更或仍在規劃，請稍後重試"; return }
                message = "正在規劃可步行道路…"
                routePlanJob = work.launch {
                    try {
                        val anchors = listOf(capturedOrigin) + capturedStops +
                            (if (capturedLoop) listOf(capturedOrigin) else emptyList())
                        val plan = ValhallaPlanner.planDetailed(anchors) { RouteDraftState.isPlanning(owner) }
                        val accepted = synchronized(RouteDraftState) {
                            if (!RouteDraftState.isPlanning(owner) ||
                                RouteDraftState.snapshot().revision != capturedRevision) false
                            else {
                                PreparedRouteState.set(mode, PreparedWalkingRoute(
                                    origin = capturedOrigin, stops = capturedStops,
                                    geometry = plan.geometry, loop = capturedLoop, snapMetres = plan.snapMetres,
                                ))
                                RouteDraftState.finishPlanning(owner, RoutePlanningNotice("路線已預覽"))
                                true
                            }
                        }
                        if (accepted) {
                            mapExplore = true
                            moveMapCamera(MapCameraGeometry.forRoute(capturedOrigin, capturedStops, plan.geometry))
                            closeDetailsRequest++
                            message = "路線已預覽"
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        RouteDraftState.finishPlanning(owner, RoutePlanningNotice(
                            "道路規劃失敗：" + (error.message ?: "請檢查網路或路點"), true))
                    } finally {
                        RouteDraftState.finishPlanning(owner)
                    }
                }
            }
        }
    }

    LaunchedEffect(settingsRequest) {
        if (settingsRequest > 0L && MainActivity.settingsRequests.compareAndSet(settingsRequest, 0L)) {
            activePage = BeePage.SETTINGS
        }
    }
    LaunchedEffect(wifiSettingsRequest) {
        if (wifiSettingsRequest > 0L && MainActivity.wifiSettingsRequests.compareAndSet(wifiSettingsRequest, 0L)) {
            showWifiPanel = true
            activePage = BeePage.SETTINGS
        }
    }
    LaunchedEffect(modeRequest) {
        if (modeRequest == 3) {
            activePage = BeePage.SETTINGS
            MainActivity.mapModeRequests.value = -1
        } else if (modeRequest in 0..2) {
            tab = if (modeRequest == 2) ToolTab.ROUTE else ToolTab.entries[modeRequest]
            activePage = BeePage.MAP
            routeEditingStopIndex = null
            routeStopActionIndex = null
            closeDetailsRequest++
            MainActivity.mapModeRequests.value = -1
        }
    }

    var coordinateInput by remember { mutableStateOf("") }
    var coordinateInputDismissToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(selected, selectionExplicit) {
        coordinateInput = if (selectionExplicit) selected.label() else ""
    }
    fun reportPlaceSave(result: String) {
        placeSaveMessage = result
        message = result
    }

    fun saveCurrentMockPlace() {
        if (savingPlace) return
        val target = LocationStatus.selected.value
        if (target == null || !LocationStatus.mockActive.value) {
            reportPlaceSave("先瞬移到要收藏的位置，再按 ＋")
        } else {
            val alreadySaved = prefs.places().firstOrNull {
                it.coordinate == target
            }
            if (alreadySaved != null) {
                reportPlaceSave("已收藏為「${alreadySaved.name}」")
            } else {
                savingPlace = true
                reportPlaceSave("正在查詢地名並收藏…")
                // Only this explicit tap sends the snapshot of the current
                // coordinate to Photon / TimeAPI, not map pans.
                work.launch {
                    try {
                        val suggestion = runCatching {
                            placeLookup.suggest(target)
                        }.getOrElse {
                            PlaceSuggestion(PlaceSuggestionPolicy.pointLabel(target))
                        }
                        // A paired browser may have saved the same
                        // coordinate while the lookup was running.
                        if (prefs.places().none { it.coordinate == target }) {
                            prefs.addPlace(
                                suggestion.displayName, target,
                                suggestion.countryCode,
                                suggestion.countryName,
                                suggestion.city,
                                suggestion.timeZoneId,
                            )
                        }
                        reportPlaceSave(if (suggestion.displayName ==
                            PlaceSuggestionPolicy.pointLabel(target))
                            "地名查詢無結果，已用座標名稱收藏；可稍後補齊資訊"
                        else "已自動命名並收藏「${suggestion.displayName}」 " +
                            listOf(suggestion.city, suggestion.countryName ?: suggestion.countryCode)
                                .filterNot { it.isNullOrBlank() }
                                .joinToString(" · "))
                    } catch (e: Exception) {
                        reportPlaceSave("收藏失敗：${e.message ?: "請再試一次"}")
                    } finally {
                        savingPlace = false
                    }
                }
            }
        }
    }
    fun teleportTo(coordinate: Coordinate, routeEndConfirmed: Boolean = false) {
        selected = coordinate
        selectionExplicit = true
        tab = ToolTab.TELEPORT
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingTeleport = coordinate
            message = "請先授予精確定位權限，授權後才會執行瞬移"
            requestLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        if (!routeEndConfirmed && LocationStatus.phase.value in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
            confirmTeleport = coordinate
            return
        }
        runCatching {
            ContextCompat.startForegroundService(
                context, MockLocationService.teleportIntent(context, coordinate))
        }.onSuccess {
            focusMapPoint(coordinate)
            message = "已要求瞬移至 ${coordinate.label()}"
        }.onFailure {
            message = "瞬移失敗：${it.message}"
        }
    }
    fun applyCoordinateInput() {
        val parsed = Coordinate.parseCombined(coordinateInput)
        if (parsed == null) {
            message = "經緯度格式或範圍無效（支援 DD、DMS、DDM）"
            return
        }
        teleportTo(parsed)
    }
    fun goToCurrentMapPosition() {
        val virtual = mockPosition
        if (virtual != null) {
            focusMapPoint(virtual)
            message = "已移至目前模擬位置，沒有瞬移"
            return
        }
        if (phonePosition != null) {
            focusMapPoint(phonePosition!!)
            message = "已移至手機目前位置，沒有瞬移"
            return
        }
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            activePage = BeePage.PERMISSIONS
            message = "需要精確定位權限，請在權限檢查頁設定"
            return
        }
        try {
            val lm = context.getSystemService(android.location.LocationManager::class.java)
            val gps = android.location.LocationManager.GPS_PROVIDER
            val network = android.location.LocationManager.NETWORK_PROVIDER
            val providerName = if (lm.isProviderEnabled(gps)) gps else network
            val cached = lm.getLastKnownLocation(providerName)
            if (cached != null && cached.time > System.currentTimeMillis() - 300_000L) {
                focusMapPoint(Coordinate(cached.latitude, cached.longitude))
                message = "已移至最近的手機位置，沒有瞬移"
            } else if (android.os.Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(providerName, null, context.mainExecutor) { location ->
                    if (location == null) {
                        message = "暫時無法取得手機位置，請檢查定位服務"
                    } else {
                        runCatching { Coordinate(location.latitude, location.longitude) }
                            .onSuccess {
                                focusMapPoint(it)
                                message = "已移至手機目前位置，沒有瞬移"
                            }.onFailure { message = "手機位置座標無效" }
                    }
                }
                message = "正在取得手機目前位置…"
            } else {
                message = "尚無可用的手機位置，請先在地圖選取座標"
            }
        } catch (error: Exception) {
            message = "取得位置失敗：" + (error.message ?: "請檢查系統定位")
        }
    }
    BackHandler(enabled = activePage != BeePage.MAP || mapExplore) {
        if (activePage != BeePage.MAP) activePage = BeePage.MAP
        else mapExplore = false
    }

    MaterialTheme(colorScheme = PikminBeeThemeColors.forDarkMode(dark).copy(
        primary = semantic.accent, onPrimary = semantic.onAccent,
        background = semantic.bg, onBackground = semantic.ink,
        surface = semantic.surface, onSurface = semantic.ink,
        surfaceVariant = semantic.soft, onSurfaceVariant = semantic.readableSecondary,
        outline = semantic.stroke,
    )) {
        CompositionLocalProvider(
            LocalNaosVisualState provides NaosVisualState(naosFamily, naosMaterial, dark)
        ) {
        confirmTeleport?.let { destination ->
            AlertDialog(
                onDismissRequest = { confirmTeleport = null },
                title = { Text("結束目前路線並瞬移？") },
                text = { Text("瞬移至 ${destination.label()} 後，這趟路線將無法繼續。") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmTeleport = null
                        teleportTo(destination, routeEndConfirmed = true)
                    }) { Text("結束路線並瞬移") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmTeleport = null }) { Text("取消") }
                },
            )
        }
        if (confirmStopWalk) {
            AlertDialog(
                onDismissRequest = { confirmStopWalk = false },
                title = { Text("停止目前的路線？") },
                text = {
                    Text("停止後模擬 GPS 會停留在目前位置，不會自動恢復真實定位。若只是暫時停下，可改用「暫停」。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmStopWalk = false
                        if (WalkStopUiPolicy.canRequest(walkMode, walkPhase)) {
                            runCatching {
                                context.startService(MockLocationService.command(
                                    context, MockLocationService.ACTION_STOP_ROUTE))
                            }.onSuccess { message = "已要求停止路線，請確認手機定位狀態" }
                                .onFailure { message = "無法停止路線：${it.message ?: "請檢查系統狀態"}" }
                        }
                    }) { Text("確認停止") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmStopWalk = false }) {
                        Text("保留目前狀態")
                    }
                },
            )
        }
        confirmStartMode?.let { mode ->
            val ready = PreparedRouteState.get(mode)
            AlertDialog(
                onDismissRequest = { confirmStartMode = null },
                title = { Text("確認道路吸附位置") },
                text = {
                    Text("所選路點距離最近可步行道路最多約 " +
                        "${ready?.maxSnapMetres?.toInt() ?: 0} 公尺。" +
                        " 起點約偏移 ${ready?.originSnapMetres?.toInt() ?: 0} 公尺。" +
                        " 開始後會先移動到吸附的道路位置，請確認地圖上的預覽路線。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmStartMode = null
                        startPreparedWalk(mode)
                    }) { Text("確認並開始") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmStartMode = null }) { Text("返回預覽") }
                },
            )
        }
        if (showOverlayGuide) {
            OverlayGuideDialog(onFinished = {
                prefs.markOverlayGuideSeen()
                showOverlayGuide = false
                if (showOverlayAfterGuide) {
                    showOverlayAfterGuide = false
                    requestOverlayEnabled()
                }
            })
        }
        if (activePage == BeePage.MAP && tab == ToolTab.ROUTE) {
            promoteFirstStopRevision?.let { expected ->
                val first = roadStops.firstOrNull()
                AlertDialog(
                    onDismissRequest = { promoteFirstStopRevision = null },
                    title = { Text("將第一個路點設為起點？") },
                    text = { Text("原第 1 點會成為路線起點，其餘路點依序重新編號，並清除舊道路預覽。此操作只修改草稿及地圖，不移動 GPS。") },
                    confirmButton = { TextButton(enabled = first != null && !planning && !activeRouteWalk &&
                        expected == routeDraft.revision, onClick = {
                        promoteFirstStopRevision = null
                        if (first != null && LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) &&
                            prefs.promoteFirstRouteStopIfCurrent(expected)) {
                            routeEditingStopIndex = null
                            routeStopActionIndex = null
                            selectionExplicit = false
                            focusMapPoint(first)
                            closeDetailsRequest++
                            message = if (roadStops.size == 1) "已設定新起點，請加入下一個路點"
                                else "已將第一點設為起點；其餘路點重新編號，請重新規劃"
                        } else message = "路線已變更或目前無法編輯，請重新確認"
                    }) { Text("設為起點") } },
                    dismissButton = { TextButton(onClick = { promoteFirstStopRevision = null }) { Text("取消") } },
                )
            }
            routeStopActionIndex?.let { index ->
                AlertDialog(
                    onDismissRequest = { routeStopActionIndex = null },
                    title = { Text("第 ${index + 1} 點") },
                    text = {
                        Column {
                            Text("重新選擇位置，或從路線中刪除此點。其餘路點會重新依序編號。")
                            if (index == 0) TextButton(
                                enabled = !planning && !activeRouteWalk && routeStopActionRevision == routeDraft.revision,
                                onClick = {
                                    promoteFirstStopRevision = routeStopActionRevision
                                    routeStopActionIndex = null
                                },
                            ) { Text("將第一點設為起點") }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            routeStopActionIndex = null
                            if (index in roadStops.indices && !RouteDraftState.planning.value &&
                                RouteDraftState.snapshot().revision == routeDraft.revision &&
                                walkPhase !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                                routeEditingStopIndex = index
                                message = "請點地圖重新選擇第 ${index + 1} 點"
                            } else message = "行走中不能修改路點，請先停止"
                        }) { Text("重新選點") }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = { routeStopActionIndex = null }) { Text("取消") }
                            TextButton(onClick = {
                                routeStopActionIndex = null
                                if (walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                                    message = "行走中不能刪除路點，請先停止"
                                } else if (commitDraft(routeDraft.revision, RoutePointDraft.remove(roadStops, index))) {
                                    routeEditingStopIndex = null
                                    message = "已刪除第 ${index + 1} 點；其餘路點已重新編號"
                                }
                            }) { Text("刪除") }
                        }
                    },
                )
            }
        }
        val routeHint = when {
            planning -> "規劃中，路點已鎖定"
            walkPhase == WalkPhase.MOVING || walkPhase == WalkPhase.PAUSED -> "停止行走後可編輯路點"
            routeEditingStopIndex != null -> "點地圖重選第 ${(routeEditingStopIndex ?: 0) + 1} 點"
            roadStops.size >= RoutePointDraft.maxStops(routeDraft.loop) -> "路點已滿，可規劃路線"
            else -> "點地圖加入第 ${roadStops.size + 1} 點"
        }
        // Keep one native map instance after the first map visit. Settings and
        // permissions cover it in the same composition instead of destroying it.
        Box(Modifier.fillMaxSize().background(semantic.bg)) {
            if (mapMounted || activePage == BeePage.MAP) MapFirstShell(
                controlsVisible = activePage == BeePage.MAP,
                dark = dark,
                modeIndex = tab.ordinal,
                modeTitle = tab.label,
                routeHint = routeHint,
                locationWarning = mockStatus.takeIf { it == LocationStatus.WRITE_FAILED },
                message = if (tab == ToolTab.ROUTE) when {
                    planning -> "正在規劃可步行道路…"
                    planningNotice.error -> planningNotice.text
                    routePreviewStale && routeDraft.loop -> "循環路線已預覽；App 僅供查看，需非循環路線才可開始"
                    routePreviewStale -> "保留道路預覽；目前位置已偏離起點，請改用目前位置重新規劃"
                    planningNotice.text.isNotBlank() -> planningNotice.text
                    else -> message
                } else message,
                coordinateInput = coordinateInput,
                coordinateInputDismissToken = coordinateInputDismissToken,
                onCoordinateChange = { coordinateInput = it },
                onCoordinateTeleport = ::applyCoordinateInput,
                onCurrentLocation = {
                    coordinateInputDismissToken++
                    activePage = BeePage.MAP
                    mapExplore = false
                    goToCurrentMapPosition()
                },
                onFavourites = {
                    routeLibraryFeedback = ""
                    if (!savingPlace) placeSaveMessage = ""
                    showFavourites = true
                    coordinateInputDismissToken++
                },
                openDetailsRequest = openDetailsRequest,
                closeDetailsRequest = closeDetailsRequest,
                onMode = { index ->
                    coordinateInputDismissToken++
                    if (index !in 0..1) activePage = BeePage.SETTINGS
                    else tab = ToolTab.entries[index]
                    routeEditingStopIndex = null
                    routeStopActionIndex = null
                    mapExplore = false
                },
                onSettings = { activePage = BeePage.SETTINGS },
                onWifiSettings = {
                    showWifiPanel = true
                    activePage = BeePage.SETTINGS
                },
                overlayVisible = overlayVisible,
                onToggleOverlay = { toggleOverlayControl() },
                onPermissions = { activePage = BeePage.PERMISSIONS },
                mapExplore = mapExplore,
                onCloseExplore = { mapExplore = false },
                routeStopsCount = roadStops.size,
                walkingProgress = walkingProgress,
                walkEstimatedSteps = walkEstimatedSteps,
                walkStopped = walkPhase == WalkPhase.PARKED &&
                    tab == ToolTab.ROUTE && walkMode == WalkMode.ROUTE,
                routeArrivalConfirmed = routeArrivalId != null && walkPhase == WalkPhase.PARKED &&
                    walkMode == WalkMode.ROUTE && !planning,
                routeSpeedKmh = appliedSpeedKmh,
                routeActive = walkMode == WalkMode.ROUTE &&
                    walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED),
                routePaused = walkPhase == WalkPhase.PAUSED,
                routeCameraAvailable = routeCameraAvailable,
                routeCameraFollowing = routeCameraFollowing,
                onToggleRouteCameraFollow = {
                    if (routeCameraAvailable) {
                        routeCameraFollowing = !routeCameraFollowing
                        if (!routeCameraFollowing) cameraRequest = null
                    }
                },
                routePreviewReady = routePreviewReady,
                onReverseDraft = if (!planning && walkPhase !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) &&
                    RoutePointDraft.reverse(routeDraft.origin, routeDraft.stops, routeDraft.loop) != null) ({
                    val previous = routeDraft
                    val reversed = synchronized(RouteDraftState) {
                        LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) &&
                            prefs.reverseRouteDraftIfCurrent(previous.revision)
                    }
                    if (reversed) {
                        replacedDraft = previous
                        restoreIsReversal = true
                        message = "已反轉路線方向，請重新規劃"
                    } else message = "草稿已變更或目前無法編輯，請重新確認"
                }) else null,
                restoreDraftLabel = if (restoreIsReversal) "復原反轉" else "復原載入前的草稿",
                onRestoreDraft = replacedDraft?.takeIf { previous ->
                    previous.revision + 1 == routeDraft.revision &&
                        walkPhase !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) && !planning
                }?.let { previous -> {
                    val restored = synchronized(RouteDraftState) {
                        LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED) &&
                            prefs.restoreRouteDraftIfCurrent(previous)
                    }
                    if (restored) message = "已復原原本的路線草稿"
                    else message = "草稿已變更，請確認目前路線"
                    replacedDraft = null
                } },
                routePreviewStale = routePreviewStale,
                routeSnapMetres = preparedRoute?.maxSnapMetres ?: 0.0,
                routePlanning = planning,
                onSaveDraft = { saveRouteRevision = routeDraft.revision; saveRouteName = "" },
                onRouteUndo = {
                    if (walkPhase !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                        when (tab) {
                            ToolTab.ROUTE -> {
                                if (commitDraft(routeDraft.revision, RoutePointDraft.undo(roadStops))) {
                                    routeEditingStopIndex = null
                                    message = "已移除最後一個路點，請點地圖重新選取"
                                }
                            }
                            else -> Unit
                        }
                    }
                },
                onRoutePrimary = { handleJourneyPrimary() },
                onRouteStop = ::requestStopWalk,
                mapContent = { focusScrollYPx ->
            LocationMap(
                provider = provider, dark = dark,
                interactive = activePage == BeePage.MAP,
                selected = if (selectionExplicit) selected
                    else mockPosition ?: phonePosition ?: selected,
                selectionActive = selectionExplicit,
                current = mockPosition ?: phonePosition,
                currentIsMock = mockPosition != null,
                start = if (tab == ToolTab.ROUTE) preparedRoute?.takeIf { routePreviewShown }?.origin ?: routePlanOrigin else null,
                stops = if (tab == ToolTab.ROUTE) roadStops else emptyList(),
                road = displayedRoad,
                routeSegments = displayedSegments,
                previewRoad = tab == ToolTab.ROUTE && !activeRouteWalk && routePreviewShown,
                cameraRequest = cameraRequest?.copy(focusScrollYPx = focusScrollYPx),
                viewport = mapViewport,
                onViewport = { mapViewport = it },
                onCameraApplied = { id ->
                    if (cameraRequest?.id == id) cameraRequest = null
                },
                mapExplore = mapExplore,
                onCameraFailure = { message = it },
                onCameraGesture = ::stopRouteCameraFollow,
                flowerSpots = emptyList(),
                onLongPick = { point -> mapContextPoint = point },
                onPick = { point ->
                    stopRouteCameraFollow()
                    coordinateInputDismissToken++
                    selectionExplicit = true
                    if (mapExplore) mapExplore = false
                    when (tab) {
                        ToolTab.ROUTE -> {
                            selected = point
                            if (RouteDraftState.planning.value ||
                                walkPhase in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                                message = "規劃或行走中不可修改路點"
                            } else {
                                val edit = RoutePointDraft.select(
                                    roadStops, routePlanOrigin, point,
                                    routeEditingStopIndex, loop = routeDraft.loop,
                                )
                                when (edit.outcome) {
                                    RoutePointDraft.Outcome.ADDED -> {
                                        if (commitDraft(routeDraft.revision, edit.stops))
                                            message = "已加入第 ${edit.index + 1} 點"
                                    }
                                    RoutePointDraft.Outcome.REPLACED -> {
                                        if (commitDraft(routeDraft.revision, edit.stops)) {
                                            routeEditingStopIndex = null
                                            message = "已重新選擇第 ${edit.index + 1} 點"
                                        }
                                    }
                                    RoutePointDraft.Outcome.DUPLICATE ->
                                        message = "該位置已經是路點，請選擇其他位置"
                                    RoutePointDraft.Outcome.TOO_CLOSE_TO_ORIGIN ->
                                        message = "此位置太接近目前起點，請選擇其他位置"
                                    RoutePointDraft.Outcome.FULL ->
                                        message = "最多 ${RoutePointDraft.maxStops(routeDraft.loop)} 個目的地"
                                    RoutePointDraft.Outcome.INVALID_INDEX -> {
                                        routeEditingStopIndex = null
                                        message = "路點已變更，請重新點選"
                                    }
                                }
                            }
                        }
                        else -> {
                            selected = point
                            message = "已選位置：${point.label()}"
                        }
                    }
                },
                onFlowerPick = { _ -> Unit },
                onStopPick = when (tab) {
                    ToolTab.ROUTE -> { index: Int ->
                        stopRouteCameraFollow()
                        coordinateInputDismissToken++
                        if (index in roadStops.indices) {
                            routeStopActionRevision = routeDraft.revision
                            routeStopActionIndex = index
                            message = if (index == 0) "已點選第一點，可設為起點、刪除或重新選位置"
                                else "已點選第 ${index + 1} 點，可刪除或重新選位置"
                        }
                    }
                    else -> null
                },
                modifier = Modifier.fillMaxSize()
            )
                },
                modeContent = {
                    if (tab == ToolTab.TELEPORT) Text(
                        when {
                            mockPosition != null -> "🐝 目前模擬位置 · ${mockPosition!!.label()}"
                            phonePosition != null -> "● 手機目前位置 · ${phonePosition!!.label()}"
                            else -> "● 目前位置尚未取得，請確認 Android 定位權限"
                        },
                        color = muted, fontSize = 12.sp,
                    )
                        when (tab) {
                            ToolTab.TELEPORT -> {
                                Text("瞬移到指定位置", fontWeight = FontWeight.Bold, color = foreground)
                                Text("選取：" + selected.label(), color = muted, fontSize = 13.sp)
                                Text("選取座標後確認。", color = muted, fontSize = 12.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            closeDetailsRequest++
                                            teleportTo(selected)
                                        },
                                        modifier = Modifier.weight(1f).height(52.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = honey, contentColor = Color.White,
                                        )
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            NaosActionIcon(NaosActionGlyph.VIRTUAL_GPS, Color.White)
                                            Text("瞬移並停留")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching { context.startService(MockLocationService.stopIntent(context)) }
                                            message = "正在恢復真實定位"
                                        },
                                        enabled = mockPosition != null,
                                        modifier = Modifier.weight(.9f).height(52.dp),
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            NaosActionIcon(NaosActionGlyph.REAL_GPS, foreground)
                                            Text("恢復真實 GPS")
                                        }
                                    }
                                }
                                if (mockPosition != null) {
                                    Text("模擬座標：${mockPosition!!.label()}", fontSize = 12.sp, color = muted)
                                }
                                TextButton(
                                    enabled = !savingPlace,
                                    onClick = ::saveCurrentMockPlace
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        NaosModeIcon(3, foreground)
                                        Text(if (savingPlace) "正在自動命名…" else "收藏模擬位置")
                                    }
                                }
                            }
                            ToolTab.ROUTE -> {
                                JourneyControls(
                                    mode = WalkMode.ROUTE,
                                    stops = routeDraft.stops,
                                    draftRevision = routeDraft.revision,
                                    origin = routePlanOrigin,
                                    activeMode = walkMode,
                                    phase = walkPhase,
                                    walkEstimatedSteps = walkEstimatedSteps,
                                    speedPreset = speedPreset,
                                    speedProfile = speedProfile,
                                    appliedSpeedKmh = appliedSpeedKmh,
                                    onSpeedSelected = ::chooseSpeedProfile,
                                    foreground = foreground, muted = muted,
                                    onUndo = {
                                        if (roadStops.isNotEmpty() &&
                                            commitDraft(routeDraft.revision, RoutePointDraft.undo(roadStops))) {
                                            routeEditingStopIndex = null
                                            message = "已撤銷最後一個路點"
                                        }
                                    },
                                    onClear = {
                                        if (commitDraft(routeDraft.revision, emptyList())) {
                                            routeEditingStopIndex = null
                                            message = "所有路點已清除"
                                        }
                                    },
                                    preparedRoad = if (routePreviewShown) routeRoadPreview else emptyList(),
                                    previewCanStart = routePreviewReady,
                                    previewStale = routePreviewStale,
                                    planningMessage = if (planningNotice.error) planningNotice.text else message,
                                    routePlanning = planning,
                                    snapMetres = preparedRoute?.maxSnapMetres ?: 0.0,
                                    loop = routeDraft.loop,
                                    onLoopChange = { next ->
                                        if (next && routeDraft.stops.size > RoutePointDraft.MAX_LOOP_STOPS)
                                            message = "循環預覽最多 ${RoutePointDraft.MAX_LOOP_STOPS} 個目的地"
                                        else if (!prefs.saveRouteOptionsIfCurrent(routeDraft.revision, routeDraft.origin, next))
                                            message = "路線已變更，請重新確認"
                                    },
                                    onUseCurrentOrigin = {
                                        if (!prefs.saveRouteOptionsIfCurrent(routeDraft.revision, null, routeDraft.loop))
                                            message = "路線已變更，請重新確認"
                                        else {
                                            PreparedRouteState.set(WalkMode.ROUTE, null)
                                            message = "已改用目前位置為規劃起點"
                                        }
                                    },
                                    onPromoteFirstStop = { expected ->
                                        if (expected == RouteDraftState.snapshot().revision && !planning &&
                                            LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED))
                                            promoteFirstStopRevision = expected
                                        else message = "路線已變更或目前無法編輯，請重新確認"
                                    },
                                    onRoutePrimary = { handleJourneyPrimary() },
                                    onRouteStop = ::requestStopWalk,
                                    onLocateStop = { point ->
                                        focusMapPoint(point)
                                        closeDetailsRequest++
                                    },
                                    onMoveStop = { expectedRevision, from, to ->
                                        val current = RouteDraftState.snapshot()
                                        if (planning || LocationStatus.phase.value in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                                            message = "路線規劃或行走中，不能排序路點"
                                        } else if (current.revision != expectedRevision ||
                                            !prefs.saveRouteDraftIfCurrent(expectedRevision,
                                                RoutePointDraft.moveTo(current.stops, from, to))) {
                                            message = "路點已在其他介面變更，請重新排序"
                                        } else {
                                            message = "路點順序已更新，請重新預覽道路"
                                        }
                                    },
                                    onDeleteStop = { expectedRevision, index ->
                                        val current = RouteDraftState.snapshot()
                                        if (!planning && LocationStatus.phase.value !in listOf(WalkPhase.MOVING, WalkPhase.PAUSED)) {
                                            if (current.revision != expectedRevision ||
                                                !prefs.saveRouteDraftIfCurrent(expectedRevision, RoutePointDraft.remove(current.stops, index)))
                                                message = "路點已變更，請重新確認"
                                        }
                                    },
                                )
                            }
                        }
                },
            )
            if (activePage != BeePage.MAP) {
                Box(Modifier.fillMaxSize().background(semantic.bg)
                    .pointerInput(Unit) {
                        // Participate in hit testing even on blank settings space.
                        // Do not consume children's events: switches, scrolling and
                        // text editing must keep their normal gesture handling.
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent(PointerEventPass.Final)
                        }
                    }) {
            if (activePage == BeePage.PERMISSIONS) BeePermissionWizard(
                dark = dark,
                initial = !prefs.setupCompleted(),
                onFinish = {
                    prefs.setSetupCompleted(true)
                    phoneLocationRefresh++
                    activePage = BeePage.MAP
                },
                onExit = { activePage = BeePage.MAP },
            )
            if (activePage == BeePage.SETTINGS) BeeSettingsScreen(
                dark = dark,
                provider = provider,
                appearance = appearance,
                defaultSpeed = defaultSpeedProfile,
                virtualStrideMetres = virtualStrideMetres,
                mockGpsJitterLevel = mockGpsJitterLevel,
                overlayVisible = overlayVisible,
                mockActive = mockPosition != null,
                showWifiPanel = showWifiPanel,
                checkpoint = checkpoint,
                onProvider = {
                    provider = it
                    prefs.setProvider(it)
                },
                onAppearance = {
                    appearance = it
                    prefs.setAppearance(it)
                    if (overlayVisible) runCatching {
                        context.startService(MockLocationService.command(
                            context, MockLocationService.ACTION_REFRESH_OVERLAY_APPEARANCE))
                    }.onFailure { message = "已切換主題，浮窗更新失敗：${it.message}" }
                },
                onDefaultSpeed = ::setDefaultWalkSpeed,
                onVirtualStrideMetres = {
                    prefs.setVirtualStrideMetres(it)
                    virtualStrideMetres = it
                    message = "虛擬步幅已設定為 ${String.format(java.util.Locale.US, "%.1f", it * 100).removeSuffix(".0")} 公分，下一次行走生效"
                },
                onMockGpsJitterLevel = ::setMockGpsJitter,
                onPermissions = { activePage = BeePage.PERMISSIONS },
                overlayGuideEnabled = guideEnabled,
                overlayHoldHints = holdHints,
                onOverlayGuideEnabled = {
                    guideEnabled = it
                    prefs.setOverlayFirstUseGuideEnabled(it)
                },
                onOverlayHoldHints = {
                    holdHints = it
                    prefs.setOverlayLongPressTips(it)
                },
                onReplayOverlayGuide = {
                    showOverlayAfterGuide = false
                    showOverlayGuide = true
                },
                onOverlay = { toggleOverlayControl() },
                onToggleWifi = { showWifiPanel = false },
                onAskLocation = {
                    requestLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                },
                onMessage = { message = it },
                statusMessage = message,
                onBack = { activePage = BeePage.MAP },
            )
                }
            }
        if (activePage == BeePage.MAP) mapContextPoint?.let { point ->
            val coordinate = String.format(java.util.Locale.US, "%.6f, %.6f", point.latitude, point.longitude)
            AlertDialog(
                onDismissRequest = { mapContextPoint = null },
                title = { Text("地圖座標") },
                text = {
                    Column {
                        Text(coordinate)
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("座標", coordinate))
                            mapContextPoint = null
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                                modifier = Modifier.fillMaxWidth()) {
                                NaosActionIcon(NaosActionGlyph.COPY, androidx.compose.material3.LocalContentColor.current)
                                Text("複製座標")
                            }
                        }
                        TextButton(onClick = {
                            focusMapPoint(point)
                            mapContextPoint = null
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                                modifier = Modifier.fillMaxWidth()) {
                                NaosActionIcon(NaosActionGlyph.MAP_VIEW, androidx.compose.material3.LocalContentColor.current)
                                Text("地圖移至此處")
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { mapContextPoint = null }) { Text("關閉") } },
            )
        }
        if (showFavourites && activePage == BeePage.MAP) {
            ExperimentalVisualSheet(
                sameWindow = VisualSheetPolicy.useSameWindow(preferSameWindowSheet, allowVisualSheetExperiment),
                allowSwitch = allowVisualSheetExperiment,
                onSwitch = {
                    preferSameWindowSheet = !preferSameWindowSheet
                    showFavourites = false
                },
                onDismissRequest = { showFavourites = false },
                containerColor = semantic.surface,
                contentColor = foreground,
            ) {
                FavouritesPanel(
                    prefs = prefs,
                    onExportLegacy = { exportFlowers.launch("PikminBee-legacy-flowers.geojson") },
                    places = places,
                    routes = savedRoutes,
                    placeSort = favouritePlaceSort,
                    onPlaceSort = { favouritePlaceSort = it },
                    groupByCountry = favouritePlacesGrouped,
                    onGroupByCountry = { favouritePlacesGrouped = it },
                    routeSort = favouriteRouteSort,
                    onRouteSort = { favouriteRouteSort = it },
                    foreground = foreground,
                    muted = muted,
                    savingPlace = savingPlace,
                    placeSaveMessage = placeSaveMessage,
                    onAddPlace = ::saveCurrentMockPlace,
                    initialRoutes = tab == ToolTab.ROUTE,
                    canAddRoute = roadStops.isNotEmpty() && !planning,
                    onAddRoute = {
                        saveRouteRevision = routeDraft.revision
                        saveRouteName = ""
                    },
                    onSelectPlace = { place ->
                        showFavourites = false
                        selected = place.coordinate
                        selectionExplicit = true
                        tab = ToolTab.TELEPORT
                        focusMapPoint(place.coordinate)
                        message = "已在地圖選取「${place.name}」，尚未瞬移"
                    },
                    onRenamePlace = { place, name ->
                        if (prefs.renamePlace(place.id, name)) {
                            message = "已更新收藏名稱，不會移動 GPS"
                        } else message = "收藏名稱無效或地點不存在"
                    },
                    onDeletePlace = { place ->
                        prefs.removePlace(place.id)
                        message = "已移除收藏「${place.name}」"
                    },
                    backfillBusy = backfillingPlaces,
                    backfillMessage = backfillResult,
                    onBackfill = { selectedId ->
                        if (!backfillingPlaces) {
                            backfillingPlaces = true
                            backfillResult = "正在查詢舊收藏缺少的國家、城市及時區…"
                            work.launch {
                                var improved = 0
                                var attempted = 0
                                try {
                                    // Bounded, explicit batch: never poll Photon on GPS ticks.
                                    val pending = SavedPlaceMetadataPolicy.candidates(
                                        prefs.places(), selectedId, lastBatchPlaceId)
                                    pending.forEach { place ->
                                        if (selectedId == null) lastBatchPlaceId = place.id
                                        val details = placeLookup.suggest(place.coordinate)
                                        if (prefs.enrichSavedPlace(place.id, place.coordinate, details))
                                            improved++
                                        attempted++
                                        kotlinx.coroutines.delay(900L) // courteous public API pacing
                                    }
                                    backfillResult = SavedPlaceMetadataPolicy.resultMessage(attempted, improved,
                                        selectedId?.let { id -> prefs.places().find { it.id == id } })
                                } catch (e: Exception) {
                                    backfillResult = "補齊中斷：${e.message ?: "網路不可用"}，既有收藏不受影響"
                                } finally {
                                    backfillingPlaces = false
                                }
                            }
                        }
                    },
                    routeContent = { displayedRoutes, searching ->
                        RouteLibraryPanel(
                            feedback = routeLibraryFeedback, searching = searching,
                            needsWaypoint = roadStops.isEmpty(),
                            routes = displayedRoutes,
                            foreground = foreground, muted = muted,
                            onRename = ::renameRoute,
                            onLoad = { route -> loadRoute(route.id) },
                            onSelectOrigin = { route ->
                                val origin = route.origin ?: route.stops.first()
                                showFavourites = false
                                tab = ToolTab.TELEPORT
                                selected = origin
                                selectionExplicit = true
                                coordinateInput = origin.label()
                                focusMapPoint(origin)
                                Toast.makeText(context, "已選取原起點，按右側箭頭即可瞬移", Toast.LENGTH_LONG).show()
                            },
                            onExport = { route ->
                                routeLibraryFeedback = ""
                                exportRouteId = route.id
                                exportGpx.launch(route.fileName())
                            },
                            onDelete = ::deleteRoute,
                            onImport = {
                                routeLibraryFeedback = ""
                                importDraftToken = RouteDraftState.captureImportToken()
                                importGpx.launch(arrayOf(
                                    "application/gpx+xml", "application/xml", "text/xml", "*/*"))
                            },
                        )
                    },
                )
            }
        }
        }
        saveRouteRevision?.let { revision ->
            AlertDialog(
                onDismissRequest = { saveRouteRevision = null },
                title = { Text("收藏路線") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("保存起點、路點順序及循環設定。載入只恢復草稿，不會開始行走。")
                        OutlinedTextField(value = saveRouteName, onValueChange = { saveRouteName = it.take(60) },
                            singleLine = true, label = { Text("路線名稱") })
                    }
                },
                confirmButton = { TextButton(enabled = saveRouteName.isNotBlank(), onClick = {
                    if (saveRoute(saveRouteName.trim(), revision)) saveRouteRevision = null
                }) { Text("儲存") } },
                dismissButton = { TextButton(onClick = { saveRouteRevision = null }) { Text("取消") } },
            )
        }
        pendingSimplifiedGpx?.let { (candidate, draftToken) ->
            AlertDialog(
                onDismissRequest = { pendingSimplifiedGpx = null },
                title = { Text("簡化 GPX 軌跡再匯入？") },
                text = {
                    Text(
                        "原始軌跡有 " + candidate.originalPoints + " 個點，將保留 " +
                            candidate.stops.size + " 個主要路點。這不會原樣重播 GPX 軌跡；" +
                            "之後開始行走時仍需重新規劃行人道路。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        acceptImportedGpx(candidate, draftToken)
                        pendingSimplifiedGpx = null
                    }) { Text("確認匯入") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingSimplifiedGpx = null
                        reportRouteLibrary("已取消匯入，原有收藏與路點不變")
                    }) { Text("取消") }
                },
            )
        }
        }
    }
}
