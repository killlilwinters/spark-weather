package com.sunsetweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LocationListTest {
    private fun place(id: String, current: Boolean = false) =
        SavedLocation(id = id, name = id, latitude = 0.0, longitude = 0.0, isCurrentLocation = current)

    private val list = listOf(place("me", current = true), place("a"), place("b"), place("c"))
    private fun List<SavedLocation>.ids() = map { it.id }

    @Test
    fun movingRenumbersTheSortOrder() {
        val moved = LocationList.move(list, from = 3, to = 1)
        assertEquals(listOf("me", "c", "a", "b"), moved.ids())
        assertEquals(listOf(0, 1, 2, 3), moved.map { it.sortOrder })
    }

    @Test
    fun theCurrentLocationStaysFirst() {
        assertEquals(listOf("me", "b", "a", "c"), LocationList.move(list, from = 2, to = 0).ids())
        assertEquals(list, LocationList.move(list, from = 0, to = 2))
        assertEquals(list, LocationList.remove(list, "me"))
    }

    @Test
    fun movingPastTheEndStopsAtTheEnd() {
        assertEquals(listOf("me", "b", "c", "a"), LocationList.move(list, from = 1, to = 9).ids())
        assertEquals(list, LocationList.move(list, from = 7, to = 1))
    }

    @Test
    fun removingRenumbers() {
        val removed = LocationList.remove(list, "a")
        assertEquals(listOf("me", "b", "c"), removed.ids())
        assertEquals(listOf(0, 1, 2), removed.map { it.sortOrder })
    }

    @Test
    fun thePagerFollowsItsCity() {
        assertEquals(1, LocationList.pageAfterChange(list, LocationList.move(list, 3, 1), page = 3))
    }

    @Test
    fun aRemovedPageShowsItsNeighbour() {
        assertEquals(2, LocationList.pageAfterChange(list, LocationList.remove(list, "b"), page = 2))
        assertEquals(2, LocationList.pageAfterChange(list, LocationList.remove(list, "c"), page = 3))
        assertEquals(1, LocationList.pageAfterChange(list, LocationList.remove(list, "a"), page = 2))
    }
}
