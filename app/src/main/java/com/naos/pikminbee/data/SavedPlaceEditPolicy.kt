package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import java.util.Locale

/** Pure saved-place edit rules; callers own persistence and the shared writer lock. */
internal object SavedPlaceEditPolicy {
    fun create(
        existing: List<SavedPlace>,
        nowMillis: Long,
        name: String,
        coordinate: Coordinate,
        countryCode: String?,
        countryName: String?,
        city: String?,
        timeZoneId: String?,
    ): SavedPlace {
        // Preserve timestamp-based IDs and skip IDs already in the library.
        var id = nowMillis
        while (existing.any { it.id == id }) id++
        return SavedPlace(
            id, name.trim().take(80).ifBlank { "收藏地點" }, coordinate,
            countryCode?.takeIf { it.length == 2 }?.uppercase(Locale.ROOT),
            countryName?.take(100), city?.take(100),
            timeZoneId?.takeIf { SavedPlaceTimePolicy.validatedZone(it) != null },
        )
    }

    fun renameName(name: String): String? =
        name.trim().takeIf { it.isNotBlank() && it.length <= 80 }

    /** The original list and all non-name fields remain untouched. */
    fun rename(existing: List<SavedPlace>, id: Long, name: String): List<SavedPlace>? {
        val trimmed = renameName(name) ?: return null
        if (existing.none { it.id == id }) return null
        return existing.map { if (it.id == id) it.copy(name = trimmed) else it }
    }

    /** Ignore obsolete responses and no-op backfills; never reinsert removed records. */
    fun enrich(
        existing: List<SavedPlace>, id: Long, expected: Coordinate, details: PlaceSuggestion,
    ): List<SavedPlace>? {
        val matching = existing.firstOrNull { it.id == id && it.coordinate == expected }
            ?: return null
        val enriched = SavedPlaceMetadataPolicy.enriched(matching, details)
        if (enriched == matching) return null
        return existing.map { if (it.id == id) enriched else it }
    }
}
