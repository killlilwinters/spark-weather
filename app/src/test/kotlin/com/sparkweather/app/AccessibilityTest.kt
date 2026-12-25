package com.sparkweather.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.shaders.AccessibilityStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityTest {
    @Test
    fun defaultsLeaveTheAppAsItWas() {
        assertEquals(AccessibilityStyle(), accessibilityStyle(AppPreferences(), animatorDurationScale = 1f))
    }

    @Test
    fun removedSystemAnimationsReduceMotionOnTheirOwn() {
        assertTrue(accessibilityStyle(AppPreferences(), animatorDurationScale = 0f).reduceMotion)
        assertTrue(!accessibilityStyle(AppPreferences(), animatorDurationScale = 0.5f).reduceMotion)
        assertTrue(accessibilityStyle(AppPreferences(reduceMotion = true), animatorDurationScale = 1f).reduceMotion)
    }

    @Test
    fun temperaturesAreSpokenInWords() {
        val en = TestAppStrings.english()
        assertEquals("minus 3 degrees", spokenTemp("-3°", en))
        assertEquals("14 degrees", spokenTemp("14°", en))
    }

    @Test
    fun contrastTextReachesFourAndAHalfToOne() {
        // The worst a sky can put behind dense card glass, and behind the dimmed sky itself
        val card = Color(0xFF121A25).copy(alpha = 0.85f).compositeOver(Color.White)
        val dimmedSky = Color(0xA6060B12).compositeOver(Color.White)
        for (background in listOf(card, dimmedSky)) {
            assertTrue(contrast(PixelWeatherPalette.TextPrimary, background) >= 4.5f)
            assertTrue(contrast(PixelWeatherPalette.ContrastTextSecondary, background) >= 4.5f)
            assertTrue(contrast(PixelWeatherPalette.ContrastTextMuted, background) >= 4.5f)
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val light = maxOf(a.luminance(), b.luminance())
        val dark = minOf(a.luminance(), b.luminance())
        return (light + 0.05f) / (dark + 0.05f)
    }
}
