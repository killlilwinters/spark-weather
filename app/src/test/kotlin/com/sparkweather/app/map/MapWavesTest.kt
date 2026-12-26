package com.sparkweather.app.map

import androidx.compose.ui.unit.IntSize
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L

class MapWavesTest {
    private val city = DefaultLocations.losAngeles
    private val now = 1_800_000_000_000L

    private fun with(waves: WaveForecast?): WeatherSnapshot = DefaultLocations.fallbackSnapshot(city).copy(waves = waves)

    /** The second hour has a gap. */
    private val waves = WaveForecast(now, now / 1000, listOf(0.8f, null, 1.1f))

    private fun card(snapshot: WeatherSnapshot?, nowMs: Long = now) =
        cardKey(city, WeatherMapLayer.WIND, IntSize(900, 900), 10, snapshot, "en", nowMs)

    private fun stage(snapshot: WeatherSnapshot) =
        stageKey(city, pinSpaces(listOf(city), mapOf(city.id to snapshot)), IntSize(1080, 2160), 10)

    @Test
    fun aMapIsNotMadeAnewForAGapNorForOldOrRenewedWaves() {
        val first = with(waves)
        val renewed = with(waves.copy(checkedAtMs = now + 4 * HOUR, metres = listOf(null, 0.3f)))
        val old = with(waves.copy(checkedAtMs = now - 30 * HOUR))
        for (other in listOf(renewed, old)) {
            assertEquals(card(first), card(other))
            assertEquals(stage(first), stage(other))
        }
        // Another minute of the same hour, then the hour with the gap: the same view, painted for its time
        assertEquals(card(first), card(first, now + HOUR - 1))
        assertEquals(card(first).view, card(first, now + HOUR).view)
        assertTrue(card(first, now + HOUR).hasWaves)
    }

    @Test
    fun onlyASeaNearbyLeavesRoomForABadge() {
        val inland = with(WaveForecast(now, 0, emptyList()))
        assertEquals(card(with(null)), card(inland))
        assertEquals(stage(with(null)), stage(inland))
        assertNotEquals(stage(inland), stage(with(waves)))
        // Still the same ground, so the card on screen stays until the new one is there
        assertEquals(stage(inland).view, stage(with(waves)).view)
        assertEquals(card(inland).view, card(with(waves)).view)
    }

    @Test
    fun aCardGivesWayOnlyToOneThatLacksNothing() {
        fun may(same: Boolean, shown: Pair<Boolean, Boolean>, next: Pair<Boolean, Boolean>) =
            mayReplaceCard(same, shown.first, next.first, shown.second, next.second)
        val whole = true to true
        assertTrue(may(false, whole, whole))
        assertFalse(may(false, whole, false to true)) // no rain yet
        assertFalse(may(false, whole, true to false)) // tiles missing
        assertTrue(may(false, false to false, false to false))
        assertTrue(may(true, whole, false to false)) // the usual steps of loading
    }
}
