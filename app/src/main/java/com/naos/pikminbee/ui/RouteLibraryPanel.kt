package com.naos.pikminbee.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naos.pikminbee.data.SavedRoute

/** Route favourites are distinct from single-location favourites and live walking state. */
@Composable
fun RouteLibraryPanel(
    feedback: String,
    searching: Boolean,
    needsWaypoint: Boolean,
    routes: List<SavedRoute>,
    foreground: Color,
    muted: Color,
    onRename: (SavedRoute, String) -> Boolean,
    onLoad: (SavedRoute) -> Unit,
    onSelectOrigin: (SavedRoute) -> Unit,
    onExport: (SavedRoute) -> Unit,
    onDelete: (SavedRoute) -> Unit,
    onImport: () -> Unit,
) {
    var editing by remember { mutableStateOf<SavedRoute?>(null) }
    var deleteCandidate by remember { mutableStateOf<SavedRoute?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (feedback.isNotBlank()) Text(feedback, color = foreground, fontSize = 14.sp,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        run {
            if (routes.isEmpty()) {
                BeeEmptyState(beeCollectionEmptyLabel(searching, routes = true), muted,
                    description = if (searching) "可調整搜尋文字或分類。"
                    else if (needsWaypoint) "先在地圖加入路點，再按 ＋ 收藏" else null)
            } else {
                // Legacy storage may contain duplicate route IDs; never drop a row or rewrite its data.
                val rowKeys = remember(routes) {
                    traceFavouriteWork("Bee.Favourites.routeRowKeys") {
                        savedRouteRowKeys(routes.map { it.id })
                    }
                }
                // Keep the nested list bounded, but compose only rows needed by its viewport.
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 240.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(routes, key = { index, _ -> rowKeys[index] }, contentType = { _, _ -> "saved-route" }) { _, route ->
                        var menuOpen by remember(route) { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(route.name, color = foreground, fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${route.stops.size} 個路點", color = muted, fontSize = 11.sp)
                            }
                            BeeTextAction("載入", onClick = { onLoad(route) })
                            Box {
                                BeeIconButton(label = "${route.name} 的更多操作",
                                    onClick = { menuOpen = true }) { NaosActionIcon(NaosActionGlyph.MORE, muted) }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("選取原起點") },
                                        onClick = { menuOpen = false; onSelectOrigin(route) })
                                    DropdownMenuItem(text = { Text("改名") },
                                        leadingIcon = { NaosActionIcon(NaosActionGlyph.EDIT, foreground) },
                                        onClick = { menuOpen = false; editing = route })
                                    DropdownMenuItem(text = { Text("匯出 GPX") }, onClick = { menuOpen = false; onExport(route) })
                                    DropdownMenuItem(text = { Text("刪除", color = androidx.compose.material3.MaterialTheme.colorScheme.error) },
                                        leadingIcon = { NaosActionIcon(NaosActionGlyph.DELETE, androidx.compose.material3.MaterialTheme.colorScheme.error) },
                                        onClick = { menuOpen = false; deleteCandidate = route })
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                Text("匯入 GPX", fontSize = 12.sp)
            }
        }
    }
    editing?.let { route ->
        var editedName by remember(route.id) { mutableStateOf(route.name) }
        var failed by remember(route.id) { mutableStateOf(false) }
        BeeDialog(
            onDismissRequest = { editing = null },
            title = "修改路線名稱",
            text = {
                OutlinedTextField(
                    value = editedName, onValueChange = { editedName = it.take(60); failed = false },
                    label = { Text("路線名稱") }, singleLine = true, isError = failed,
                    supportingText = if (failed) { { Text("無法儲存名稱，請確認收藏仍存在後再試。") } } else null,
                )
            },
            confirmButton = {
                BeeTextAction("儲存", enabled = editedName.isNotBlank(), onClick = {
                    if (onRename(route, editedName.trim())) editing = null else failed = true
                })
            },
            dismissButton = { BeeTextAction("取消", onClick = { editing = null }) },
        )
    }
    deleteCandidate?.let { candidate ->
        BeeDialog(
            onDismissRequest = { deleteCandidate = null },
            title = "刪除收藏路線？",
            text = { Text("「" + candidate.name + "」將從本機收藏移除；目前草稿與正在執行的定位不會變動。") },
            confirmButton = {
                BeeTextAction("確認刪除", destructive = true, onClick = {
                    onDelete(candidate)
                    deleteCandidate = null
                })
            },
            dismissButton = {
                BeeTextAction("取消", onClick = { deleteCandidate = null })
            },
        )
    }
}
