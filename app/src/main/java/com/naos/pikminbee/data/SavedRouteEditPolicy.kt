package com.naos.pikminbee.data

/** Pure library-name edit; the caller owns the lock and durable write. */
internal object SavedRouteEditPolicy {
    fun rename(existing: List<SavedRoute>, id: String, newName: String): List<SavedRoute>? {
        if (existing.none { it.id == id }) return null
        val name = newName.trim()
        require(name.isNotEmpty() && name.length <= 60) { "路線名稱需為 1 至 60 字" }
        if (existing.none { it.id == id && it.name != name }) return existing
        return existing.map { if (it.id == id && it.name != name) it.copy(name = name) else it }
    }
}
