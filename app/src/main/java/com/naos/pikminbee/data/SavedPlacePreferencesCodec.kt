package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import org.json.JSONArray
import org.json.JSONObject

/** Legacy preference representation only; strict backup validation remains separate. */
internal object SavedPlacePreferencesCodec {
    fun decode(stored: String?): List<SavedPlace> = runCatching {
        val json = JSONArray(stored ?: "[]")
        (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val lat = item.optDouble("lat", Double.NaN)
            val lon = item.optDouble("lon", Double.NaN)
            val coordinate = runCatching { Coordinate(lat, lon) }.getOrNull()
                ?: return@mapNotNull null
            val id = item.optLong("id")
            fun optional(key: String): String? =
                item.optString(key).takeUnless { it.isBlank() || it.equals("null", true) }
            SavedPlace(
                id, item.optString("name"), coordinate,
                countryCode = optional("countryCode"),
                countryName = optional("countryName"),
                city = optional("city"),
                timeZoneId = optional("timeZoneId"),
                createdAtMillis = item.optLong("createdAt", id),
                category = item.opt("category") as? String,
            )
        }
    }.getOrDefault(emptyList())

    fun encode(places: List<SavedPlace>): String {
        val values = JSONArray().apply {
            places.forEach { place ->
                put(JSONObject().put("id", place.id).put("name", place.name)
                    .put("lat", place.coordinate.latitude).put("lon", place.coordinate.longitude)
                    .put("countryCode", place.countryCode ?: JSONObject.NULL)
                    .put("countryName", place.countryName ?: JSONObject.NULL)
                    .put("city", place.city ?: JSONObject.NULL)
                    .put("timeZoneId", place.timeZoneId ?: JSONObject.NULL)
                    .put("category", place.category)
                    .put("createdAt", place.createdAtMillis))
            }
        }
        return values.toString()
    }
}
