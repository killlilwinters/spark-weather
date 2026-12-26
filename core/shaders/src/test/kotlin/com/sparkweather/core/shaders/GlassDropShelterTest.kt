package com.sparkweather.core.shaders

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassDropShelterTest {
    private val shelter = GlassDropShelter()

    private fun take(vararg cards: CardWeatherBounds, origin: Offset = Offset.Zero) =
        shelter.take(cards.toList(), origin, width = 1000f, height = 2000f)

    @Test
    fun `cards are measured from the corner of the screen they are on`() {
        take(CardWeatherBounds(Rect(60f, 500f, 960f, 900f), 80f), origin = Offset(10f, 100f))
        assertEquals(1, shelter.count)
        assertArrayEquals(floatArrayOf(50f, 400f, 950f, 800f), shelter.rects.copyOf(4), 0f)
        assertEquals(80f, shelter.radii[0], 0f)
    }

    @Test
    fun `cards out of view and cards without a place cover nothing`() {
        take(
            CardWeatherBounds(Rect.Zero, 80f),
            CardWeatherBounds(Rect(1000f, 0f, 1900f, 400f), 80f),
            CardWeatherBounds(Rect(0f, 2000f, 900f, 2400f), 80f),
            CardWeatherBounds(Rect(0f, -400f, 900f, 0f), 80f)
        )
        assertEquals(0, shelter.count)
        assertTrue(shelter.rects.all { it == 0f })
    }

    @Test
    fun `a card that has left no longer covers`() {
        val card = CardWeatherBounds(Rect(0f, 0f, 900f, 400f), 80f)
        take(card, CardWeatherBounds(Rect(0f, 500f, 900f, 900f), 80f))
        take(card)
        assertEquals(1, shelter.count)
        assertTrue(shelter.rects.drop(4).all { it == 0f })
        assertEquals(0f, shelter.radii[1], 0f)
    }

    @Test
    fun `what is left of a card under the header keeps corners that fit`() {
        take(CardWeatherBounds(Rect(0f, 300f, 900f, 360f), 80f))
        assertEquals(30f, shelter.radii[0], 0f)
    }

    @Test
    fun `more cards than there is room for do no harm`() {
        take(*Array(GlassDropShelter.MOST_CARDS + 5) { CardWeatherBounds(Rect(0f, 0f, 100f, 100f), 10f) })
        assertEquals(GlassDropShelter.MOST_CARDS, shelter.count)
    }
}
