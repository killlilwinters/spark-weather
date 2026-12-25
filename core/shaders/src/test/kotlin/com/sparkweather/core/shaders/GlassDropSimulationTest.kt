package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Where gravity pulls the water on the glass, for every way of holding a phone. */
class DropTiltTest {
    /** Gravity for a phone leaning [lean] degrees to the right and pitched [pitch] towards the ground. */
    private fun down(lean: Float, pitch: Float): FloatArray {
        val l = Math.toRadians(lean.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        return floatArrayOf((sin(l) * cos(p)).toFloat(), (cos(l) * cos(p)).toFloat(), sin(p).toFloat())
    }

    @Test
    fun nothingComesTowardsTheViewerUprightOrTippedBack() {
        var pitch = -90f
        while (pitch <= 6f) {
            assertEquals("$pitch", 0f, DropTilt.towards(down(0f, pitch)[2]), 0f)
            pitch += 0.5f
        }
        assertEquals(1f, DropTilt.foreshortening(0f), 0f)
    }

    @Test
    fun faceDownAllOfTheFallComesTowardsTheViewer() {
        assertEquals(1f, DropTilt.towards(1f), 1e-6f)
        assertEquals(0f, DropTilt.foreshortening(1f), 1e-6f)
        assertTrue(DropTilt.towards(down(0f, 45f)[2]) > 0.6f)
    }

    @Test
    fun theWholeSweepFromFaceUpToFaceDownHasNoJump() {
        var before = DropTilt.towards(-1f)
        var z = -1f
        while (z <= 1f) {
            val now = DropTilt.towards(z)
            assertTrue("falls back at $z", now >= before)
            assertTrue("jumps at $z", now - before < 0.01f)
            before = now
            z += 0.002f
        }
    }

    @Test
    fun aLevelPhoneFacingDownPullsNowhere() {
        val pull = DropPull()
        pull.set(0f, 0f, 1f)
        assertEquals(0f, hypot(pull.x, pull.y), 0f)
    }

    @Test
    fun facingDownThePullIsTheShareOfGravityAlongTheGlass() {
        val pull = DropPull()
        val (x, y, z) = down(20f, 60f)
        pull.set(x, y, z)
        assertEquals(x, pull.x, 0f)
        assertEquals(y, pull.y, 0f)
        assertEquals(0.5f, hypot(pull.x, pull.y), 1e-3f)
    }

    @Test
    fun tippedBackDropsStillRunDownThePictureWithTheLean() {
        val pull = DropPull()
        for (pitch in listOf(-10f, -45f, -80f)) {
            val (x, y, z) = down(25f, pitch)
            pull.set(x, y, z)
            assertEquals("$pitch", 1f, hypot(pull.x, pull.y), 1e-4f)
            assertEquals("$pitch", sin(Math.toRadians(25.0)).toFloat(), pull.x, 1e-3f)
            assertTrue("$pitch", pull.y > 0.9f)
        }
    }

    @Test
    fun lyingOnItsBackItKeepsTheLastWayDown() {
        val pull = DropPull()
        val (x, y, z) = down(-30f, -40f)
        pull.set(x, y, z)
        val wasX = pull.x
        val wasY = pull.y
        pull.set(0.01f, -0.02f, -1f)
        assertEquals(wasX, pull.x, 0f)
        assertEquals(wasY, pull.y, 0f)
    }

    @Test
    fun thePullNeverJumpsAsThePhoneTurnsThroughUpright() {
        for (lean in listOf(0f, 20f, -35f)) {
            val pull = DropPull()
            var pitch = -89f
            var (x, y, z) = down(lean, pitch)
            pull.set(x, y, z)
            var beforeX = pull.x
            var beforeY = pull.y
            while (pitch < 89f) {
                pitch += 0.25f
                val now = down(lean, pitch)
                x = now[0]; y = now[1]; z = now[2]
                pull.set(x, y, z)
                assertTrue("lean $lean, pitch $pitch", hypot(pull.x - beforeX, pull.y - beforeY) < 0.04f)
                beforeX = pull.x
                beforeY = pull.y
            }
        }
    }
}

/** Water on the glass: what holds it, where it runs, and that none of it is made or lost. */
class GlassDropSimulationTest {
    private fun glass(seed: Int = 7) = GlassDropSimulation(seed).apply { resize(W, H) }

    private fun GlassDropSimulation.run(seconds: Float, pullX: Float, pullY: Float, each: () -> Unit = {}) {
        repeat((seconds * 60f).toInt()) {
            step(1f / 60f, pullX, pullY)
            each()
        }
    }

    private fun GlassDropSimulation.all() = water() + dried + ranOff

    private fun volumeOf(radius: Float) = GlassDropSimulation.CAP_VOLUME * radius * radius * radius

    /** The least pull, in steps, at which a drop of [radius] put on the same glass starts to slide. */
    private fun breaksLooseAt(radius: Float): Float {
        var pull = 0.02f
        while (pull <= 1f) {
            val sim = glass()
            val i = sim.place(W / 2, H / 2, radius)
            var moved = false
            sim.run(0.5f, 0f, pull) { moved = moved || sim.isSliding(i) }
            if (moved) return pull
            pull += 0.02f
        }
        return Float.MAX_VALUE
    }

    @Test
    fun aDropStaysPinnedUntilThePullBeatsTheHold() {
        val loose = breaksLooseAt(8f)
        assertTrue("$loose", loose > 0.05f && loose < 1f)

        val sim = glass()
        val i = sim.place(W / 2, H / 2, 8f)
        sim.run(0.4f, 0f, loose - 0.04f)
        assertFalse(sim.isSliding(i))
        assertEquals(H / 2, sim.y[i], 0f)
    }

    @Test
    fun heavyDropsBreakLooseBeforeLightOnes() {
        val small = breaksLooseAt(5f)
        val medium = breaksLooseAt(7f)
        val large = breaksLooseAt(10f)
        assertTrue("$small $medium $large", large < medium && medium < small)
    }

    @Test
    fun tinyDropsNeverSlideAndDryUp() {
        val sim = glass()
        val radius = GlassDropSimulation.NEVER_SLIDES_BELOW - 0.6f
        val i = sim.place(120f, 200f, radius)
        var seconds = 0f
        while (sim.live[i]) {
            sim.step(1f / 60f, 0f, 1f)
            assertEquals(120f, sim.x[i], 0f)
            assertEquals(200f, sim.y[i], 0f)
            seconds += 1f / 60f
            assertTrue("still there after a minute", seconds < 60f)
        }
        assertTrue("$seconds", seconds > 2f)
        assertEquals(volumeOf(radius), sim.dried, volumeOf(radius) * 1e-3f)
        assertEquals(0f, sim.ranOff, 0f)
        sim.step(1f / 60f, 0f, 1f)
        assertFalse(sim.hasWater)
        assertFalse(sim.isBusy)
    }

    @Test
    fun dropsRunToWhicheverEdgeIsLower() {
        // Screen down and tilted: bottom, top, left and right lower, and two corners
        val ways = listOf(0f to 1f, 0f to -1f, -1f to 0f, 1f to 0f, 0.7f to 0.7f, -0.7f to -0.7f)
        for ((wayX, wayY) in ways) {
            val sim = glass()
            val i = sim.place(W / 2, H / 2, 9f)
            val pullX = wayX * 0.8f
            val pullY = wayY * 0.8f
            var seconds = 0f
            while (sim.live[i] && sim.ranOff == 0f) {
                sim.step(1f / 60f, pullX, pullY)
                seconds += 1f / 60f
                if (sim.live[i] && seconds > 0.5f) {
                    val alongX = sim.x[i] - W / 2
                    val alongY = sim.y[i] - H / 2
                    val along = alongX * wayX + alongY * wayY
                    val across = abs(alongX * wayY - alongY * wayX)
                    assertTrue("($wayX, $wayY) after $seconds s: $alongX, $alongY", along > 0f && across < 0.5f * along + 6f)
                }
                assertTrue("($wayX, $wayY): still on the glass after 20 s", seconds < 20f)
            }
            assertTrue("($wayX, $wayY)", sim.ranOff > 0f)
        }
    }

    @Test
    fun aRunningDropTurnsWithThePhone() {
        val sim = glass()
        val i = sim.place(W / 2, 60f, 9f)
        sim.run(0.6f, 0f, 0.9f)
        assertTrue(sim.vy[i] > 0f)
        // The top is now the lower end
        sim.run(0.6f, 0f, -0.9f)
        assertTrue(sim.live[i])
        assertTrue("${sim.vy[i]}", sim.vy[i] < 0f)
    }

    @Test
    fun onALevelGlassNothingMoves() {
        val sim = glass()
        val i = sim.place(W / 2, H / 2, 11f)
        sim.run(3f, 0f, 0f)
        assertEquals(W / 2, sim.x[i], 0f)
        assertEquals(H / 2, sim.y[i], 0f)
    }

    @Test
    fun aSlidingDropSpeedsUpAsItGrows() {
        fun paceOf(radius: Float): Float {
            val sim = glass()
            val i = sim.place(W / 2, 40f, radius)
            var fastest = 0f
            sim.run(1.2f, 0f, 1f) { if (sim.live[i]) fastest = max(fastest, sim.vy[i]) }
            return fastest
        }
        assertTrue(paceOf(11f) > paceOf(7f) * 1.2f)
    }

    @Test
    fun aSlidingDropLeavesBeadsBehindAndPaysForThem() {
        val sim = glass()
        val i = sim.place(W / 2, 40f, 9f)
        val start = sim.all()
        var most = 0
        sim.run(1.5f, 0f, 1f) { most = max(most, sim.dropCount) }
        assertTrue("$most", most >= 3)
        assertEquals(start, sim.all(), start * 1e-3f)
        // What it left is behind it
        if (sim.live[i]) {
            for (n in 0 until GlassDropSimulation.MAX_DROPS) {
                if (n != i && sim.live[n]) assertTrue(sim.y[n] < sim.y[i])
            }
        }
    }

    @Test
    fun twoDropsThatMeetBecomeOneWithAllTheirWater() {
        val sim = glass()
        val big = sim.place(W / 2, 100f, 8f)
        // Near enough that it cannot wander past
        sim.place(W / 2, 122f, 5.5f)
        val start = sim.all()
        var most = 0f
        sim.run(3f, 0f, 1f) {
            if (sim.live[big]) most = max(most, sim.volume[big])
            assertEquals(start, sim.all(), start * 2e-3f)
        }
        // More than it started with, although it paid for a trail on the way
        assertTrue("$most", most > volumeOf(8f) * 1.1f)
    }

    @Test
    fun aRaindropOnADropAddsItsWater() {
        val sim = glass()
        val i = sim.place(200f, 300f, 6f)
        sim.rainHit(201f, 300f, 0.5f)
        assertEquals("no second drop", 1, sim.live.count { it })
        assertTrue(sim.volume[i] > volumeOf(6f) * 1.2f)
        assertTrue("it splashes", sim.wobble[i] > 0f && sim.crown[i] == 1f)
    }

    @Test
    fun aSplashSettlesAndThenTheGlassIsStill() {
        val sim = glass()
        sim.rainHit(200f, 300f, 0.2f)
        assertTrue(sim.isBusy)
        sim.run(2f, 0f, 0f)
        assertFalse(sim.isBusy)
        assertTrue(sim.hasWater)
    }

    @Test
    fun heavierRainLeavesBiggerDrops() {
        fun waterOf(strength: Float): Float {
            var sum = 0f
            for (seed in 1..20) sum += glass(seed).also { it.rainHit(200f, 300f, strength) }.water()
            return sum
        }
        assertTrue(waterOf(1f) > waterOf(0f) * 3f)
    }

    @Test
    fun aSnowflakeMeltsIntoADropOfAllItsWater() {
        val sim = glass()
        sim.snowHit(200f, 300f, 1f)
        val water = sim.flakeWater[0]
        assertTrue(sim.flakeLive[0])
        assertEquals(water, sim.flakeIce[0], 0f)
        assertEquals("no drop while it lies there frozen", 0, sim.dropCount)

        var ice = sim.flakeIce[0]
        var seconds = 0f
        while (sim.flakeLive[0]) {
            sim.step(1f / 60f, 0f, 0f)
            seconds += 1f / 60f
            assertTrue("ice never grows", sim.flakeIce[0] <= ice)
            ice = sim.flakeIce[0]
            assertEquals(water, sim.all(), water * 2e-3f)
            assertTrue("still frozen after 10 s", seconds < 10f)
        }
        assertTrue("$seconds", seconds > 1.5f)
        assertEquals(1, sim.dropCount)
        assertEquals(water, sim.all(), water * 2e-3f)
        // The drop is much smaller than the flake was
        for (i in 0 until GlassDropSimulation.MAX_DROPS) {
            if (sim.live[i]) assertTrue(sim.radius[i] < sim.flakeArm[0] * 0.5f)
        }
    }

    @Test
    fun aFlakeThatLandsOnWaterMeltsAtOnceIntoIt() {
        val sim = glass()
        val i = sim.place(200f, 300f, 7f)
        sim.snowHit(201f, 301f, 0.5f)
        val water = sim.flakeWater[0]
        sim.run(1.2f, 0f, 0f)
        assertFalse(sim.flakeLive[0])
        assertEquals(1, sim.dropCount)
        assertEquals(volumeOf(7f) + water, sim.volume[i] + sim.dried, water * 0.01f)
    }

    @Test
    fun noWaterIsMadeOrLostInALongDownpour() {
        val sim = glass()
        val rng = FastRandom(99)
        var put = 0f
        var frame = 0
        sim.run(30f, 0.2f, 0.6f) {
            frame++
            if (frame % 8 == 0) {
                val before = sim.all()
                sim.rainHit(rng.next() * W, rng.next() * H, rng.next())
                put += sim.all() - before
            }
            if (frame % 50 == 0) {
                val before = sim.all()
                sim.snowHit(rng.next() * W, rng.next() * H, rng.next())
                put += sim.all() - before
            }
            sim.takeHits()
        }
        assertTrue(put > 0f)
        assertEquals(put, sim.all(), put * 5e-3f)
        assertTrue("some ran off", sim.ranOff > 0f)
        assertTrue("some dried", sim.dried > 0f)
    }

    @Test
    fun theGlassNeverHoldsMoreThanItsLimits() {
        val sim = glass()
        val rng = FastRandom(5)
        repeat(2000) {
            sim.rainHit(rng.next() * W, rng.next() * H, rng.next())
            sim.snowHit(rng.next() * W, rng.next() * H, rng.next())
            sim.ripple(rng.next() * W, rng.next() * H)
            if (it % 3 == 0) sim.step(1f / 60f, 0f, 0.3f)
            assertTrue(sim.dropCount <= GlassDropSimulation.MAX_DROPS)
            assertTrue(sim.hitCount <= GlassDropSimulation.MAX_HITS)
        }
        assertTrue(sim.flakeLive.count { it } <= GlassDropSimulation.MAX_FLAKES)
    }

    @Test
    fun aFullGlassEmptiesOnceItStopsRaining() {
        val sim = glass()
        val rng = FastRandom(5)
        repeat(300) {
            sim.rainHit(rng.next() * W, rng.next() * H, rng.next())
            sim.step(1f / 60f, 0f, 0.5f)
        }
        // Upright again: what can run runs off, and the rest dries
        var seconds = 0f
        while (sim.hasWater) {
            sim.step(1f / 30f, 0f, 1f)
            seconds += 1f / 30f
            assertTrue("water left after two minutes", seconds < 120f)
        }
        assertEquals(0, sim.dropCount)
        sim.step(1f / 30f, 0f, 1f)
        assertFalse(sim.isBusy)
    }

    @Test
    fun everyHitIsThereToBeFeltOnce() {
        val sim = glass()
        sim.rainHit(100f, 100f, 1f)
        sim.snowHit(200f, 200f, 0.5f)
        sim.ripple(300f, 300f)
        assertEquals("a ripple is not felt", 2, sim.hitCount)
        assertFalse(sim.hitIsSnow[0])
        assertTrue(sim.hitIsSnow[1])
        assertTrue(sim.hitStrength[0] in 0f..1f && sim.hitStrength[1] in 0f..1f)
        sim.takeHits()
        assertEquals(0, sim.hitCount)
    }

    @Test
    fun theFrameRateDoesNotChangeWhereADropIs() {
        val smooth = glass()
        val slow = glass()
        val a = smooth.place(W / 2, 50f, 9f)
        val b = slow.place(W / 2, 50f, 9f)
        repeat(120) { smooth.step(1f / 120f, 0f, 0.8f) }
        repeat(30) { slow.step(1f / 30f, 0f, 0.8f) }
        assertTrue(smooth.y[a] > 60f)
        assertEquals(smooth.y[a], slow.y[b], 3f)
    }

    private companion object {
        const val W = 393f
        const val H = 786f
    }
}

/** Which drops are felt. */
class DropTickGateTest {
    @Test
    fun aSingleHitIsFelt() {
        assertTrue(DropTickGate().allows(1_000L, 0.3f))
    }

    @Test
    fun twoHitsAtOnceAreFeltAsOne() {
        val gate = DropTickGate()
        assertTrue(gate.allows(1_000L, 1f))
        assertFalse(gate.allows(1_000L + DropTickGate.MIN_GAP_MS - 1, 1f))
        assertTrue(gate.allows(1_000L + DropTickGate.MIN_GAP_MS, 1f))
    }

    @Test
    fun aDownpourNeverBuzzes() {
        val gate = DropTickGate()
        // A hit on every frame for half a minute
        var felt = 0
        var last = -1_000L
        var now = 0L
        while (now < 30_000L) {
            if (gate.allows(now, 1f)) {
                felt++
                assertTrue(now - last >= DropTickGate.MIN_GAP_MS)
                last = now
            }
            now += 16L
        }
        val most = DropTickGate.MOST_SAVED + 30f * DropTickGate.PER_SECOND
        assertTrue("$felt", felt <= most.toInt() + 1)
        assertTrue("$felt", felt > 30 * 2)
    }

    @Test
    fun whenHitsAreManyOnlyTheHeavyOnesAreFelt() {
        val gate = DropTickGate()
        var now = 0L
        while (now < 5_000L) {
            gate.allows(now, 1f)
            now += 16L
        }
        // Busy: a light one waits, a heavy one a little later does not
        var lightFelt = 0
        var heavyFelt = 0
        while (now < 15_000L) {
            if (gate.allows(now, 0.2f)) lightFelt++
            now += 16L
        }
        while (now < 25_000L) {
            if (gate.allows(now, 0.9f)) heavyFelt++
            now += 16L
        }
        assertTrue("$lightFelt $heavyFelt", lightFelt < heavyFelt)
    }

    @Test
    fun afterAQuietMomentAFewMayComeQuickly() {
        val gate = DropTickGate()
        var felt = 0
        var now = 60_000L
        repeat(6) {
            if (gate.allows(now, 1f)) felt++
            now += DropTickGate.MIN_GAP_MS
        }
        // What was saved, and what came in meanwhile
        assertTrue("$felt", felt >= DropTickGate.MOST_SAVED.toInt() && felt < 6)
    }
}
