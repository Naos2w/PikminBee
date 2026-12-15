package com.naos.pikminbee.data

import java.util.Locale

/** Read-only collection presentation; does not load, edit or execute any route. */
internal object SavedRouteListPolicy {
    enum class Sort { EXISTING, NEWEST, OLDEST, NAME }

    /** EXISTING preserves the current RouteLibraryPanel order, including ties. */
    fun display(
        routes: List<SavedRoute>,
        search: String = "",
        sort: Sort = Sort.EXISTING,
    ): List<SavedRoute> {
        val query = search.trim()
        val matches = if (query.isEmpty()) routes else routes.filter {
            it.name.contains(query, ignoreCase = true)
        }
        return when (sort) {
            Sort.EXISTING -> matches.toList()
            Sort.NEWEST -> matches.sortedByDescending { it.createdAtMillis }
            Sort.OLDEST -> matches.sortedBy { it.createdAtMillis }
            Sort.NAME -> matches.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }
}
