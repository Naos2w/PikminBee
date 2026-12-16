package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.WalkMode
import org.json.JSONArray
import org.json.JSONObject

/** Legacy preference representation only; strict backup validation remains separate. */
internal object SavedRoutePreferencesCodec {
    fun decode(stored: String?): List<SavedRoute> = runCatching {
        val json = JSONArray(stored ?: "[]")
        if (json.length() > 100) return@runCatching emptyList<SavedRoute>()
        (0 until json.length()).mapNotNull { index ->
            runCatching {
                val entry = json.getJSONObject(index)
                val points = entry.getJSONArray("points")
                require(points.length() in 1..RoutePointDraft.MAX_STOPS)
                val stops = (0 until points.length()).map { i ->
                    val item = points.getJSONObject(i)
                    Coordinate(item.getDouble("lat"), item.getDouble("lon"))
                }
                SavedRoute(
                    id = entry.getString("id"),
                    name = entry.getString("name"),
                    mode = WalkMode.valueOf(entry.getString("mode")),
                    stops = stops,
                    createdAtMillis = entry.optLong("createdAt", 0L),
                    origin = entry.optJSONObject("origin")?.let { point ->
                        runCatching { Coordinate(point.getDouble("lat"), point.getDouble("lon")) }.getOrNull()
                    },
                    loop = entry.optBoolean("loop", false),
                    category = entry.opt("category") as? String,
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun encode(routes: List<SavedRoute>): String {
        val records = JSONArray().apply {
            routes.forEach { route ->
                val points = JSONArray().apply {
                    route.stops.forEach { point ->
                        put(JSONObject().put("lat", point.latitude).put("lon", point.longitude))
                    }
                }
                put(JSONObject()
                    .put("id", route.id)
                    .put("name", route.name)
                    .put("mode", route.mode.name)
                    .put("createdAt", route.createdAtMillis)
                    .put("origin", route.origin?.let { JSONObject().put("lat", it.latitude).put("lon", it.longitude) }
                        ?: JSONObject.NULL)
                    .put("loop", route.loop)
                    .put("category", route.category)
                    .put("points", points))
            }
        }
        return records.toString()
    }
}
