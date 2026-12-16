package com.naos.pikminbee.lan

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RouteMapSegments
import com.naos.pikminbee.domain.WalkingGeometry
import com.naos.pikminbee.domain.WalkingProgressSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** Reuse the wire geometry while only speed, elapsed time or current position changes. */
internal class LanRouteGeometry {
    data class Legs(val active: JSONArray, val completed: JSONArray)

    private data class Boundaries(val start: Double?, val end: Double?, val total: Double)
    private var roadSource: List<Coordinate>? = null
    private var roadJson = JSONArray()
    private var legSource: List<Coordinate>? = null
    private var legBoundaries: Boundaries? = null
    private var legJson = Legs(JSONArray(), JSONArray())

    @Synchronized fun road(points: List<Coordinate>): JSONArray {
        if (roadSource !== points) {
            roadSource = points
            roadJson = encode(sample(points, 250))
        }
        return roadJson
    }

    @Synchronized fun legs(points: List<Coordinate>, progress: WalkingProgressSnapshot): Legs {
        val boundaries = Boundaries(progress.activeLegStartMetres, progress.activeLegEndMetres, progress.totalMetres)
        if (legSource !== points || legBoundaries != boundaries) {
            val segments = RouteMapSegments.from(points, progress)
            legJson = Legs(encode(sample(segments.active, 250)), encode(sample(segments.completed, 250)))
            legSource = points
            legBoundaries = boundaries
        }
        return legJson
    }

    companion object {
        val emptyLegs = Legs(JSONArray(), JSONArray())

        data class Preview(val geometry: JSONArray, val distanceMetres: Double)

        fun preview(points: List<Coordinate>): Preview =
            Preview(encode(sample(points, 350)), WalkingGeometry.lengthMeters(points))

        fun encode(points: List<Coordinate>) = JSONArray().apply {
            points.forEach { put(JSONObject().put("lat", it.latitude).put("lon", it.longitude)) }
        }

        private fun sample(points: List<Coordinate>, limit: Int): List<Coordinate> {
            if (points.size <= limit) return points
            val stride = points.size / limit + 1
            return points.filterIndexed { index, _ -> index % stride == 0 } + points.last()
        }
    }
}
