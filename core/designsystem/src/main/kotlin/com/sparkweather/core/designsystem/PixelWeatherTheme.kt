package com.sparkweather.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sparkweather.core.model.TypographyMode

private val DotGothicFamily = FontFamily(
    Font(resId = R.font.dotgothic16_regular, weight = FontWeight.Normal)
)

@OptIn(ExperimentalTextApi::class)
private val InterFamily = FontFamily(
    Font(
        resId = R.font.inter_var,
        weight = FontWeight.Light,
        variationSettings = FontVariation.Settings(FontVariation.weight(350))
    ),
    Font(
        resId = R.font.inter_var,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        resId = R.font.inter_var,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        resId = R.font.inter_var,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = R.font.inter_var,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    )
)

@Immutable
data class PixelWeatherTypography(
    val kicker: TextStyle,
    val cityTitle: TextStyle,
    val heroTemp: TextStyle,
    val heroCondition: TextStyle,
    val heroMeta: TextStyle,
    val cardHeader: TextStyle,
    val heading: TextStyle,
    val sectionLabel: TextStyle,
    val metricValue: TextStyle,
    val metricValueLarge: TextStyle,
    val body: TextStyle,
    val caption: TextStyle,
    val precipAccent: TextStyle
)

object PixelWeatherPalette {
    /**
     * Set by [PixelWeatherTheme] from the Increase Contrast setting. It is snapshot state, so
     * whatever reads the colours below, draw lambdas included, repaints when it changes.
     */
    var increaseContrast by mutableStateOf(false)
        internal set

    val TextPrimary = Color(0xFFF6FAFF)
    val StandardTextSecondary = Color(0xFFDDE7F2)
    val StandardTextMuted = Color(0xFFB5C7D9)

    /** A third step for what only names a card or repeats itself: titles, the lows, a unit in every row. */
    val StandardTextFaint = Color(0x80DDE7F2)
    val ContrastTextSecondary = Color(0xFFF2F7FF)
    val ContrastTextMuted = Color(0xFFDCE7F3)
    val TextSecondary: Color get() = if (increaseContrast) ContrastTextSecondary else StandardTextSecondary
    val TextMuted: Color get() = if (increaseContrast) ContrastTextMuted else StandardTextMuted
    val TextFaint: Color get() = if (increaseContrast) ContrastTextMuted else StandardTextFaint
    val RainBlue = Color(0xFF7CD4FF)
    val TempBarStart = Color(0xFF5DC4FF)
    val TempBarEnd = Color(0xFF9DE6FF)
    val WindBarStart = Color(0xFF47C7B2)
    val WindBarEnd = Color(0xFF8EF0DF)
    val TrackBg = Color(0x88101822)
    val Divider: Color get() = if (increaseContrast) Color(0x80FFFFFF) else Color(0x26FFFFFF)
    val TextShadow = Color(0xC80A1118)
}

fun buildPixelWeatherTypography(
    mode: TypographyMode,
    increaseContrast: Boolean = false
): PixelWeatherTypography {
    // Not read from the palette flag, which the theme only sets after this composition
    val secondary = if (increaseContrast) {
        PixelWeatherPalette.ContrastTextSecondary
    } else {
        PixelWeatherPalette.StandardTextSecondary
    }
    val muted = if (increaseContrast) PixelWeatherPalette.ContrastTextMuted else PixelWeatherPalette.StandardTextMuted
    val bodyFamily = when (mode) {
        TypographyMode.CRISP_PIXEL_SANS -> DotGothicFamily
        TypographyMode.HYBRID_PIXEL_SANS -> InterFamily
    }
    val isPixelBody = mode == TypographyMode.CRISP_PIXEL_SANS

    return PixelWeatherTypography(
        // Tall, slender, high-DPI iOS-proportioned hero & headers (quantized via PixelQuantizedBox!)
        kicker = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            letterSpacing = 0.9.sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        cityTitle = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 34.sp,
            lineHeight = 40.sp,
            letterSpacing = (-0.4).sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        heroTemp = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Light,
            fontSize = 92.sp,
            lineHeight = 92.sp,
            letterSpacing = (-3.2).sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        heroCondition = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 21.sp,
            lineHeight = 25.sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        heroMeta = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            color = if (increaseContrast) secondary else Color(0xFFD0DFEE)
        ),
        // Headings stay pixelated in both modes; only the smaller text changes family
        cardHeader = TextStyle(
            fontFamily = DotGothicFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            letterSpacing = 1.0.sp,
            color = if (increaseContrast) muted else PixelWeatherPalette.StandardTextFaint
        ),
        heading = TextStyle(
            fontFamily = DotGothicFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        sectionLabel = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = if (isPixelBody) FontWeight.Normal else FontWeight.Medium,
            fontSize = if (isPixelBody) 14.sp else 13.sp,
            lineHeight = 18.sp,
            color = secondary
        ),
        metricValue = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = if (isPixelBody) FontWeight.Normal else FontWeight.SemiBold,
            fontSize = if (isPixelBody) 16.sp else 15.sp,
            lineHeight = 20.sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        metricValueLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = if (isPixelBody) FontWeight.Normal else FontWeight.SemiBold,
            fontSize = if (isPixelBody) 20.sp else 19.sp,
            lineHeight = 24.sp,
            color = PixelWeatherPalette.TextPrimary
        ),
        body = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = if (isPixelBody) 15.sp else 14.sp,
            lineHeight = 20.sp,
            color = secondary
        ),
        caption = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = if (isPixelBody) FontWeight.Normal else FontWeight.Medium,
            fontSize = if (isPixelBody) 13.sp else 12.sp,
            lineHeight = 16.sp,
            color = muted
        ),
        precipAccent = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = if (isPixelBody) FontWeight.Normal else FontWeight.SemiBold,
            fontSize = if (isPixelBody) 13.sp else 12.sp,
            lineHeight = 16.sp,
            color = PixelWeatherPalette.RainBlue
        )
    )
}

val LocalPixelWeatherTypography = staticCompositionLocalOf {
    buildPixelWeatherTypography(TypographyMode.CRISP_PIXEL_SANS)
}

@Composable
fun PixelWeatherTheme(
    typographyMode: TypographyMode = TypographyMode.CRISP_PIXEL_SANS,
    increaseContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    val typography = buildPixelWeatherTypography(typographyMode, increaseContrast)
    SideEffect { PixelWeatherPalette.increaseContrast = increaseContrast }
    CompositionLocalProvider(
        LocalPixelWeatherTypography provides typography,
        content = content
    )
}

object PixelTheme {
    val typography: PixelWeatherTypography
        @Composable get() = LocalPixelWeatherTypography.current
}
