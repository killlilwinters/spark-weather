package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class SkyBudgetTest {
    /** A phone whose GPU needs [skyMs] for the whole sky, [restMs] for the rest and [lastMs] more in the frame that shows it. */
    private inner class Phone(var skyMs: Float, var restMs: Float, var refreshRate: Float, var lastMs: Float = 0f, var cells: Int = 80_000) {
        val budget = SkyBudget()
        val pace = SkyPace(budget)
        var late = 0
        private var now = 0L
        private val reports = ArrayDeque<Pair<Long, Float>>()

        /** The bands of each picture. Android reports a frame three frames later. */
        fun swipe(pictures: Int = 40): List<Int> = List(pictures) {
            val period = 1000f / refreshRate
            pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = true, now = now / 1e9f)
            val bands = pace.bands(isMoving = true, refreshRate)
            budget.begin(bands, now, cells, period)
            repeat(bands) { band ->
                val cost = restMs + skyMs / bands + if (band == bands - 1) lastMs else 0f
                if (cost > period) late++
                reports += now to cost
                if (reports.size > 3) reports.removeFirst().let { (at, ms) -> budget.note(at, ms) }
                now += (period * 1e6).roundToLong()
            }
            bands
        }

        fun rest(seconds: Int) {
            budget.rest()
            reports.clear()
            now += seconds * 1_000_000_000L
        }
    }

    @Test
    fun aFastPhonePaintsTheSkyInEveryFrame() {
        for (rate in listOf(60f, 90f, 120f)) {
            // Half of a frame is not the sky
            val phone = Phone(skyMs = 3f, restMs = 3f, refreshRate = rate)
            val bands = phone.swipe()
            assertEquals(SkyBands.countFor(rate), bands.first())
            assertEquals("$rate", 1, bands.last())
            assertEquals(0L, phone.pace.pauseMs(0L))
            assertEquals(0, phone.late)
            assertTrue("$rate: ${bands.indexOf(1)}", bands.indexOf(1) < 12)
        }
    }

    @Test
    fun aSlowPhoneKeepsTheUsualPace() {
        val phone = Phone(skyMs = 24f, restMs = 6f, refreshRate = 60f)
        assertEquals(List(40) { SkyBands.countFor(60f) }, phone.swipe())
        assertTrue(phone.pace.pauseMs(0L) > 0L)
    }

    @Test
    fun whatItSettlesOnIsNeverLateAndTryingCostsLittle() {
        for (sky in 1..30) for (rest in 1..10) for (last in 0..2) for (rate in listOf(60f, 90f, 120f)) {
            val phone = Phone(sky.toFloat(), rest.toFloat(), rate, last.toFloat())
            val usual = SkyBands.countFor(rate)
            val bands = phone.swipe().last()
            val name = "$sky $rest $last $rate: $bands"
            val isLateAnyway = rest + sky.toFloat() / usual + last > 1000f / rate
            assertTrue(name, bands == usual || rest + sky.toFloat() / bands + last <= 1000f / rate)
            if (!isLateAnyway) assertTrue("$name late ${phone.late}", phone.late <= 6)
        }
    }

    @Test
    fun oneLateFrameInEveryPictureIsNoticed() {
        val phone = Phone(skyMs = 3f, restMs = 3f, refreshRate = 120f)
        phone.swipe()
        phone.lastMs = 4.6f
        val bands = phone.swipe().last()
        assertEquals(SkyBands.countFor(120f), bands)
    }

    @Test
    fun whatWasTooMuchIsNotTriedAgainAtOnce() {
        // Cheap enough to try, and too much then
        val phone = Phone(skyMs = 12f, restMs = 6f, refreshRate = 60f)
        assertEquals(2, phone.swipe().last())
        val afterFirst = phone.late
        assertTrue("$afterFirst", afterFirst in 1..6)
        phone.swipe(200)
        assertEquals(afterFirst, phone.late)
        // Later it is, and then not for twice as long
        phone.rest(30)
        phone.swipe(200)
        val afterSecond = phone.late
        assertTrue(afterSecond > afterFirst)
        phone.rest(30)
        phone.swipe(100)
        assertEquals(afterSecond, phone.late)
    }

    @Test
    fun aPhoneThatGrowsHotGoesBack() {
        val phone = Phone(skyMs = 5f, restMs = 3f, refreshRate = 60f)
        assertEquals(1, phone.swipe().last())
        phone.skyMs = 40f
        phone.restMs = 6f
        assertEquals(SkyBands.countFor(60f), phone.swipe().last())
    }

    @Test
    fun finerPixelsAndAnotherRefreshRateAreLearnedAnew() {
        val phone = Phone(skyMs = 5f, restMs = 3f, refreshRate = 60f)
        phone.swipe()
        phone.cells *= 16
        phone.budget.begin(1, 0L, phone.cells, 1000f / 60f)
        assertEquals(SkyBands.MAX_BANDS, phone.budget.fits)
        phone.swipe()
        assertEquals(1, phone.budget.fits)
        phone.refreshRate = 120f
        phone.budget.begin(1, 0L, phone.cells, 1000f / 120f)
        assertEquals(SkyBands.MAX_BANDS, phone.budget.fits)
    }

    @Test
    fun framesOfEarlierPicturesDoNotCount() {
        val budget = SkyBudget()
        budget.begin(3, frameNanos = 100, cells = 1, periodMs = 16f)
        repeat(10) { budget.note(vsyncNanos = 100, gpuMs = 1f) }
        assertEquals(SkyBands.MAX_BANDS, budget.fits)
        // Nor does a phone that does not tell
        repeat(10) { budget.note(vsyncNanos = 200, gpuMs = 0f) }
        assertEquals(SkyBands.MAX_BANDS, budget.fits)
    }

    @Test
    fun onlyMovingPagesHurryTheSky() {
        val phone = Phone(skyMs = 5f, restMs = 3f, refreshRate = 60f)
        phone.swipe()
        // The weather of a resting page changes at the usual pace
        phone.pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = true, now = 90f)
        assertEquals(1, phone.pace.bands(isMoving = false, refreshRate = 60f))
        assertTrue(phone.pace.pauseMs(0L) > 0L)
        // And so does the sky of a page that is only held
        phone.pace.follow(crossesHorizon = false, SkyFrame(), hasTravelled = false, now = 95f)
        assertFalse(phone.pace.isTravelling)
        assertEquals(SkyBands.countFor(60f), phone.pace.bands(isMoving = true, refreshRate = 60f))
        assertTrue(phone.pace.pauseMs(0L) > 0L)
    }
}
