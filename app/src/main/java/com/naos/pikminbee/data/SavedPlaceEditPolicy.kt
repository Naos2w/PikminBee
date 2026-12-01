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

    /** Return the original list for an unchanged name; null means invalid or missing. */
    fun rename(existing: List<SavedPlace>, id: Long, name: String): List<SavedPlace>? {
        val trimmed = renameName(name) ?: return null
        if (existing.none { it.id == id }) return null
        if (existing.none { it.id == id && it.name != trimmed }) return existing
        return existing.map { if (it.id == id && it.name != trimmed) it.copy(name = trimmed) else it }
    }

    /** An already removed ID is a successful no-op, not a reason to rewrite the library. */
    fun remove(existing: List<SavedPlace>, id: Long): List<SavedPlace> =
        if (existing.none { it.id == id }) existing else existing.filterNot { it.id == id }

    /** Ignore obsolete responses and no-op backfills; never reinsert removed records. */
    fun enrich(
        existing: List<SavedPlace>, id: Long, expected: Coordinate, details: PlaceSuggestion,
    ): List<SavedPlace>? {
        var changed = false
        val next = existing.map { place ->
            // Legacy preferences can contain duplicate IDs. A reply belongs
            // only to its original point; preserve each record's own fields.
            if (place.id != id || place.coordinate != expected) return@map place
            val enriched = SavedPlaceMetadataPolicy.enriched(place, details)
            if (enriched == place) place else {
                changed = true
                enriched
            }
        }
        return next.takeIf { changed }
    }
}
