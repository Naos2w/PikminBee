package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BeeUiComponentsTest {
    @Test fun navigationStatusStacksOnNarrowWidths() {
        assertEquals(true, BeeUiTokens.stackNavigationValue(320f, 1f))
        assertEquals(true, BeeUiTokens.stackNavigationValue(359f, 1f))
        assertEquals(false, BeeUiTokens.stackNavigationValue(360f, 1f))
        assertEquals(false, BeeUiTokens.stackNavigationValue(480f, 1f))
    }

    @Test fun navigationStatusStacksWithLargeTextEvenOnWideScreens() {
        assertEquals(false, BeeUiTokens.stackNavigationValue(480f, 1.29f))
        assertEquals(true, BeeUiTokens.stackNavigationValue(480f, 1.3f))
        assertEquals(true, BeeUiTokens.stackNavigationValue(600f, 2f))
    }

    @Test fun unfilteredCountIsNotDuplicated() {
        assertNull(BeeUiTokens.filteredCountLabel(total = 12, visible = 12, filtered = false))
    }

    @Test fun filteredCountShowsVisibleAndTotal() {
        assertEquals("搜尋結果：3 / 12 筆", BeeUiTokens.filteredCountLabel(12, 3, true))
    }

    @Test fun emptyFilteredResultRetainsTotal() {
        assertEquals("搜尋結果：0 / 12 筆", BeeUiTokens.filteredCountLabel(12, 0, true))
    }

    @Test fun busyNoticeTakesPrecedenceOverOldError() {
        assertEquals(BeeNotice("處理中", BeeNoticeKind.LOADING),
            beeVisibleNotice(true, "處理中", BeeNotice("失敗", BeeNoticeKind.ERROR)))
    }

    @Test fun finishedErrorRetainsItsKind() {
        val error = BeeNotice("失敗", BeeNoticeKind.ERROR)
        assertEquals(error, beeVisibleNotice(false, "處理中", error))
    }

    @Test fun noResultOrBlankResultDoesNotRenderAStatus() {
        assertNull(beeVisibleNotice(false, "處理中", null))
        assertNull(beeVisibleNotice(false, "處理中", BeeNotice("  ")))
    }

    @Test fun emptyCollectionDistinguishesFilterAndLibrary() {
        assertEquals("尚無收藏地點", beeCollectionEmptyLabel(false, false))
        assertEquals("沒有符合搜尋條件的地點", beeCollectionEmptyLabel(true, false))
        assertEquals("尚未收藏任何路線。", beeCollectionEmptyLabel(false, true))
        assertEquals("沒有符合搜尋條件的路線", beeCollectionEmptyLabel(true, true))
    }
}
