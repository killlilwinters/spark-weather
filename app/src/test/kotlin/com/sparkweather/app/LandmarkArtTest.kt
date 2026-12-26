package com.sparkweather.app

import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherCondition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class LandmarkArtTest {
    private val skylines = Landmark.entries.map { CitySkyline(it) } + listOf(CitySkyline(null, 42), CitySkyline(null, 43))

    @Test
    fun offByDefaultWithCustomArtNearKnownCityCentres() {
        assertFalse(AppPreferences().cityLandmarks)
        assertEquals(Landmark.TOKYO_TOWER, Landmark.near(35.68, 139.76))
        assertEquals(Landmark.EIFFEL_TOWER, Landmark.near(48.85, 2.34))
        assertEquals(Landmark.ELIZABETH_TOWER, Landmark.near(51.50, -0.12))
        assertEquals(Landmark.EMPIRE_STATE, Landmark.near(40.73, -73.99))
        assertEquals(Landmark.GRIFFITH_OBSERVATORY, Landmark.near(34.05, -118.24))
        assertEquals(Landmark.VARNA_CATHEDRAL, Landmark.near(43.20, 27.91))
        assertEquals(Landmark.SAINT_SOPHIA, Landmark.near(50.45, 30.52))
        assertEquals(Landmark.HALLGRIMSKIRKJA, Landmark.near(64.14, -21.90))
        assertNull(Landmark.near(48.80, 2.13)) // Versailles, not Paris
        assertNull(Landmark.near(0.0, 0.0))
    }

    @Test
    fun otherCitiesGetStableIllustrationsRegardlessOfLanguage() {
        val city = SavedLocation("geo_2950159", "Berlin", latitude = 52.52, longitude = 13.41)
        fun image(place: SavedLocation): IntArray {
            val skyline = checkNotNull(place.skyline())
            assertNull(skyline.landmark)
            return LandmarkArt.raster(skyline, LandmarkLight.DAY, false, 144, 40)
        }
        val berlin = image(city)
        assertTrue(berlin.take(144 * 16).any { it != 0 })
        assertArrayEquals(berlin, image(city.copy(name = "Берлін", sortOrder = 2)))
        assertFalse(berlin.contentEquals(image(SavedLocation("geo_3117735", "Madrid", latitude = 40.42, longitude = -3.70))))
        val current = city.copy(id = "current", isCurrentLocation = true)
        assertArrayEquals(image(current), image(current.copy(latitude = 52.521, longitude = 13.411)))
        assertNull(city.copy(airportCode = "BER").skyline())
        assertNull(city.copy(latitude = Double.NaN).skyline())
    }

    @Test
    fun generatedStreetsFitAtBothEdgesForDifferentSeeds() {
        for (seed in (-64..64).toList() + listOf(Int.MIN_VALUE, Int.MAX_VALUE)) {
            val skyline = CitySkyline(null, seed)
            for (morning in listOf(false, true)) {
                val art = LandmarkArt.raster(skyline, LandmarkLight.NIGHT, morning, 86, 24, LandmarkWeather.SNOW)
                assertTrue(art.any { it != 0 })
                assertTrue((0 until 24).all { art[it * 86] == 0 && art[it * 86 + 85] == 0 })
            }
        }
    }

    @Test
    fun fitsExistingSpaceOrLeavesItEmpty() {
        for (cell in 2..8) {
            assertNull(landmarkSize(900, 23 * cell, cell))
            assertNull(landmarkSize(50, 340, cell))
            val size = checkNotNull(landmarkSize(912, 230, cell))
            assertTrue(size.width * cell <= 912)
            assertTrue(size.height * cell <= 230)
            assertEquals(3.6f, size.width.toFloat() / size.height, 0.03f)
        }
    }

    @Test
    fun spiresSurviveCoarseCellsOnBothSidesOfTheSky() {
        for (rows in 24..41) for (morning in listOf(false, true)) {
            val width = (3.6f * rows).roundToInt()
            val image = LandmarkArt.raster(CitySkyline(Landmark.TOKYO_TOWER), LandmarkLight.DAY, morning, width, rows)
            val mast = image.take(width).indexOfFirst { it != 0 }
            assertTrue(if (morning) mast in width / 2 until width else mast in 0 until width / 2)
            for (row in 0 until rows / 4) assertTrue(image[row * width + mast] != 0)
        }
    }

    @Test
    fun fogSoftensDistantRoofsMoreThanRainAndLeavesTheSkyClear() {
        val fog = WeatherCondition.FOG.landmarkWeather()
        val rain = WeatherCondition.HEAVY_RAIN.landmarkWeather()
        assertEquals(rain, WeatherCondition.THUNDERSTORM.landmarkWeather())
        fun opacity(weather: LandmarkWeather, depth: Int) = weather.through(10, 25, -1, depth) ushr 24
        assertTrue(opacity(fog, 3) < opacity(fog, 0))
        assertTrue(opacity(fog, 3) < opacity(rain, 3))
        assertTrue(opacity(rain, 3) < opacity(LandmarkWeather.CLEAR, 3))
        for (city in skylines) {
            fun art(weather: LandmarkWeather) = LandmarkArt.raster(city, LandmarkLight.NIGHT, true, 144, 40, weather)
            val clear = art(LandmarkWeather.CLEAR)
            val misty = art(fog)
            assertTrue(clear.indices.all { (misty[it] ushr 24) <= (clear[it] ushr 24) })
        }
    }

    @Test
    fun snowSettlesOnSurfacesNotOnEmptySkyOrMasts() {
        for (city in skylines) {
            fun art(condition: WeatherCondition) = LandmarkArt.raster(city, LandmarkLight.DAY, false, 144, 40, condition.landmarkWeather())
            val clear = art(WeatherCondition.CLEAR_DAY)
            val snowy = art(WeatherCondition.SNOW)
            assertTrue(clear.indices.any { clear[it] != snowy[it] })
            assertTrue(clear.indices.all { clear[it] != 0 || snowy[it] == 0 })
            assertTrue((0 until 144 * 3).all { clear[it] == snowy[it] })
        }
    }

    @Test
    fun changesLightWithoutMovingTheBuildings() {
        assertEquals(LandmarkLight.DAY, LandmarkLight.at(35f))
        assertEquals(LandmarkLight.DUSK, LandmarkLight.at(1f))
        assertEquals(LandmarkLight.NIGHT, LandmarkLight.at(-15f))
        for (city in skylines) {
            fun art(light: LandmarkLight) = LandmarkArt.raster(city, light, false, 144, 40)
            val day = art(LandmarkLight.DAY)
            val night = art(LandmarkLight.NIGHT)
            assertArrayEquals(night, art(LandmarkLight.NIGHT))
            assertFalse(day.contentEquals(night))
            assertTrue(day.indices.all { (day[it] == 0) == (night[it] == 0) })
        }
    }
}
