package com.sunsetweather.core.shaders

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrostedAreaTest {
    @Test
    fun `covers every control with room around them`() {
        val done = Rect(800f, 440f, 960f, 530f)
        val live = Rect(90f, 620f, 200f, 710f)
        assertEquals(Rect(80f, 430f, 970f, 720f), frostedArea(listOf(done, live), room = 10f))
        assertEquals(Rect(790f, 430f, 970f, 540f), frostedArea(listOf(done), room = 10f))
    }

    @Test
    fun `blurs nothing without controls`() {
        assertNull(frostedArea(emptyList(), room = 10f))
    }
}
