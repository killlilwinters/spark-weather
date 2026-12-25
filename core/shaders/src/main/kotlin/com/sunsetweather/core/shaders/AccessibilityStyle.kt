package com.sunsetweather.core.shaders

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * How the shared components should draw for the user's accessibility settings. The defaults are the
 * app's normal look.
 *
 * [reduceTransparency]: glass is near-opaque and refracts nothing.
 * [reduceMotion]: the sky stands still, nothing falls or flashes, large moves become short fades.
 * [increaseContrast]: denser card glass with a hard edge. Text colours are the theme's job.
 */
@Immutable
data class AccessibilityStyle(
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
    val increaseContrast: Boolean = false
)

val LocalAccessibilityStyle = staticCompositionLocalOf { AccessibilityStyle() }
