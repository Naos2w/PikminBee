package com.naos.pikminbee.route

import com.naos.pikminbee.domain.Coordinate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RoadSectionTest {
    private val points = (0 until 16).map { Coordinate(25.0, 121.0 + it * 0.001) }

    @Test fun singleAndSplitRequestsKeepOrderIncludingLoopReturn() = runBlocking {
        for (anchors in listOf(points.take(10), points.take(11), points, points.take(15) + points.first())) {
            val sizes = mutableListOf<Int>()
            val result = ValhallaPlanner.planSections(anchors, { true }) { section, offset ->
                sizes.add(section.size)
                ValhallaPlanner.RoadPlan(section, List(section.size) { offset.toDouble() })
            }
            assertEquals(if (anchors.size == 10) listOf(10) else listOf(10, anchors.size - 9), sizes)
            assertEquals(anchors, result.geometry)
            assertEquals(anchors.size, result.snapMetres.size)
            assertEquals(if (anchors.size == 10) 0.0 else 9.0, result.snapMetres[9], 0.0)
        }
    }

    @Test fun extendedRoutesKeepEveryAnchorAndStayWithinRequestBudget() = runBlocking {
        for (count in listOf(26, 51)) {
            val anchors = (0 until count).map { Coordinate(20.0, 110.0 + it * 0.001) }
            val starts = mutableListOf<Int>()
            val result = ValhallaPlanner.planSections(anchors, { true }) { section, offset ->
                assertTrue(section.size in 2..10)
                starts.add(offset)
                ValhallaPlanner.RoadPlan(section, List(section.size) { 0.0 })
            }
            assertEquals((0 until count - 1 step 9).toList(), starts)
            assertEquals(anchors, result.geometry)
            assertEquals(count, result.snapMetres.size)
        }
    }

    @Test fun nextSectionStartsAtReachedRoadWhileOriginalSnapRemainsVisible() = runBlocking {
        val reached = Coordinate(points[9].latitude + 0.0005, points[9].longitude)
        val plan = ValhallaPlanner.planSections(points, { true }) { anchors, offset ->
            if (offset == 0) ValhallaPlanner.RoadPlan(anchors.dropLast(1) + reached,
                List(anchors.size - 1) { 0.0 } + 55.0)
            else {
                assertEquals(reached, anchors.first())
                ValhallaPlanner.RoadPlan(anchors, List(anchors.size) { 0.0 })
            }
        }
        assertEquals(points.take(9) + reached + points.drop(10), plan.geometry)
        assertEquals(55.0, plan.snapMetres[9], 0.0)
    }

    @Test fun failedOrDisconnectedSecondSectionDoesNotReturnPartialGeometry() {
        for (disconnected in listOf(false, true)) {
            val failure = assertThrows(ValhallaPlanner.RouteException::class.java) {
                runBlocking {
                    ValhallaPlanner.planSections(points, { true }) { section, offset ->
                        if (offset > 0 && !disconnected) throw ValhallaPlanner.RouteException("HTTP 400")
                        val geometry = if (offset > 0) listOf(points.first()) + section.drop(1) else section
                        ValhallaPlanner.RoadPlan(geometry, List(section.size) { 0.0 })
                    }
                }
            }
            assertTrue(failure.message!!.contains("路點 9"))
        }
    }

    @Test fun cancellationDoesNotRequestAnotherSection() {
        var calls = 0
        assertThrows(CancellationException::class.java) {
            runBlocking {
                ValhallaPlanner.planSections(points, { calls == 0 }) { section, _ ->
                    calls++
                    ValhallaPlanner.RoadPlan(section, List(section.size) { 0.0 })
                }
            }
        }
        assertEquals(1, calls)
    }
}
