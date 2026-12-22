package com.naos.pikminbee.ui

import com.naos.pikminbee.data.AppPreferences
import com.naos.pikminbee.data.SavedLibraryBatch

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naos.pikminbee.data.SavedPlace
import com.naos.pikminbee.data.SavedPlaceListPolicy
import com.naos.pikminbee.data.SavedPlaceTimePolicy
import com.naos.pikminbee.data.SavedPlaceMetadataPolicy
import com.naos.pikminbee.data.SavedRoute
import com.naos.pikminbee.data.SavedRouteListPolicy
import kotlinx.coroutines.delay

/** Compact two-line place cards; selection never starts mock GPS. */
@Composable
internal fun FavouritesPanel(
    prefs: AppPreferences,
    places: List<SavedPlace>,
    routes: List<SavedRoute>,
    foreground: Color,
    muted: Color,
    onSelectPlace: (SavedPlace) -> Unit,
    onRenamePlace: (SavedPlace, String) -> Unit,
    onDeletePlace: (SavedPlace) -> Unit,
    savingPlace: Boolean,
    placeSaveMessage: String,
    onAddPlace: () -> Unit,
    onExportLegacy: () -> Unit,
    initialRoutes: Boolean = false,
    canAddRoute: Boolean = false,
    onAddRoute: () -> Unit = {},
    backfillBusy: Boolean,
    backfillMessage: String,
    onBackfill: (Long?) -> Unit,
    placeSort: SavedPlaceListPolicy.Sort,
    onPlaceSort: (SavedPlaceListPolicy.Sort) -> Unit,
    groupByCountry: Boolean,
    onGroupByCountry: (Boolean) -> Unit,
    routeSort: SavedRouteListPolicy.Sort,
    onRouteSort: (SavedRouteListPolicy.Sort) -> Unit,
    routeContent: @Composable (List<SavedRoute>, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val flagCache = remember(context) { SavedPlaceFlagCache<ImageBitmap>() }
    var search by remember { mutableStateOf("") }
    var showingRoutes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialRoutes) }
    var deleting by remember { mutableStateOf<SavedPlace?>(null) }
    var renaming by remember { mutableStateOf<SavedPlace?>(null) }
    var newName by remember { mutableStateOf("") }
    var menuId by remember { mutableStateOf<Long?>(null) }
    var helpOpen by remember { mutableStateOf(false) }
    var headerMenuOpen by remember { mutableStateOf(false) }
    var manageOpen by remember { mutableStateOf(false) }
    var managementMessage by remember { mutableStateOf("") }
    var placeCategory by remember { mutableStateOf<String?>(null) }
    var routeCategory by remember { mutableStateOf<String?>(null) }
    val placeCategories = remember(places) { places.mapNotNull(SavedPlace::category).distinct().sorted() }
    val routeCategories = remember(routes) { routes.mapNotNull(SavedRoute::category).distinct().sorted() }
    val selectedPlaceCategory = placeCategory?.takeIf(placeCategories::contains)
    val selectedRouteCategory = routeCategory?.takeIf(routeCategories::contains)
    val documentActions = savedLibraryDocumentActions(prefs) { managementMessage = it }
    val clockSnapshot = remember {
        mutableStateOf(SavedPlaceTimePolicy.ClockSnapshot(System.currentTimeMillis()))
    }
    LaunchedEffect(Unit) {
        while (true) {
            // Align updates to the actual minute boundary rather than opening time.
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            clockSnapshot.value = SavedPlaceTimePolicy.ClockSnapshot(System.currentTimeMillis())
        }
    }
    val orderedPlaces = remember(places, placeSort) {
        SavedPlaceListPolicy.ordered(places, placeSort)
    }
    val display = remember(orderedPlaces, search, selectedPlaceCategory) {
        val matches = SavedPlaceListPolicy.matching(orderedPlaces, search)
        if (selectedPlaceCategory == null) matches else matches.filter { it.category == selectedPlaceCategory }
    }
    val countryGroups = remember(display, groupByCountry) {
        if (groupByCountry) SavedPlaceListPolicy.byCountry(display).entries.sortedBy { it.key == null }
        else emptyList()
    }
    val groupedDisplay = remember(display, countryGroups) {
        if (countryGroups.isEmpty()) display else countryGroups.flatMap { it.value }
    }
    val countryHeadings = remember(countryGroups) {
        countryGroups.associate { (code, group) ->
            val country = if (code == null) "未知國家或地區"
                else group.firstNotNullOfOrNull { it.countryName?.trim()?.takeIf(String::isNotEmpty) } ?: code
            group.first().id to country
        }
    }
    val orderedRoutes = remember(routes, routeSort) {
        SavedRouteListPolicy.ordered(routes, routeSort)
    }
    val displayedRoutes = remember(orderedRoutes, search, selectedRouteCategory) {
        SavedRouteListPolicy.matching(orderedRoutes, search, selectedRouteCategory)
    }
    val hasIncomplete = remember(places) { places.any(SavedPlaceMetadataPolicy::incomplete) }
    val controls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("收藏地點與路線", color = foreground, fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = if (showingRoutes) onAddRoute else onAddPlace,
                    enabled = if (showingRoutes) canAddRoute else !savingPlace,
                    modifier = Modifier.semantics { contentDescription = if (showingRoutes) "收藏目前路線" else "收藏目前模擬位置" }) {
                    Text(if (!showingRoutes && savingPlace) "…" else "+", fontSize = 25.sp, color = androidx.compose.material3.LocalContentColor.current)
                }
                Box {
                    IconButton(onClick = { headerMenuOpen = true },
                        modifier = Modifier.semantics {
                            contentDescription = "收藏說明與更多操作"
                        }) {
                        NaosActionIcon(NaosActionGlyph.MORE, foreground)
                    }
                    DropdownMenu(expanded = headerMenuOpen, onDismissRequest = { headerMenuOpen = false }) {
                        DropdownMenuItem(text = { Text("收藏操作說明") }, onClick = {
                            headerMenuOpen = false; helpOpen = true
                        })
                        DropdownMenuItem(
                            text = { Text("批次管理") },
                            enabled = if (showingRoutes) displayedRoutes.isNotEmpty() else display.isNotEmpty(),
                            onClick = { headerMenuOpen = false; manageOpen = true },
                        )
                        DropdownMenuItem(text = { Text("匯入收藏備份") }, enabled = !documentActions.busy, onClick = {
                            headerMenuOpen = false; documentActions.chooseBackup()
                        })
                        DropdownMenuItem(text = { Text("匯出收藏備份") }, enabled = !documentActions.busy, onClick = {
                            headerMenuOpen = false; documentActions.exportBackup()
                        })
                        if (showingRoutes) DropdownMenuItem(text = { Text("匯出舊花點資料（GeoJSON）") }, onClick = {
                            headerMenuOpen = false; onExportLegacy()
                        })
                        if (!showingRoutes && hasIncomplete) DropdownMenuItem(
                            text = { Text("補齊舊收藏資料") }, enabled = !backfillBusy, onClick = {
                                headerMenuOpen = false; onBackfill(null)
                            })
                    }
                }
            }
            if (documentActions.busy || managementMessage.isNotBlank()) {
                Text(if (documentActions.busy) "正在處理收藏備份…" else managementMessage,
                    color = foreground, fontSize = 12.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (!showingRoutes && (backfillBusy || backfillMessage.isNotBlank())) {
                Text(if (backfillBusy) "正在補齊收藏資料…" else backfillMessage, color = muted, fontSize = 12.sp)
            }
            if (!showingRoutes && placeSaveMessage.isNotBlank()) {
                Text(placeSaveMessage, color = foreground, fontSize = 13.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showingRoutes) {
                    OutlinedButton(onClick = { showingRoutes = false }, modifier = Modifier.weight(1f)) {
                        Text("地點（${places.size}）")
                    }
                    Button(onClick = { showingRoutes = true }, modifier = Modifier.weight(1f)) {
                        Text("路線（${routes.size}）")
                    }
                } else {
                    Button(onClick = { showingRoutes = false }, modifier = Modifier.weight(1f)) {
                        Text("地點（${places.size}）")
                    }
                    OutlinedButton(onClick = { showingRoutes = true }, modifier = Modifier.weight(1f)) {
                        Text("路線（${routes.size}）")
                    }
                }
            }
            if ((if (showingRoutes) routes.isNotEmpty() else places.isNotEmpty()) || search.isNotEmpty()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val showSortLabel = maxWidth >= 420.dp
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search, onValueChange = { search = it.take(80) },
                            placeholder = { Text("搜尋地名、城市、國家或路線") },
                            label = { Text("搜尋收藏") }, singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FavouriteSortButton(
                            showLabel = showSortLabel,
                            showingRoutes = showingRoutes,
                            foreground = foreground,
                            placeSort = placeSort,
                            onPlaceSort = onPlaceSort,
                            groupByCountry = groupByCountry,
                            onGroupByCountry = onGroupByCountry,
                            routeSort = routeSort,
                            onRouteSort = onRouteSort,
                            categories = if (showingRoutes) routeCategories else placeCategories,
                            category = if (showingRoutes) selectedRouteCategory else selectedPlaceCategory,
                            onCategory = { if (showingRoutes) routeCategory = it else placeCategory = it },
                        )
                    }
                }
                val filterApplied = search.isNotBlank() ||
                    (if (showingRoutes) selectedRouteCategory != null else selectedPlaceCategory != null)
                BeeUiTokens.filteredCountLabel(
                    total = if (showingRoutes) routes.size else places.size,
                    visible = if (showingRoutes) displayedRoutes.size else display.size,
                    filtered = filterApplied,
                )?.let { result ->
                    Text(result, color = foreground, fontSize = BeeUiTokens.secondarySize,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
    if (manageOpen) {
        val library = if (showingRoutes) SavedLibraryBatch.Library.ROUTES else SavedLibraryBatch.Library.PLACES
        val items = if (showingRoutes) displayedRoutes.map { SavedLibraryManagementItem(it.id, it.name, it.category) }
            else display.map { SavedLibraryManagementItem(it.id.toString(), it.name, it.category) }
        SavedLibraryManagementDialog(prefs, library, items, { managementMessage = it }, { manageOpen = false })
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val portraitHeight = 0.76f
        val scrollControls = maxHeight * portraitHeight < 320.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(if (scrollControls) 1f else portraitHeight)
                .padding(horizontal = 17.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!scrollControls) controls()
            LazyColumn(Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (scrollControls) item(key = "controls") { controls() }
                if (showingRoutes) {
                    item(key = "routes") { routeContent(displayedRoutes, search.isNotBlank() || selectedRouteCategory != null) }
                } else {
                    if (display.isEmpty()) item(key = "places-empty") {
                        Text(if (search.isNotBlank() || selectedPlaceCategory != null) "沒有符合搜尋條件的地點" else "尚無收藏地點",
                            color = muted, fontSize = 13.sp)
                    }
                    items(groupedDisplay, key = { "place-${it.id}" }) { place ->
                        countryHeadings[place.id]?.let { country ->
                            Text(country, color = foreground, fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                                    .semantics { heading() })
                        }
                        val flag = remember(flagCache, place.countryCode) {
                            flagCache.getOrLoad(place.countryCode) { path ->
                                runCatching {
                                    context.assets.open(path).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
                                }.getOrNull()
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(LocalNaosVisualState.current.palette.soft)
                                .clickable { onSelectPlace(place) }
                                .padding(start = 11.dp, end = 5.dp, top = 10.dp, bottom = 2.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (flag != null) Image(
                                    bitmap = flag,
                                    contentDescription = place.countryName ?: place.countryCode,
                                    modifier = Modifier.size(width = 28.dp, height = 20.dp),
                                ) else Text("—", color = muted, fontSize = 12.sp)
                                Text(place.name, color = foreground, fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).semantics { contentDescription = place.name })
                                FavouritePlaceClock(clockSnapshot, place.timeZoneId, place.countryCode, foreground, muted)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(place.coordinate.label(), color = muted, fontSize = 12.sp,
                                    modifier = Modifier.weight(1f))
                                Box {
                                    IconButton(onClick = { menuId = place.id },
                                        modifier = Modifier.semantics {
                                            contentDescription = "${place.name} 的更多操作"
                                        }) {
                                        NaosActionIcon(NaosActionGlyph.MORE, muted)
                                    }
                                    DropdownMenu(expanded = menuId == place.id, onDismissRequest = { menuId = null }) {
                                        DropdownMenuItem(text = { Text("改名") }, onClick = {
                                            menuId = null; renaming = place; newName = place.name
                                        })
                                        DropdownMenuItem(text = { Text("複製座標") }, onClick = {
                                            menuId = null
                                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                                            clipboard.setPrimaryClip(ClipData.newPlainText("PikminBee 座標", place.coordinate.label()))
                                            Toast.makeText(context, "已複製座標", Toast.LENGTH_SHORT).show()
                                        })
                                        if (SavedPlaceMetadataPolicy.incomplete(place)) DropdownMenuItem(
                                            text = { Text("補齊此地點資料") }, enabled = !backfillBusy, onClick = {
                                                menuId = null; onBackfill(place.id)
                                            })
                                        DropdownMenuItem(text = { Text("刪除", color = Color(0xFFC45A4A)) }, onClick = {
                                            menuId = null; deleting = place
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (helpOpen) AlertDialog(
        onDismissRequest = { helpOpen = false },
        title = { Text("收藏操作說明") },
        text = { Text(if (showingRoutes) "載入會將收藏放入路線草稿，不會自動開始行走。舊巡花收藏也會以一般路線載入。點 ⋯ 可改名、匯出 GPX 或刪除收藏。"
            else "＋ 收藏目前的模擬位置。點卡片只會選取地圖；⋯ 可改名、複製座標、刪除或補齊資料。當地日期時間依收藏地點時區，每分鐘更新；未知時區顯示 —/— —:—。僅明確收藏或補齊時才查詢地標與時區。") },
        confirmButton = { TextButton(onClick = { helpOpen = false }) { Text("關閉") } },
    )
    renaming?.let { place ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("修改收藏地名") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it.take(80) },
                    label = { Text("地點名稱") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        onRenamePlace(place, newName.trim())
                        renaming = null
                    },
                ) { Text("儲存") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("取消") }
            },
        )
    }
    deleting?.let { place ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("刪除收藏地點？") },
            text = { Text("將移除「${place.name}」，不會變更 GPS 或正在行走的路線。") },
            confirmButton = {
                TextButton(onClick = { onDeletePlace(place); deleting = null }) {
                    Text("確認刪除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
    }
}

/** Only the clock subtree observes the minute tick; the surrounding card does not. */
@Composable
private fun FavouritePlaceClock(
    snapshot: State<SavedPlaceTimePolicy.ClockSnapshot>,
    timeZoneId: String?,
    countryCode: String?,
    foreground: Color,
    muted: Color,
) {
    val clock = snapshot.value
    val local = remember(clock, timeZoneId, countryCode) {
        clock.localClock(timeZoneId, countryCode)
    }
    val dateTime = local ?: "—/— —:—"
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        NaosActionIcon(NaosActionGlyph.CLOCK, muted, Modifier.size(14.dp))
        Text(dateTime, color = foreground, fontSize = 12.sp,
            modifier = Modifier.semantics { contentDescription =
                if (local == null) "當地日期時間未知" else "當地日期時間 $dateTime" })
    }
}

@Composable
private fun FavouriteSortButton(
    showLabel: Boolean,
    showingRoutes: Boolean,
    foreground: Color,
    placeSort: SavedPlaceListPolicy.Sort,
    onPlaceSort: (SavedPlaceListPolicy.Sort) -> Unit,
    groupByCountry: Boolean,
    onGroupByCountry: (Boolean) -> Unit,
    routeSort: SavedRouteListPolicy.Sort,
    onRouteSort: (SavedRouteListPolicy.Sort) -> Unit,
    categories: List<String>,
    category: String?,
    onCategory: (String?) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val options = buildList {
        if (showingRoutes) {
            add(Triple("原本順序", routeSort == SavedRouteListPolicy.Sort.EXISTING) {
                onRouteSort(SavedRouteListPolicy.Sort.EXISTING)
            })
            add(Triple("最近新增", routeSort == SavedRouteListPolicy.Sort.NEWEST) {
                onRouteSort(SavedRouteListPolicy.Sort.NEWEST)
            })
            add(Triple("名稱", routeSort == SavedRouteListPolicy.Sort.NAME) {
                onRouteSort(SavedRouteListPolicy.Sort.NAME)
            })
        } else {
            add(Triple("最近新增", placeSort == SavedPlaceListPolicy.Sort.NEWEST) {
                onPlaceSort(SavedPlaceListPolicy.Sort.NEWEST)
            })
            add(Triple("名稱", placeSort == SavedPlaceListPolicy.Sort.NAME) {
                onPlaceSort(SavedPlaceListPolicy.Sort.NAME)
            })
        }
    }
    val buttonModifier = Modifier.semantics {
        contentDescription = "排序"
        options.firstOrNull { it.second }?.let { stateDescription = it.first }
    }
    Box {
        if (showLabel) {
            OutlinedButton(onClick = { menuOpen = true }, modifier = buttonModifier) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NaosActionIcon(NaosActionGlyph.SORT, foreground)
                    Text("排序")
                }
            }
        } else {
            OutlinedIconButton(onClick = { menuOpen = true }, modifier = buttonModifier.size(48.dp)) {
                NaosActionIcon(NaosActionGlyph.SORT, foreground)
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            options.forEach { (label, active, choose) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    modifier = Modifier.semantics { selected = active },
                    trailingIcon = { if (active) NaosActionIcon(NaosActionGlyph.DONE, foreground) },
                    onClick = { menuOpen = false; choose() },
                )
            }
            if (!showingRoutes) DropdownMenuItem(
                text = { Text("依國家分組") },
                modifier = Modifier.semantics { selected = groupByCountry },
                trailingIcon = { if (groupByCountry) NaosActionIcon(NaosActionGlyph.DONE, foreground) },
                onClick = { menuOpen = false; onGroupByCountry(!groupByCountry) },
            )
            if (categories.isNotEmpty()) {
                HorizontalDivider()
                (listOf(null) + categories).forEach { name ->
                    DropdownMenuItem(
                        text = { Text(name ?: "所有分類", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.semantics { selected = category == name },
                        trailingIcon = { if (category == name) NaosActionIcon(NaosActionGlyph.DONE, foreground) },
                        onClick = { menuOpen = false; onCategory(name) },
                    )
                }
            }
        }
    }
}
