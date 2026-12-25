package com.sunsetweather.core.data

import com.sunsetweather.core.model.GeocodingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AirportSearchTest {
    // The shipped dataset, so the tests also cover what the script put in it
    private val index = File("src/main/assets/airports.tsv").useLines { AirportIndex(it) }

    private fun codes(query: String) = index.search(query).map { it.iata }

    @Test
    fun findsByIataAndIcao() {
        assertEquals("KBP", codes("KBP").first())
        assertEquals("KBP", codes("ukbb").first())
        assertEquals("LHR", codes("EGLL").first())
    }

    @Test
    fun anExactCodeBeatsNamesThatStartWithIt() {
        // "San" starts hundreds of names; it is also San Diego's code
        assertEquals("SAN", codes("san").first())
    }

    @Test
    fun findsByNameAndCity() {
        assertEquals("KBP", codes("Boryspil").first())
        assertEquals("LHR", codes("heathrow").first())
        assertEquals("LHR", codes("london heat").first())
        assertTrue("ZRH" in codes("Zurich"))
    }

    @Test
    fun kyivFindsBothItsAirports() {
        assertTrue(codes("Kyiv").containsAll(listOf("IEV", "KBP")))
    }

    @Test
    fun largerAirportsComeFirstForACity() {
        assertTrue(codes("London").take(4).containsAll(listOf("LHR", "LGW")))
    }

    @Test
    fun oneLetterAndNonsenseFindNothing() {
        assertTrue(codes("K").isEmpty())
        assertTrue(codes("qqqqzzzz").isEmpty())
    }

    @Test
    fun cardNamesDropTheSuffix() {
        assertEquals("London Heathrow", shortAirportName("London Heathrow Airport"))
        assertEquals("Boryspil", shortAirportName("Boryspil International Airport"))
    }

    @Test
    fun exactCodesLeadTheMergedListAndCitiesPrecedeOtherAirports() {
        val city = GeocodingResult(1, "Lviv", "", "Ukraine", 0.0, 0.0, "Europe/Kyiv")
        val exact = AirportIndex.merge("lwo", listOf(city), index.search("lwo"))
        assertEquals("LWO", exact.first().iata)
        assertEquals("Lviv", exact[1].name)

        val byName = AirportIndex.merge("Lviv", listOf(city), index.search("Lviv"))
        assertEquals("", byName.first().iata)
        assertEquals("LWO", byName[1].iata)
    }

    @Test
    fun theGeocodersOwnAirportsGiveWayToTheLabelledOnes() {
        val duplicate = GeocodingResult(2, "Boryspil Airport", "", "Ukraine", 0.0, 0.0, "Europe/Kyiv")
        assertEquals(listOf("KBP"), AirportIndex.merge("KBP", listOf(duplicate), index.search("KBP")).map { it.iata })
        assertEquals(listOf(duplicate), AirportIndex.merge("qqqq", listOf(duplicate), emptyList()))
    }

    @Test
    fun anAirportSearchedByNameIsNotBuriedUnderCities() {
        val hamlets = (1L..6L).map { GeocodingResult(it, "Heathrow $it", "", "", 0.0, 0.0, "UTC") }
        val merged = AirportIndex.merge("heathrow", hamlets, index.search("heathrow"))
        assertEquals("LHR", merged[3].iata)
    }

    @Test
    fun airportsStillListWithoutCities() {
        assertEquals("KBP", AirportIndex.merge("KBP", emptyList(), index.search("KBP")).first().iata)
    }
}
