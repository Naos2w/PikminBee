package com.naos.pikminbee.data

/** Backfill only missing metadata. Never overwrite a user's chosen name/coordinate. */
object SavedPlaceMetadataPolicy {
    fun resultMessage(queried: Int, updated: Int, selected: SavedPlace? = null): String = when {
        queried > 0 && selected != null -> singlePlaceResult(selected)
        queried == 0 -> "目前沒有需要補齊的地點"
        queried == updated -> "本次查詢 $queried 筆，已更新 $updated 筆地點資料"
        else -> "本次查詢 $queried 筆，已更新 $updated 筆；其餘保留原資料，可稍後再試"
    }

    private fun singlePlaceResult(place: SavedPlace): String {
        val missing = buildList {
            if (place.name == PlaceSuggestionPolicy.pointLabel(place.coordinate)) add("地名")
            if (place.countryCode.isNullOrBlank() || place.countryName.isNullOrBlank()) add("國家")
            if (place.city.isNullOrBlank()) add("城市")
            if (SavedPlaceTimePolicy.validatedZone(place.timeZoneId) == null) add("時區")
        }
        if (missing.isEmpty()) return "地點資料已補齊"
        val clock = if ("時區" in missing) when (SavedPlaceTimePolicy.effectiveZone(null, place.countryCode)?.id) {
            "Asia/Taipei" -> "目前依臺灣時間顯示。"
            "Asia/Tokyo" -> "目前依日本時間顯示。"
            else -> "當地時間暫無法顯示。"
        } else ""
        return clock + "暫未取得" + missing.joinToString("、") + "，可稍後重試。"
    }

    fun candidates(places: List<SavedPlace>, selectedId: Long?, afterId: Long?): List<SavedPlace> {
        if (selectedId != null) return places.filter { it.id == selectedId && incomplete(it) }
        val missing = places.filter(::incomplete).sortedByDescending { it.id }
        if (afterId == null) return missing.take(5)
        val (next, earlier) = missing.partition { it.id < afterId }
        return (next + earlier).take(5)
    }

    fun incomplete(place: SavedPlace): Boolean =
        place.name == PlaceSuggestionPolicy.pointLabel(place.coordinate) ||
        place.countryCode.isNullOrBlank() ||
            place.countryName.isNullOrBlank() ||
            place.city.isNullOrBlank() ||
            SavedPlaceTimePolicy.validatedZone(place.timeZoneId) == null

    fun enriched(place: SavedPlace, suggestion: PlaceSuggestion): SavedPlace {
        fun missing(stored: String?): Boolean = stored.isNullOrBlank()
        val code = suggestion.countryCode?.uppercase(java.util.Locale.ROOT)
            ?.takeIf { it.matches(Regex("[A-Z]{2}")) }
        val timezone = suggestion.timeZoneId?.takeIf {
            SavedPlaceTimePolicy.validatedZone(it) != null
        }
        val fallback = PlaceSuggestionPolicy.pointLabel(place.coordinate)
        val suggestedName = suggestion.displayName.trim().take(80)
            .takeUnless { it.isBlank() || it == fallback }
        return place.copy(
            // Only the recognisable auto-generated coordinate placeholder may
            // be renamed on an explicit backfill. Never overwrite a custom name.
            name = if (place.name == fallback && suggestedName != null)
                suggestedName else place.name,
            countryCode = if (missing(place.countryCode)) code else place.countryCode,
            countryName = if (missing(place.countryName))
                suggestion.countryName?.take(100) else place.countryName,
            city = if (missing(place.city)) suggestion.city?.take(100) else place.city,
            // Repair invalid legacy identifiers on explicit backfill only. Preserve
            // a valid resolved zone even when a later lookup returns no data.
            timeZoneId = if (SavedPlaceTimePolicy.validatedZone(place.timeZoneId) == null)
                timezone ?: place.timeZoneId else place.timeZoneId,
        )
    }
}
