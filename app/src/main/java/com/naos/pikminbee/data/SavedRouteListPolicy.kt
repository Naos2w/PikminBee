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
    ): List<SavedRoute> = ordered(matching(routes, search), sort)

    /** Only the collection or sort changes invalidate the ordered presentation. */
    fun ordered(routes: List<SavedRoute>, sort: Sort = Sort.EXISTING): List<SavedRoute> =
        when (sort) {
            Sort.EXISTING -> routes.toList()
            Sort.NEWEST -> routes.sortedByDescending { it.createdAtMillis }
            Sort.OLDEST -> routes.sortedBy { it.createdAtMillis }
            Sort.NAME -> routes.sortedBy { it.name.lowercase(Locale.ROOT) }
        }

    /** Stable filtering of a preordered list, with no repeated sort or data edits. */
    fun matching(
        routes: List<SavedRoute>,
        search: String,
        category: String? = null,
    ): List<SavedRoute> {
        val query = search.trim()
        if (query.isEmpty() && category == null) return routes
        return routes.filter {
            (query.isEmpty() || it.name.contains(query, ignoreCase = true)) &&
                (category == null || it.category == category)
        }
    }
}
