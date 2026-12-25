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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.CurrentWeatherMetrics
import com.sparkweather.core.model.WindUnit
import com.sparkweather.core.shaders.FinePixels
import com.sparkweather.core.shaders.LocalGlassBackdrop
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import com.sparkweather.core.shaders.cellUpTo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The iOS wind compass, measured from a recording. Lengths are fractions of the card's width,
 * angles are clockwise from north. iOS sets its ticks a third of a cell too close for a pixel
 * grid (10/3 degrees), so ours are five degrees apart.
 */
internal object WindCompass {
    const val TICK_STEP_DEG = 5
    const val MAJOR_STEP_DEG = 30
    /** Room on either side of a letter. */
    const val LETTER_GAP_DEG = 11f
    const val INNER = 0.2125f
    const val OUTER = 0.264f
    const val LETTERS = 0.24f
    const val SHAFT_INNER = 0.146f
    const val TIP = 0.2655f
    const val BARB = 0.199f
    const val BARB_HALF = 0.0275f
    const val NOTCH = 0.2125f
    const val DOT = 0.241f
    const val DOT_RADIUS = 0.0255f
    const val CENTRE_ABOVE_BOTTOM = 0.5045f

    /** Where the arrow points: away from [fromDeg], the direction the wind is named after. */
    fun headDeg(fromDeg: Float): Float = ((fromDeg + 180f) % 360f + 360f) % 360f

    fun apart(a: Float, b: Float): Float = abs(((a - b) % 360f + 540f) % 360f - 180f)

    fun hasTick(deg: Int): Boolean = (0 until 4).all { apart(deg.toFloat(), it * 90f) > LETTER_GAP_DEG }

    /** False where the arrow or its dot would lie across the letter. */
    fun showsLetter(letterDeg: Float, fromDeg: Float): Boolean =
        apart(letterDeg, fromDeg) > COVERED_DEG && apart(letterDeg, headDeg(fromDeg)) > COVERED_DEG

    private const val COVERED_DEG = 10f
}

@Composable
internal fun WindBentoCard(
    metrics: CurrentWeatherMetrics,
    windUnit: WindUnit,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val white = PixelWeatherPalette.TextPrimary
    val windLabel = stringResource(windUnit.labelRes())
    val from = metrics.windDirDeg
    val speed = metrics.windSpeedMs?.let { "${windUnit.formatSpeedValue(it)} $windLabel" } ?: NO_VALUE
    val gusts = metrics.windGustMs?.let { "${windUnit.formatSpeedValue(it)} $windLabel" } ?: NO_VALUE
    val dir = from?.let { stringResource(compassShortRes(it)) }
    val spoken = if (dir != null) {
        stringResource(R.string.card_wind_dir_cd, speed, dir, gusts)
    } else {
        stringResource(R.string.card_wind_cd, speed, gusts)
    }
    val cardinals = listOf(
        stringResource(R.string.compass_short_n),
        stringResource(R.string.compass_short_e),
        stringResource(R.string.compass_short_s),
        stringResource(R.string.compass_short_w)
    )

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier
            .aspectRatio(1f)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
            }
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "wind", title = stringResource(R.string.card_wind_title)) },
            modifier = Modifier
                .fillMaxSize()
                // The title at the height of the cards beside it; the compass hangs from the lower edge
                .padding(start = CardPadding, top = MetricCardStyle.Top, end = CardPadding, bottom = MetricCardStyle.Bottom),
            fillBody = true,
            headerPadding = MetricCardStyle.FoldedPadding
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val card = maxWidth + CardPadding * 2
                val cx = maxWidth / 2
                val cy = maxHeight + MetricCardStyle.Bottom - card * WindCompass.CENTRE_ABOVE_BOTTOM
                Spacer(
                    modifier = Modifier.fillMaxSize().drawWithCache {
                        val cell = cellUpTo(px, FinePixels.Dial)
                        val image = compassImage(card.toPx() / cell, from)
                        val side = (image.width * cell).roundToInt()
                        // On whole cells, so the ring stays on the same grid as the glass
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
                cardinals.forEachIndexed { i, letter ->
                    if (from == null || WindCompass.showsLetter(i * 90f, from)) {
                        val a = i * PI.toFloat() / 2f
                        Text(
                            text = letter,
                            style = typo.caption.copy(color = PixelWeatherPalette.TextSecondary),
                            maxLines = 1,
                            modifier = Modifier.centredAt(
                                cx + card * (WindCompass.LETTERS * sin(a)),
                                cy - card * (WindCompass.LETTERS * cos(a))
                            )
                        )
                    }
                }
                Text(
                    text = metrics.windSpeedMs?.let(windUnit::formatSpeedValue) ?: NO_VALUE,
                    style = typo.metricValueLarge.copy(fontSize = 21.sp),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx, cy - card * 0.051f)
                )
                Text(
                    text = windLabel,
                    style = typo.caption.copy(color = white),
                    maxLines = 1,
                    modifier = Modifier.centredAt(cx, cy + card * 0.053f)
                )
                val gustLine = if (dir != null) {
                    stringResource(R.string.card_wind_gusts_dir, gusts, dir)
                } else {
                    stringResource(R.string.card_wind_gusts, gusts)
                }
                Text(
                    text = gustLine,
                    style = MetricText.note.fittedTo(gustLine, maxWidth),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.BottomStart).snug(MetricText.note)
                )
            }
        }
    }
}

private val CardPadding = 16.dp

/** Ring and arrow, one image pixel per virtual pixel, for a card [card] cells wide. */
private fun compassImage(card: Float, fromDeg: Float?): ImageBitmap {
    val half = (card * (WindCompass.DOT + WindCompass.DOT_RADIUS)).roundToInt() + 2
    val side = half * 2
    val pixels = IntArray(side * side)
    val head = WindCompass.headDeg(fromDeg ?: 0f) * PI.toFloat() / 180f
    val shaftHalf = maxOf(card * 0.0065f, 0.95f)
    val minorHalf = 0.55f
    val majorHalf = maxOf(card * 0.0058f, 1f)
    // A thin gap keeps the arrow apart from the ticks it crosses
    val gap = 1.5f

    for (y in 0 until side) for (x in 0 until side) {
        val dx = x + 0.5f - half
        val dy = y + 0.5f - half
        // Along the arrow, positive towards its tip, and across it. In cells
        val along = dx * sin(head) - dy * cos(head)
        val across = abs(dx * cos(head) + dy * sin(head))

        fun arrow(grow: Float): Boolean {
            // Without a direction the ring stands alone
            if (fromDeg == null) return false
            val u = along / card
            val onShaft = across <= shaftHalf + grow &&
                (u in WindCompass.SHAFT_INNER..WindCompass.NOTCH || -u in WindCompass.SHAFT_INNER..WindCompass.DOT)
            val toTip = (WindCompass.TIP * card + grow - along) / ((WindCompass.TIP - WindCompass.BARB) * card)
            // Swept back: the barbs reach further down the shaft than the notch between them
            val barbs = WindCompass.NOTCH - (WindCompass.NOTCH - WindCompass.BARB) * across / (WindCompass.BARB_HALF * card)
            val onHead = toTip >= 0f && across <= toTip * WindCompass.BARB_HALF * card + grow && u >= barbs - grow / card
            val onDot = hypot(along + WindCompass.DOT * card, across) <= WindCompass.DOT_RADIUS * card + grow
            return onShaft || onHead || onDot
        }
        if (arrow(0f)) {
            pixels[y * side + x] = Color.White.toArgb()
            continue
        }
        val r = hypot(dx, dy) / card
        if (r < WindCompass.INNER || r > WindCompass.OUTER || arrow(gap)) continue
        val deg = atan2(dx, -dy) * 180f / PI.toFloat()
        val tick = ((deg / WindCompass.TICK_STEP_DEG).roundToInt() * WindCompass.TICK_STEP_DEG + 360) % 360
        if (!WindCompass.hasTick(tick)) continue
        val isMajor = tick % WindCompass.MAJOR_STEP_DEG == 0
        val off = abs(sin((deg - tick) * PI.toFloat() / 180f)) * r * card
        if (off > if (isMajor) majorHalf else minorHalf) continue
        pixels[y * side + x] = Color.White.copy(alpha = if (isMajor) 0.42f else 0.22f).toArgb()
    }
    return android.graphics.Bitmap
        .createBitmap(pixels, side, side, android.graphics.Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}
