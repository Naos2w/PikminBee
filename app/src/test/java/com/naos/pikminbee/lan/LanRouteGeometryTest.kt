package com.naos.pikminbee.lan

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkingGeometry
import com.naos.pikminbee.domain.WalkingProgressSnapshot
import org.junit.Assert.*
import org.junit.Test

class LanRouteGeometryTest {
    @Test fun pathSamplingKeepsEndpointsAndDoesNotReuseThePreviousRoute() {
        val points = List(351) { Coordinate(25.0 + it * .0001, 121.0) }
        val projection = LanRouteGeometry()
        val road = projection.road(points)
        assertTrue(road.length() <= 250)
        assertEquals(points.first().latitude, road.getJSONObject(0).getDouble("lat"), 0.0)
        assertEquals(points.last().latitude, road.getJSONObject(road.length() - 1).getDouble("lat"), 0.0)
        assertSame(road, projection.road(points))
        val preview = LanRouteGeometry.preview(points)
        assertEquals(WalkingGeometry.lengthMeters(points), preview.distanceMetres, 0.0)
        assertEquals(points.last().latitude, preview.geometry.getJSONObject(preview.geometry.length() - 1).getDouble("lat"), 0.0)
        assertEquals(0, projection.road(emptyList()).length())
    }

    @Test fun progressWithinOneLegReusesItsWireGeometryAndNewBoundariesReplaceIt() {
        val road = List(3) { Coordinate(25.0 + it * .001, 121.0) }
        val firstDistance = WalkingGeometry.distanceMeters(road[0], road[1])
        val total = WalkingGeometry.lengthMeters(road)
        val first = WalkingProgressSnapshot(totalMetres = total,
            activeLegStartMetres = 0.0, activeLegEndMetres = firstDistance)
        val projection = LanRouteGeometry()
        val legs = projection.legs(road, first)
        assertSame(legs, projection.legs(road, first.copy(travelledMetres = 10.0, remainingSeconds = 20)))
        assertEquals(2, legs.active.length())
        assertEquals(0, legs.completed.length())
        val next = projection.legs(road, first.copy(activeLegStartMetres = firstDistance, activeLegEndMetres = total))
        assertEquals(2, next.completed.length())
        assertEquals(road.last().latitude, next.active.getJSONObject(1).getDouble("lat"), 0.0)
        val mismatched = projection.legs(road, first.copy(totalMetres = total + 10.0))
        assertEquals(0, mismatched.active.length())
    }
}
