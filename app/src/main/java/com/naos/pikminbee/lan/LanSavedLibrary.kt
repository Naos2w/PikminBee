package com.naos.pikminbee.lan

import com.naos.pikminbee.data.SavedDataBackupCodec
import com.naos.pikminbee.data.SavedDataRestorePreview
import com.naos.pikminbee.data.SavedLibraryBatch
import com.naos.pikminbee.data.SavedLibraryRestorePlan
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Collection actions for an already authorised browser. The ordinary HTTP body limit still applies. */
internal class LanSavedLibrary(
    private val read: () -> SavedDataBackupCodec.Snapshot,
    private val restore: (SavedLibraryRestorePlan) -> Boolean,
    private val edit: (SavedLibraryBatch) -> Boolean,
    private val authorised: (LanRequest) -> Boolean,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Upload(
        val id: String,
        val token: String,
        val peer: String,
        var deadline: Long,
        var bytes: ByteArray?,
        var received: Int = 0,
        var plan: SavedLibraryRestorePlan? = null,
    )

    private var upload: Upload? = null

    @Synchronized fun clear() {
        upload = null
    }

    @Synchronized fun expire() {
        if (upload?.let { nowMillis() >= it.deadline } == true) clear()
    }

    @Synchronized fun handle(request: LanRequest): LanReply? {
        if (!request.path.startsWith(PREFIX)) return null
        expire()
        if (!authorised(request)) return error(401, "配對已失效，請重新配對")
        val endpoint = request.path.removePrefix(PREFIX)
        if (endpoint == "backup" && request.method == "GET") return try {
            val bytes = SavedDataBackupCodec.exportBytes(read())
            if (!authorised(request)) error(401, "配對已失效，請重新配對")
            else LanReply(200, "", "application/octet-stream", bytes)
        } catch (_: Exception) {
            error(409, "無法建立收藏備份，請確認收藏資料與容量")
        }
        if (request.method != "POST") return error(404, "找不到收藏操作")

        val body = runCatching { JSONObject(request.body) }.getOrNull()
            ?: return error(400, "收藏請求格式無效")
        return try {
            if (endpoint == "batch") return batch(body)
            if (endpoint == "begin") {
                val size = body.get("bytes") as? Int ?: return error(400, "備份大小無效")
                require(size in MIN_BYTES..SavedDataBackupCodec.MAX_BYTES)
                val next = Upload(UUID.randomUUID().toString(), requireNotNull(request.token),
                    request.remoteAddress, nowMillis() + TIME_LIMIT_MILLIS, ByteArray(size))
                upload = next
                return json(JSONObject().put("id", next.id).put("chunkBytes", CHUNK_BYTES))
            }
            val current = upload?.takeIf {
                it.id == body.opt("id") && it.token == request.token && it.peer == request.remoteAddress
            } ?: return error(409, "備份預覽已失效，請重新選擇檔案")
            when (endpoint) {
                "chunk" -> append(current, body)
                "preview" -> preview(current)
                "confirm" -> {
                    val plan = current.plan?.takeIf { it.hasChanges }
                        ?: return error(409, "請先檢查收藏匯入預覽")
                    clear()
                    if (!authorised(request)) return error(401, "配對已失效，請重新配對")
                    json(JSONObject().put("changed", restore(plan)))
                }
                "cancel" -> {
                    clear()
                    json(JSONObject())
                }
                else -> error(404, "找不到收藏操作")
            }
        } catch (_: IllegalStateException) {
            error(409, "收藏已更新或儲存失敗，請重新整理後再試")
        } catch (_: Exception) {
            error(400, "收藏資料無效、不完整或超過容量")
        }
    }

    private fun batch(body: JSONObject): LanReply {
        val library = when (body.opt("library")) {
            "places" -> SavedLibraryBatch.Library.PLACES
            "routes" -> SavedLibraryBatch.Library.ROUTES
            else -> return error(400, "請選擇收藏類型")
        }
        val selection = body.getJSONArray("ids")
        require(selection.length() in 1..SavedLibraryBatch.MAX_SELECTION)
        val ids = List(selection.length()) { requireNotNull(selection.get(it) as? String) }
        val action = when (body.opt("action")) {
            "category" -> {
                require(body.has("category"))
                val category = if (body.isNull("category")) null else body.get("category") as String
                SavedLibraryBatch.Change.SetCategory(category)
            }
            "delete" -> {
                require(body.opt("confirmedCount") == ids.size)
                SavedLibraryBatch.Change.Delete
            }
            else -> return error(400, "找不到批次操作")
        }
        return json(JSONObject().put("changed", edit(SavedLibraryBatch(library, ids, action))))
    }

    private fun append(current: Upload, body: JSONObject): LanReply {
        val bytes = current.bytes ?: return error(409, "收藏備份已完成讀取")
        require(body.opt("offset") == current.received && current.received < bytes.size)
        val chunk = body.get("data") as String
        require(chunk.length <= ((CHUNK_BYTES + 2) / 3) * 4)
        val decoded = Base64.getDecoder().decode(chunk)
        require(decoded.size == minOf(CHUNK_BYTES, bytes.size - current.received))
        decoded.copyInto(bytes, current.received)
        current.received += decoded.size
        current.deadline = nowMillis() + TIME_LIMIT_MILLIS
        return json(JSONObject().put("received", current.received))
    }

    private fun preview(current: Upload): LanReply {
        val bytes = current.bytes
        require(bytes != null && current.received == bytes.size)
        current.bytes = null
        val incoming = SavedDataBackupCodec.decode(bytes)
        val review = SavedLibraryRestorePlan.review(read(), incoming)
        current.plan = review.plan
        current.deadline = nowMillis() + TIME_LIMIT_MILLIS
        fun counts(items: SavedDataRestorePreview.Counts) = JSONObject()
            .put("new", items.new).put("identical", items.identical).put("conflicting", items.conflicting)
        return json(JSONObject().put("places", counts(review.preview.places)).put("routes", counts(review.preview.routes))
            .put("blockers", JSONArray(review.preview.blockers.map { it.name }))
            .put("canApply", review.plan?.hasChanges == true))
    }

    private fun json(body: JSONObject) = LanReply(200, body.toString())
    private fun error(status: Int, message: String) = LanReply(status, JSONObject().put("error", message).toString())

    companion object {
        private const val PREFIX = "/api/saved/library/"
        private const val MIN_BYTES = 48
        private const val CHUNK_BYTES = 4096
        private const val TIME_LIMIT_MILLIS = 5 * 60_000
    }
}
