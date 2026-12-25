package com.sparkweather.core.shaders

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** Where a morph happens, in px of the overlay that holds it. All three lie on one pixel grid. */
data class GlassMenuPlace(val button: Rect, val menu: Rect, val stage: IntRect) {
    /** The stage's own node also holds the pictures its shader reads. */
    val atlasSize: IntSize
        get() = IntSize(stage.width, 4 * stage.height + ceil(button.height).toInt())

    companion object {
        /** Room for the overshoot and the shadow. */
        private val Margin = 40.dp

        /**
         * Moves [menu] on to the grid of [cell] px that starts at the corner of [button]. A menu that
         * [isPulled] gets room to be stretched away from its button.
         */
        fun of(
            button: Rect,
            menu: Rect,
            bounds: IntSize,
            cell: Float,
            density: Float,
            isPulled: Boolean = false
        ): GlassMenuPlace {
            val dx = button.left + ((menu.left - button.left) / cell).roundToInt() * cell
            val dy = button.top + ((menu.top - button.top) / cell).roundToInt() * cell
            val placed = Rect(Offset(dx, dy), menu.size)
            val margin = Margin.value * density
            // By whole dither tiles, so the button's rim keeps its pattern when it is swapped for this
            val tile = 8f * cell
            fun gridDown(from: Float, to: Float) = from - floor((from - to.coerceAtLeast(0f)) / tile) * tile
            val room = if (isPulled) placed.size * GlassMenuStretch.Room else Size.Zero
            val holdsRight = button.center.x >= placed.center.x
            val holdsTop = button.center.y <= placed.center.y
            val left = gridDown(
                button.left,
                min(button.left, placed.left - if (holdsRight) room.width else 0f) - margin
            )
            val top = gridDown(
                button.top,
                min(button.top, placed.top - if (holdsTop) 0f else room.height) - margin
            )
            val right = maxOf(button.right, placed.right + if (holdsRight) 0f else room.width) + margin
            val bottom = maxOf(button.bottom, placed.bottom + if (holdsTop) room.height else 0f) + margin
            return GlassMenuPlace(
                button = button,
                menu = placed,
                stage = IntRect(
                    left.roundToInt(),
                    top.roundToInt(),
                    ceil(right).toInt().coerceAtMost(bounds.width),
                    ceil(bottom).toInt().coerceAtMost(bounds.height)
                )
            )
        }
    }
}

/** What the glass of a menu is drawn from; the caller records [rows] and [glyph]. */
@Stable
class GlassMenuLayers internal constructor(
    val rows: GraphicsLayer,
    val glyph: GraphicsLayer,
    internal val sharp: GraphicsLayer,
    internal val frostSource: GraphicsLayer,
    internal val frost: GraphicsLayer,
    internal val softRowsSource: GraphicsLayer,
    internal val softRows: GraphicsLayer
)

@Composable
fun rememberGlassMenuLayers(): GlassMenuLayers {
    val rows = rememberGraphicsLayer()
    val glyph = rememberGraphicsLayer()
    val sharp = rememberGraphicsLayer()
    val frostSource = rememberGraphicsLayer()
    val frost = rememberGraphicsLayer()
    val softRowsSource = rememberGraphicsLayer()
    val softRows = rememberGraphicsLayer()
    return remember(rows, glyph, sharp, frostSource, frost, softRowsSource, softRows) {
        // Kept as textures: a frame of the morph then costs one pass of the shader and no blur
        listOf(rows, glyph, sharp, frost, softRows).forEach {
            it.compositingStrategy = CompositingStrategy.Offscreen
        }
        GlassMenuLayers(rows, glyph, sharp, frostSource, frost, softRowsSource, softRows)
    }
}

/** The glass button a menu grows out of, as it looks at rest. */
class MenuButtonGlass(
    val radiusPx: Float,
    val tint: Color,
    val tintAmount: Float,
    val maxLuma: Float,
    /** Blur in the button's own backdrop that the menu's does not have. */
    val softnessPx: Float
)

/**
 * The glass of [morph], drawn once per change: at rest nothing here is redrawn. Give it the size of
 * [GlassMenuPlace.atlasSize] and put it at the corner of [GlassMenuPlace.stage]. [backdrop] and the
 * overlay that holds the stage share their corner.
 */
@Composable
fun PixelGlassMenuStage(
    morph: GlassMenuMorph,
    place: () -> GlassMenuPlace?,
    layers: GlassMenuLayers,
    touch: GlassMenuTouch,
    backdrop: GraphicsLayer,
    pixelSizePx: Float,
    tintAmount: Float,
    /** Null if the menu grows out of something without glass. */
    button: MenuButtonGlass?,
    modifier: Modifier = Modifier
) {
    val shader = remember { createGlassMenuShader() }
    val frame = remember { GlassMenuFrame() }
    val tint = tintAmount.coerceIn(0f, 1f)
    val buttonTint = (button?.tintAmount ?: tint).coerceIn(0f, 1f)
    val accessibility = LocalAccessibilityStyle.current
    val isSolid = accessibility.reduceTransparency
    val hdr = LocalHdrLight.current
    GlassTouchLight { touch.glow > 0f }

    key(hdr.layerEpoch) { Spacer(
        modifier = modifier
            // Only the first entry of the atlas is a picture; the rest is what it is made from
            .drawWithContent {
                val now = place() ?: return@drawWithContent
                clipRect(0f, 0f, size.width, now.stage.height.toFloat()) {
                    this@drawWithContent.drawContent()
                }
            }
            .graphicsLayer {
                morph.revision
                touch.revision
                val now = place() ?: return@graphicsLayer
                val stage = now.stage
                val corner = Offset(stage.left.toFloat(), stage.top.toFloat())
                val menu = now.menu.translate(-corner)
                // The glass itself is another shape then, so its rim and what it bends stay on the grid
                val pulled = GlassMenuStretch.stretched(menu, now.button.translate(-corner), touch.pull)
                morph.shape(
                    frame = frame,
                    from = now.button.translate(-corner),
                    fromRadius = button?.radiusPx ?: (now.button.minDimension / 2f),
                    to = if (pulled == menu) menu else pulled.onGrid(menu.topLeft, pixelSizePx),
                    toRadius = MenuCorner.toPx(),
                    hasGlassButton = button != null,
                    cell = pixelSizePx,
                    density = density
                )
                val finger = touch.position - corner
                with(shader) {
                    setFloatUniform("uStage", stage.width.toFloat(), stage.height.toFloat())
                    setFloatUniform("uDensity", density)
                    setFloatUniform("uPixelSize", pixelSizePx)
                    val hasButton = frame.button.width > 0f
                    setFloatUniform("uButtonCenter", frame.button.center.x, frame.button.center.y)
                    setFloatUniform(
                        "uButtonHalf",
                        if (hasButton) frame.button.width / 2f else 0f,
                        if (hasButton) frame.button.height / 2f else 0f
                    )
                    setFloatUniform("uButtonRadius", frame.buttonRadius)
                    setFloatUniform("uMenuCenter", frame.droplet.center.x, frame.droplet.center.y)
                    setFloatUniform("uMenuHalf", frame.droplet.width / 2f, frame.droplet.height / 2f)
                    setFloatUniform("uMenuRadius", frame.dropletRadius)
                    setFloatUniform("uNeck", frame.neck)
                    setFloatUniform("uPlatter", frame.platter)
                    setFloatUniform("uFrost", frame.frost)
                    setFloatUniform("uVisibility", frame.visibility)
                    setFloatUniform("uFlush", frame.flush)
                    setFloatUniform("uRowShift", frame.rowShift.x, frame.rowShift.y)
                    val shrink = Size(menu.width / pulled.width, menu.height / pulled.height)
                    setFloatUniform("uRowScale", shrink.width, shrink.height)
                    setFloatUniform(
                        "uRowOrigin",
                        menu.left - pulled.left * shrink.width,
                        menu.top - pulled.top * shrink.height
                    )
                    val light = touch.light
                    val isLit = light != null && touch.glow > 0.004f
                    setFloatUniform("uLight", if (isLit) LightOnRow * touch.glow else 0f)
                    if (light != null) {
                        setFloatUniform("uLightCenter", menu.left + light.center.x, menu.top + light.center.y)
                        setFloatUniform("uLightHalf", light.width / 2f, light.height / 2f)
                        setFloatUniform("uLightRadius", min(LightCorner.toPx(), light.height / 2f))
                    }
                    setFloatUniform("uRows", frame.rows)
                    setFloatUniform("uRowBlur", frame.rowBlur)
                    setFloatUniform("uWarp", if (isSolid) 0f else frame.warp)
                    setFloatUniform("uGlyphSize", now.button.width, now.button.height)
                    setFloatUniform("uGlyph", frame.glyph)
                    setFloatUniform("uTouch", finger.x, finger.y)
                    setFloatUniform("uGlow", GlassPanelStyle.Glow * touch.glow)
                    setFloatUniform("uShineMost", GlassGlow.ICON_FILL)
                    setShinePeak(hdr, isLit = touch.glow > 0f || frame.flush > 0.01f)
                    setFloatUniform("uButtonSoft", GlassClearStyle.softness(buttonTint, pixelSizePx / density))
                    // The atlas has the menu's own frost, which is stronger until both meet at 1
                    val share = hypot(GlassClearStyle.frost(buttonTint).toPx(), button?.softnessPx ?: 0f) /
                        GlassPanelStyle.frost(tint).toPx()
                    setFloatUniform("uButtonFrost", (share * share).coerceAtMost(1f))
                    setFloatUniform("uButtonMilk", GlassClearStyle.milk(buttonTint))
                    setFloatUniform("uButtonLuma", GlassClearStyle.maxLuma(button?.maxLuma ?: 0.58f, buttonTint))
                    setFloatUniform("uSolid", if (isSolid) 1f else 0f)
                    setFloatUniform("uEdge", if (accessibility.increaseContrast) 1f else 0f)
                    setFloatUniform("uMaxLuma", GlassPanelStyle.maxLuma(tint))
                    setColorUniform("uMenuTint", GlassPanelStyle.tint(tint).toArgb())
                    setColorUniform("uButtonTint", GlassClearStyle.tint(button?.tint ?: Color.Transparent, buttonTint).toArgb())
                }
                renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "uAtlas").asComposeRenderEffect()
                clip = true
            }
            .drawWithCache {
                val now = place() ?: return@drawWithCache onDrawBehind { }
                val stage = now.stage
                val entry = IntSize(stage.width, stage.height)
                val h = entry.height.toFloat()
                val menuAt = Offset(now.menu.left - stage.left, now.menu.top - stage.top)
                val menuSize = IntSize(ceil(now.menu.width).toInt(), ceil(now.menu.height).toInt())
                val frostPx = GlassPanelStyle.frost(tint).toPx()
                layers.frostSource.renderEffect =
                    RenderEffect.createBlurEffect(frostPx, frostPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
                val softPx = 5.dp.toPx()
                layers.softRowsSource.renderEffect =
                    RenderEffect.createBlurEffect(softPx, softPx, Shader.TileMode.DECAL).asComposeRenderEffect()
                onDrawBehind {
                    layers.sharp.record(size = entry) {
                        translate(-stage.left.toFloat(), -stage.top.toFloat()) {
                            drawLayer(backdrop)
                        }
                    }
                    layers.frostSource.record(size = entry) { drawLayer(layers.sharp) }
                    layers.frost.record(size = entry) { drawLayer(layers.frostSource) }
                    layers.softRowsSource.record(size = menuSize) { drawLayer(layers.rows) }
                    layers.softRows.record(size = menuSize) { drawLayer(layers.softRowsSource) }

                    drawLayer(layers.sharp)
                    translate(0f, h) { drawLayer(layers.frost) }
                    translate(menuAt.x, 2 * h + menuAt.y) { drawLayer(layers.rows) }
                    translate(menuAt.x, 3 * h + menuAt.y) { drawLayer(layers.softRows) }
                    if (button != null) translate(0f, 4 * h) { drawLayer(layers.glyph) }
                }
            }
    ) }
}

/** Corner radius of an open menu. */
private val MenuCorner = 32.dp

/** Corners and strength of the light on the row under the finger. */
private val LightCorner = 19.dp
private const val LightOnRow = 0.15f

/** With its edges on whole cells of [cell] px, counted from [corner]. */
private fun Rect.onGrid(corner: Offset, cell: Float): Rect {
    fun snap(v: Float, from: Float) = from + ((v - from) / cell).roundToInt() * cell
    return Rect(snap(left, corner.x), snap(top, corner.y), snap(right, corner.x), snap(bottom, corner.y))
}
