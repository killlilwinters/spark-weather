package com.sunsetweather.app

import com.sunsetweather.core.shaders.CardPinMath
import org.junit.Assert.assertEquals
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

    // The phone, in dp: a 785 window, a 24 status bar, the hero's top no higher than 52
    private fun place(window: Float = 785f, hero: Float = 212f) =
        HeroGeometry.place(window = window, heroHeight = hero, skyTop = 24f, minTop = 52f, minGap = 18f)

    @Test
    fun theFirstCardStartsJustPastTheMiddleOfTheWindow() {
        assertEquals(785f * 0.55f, place().cardTop, 1e-3f)
        assertEquals(900f * 0.55f, place(window = 900f).cardTop, 1e-3f)
    }

    @Test
    fun theHeroIsCentredInTheSky() {
        val place = place()
        assertEquals(place.heroTop - 24f, place.cardTop - (place.heroTop + 212f), 1e-3f)
    }

    @Test
    fun aTallHeroMovesUpBeforeTheCardMovesDown() {
        val tall = place(hero = 340f)
        assertTrue(tall.heroTop < place().heroTop)
        assertEquals(785f * 0.55f, tall.cardTop, 1e-3f)

        val taller = place(hero = 380f)
        assertEquals(52f, taller.heroTop, 0f)
        assertEquals(52f + 380f + 18f, taller.cardTop, 1e-3f)
    }

    @Test
    fun theHeroNeverOverlapsTheFirstCard() {
        for (window in listOf(320f, 393f, 640f, 785f, 1100f)) {
            for (hero in listOf(150f, 212f, 420f)) {
                val place = place(window, hero)
                assertTrue(place.heroTop >= 52f)
                assertTrue(place.cardTop >= place.heroTop + hero + 18f - 1e-3f)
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
}
