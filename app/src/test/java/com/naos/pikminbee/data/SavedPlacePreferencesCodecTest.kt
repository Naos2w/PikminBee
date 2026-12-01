package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SavedPlacePreferencesCodecTest {
    private val legacy = """{"id":42,"name":"Legacy","lat":0,"lon":0}"""
    private val place = SavedPlace(42L, "Legacy", Coordinate(0.0, 0.0))

    @Test fun missingOrMalformedLibraryKeepsEmptyFallback() {
        for (stored in listOf(null, "", "[]", "{", "null", "{}")) {
            assertTrue(SavedPlacePreferencesCodec.decode(stored).isEmpty())
        }
        assertEquals("[]", SavedPlacePreferencesCodec.encode(emptyList()))
    }

    @Test fun legacyRecordDefaultsTimestampToId() {
        assertEquals(listOf(place), SavedPlacePreferencesCodec.decode("[$legacy]"))
    }

    @Test fun fullRecordsPreserveMetadataAndOrder() {
        val current = listOf(
            place.copy(name = "Fixture", countryCode = "GB", countryName = "United Kingdom",
                city = "London", timeZoneId = "Europe/London", createdAtMillis = 123L),
            place.copy(id = 43L, coordinate = Coordinate(-1.0, 2.0))
        )
        val encoded = SavedPlacePreferencesCodec.encode(current)
        val rows = JSONArray(encoded)
        assertEquals(setOf("id", "name", "lat", "lon", "countryCode", "countryName",
            "city", "timeZoneId", "createdAt"), rows.getJSONObject(0).keys().asSequence().toSet())
        for (key in listOf("countryCode", "countryName", "city", "timeZoneId")) {
            assertTrue(rows.getJSONObject(1).has(key))
            assertTrue(rows.getJSONObject(1).isNull(key))
        }
        assertEquals(current, SavedPlacePreferencesCodec.decode(encoded))
    }

    @Test fun invalidCoordinatesAndNonObjectRowsAreSkippedInOrder() {
        val invalid = legacy.replace("\"lat\":0", "\"lat\":91")
        val second = legacy.replace("42", "43")
        assertEquals(listOf(place, place.copy(id = 43L, createdAtMillis = 43L)),
            SavedPlacePreferencesCodec.decode("[$legacy,null,{},$invalid,$second]"))
    }

    @Test fun blankAndNullMetadataKeepLegacyFallback() {
        val stored = legacy.dropLast(1) +
            ""","countryCode":null,"countryName":"NULL","city":"  ","timeZoneId":""}"""
        assertEquals(listOf(place), SavedPlacePreferencesCodec.decode("[$stored]"))
    }
}
