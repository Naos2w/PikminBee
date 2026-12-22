package com.naos.pikminbee.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.naos.pikminbee.data.AppPreferences
import com.naos.pikminbee.data.SavedDataBackupCodec
import com.naos.pikminbee.data.SavedDataRestorePreview
import com.naos.pikminbee.data.SavedLibraryRestorePlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SavedLibraryDocumentActions(
    val busy: Boolean,
    val chooseBackup: () -> Unit,
    val exportBackup: () -> Unit,
)

@Composable
internal fun savedLibraryDocumentActions(
    prefs: AppPreferences,
    onStatus: (BeeNotice?) -> Unit,
): SavedLibraryDocumentActions {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<SavedLibraryRestorePlan.Review?>(null) }
    var confirmExport by remember { mutableStateOf(false) }
    var exportBytes by remember { mutableStateOf<ByteArray?>(null) }

    val writeBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val bytes = exportBytes
        exportBytes = null
        if (uri == null || bytes == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
                onStatus(BeeNotice("已匯出收藏備份"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onStatus(BeeNotice("無法寫入備份，請重新選擇儲存位置", BeeNoticeKind.ERROR))
            } finally {
                busy = false
            }
        }
    }
    val readBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        onStatus(null)
        scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    val backup = requireNotNull(resolver.openInputStream(uri)).use(SavedDataBackupCodec::readFrom)
                    SavedLibraryRestorePlan.review(prefs.savedLibrary.savedLibrarySnapshot(), backup)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onStatus(BeeNotice("無法讀取收藏備份，請確認檔案格式、完整性與容量", BeeNoticeKind.ERROR))
            } finally {
                busy = false
            }
        }
    }

    if (confirmExport) BeeDialog(
        onDismissRequest = { confirmExport = false },
        title = "匯出收藏備份？",
        text = { Text("備份包含地點、路線、分類及座標。檔案未加密，請選擇你信任的儲存位置。") },
        confirmButton = {
            BeeTextAction("選擇儲存位置", onClick = {
                confirmExport = false
                busy = true
                onStatus(null)
                scope.launch {
                    try {
                        exportBytes = withContext(Dispatchers.IO) {
                            SavedDataBackupCodec.exportBytes(prefs.savedLibrary.savedLibrarySnapshot())
                        }
                        writeBackup.launch("PikminBee-收藏備份.pikminbee")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        exportBytes = null
                        onStatus(BeeNotice("無法建立收藏備份，請確認收藏資料與容量", BeeNoticeKind.ERROR))
                    } finally {
                        busy = false
                    }
                }
            })
        },
        dismissButton = { BeeTextAction("取消", onClick = { confirmExport = false }) },
    )

    pending?.let { incoming ->
        val preview = incoming.preview
        val plan = incoming.plan
        val blockers = preview.blockers.joinToString("\n") { it.displayMessage() }
        BeeDialog(
            onDismissRequest = { pending = null },
            title = "收藏匯入預覽",
            text = {
                Text(buildString {
                    append("地點  新增 ${preview.places.new}、相同 ${preview.places.identical}、衝突 ${preview.places.conflicting}")
                    append("\n路線  新增 ${preview.routes.new}、相同 ${preview.routes.identical}、衝突 ${preview.routes.conflicting}")
                    when {
                        blockers.isNotEmpty() -> append("\n\n").append(blockers)
                        plan?.hasChanges == false -> append("\n\n這份備份的收藏都已存在。")
                        else -> append("\n\n相同的收藏會保留原樣。")
                    }
                })
            },
            confirmButton = {
                BeeTextAction("新增收藏", enabled = plan?.hasChanges == true, onClick = {
                    if (plan == null) return@BeeTextAction
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            val changed = withContext(Dispatchers.IO) { prefs.savedLibrary.restoreSavedLibrary(plan) }
                            onStatus(BeeNotice(if (changed) "已匯入收藏" else "收藏已相同"))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: IllegalStateException) {
                            onStatus(BeeNotice(error.message?.takeIf { it.startsWith("無法寫入") }
                                ?: "收藏已更新，請重新開啟備份預覽", BeeNoticeKind.ERROR))
                        } catch (_: Exception) {
                            onStatus(BeeNotice("無法匯入收藏，請重新開啟備份預覽", BeeNoticeKind.ERROR))
                        } finally {
                            busy = false
                        }
                    }
                })
            },
            dismissButton = { BeeTextAction("關閉", onClick = { pending = null }) },
        )
    }

    return SavedLibraryDocumentActions(
        busy = busy || exportBytes != null,
        chooseBackup = { readBackup.launch(arrayOf("*/*")) },
        exportBackup = { confirmExport = true },
    )
}

private fun SavedDataRestorePreview.Blocker.displayMessage(): String = when (this) {
    SavedDataRestorePreview.Blocker.DUPLICATE_EXISTING_ID -> "目前收藏有重複識別碼。"
    SavedDataRestorePreview.Blocker.DUPLICATE_BACKUP_ID -> "備份有重複識別碼。"
    SavedDataRestorePreview.Blocker.INVALID_PLACE -> "備份包含無效的地點。"
    SavedDataRestorePreview.Blocker.INVALID_ROUTE -> "備份包含無效的路線。"
    SavedDataRestorePreview.Blocker.LEGACY_ROUTE_REVIEW -> "備份含有舊版路線，需先確認相容性。"
    SavedDataRestorePreview.Blocker.ID_CONFLICT -> "同識別碼的收藏內容不同，請保留目前收藏並確認備份來源。"
    SavedDataRestorePreview.Blocker.ROUTE_CAPACITY -> "匯入後會超過路線收藏上限。"
    SavedDataRestorePreview.Blocker.PLACE_CAPACITY -> "匯入後會超過地點收藏上限。"
}
