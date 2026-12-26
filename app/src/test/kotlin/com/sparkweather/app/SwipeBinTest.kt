package com.sparkweather.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeBinTest {
    @Test
    fun `the bin is whole and round when the card rests aside`() {
        assertEquals(1f, SwipeBin.presence(SwipeBin.OPEN), 0f)
        assertEquals(SwipeBin.SIZE, SwipeBin.width(SwipeBin.OPEN), 0.01f)
        assertEquals(0f, SwipeBin.presence(SwipeBin.SEEN_FROM), 0f)
    }

    @Test
    fun `it stretches with the card from there and keeps its distance`() {
        assertEquals(SwipeBin.SIZE, SwipeBin.width(20f), 0f)
        val shift = 200f
        assertEquals(SwipeBin.GAP, shift + SwipeBin.OUTSIDE - SwipeBin.width(shift), 0.01f)
    }

    @Test
    fun `only a card that is almost gone is deleted on letting go`() {
        assertFalse(SwipeBin.deletes(300f, rowWidth = 361f))
        assertTrue(SwipeBin.deletes(346f, rowWidth = 361f))
        assertFalse(SwipeBin.deletes(0f, rowWidth = 0f))
    }

    @Test
    fun `a flick decides, otherwise half of the way does`() {
        assertTrue(SwipeBin.staysOpen(5f, speed = 900f))
        assertFalse(SwipeBin.staysOpen(200f, speed = -900f))
        assertTrue(SwipeBin.staysOpen(40f, speed = 0f))
        assertFalse(SwipeBin.staysOpen(30f, speed = 0f))
    }
}
