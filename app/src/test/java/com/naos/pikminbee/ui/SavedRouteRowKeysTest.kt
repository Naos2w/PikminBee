package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedRouteRowKeysTest {
    @Test fun emptyListIsEmpty() {
        assertEquals(emptyList<String>(), savedRouteRowKeys(emptyList()))
    }

    @Test fun distinctIdsRetainKeysAcrossReorderAndFiltering() {
        val original = savedRouteRowKeys(listOf("a", "b", "c"))
        assertEquals(listOf(original[2], original[0]), savedRouteRowKeys(listOf("c", "a")))
    }

    @Test fun repeatedLegacyIdsDoNotLoseRowsOrCollideWithOtherIds() {
        val ids = listOf("a", "a", "1:a:1", "a:1", "a", "1:a:1", "台灣")
        val keys = savedRouteRowKeys(ids)
        assertEquals(ids.size, keys.size)
        assertEquals(ids.size, keys.toSet().size)
        assertEquals(keys, savedRouteRowKeys(ids))
    }

    @Test fun uniqueKeysRemainStableWhenUnrelatedDuplicatesArePresent() {
        assertEquals(savedRouteRowKeys(listOf("other")).single(),
            savedRouteRowKeys(listOf("dup", "other", "dup"))[1])
    }
}
