package com.naos.pikminbee.lan

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RoutePointDraft
import com.naos.pikminbee.domain.FlowerMapDraft
import com.naos.pikminbee.domain.WalkMode
import com.naos.pikminbee.domain.WalkingGeometry

/**
 * Shared server-side route guard. Never trust the LAN browser's disabled buttons:
 * requests must satisfy the same limits as the native editor.
 */
object LanRouteDraftPolicy {
    const val MAX_ROUTE_STOPS = RoutePointDraft.MAX_STOPS

    data class Addition(
        val stops: List<Coordinate>,
        val accepted: Boolean,
        val message: String,
    )

    fun add(
        mode: WalkMode,
        current: List<Coordinate>,
        candidate: Coordinate,
        origin: Coordinate?,
        loop: Boolean = false,
    ): Addition = when (mode) {
        WalkMode.ROUTE -> {
            if (current.size >= RoutePointDraft.maxStops(loop))
                reject(current, "道路路線最多 ${RoutePointDraft.maxStops(loop)} 點")
            else Addition(current + candidate, true, "已新增道路路點")
        }
        WalkMode.FLOWERS -> when {
            origin == null -> reject(current, "請先在手機啟動模擬定位，再從遠端新增尋花路點")
            current.size > FlowerMapDraft.MAX_STOPS ->
                reject(current, "舊版尋花草稿超過 14 點，請先移除多餘路點")
            else -> {
                val result = FlowerMapDraft.add(current, origin, candidate)
                when (result.result) {
                    FlowerMapDraft.AddResult.ADDED ->
                        Addition(result.stops, true, "已新增尋花路點")
                    FlowerMapDraft.AddResult.DUPLICATE ->
                        reject(current, "25 公尺內已有尋花路點，未重複新增")
                    FlowerMapDraft.AddResult.AT_START ->
                        reject(current, "選取位置太接近行走起點")
                    FlowerMapDraft.AddResult.FULL ->
                        reject(current, "尋花路線最多 14 點")
                }
            }
        }
    }

    /** All reordering is server-owned; invalid indices leave drafts unchanged. */
    fun reorder(current: List<Coordinate>, index: Int, offset: Int): Addition {
        val other = index + offset
        if (offset !in listOf(-1, 1) || index !in current.indices ||
            other !in current.indices) return reject(current, "路點順序無效")
        val reordered = current.toMutableList()
        val previous = reordered[index]
        reordered[index] = reordered[other]
        reordered[other] = previous
        return Addition(reordered, true, "路點順序已更新，請重新預覽道路")
    }

    fun moveTo(current: List<Coordinate>, from: Int, to: Int): Addition {
        if (from !in current.indices || to !in current.indices)
            return reject(current, "路點順序無效")
        return Addition(RoutePointDraft.moveTo(current, from, to), true,
            "路點順序已更新，請重新預覽道路")
    }

    fun replace(current: List<Coordinate>, index: Int, point: Coordinate, origin: Coordinate?): Addition {
        val result = RoutePointDraft.select(current, origin, point, index)
        return if (result.outcome == RoutePointDraft.Outcome.REPLACED)
            Addition(result.stops, true, "已重選路點，請重新預覽道路")
        else reject(current, "路點無效、重複或太接近起點")
    }

    fun remove(current: List<Coordinate>, index: Int): Addition {
        if (index !in current.indices) return reject(current, "找不到要移除的路點")
        return Addition(current.filterIndexed { i, _ -> i != index },
            true, "路點已移除，請重新預覽道路")
    }

    fun anchors(
        mode: WalkMode,
        origin: Coordinate,
        stops: List<Coordinate>,
        loop: Boolean,
    ): List<Coordinate> {
        if (mode == WalkMode.FLOWERS) return FlowerMapDraft.routePoints(origin, stops, loop)
        require(stops.size <= RoutePointDraft.maxStops(loop)) {
            "道路路線最多 ${RoutePointDraft.maxStops(loop)} 個路點"
        }
        val points = buildList {
            add(origin)
            stops.forEach {
                if (WalkingGeometry.distanceMeters(last(), it) > 1.0) add(it)
            }
            if (loop && size >= 2 &&
                WalkingGeometry.distanceMeters(last(), origin) > 1.0) add(origin)
        }
        require(points.size in 2..RoutePointDraft.MAX_ANCHORS) { "請選取至少一個不同於起點的路點" }
        return points
    }

    private fun reject(stops: List<Coordinate>, message: String) =
        Addition(stops, false, message)
}
