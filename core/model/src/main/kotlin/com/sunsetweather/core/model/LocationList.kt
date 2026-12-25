package com.sunsetweather.core.model

/**
 * Editing rules for the saved list: the current location stays first and cannot be removed.
 * Results carry [SavedLocation.sortOrder] matching their position.
 */
object LocationList {
    /** Moves the entry at [from] to [to]; neither end may displace the current location. */
    fun move(list: List<SavedLocation>, from: Int, to: Int): List<SavedLocation> {
        val first = list.indexOfFirst { !it.isCurrentLocation }
        if (first < 0 || from !in first..list.lastIndex) return list
        val target = to.coerceIn(first, list.lastIndex)
        if (target == from) return list
        val moved = list.toMutableList()
        moved.add(target, moved.removeAt(from))
        return numbered(moved)
    }

    fun remove(list: List<SavedLocation>, id: String): List<SavedLocation> {
        if (list.none { it.id == id && !it.isCurrentLocation }) return list
        return numbered(list.filterNot { it.id == id })
    }

    /**
     * The page to show after [old] became [new] while [page] was open: the same city wherever it
     * went, or, if it was removed, whatever took its position.
     */
    fun pageAfterChange(old: List<SavedLocation>, new: List<SavedLocation>, page: Int): Int {
        val id = old.getOrNull(page)?.id
        val moved = new.indexOfFirst { it.id == id }
        return if (moved >= 0) moved else page.coerceIn(0, new.lastIndex.coerceAtLeast(0))
    }

    private fun numbered(list: List<SavedLocation>): List<SavedLocation> =
        list.mapIndexed { index, location -> location.copy(sortOrder = index) }
}
