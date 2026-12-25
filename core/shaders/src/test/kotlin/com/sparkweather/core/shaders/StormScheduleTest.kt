package com.sparkweather.core.shaders

import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StormScheduleTest {
    /** A storm of [count] strikes, each planned as the one before it ends. */
    private fun storm(seed: Int, count: Int): List<StrikePlan> {
        val schedule = StormSchedule(Random(seed))
        val plans = ArrayList<StrikePlan>()
        var free = 0f
        repeat(count) {
            val plan = schedule.next(free)
            plans += plan
            free = plan.startsAt + plan.timeline.length
        }
        return plans
    }

    @Test
    fun mostlyTheCloudFlashesAndNowAndThenABoltComesDown() {
        val plans = storm(1, 3000)
        val bolts = plans.count { it.kind == StrikeKind.BOLT }
        val flashesPerBolt = (plans.size - bolts) / bolts.toFloat()
        assertTrue("$flashesPerBolt", flashesPerBolt in 4f..6f)
        // Never two bolts in a row, and never a long wait for one
        var since = 0
        for (plan in plans) {
            if (plan.kind == StrikeKind.BOLT) {
                assertTrue(since >= 1)
                since = 0
            } else {
                since++
                assertTrue(since <= StormSchedule.MOST_FLASHES_PER_BOLT)
            }
        }
    }

    @Test
    fun itNeverComesOnABeat() {
        val plans = storm(2, 2000)
        val waits = plans.zipWithNext { a, b -> b.startsAt - (a.startsAt + a.timeline.length) }
        val mean = waits.average().toFloat()
        val spread = sqrt(waits.map { (it - mean) * (it - mean) }.average()).toFloat()
        assertTrue(waits.min() >= StormSchedule.MIN_QUIET_S - 1e-3f)
        assertTrue(waits.max() <= StormSchedule.LONGEST_QUIET_S + 1e-3f)
        assertEquals(StormSchedule.MEAN_QUIET_S, mean, 0.25f)
        assertTrue("spread $spread", spread > 1.3f)
    }

    @Test
    fun theSkyFlashesNoMoreOftenThanItUsedTo() {
        for (seed in 1..5) {
            val plans = storm(seed, 2000)
            val period = (plans.last().startsAt - plans.first().startsAt) / (plans.size - 1)
            assertTrue("$period", period >= StormSchedule.FORMER_PERIOD_S)
        }
    }

    @Test
    fun noSecondEverHoldsMoreThanThreeFlashes() {
        for (seed in 1..8) {
            // Every rise of light: each stroke of a bolt, whose growth is one with its first, and each pulse in the cloud
            val rises = storm(seed, 1500).flatMap { plan ->
                assertTrue(plan.timeline.pulses <= StrikeTimeline.MOST_PULSES)
                plan.timeline.starts.map { plan.startsAt + it }
            }
            var from = 0
            for (to in rises.indices) {
                while (rises[to] - rises[from] >= 1f) from++
                assertTrue("at ${rises[to]}", to - from + 1 <= 3)
            }
        }
    }

    @Test
    fun aBoltGrowsDownInUnevenStepsBeforeItsStroke() {
        val moment = StrikeMoment()
        for (seed in 1..200) {
            val timeline = StrikeTimeline.bolt(Random(seed))
            val growth = timeline.strokeAt
            assertTrue(growth >= StrikeTimeline.SHORTEST_GROWTH_S && growth <= StrikeTimeline.LONGEST_GROWTH_S)
            // As the sky's pictures see it, 26 a second
            val seen = ArrayList<Float>()
            var at = 0f
            while (at < growth) {
                timeline.at(at, moment)
                assertEquals(0f, moment.first, 0f)
                assertEquals(0f, moment.front, 0f)
                assertTrue(moment.leaderLight > 0f)
                assertTrue(moment.leader > 0f && moment.leader < 1f)
                assertTrue(moment.tipSpan > 0f && moment.tipSpan <= moment.leader)
                // Dimmer than the stroke, and the cloud only glows
                assertTrue(moment.light < 0.25f)
                if (seen.isNotEmpty()) assertTrue(moment.leader >= seen.last())
                seen += moment.leader
                at += 0.038f
            }
            // A snap, but one that is seen growing: at least two pictures of it, each further down
            assertTrue("seed $seed: ${seen.distinct().size} steps seen", seen.distinct().size >= 2)
            // Jerky: followed closely, its steps are not alike
            val all = ArrayList<Float>()
            at = 0f
            while (at < growth) {
                timeline.at(at, moment)
                if (all.isEmpty() || moment.leader != all.last()) all += moment.leader
                at += 0.002f
            }
            assertTrue(all.size >= 3)
            val steps = (listOf(0f) + all).zipWithNext { a, b -> b - a }
            assertTrue(steps.max() > 1.05f * steps.min())
        }
    }

    @Test
    fun theStrokeRacesUpFromTheGroundAndLightsEverything() {
        val moment = StrikeMoment()
        for (seed in 1..100) {
            val timeline = StrikeTimeline.bolt(Random(seed))
            timeline.at(timeline.strokeAt, moment)
            assertEquals(1f, moment.first, 0f)
            assertEquals(1f, moment.leader, 0f)
            // The lowest part is lit in the first picture already, the top is not
            assertTrue(moment.front > 0f && moment.front < 1f)
            val early = moment.light
            timeline.at(timeline.strokeAt + StrikeTimeline.RACE_S * BoltRaster.STRUCK_SPAN, moment)
            assertTrue(moment.front >= BoltRaster.STRUCK_SPAN)
            assertEquals(1f, moment.first, 1e-3f)
            assertEquals(1f, moment.light, 1e-3f)
            assertEquals(0f, moment.leaderLight, 0f)
            assertTrue(early < 1f)
        }
    }

    @Test
    fun laterStrokesAreWeakerAndTheLightDiesAway() {
        val moment = StrikeMoment()
        for (seed in 1..200) {
            val timeline = StrikeTimeline.bolt(Random(seed))
            assertEquals(1f, timeline.strengths[0], 0f)
            for (k in 1 until timeline.pulses) {
                assertTrue(timeline.strengths[k] < 0.9f)
                timeline.at(timeline.starts[k] + 0.001f, moment)
                assertEquals(timeline.strengths[k], moment.again, 0.01f)
                assertTrue(moment.first < 0.6f)
            }
            // Flickers come quickly, about 50 ms apart
            for (k in 2 until timeline.pulses) {
                assertEquals(StrikeTimeline.FLICKER_GAP_S, timeline.starts[k] - timeline.starts[k - 1], 0.012f)
            }
            // All of it is gone within about half a second
            assertTrue("${timeline.length}", timeline.length < 0.56f)
            timeline.at(timeline.length - 0.001f, moment)
            assertTrue(moment.light < 0.03f)
            timeline.at(timeline.length, moment)
            assertEquals(0f, moment.light + moment.first + moment.again + moment.leaderLight, 0f)
        }
    }

    @Test
    fun someBoltsStrikeOnceAndOthersFlickerOnceOrTwice() {
        val counts = IntArray(4)
        for (seed in 1..400) counts[StrikeTimeline.bolt(Random(seed)).pulses]++
        assertEquals(0, counts[0])
        assertTrue("${counts.toList()}", counts[1] > 100 && counts[2] > 80 && counts[3] > 50)
    }

    @Test
    fun aFlashInTheCloudIsOneToThreeSoftPulsesAlongTheBank() {
        val moment = StrikeMoment()
        val counts = IntArray(4)
        for (seed in 1..300) {
            val timeline = StrikeTimeline.cloudFlash(Random(seed))
            counts[timeline.pulses]++
            timeline.at(0f, moment)
            assertEquals(0f, moment.light, 0f)
            var brightest = 0f
            var at = 0f
            var lastPulse = 0
            while (at < timeline.length) {
                timeline.at(at, moment)
                assertEquals(0f, moment.first + moment.again + moment.leaderLight, 0f)
                assertTrue(moment.pulse >= lastPulse && moment.pulse < timeline.pulses)
                lastPulse = moment.pulse
                brightest = maxOf(brightest, moment.light)
                at += 0.005f
            }
            assertTrue(brightest > 0.9f && brightest <= 1f)
            assertEquals(timeline.pulses - 1, lastPulse)
        }
        assertEquals(0, counts[0])
        assertTrue(counts[1] > 0 && counts[2] > 0 && counts[3] > 0)
    }

    @Test
    fun everyDischargeHasItsOwnEnergyDepthAndPlace() {
        val plans = storm(4, 600)
        val flashes = plans.filter { it.kind == StrikeKind.CLOUD_FLASH }
        val bolts = plans.filter { it.kind == StrikeKind.BOLT }
        assertTrue(flashes.minOf { it.energy } < 0.4f && flashes.maxOf { it.energy } > 0.9f)
        assertTrue(flashes.minOf { it.depth } < 0.06f && flashes.maxOf { it.depth } > 0.18f)
        assertTrue(flashes.minOf { it.x } < 0.1f && flashes.maxOf { it.x } > 0.9f)
        // More faint ones than bright ones
        assertTrue(flashes.count { it.energy < 0.65f } > flashes.size / 2)
        assertTrue(bolts.all { it.energy in 0.72f..1f && it.depth > 0f })
        assertEquals(plans.size, plans.map { it.seed }.distinct().size)
    }
}
