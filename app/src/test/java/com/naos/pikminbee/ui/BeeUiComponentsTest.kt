package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BeeUiComponentsTest {
    @Test fun unfilteredCountIsNotDuplicated() {
        assertNull(BeeUiTokens.filteredCountLabel(total = 12, visible = 12, filtered = false))
    }

    @Test fun filteredCountShowsVisibleAndTotal() {
        assertEquals("搜尋結果：3 / 12 筆", BeeUiTokens.filteredCountLabel(12, 3, true))
    }

    @Test fun emptyFilteredResultRetainsTotal() {
        assertEquals("搜尋結果：0 / 12 筆", BeeUiTokens.filteredCountLabel(12, 0, true))
    }
}
