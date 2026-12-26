package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyDirectorTest {
    private val sunset = WeatherCondition.SUNSET.toSceneState()
    private val storm = WeatherCondition.THUNDERSTORM.toSceneState()
    private val snow = WeatherCondition.SNOW.toSceneState()
    private val day = WeatherCondition.CLEAR_DAY.toSceneState()
    private val aim = SkyAim()

    private fun director() = SkyDirector().also { it.snapTo(sunset, "a") }
    private fun frameOf(a: com.sparkweather.core.model.WeatherSceneState, b: com.sparkweather.core.model.WeatherSceneState, p: Float) =
        SkyFrame().also { SkyTransition().blend(a, b, p, it) }

    @Test
    fun itFollowsTheFingerAndStopsWithIt() {
        val director = director()
        for (p in listOf(0.1f, 0.4f, 0.4f, 0.4f, 0.25f, 0.9f)) {
            aim.between(sunset, storm, p)
            director.advance(aim, now = 5f)
            assertEquals(frameOf(sunset, storm, p).cloudCover, director.frame.cloudCover, 0f)
            assertEquals(frameOf(sunset, storm, p).discY, director.frame.discY, 0f)
            assertTrue(director.isChanging)
        }
        aim.rest(storm, "b", arrivesByMoving = true)
        director.advance(aim, 5.04f)
        // The pager was not quite there at the last tick: the rest of the way goes by itself
        assertTrue(director.frame.cloudCover > 0.9f)
        director.advance(aim, 9f)
        assertTrue(director.isAt(storm))
        assertTrue(director.frame.hasLightning)
    }

    @Test
    fun aSwipeOverSeveralPagesPassesEachOfThem() {
        val director = director()
        aim.between(sunset, storm, 0.7f)
        director.advance(aim, 1f)
        aim.between(storm, snow, 0.2f)
        director.advance(aim, 1.04f)
        assertEquals(frameOf(storm, snow, 0.2f).precip, director.frame.precip, 0f)
    }

    @Test
    fun anotherPlaceWithoutMovementIsShownAtOnce() {
        val director = director()
        aim.rest(storm, "b")
        director.advance(aim, 1f)
        assertTrue(director.isAt(storm))
        assertEquals(1f, director.frame.precip, 0f)
    }

    @Test
    fun newWeatherInTheSamePlaceComesInItsOwnTime() {
        val director = director()
        aim.rest(storm, "a")
        director.advance(aim, 1f)
        assertEquals(0f, director.frame.precip, 0f)
        director.advance(aim, 1.5f)
        assertTrue(director.isChanging && director.frame.discLight < 1f)
        var before = director.frame.cloudCover
        var t = 1.5f
        while (director.isChanging) {
            t += 0.04f
            director.advance(aim, t)
            assertTrue(director.frame.cloudCover >= before)
            if (director.frame.precip > 0.05f) assertEquals(storm.cloudCover, director.frame.cloudCover, 1e-4f)
            before = director.frame.cloudCover
        }
        assertTrue("${t - 1f}", t - 1f in 2f..4f)
        assertTrue(director.isAt(storm))
    }

    @Test
    fun theDocksButtonAcrossSeveralCitiesPlaysOneChange() {
        val director = director()
        aim.rest(snow, "c", arrivesByMoving = true)
        director.advance(aim, 1f)
        director.advance(aim, 1.2f)
        assertTrue(director.isChanging)
        director.advance(aim, 9f)
        assertTrue(director.isAt(snow))
    }

    @Test
    fun aChangeInTheMiddleOfAnotherStartsFromWhatIsOnScreen() {
        val director = director()
        aim.rest(storm, "a")
        director.advance(aim, 1f)
        director.advance(aim, 2.2f)
        val cover = director.frame.cloudCover
        val light = director.frame.discLight
        aim.rest(day, "a")
        director.advance(aim, 2.2f)
        assertEquals(cover, director.frame.cloudCover, 0f)
        assertEquals(light, director.frame.discLight, 0f)
        director.advance(aim, 2.24f)
        assertEquals(cover, director.frame.cloudCover, 0.08f)
        director.advance(aim, 4f)
        assertTrue(director.isAt(day))
    }

    @Test
    fun snowStaysOnTheSideOfThePageItFallsOn() {
        val director = director()
        aim.between(snow, day, 0.25f)
        director.advance(aim, 1f)
        assertEquals(0.75f, director.rightPageFrom, 0f)
        assertTrue(director.snowsOnLeft)
        assertFalse(director.snowsOnRight)
        aim.rest(day, "b", arrivesByMoving = true)
        director.advance(aim, 9f)
        director.advance(aim, 19f)
        assertTrue(director.rightPageFrom >= 1f)
        assertFalse(director.snowsOnLeft)
    }

    @Test
    fun itSaysWhenRainStarts() {
        val director = director()
        val before = director.precipStarts
        aim.between(sunset, storm, 0.5f)
        director.advance(aim, 1f)
        assertEquals(before, director.precipStarts)
        aim.between(sunset, storm, 0.97f)
        director.advance(aim, 1.1f)
        assertEquals(before + 1, director.precipStarts)
    }

    @Test
    fun underReduceMotionTheChangeIsPlainAndShort() {
        val director = director()
        director.changePlainlyTo(storm, now = 1f)
        aim.rest(storm, "a")
        director.advance(aim, 1.16f, SkyDirector.PLAIN_S)
        assertTrue(director.isChanging)
        assertEquals(0f, director.frame.discLight, 0f)
        director.advance(aim, 1.4f, SkyDirector.PLAIN_S)
        assertTrue(director.isAt(storm))
    }

    @Test
    fun itKnowsWhenItMoves() {
        val director = director()
        fun movesTo(p: Float, now: Float): Boolean {
            aim.between(sunset, storm, p)
            director.advance(aim, now)
            return director.hasMoved
        }
        aim.rest(sunset, "a")
        director.advance(aim, 1f)
        assertFalse(director.hasMoved)
        assertTrue(movesTo(0.2f, 1.1f))
        assertTrue(movesTo(0.4f, 1.2f))
        // Held, and then back
        assertFalse(movesTo(0.4f, 1.3f))
        assertTrue(movesTo(0.3f, 1.4f))
        // On its own from here on, until it is there
        aim.rest(storm, "b", arrivesByMoving = true)
        director.advance(aim, 1.5f)
        director.advance(aim, 1.6f)
        assertTrue(director.hasMoved)
        director.advance(aim, 60f)
        director.advance(aim, 61f)
        assertFalse(director.hasMoved)
        // A jump is no movement, also right after one
        assertTrue(movesTo(0.5f, 62f))
        director.snapTo(day)
        assertFalse(director.hasMoved)
    }
}
