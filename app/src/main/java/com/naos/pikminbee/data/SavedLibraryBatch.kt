package com.naos.pikminbee.data

internal class SavedLibraryBatch(
    private val library: Library,
    ids: Collection<String>,
    private val change: Change,
) {
    enum class Library { PLACES, ROUTES }

    sealed interface Change {
        data class SetCategory(val name: String?) : Change
        data object Delete : Change
    }

    private val selected = ids.toSet()

    init {
        require(selected.size in 1..MAX_SELECTION && selected.size == ids.size) {
            "請選取 1 至 100 筆收藏"
        }
    }

    fun applyTo(current: SavedDataBackupCodec.Snapshot): SavedDataBackupCodec.Snapshot =
        when (library) {
            Library.PLACES -> current.copy(places = update(current.places, { it.id.toString() }) { place, category ->
                place.copy(category = category)
            })
            Library.ROUTES -> current.copy(routes = update(current.routes, SavedRoute::id) { route, category ->
                route.copy(category = category)
            })
        }

    private fun <T> update(
        items: List<T>,
        id: (T) -> String,
        setCategory: (T, String?) -> T,
    ): List<T> {
        check(items.count { id(it) in selected } == selected.size) {
            "有收藏已變更，請重新選取"
        }
        return when (change) {
            Change.Delete -> items.filterNot { id(it) in selected }
            is Change.SetCategory -> {
                val name = SavedCategory.normalize(change.name)
                items.map { if (id(it) in selected) setCategory(it, name) else it }
            }
        }
    }

    companion object {
        const val MAX_SELECTION = 100
    }
}
