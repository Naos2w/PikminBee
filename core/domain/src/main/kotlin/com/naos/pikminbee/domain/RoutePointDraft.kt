package com.naos.pikminbee.domain

/**
 * The map is the route editor: each deliberate map tap creates numbered waypoint
 * 1, 2, 3 ... immediately, or replaces a specifically selected numbered marker.
 * A destination is never silently treated as the walk origin.
 */
object RoutePointDraft {
    const val MAX_STOPS = 50
    const val MAX_LOOP_STOPS = MAX_STOPS - 1
    const val MAX_ANCHORS = MAX_STOPS + 1

    fun maxStops(loop: Boolean): Int = if (loop) MAX_LOOP_STOPS else MAX_STOPS
    private const val NEARBY_METRES = 2.0

    enum class Outcome { ADDED, REPLACED, TOO_CLOSE_TO_ORIGIN, DUPLICATE, FULL, INVALID_INDEX }

    data class Update(val stops: List<Coordinate>, val outcome: Outcome, val index: Int = -1)

    data class OriginPromotion(val origin: Coordinate, val stops: List<Coordinate>)
    data class Reversal(val origin: Coordinate?, val stops: List<Coordinate>)

    /** Explicit draft-only conversion, never a device-position command. */
    fun promoteFirst(stops: List<Coordinate>): OriginPromotion? =
        stops.firstOrNull()?.let { OriginPromotion(it, stops.drop(1)) }

    fun reverse(origin: Coordinate?, stops: List<Coordinate>, loop: Boolean): Reversal? {
        val reversed = if (origin != null && !loop && stops.isNotEmpty()) {
            Reversal(stops.last(), stops.dropLast(1).asReversed() + origin)
        } else {
            Reversal(origin, stops.reversed())
        }
        return reversed.takeUnless { it.origin == origin && it.stops == stops }
    }

    fun select(
        stops: List<Coordinate>, origin: Coordinate?,
        picked: Coordinate, replaceIndex: Int? = null, loop: Boolean = false,
    ): Update {
        if (replaceIndex != null && replaceIndex !in stops.indices)
            return Update(stops, Outcome.INVALID_INDEX)
        if (origin != null && WalkingGeometry.distanceMeters(origin, picked) < NEARBY_METRES)
            return Update(stops, Outcome.TOO_CLOSE_TO_ORIGIN)
        if (stops.indices.any { it != replaceIndex &&
                WalkingGeometry.distanceMeters(stops[it], picked) < NEARBY_METRES })
            return Update(stops, Outcome.DUPLICATE)
        if (replaceIndex != null) return Update(
            stops.mapIndexed { index, old -> if (index == replaceIndex) picked else old },
            Outcome.REPLACED, replaceIndex,
        )
        if (stops.size >= maxStops(loop)) return Update(stops, Outcome.FULL)
        return Update(stops + picked, Outcome.ADDED, stops.size)
    }

    fun move(stops: List<Coordinate>, index: Int, offset: Int): List<Coordinate> {
        if (index !in stops.indices || offset !in listOf(-1, 1) ||
            index + offset !in stops.indices) return stops
        return stops.toMutableList().apply { add(index + offset, removeAt(index)) }
    }

    /** Move to the final displayed index in a single edit (origin is not a stop). */
    fun moveTo(stops: List<Coordinate>, from: Int, to: Int): List<Coordinate> {
        if (from !in stops.indices || to !in stops.indices || from == to) return stops
        return stops.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun undo(stops: List<Coordinate>): List<Coordinate> =
        if (stops.isEmpty()) stops else stops.dropLast(1)

    fun remove(stops: List<Coordinate>, index: Int): List<Coordinate> =
        if (index in stops.indices) stops.filterIndexed { i, _ -> i != index } else stops
}
