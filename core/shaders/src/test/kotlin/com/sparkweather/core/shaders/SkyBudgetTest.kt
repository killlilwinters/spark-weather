package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyBudgetTest {
    private val budget = SkyBudget()
    private val pace = SkyPace(budget)
    private var frame = 0L

    /** The bands of each picture of a swipe, on a phone that needs [skyMs] for the whole sky and [restMs] for the rest. */
    private fun swipe(
        skyMs: Float, restMs: Float, refreshRate: Float,
        budget: SkyBudget = this.budget, pace: SkyPace = this.pace
    ): List<Int> = List(60) { i ->
        pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = true, now = i / 60f)
        val bands = pace.bands(isMoving = true, refreshRate)
        budget.begin(bands, frame)
        repeat(bands) { budget.note(frame++, restMs + skyMs / bands, 1000f / refreshRate) }
        bands
    }

    @Test
    fun aFastPhonePaintsTheSkyInEveryFrame() {
        val bands = swipe(skyMs = 5f, restMs = 3f, refreshRate = 60f)
        assertEquals(SkyBands.countFor(60f), bands.first())
        assertEquals(1, bands.last())
        assertEquals(0L, pace.pauseMs(0L))
        assertEquals(1, swipe(skyMs = 2f, restMs = 1.5f, refreshRate = 120f).last())
    }

    @Test
    fun aSlowPhoneKeepsTheUsualPace() {
        val bands = swipe(skyMs = 24f, restMs = 6f, refreshRate = 60f)
        assertEquals(List(bands.size) { SkyBands.countFor(60f) }, bands)
        assertTrue(pace.pauseMs(0L) > 0L)
    }

    @Test
    fun whatItSettlesOnIsNeverLate() {
        for (sky in 1..30) for (rest in 1..10) for (rate in listOf(60f, 90f, 120f)) {
            val budget = SkyBudget()
            val bands = swipe(sky.toFloat(), rest.toFloat(), rate, budget, SkyPace(budget)).last()
            assertTrue(
                "$sky $rest $rate: $bands",
                bands == SkyBands.countFor(rate) || rest + sky.toFloat() / bands <= 1000f / rate
            )
        }
    }

    @Test
    fun aPhoneThatGrowsHotGoesBack() {
        assertEquals(1, swipe(skyMs = 5f, restMs = 3f, refreshRate = 60f).last())
        assertEquals(SkyBands.countFor(60f), swipe(skyMs = 40f, restMs = 6f, refreshRate = 60f).last())
    }

    @Test
    fun whatWasTooMuchIsNotTriedAgainAtOnce() {
        val ms = 1_000_000L
        var at = 0L
        fun picture(bands: Int, gpuMs: Float) {
            budget.begin(bands, at)
            repeat(maxOf(bands, 3)) { budget.note(at, gpuMs, 16.7f); at += 16 * ms }
        }
        picture(2, 20f)
        assertEquals(3, budget.fits)
        repeat(100) { picture(3, 5f) }
        assertEquals(3, budget.fits)
        // But not for good
        at += 30_000 * ms
        picture(3, 5f)
        assertEquals(1, budget.fits)
    }

    @Test
    fun framesOfEarlierPicturesDoNotCount() {
        budget.begin(3, frameNanos = 100)
        repeat(10) { budget.note(vsyncNanos = 50, gpuMs = 1f, periodMs = 16f) }
        assertEquals(SkyBands.MAX_BANDS, budget.fits)
        // Nor does a phone that does not tell
        repeat(10) { budget.note(vsyncNanos = 200, gpuMs = 0f, periodMs = 16f) }
        assertEquals(SkyBands.MAX_BANDS, budget.fits)
    }

    @Test
    fun weatherThatChangesOnARestingPageCostsNoMoreThanFits() {
        swipe(skyMs = 14f, restMs = 2f, refreshRate = 60f)
        assertEquals(2, budget.fits)
        pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = true, now = 2f)
        assertEquals(1, pace.bands(isMoving = false, refreshRate = 60f))
        assertTrue(pace.pauseMs(0L) > 0L)
    }

    @Test
    fun aHeldPageSoonHasTheUsualPaceAgain() {
        swipe(skyMs = 5f, restMs = 3f, refreshRate = 60f)
        pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = false, now = 5f)
        assertEquals(SkyBands.countFor(60f), pace.bands(isMoving = true, refreshRate = 60f))
        assertTrue(pace.pauseMs(0L) > 0L)
    }
}
