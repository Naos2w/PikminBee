package com.naos.pikminbee.data

import java.util.Locale
import kotlin.random.Random
import org.junit.Test

class SavedLibraryNameOrderTest {
    private data class Entry(val id: Int, val name: String)

    @Test fun normalizedKeysAreComputedOnceAndOrderingIsEquivalent() {
        val names = listOf("ALPHA", "alpha", "東京", "台北", "İ", "i", "ß", "Zulu", "  beta")
        val entries = List(500) { Entry(it, names[it % names.size]) }.shuffled(Random(160))
        var oldCalls = 0
        val original = entries.sortedBy {
            oldCalls++
            it.name.lowercase(Locale.ROOT)
        }
        var newCalls = 0
        val optimized = savedLibraryNameOrder(entries) {
            newCalls++
            it.name
        }
        check(optimized.zip(original).all { (actual, expected) -> actual === expected })
        check(optimized.size == original.size)
        check(newCalls == entries.size)
        check(oldCalls > newCalls)
        println("500-entry normalized name key calls: before=$oldCalls after=$newCalls")
    }

    @Test fun zeroAndSingleItemDoNotNormalize() {
        check(savedLibraryNameOrder(emptyList<Entry>()) { error("unused") }.isEmpty())
        val single = Entry(1, "Tokyo")
        check(savedLibraryNameOrder(listOf(single)) { error("unused") }.single() === single)
    }
}
