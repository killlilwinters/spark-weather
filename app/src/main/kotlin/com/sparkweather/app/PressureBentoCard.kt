package com.sparkweather.app

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.CurrentWeatherMetrics
import com.sparkweather.core.shaders.FinePixels
import com.sparkweather.core.shaders.LocalGlassBackdrop
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import com.sparkweather.core.shaders.cellUpTo
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The iOS barometer, measured from a recording: 43 ticks six degrees apart, the ones around the
 * needle lit, with the trend above the reading. Lengths are fractions of the card's width.
 */
internal object PressureGauge {
    const val TICK_STEP_DEG = 6f
    const val HALF_SWEEP_DEG = 126f
    const val GLOW_DEG = 19f
    const val INNER = 0.287f
    const val OUTER = 0.351f
    const val NEEDLE_INNER = 0.262f
    const val NEEDLE_OUTER = 0.366f
    const val CENTRE_ABOVE_BOTTOM = 0.42f

    /** iOS points straight up at the standard atmosphere and to 24 degrees at 1024 hPa. */
    private const val STANDARD_HPA = 1013.25f
    private const val DEG_PER_HPA = 2.23f

    /** Needle angle, clockwise from straight up. */
    fun needleDeg(hpa: Float): Float =
        ((hpa - STANDARD_HPA) * DEG_PER_HPA).coerceIn(-HALF_SWEEP_DEG, HALF_SWEEP_DEG)

    /** 0 for a plain tick, up to 1 right beside the needle. */
    fun glow(tickDeg: Float, needleDeg: Float): Float =
        (1f - abs(tickDeg - needleDeg) / GLOW_DEG).coerceIn(0f, 1f)
}

@Composable
internal fun PressureBentoCard(
    metrics: CurrentWeatherMetrics,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val hpa = metrics.pressureHpa?.toFloat()
    val white = PixelWeatherPalette.TextPrimary
    val trend = metrics.pressureTrend
    val trendLabel = pressureTrendInlineRes(trend)?.let { stringResource(it) }
    val spoken = if (trendLabel != null) {
        stringResource(R.string.card_pressure_trend_cd, units.pressureText(hpa), trendLabel)
    } else {
        stringResource(R.string.card_pressure_cd, units.pressureText(hpa))
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier
            .aspectRatio(1f)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "pressure", title = stringResource(R.string.card_pressure_title)) },
            modifier = Modifier
                .fillMaxSize()
                // The title at the height of the cards beside it; the gauge hangs from the lower edge
                .padding(start = CardPadding, top = MetricCardStyle.Top, end = CardPadding, bottom = CardPadding),
            fillBody = true,
            headerPadding = MetricCardStyle.FoldedPadding
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val card = maxWidth + CardPadding * 2
                val cx = maxWidth / 2
                val cy = maxHeight + CardPadding - card * PressureGauge.CENTRE_ABOVE_BOTTOM
                Spacer(
                    modifier = Modifier.fillMaxSize().drawWithCache {
                        val cell = cellUpTo(px, FinePixels.Dial)
                        val image = gaugeImage(card.toPx() / cell, hpa?.let(PressureGauge::needleDeg), trend)
                        val side = (image.width * cell).roundToInt()
                        // On whole cells, so the gauge stays on the same grid as the glass
                        val left = (((cx.toPx() - side / 2f) / cell).roundToInt() * cell).roundToInt()
                        val top = (((cy.toPx() - side / 2f) / cell).roundToInt() * cell).roundToInt()
                        onDrawBehind {
                            drawImage(
                                image = image,
                                dstOffset = IntOffset(left, top),
                                dstSize = IntSize(side, side),
                                filterQuality = FilterQuality.None
                            )
                        }
                    }
                )
                Text(
                    text = units.pressureNumber(hpa),
                    style = typo.metricValueLarge.copy(fontSize = 21.sp),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx, cy - card * 0.022f)
                )
                Text(
                    text = units.pressureLabel,
                    style = typo.caption.copy(color = white),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx, cy + card * 0.095f)
                )
                Text(
                    text = stringResource(R.string.card_pressure_low),
                    style = typo.caption.copy(color = white),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx - card * 0.2f, cy + card * 0.297f)
                )
                Text(
                    text = stringResource(R.string.card_pressure_high),
                    style = typo.caption.copy(color = white),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx + card * 0.19f, cy + card * 0.297f)
                )
            }
        }
    }
}

private val CardPadding = 16.dp
private const val NEEDLE_CLEARANCE_DEG = 4f

/** Places the middle of the content at [x], [y] of the parent. */
internal fun Modifier.centredAt(x: Dp, y: Dp): Modifier = offset(x, y).layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(0, 0) { placeable.place(-placeable.width / 2, -placeable.height / 2) }
}

/** Ring, needle and trend sign, one image pixel per virtual pixel, for a card [card] cells wide. */
private fun gaugeImage(card: Float, needleDeg: Float?, trend: String?): ImageBitmap {
    val half = (card * PressureGauge.NEEDLE_OUTER).roundToInt() + 2
    val side = half * 2
    val pixels = IntArray(side * side)
    val tickHalf = maxOf(card * 0.0058f, 0.75f)
    val needleHalf = maxOf(card * 0.0125f, 1.25f)
    val ticks = (PressureGauge.HALF_SWEEP_DEG / PressureGauge.TICK_STEP_DEG).roundToInt()

    for (y in 0 until side) for (x in 0 until side) {
        val dx = x + 0.5f - half
        val dy = y + 0.5f - half
        val r = hypot(dx, dy) / card
        if (r < PressureGauge.NEEDLE_INNER || r > PressureGauge.NEEDLE_OUTER) continue
        val deg = (atan2(dx, -dy) * 180f / PI.toFloat())
        fun across(target: Float) = abs(sin((deg - target) * PI.toFloat() / 180f)) * r * card
        if (needleDeg != null && abs(deg - needleDeg) < 30f && across(needleDeg) <= needleHalf) {
            pixels[y * side + x] = Color.White.toArgb()
            continue
        }
        if (r < PressureGauge.INNER || r > PressureGauge.OUTER) continue
        val tick = (deg / PressureGauge.TICK_STEP_DEG).roundToInt().coerceIn(-ticks, ticks) * PressureGauge.TICK_STEP_DEG
        // A tick the needle would cover in part is left out whole, so no slivers show beside it
        if (across(tick) > tickHalf || needleDeg != null && abs(tick - needleDeg) < NEEDLE_CLEARANCE_DEG) continue
        val alpha = 0.22f + 0.70f * (needleDeg?.let { PressureGauge.glow(tick, it) } ?: 0f)
        pixels[y * side + x] = Color.White.copy(alpha = alpha).toArgb()
    }

    // Trend sign: an equals sign when steady, otherwise an arrow
    val signY = half - (card * 0.134f).roundToInt()
    val signHalf = (card * 0.043f).roundToInt().coerceAtLeast(4)
    val bar = (card * 0.017f).roundToInt().coerceAtLeast(2)
    fun fill(x0: Int, y0: Int, w: Int, h: Int) {
        for (y in y0 until y0 + h) for (x in x0 until x0 + w) pixels[y * side + x] = Color.White.toArgb()
    }
    if (trend != null) {
        val up = when (trend) {
            "Rising" -> true
            "Falling" -> false
            else -> null
        }
        if (up == null) {
            val apart = (card * 0.0215f).roundToInt()
            fill(half - signHalf, signY - apart - bar / 2, signHalf * 2, bar)
            fill(half - signHalf, signY + apart - bar / 2, signHalf * 2, bar)
        } else {
            val stem = bar + bar % 2
            fill(half - stem / 2, signY - signHalf, stem, signHalf * 2)
            for (i in 0 until signHalf) {
                val y = if (up) signY - signHalf + i else signY + signHalf - 1 - i
                val thick = minOf(stem, signHalf)
                fill(half - 1 - i, y, thick, 1)
                fill(half + 1 + i - thick, y, thick, 1)
            }
        }
    }
    return android.graphics.Bitmap
        .createBitmap(pixels, side, side, android.graphics.Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}
