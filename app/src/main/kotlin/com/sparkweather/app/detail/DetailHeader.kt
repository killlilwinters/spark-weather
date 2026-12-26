package com.sparkweather.app.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.fittedTo
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import com.sparkweather.core.shaders.glassButtonTint

internal val DetailHeaderHeight = 68.dp

/** The title and the button sit a little below the middle of the header. */
internal val HeaderCentre = 37.dp

/** How far past the close button the glass can look. */
private val LensMargin = 8.dp

/**
 * Close button, icon and title, over a frosted strip that fades in as [scrolled] content passes
 * underneath. [glass] is the sheet content being refracted and blurred.
 */
@Composable
internal fun DetailHeader(
    icon: String,
    title: String,
    glass: SheetGlass,
    scrolled: () -> Int,
    onClose: () -> Unit
) {
    // Effects run over everything their source draws, so each gets a clipped copy of just the content
    // under it. Fed the whole sheet, they cost tens of milliseconds whenever anything in it moved.
    val frost = rememberGraphicsLayer()
    val lens = rememberGraphicsLayer()
    LaunchedEffect(frost, lens) {
        frost.renderEffect = BlurEffect(18f, 18f, TileMode.Clamp)
        frost.clip = true
        lens.clip = true
    }
    val cell = LocalPixelCell.current
    val closeCd = stringResource(R.string.action_close)

    Box(modifier = Modifier.fillMaxWidth().height(DetailHeaderHeight)) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(DetailHeaderHeight)
                .drawBehind {
                    val amount = (scrolled() / 24.dp.toPx()).coerceIn(0f, 1f)
                    if (amount > 0f) {
                        frost.record { drawLayer(glass.layer) }
                        frost.alpha = amount
                    }

                    // What the close button sits on: the content, frosted once it scrolls under. The
                    // copy shares the content's top left corner, so the button needs no other offset.
                    val side = DetailHeaderHeight.roundToPx() + LensMargin.roundToPx()
                    lens.record(size = IntSize(side, side)) {
                        drawLayer(glass.layer)
                        if (amount > 0f) {
                            drawLayer(frost)
                            drawRect(DetailColors.Sheet, alpha = 0.7f * amount)
                        }
                    }

                    if (amount <= 0f) return@drawBehind
                    drawLayer(frost)
                    drawRect(DetailColors.Sheet, alpha = 0.7f * amount)
                    drawRect(
                        DetailColors.Divider,
                        Offset(0f, size.height - cell),
                        Size(size.width, cell),
                        alpha = amount
                    )
                }
        )
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = HeaderCentre - DetailHeaderHeight / 2)
                .padding(horizontal = 62.dp)
        ) {
            val room = maxWidth - 28.dp
            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                PixelTinyIcon(type = icon, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(text = title, style = PixelTheme.typography.heading.fittedTo(title, room), maxLines = 1, softWrap = false)
            }
        }
        PixelLiquidGlassCircleButton(
            onClick = onClose,
            size = 44.dp,
            customBackdropLayer = lens,
            customBackdropRootOrigin = glass.origin(),
            pixelSizePxOverride = glass.pixelSizePx,
            tintAmountOverride = glass.tintAmount,
            customTint = glassButtonTint(glass.tintAmount),
            modifier = Modifier
                .padding(start = SheetMargin, top = HeaderCentre - 22.dp)
                .semantics { contentDescription = closeCd }
        ) {
            PixelTinyIcon(type = "close", modifier = Modifier.size(20.dp))
        }
    }
}
