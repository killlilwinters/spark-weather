package com.sparkweather.core.data

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceNameTest {
    private fun here(name: String, lat: Double) =
        SavedLocation(DefaultLocations.MY_LOCATION_ID, name, latitude = lat, longitude = -0.12, isCurrentLocation = true)

    private val london = here("London", 51.50)

    @Test
    fun withoutANetworkThePlaceKeepsItsName() {
        assertEquals("London", here(DefaultLocations.UNNAMED, 51.52).orNamedAs(london).name)
        assertEquals(51.52, here(DefaultLocations.UNNAMED, 51.52).orNamedAs(london).latitude, 0.0)
    }

    @Test
    fun anotherPlaceDoesNotTakeTheOldName() {
        assertEquals(DefaultLocations.UNNAMED, here(DefaultLocations.UNNAMED, 52.0).orNamedAs(london).name)
        assertEquals("Watford", here("Watford", 51.52).orNamedAs(london).name)
        val inLosAngeles = DefaultLocations.losAngeles.copy(name = DefaultLocations.UNNAMED, latitude = 34.06)
        assertEquals(DefaultLocations.UNNAMED, inLosAngeles.orNamedAs(DefaultLocations.losAngeles).name)
    }
}
