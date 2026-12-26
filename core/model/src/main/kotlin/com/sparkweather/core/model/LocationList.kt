package com.sparkweather.core.model

/**
 * Editing rules for the saved list: the current location stays first and cannot be removed.
 * Results carry [SavedLocation.sortOrder] matching their position.
 *
 * A saved city that the phone is in has no card of its own: "My Location" stands for it, see [shown].
 * It keeps its place in the stored list, and its widgets, and is back as soon as the phone is elsewhere.
 */
object LocationList {
    /** The cards and pages of the stored list [all]. */
    fun shown(all: List<SavedLocation>): List<SavedLocation> {
        val here = all.firstOrNull { it.isCurrentLocation } ?: return all
        return all.filterNot { SamePlace.isIn(here, it) }
    }

    /** [here], where Android has no name for it, by the name of the saved city that it is in. */
    fun named(here: SavedLocation, all: List<SavedLocation>): SavedLocation {
        if (here.name != DefaultLocations.UNNAMED) return here
        val city = all.firstOrNull { SamePlace.isIn(here, it) } ?: return here
        return here.copy(name = city.name, admin1 = city.admin1, country = city.country)
    }

    /** The page among those [shown] that stands for the city [id], or -1. */
    fun pageOf(all: List<SavedLocation>, id: String?): Int {
        val shown = shown(all)
        val own = shown.indexOfFirst { it.id == id }
        if (own >= 0 || all.none { it.id == id }) return own
        return shown.indexOfFirst { it.isCurrentLocation }
    }

    /** The one of the [shown] cards that is [place] already, so that it need not be added. */
    fun find(shown: List<SavedLocation>, place: SavedLocation): SavedLocation? =
        shown.firstOrNull { SamePlace.isSameCity(it, place) } ?: shown.firstOrNull { SamePlace.isIn(it, place) }

    /**
     * [all] with [place] at its end. If it is there, but was taken for where the phone is, it stays
     * where it is and gets the details of [place], which tell the two apart.
     */
    fun add(all: List<SavedLocation>, place: SavedLocation): List<SavedLocation> {
        val stored = all.firstOrNull { SamePlace.isSameCity(it, place) }
            ?: return all + place.copy(sortOrder = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1)
        return all.map { if (it.id == stored.id) place.copy(id = it.id, sortOrder = it.sortOrder) else it }
    }

    /** The stored list after the user has changed the [shown] cards to [edited]: the others stay in their places. */
    fun afterEdit(all: List<SavedLocation>, edited: List<SavedLocation>): List<SavedLocation> {
        val removed = shown(all).mapTo(HashSet()) { it.id } - edited.mapTo(HashSet()) { it.id }
        return numbered(inOrder(all.filterNot { it.id in removed }, edited))
    }

    /** [list] with those of its entries that are in [order] in that order. All others keep their places. */
    fun inOrder(list: List<SavedLocation>, order: List<SavedLocation>): List<SavedLocation> {
        val byId = list.associateBy { it.id }
        val sorted = order.mapNotNull { byId[it.id] }
        val ids = sorted.mapTo(HashSet()) { it.id }
        val next = sorted.iterator()
        return list.map { if (it.id in ids) next.next() else it }
    }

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
