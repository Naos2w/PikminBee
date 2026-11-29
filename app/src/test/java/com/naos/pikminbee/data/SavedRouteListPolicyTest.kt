package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkMode
import org.junit.Test

class SavedRouteListPolicyTest {
    private val point = Coordinate(0.0, 0.0)
    private val a = SavedRoute("a", "Beta", WalkMode.ROUTE, listOf(point), 10L)
    private val b = SavedRoute("b", "alpha", WalkMode.ROUTE, listOf(point), 30L, point, true)
    private val c = SavedRoute("c", "ALPHA", WalkMode.FLOWERS, listOf(point), 30L)
    private val d = SavedRoute("d", "公園", WalkMode.ROUTE, listOf(point), 20L)
    private val routes = listOf(a, b, c, d)

    @Test fun defaultKeepsExistingDisplayOrder() {
        check(SavedRouteListPolicy.display(routes) == routes)
        check(SavedRouteListPolicy.display(routes, "  ") == routes)
    }

    @Test fun searchesNamesWithoutChangingOriginalNames() {
        check(SavedRouteListPolicy.display(routes, "  ALpHa  ") == listOf(b, c))
        check(SavedRouteListPolicy.display(routes, "公園") == listOf(d))
        check(SavedRouteListPolicy.display(routes, "missing").isEmpty())
    }

    @Test fun sortsDatesAndPreservesTies() {
        check(SavedRouteListPolicy.display(routes, sort = SavedRouteListPolicy.Sort.NEWEST) == listOf(b, c, d, a))
        check(SavedRouteListPolicy.display(routes, sort = SavedRouteListPolicy.Sort.OLDEST) == listOf(a, d, b, c))
    }

    @Test fun sortsNamesCaseInsensitivelyAndStably() {
        check(SavedRouteListPolicy.display(routes, sort = SavedRouteListPolicy.Sort.NAME) == listOf(b, c, a, d))
        check(SavedRouteListPolicy.display(listOf(c, b), sort = SavedRouteListPolicy.Sort.NAME) == listOf(c, b))
    }

    @Test fun filtersBeforeSortingAndKeepsDuplicateNames() {
        val later = b.copy(id = "later", createdAtMillis = 40L)
        check(SavedRouteListPolicy.display(routes + later, "alpha", SavedRouteListPolicy.Sort.NEWEST) == listOf(later, b, c))
    }

    @Test fun preservesAllRouteFieldsAndDoesNotMutateInput() {
        val mutable = routes.toMutableList()
        for (sort in SavedRouteListPolicy.Sort.values()) {
            val displayed = SavedRouteListPolicy.display(mutable, sort = sort)
            check(displayed.toSet() == routes.toSet())
            check(displayed.all { item -> routes.any { it === item } })
            check(mutable == routes)
        }
        check(b.origin == point && b.loop && c.mode == WalkMode.FLOWERS)
    }

    @Test fun emptyInputRemainsEmptyForEverySort() {
        for (sort in SavedRouteListPolicy.Sort.values()) {
            check(SavedRouteListPolicy.display(emptyList(), "alpha", sort).isEmpty())
        }
    }
}
