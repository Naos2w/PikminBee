package com.naos.pikminbee.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SavedPlaceTimePolicyTest {
    private val winter = Instant.parse("2026-11-22T12:00:00Z").toEpochMilli()
    private val summer = Instant.parse("2026-07-22T12:00:00Z").toEpochMilli()

    @Test fun destinationClocksDoNotNeedRealGps() {
        assertEquals("11/22 20:00", SavedPlaceTimePolicy.localClock("Asia/Taipei", winter))
        assertEquals("11/22 21:00", SavedPlaceTimePolicy.localClock("Asia/Tokyo", winter))
        assertEquals("11/22 17:45", SavedPlaceTimePolicy.localClock("Asia/Kathmandu", winter))
        assertEquals("11/22 00:00", SavedPlaceTimePolicy.localClock("UTC",
            Instant.parse("2026-11-22T00:00:00Z").toEpochMilli()))
    }

    @Test fun localClockRespectsDaylightSaving() {
        assertEquals("11/22 07:00", SavedPlaceTimePolicy.localClock("America/New_York", winter))
        assertEquals("07/22 08:00", SavedPlaceTimePolicy.localClock("America/New_York", summer))
    }

    @Test fun newYorkClockSkipsAndRepeatsTheTransitionHour() {
        for ((instant, expected) in listOf(
            "2026-03-08T06:59:00Z" to "03/08 01:59",
            "2026-03-08T07:00:00Z" to "03/08 03:00",
            "2026-11-01T05:59:00Z" to "11/01 01:59",
            "2026-11-01T06:00:00Z" to "11/01 01:00",
        )) {
            assertEquals(expected, SavedPlaceTimePolicy.localClock(
                "America/New_York", Instant.parse(instant).toEpochMilli()))
        }
    }

    @Test fun unknownZonesRemainUnknown() {
        for (zone in listOf(null, "", "invalid/City", "+02:00"))
            assertNull(SavedPlaceTimePolicy.localClock(zone, winter))
    }

    @Test fun dateChangesAcrossZonesAndNewYearIncludesYear() {
        val sameInstant = Instant.parse("2026-11-25T02:30:00Z").toEpochMilli()
        assertEquals("11/25 10:30", SavedPlaceTimePolicy.localClock("Asia/Taipei", sameInstant))
        assertEquals("11/24 18:30", SavedPlaceTimePolicy.localClock("America/Los_Angeles", sameInstant))
        val newYear = Instant.parse("2026-12-31T16:30:00Z").toEpochMilli()
        assertEquals("2027/01/01 00:30", SavedPlaceTimePolicy.localClock("Asia/Taipei", newYear))
        assertEquals("2026/12/31 08:30", SavedPlaceTimePolicy.localClock("America/Los_Angeles", newYear))
    }

    @Test fun boundedSingleZoneFallbackNeverGuessesMultiZoneCountries() {
        assertEquals("11/22 20:00", SavedPlaceTimePolicy.localClock(null, winter, "TW"))
        assertEquals("11/22 21:00", SavedPlaceTimePolicy.localClock("invalid/City", winter, "jp"))
        assertEquals("11/22 07:00", SavedPlaceTimePolicy.localClock("America/New_York", winter, "TW"))
        for (country in listOf("US", "AU", "CA", null, ""))
            assertNull(SavedPlaceTimePolicy.localClock(null, winter, country))
    }

    @Test fun alternatingZonesAndYearBoundariesDoNotLeakFormatterState() {
        val newYear = Instant.parse("2026-12-31T16:30:00Z").toEpochMilli()
        repeat(20) {
            assertEquals("2027/01/01 00:30", SavedPlaceTimePolicy.localClock("Asia/Taipei", newYear))
            assertEquals("11/22 07:00", SavedPlaceTimePolicy.localClock("America/New_York", winter))
            assertEquals("2026/12/31 08:30", SavedPlaceTimePolicy.localClock("America/Los_Angeles", newYear))
            assertEquals("07/22 08:00", SavedPlaceTimePolicy.localClock("America/New_York", summer))
            assertNull(SavedPlaceTimePolicy.localClock("invalid/City", newYear))
        }
    }

    @Test fun concurrentClockFormattingKeepsEachThreadAndZoneIndependent() {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val tasks = listOf(
                Triple("Asia/Taipei", winter, "11/22 20:00"),
                Triple("Asia/Tokyo", winter, "11/22 21:00"),
                Triple("America/New_York", summer, "07/22 08:00"),
                Triple("Asia/Kathmandu", winter, "11/22 17:45"),
            )
            val futures = tasks.map { (zone, instant, expected) ->
                pool.submit(java.util.concurrent.Callable {
                    repeat(500) { assertEquals(expected, SavedPlaceTimePolicy.localClock(zone, instant)) }
                })
            }
            futures.forEach { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun flagPathsAreLocalAndStrictlyBounded() {
        assertEquals("lan/flags/jp.png", SavedPlaceTimePolicy.flagAssetPath("jp"))
        assertEquals("lan/flags/tw.png", SavedPlaceTimePolicy.flagAssetPath("TW"))
        assertEquals("lan/flags/gb.png", SavedPlaceTimePolicy.flagAssetPath(" GB "))
        for (code in listOf(null, "", "TWN", "../tw", "/jp.png", "1A", "東京"))
            assertNull(SavedPlaceTimePolicy.flagAssetPath(code))
    }
}
