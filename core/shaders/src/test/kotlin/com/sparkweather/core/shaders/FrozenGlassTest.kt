package com.sparkweather.core.shaders

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrozenGlassTest {
    @Test
    fun onlyBelowZeroFreezes() {
        assertEquals(0f, frostStrength(null), 0f)
        assertEquals(0f, frostStrength(Float.NaN), 0f)
        assertEquals(0f, frostStrength(20f), 0f)
        assertEquals(0f, frostStrength(0f), 0f)
        assertEquals(0f, frostStrength(-0f), 0f)
        // Shown as 0 degrees, but frozen all the same
        assertTrue(frostStrength(-0.1f) > 0f)
    }

    @Test
    fun colderIsMoreUpToAll() {
        assertEquals(FrozenGlassStyle.Hint, frostStrength(-0.01f), 0.01f)
        val falling = generateSequence(-0.1f) { it - 0.1f }.takeWhile { it > -30f }.map { frostStrength(it) }.toList()
        falling.zipWithNext { a, b -> assertTrue(b >= a) }
        assertEquals(1f, frostStrength(-10f), 0f)
        assertEquals(1f, frostStrength(-40f), 0f)
    }

    @Test
    fun aSwipeIsExactAtBothEndsAndNeverTurnsBack() {
        assertEquals(0.42f, frostBetween(0.42f, 0.9f, 0f), 0f)
        assertEquals(0.9f, frostBetween(0.42f, 0.9f, 1f), 0f)
        val way = (0..100).map { frostBetween(1f, 0f, it / 100f) }
        way.zipWithNext { a, b -> assertTrue(b < a) }
        assertEquals(0.5f, way[50], 1e-6f)
    }

    @Test
    fun frostThatChangesByItselfLandsExactly() {
        var shown = 0f
        var frames = 0
        while (shown != 0.7f) {
            shown = frostTowards(shown, 0.7f, 1f / 60f)
            assertTrue(++frames < 60)
        }
        assertTrue(frames > 10)
        assertEquals(0f, frostTowards(0.01f, 0f, 1f / 60f), 0f)
    }

    @Test
    fun frozenGlassHardlyGives() {
        assertEquals(0f, frozenGive(0f), 0f)
        var before = 0f
        for (distance in 1..400) {
            val give = frozenGive(distance.toFloat())
            assertTrue(give > before || give > 0.99f * FrozenGlassStyle.MostGive)
            assertTrue(give <= FrozenGlassStyle.MostGive)
            assertTrue(give < 0.1f * distance)
            before = give
        }
    }

    @Test
    fun aTapOrAnOrdinaryDragCracksNothing() {
        assertEquals(0f, iceStrain(FrozenGlassStyle.TapWithin), 0f)
        assertEquals(0f, iceStrain(FrozenGlassStyle.CracksFrom), 0f)
        assertEquals(0.5f, iceStrain((FrozenGlassStyle.CracksFrom + FrozenGlassStyle.BreaksAt) / 2f), 1e-6f)
        assertEquals(1f, iceStrain(500f), 0f)
    }

    @Test
    fun stiffGlassLosesNoTapAndAddsNone() {
        assertTrue(isMissedTap(isFrozen = true, wasTapped = false, distance = 50f))
        assertFalse(isMissedTap(isFrozen = true, wasTapped = true, distance = 50f))
        assertFalse(isMissedTap(isFrozen = true, wasTapped = false, distance = 60f))
        assertFalse(isMissedTap(isFrozen = false, wasTapped = false, distance = 50f))
    }

    @Test
    fun usualGlassTakesAReleaseAsATapAsFarAsTheConstantSays() {
        // The arithmetic of PixelLiquidGlassCircleButton, pulled from its middle until it measures 44 dp
        val pull = 14f * (1f - kotlin.math.exp(-44f / (14f * 2.1f)))
        val growth = 1.06f * (1f + 0.14f * pull / 14f)
        assertEquals(FrozenGlassStyle.TapWithin, 44f * growth + 0.24f * pull, 0.5f)
    }

    @Test
    fun iceBreaksOnlyFromALongPullThatLasts() {
        val long = FrozenGlassStyle.StrainMs
        assertFalse(iceBreaks(FrozenGlassStyle.BreaksAt - 1f, 10_000L))
        assertFalse("a flick", iceBreaks(400f, long - 1))
        assertTrue(iceBreaks(FrozenGlassStyle.BreaksAt, long))
    }

    private fun button(cell: Float = 5f, width: Float = 132f, seed: Int = 7) =
        FrostField(GlassCells(width, 132f, cell, 66f, 2.75f), seed)

    private fun FrostField.frozen(strength: Float) = (0 until cells.rows).flatMap { row ->
        (0 until cells.columns).filter { isFrozen(it, row, strength) }.map { it to row }
    }.toSet()

    @Test
    fun moreFrostOnlyAddsToLess() {
        for (cell in listOf(2f, 5f, 8f)) {
            val field = button(cell)
            assertTrue(field.frozen(0f).isEmpty())
            var before = emptySet<Pair<Int, Int>>()
            for (step in 1..FrozenGlassStyle.Steps) {
                val now = field.frozen(step / FrozenGlassStyle.Steps.toFloat())
                assertTrue(now.containsAll(before))
                before = now
            }
            assertTrue(before.isNotEmpty())
        }
    }

    @Test
    fun theIconStaysClearAndNothingLiesOutsideTheGlass() {
        for (cell in listOf(2f, 5f, 8f)) for (seed in 0..20) for (width in listOf(132f, 330f)) {
            val field = button(cell, width, seed)
            field.frozen(1f).forEach { (column, row) ->
                field.cells.measure(field.cells.middle(column), field.cells.middle(row))
                assertTrue(field.cells.depth >= 0f)
                // Whole cells: the coarsest reach a little further
                assertTrue("$cell $seed ${field.cells.depth}", field.cells.depth <= maxOf(12f * 2.75f, 3.6f * cell))
            }
        }
    }

    @Test
    fun theFrostIsThickerBelowThanAbove() {
        var below = 0
        var above = 0
        for (seed in 0..20) {
            val frozen = button(seed = seed).frozen(1f)
            val under = frozen.count { it.second > 13 }
            val over = frozen.count { it.second < 13 }
            assertTrue("$seed: $under and $over", under > over)
            below += under
            above += over
        }
        assertTrue("$below and $above", below > 1.3f * above)
    }

    @Test
    fun everyButtonHasItsOwnPatternAndKeepsIt() {
        assertArrayEquals(button(seed = 3).colours(1f), button(seed = 3).colours(1f))
        assertFalse(button(seed = 3).colours(1f).contentEquals(button(seed = 4).colours(1f)))
    }

    @Test
    fun theLeastFrostIsAStepAndAllOfItTheLast() {
        assertEquals(1, FrostPictures.stepOf(0.001f))
        assertEquals(FrozenGlassStyle.Steps, FrostPictures.stepOf(1f))
    }

    @Test
    fun cracksOpenInOrderAndStayInTheGlass() {
        for (seed in 0..20) {
            val cells = GlassCells(132f, 132f, 5f, 66f, 2.75f)
            val cracks = IceCracks(cells, seed)
            assertTrue(cracks.count > 12)
            cracks.opensAt.toList().zipWithNext { a, b -> assertTrue(b >= a) }
            for (i in 0 until cracks.count) {
                cells.measure(cells.middle(cracks.columns[i]), cells.middle(cracks.rows[i]))
                assertTrue(cells.depth >= 0f)
            }
        }
    }

    @Test
    fun theEdgeOfTheGlassIsWhereItsDepthIsNothing() {
        for (cells in listOf(GlassCells(132f, 132f, 5f, 66f, 2.75f), GlassCells(330f, 132f, 5f, 66f, 2.75f), GlassCells(900f, 500f, 5f, 80f, 2.75f))) {
            for (i in 0..200) {
                cells.edgeAt(cells.edge * i / 200f)
                val outX = cells.outX
                val outY = cells.outY
                cells.measure(cells.x, cells.y)
                assertEquals(0f, cells.depth, 0.01f)
                cells.measure(cells.x - outX * 10f, cells.y - outY * 10f)
                assertEquals(10f, cells.depth, 0.01f)
            }
        }
    }
}
