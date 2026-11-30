package com.naos.pikminbee.data

import com.naos.pikminbee.domain.Coordinate
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedLibraryInitializationTest {
    @get:Rule val folder = TemporaryFolder()
    private val place = SavedPlace(1L, "Fixture", Coordinate(0.0, 0.0))
    private val baseline = SavedDataBackupCodec.Snapshot(listOf(place), emptyList())
    private fun target() = File(folder.root, "library.bin")

    @Test fun invalidInitialSnapshotDoesNotPublishOrLeaveTemporaryFile() {
        val file = target()
        val store = SavedLibraryFileStore(file) { _, _ -> fail("Unexpected replacement") }
        val invalid = baseline.copy(places = listOf(place, place))
        assertThrows(IllegalArgumentException::class.java) { store.initialize(invalid) }
        assertFalse(file.exists())
        assertTrue(folder.root.list()!!.isEmpty())
        SavedLibraryFileStore(file).initialize(baseline)
        assertEquals(baseline, SavedLibraryFileStore(file).read())
    }

    @Test fun unrepresentableInitialSnapshotDoesNotPublishAndCanBeRetried() {
        val file = target()
        val route = SavedRoute("fixture", "Fixture", com.naos.pikminbee.domain.WalkMode.ROUTE,
            listOf(place.coordinate), 1L, origin = Coordinate(1.0, 1.0), loop = true)
        val store = SavedLibraryFileStore(file) { _, _ -> fail("Unexpected replacement") }
        assertThrows(IllegalArgumentException::class.java) {
            store.initialize(baseline.copy(routes = listOf(route)))
        }
        assertFalse(file.exists())
        assertTrue(folder.root.list()!!.isEmpty())
        val compatible = baseline.copy(routes = listOf(route.copy(origin = null, loop = false)))
        SavedLibraryFileStore(file).initialize(compatible)
        assertEquals(compatible, SavedLibraryFileStore(file).read())
    }

    @Test fun failedInitialReplacementCanBeRetriedWithoutPartialLibrary() {
        val file = target()
        val store = SavedLibraryFileStore(file) { source, _ ->
            assertEquals(baseline, SavedDataBackupCodec.decode(source.readBytes()))
            throw IOException("Injected initial replacement failure")
        }
        assertThrows(IOException::class.java) { store.initialize(baseline) }
        assertFalse(file.exists())
        assertTrue(folder.root.list()!!.isEmpty())
        SavedLibraryFileStore(file).initialize(baseline)
        assertEquals(baseline, SavedLibraryFileStore(file).read())
    }

    @Test fun secondInitializationCannotOverwriteExistingValidLibrary() {
        val file = target()
        SavedLibraryFileStore(file).initialize(baseline)
        val before = file.readBytes()
        val store = SavedLibraryFileStore(file) { _, _ -> fail("Unexpected replacement") }
        val other = baseline.copy(places = listOf(place.copy(id = 2L)))
        assertThrows(IllegalStateException::class.java) { store.initialize(other) }
        assertArrayEquals(before, file.readBytes())
        assertEquals(baseline, store.read())
    }

    @Test fun orphanTemporaryFileIsNeverReadAsCommittedLibrary() {
        val file = target()
        val orphan = File(folder.root, ".library-orphan.tmp")
        orphan.writeBytes(SavedDataBackupCodec.encode(baseline))
        val store = SavedLibraryFileStore(file)
        assertThrows(IOException::class.java) { store.read() }
        assertFalse(file.exists())
        val other = baseline.copy(places = listOf(place.copy(id = 2L)))
        store.initialize(other)
        assertEquals(other, store.read())
        assertEquals(baseline, SavedDataBackupCodec.decode(orphan.readBytes()))
    }
}
