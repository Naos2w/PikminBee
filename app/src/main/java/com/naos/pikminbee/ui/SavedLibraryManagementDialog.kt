package com.naos.pikminbee.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naos.pikminbee.data.AppPreferences
import com.naos.pikminbee.data.SavedCategory
import com.naos.pikminbee.data.SavedLibraryBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SavedLibraryManagementItem(val id: String, val name: String, val category: String?)

@Composable
internal fun SavedLibraryManagementDialog(
    prefs: AppPreferences,
    library: SavedLibraryBatch.Library,
    items: List<SavedLibraryManagementItem>,
    onResult: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var categoryOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    fun commit(change: SavedLibraryBatch.Change, success: String) {
        val ids = selected.toList()
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { prefs.savedLibrary.editSavedLibrary(SavedLibraryBatch(library, ids, change)) }
                onResult(success)
                onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage = "無法更新收藏，請確認資料仍在清單後再試"
                categoryOpen = false
                deleteOpen = false
            } finally {
                busy = false
            }
        }
    }

    when {
        categoryOpen -> AlertDialog(
            onDismissRequest = { if (!busy) categoryOpen = false },
            title = { Text("設定 ${selected.size} 筆收藏的分類") },
            text = {
                Column {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it.take(SavedCategory.MAX_LENGTH) },
                        label = { Text("分類名稱") },
                        singleLine = true,
                        enabled = !busy,
                    )
                    BeeTextAction("清除分類", enabled = !busy, onClick = {
                        commit(SavedLibraryBatch.Change.SetCategory(null), "已清除 ${selected.size} 筆收藏的分類")
                    })
                }
            },
            confirmButton = {
                BeeTextAction(if (busy) "處理中…" else "儲存",
                    enabled = !busy && category.isNotBlank() && category.none(Char::isISOControl), onClick = {
                        commit(SavedLibraryBatch.Change.SetCategory(category), "已設定 ${selected.size} 筆收藏的分類")
                    })
            },
            dismissButton = { BeeTextAction("返回", enabled = !busy, onClick = { categoryOpen = false }) },
        )
        deleteOpen -> AlertDialog(
            onDismissRequest = { if (!busy) deleteOpen = false },
            title = { Text("刪除 ${selected.size} 筆收藏？") },
            text = { Text("所選項目會從收藏清單移除。") },
            confirmButton = {
                BeeTextAction(if (busy) "處理中…" else "確認刪除", enabled = !busy, destructive = true, onClick = {
                    commit(SavedLibraryBatch.Change.Delete, "已刪除 ${selected.size} 筆收藏")
                })
            },
            dismissButton = { BeeTextAction("返回", enabled = !busy, onClick = { deleteOpen = false }) },
        )
        else -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text("選取收藏（${selected.size}）") },
            text = {
                Column {
                    if (errorMessage.isNotBlank()) Text(errorMessage, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (selected.size == SavedLibraryBatch.MAX_SELECTION) Text("已達單次選取上限")
                    LazyColumn(Modifier.heightIn(max = 330.dp)) {
                        items(items, key = { it.id }) { item ->
                            val checked = item.id in selected
                            val enabled = checked || selected.size < SavedLibraryBatch.MAX_SELECTION
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = BeeUiTokens.touchTarget)
                                    .toggleable(value = checked, enabled = enabled, role = Role.Checkbox,
                                        onValueChange = { selected = if (it) selected + item.id else selected - item.id })
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                                    Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    item.category?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    BeeTextAction("分類", enabled = selected.isNotEmpty(), onClick = {
                        category = ""
                        categoryOpen = true
                    })
                    BeeTextAction("刪除", enabled = selected.isNotEmpty(), destructive = true, onClick = { deleteOpen = true })
                }
            },
            dismissButton = { BeeTextAction("關閉", onClick = onClose) },
        )
    }
}
