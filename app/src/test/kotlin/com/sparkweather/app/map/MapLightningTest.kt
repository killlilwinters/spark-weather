package com.sparkweather.app.map

import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.WeatherGrid
import com.sparkweather.core.shaders.MapEffects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MapLightningTest {
    private val level = 5
    private val columns = 14
    private val rows = 24
    private val hours = 18
    private val startHour = 500_000L
    /** A time in the middle of the forecast's fourth hour. */
    private val forecast = (startHour + 3) * 3600.0
    private val zoom = 5.15
    private val spacing = 1.0 / WeatherGrid.pointsPerWorld(level)
    private val left = 300 * spacing
    private val top = 200 * spacing

    /** A forecast with rain everywhere and thunder where and when [storm] says. */
    private fun storms(rainMm: Float = 4f, storm: (column: Int, row: Int, hour: Int) -> Boolean): Thunderstorms {
        val size = columns * rows
        val thunder = FloatArray(size * hours) { i ->
            if (storm(i % size % columns, i % size / columns, i / size)) 1f else 0f
        }
        return Thunderstorms(
            WeatherGrid(
                level, 300, 200, columns, rows, startHour, hours, 0L,
                mapOf(GridVariable.THUNDER to thunder, GridVariable.PRECIPITATION_MM to FloatArray(size * hours) { rainMm })
            )
        )
    }

    private class Seen(val flash: LightningFlash, val forecastSec: Double)

    /** Every flash a map shows in [seconds], looked at as often as a card is. */
    private fun watch(
        storms: Thunderstorms?,
        seconds: Double,
        fromX: Int = 0,
        toX: Int = columns - 1,
        hoursPerSecond: Double = 0.0,
        stepSec: Double = 0.05
    ): List<Seen> {
        val lightning = MapLightning()
        val seen = LinkedHashMap<LightningFlash, Seen>()
        var t = 1_798_200_000.0
        val end = t + seconds
        while (t < end) {
            val shown = forecast + (t - (end - seconds)) * hoursPerSecond * 3600.0
            lightning.advance(t, shown, storms, left + fromX * spacing, top, left + toX * spacing, top + (rows - 1) * spacing, zoom)
            lightning.active.forEach { seen.getOrPut(it) { Seen(it, shown) } }
            t += stepSec
        }
        return seen.values.toList()
    }

    @Test
    fun aFlashRisesAtOnceStrikesAgainWeakerAndFadesSoftly() {
        for (strokes in 2..3) {
            assertEquals(0f, LightningSchedule.envelope(0f, strokes), 0f)
            assertEquals(0f, LightningSchedule.envelope(LightningSchedule.FLASH_SEC, strokes), 0f)
            assertEquals(1f, LightningSchedule.envelope(0.035f, strokes), 1e-4f)
            val light = (0..780).map { LightningSchedule.envelope(it / 1000f, strokes) }
            assertTrue(light.all { it in 0f..1f })
            // Rises of a tenth or more are what counts as a flash: the first stroke and one more
            var rises = 0
            var low = 0f
            var isRising = false
            for (v in light) {
                if (v < low) low = v
                if (!isRising && v - low >= 0.1f) {
                    rises++
                    isRising = true
                }
                if (isRising && v < low + 0.1f) isRising = false
                if (isRising) low = maxOf(low, v - 0.1f)
            }
            assertEquals("strokes $strokes", 2, rises)
            val tail = light.drop(330)
            assertTrue("soft way out", tail.zipWithNext().all { (a, b) -> b <= a })
        }
    }

    @Test
    fun noPlaceFlashesMoreThanTwiceASecond() {
        // The next flash at a place begins well after this one is over, and a flash has two strokes
        val apart = LightningSchedule.SLOT_SEC - LightningSchedule.START_WITHIN_SEC
        assertTrue(apart >= 1.2)
        assertTrue(LightningSchedule.FLASH_SEC < apart)
        assertTrue(LightningSchedule.MAX_RADIUS_DP * 2 < LightningSchedule.TILE_DP / 2)
        for (z in 26..100) assertTrue(LightningSchedule.chance(z / 10.0) in LightningSchedule.CHANCE..2 * LightningSchedule.CHANCE)

        // A storm from edge to edge is the worst there is
        val seen = watch(storms { _, _, _ -> true }, seconds = 240.0)
        assertTrue(seen.size > 100)
        for (a in seen.indices) for (b in a + 1 until seen.size) {
            val one = seen[a].flash
            val other = seen[b].flash
            if (hypot(one.x - other.x, one.y - other.y) < one.radius + other.radius) {
                assertTrue(kotlin.math.abs(one.startSec - other.startSec) >= 1.2 - 1e-6)
            }
        }
    }

    @Test
    fun flashesAreSmallAndSparseEvenInAStormFromEdgeToEdge() {
        val seconds = 240.0
        val seen = watch(storms { _, _, _ -> true }, seconds)
        val perSecond = seen.size / seconds
        // The view is 13 by 23 points of 41 dp: a tall phone screen and a half
        assertTrue("$perSecond a second", perSecond in 1.0..4.5)
        val dp = LightningSchedule.worldDp(zoom)
        for (s in seen) {
            assertTrue(s.flash.radius * dp in LightningSchedule.MIN_RADIUS_DP.toDouble()..LightningSchedule.MAX_RADIUS_DP + 1e-3)
            assertTrue(s.flash.strength in 0.78f..1f)
            assertTrue(s.flash.strokes in 2..3)
        }
    }

    @Test
    fun aLoneStormStillFlashesNowAndThen() {
        val seen = watch(storms { c, r, _ -> c == 6 && r == 11 }, seconds = 300.0)
        assertTrue("${seen.size} flashes in five minutes", seen.size in 8..60)
        val x = left + 6 * spacing
        val y = top + 11 * spacing
        // Never as far from its forecast point as from the next
        for (s in seen) assertTrue(hypot(s.flash.x - x, s.flash.y - y) < 0.65 * spacing)
    }

    @Test
    fun nothingFlashesWithoutAForecastThunderstorm() {
        assertTrue(watch(null, 60.0).isEmpty())
        val calm = storms { _, _, _ -> false }
        assertFalse(calm.isForecast)
        assertTrue(watch(calm, 60.0).isEmpty())
        // A storm at another hour is not a storm now
        val later = storms { _, _, hour -> hour >= 9 }
        assertTrue(later.isForecast)
        assertTrue(watch(later, 60.0).isEmpty())
        assertFalse(later.isNear(forecast, 3))
        assertTrue(later.isNear(forecast, 12))
        // And a storm without rain on the map has no cloud to light up
        assertTrue(watch(storms(rainMm = 0f) { _, _, _ -> true }, 60.0).isEmpty())
    }

    @Test
    fun unknownWeatherCodesAreNoThunderstorm() {
        val size = columns * rows
        val unknown = Thunderstorms(
            WeatherGrid(
                level, 300, 200, columns, rows, startHour, hours, 0L,
                mapOf(
                    GridVariable.THUNDER to FloatArray(size * hours) { Float.NaN },
                    GridVariable.PRECIPITATION_MM to FloatArray(size * hours) { 6f }
                )
            )
        )
        assertFalse(unknown.isForecast)
        assertEquals(0f, unknown.thunder(left + spacing, top + spacing, forecast), 0f)
        assertTrue(watch(unknown, 30.0).isEmpty())
        // A grid from before thunder was asked for has no such row at all
        val old = Thunderstorms(
            WeatherGrid(level, 300, 200, columns, rows, startHour, hours, 0L, mapOf(GridVariable.PRECIPITATION_MM to FloatArray(size * hours) { 6f }))
        )
        assertFalse(old.isForecast)
        assertTrue(watch(old, 30.0).isEmpty())
    }

    @Test
    fun everyFlashIsInsideAStormForecastForTheTimeShown() {
        // The western half storms for the first six hours, while the forecast plays at the card's pace
        val storms = storms { c, _, hour -> c < 7 && hour < 6 }
        val seen = watch(storms, seconds = 120.0, hoursPerSecond = 0.05)
        assertTrue(seen.size > 10)
        for (s in seen) {
            assertTrue(storms.allows(s.flash.x, s.flash.y, s.forecastSec))
            assertTrue(storms.thunder(s.flash.x, s.flash.y, s.forecastSec) >= LightningSchedule.MIN_THUNDER)
            assertTrue(s.flash.x < left + 7 * spacing)
        }
        // Later than its last hour nothing begins
        assertTrue(seen.all { it.forecastSec < (startHour + 6) * 3600.0 })
    }

    @Test
    fun theCardAndTheFullMapFlashAlike() {
        val storms = storms { _, _, _ -> true }
        val whole = watch(storms, 120.0)
        val part = watch(storms, 120.0, fromX = 3, toX = 10, stepSec = 0.016)
        assertTrue(part.size > 20)
        // What the narrower map shows, the wider one shows at the same place and moment
        for (s in part) {
            assertTrue(whole.any { it.flash.x == s.flash.x && it.flash.y == s.flash.y && it.flash.startSec == s.flash.startSec })
        }
    }

    @Test
    fun flashesStayOnTheGroundAndDimWhenTheForecastMovesOn() {
        val storms = storms { _, _, hour -> hour < 5 }
        val lightning = MapLightning()
        var t = 1_798_200_000.0
        while (!lightning.isFlashing) {
            lightning.advance(t, forecast, storms, left, top, left + 13 * spacing, top + 23 * spacing, zoom)
            t += 0.016
        }
        val flash = lightning.active.first()
        val camera = MapCamera(left + 6 * spacing, top + 11 * spacing, zoom)
        val plate = PlateGeometry.around(camera, 1080f, 2160f, 2.75f, 4, 0.28f)
        val effects = MapEffects()
        val at = flash.startSec + 0.035
        lightning.write(effects, plate, at, forecast, storms)
        assertEquals(lightning.active.size, effects.flashCount)
        assertEquals(((flash.x - plate.left) * plate.cellsPerWorld).toFloat(), effects.flashes[0], 1e-3f)
        assertEquals(((flash.y - plate.top) * plate.cellsPerWorld).toFloat(), effects.flashes[1], 1e-3f)
        // 18 to 30 dp on a screen of 2.75 px a dp, in cells of 4 px
        assertTrue(effects.flashes[2] in 12f..21f)
        assertEquals(flash.strength, effects.flashes[3], 1e-3f)

        // Shown two hours later the storm is over there, and so is its light
        lightning.write(effects, plate, at, forecast + 2 * 3600.0, storms)
        assertEquals(0, effects.flashCount)
        // Half an hour later it is half gone
        lightning.write(effects, plate, at, (startHour + 4) * 3600.0, storms)
        assertEquals(1f, storms.thunder(flash.x, flash.y, (startHour + 3.5) * 3600.0), 1e-3f)
        assertTrue(effects.flashCount == 0 || effects.flashes[3] <= flash.strength)

        // And once it is over it is forgotten
        lightning.advance(flash.startSec + 1.0, forecast, null, left, top, left + spacing, top + spacing, zoom)
        assertFalse(lightning.active.contains(flash))
    }

    @Test
    fun aStrikeIsAForecastPointWithAStormAndRain() {
        val storms = storms { c, r, _ -> c == 4 && r == 9 }
        val hit = storms.strike(left, top, left + 13 * spacing, top + 23 * spacing, forecast) { it }
        assertEquals(left + 4 * spacing, hit!!.first, 1e-12)
        assertEquals(top + 9 * spacing, hit.second, 1e-12)
        assertNull(storms.strike(left + 5 * spacing, top, left + 13 * spacing, top + 23 * spacing, forecast) { it })
        assertNull(storms.strike(left, top, left + 13 * spacing, top + 23 * spacing, forecast + 30 * 3600.0) { it })
    }

    @Test
    fun liveEffectsAskForADrawOnlyWhenSomethingChanged() {
        val live = MapLiveEffects()
        val t = 1_798_200_000.0
        fun advance(at: Double, hasSnow: Boolean) =
            live.advance(at, forecast, null, hasSnow, left, top, left + spacing, top + spacing, zoom)
        assertFalse("no snow, no storm: nothing to draw", advance(t, hasSnow = false))
        assertTrue(advance(t, hasSnow = true))
        assertFalse(advance(t + 0.03, hasSnow = true))
        assertTrue(advance(t + MapLiveEffects.SNOW_STEP_SEC + 0.001, hasSnow = true))
        val plate = PlateGeometry.around(MapCamera(left, top, zoom), 1080f, 1080f, 2.75f, 4, 0.02f)
        assertFalse(live.on(plate, forecast, null).snow.isStill)
        live.stop()
        assertTrue(live.on(plate, forecast, null).snow.isStill)
        assertEquals(0, live.on(plate, forecast, null).flashCount)
    }
}
