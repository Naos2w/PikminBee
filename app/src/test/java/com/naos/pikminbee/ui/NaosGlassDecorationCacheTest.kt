package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class NaosGlassDecorationCacheTest {
    @Test
    fun unchangedDrawsReuseDecoration() {
        val cache = NaosGlassDecorationCache<String, Any>()
        var builds = 0
        val first = cache.getOrCreate(320, 64, "light") { builds++; Any() }
        repeat(119) {
            assertSame(first, cache.getOrCreate(320, 64, "light") { builds++; Any() })
        }
        assertEquals(1, builds)
    }

    @Test
    fun sizeAndPaletteChangesRebuildAndOnlyRetainLatestEntry() {
        val cache = NaosGlassDecorationCache<String, Any>()
        fun draw(w: Int, h: Int, palette: String) = cache.getOrCreate(w, h, palette) { Any() }
        val initial = draw(320, 64, "light")
        val wider = draw(640, 64, "light")
        val taller = draw(640, 80, "light")
        val dark = draw(640, 80, "dark")
        assertNotSame(initial, wider)
        assertNotSame(wider, taller)
        assertNotSame(taller, dark)
        assertSame(dark, draw(640, 80, "dark"))
        assertNotSame(initial, draw(320, 64, "light"))
    }
}
