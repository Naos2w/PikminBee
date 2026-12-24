package com.naos.pikminbee.data

import java.util.Locale

/** Compute normalized keys once, then stably sort without modifying the original records. */
internal fun <T> savedLibraryNameOrder(items: List<T>, name: (T) -> String): List<T> =
    if (items.size < 2) items.toList()
    else items.map { it to name(it).lowercase(Locale.ROOT) }
        .sortedBy { it.second }
        .map { it.first }
