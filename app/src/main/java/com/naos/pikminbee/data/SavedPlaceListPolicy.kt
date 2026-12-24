package com.naos.pikminbee.data

import java.util.Locale

/** Read-only presentation rules; never modify stored names, country metadata or order. */
internal object SavedPlaceListPolicy {
    enum class Sort { NEWEST, OLDEST, NAME }

    /** Default matches the existing favourites search and newest-first display. */
    fun display(places: List<SavedPlace>, search: String, sort: Sort = Sort.NEWEST): List<SavedPlace> {
        return ordered(matching(places, search), sort)
    }

    /** Prepare the stable display order once per source list or sort choice. */
    fun ordered(places: List<SavedPlace>, sort: Sort = Sort.NEWEST): List<SavedPlace> =
        when (sort) {
            Sort.NEWEST -> places.sortedByDescending { it.createdAtMillis }
            Sort.OLDEST -> places.sortedBy { it.createdAtMillis }
            Sort.NAME -> savedLibraryNameOrder(places, SavedPlace::name)
        }

    /** Filtering a stable ordered list preserves its order, including equal sort keys. */
    fun matching(places: List<SavedPlace>, search: String, category: String? = null): List<SavedPlace> {
        val query = search.trim()
        if (query.isEmpty() && category == null) return places
        return places.filter { place ->
            (category == null || place.category == category) &&
                (query.isEmpty() || place.name.contains(query, ignoreCase = true) ||
                    place.city?.contains(query, ignoreCase = true) == true ||
                    place.countryName?.contains(query, ignoreCase = true) == true ||
                    place.countryCode?.contains(query, ignoreCase = true) == true)
        }
    }

    /** Known country codes share a group; unknown/invalid codes remain unknown (null). */
    fun byCountry(displayed: List<SavedPlace>): Map<String?, List<SavedPlace>> =
        displayed.groupBy { place ->
            place.countryCode?.trim()?.takeIf { code ->
                code.length == 2 && code.all { it in 'A'..'Z' || it in 'a'..'z' }
            }?.uppercase(Locale.ROOT)
        }
}
