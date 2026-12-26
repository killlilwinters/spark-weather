package com.sparkweather.app

import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DefaultLocations
import org.junit.Assert.assertEquals
import org.junit.Test

class StartStateTest {
    private val start = StartState(DefaultLocations.initialList(), emptyMap(), AppPreferences())

    @Test
    fun withoutAWidgetTheFirstPageOpens() {
        assertEquals(0, start.pageOf(null))
    }

    @Test
    fun aWidgetOpensItsCity() {
        assertEquals(2, start.pageOf(DefaultLocations.tokyo.id))
    }

    @Test
    fun aWidgetOfARemovedCityOpensTheFirstPage() {
        assertEquals(0, start.pageOf("removed"))
    }

    @Test
    fun aWidgetOfTheCityThePhoneIsInOpensMyLocation() {
        val here = DefaultLocations.losAngeles.copy(name = "Kyiv", latitude = 50.44, longitude = 30.51)
        val start = StartState(listOf(here) + DefaultLocations.initialList().drop(1), emptyMap(), AppPreferences())
        assertEquals(0, start.pageOf(DefaultLocations.kyiv.id))
        // The pages behind it have moved up
        assertEquals(1, start.pageOf(DefaultLocations.tokyo.id))
    }
}
