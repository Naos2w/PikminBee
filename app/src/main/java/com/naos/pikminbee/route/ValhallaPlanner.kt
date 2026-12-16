package com.naos.pikminbee.route

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.WalkingGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.util.Locale

/** Rate-limited community Valhalla service: no SLA and no straight-line fallback. */
object ValhallaPlanner {
    class RouteException(message: String, val retryable: Boolean = false) : Exception(message)
    private const val ENDPOINT = "https://valhalla1.openstreetmap.de/route"
    private const val OPTIMISE_ENDPOINT = "https://valhalla1.openstreetmap.de/optimized_route"
    private const val MAX_RESPONSE_BYTES = 3_000_000
    private const val MAX_LOCATIONS_PER_REQUEST = 10
    // Valhalla may correlate a tap in a park or courtyard to the closest walkable edge.
    // Never silently choose an arbitrarily distant road.
    internal const val MAX_SNAP_METERS = 200.0
    /** Includes actual distance from each picked waypoint to the routed path. */
    data class RoadPlan(
        val geometry: List<Coordinate>,
        val snapMetres: List<Double>,
    ) {
        val maxSnapMetres: Double get() = snapMetres.maxOrNull() ?: 0.0
        val originSnapMetres: Double get() = snapMetres.firstOrNull() ?: 0.0
    }

    private val cache = LinkedHashMap<String, Pair<Long, RoadPlan>>()
    private var lastRequestMillis = 0L

    suspend fun plan(points: List<Coordinate>): List<Coordinate> = planDetailed(points).geometry

    suspend fun planDetailed(
        points: List<Coordinate>, isStillWanted: () -> Boolean = { true },
    ): RoadPlan = withContext(Dispatchers.IO) {
        if (points.size !in 2..RoutePointDraft.MAX_ANCHORS)
            throw RouteException("請選擇至少兩個、最多 ${RoutePointDraft.MAX_ANCHORS} 個路線點")
        if (WalkingGeometry.lengthMeters(points) > 40_000.0) throw RouteException("路線超過 40 公里")
        val key = points.joinToString("|") {
            String.format(Locale.US, "%.6f,%.6f", it.latitude, it.longitude)
        }
        checkWanted(isStillWanted)
        synchronized(cache) {
            cache[key]?.takeIf { System.currentTimeMillis() - it.first < 3_600_000L }?.second
        }?.let { return@withContext it }
        val result = planSections(points, isStillWanted) { section, offset ->
            requestSection(section, offset, isStillWanted)
        }
        synchronized(cache) {
            cache[key] = System.currentTimeMillis() to result
            while (cache.size > 8) cache.remove(cache.keys.first())
        }
        result
    }

    private suspend fun checkWanted(isStillWanted: () -> Boolean) {
        currentCoroutineContext().ensureActive()
        if (!isStillWanted()) throw CancellationException("規劃已取消")
    }

    internal suspend fun planSections(
        points: List<Coordinate>, isStillWanted: () -> Boolean,
        fetch: suspend (List<Coordinate>, Int) -> RoadPlan,
    ): RoadPlan {
        val geometry = ArrayList<Coordinate>()
        val offsets = MutableList(points.size) { 0.0 }
        for (start in 0 until points.lastIndex step (MAX_LOCATIONS_PER_REQUEST - 1)) {
            checkWanted(isStillWanted)
            val end = minOf(start + MAX_LOCATIONS_PER_REQUEST, points.size)
            // Continue on the road reached by the preceding request. Correlating the
            // original tap twice can select opposite sides of a divided street.
            val anchors = if (start == 0) points.subList(start, end)
                else listOf(geometry.last()) + points.subList(start + 1, end)
            val section = try {
                fetch(anchors, start)
            } catch (failure: RouteException) {
                if (points.size <= MAX_LOCATIONS_PER_REQUEST) throw failure
                val from = if (start == 0) "起點" else "路點 $start"
                throw RouteException("$from 到路點 ${end - 1}：${failure.message}", failure.retryable)
            }
            checkWanted(isStillWanted)
            if (start == 0) geometry.addAll(section.geometry)
            else {
                // Both responses must meet on the same road. Never bridge a gap with a straight line.
                if (WalkingGeometry.distanceMeters(geometry.last(), section.geometry.first()) > 0.30)
                    throw RouteException("路點 $start 的兩段道路無法銜接，請將該點移到步道上再規劃")
                geometry.addAll(section.geometry.drop(1))
            }
            if (geometry.size > 10_000) throw RouteException("路線節點過多，請縮短路線")
            section.snapMetres.forEachIndexed { index, metres ->
                offsets[start + index] = maxOf(offsets[start + index], metres)
            }
        }
        return RoadPlan(geometry, offsets)
    }

    private suspend fun requestSection(
        points: List<Coordinate>, offset: Int, isStillWanted: () -> Boolean,
    ): RoadPlan {
        val locations = JSONArray()
        points.forEachIndexed { index, point ->
            val continuation = offset > 0 && index == 0
            val location = JSONObject().put("lat", point.latitude).put("lon", point.longitude)
                .put("radius", if (continuation) 1 else MAX_SNAP_METERS.toInt())
                .put("rank_candidates", true)
            if (continuation) location.put("node_snap_tolerance", 0)
            locations.put(location)
        }
        val json = JSONObject().put("locations", locations)
            .put("costing", "pedestrian").put("directions_type", "none")
            .put("shape_format", "polyline6").put("units", "km").toString()
        if (offset > 0) delay(2_000L)
        checkWanted(isStillWanted)
        reserveRequest()
        val response = try {
            post(json)
        } catch (first: RouteException) {
            if (!first.retryable) throw first
            // One bounded retry for transient connection/server failures only.
            // Respect the existing rate limit and do not retry after cancellation.
            delay(2_500L)
            checkWanted(isStillWanted)
            reserveRequest()
            post(json)
        }
        return parseDetailedResponse(response, points, offset)
    }

    /**
     * Optional, explicitly requested pedestrian-road stop ordering. Valhalla's
     * optimized_route keeps the first/last anchors fixed, so a loop repeats its
     * origin at the end. Only the ordering is returned; chosen GPS coordinates
     * are never replaced by snapped road positions.
     */
    suspend fun optimiseFlowerStops(
        origin: Coordinate, stops: List<Coordinate>, loop: Boolean,
    ): List<Coordinate> = withContext(Dispatchers.IO) {
        if (stops.size !in 2..14)
            throw RouteException("道路順序最佳化需 2 到 14 個花點")
        val anchors = if (loop) listOf(origin) + stops + origin else listOf(origin) + stops
        if (anchors.size < 4) throw RouteException("此路線路點太少，維持原本順序即可")
        if (WalkingGeometry.lengthMeters(anchors) > 40_000.0)
            throw RouteException("路線超過 40 公里")
        synchronized(cache) {
            val now = System.currentTimeMillis()
            if (now - lastRequestMillis < 2_000L)
                throw RouteException("道路查詢過於頻繁，請稍後再試")
            lastRequestMillis = now
        }
        val locations = JSONArray()
        anchors.forEach {
            locations.put(JSONObject()
                .put("lat", it.latitude).put("lon", it.longitude)
                .put("radius", MAX_SNAP_METERS.toInt()))
        }
        val request = JSONObject().put("locations", locations)
            .put("costing", "pedestrian").put("directions_type", "none")
            .put("shape_format", "polyline6").put("units", "km").toString()
        parseOptimisedOrder(post(request, OPTIMISE_ENDPOINT), stops, loop)
    }

    /** Reject missing, repeated, altered or out-of-range original indices. */
    fun parseOptimisedOrder(response: String, stops: List<Coordinate>, loop: Boolean): List<Coordinate> {
        val locations = JSONObject(response).optJSONObject("trip")?.optJSONArray("locations")
            ?: throw RouteException("道路服務沒有返回可確認的花點順序")
        val expected = stops.size + 1 + if (loop) 1 else 0
        if (locations.length() != expected)
            throw RouteException("道路服務返回的花點數量不一致")
        val indices = (0 until expected).map { i ->
            val item = locations.optJSONObject(i)
                ?: throw RouteException("花點順序資料無效")
            if (!item.has("original_index"))
                throw RouteException("道路服務缺少花點原始索引")
            item.optInt("original_index", -1)
        }
        if (indices.first() != 0 || indices.last() != expected-1 ||
            indices.sorted() != (0 until expected).toList())
            throw RouteException("道路服務更改了起終點或重複路點")
        return indices.drop(1).dropLast(1).map { stops[it - 1] } +
            if (loop) emptyList() else listOf(stops.last())
    }

    private fun reserveRequest() = synchronized(cache) {
        val now = System.currentTimeMillis()
        if (now - lastRequestMillis < 2_000L) throw RouteException("道路查詢過於頻繁，請稍後重試")
        lastRequestMillis = now
    }

    private fun post(json: String, endpoint: String = ENDPOINT): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 18_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "PikminBee/0.2 (private pedestrian routing)")
        }
        return try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            if (status != 200) {
                conn.errorStream?.close()
                throw when (status) {
                    429 -> RouteException("道路服務限流（HTTP 429），請稍後重試")
                    500, 502, 503, 504 -> RouteException("道路服務暫時無法使用（HTTP $status）", retryable = true)
                    else -> RouteException("道路服務無法規劃（HTTP $status），請檢查路點或稍後重試")
                }
            }
            conn.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val block = ByteArray(8192)
                while (true) {
                    val n = stream.read(block)
                    if (n == -1) break
                    if (output.size() + n > MAX_RESPONSE_BYTES) throw RouteException("道路資料太大")
                    output.write(block, 0, n)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } catch (e: RouteException) {
            throw e
        } catch (_: UnknownHostException) {
            throw RouteException("無法連線，請檢查網路後重試。")
        } catch (e: SocketTimeoutException) {
            throw RouteException("道路服務連線或讀取逾時", retryable = true)
        } catch (e: ConnectException) {
            throw RouteException("暫時無法連接道路服務", retryable = true)
        } catch (_: Exception) {
            throw RouteException("道路查詢失敗，請稍後重試。")
        } finally {
            conn.disconnect()
        }
    }

    fun parseResponse(response: String, stops: List<Coordinate>): List<Coordinate> =
        parseDetailedResponse(response, stops).geometry

    fun parseDetailedResponse(response: String, stops: List<Coordinate>, offset: Int = 0): RoadPlan {
        val body = JSONObject(response)
        val legs = body.optJSONObject("trip")?.optJSONArray("legs")
            ?: throw RouteException("道路服務未提供完整路線")
        if (legs.length() != stops.size - 1) throw RouteException("部分路點無法規劃道路")
        val result = ArrayList<Coordinate>()
        val snapDistances = MutableList(stops.size) { 0.0 }
        repeat(legs.length()) { leg ->
            val vertices = decodePolyline6(legs.getJSONObject(leg).optString("shape"))
            if (vertices.size < 2) throw RouteException("第 ${offset + leg + 1} 段路線缺少有效節點")
            val snapStart = WalkingGeometry.distanceMeters(vertices.first(), stops[leg])
            val snapEnd = WalkingGeometry.distanceMeters(vertices.last(), stops[leg + 1])
            if (snapStart > MAX_SNAP_METERS || snapEnd > MAX_SNAP_METERS) {
                val invalidAnchor = offset + if (snapStart > MAX_SNAP_METERS) leg else leg + 1
                val label = if (invalidAnchor == 0) "起點" else "第 ${invalidAnchor} 個路點"
                throw RouteException("$label 附近 200 公尺內找不到可步行道路，請稍微調整位置")
            }
            // At a junction, adjacent legs may snap differently. Show the
            // larger measured offset instead of hiding the discrepancy.
            snapDistances[leg] = maxOf(snapDistances[leg], snapStart)
            snapDistances[leg + 1] = maxOf(snapDistances[leg + 1], snapEnd)
            vertices.forEach { point ->
                if (result.isEmpty() || WalkingGeometry.distanceMeters(result.last(), point) > 0.30) {
                    result.add(point)
                }
                if (result.size > 10_000) throw RouteException("路線節點過多，請縮短路線")
            }
        }
        if (result.size < 2) throw RouteException("無法產生步行路線")
        return RoadPlan(result, snapDistances)
    }

    /** Valhalla uses 6-decimal encoded polylines, not Google's 5-decimal default. */
    fun decodePolyline6(encoded: String): List<Coordinate> {
        val points = ArrayList<Coordinate>()
        var index = 0
        var lat = 0L
        var lon = 0L
        fun delta(): Long {
            var shift = 0
            var value = 0L
            while (true) {
                if (index >= encoded.length || shift > 60) throw RouteException("道路座標格式錯誤")
                val code = encoded[index++].code - 63
                if (code !in 0..63) throw RouteException("道路編碼內容錯誤")
                value = value or ((code.toLong() and 31L) shl shift)
                shift += 5
                if (code and 32 == 0) break
            }
            return if (value and 1L == 1L) (value shr 1).inv() else value shr 1
        }
        while (index < encoded.length) {
            lat += delta()
            lon += delta()
            points.add(runCatching {
                Coordinate(lat / 1_000_000.0, lon / 1_000_000.0)
            }.getOrElse { throw RouteException("道路座標超出範圍") })
            if (points.size > 10_000) throw RouteException("路線節點太多")
        }
        return points
    }
}
