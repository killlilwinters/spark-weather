package com.sunsetweather.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindCompassTest {
    @Test
    fun `arrow points where the wind blows to`() {
        // iOS, wind from the east-southeast: dot beside E, tip beside W
        assertEquals(284f, WindCompass.headDeg(104f), 0f)
        assertEquals(90f, WindCompass.headDeg(270f), 0f)
        assertEquals(180f, WindCompass.headDeg(360f), 0f)
    }

    @Test
    fun `ring leaves room for the letters`() {
        listOf(0, 5, 10, 90, 180, 265, 350, 355).forEach { assertFalse("$it", WindCompass.hasTick(it)) }
        listOf(15, 30, 75, 105, 285, 345).forEach { assertTrue("$it", WindCompass.hasTick(it)) }
    }

    @Test
    fun `letters give way only to an arrow on top of them`() {
        assertTrue(WindCompass.showsLetter(90f, 104f))
        assertTrue(WindCompass.showsLetter(270f, 104f))
        assertFalse(WindCompass.showsLetter(90f, 92f))
        assertFalse(WindCompass.showsLetter(270f, 92f))
        assertFalse(WindCompass.showsLetter(0f, 357f))
    }
}
