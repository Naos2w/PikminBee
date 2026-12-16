package com.naos.pikminbee.lan

import com.naos.pikminbee.data.SavedDataBackupCodec
import com.naos.pikminbee.data.SavedPlace
import com.naos.pikminbee.data.SavedRoute
import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkMode
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LanSavedLibraryTest {
    private val point = Coordinate(25.0, 121.0)
    private val place = SavedPlace(1, "手動名稱", point, category = "旅遊")
    private val route = SavedRoute("route", "步道", WalkMode.ROUTE, listOf(point), 1,
        origin = Coordinate(25.1, 121.0), loop = true, category = "週末")
    private val empty = SavedDataBackupCodec.Snapshot(emptyList(), emptyList())
    private val backup = SavedDataBackupCodec.Snapshot(listOf(place), listOf(route))
    private var current = empty
    private var allowed = "fixture"
    private var now = 0L

    private val handler = LanSavedLibrary(
        read = { current },
        restore = { current = it.candidateIfCurrent(current); true },
        edit = { current = it.applyTo(current); true },
        authorised = { it.token == allowed && it.remoteAddress == "192.168.0.25" },
        nowMillis = { now },
    )

    @Test fun backupRequiresPairingAndFullPreviewBeforeMerge() {
        val bytes = SavedDataBackupCodec.encode(backup)
        val id = begin(bytes)
        assertEquals(409, post("confirm", JSONObject().put("id", id)).status)
        assertEquals(400, post("preview", JSONObject().put("id", id)).status)
        send(id, bytes)
        val preview = post("preview", JSONObject().put("id", id))
        assertTrue(JSONObject(preview.body).getBoolean("canApply"))
        assertEquals(empty, current)
        assertEquals(401, get("backup", token = "unknown").status)
        assertEquals(200, post("confirm", JSONObject().put("id", id)).status)
        assertEquals(backup, current)
        assertEquals(409, post("confirm", JSONObject().put("id", id)).status)
        assertArrayEquals(bytes, get("backup").binaryBody)
    }

    @Test fun staleOrExpiredPreviewCannotWriteTheLibrary() {
        val bytes = SavedDataBackupCodec.encode(backup)
        val id = begin(bytes)
        send(id, bytes)
        assertEquals(200, post("preview", JSONObject().put("id", id)).status)
        current = empty.copy(places = listOf(place.copy(name = "已改名")))
        assertEquals(409, post("confirm", JSONObject().put("id", id)).status)
        assertEquals("已改名", current.places.single().name)

        val expired = begin(bytes)
        now += 300_001
        assertEquals(409, post("chunk", chunk(expired, bytes)).status)
        val previousSession = begin(bytes)
        allowed = "new-fixture"
        assertEquals(409, post("chunk", chunk(previousSession, bytes), token = allowed).status)
    }

    @Test fun batchPreservesNamesAndConfirmsTheExactDeletionCount() {
        current = backup
        val body = JSONObject().put("library", "places").put("action", "category")
            .put("ids", JSONArray(listOf("1"))).put("category", " 新分類 ")
        assertEquals(200, post("batch", body).status)
        assertEquals(place.copy(category = "新分類"), current.places.single())
        val deletion = body.put("action", "delete")
        assertEquals(400, post("batch", deletion.put("confirmedCount", 2)).status)
        assertEquals(1, current.places.size)
        assertEquals(200, post("batch", deletion.put("confirmedCount", 1)).status)
        assertTrue(current.places.isEmpty())
        assertEquals(listOf(route), current.routes)
    }

    private fun begin(bytes: ByteArray): String = JSONObject(post(
        "begin", JSONObject().put("bytes", bytes.size),
    ).body).getString("id")

    private fun send(id: String, bytes: ByteArray) {
        assertEquals(200, post("chunk", chunk(id, bytes)).status)
    }

    private fun chunk(id: String, data: ByteArray) = JSONObject().put("id", id).put("offset", 0)
        .put("data", Base64.getEncoder().encodeToString(data))

    private fun get(path: String, token: String = allowed) =
        requireNotNull(handler.handle(LanRequest("GET", "/api/saved/library/$path", "", token, null, "192.168.0.25")))

    private fun post(path: String, body: JSONObject, token: String = allowed) =
        requireNotNull(handler.handle(LanRequest("POST", "/api/saved/library/$path", body.toString(),
            token, null, "192.168.0.25")))
}
