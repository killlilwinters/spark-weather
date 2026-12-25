package com.sunsetweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.PixelLiquidGlassSurface
import kotlin.math.roundToInt

internal class MenuItem(
    val label: String,
    val subtitle: String? = null,
    val icon: String? = null,
    /** Short text standing in for the icon, such as "°C". */
    val glyph: String? = null,
    /** Starts a new group. */
    val dividerBefore: Boolean = false
)

/** A menu to open beside [anchor] (root coordinates). */
internal class MenuSpec(
    val anchor: Rect,
    val items: List<MenuItem>,
    val selected: Int,
    val onSelect: (Int) -> Unit
)

/** What a piece of glass on the sheet refracts, and the user's glass settings. */
internal class SheetGlass(
    val layer: GraphicsLayer,
    val origin: () -> Offset,
    val pixelSizePx: Float,
    val tintAmount: Float
)

private val SwallowScroll = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}

/** Liquid Glass dropdown over the sheet; taps outside and back close it. */
@Composable
internal fun GlassMenuOverlay(spec: MenuSpec, glass: SheetGlass, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val appear = remember(spec) { Animatable(0f) }
    val reduceMotion = LocalAccessibilityStyle.current.reduceMotion
    LaunchedEffect(spec) {
        appear.animateTo(1f, if (reduceMotion) tween(120) else spring(dampingRatio = 0.72f, stiffness = 600f))
    }
    val origin = glass.origin()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onDismiss)
            // Drags on or around the menu must not pull the sheet down underneath it
            .nestedScroll(SwallowScroll)
            .draggable(rememberDraggableState { }, Orientation.Vertical)
    ) {
        val opensUp = remember(spec) { BooleanArray(1) }
        Layout(
            content = {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val t = appear.value
                        alpha = t.coerceIn(0f, 1f)
                        val scale = if (reduceMotion) 1f else 0.6f + 0.4f * t
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(1f, if (opensUp[0]) 1f else 0f)
                    }
                ) { MenuPanel(spec, glass, onDismiss) }
            }
        ) { measurables, constraints ->
            val margin = 12.dp.roundToPx()
            val panel = measurables.single().measure(
                constraints.copy(
                    minWidth = 0,
                    minHeight = 0,
                    maxWidth = constraints.maxWidth - 2 * margin,
                    maxHeight = constraints.maxHeight - 2 * margin
                )
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                val anchor = spec.anchor.translate(-origin)
                val x = (anchor.right.roundToInt() - panel.width)
                    .coerceIn(margin, constraints.maxWidth - panel.width - margin)
                val fitsBelow = anchor.top + panel.height <= constraints.maxHeight - margin
                opensUp[0] = !fitsBelow
                val y = if (fitsBelow) anchor.top.roundToInt() else anchor.bottom.roundToInt() - panel.height
                panel.place(x, y.coerceIn(margin, constraints.maxHeight - panel.height - margin))
            }
        }
    }
}

@Composable
private fun MenuPanel(spec: MenuSpec, glass: SheetGlass, onDismiss: () -> Unit) {
    val typo = PixelTheme.typography
    PixelLiquidGlassSurface(
        cornerRadius = 24.dp,
        customBackdropLayer = glass.layer,
        customBackdropRootOrigin = glass.origin(),
        pixelSizePxOverride = glass.pixelSizePx,
        tintAmountOverride = glass.tintAmount,
        maxLumaSdrOverride = 0.4f,
        isCompactPill = false,
        customTint = Color(0x99212833),
        blurScale = 1f,
        modifier = Modifier.width(236.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Enough body that text behind the glass never competes with the labels
                .pixelBackground(
                    if (LocalAccessibilityStyle.current.reduceTransparency) Color(0xFF232A35) else Color(0xEB232A35),
                    24.dp
                )
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            spec.items.forEachIndexed { index, item ->
                if (item.dividerBefore) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 5.dp)) { PixelDivider() }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(interactionSource = null, indication = null) {
                            onDismiss()
                            spec.onSelect(index)
                        }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(14.dp)) {
                        if (index == spec.selected) PixelTinyIcon("check", modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    if (item.icon != null) {
                        PixelTinyIcon(item.icon, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                    } else if (item.glyph != null) {
                        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                            Text(text = item.glyph, style = typo.metricValue, color = PixelWeatherPalette.TextPrimary)
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = item.label, style = typo.metricValue, color = PixelWeatherPalette.TextPrimary)
                        if (item.subtitle != null) {
                            Text(text = item.subtitle, style = typo.caption.copy(color = DetailColors.Muted))
                        }
                    }
                }
            }
        }
    }
}
