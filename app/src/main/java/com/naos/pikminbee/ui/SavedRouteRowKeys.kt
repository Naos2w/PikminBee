package com.naos.pikminbee.ui

/**
 * Compose keys must be unique in the visible list. Legacy preferences may
 * contain repeated IDs; preserve every row without changing persisted IDs.
 * Length-prefixing prevents delimiter collisions even for imported IDs.
 */
internal fun savedRouteRowKeys(ids: List<String>): List<String> {
    val occurrences = mutableMapOf<String, Int>()
    return ids.map { id ->
        val occurrence = occurrences.getOrDefault(id, 0)
        occurrences[id] = occurrence + 1
        "${id.length}:$id:$occurrence"
    }
}
