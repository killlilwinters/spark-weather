package com.sparkweather.core.shaders

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LightningBoltTest {
    private val aspects = listOf(0.45f, 0.5f, 0.6f)
    private val seeds = 1L..60L

    @Test
    fun theSameSeedGivesTheSameBoltAndAnotherSeedAnother() {
        val a = StepLeader.grow(7, 0.5f)
        val b = StepLeader.grow(7, 0.5f)
        assertEquals(a.size, b.size)
        assertArrayEquals(a.x, b.x, 0f)
        assertArrayEquals(a.y, b.y, 0f)
        assertArrayEquals(a.parent, b.parent)
        assertArrayEquals(a.level, b.level, 0f)
        val c = StepLeader.grow(8, 0.5f)
        assertFalse(a.size == c.size && a.x.contentEquals(c.x))
    }

    @Test
    fun itStaysWithinReachOfThePicture() {
        for (aspect in aspects) for (seed in seeds) {
            val bolt = StepLeader.grow(seed, aspect)
            for (i in 0 until bolt.size) {
                assertTrue("seed $seed x ${bolt.x[i]}", bolt.x[i] > -1f && bolt.x[i] < aspect + 1f)
                assertTrue("seed $seed y ${bolt.y[i]}", bolt.y[i] > -0.1f && bolt.y[i] < 1.6f)
            }
        }
    }

    @Test
    fun theChannelStartsInTheCloudAndCrossesTheWholePicture() {
        for (aspect in aspects) for (seed in seeds) {
            val bolt = StepLeader.grow(seed, aspect)
            assertTrue(bolt.y[0] < 0.05f)
            val leaves = (0 until bolt.size).any {
                bolt.order[it] == 0 && (bolt.y[it] >= 1f || bolt.x[it] < 0f || bolt.x[it] > aspect)
            }
            assertTrue("seed $seed", leaves)
        }
    }

    @Test
    fun everyStepLeadsDownAndBranchesGrowFromWhatIsAlreadyThere() {
        for (seed in seeds) {
            val bolt = StepLeader.grow(seed, 0.5f)
            for (i in 1 until bolt.size) {
                val from = bolt.parent[i]
                assertTrue(from in 0 until i)
                assertTrue("seed $seed step $i", bolt.y[i] > bolt.y[from])
                // A branch never grows from a finer one
                assertTrue(bolt.order[i] >= bolt.order[from])
            }
        }
    }

    @Test
    fun itHasManyBranchesThatForkAgainAndAreDimmerThanTheChannel() {
        var branches = 0
        var forkedAgain = 0
        for (seed in seeds) {
            val bolt = StepLeader.grow(seed, 0.5f)
            branches += bolt.branches - 1
            if (bolt.count(2) > 0) forkedAgain++
            for (i in 0 until bolt.size) {
                if (bolt.order[i] == 0) assertEquals(1f, bolt.level[i], 0f)
                else assertTrue(bolt.level[i] > 0f && bolt.level[i] < 0.85f)
            }
        }
        assertTrue("${branches / seeds.count()} branches on average", branches / seeds.count() >= 8)
        assertTrue(forkedAgain > seeds.count() / 2)
    }

    @Test
    fun noTwoHaveTheSameAmountOfBranching() {
        val sizes = seeds.map { StepLeader.grow(it, 0.5f).branches }
        assertTrue(sizes.max() > 3 * sizes.min().coerceAtLeast(1))
    }

    @Test
    fun noStepIsThereBeforeTheOneItGrewFromAndAllAreThereAtTheStroke() {
        for (aspect in aspects) for (seed in seeds) {
            val bolt = StepLeader.grow(seed, aspect)
            assertEquals(0f, bolt.arrival[0], 0f)
            for (i in 1 until bolt.size) {
                assertTrue(bolt.arrival[i] >= bolt.arrival[bolt.parent[i]])
                assertTrue(bolt.arrival[i] in 0f..1f)
            }
            // The growth that is watched ends as the channel leaves the picture
            val last = (0 until bolt.size).filter { bolt.order[it] == 0 && bolt.y[it] <= 1f && bolt.x[it] in 0f..aspect }.maxOf { bolt.arrival[it] }
            assertTrue("seed $seed ends at $last", last > 0.9f)
        }
    }

    @Test
    fun theReturnStrokeRunsUpTheChannelAndOutAlongEachBranch() {
        for (seed in seeds) {
            val bolt = StepLeader.grow(seed, 0.5f)
            for (i in 1 until bolt.size) {
                val from = bolt.parent[i]
                if (bolt.order[i] == 0) assertTrue("seed $seed channel $i", bolt.struck[i] <= bolt.struck[from])
                else assertTrue("seed $seed branch $i", bolt.struck[i] >= bolt.struck[from])
                assertTrue("seed $seed step $i: ${bolt.struck[i]}", bolt.struck[i] in 0f..BoltRaster.STRUCK_SPAN)
            }
            assertEquals("seed $seed", 1f, bolt.struck[0], 0f)
        }
    }

    @Test
    fun theChannelComesDownBesideTheHeaderNotThroughIt() {
        val box = KeepClear.HEADER
        var inside = 0
        var all = 0
        for (aspect in aspects) for (seed in seeds) {
            val bolt = StepLeader.grow(seed, aspect)
            for (i in 0 until bolt.size) {
                if (bolt.order[i] != 0 || bolt.y[i] !in 0f..1f) continue
                all++
                val u = bolt.x[i] / aspect
                if (u > box.left && u < box.right && bolt.y[i] > box.top && bolt.y[i] < box.bottom) inside++
            }
        }
        assertTrue("$inside of $all steps", inside < all / 50)
    }

    @Test
    fun aDischargeInTheCloudStaysNearWhereItBegan() {
        for (seed in seeds) {
            val flash = CloudDischarge.grow(seed, 0.5f, 0.25f, 0.3f, 0.2f)
            assertTrue(flash.size > 3)
            for (i in 0 until flash.size) {
                assertTrue(kotlin.math.hypot(flash.x[i] - 0.25f, flash.y[i] - 0.3f) < 0.6f)
                assertTrue(flash.arrival[i] in 0f..1f)
            }
        }
    }
}
