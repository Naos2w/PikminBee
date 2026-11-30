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
}
