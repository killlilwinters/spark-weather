package com.pixelweather.app.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelTinyIcon
import com.pixelweather.core.shaders.PixelLiquidGlassCircleButton

internal val DetailHeaderHeight = 64.dp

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
    val frost = rememberGraphicsLayer()
    LaunchedEffect(frost) { frost.renderEffect = BlurEffect(18f, 18f, TileMode.Clamp) }
    val cell = LocalPixelCell.current

    Box(modifier = Modifier.fillMaxWidth().height(DetailHeaderHeight)) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(DetailHeaderHeight)
                .drawBehind {
                    val amount = (scrolled() / 24.dp.toPx()).coerceIn(0f, 1f)
                    if (amount <= 0f) return@drawBehind
                    frost.record { drawLayer(glass.layer) }
                    frost.alpha = amount
                    clipRect { drawLayer(frost) }
                    drawRect(DetailColors.Sheet, alpha = 0.7f * amount)
                    drawRect(
                        DetailColors.Divider,
                        Offset(0f, size.height - cell),
                        Size(size.width, cell),
                        alpha = amount
                    )
                }
        )
        Row(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 62.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PixelTinyIcon(type = icon, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text = title, style = PixelTheme.typography.metricValueLarge, maxLines = 1)
        }
        PixelLiquidGlassCircleButton(
            onClick = onClose,
            size = 44.dp,
            customBackdropLayer = glass.layer,
            customBackdropRootOrigin = glass.origin(),
            pixelSizePxOverride = glass.pixelSizePx,
            tintAmountOverride = glass.tintAmount,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp)
        ) {
            PixelTinyIcon(type = "close", modifier = Modifier.size(20.dp))
        }
    }
}
