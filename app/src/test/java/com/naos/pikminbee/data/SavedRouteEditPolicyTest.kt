package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkMode
import org.junit.Test

class SavedRouteEditPolicyTest {
    private val point = Coordinate(0.0, 0.0)
    private val a = SavedRoute("a", "Park", WalkMode.ROUTE, listOf(point), 10L, point, true)
    private val b = SavedRoute("b", "Museum", WalkMode.ROUTE, listOf(point), 20L)

    @Test fun normalizedUnchangedNameKeepsListIdentity() {
        val records = listOf(a, b)
        check(SavedRouteEditPolicy.rename(records, "a", "  Park  ") === records)
    }

    @Test fun missingIdRetainsOriginalFalseSemanticsEvenForInvalidName() {
        check(SavedRouteEditPolicy.rename(listOf(a), "missing", " ") == null)
    }

    @Test fun invalidNameOfExistingRecordStillThrows() {
        for (name in listOf(" ", "a".repeat(61))) {
            check(runCatching { SavedRouteEditPolicy.rename(listOf(a), "a", name) }
                .exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun changedNamePreservesEveryOtherFieldAndOrder() {
        val records = listOf(a, b)
        val next = checkNotNull(SavedRouteEditPolicy.rename(records, "a", " Garden "))
        check(next == listOf(a.copy(name = "Garden"), b))
        check(next[1] === b)
        check(records == listOf(a, b))
    }

    @Test fun duplicateLegacyIdsAreAllUpdatedUnlessAllAlreadyMatch() {
        val duplicate = a.copy(name = "Other", createdAtMillis = 30L)
        val records = listOf(a, b, duplicate)
        val next = checkNotNull(SavedRouteEditPolicy.rename(records, "a", "Park"))
        check(next == listOf(a, b, duplicate.copy(name = "Park")))
        check(SavedRouteEditPolicy.rename(next, "a", "Park") === next)
    }

    @Test fun applyingSavedRouteKeepsTheOriginalStartAfterTheCurrentPosition() {
        val start = Coordinate(25.0, 121.0)
        val firstStop = Coordinate(25.01, 121.0)
        val lastStop = Coordinate(25.02, 121.0)
        val current = Coordinate(24.99, 121.0)
        val route = a.copy(origin = start, stops = listOf(firstStop, lastStop))

        check(route.stopsFrom(current) == listOf(start, firstStop, lastStop))
        check(route.stopsFrom(null) == listOf(start, firstStop, lastStop))
        check(route.stopsFrom(start) == listOf(firstStop, lastStop))
        check(route.stops == listOf(firstStop, lastStop) && route.origin == start && route.loop)
    }

    @Test fun importedRouteWithoutSeparateOriginKeepsItsFirstPointUnlessAlreadyThere() {
        val start = Coordinate(25.0, 121.0)
        val next = Coordinate(25.01, 121.0)
        val route = b.copy(stops = listOf(start, next))

        check(route.stopsFrom(Coordinate(24.99, 121.0)) == listOf(start, next))
        check(route.stopsFrom(start) == listOf(next))
    }
}
