package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.WalkMode
import com.naos.pikminbee.domain.WalkingGeometry
import java.util.UUID

/** A named route draft; road geometry is recalculated from its saved anchors. */
data class SavedRoute(
    val id: String,
    val name: String,
    val mode: WalkMode,
    val stops: List<Coordinate>,
    val createdAtMillis: Long,
    val origin: Coordinate? = null,
    val loop: Boolean = false,
    val category: String? = null,
) {
    init {
        val maximum = if (mode == WalkMode.FLOWERS) 15 else RoutePointDraft.maxStops(loop)
        require(stops.size in 1..maximum) { "路線需包含 1 到 $maximum 個路點" }
        require(name.isNotBlank() && name.length <= 60) { "路線名稱長度需為 1 到 60 字" }
        require(id.isNotBlank()) { "路線 ID 不可空白" }
    }

    fun fileName(): String {
        val safe = name.replace(Regex("[\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim(' ', '.').take(48).ifBlank { "PikminBee-route" }
        return "$safe.gpx"
    }

    fun stopsFrom(currentPosition: Coordinate?): List<Coordinate> {
        val first = origin ?: stops.first()
        val atOriginalStart = currentPosition != null &&
            WalkingGeometry.distanceMeters(currentPosition, first) < 2.0
        return when {
            origin != null && !atOriginalStart -> listOf(first) + stops
            origin == null && atOriginalStart && stops.size > 1 -> stops.drop(1)
            else -> stops
        }
    }

    companion object {
        fun create(
            name: String, mode: WalkMode, stops: List<Coordinate>,
            origin: Coordinate? = null, loop: Boolean = false,
        ): SavedRoute =
            SavedRoute(
                id = UUID.randomUUID().toString(),
                name = name.trim().take(60),
                mode = mode,
                stops = stops.toList(),
                createdAtMillis = System.currentTimeMillis(),
                origin = origin,
                loop = loop,
            )
    }
}
