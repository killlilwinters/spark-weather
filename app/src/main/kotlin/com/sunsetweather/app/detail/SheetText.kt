package com.sunsetweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme

/**
 * Text on the detail sheets, which is larger than the theme's: the theme's sizes suit the cards on
 * the main screen and the widgets. Each follows the chosen typography, pixel or easier-to-read.
 */
internal object SheetText {
    val body: TextStyle
        @Composable get() = PixelTheme.typography.body.let { it.copy(fontSize = it.fontSize * 1.12f, lineHeight = 24.sp) }

    /** A section heading. */
    val heading: TextStyle
        @Composable get() = PixelTheme.typography.heading.copy(fontSize = 23.sp, lineHeight = 28.sp)

    /** A label or figure in a row of a card. */
    val row: TextStyle
        @Composable get() = PixelTheme.typography.metricValue.let {
            it.copy(fontSize = it.fontSize * 1.1f, lineHeight = 22.sp)
        }

    /** The grey line under a heading or a large figure. */
    val subtitle: TextStyle
        @Composable get() = PixelTheme.typography.caption.let {
            it.copy(fontSize = it.fontSize * 1.15f, lineHeight = 20.sp, color = DetailColors.Muted)
        }

    /** Explanations under a chart or control, and chart legends. */
    val note: TextStyle
        @Composable get() = PixelTheme.typography.caption.let {
            it.copy(fontSize = it.fontSize * 1.06f, lineHeight = 18.sp, color = DetailColors.Muted)
        }

    val date: TextStyle
        @Composable get() = PixelTheme.typography.sectionLabel.let {
            it.copy(fontSize = it.fontSize * 1.22f, lineHeight = 22.sp)
        }
}
