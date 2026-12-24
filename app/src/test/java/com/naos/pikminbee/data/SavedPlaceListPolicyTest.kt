package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import org.junit.Test

class SavedPlaceListPolicyTest {
    private val places = listOf(
        SavedPlace(1, "Tokyo", Coordinate(0.0, 0.0), "jp", "Japan", "東京", createdAtMillis = 20),
        SavedPlace(2, "alpha", Coordinate(0.0, 0.0), "TW", "台灣", "台北", createdAtMillis = 10),
        SavedPlace(3, "Alpha", Coordinate(0.0, 0.0), " JP ", createdAtMillis = 20),
        SavedPlace(4, "Unknown", Coordinate(0.0, 0.0), createdAtMillis = 30),
        SavedPlace(5, "Invalid", Coordinate(0.0, 0.0), "ß", createdAtMillis = 5),
    )

    @Test fun defaultMatchesExistingSearchAndStableOrdering() {
        for (query in listOf("", "  ", "alpha", " ALPHA ", "東京", "Japan", "jp", "台灣", "missing")) {
            val original = places.asSequence().filter { item ->
                query.isBlank() || listOfNotNull(item.name, item.city, item.countryName, item.countryCode)
                    .any { it.contains(query.trim(), ignoreCase = true) }
            }.sortedByDescending { it.createdAtMillis }.toList()
            check(original == SavedPlaceListPolicy.display(places, query)) { "Mismatch for '$query'" }
        }
        check(SavedPlaceListPolicy.display(places, "").map { it.id } == listOf(4L, 1L, 3L, 2L, 5L))
    }

    @Test fun alternateSortsPreserveTiesAndMembership() {
        check(SavedPlaceListPolicy.display(places, "", SavedPlaceListPolicy.Sort.OLDEST).map { it.id } == listOf(5L, 2L, 1L, 3L, 4L))
        check(SavedPlaceListPolicy.display(places, "", SavedPlaceListPolicy.Sort.NAME).map { it.id } == listOf(2L, 3L, 5L, 1L, 4L))
    }

    @Test fun countryGroupingPreservesDisplayedOrderAndUnknowns() {
        val displayed = SavedPlaceListPolicy.display(places, "")
        val grouped = SavedPlaceListPolicy.byCountry(displayed)
        check(grouped.keys.toList() == listOf(null, "JP", "TW"))
        check(grouped["JP"]?.map { it.id } == listOf(1L, 3L))
        check(grouped[null]?.map { it.id } == listOf(4L, 5L))
        check(grouped.values.flatten().toSet() == displayed.toSet())
        check(places[2].countryCode == " JP ")
        check(places[0].name == "Tokyo")
    }

    @Test fun preparedOrderMatchesOriginalAcrossSearchSessions() {
        val fixture = (0 until 500).map { index ->
            val source = places[index % places.size]
            source.copy(id = index.toLong(), createdAtMillis = (index % 17).toLong())
        }
        val queries = listOf("", " ", "a", "al", "ALPHA", " ALPHA ", "東京", "Japan", "jp",
            "台灣", "ß", "missing", "a", "")
        for (sort in SavedPlaceListPolicy.Sort.entries) {
            val prepared = SavedPlaceListPolicy.ordered(fixture, sort)
            for (query in queries) {
                val original = fixture.filter { item ->
                    val trimmed = query.trim()
                    trimmed.isEmpty() || listOfNotNull(item.name, item.city, item.countryName, item.countryCode)
                        .any { it.contains(trimmed, ignoreCase = true) }
                }.let { matches ->
                    when (sort) {
                        SavedPlaceListPolicy.Sort.NEWEST -> matches.sortedByDescending { it.createdAtMillis }
                        SavedPlaceListPolicy.Sort.OLDEST -> matches.sortedBy { it.createdAtMillis }
                        SavedPlaceListPolicy.Sort.NAME -> matches.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
                    }
                }
                val actual = SavedPlaceListPolicy.matching(prepared, query)
                check(actual == original) { "Mismatch for $sort / '$query'" }
                check(SavedPlaceListPolicy.byCountry(actual) == SavedPlaceListPolicy.byCountry(original))
            }
            check(SavedPlaceListPolicy.matching(prepared, "") === prepared)
            check(SavedPlaceListPolicy.matching(prepared, " ") === prepared)
        }
    }

    @Test fun combinedCategoryAndSearchMatchesPriorTwoPassUi() {
        val samples = places.mapIndexed { index, place ->
            place.copy(category = listOf("A", "B", "A", null, "B")[index])
        }
        for (sort in SavedPlaceListPolicy.Sort.entries) {
            val ordered = SavedPlaceListPolicy.ordered(samples, sort)
            for (query in listOf("", " ", "alpha", " ALPHA ", "東京", "jp", "台灣", "missing")) {
                val needle = query.trim()
                for (category in listOf(null, "A", "B", "unknown")) {
                    val previous = ordered.filter { place ->
                        needle.isEmpty() || listOfNotNull(place.name, place.city, place.countryName, place.countryCode)
                            .any { it.contains(needle, ignoreCase = true) }
                    }.filter { category == null || it.category == category }
                    val actual = SavedPlaceListPolicy.matching(ordered, query, category)
                    check(actual == previous)
                    check(actual.zip(previous).all { (left, right) -> left === right })
                }
            }
            check(SavedPlaceListPolicy.matching(ordered, " ", null) === ordered)
        }
    }

    @Test fun groupingUsesOnlyCountryCodeAndNoInferredMetadata() {
        val unknown = listOf(null, "", " ", "JPN", "1A", "日本", "ß").mapIndexed { index, code ->
            SavedPlace(index.toLong(), "Japan", Coordinate(0.0, 0.0), code, "Japan", "Tokyo")
        }
        check(SavedPlaceListPolicy.byCountry(unknown) == mapOf(null to unknown))
    }

    @Test fun emptyAndUnmatchedCollectionsStayEmpty() {
        check(SavedPlaceListPolicy.display(emptyList(), "").isEmpty())
        check(SavedPlaceListPolicy.display(places, "no such place").isEmpty())
        check(SavedPlaceListPolicy.byCountry(emptyList()).isEmpty())
    }

    @Test fun groupingAfterSearchKeepsOnlyMatchingEntries() {
        val displayed = SavedPlaceListPolicy.display(places, "alpha")
        val grouped = SavedPlaceListPolicy.byCountry(displayed)
        check(grouped.values.flatten().map { it.id } == listOf(3L, 2L))
        check(grouped.keys.toList() == listOf("JP", "TW"))
    }
}
