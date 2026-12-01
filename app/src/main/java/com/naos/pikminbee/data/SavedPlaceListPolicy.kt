package com.naos.pikminbee.data

import java.util.Locale

/** Read-only presentation rules; never modify stored names, country metadata or order. */
internal object SavedPlaceListPolicy {
    enum class Sort { NEWEST, OLDEST, NAME }

    /** Default matches the existing favourites search and newest-first display. */
    fun display(places: List<SavedPlace>, search: String, sort: Sort = Sort.NEWEST): List<SavedPlace> {
        val query = search.trim()
        val matches = places.filter { place ->
            query.isEmpty() || place.name.contains(query, ignoreCase = true) ||
                place.city?.contains(query, ignoreCase = true) == true ||
                place.countryName?.contains(query, ignoreCase = true) == true ||
                place.countryCode?.contains(query, ignoreCase = true) == true
        }
        return when (sort) {
            Sort.NEWEST -> matches.sortedByDescending { it.createdAtMillis }
            Sort.OLDEST -> matches.sortedBy { it.createdAtMillis }
            Sort.NAME -> matches.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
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
