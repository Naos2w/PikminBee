package com.naos.pikminbee.ui

import com.naos.pikminbee.data.SavedPlaceTimePolicy

/** Panel-owned, UI-thread-only cache for immutable decoded packaged flag images. */
internal class SavedPlaceFlagCache<T : Any>(private val maxEntries: Int = 24) {
    init {
        require(maxEntries > 0)
    }

    private val entries = LinkedHashMap<String, T>(maxEntries, 0.75f, true)

    fun getOrLoad(countryCode: String?, load: (String) -> T?): T? {
        val path = SavedPlaceTimePolicy.flagAssetPath(countryCode) ?: return null
        entries[path]?.let { return it }
        // Do not cache failures: a later row can retry the original asset load.
        val loaded = load(path) ?: return null
        entries[path] = loaded
        if (entries.size > maxEntries) entries.remove(entries.keys.first())
        return loaded
    }
}
