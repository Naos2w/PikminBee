package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import org.junit.Test

class SavedPlaceEditPolicyTest {
    private val point = Coordinate(0.0, 0.0)
    private val another = Coordinate(1.0, 1.0)
    private val first = SavedPlace(10, "自訂名稱", point, "TW", "Taiwan", "City", "Asia/Taipei", 8)
    private val second = SavedPlace(11, "Other", another)

    @Test fun createSkipsTimestampCollisionsAndPreservesNormalization() {
        val created = SavedPlaceEditPolicy.create(
            listOf(first, second), 10, "  New  ", point, "jp", "x".repeat(110), "y".repeat(110), "Asia/Tokyo",
        )
        check(created.id == 12L && created.createdAtMillis == 12L)
        check(created.name == "New" && created.coordinate == point)
        check(created.countryCode == "JP" && created.countryName?.length == 100 && created.city?.length == 100)
        check(created.timeZoneId == "Asia/Tokyo")
    }

    @Test fun createKeepsFallbackAndRejectsInvalidZone() {
        val created = SavedPlaceEditPolicy.create(emptyList(), 20, "  ", point, "ABC", null, null, "not/a-zone")
        check(created.name == "收藏地點" && created.countryCode == null && created.timeZoneId == null)
        val longName = SavedPlaceEditPolicy.create(emptyList(), 20, "a".repeat(81), point, null, null, null, null)
        check(longName.name.length == 80)
    }

    @Test fun renamePreservesOrderAndAllOtherFields() {
        val original = mutableListOf(first, second)
        val result = SavedPlaceEditPolicy.rename(original, first.id, "  公園  ")
        check(result == listOf(first.copy(name = "公園"), second))
        check(result?.get(1) === second && original == listOf(first, second))
    }

    @Test fun renameRejectsInvalidNameAndMissingId() {
        check(SavedPlaceEditPolicy.rename(listOf(first), first.id, "  ") == null)
        check(SavedPlaceEditPolicy.rename(listOf(first), first.id, "x".repeat(81)) == null)
        check(SavedPlaceEditPolicy.rename(listOf(first), 999, "New") == null)
        check(SavedPlaceEditPolicy.rename(listOf(first), first.id, first.name) == listOf(first))
    }

    @Test fun unchangedRenameReturnsOriginalList() {
        val original = listOf(first, second)
        check(SavedPlaceEditPolicy.rename(original, first.id, "  ${first.name}  ") === original)
    }

    @Test fun duplicateLegacyIdsStillRenameEveryMatchingRecord() {
        val duplicate = first.copy(name = "Old", coordinate = another)
        val original = listOf(first, second, duplicate)
        val result = SavedPlaceEditPolicy.rename(original, first.id, first.name)
        check(result == listOf(first, second, duplicate.copy(name = first.name)))
        check(result !== original)
    }

    @Test fun removingMissingIdReturnsOriginalListAndExistingIdPreservesOtherRecords() {
        val original = listOf(first, second)
        check(SavedPlaceEditPolicy.remove(original, 999) === original)
        val remaining = SavedPlaceEditPolicy.remove(original, first.id)
        check(remaining == listOf(second) && remaining.single() === second)
        check(SavedPlaceEditPolicy.remove(remaining, first.id) === remaining)
        check(original == listOf(first, second))
    }

    @Test fun lateMetadataReplyKeepsManualNameAndOtherRecords() {
        val manual = first.copy(countryName = null, city = null)
        val suggestion = PlaceSuggestion("Network name", "JP", "Japan", "New city", "Asia/Tokyo")
        val result = SavedPlaceEditPolicy.enrich(listOf(manual, second), manual.id, point, suggestion)
        check(result == listOf(manual.copy(countryName = "Japan", city = "New city"), second))
        check(result?.get(1) === second)
    }

    @Test fun duplicateLegacyIdAtAnotherPointIsNotOverwrittenByMetadataReply() {
        val target = first.copy(city = null)
        val duplicate = first.copy(name = "Other point", coordinate = another, createdAtMillis = 99)
        val result = SavedPlaceEditPolicy.enrich(
            listOf(duplicate, target, second), target.id, point,
            PlaceSuggestion("Network name", "JP", "Japan", "New city", "Asia/Tokyo"),
        )
        check(result == listOf(duplicate, target.copy(city = "New city"), second))
        check(result?.get(0) === duplicate)
    }

    @Test fun duplicateLegacyIdAtSamePointPreservesEachRecordsOwnFields() {
        val duplicate = first.copy(name = "Other name", city = null, createdAtMillis = 99)
        val result = SavedPlaceEditPolicy.enrich(
            listOf(first, duplicate), first.id, point,
            PlaceSuggestion("Network name", "JP", "Japan", "New city", "Asia/Tokyo"),
        )
        check(result == listOf(first, duplicate.copy(city = "New city")))
    }

    @Test fun lateMetadataReplyCannotResurrectOrAlterAnotherPoint() {
        val suggestion = PlaceSuggestion("Network name", "JP")
        check(SavedPlaceEditPolicy.enrich(listOf(second), first.id, point, suggestion) == null)
        check(SavedPlaceEditPolicy.enrich(listOf(first), first.id, another, suggestion) == null)
        check(SavedPlaceEditPolicy.enrich(listOf(first), first.id, point, suggestion) == null)
    }
}
