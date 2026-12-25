package com.sunsetweather.app

import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherSceneState
import com.sunsetweather.core.shaders.CardPinMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollapsingHeaderTest {
    private fun shift(scroll: Float) = HeaderCollapse.titleShift(scroll, distance = 400f, travel = 33f, cell = 2f)

    @Test
    fun titleRisesOnWholeCellsAndThenStays() {
        assertEquals(0f, shift(0f), 0f)
        assertEquals(16f, shift(200f), 0f)
        assertEquals(32f, shift(400f), 0f)
        assertEquals(32f, shift(4000f), 0f)
        assertEquals(0f, shift(-50f), 0f)
    }

    @Test
    fun titleStaysPutUntilTheHeroIsMeasured() {
        assertEquals(0f, HeaderCollapse.titleShift(100f, distance = 0f, travel = 33f, cell = 2f), 0f)
    }

    @Test
    fun aLineFadesAsTheCardClosesOnIt() {
        assertEquals(1f, HeaderCollapse.fade(gap = 60f, span = 40f), 0f)
        assertEquals(0.5f, HeaderCollapse.fade(gap = 20f, span = 40f), 0f)
        assertEquals(0f, HeaderCollapse.fade(gap = -5f, span = 40f), 0f)
    }

    @Test
    fun aCardIsCutOnlyAboveTheLine() {
        assertEquals(0f, CardPinMath.cut(cardTop = 500f, cardHeight = 300f, line = 250f), 0f)
        assertEquals(150f, CardPinMath.cut(cardTop = 100f, cardHeight = 300f, line = 250f), 0f)
        assertEquals(300f, CardPinMath.cut(cardTop = -900f, cardHeight = 300f, line = 250f), 0f)
    }

    @Test
    fun aCardHeaderStopsAtTheCardsFootAndTheCardFadesFromThere() {
        assertEquals(50f, CardPinMath.headerShift(cut = 50f, cardHeight = 300f, headerRegion = 100f), 0f)
        assertEquals(200f, CardPinMath.headerShift(cut = 260f, cardHeight = 300f, headerRegion = 100f), 0f)
        assertEquals(1f, CardPinMath.alpha(cut = 200f, cardHeight = 300f, headerRegion = 100f), 0f)
        assertEquals(0.4f, CardPinMath.alpha(cut = 260f, cardHeight = 300f, headerRegion = 100f), 1e-4f)
        assertEquals(0f, CardPinMath.alpha(cut = 300f, cardHeight = 300f, headerRegion = 100f), 0f)
    }

    @Test
    fun aCardShorterThanItsHeaderDoesNotFadeAtRest() {
        assertEquals(1f, CardPinMath.alpha(cut = 0f, cardHeight = 60f, headerRegion = 100f), 0f)
        assertEquals(0.5f, CardPinMath.alpha(cut = 30f, cardHeight = 60f, headerRegion = 100f), 0f)
        assertEquals(0f, CardPinMath.headerShift(cut = 30f, cardHeight = 60f, headerRegion = 100f), 0f)
    }

    // The phone, in dp: a 785 window, the hero's top no higher than 52
    private fun place(window: Float = 785f, hero: Float = 212f, sunSitsLow: Boolean = false) = HeroGeometry.place(
        window = window,
        heroHeight = hero,
        titleCenter = 37f,
        titleTop = 24f,
        temperatureBottom = 149f,
        minTop = 52f,
        minGap = 18f,
        clearance = 4f,
        sunSitsLow = sunSitsLow
    )

    @Test
    fun theFirstCardStartsJustPastTheMiddleOfTheWindow() {
        assertEquals(785f * 0.55f, place().cardTop, 1e-3f)
        assertEquals(900f * 0.55f, place(window = 900f).cardTop, 1e-3f)
    }

    @Test
    fun theCityStartsBelowAHighMoon() {
        val city = place().heroTop + 24f
        assertEquals(785f * (0.185f + 0.056f) + 4f, city, 1e-3f)
    }

    @Test
    fun theCityAndTemperatureStayAboveALowSun() {
        val temperatureBottom = place(sunSitsLow = true).heroTop + 149f
        assertTrue(temperatureBottom <= 785f * (0.32f - 0.056f))
        assertEquals(785f * 0.55f, place(sunSitsLow = true).cardTop, 1e-3f)
    }

    @Test
    fun aTallHeroMovesUpBeforeTheCardMovesDown() {
        val tall = place(hero = 340f)
        assertEquals(785f * 0.55f - 18f - 340f, tall.heroTop, 1e-3f)
        assertEquals(785f * 0.55f, tall.cardTop, 1e-3f)
    }

    @Test
    fun theHeroNeverOverlapsTheFirstCard() {
        for (window in listOf(320f, 393f, 640f, 785f, 1100f)) {
            for (hero in listOf(150f, 212f, 420f)) {
                for (low in listOf(false, true)) {
                    val place = place(window, hero, low)
                    assertTrue(place.heroTop >= 52f)
                    assertTrue(place.cardTop >= place.heroTop + hero + 18f - 1e-3f)
                }
            }
        }
    }

    @Test
    fun largeTextShrinksOnlyWhenTheHeroWouldNotFit() {
        fun scale(user: Float, room: Float) = HeroGeometry.fontScale(user, textPerScale = 208f, fixed = 4f, room = room)
        assertEquals(1f, scale(user = 1f, room = 555f), 0f)
        assertEquals(2f, scale(user = 2f, room = 555f), 0f)
        assertEquals(0.75f, scale(user = 2f, room = 160f), 1e-4f)
        assertEquals(0.6f, scale(user = 2f, room = 20f), 0f)
    }

    private fun scene(
        elevation: Float,
        condition: WeatherCondition = WeatherCondition.CLEAR_DAY,
        cloud: Float = 0.1f,
        precip: Float = 0f
    ) = WeatherSceneState(condition, elevation, cloud, precip, windSpeed = 0.1f)

    @Test
    fun theSunSitsLowAroundSunriseAndSunsetOnly() {
        assertTrue(sunSitsLow(scene(elevation = 3f)))
        assertTrue(sunSitsLow(scene(elevation = -8f)))
        assertFalse(sunSitsLow(scene(elevation = 45f)))
        assertFalse(sunSitsLow(scene(elevation = -40f)))
    }

    @Test
    fun aHiddenSunDoesNotMoveTheText() {
        assertFalse(sunSitsLow(scene(elevation = 3f, cloud = 0.9f)))
        assertFalse(sunSitsLow(scene(elevation = 3f, precip = 0.4f)))
        assertFalse(sunSitsLow(scene(elevation = 3f, condition = WeatherCondition.SNOW)))
    }
}
