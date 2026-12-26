package com.sparkweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamePlaceTest {
    private fun here(name: String, lat: Double, lon: Double) =
        SavedLocation(DefaultLocations.MY_LOCATION_ID, name, latitude = lat, longitude = lon, isCurrentLocation = true)

    private fun city(id: Long, name: String, lat: Double, lon: Double, population: Int = 0) =
        GeocodingResult(id, name, "", "", lat, lon, "UTC", population = population).toLocation()

    private val losAngeles = city(5368361, "Los Angeles", 34.05223, -118.24368, 3_820_914)
    private val santaMonica = city(5393212, "Santa Monica", 34.01949, -118.49138, 93_220)
    private val london = city(2643743, "London", 51.50853, -0.12574, 8_961_989)
    private val tokyo = city(1850147, "Tokyo", 35.6895, 139.69171, 9_733_276)
    private val village = city(1, "Ashford", 51.0, 0.5, 900)

    @Test
    fun aBigCityReachesToItsFarCorners() {
        assertTrue(SamePlace.isIn(here("Los Angeles", 34.05, -118.25), losAngeles))
        // Chatsworth, 39 km out, and San Pedro, 35 km the other way
        assertTrue(SamePlace.isIn(here("Los Angeles", 34.257, -118.601), losAngeles))
        assertTrue(SamePlace.isIn(here("Los Angeles", 33.736, -118.292), losAngeles))
    }

    @Test
    fun aSuburbWithItsOwnNameIsAnotherPlace() {
        assertFalse(SamePlace.isIn(here("Los Angeles", 34.02, -118.48), santaMonica))
        assertFalse(SamePlace.isIn(here("Santa Monica", 34.02, -118.49), losAngeles))
        // Even in the middle of the city it lies in
        assertFalse(SamePlace.isIn(here("Los Angeles", 34.05, -118.25), city(2, "Chinatown", 34.062, -118.238, 20_000)))
    }

    @Test
    fun aSmallTownIsLeftSooner() {
        assertTrue(SamePlace.isIn(here("Ashford", 51.03, 0.53), village))
        // The next village of that name, 20 km away
        assertFalse(SamePlace.isIn(here("Ashford", 51.18, 0.5), village))
    }

    @Test
    fun citiesThatShareANameAreApart() {
        assertFalse(SamePlace.isIn(here("London", 42.98, -81.23), london))
        assertFalse(SamePlace.isSameCity(london, city(6058560, "London", 42.98339, -81.23304, 422_324)))
    }

    @Test
    fun accentsAndTheWordForCityMakeNoDifference() {
        assertTrue(SamePlace.isIn(here("São Paulo", -23.55, -46.63), city(3, "Sao Paulo", -23.5475, -46.63611, 12_400_232)))
        assertTrue(SamePlace.isIn(here("北京市", 39.99, 116.31), city(1816670, "北京", 39.9075, 116.39723, 18_960_744)))
        assertTrue(SamePlace.isIn(here("서울특별시", 37.51, 127.05), city(4, "서울", 37.566, 126.9784, 10_349_312)))
    }

    @Test
    fun namesInDifferentScriptsLeaveOnlyAShortDistance() {
        assertTrue(SamePlace.isIn(here("東京", 35.69, 139.70), tokyo))
        assertFalse(SamePlace.isIn(here("東京", 35.69, 139.80), tokyo))
        // Android has no name for the phone's place
        assertTrue(SamePlace.isIn(here(DefaultLocations.UNNAMED, 51.51, -0.13), london))
        assertFalse(SamePlace.isIn(here(DefaultLocations.UNNAMED, 51.60, -0.13), london))
    }

    @Test
    fun aPlaceSavedByAnOlderVersionCountsAsBig() {
        assertTrue(SamePlace.isIn(here("Los Angeles", 34.257, -118.601), losAngeles.copy(population = null)))
    }

    @Test
    fun anAirportIsNeverTheCityAroundIt() {
        val airport = GeocodingResult(0, "London", "", "", 51.47, -0.4543, "", iata = "LHR").toLocation()
        assertFalse(SamePlace.isIn(here("London", 51.47, -0.45), airport))
        assertFalse(SamePlace.isSameCity(airport, london))
        assertTrue(SamePlace.isSameCity(airport, airport.copy(name = "London Heathrow")))
    }

    @Test
    fun thePlaceholderIsNotWhereThePhoneIs() {
        assertFalse(DefaultLocations.losAngeles.isLocated)
        assertFalse(SamePlace.isIn(DefaultLocations.losAngeles, losAngeles))
        assertTrue(DefaultLocations.kyiv.isLocated)
    }

    @Test
    fun theCitiesOfTheFirstListAreFoundInAnyLanguage() {
        assertTrue(SamePlace.isSameCity(DefaultLocations.tokyo, tokyo.copy(name = "東京")))
        assertTrue(SamePlace.isSameCity(DefaultLocations.kyiv, city(703448, "Київ", 50.45466, 30.5238, 2_952_301)))
        assertTrue(SamePlace.isSameCity(DefaultLocations.reykjavik, city(3413829, "Reykjavík", 64.13548, -21.89541, 118_918)))
    }

    // What both rules are for: the order in which things happen

    private val me = here("Los Angeles", 34.10, -118.33)
    private val kyiv = DefaultLocations.kyiv
    private fun List<SavedLocation>.ids() = map { it.id }

    @Test
    fun theCityOneIsInIsNotAddedButFound() {
        assertEquals(me, LocationList.find(LocationList.shown(listOf(me, kyiv)), losAngeles))
        assertNull(LocationList.find(listOf(me, kyiv), santaMonica))
    }

    @Test
    fun aCityOfTheListIsFoundUnderItsNewName() {
        assertEquals(tokyo, LocationList.find(listOf(me, tokyo), tokyo.copy(name = "東京")))
        assertEquals(kyiv, LocationList.find(listOf(me, kyiv), city(703448, "Київ", 50.45466, 30.5238)))
    }

    @Test
    fun aSavedCityStandsBehindMyLocationWhileThePhoneIsThere() {
        val stored = listOf(here("Tokyo", 35.68, 139.75), losAngeles, tokyo, london)
        assertEquals(listOf(stored[0], losAngeles, london), LocationList.shown(stored))
        // Gone home: it is back where it was
        val home = listOf(me) + stored.drop(1)
        assertEquals(listOf(me, tokyo, london), LocationList.shown(home))
    }

    @Test
    fun theLocationAllowedLaterTakesTheCityIn() {
        val before = listOf(DefaultLocations.losAngeles, losAngeles, london)
        assertEquals(before, LocationList.shown(before))
        assertEquals(listOf(me, london), LocationList.shown(listOf(me, losAngeles, london)))
    }

    @Test
    fun aPlaceWithoutANameTakesThatOfItsCity() {
        val unnamed = here(DefaultLocations.UNNAMED, 51.51, -0.13)
        val named = LocationList.named(unnamed, listOf(unnamed, tokyo, london))
        assertEquals(unnamed.copy(name = "London"), named)
        assertEquals(listOf(named, tokyo), LocationList.shown(listOf(named, tokyo, london)))
        assertEquals(unnamed, LocationList.named(unnamed, listOf(unnamed, tokyo)))
        assertEquals(me, LocationList.named(me, listOf(me, losAngeles)))
    }

    @Test
    fun aHiddenCityLeadsToMyLocation() {
        val stored = listOf(me, london, losAngeles, tokyo)
        assertEquals(0, LocationList.pageOf(stored, losAngeles.id))
        assertEquals(2, LocationList.pageOf(stored, tokyo.id))
        assertEquals(-1, LocationList.pageOf(stored, "removed"))
        assertEquals(-1, LocationList.pageOf(stored, null))
    }

    @Test
    fun editingNeverTouchesTheHiddenCity() {
        val stored = listOf(me, london, losAngeles, tokyo)
        val shown = LocationList.shown(stored)
        val moved = LocationList.afterEdit(stored, LocationList.move(shown, from = 2, to = 1))
        assertEquals(listOf(me.id, tokyo.id, losAngeles.id, london.id), moved.ids())
        assertEquals(listOf(0, 1, 2, 3), moved.map { it.sortOrder })
        val removed = LocationList.afterEdit(stored, LocationList.remove(shown, london.id))
        assertEquals(listOf(me.id, losAngeles.id, tokyo.id), removed.ids())
    }

    @Test
    fun anOrderFromBeforeAChangeLosesNoCity() {
        // While a card was dragged the phone left Los Angeles, whose card came back
        val now = listOf(me, london, losAngeles, tokyo)
        assertEquals(listOf(me, tokyo, losAngeles, london), LocationList.inOrder(now, listOf(me, tokyo, london)))
        // And the other way round
        assertEquals(listOf(me, tokyo, london), LocationList.inOrder(listOf(me, london, tokyo), listOf(me, tokyo, losAngeles, london)))
    }

    @Test
    fun aNewCityGoesToTheEnd() {
        val stored = LocationList.move(listOf(me, losAngeles, london), 1, 2)
        val added = LocationList.add(stored, tokyo)
        assertEquals(listOf(me.id, london.id, losAngeles.id, tokyo.id), added.ids())
        assertEquals(3, added.last().sortOrder)
    }

    @Test
    fun aVillageTakenForTheOneNearbyIsBackOnceItIsSearchedFor() {
        // Saved by an older version, so nothing says how small it is
        val stored = listOf(here("Ashford", 51.18, 0.5), village.copy(population = null, sortOrder = 1), london.copy(sortOrder = 2))
        assertEquals(1, LocationList.shown(stored).indexOfFirst { it.id == london.id })
        assertNull(LocationList.find(LocationList.shown(stored), village))
        val added = LocationList.add(stored, village)
        assertEquals(stored.ids(), added.ids())
        assertEquals(stored.map { it.sortOrder }, added.map { it.sortOrder })
        assertEquals(added, LocationList.shown(added))
    }
}
