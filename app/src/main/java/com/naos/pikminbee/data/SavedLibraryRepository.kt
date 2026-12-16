package com.naos.pikminbee.data

import android.content.SharedPreferences
import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkMode
import kotlinx.coroutines.flow.MutableStateFlow

/** Saved routes are a distinct library from the currently edited map draft. */
object SavedRouteState {
    val routes = MutableStateFlow<List<SavedRoute>>(emptyList())
    private var initialized = false

    @Synchronized internal fun initialize(read: () -> List<SavedRoute>) {
        if (initialized) return
        routes.value = read()
        initialized = true
    }
}

/** Shared lock for phone and paired Web edits to the same saved-place JSON blob. */
private object SavedPlacesLock

internal object SavedPlaceState {
    val places = MutableStateFlow<List<SavedPlace>>(emptyList())
    private var initialized = false

    fun initialize(read: () -> List<SavedPlace>) = synchronized(SavedPlacesLock) {
        if (!initialized) {
            places.value = read()
            initialized = true
        }
    }
}

/** Owns saved-library writes shared by the phone and paired browser. */
internal class SavedLibraryRepository(private val prefs: SharedPreferences) {
    init {
        SavedRouteState.initialize(::readSavedRoutes)
        SavedPlaceState.initialize(::places)
    }

    fun places(): List<SavedPlace> = runCatching {
        SavedPlacePreferencesCodec.decode(prefs.getString("places", "[]"))
    }.getOrDefault(emptyList())

    fun addPlace(
        name: String, coordinate: Coordinate,
        countryCode: String? = null, countryName: String? = null,
        city: String? = null, timeZoneId: String? = null,
    ) = synchronized(SavedPlacesLock) {
        val list = places()
        val saved = SavedPlaceEditPolicy.create(
            list, System.currentTimeMillis(), name, coordinate,
            countryCode, countryName, city, timeZoneId,
        )
        savePlaces(list + saved)
    }

    fun removePlace(id: Long): Unit = synchronized(SavedPlacesLock) {
        val current = places()
        val next = SavedPlaceEditPolicy.remove(current, id)
        if (next !== current) savePlaces(next)
    }

    /** Manual names are user-owned; renaming never invokes geocoding or alters metadata. */
    fun renamePlace(id: Long, name: String): Boolean = synchronized(SavedPlacesLock) {
        val trimmed = SavedPlaceEditPolicy.renameName(name) ?: return@synchronized false
        val current = places()
        val next = SavedPlaceEditPolicy.rename(current, id, trimmed) ?: return@synchronized false
        if (next !== current) savePlaces(next)
        true
    }

    /** A late network reply may update only metadata for exactly the original saved ID/point.
     *  It must not resurrect a deleted place or overwrite a renamed place. */
    fun enrichSavedPlace(id: Long, expected: Coordinate, details: PlaceSuggestion): Boolean =
        synchronized(SavedPlacesLock) {
            val next = SavedPlaceEditPolicy.enrich(places(), id, expected, details)
                ?: return@synchronized false
            savePlaces(next)
            true
        }

    /**
     * Capture both persisted libraries under their existing in-process writer
     * locks, in a fixed order (places then routes). Fail closed on damaged
     * records or an out-of-sync route cache; this is not a disk durability check.
     */
    internal fun savedLibrarySnapshot(): SavedDataBackupCodec.Snapshot =
        synchronized(SavedPlacesLock) {
            synchronized(SavedRouteState) {
                val snapshot = SavedLibrarySnapshotReader.read(
                    prefs.getString("places", null),
                    prefs.getString("saved_routes", null),
                )
                check(snapshot.routes == SavedRouteState.routes.value) {
                    "Saved route storage and cache differ"
                }
                snapshot
            }
        }

    internal fun restoreSavedLibrary(plan: SavedLibraryRestorePlan): Boolean =
        updateSavedLibrary(plan::candidateIfCurrent)

    internal fun editSavedLibrary(batch: SavedLibraryBatch): Boolean =
        updateSavedLibrary(batch::applyTo)

    private fun updateSavedLibrary(
        change: (SavedDataBackupCodec.Snapshot) -> SavedDataBackupCodec.Snapshot,
    ): Boolean = synchronized(SavedPlacesLock) {
        synchronized(SavedRouteState) routeLock@{
            val before = savedLibrarySnapshot()
            val after = change(before)
            if (before == after) return@routeLock false
            val previousPlaces = prefs.getString("places", null)
            val previousRoutes = prefs.getString("saved_routes", null)
            val places = if (before.places != after.places) SavedPlacePreferencesCodec.encode(after.places) else previousPlaces
            val routes = if (before.routes != after.routes) SavedRoutePreferencesCodec.encode(after.routes) else previousRoutes
            require(SavedLibrarySnapshotReader.read(places, routes) == after) {
                "收藏資料無法完整儲存"
            }
            val edit = prefs.edit()
            val rollback = prefs.edit()
            if (before.places != after.places) {
                rollback.putString("places", previousPlaces)
                edit.putString("places", places)
            }
            if (before.routes != after.routes) {
                rollback.putString("saved_routes", previousRoutes)
                edit.putString("saved_routes", routes)
            }
            if (!edit.commit()) {
                // SharedPreferences updates its in-memory values even if the disk write fails.
                rollback.commit()
                error("無法寫入收藏，請確認儲存空間後重試")
            }
            SavedPlaceState.places.value = after.places
            SavedRouteState.routes.value = after.routes
            true
        }
    }

    fun savedRoutes(): List<SavedRoute> = SavedRouteState.routes.value

    fun addSavedRoute(
        name: String, mode: WalkMode, stops: List<Coordinate>,
        origin: Coordinate? = null, loop: Boolean = false,
    ): SavedRoute =
        synchronized(SavedRouteState) {
            val current = SavedRouteState.routes.value
            require(current.size < 100) { "最多可收藏 100 條路線，請先刪除不需要的路線" }
            val route = SavedRoute.create(name, mode, stops, origin, loop)
            val next = listOf(route) + current
            persistSavedRoutes(next)
            SavedRouteState.routes.value = next
            route
        }

    fun deleteSavedRoute(id: String): Boolean = synchronized(SavedRouteState) {
        val current = SavedRouteState.routes.value
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return@synchronized false
        persistSavedRoutes(next)
        SavedRouteState.routes.value = next
        true
    }

    fun renameSavedRoute(id: String, newName: String): Boolean = synchronized(SavedRouteState) {
        val current = SavedRouteState.routes.value
        val next = SavedRouteEditPolicy.rename(current, id, newName) ?: return@synchronized false
        if (next === current) return@synchronized true
        persistSavedRoutes(next)
        SavedRouteState.routes.value = next
        true
    }

    private fun readSavedRoutes(): List<SavedRoute> = runCatching {
        SavedRoutePreferencesCodec.decode(prefs.getString("saved_routes", "[]"))
    }.getOrDefault(emptyList())

    private fun persistSavedRoutes(routes: List<SavedRoute>) {
        check(prefs.edit().putString("saved_routes", SavedRoutePreferencesCodec.encode(routes)).commit()) {
            "無法寫入收藏路線，資料未儲存"
        }
    }

    private fun savePlaces(places: List<SavedPlace>) {
        prefs.edit().putString("places", SavedPlacePreferencesCodec.encode(places)).apply()
        SavedPlaceState.places.value = places
    }
}
