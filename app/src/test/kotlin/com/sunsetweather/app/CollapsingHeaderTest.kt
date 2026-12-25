package com.sunsetweather.app

import com.sunsetweather.core.shaders.CardPinMath
import org.junit.Assert.assertEquals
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
}
