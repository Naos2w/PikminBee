package com.naos.pikminbee.ui

/** Single-entry, view-owned cache for decoration dependent only on size and palette. */
internal class NaosGlassDecorationCache<P : Any, T : Any> {
    private data class Entry<P, T>(val width: Int, val height: Int, val palette: P, val value: T)
    private var entry: Entry<P, T>? = null

    fun getOrCreate(width: Int, height: Int, palette: P, create: () -> T): T {
        val current = entry
        if (current != null && current.width == width && current.height == height &&
            current.palette == palette) return current.value
        return create().also { entry = Entry(width, height, palette, it) }
    }
}
