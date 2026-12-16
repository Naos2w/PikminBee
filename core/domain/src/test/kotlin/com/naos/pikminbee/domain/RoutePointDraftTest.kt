package com.naos.pikminbee.domain

import org.junit.Assert.*
import org.junit.Test

class RoutePointDraftTest {
    private val origin = Coordinate(25.033, 121.5654)
    private val first = Coordinate(25.034, 121.566)
    private val second = Coordinate(25.035, 121.567)
    private val replacement = Coordinate(25.036, 121.568)

    @Test fun explicitFirstPointPromotionKeepsOrderAndSupportsOriginOnlyDraft() {
        val original = listOf(first, second, replacement)
        val next = RoutePointDraft.promoteFirst(original)!!
        assertEquals(first, next.origin)
        assertEquals(listOf(second, replacement), next.stops)
        assertEquals(listOf(first, second, replacement), original)
        val single = RoutePointDraft.promoteFirst(listOf(first))!!
        assertEquals(first, single.origin)
        assertTrue(single.stops.isEmpty())
        assertNull(RoutePointDraft.promoteFirst(emptyList()))
    }

    @Test fun tapImmediatelyAddsNextNumberedDestination() {
        val one = RoutePointDraft.select(emptyList(), origin, first)
        val two = RoutePointDraft.select(one.stops, origin, second)
        assertEquals(RoutePointDraft.Outcome.ADDED, one.outcome)
        assertEquals(0, one.index)
        assertEquals(1, two.index)
        assertEquals(listOf(first, second), two.stops)
    }

    @Test fun reversingAnOpenRouteSwapsEndpointsAndIsItsOwnInverse() {
        val stops = listOf(first, second, replacement)
        val reversed = RoutePointDraft.reverse(origin, stops, loop = false)!!
        assertEquals(replacement, reversed.origin)
        assertEquals(listOf(second, first, origin), reversed.stops)
        assertEquals(RoutePointDraft.Reversal(origin, stops),
            RoutePointDraft.reverse(reversed.origin, reversed.stops, loop = false))
        assertEquals(RoutePointDraft.Reversal(first, listOf(origin)),
            RoutePointDraft.reverse(origin, listOf(first), loop = false))
    }

    @Test fun loopKeepsItsAnchorAndUnanchoredDraftKeepsItsUnsetOrigin() {
        val stops = listOf(first, second, replacement)
        assertEquals(RoutePointDraft.Reversal(origin, stops.reversed()),
            RoutePointDraft.reverse(origin, stops, loop = true))
        assertEquals(RoutePointDraft.Reversal(null, stops.reversed()),
            RoutePointDraft.reverse(null, stops, loop = false))
        assertNull(RoutePointDraft.reverse(origin, emptyList(), loop = false))
        assertNull(RoutePointDraft.reverse(origin, listOf(first), loop = true))
        assertNull(RoutePointDraft.reverse(null, listOf(first), loop = false))
    }

    @Test fun reversingAtRouteLimitsPreservesEveryAnchor() {
        val stops = (1..RoutePointDraft.MAX_STOPS).map { Coordinate(25.0 + it * .001, 121.5 + it * .001) }
        val open = RoutePointDraft.reverse(origin, stops, loop = false)!!
        assertEquals((listOf(origin) + stops).reversed(), listOf(open.origin) + open.stops)
        val loopStops = stops.take(RoutePointDraft.MAX_LOOP_STOPS)
        val loop = RoutePointDraft.reverse(origin, loopStops, loop = true)!!
        assertEquals(listOf(origin) + loopStops.reversed() + origin, listOf(loop.origin) + loop.stops + loop.origin)
    }

    @Test fun previousStepDiscardsLastDestinationForReselection() {
        val undone = RoutePointDraft.undo(listOf(first, second))
        assertEquals(listOf(first), undone)
        val next = RoutePointDraft.select(undone, origin, replacement)
        assertEquals(listOf(first, replacement), next.stops)
        assertEquals(1, next.index)
    }

    @Test fun tappingNumberedMarkerCanReplaceOrRemoveSpecificWaypoint() {
        val replaced = RoutePointDraft.select(listOf(first, second), origin, replacement, 0)
        assertEquals(RoutePointDraft.Outcome.REPLACED, replaced.outcome)
        assertEquals(listOf(replacement, second), replaced.stops)
        assertEquals(listOf(second), RoutePointDraft.remove(listOf(first, second), 0))
    }

    @Test fun duplicateAndOriginAreRejectedWithoutCreatingExtraPins() {
        assertEquals(RoutePointDraft.Outcome.DUPLICATE,
            RoutePointDraft.select(listOf(first), origin, first).outcome)
        assertEquals(RoutePointDraft.Outcome.TOO_CLOSE_TO_ORIGIN,
            RoutePointDraft.select(emptyList(), origin, origin).outcome)
    }

    @Test fun multiRowDragMovesOnceInEitherDirectionWithoutDroppingPoints() {
        val stops = (1..15).map { Coordinate(25.0 + it * .001, 121.5 + it * .001) }
        val moved = RoutePointDraft.moveTo(stops, 0, 14)
        assertEquals(stops.drop(1) + stops.first(), moved)
        assertEquals(stops, RoutePointDraft.moveTo(moved, 14, 0))
        assertEquals(stops.toSet(), moved.toSet())
        assertEquals(stops, RoutePointDraft.moveTo(stops, 0, 15))
        assertEquals(stops, RoutePointDraft.moveTo(stops, -1, 1))
        assertEquals(stops, RoutePointDraft.moveTo(stops, 4, 4))
    }

    @Test fun maxDestinationsAndInvalidEditAreSafe() {
        val nearLimit = (1 until RoutePointDraft.MAX_STOPS).map { Coordinate(25.0 + it * .001, 121.5 + it * .001) }
        val last = Coordinate(25.080, 121.580)
        val accepted = RoutePointDraft.select(nearLimit, origin, last)
        assertEquals(RoutePointDraft.MAX_STOPS, accepted.stops.size)
        assertEquals(RoutePointDraft.Outcome.ADDED, accepted.outcome)
        val over = RoutePointDraft.select(accepted.stops, origin, replacement)
        assertEquals(RoutePointDraft.Outcome.FULL, over.outcome)
        assertEquals(accepted.stops, over.stops)
        val loopOver = RoutePointDraft.select(nearLimit, origin, last, loop = true)
        assertEquals(RoutePointDraft.Outcome.FULL, loopOver.outcome)
        assertEquals(nearLimit, loopOver.stops)
        val invalid = RoutePointDraft.select(listOf(first), origin, second, 9)
        assertEquals(RoutePointDraft.Outcome.INVALID_INDEX, invalid.outcome)
    }
}
