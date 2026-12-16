package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.WalkMode
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SavedRoutePreferencesCodecTest {
    private val legacy = """{"id":"r1","name":"Legacy","mode":"ROUTE","points":[{"lat":0,"lon":0}]}"""
    private val route = SavedRoute("r1", "Legacy", WalkMode.ROUTE, listOf(Coordinate(0.0, 0.0)), 0L)

    @Test fun missingOrMalformedLibraryRetainsLegacyFallback() {
        for (stored in listOf(null, "", "[]", "{", "null", "{}")) {
            assertTrue(SavedRoutePreferencesCodec.decode(stored).isEmpty())
        }
        assertEquals("[]", SavedRoutePreferencesCodec.encode(emptyList()))
    }

    @Test fun legacyRecordsDefaultMissingOptions() {
        assertEquals(listOf(route), SavedRoutePreferencesCodec.decode("[$legacy]"))
    }

    @Test fun currentRecordsRetainAllFieldsAndOrder() {
        val current = listOf(
            route.copy(name = "收藏路線", createdAtMillis = 123L, origin = Coordinate(1.0, 2.0), loop = true),
            route.copy(id = "r2", name = "Second"),
        )
        val encoded = SavedRoutePreferencesCodec.encode(current)
        val rows = JSONArray(encoded)
        val row = rows.getJSONObject(0)
        assertEquals(setOf("id", "name", "mode", "createdAt", "origin", "loop", "points"), row.keys().asSequence().toSet())
        assertEquals(1.0, row.getJSONObject("origin").getDouble("lat"), 0.0)
        assertEquals(2.0, row.getJSONObject("origin").getDouble("lon"), 0.0)
        assertTrue(row.getBoolean("loop"))
        assertTrue(rows.getJSONObject(1).isNull("origin"))
        assertFalse(rows.getJSONObject(1).getBoolean("loop"))
        assertEquals(current, SavedRoutePreferencesCodec.decode(encoded))
    }

    @Test fun invalidRecordsAreSkippedWithoutChangingValidRecordOrder() {
        val invalid = legacy.replace("0,\"lon\"", "91,\"lon\"")
        val second = legacy.replace("r1", "r2")
        assertEquals(listOf(route, route.copy(id = "r2")),
            SavedRoutePreferencesCodec.decode("[$legacy,null,{},$invalid,$second]"))
    }

    @Test fun invalidOptionalOriginKeepsLegacyNullFallback() {
        val stored = legacy.dropLast(1) + ""","origin":{"lat":91,"lon":0},"loop":true}"""
        assertEquals(listOf(route.copy(loop = true)), SavedRoutePreferencesCodec.decode("[$stored]"))
    }

    @Test fun libraryCountLimitPreservesExistingBoundary() {
        val atLimit = List(100) { route.copy(id = "r$it") }
        assertEquals(atLimit, SavedRoutePreferencesCodec.decode(SavedRoutePreferencesCodec.encode(atLimit)))
        assertTrue(SavedRoutePreferencesCodec.decode(
            SavedRoutePreferencesCodec.encode(atLimit + route.copy(id = "extra"))).isEmpty())
    }

    @Test fun extendedWaypointCountLimitPreservesAllStops() {
        val atLimit = route.copy(stops = List(RoutePointDraft.MAX_STOPS) { Coordinate(0.0, it.toDouble()) })
        assertEquals(listOf(atLimit), SavedRoutePreferencesCodec.decode(SavedRoutePreferencesCodec.encode(listOf(atLimit))))
        val rows = JSONArray(SavedRoutePreferencesCodec.encode(listOf(atLimit)))
        val points = rows.getJSONObject(0).getJSONArray("points")
        points.put(points.getJSONObject(0))
        assertTrue(SavedRoutePreferencesCodec.decode(rows.toString()).isEmpty())
    }
}
