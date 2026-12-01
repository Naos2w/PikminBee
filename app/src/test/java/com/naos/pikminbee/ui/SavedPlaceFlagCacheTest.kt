package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SavedPlaceFlagCacheTest {
    @Test
    fun repeatedRowsAndReentryShareDecodedFlags() {
        val cache = SavedPlaceFlagCache<Any>()
        var loads = 0
        val results = mutableMapOf<String, Any>()
        val countries = listOf("TW", "JP", "US", "GB")
        repeat(3) {
            repeat(80) { row ->
                val code = countries[row % countries.size]
                val image = cache.getOrLoad(code) { loads++; Any() }!!
                val previous = results.put(code, image)
                if (previous != null) assertSame(previous, image)
            }
        }
        assertEquals(4, loads)
        assertSame(results["TW"], cache.getOrLoad(" tw ") { loads++; Any() })
        assertEquals(4, loads)
    }

    @Test
    fun evictionIsBoundedAndLeastRecentlyUsed() {
        val cache = SavedPlaceFlagCache<Any>(2)
        var loads = 0
        fun load(code: String) = cache.getOrLoad(code) { loads++; Any() }
        val tw = load("TW")
        val jp = load("JP")
        assertSame(tw, load("TW"))
        load("US")
        assertSame(tw, load("TW"))
        val reloaded = load("JP")
        org.junit.Assert.assertNotSame(jp, reloaded)
        assertEquals(4, loads)
    }

    @Test
    fun invalidCodesDoNotLoadAndFailedDecodesCanRetry() {
        val cache = SavedPlaceFlagCache<String>()
        var loads = 0
        val loader: (String) -> String? = { path ->
            loads++
            if (loads == 1) null else path
        }
        assertNull(cache.getOrLoad(null, loader))
        assertNull(cache.getOrLoad("../TW", loader))
        assertEquals(0, loads)
        assertNull(cache.getOrLoad("TW", loader))
        assertEquals("lan/flags/tw.png", cache.getOrLoad("TW", loader))
        assertEquals("lan/flags/tw.png", cache.getOrLoad("tw", loader))
        assertEquals(2, loads)
    }
}
