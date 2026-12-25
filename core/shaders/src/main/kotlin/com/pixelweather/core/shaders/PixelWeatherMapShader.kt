package com.pixelweather.core.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Composes the basemap and one weather layer in a single pass.
 *
 * Everything is evaluated per map cell and cells are anchored to the ground, so the dither pattern
 * travels with the map instead of crawling through it. The forecast lattice is regular in Web
 * Mercator, like the map, so reading it is one linear texture fetch per hour.
 */
private const val WEATHER_MAP_AGSL = """
uniform shader uPlate;        // Ground class in red, one texel per cell
uniform shader uFieldA;       // Hour before: ramp position, snow share, data present
uniform shader uFieldB;       // Hour after
uniform shader uRamp;         // Row 0 rain or the only scale, row 1 snow
uniform shader uGround;       // Row 0 colour of a class, row 1 how it shades the weather above it
uniform float2 uPlateOrigin;  // Screen px of the plate's top left corner
uniform float2 uPlateSize;    // Cells
uniform float uCell;          // Screen px per cell
uniform float2 uFieldOffset;  // Field texel of cell 0, 0
uniform float2 uFieldScale;   // Field texels per cell
uniform float2 uFieldSize;    // Texels
uniform float uHourMix;
uniform float uRampLast;
uniform float uHasSnow;

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

float hash21(float2 p) {
    p = fract(p * float2(0.1231, 0.4562));
    p += dot(p, p + 4.532);
    return fract(p.x * p.y * 91.7);
}

half4 main(float2 fragCoord) {
    float2 cell = floor((fragCoord - uPlateOrigin) / uCell);
    float2 inside = step(float2(0.0), cell) * step(cell, uPlateSize - 1.0);
    float ground = floor(float(uPlate.eval(cell + 0.5).r) * 15.0 + 0.5) * inside.x * inside.y;
    half3 base = uGround.eval(float2(ground + 0.5, 0.5)).rgb;
    half3 shade = uGround.eval(float2(ground + 0.5, 1.5)).rgb;
    float checker = mod(cell.x + cell.y, 2.0);
    // Blue holds a lift that applies to every other cell only: a dithered tint for built-up land
    half lift = shade.g + shade.b * half(checker);
    base += half3(0.55, 0.72, 0.9) * (shade.b * half(checker));

    float2 f = cell * uFieldScale + uFieldOffset;
    float2 onField = step(float2(0.5), f) * step(f, uFieldSize - 0.5);
    half4 v = mix(uFieldA.eval(f), uFieldB.eval(f), half(uHourMix));
    if (v.b * half(onField.x * onField.y) < 0.98) {
        // No data: thin diagonal hatching that no layer uses
        half hatch = half(step(mod(cell.x + cell.y, 8.0), 0.5));
        return half4(base + half3(0.075, 0.085, 0.10) * hatch, 1.0);
    }

    float threshold = bayer8(cell);
    float snow = uHasSnow * step(threshold + 0.004, float(v.g));
    float index = min(floor(float(v.r) * uRampLast + threshold), uRampLast);
    half4 w = uRamp.eval(float2(index + 0.5, snow + 0.5));

    // Sparse flakes, so snow is told from rain by more than colour
    float2 block = floor(cell / 6.0);
    float2 flake = floor(float2(hash21(block), hash21(block + 17.0)) * 5.0);
    float2 d = abs(cell - block * 6.0 - flake);
    half fleck = half(snow * step(d.x + d.y, 0.5)) * w.a;

    half3 over = w.rgb * shade.r + half3(0.72, 0.86, 1.0) * (lift + 0.35 * fleck) * w.a;
    return half4(clamp(over + base * (1.0 - w.a), half3(0.0), half3(1.0)), 1.0);
}
"""

private const val MAP_UPSCALE_AGSL = """
uniform shader uCells;
uniform float2 uOffset;
uniform float uCell;
half4 main(float2 p) {
    return uCells.eval(floor((p - uOffset) / uCell) + 0.5);
}
"""

/**
 * Enlarges a map drawn at one pixel per cell. The map shader then runs once per cell instead of
 * once per screen pixel, a sixteenth of the work at the default cell size.
 */
class MapUpscaler {
    private val shader = RuntimeShader(MAP_UPSCALE_AGSL)

    /** [offset] is where the first cell's corner lands, at most one cell outside the screen. */
    fun effect(offset: Offset, cellPx: Float): RenderEffect {
        shader.setFloatUniform("uOffset", offset.x, offset.y)
        shader.setFloatUniform("uCell", cellPx)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "uCells").asComposeRenderEffect()
    }
}

/** What the basemap plate stores for a cell. Later entries are drawn over earlier ones. */
enum class MapGround(internal val color: Long, internal val shade: Float, internal val lift: Float, internal val dither: Float) {
    LAND(0xFF17232F, 1f, 0f, 0f),
    WOOD(0xFF16272D, 0.96f, 0f, 0f),
    URBAN(0xFF1A2733, 1f, 0.01f, 0.05f),
    WATER(0xFF0C1520, 0.66f, 0f, 0f),
    RIVER(0xFF0F1B28, 0.76f, 0f, 0f),
    MINOR_ROAD(0xFF22313F, 1f, 0.05f, 0f),
    MAJOR_ROAD(0xFF2A3B4B, 1f, 0.10f, 0f),
    COAST(0xFF34495C, 1f, 0.14f, 0f),
    STATE_BORDER(0xFF3C5367, 1f, 0.20f, 0f),
    COUNTRY_BORDER(0xFF7390AA, 1f, 0.42f, 0f);

    /** ARGB to paint into the plate. */
    val plateColor: Int get() = (0xFF shl 24) or (ordinal * 17 shl 16)
}

/** Two neighbouring hours of a layer as textures, and where cell 0, 0 of the plate falls on them. */
class MapFieldSlice(
    val before: Bitmap,
    val after: Bitmap,
    val hourMix: Float,
    val offset: Offset,
    val texelsPerCell: Float
)

/** Rows of colour steps: one scale, or rain and snow. */
class MapPalette(val bitmap: Bitmap) {
    val hasSnow: Boolean get() = bitmap.height > 1
}

class WeatherMapShader {
    private val shader = RuntimeShader(WEATHER_MAP_AGSL)
    private val brush = ShaderBrush(shader)
    private val bound = HashMap<String, Bitmap>()
    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    init {
        val classes = MapGround.entries
        val pixels = IntArray(classes.size * 2)
        classes.forEach {
            pixels[it.ordinal] = it.color.toInt()
            pixels[classes.size + it.ordinal] = (0xFF shl 24) or
                (channel(it.shade) shl 16) or (channel(it.lift) shl 8) or channel(it.dither)
        }
        bind("uGround", Bitmap.createBitmap(pixels, classes.size, 2, Bitmap.Config.ARGB_8888), linear = false)
    }

    private fun channel(v: Float): Int = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

    fun DrawScope.drawMap(
        plate: Bitmap?,
        origin: Offset,
        cellPx: Float,
        field: MapFieldSlice?,
        palette: MapPalette
    ) {
        bind("uPlate", plate ?: empty, linear = false)
        bind("uRamp", palette.bitmap, linear = false)
        bind("uFieldA", field?.before ?: empty, linear = true)
        bind("uFieldB", field?.after ?: empty, linear = true)
        shader.setFloatUniform("uPlateOrigin", origin.x, origin.y)
        shader.setFloatUniform("uPlateSize", plate?.width?.toFloat() ?: 0f, plate?.height?.toFloat() ?: 0f)
        shader.setFloatUniform("uCell", cellPx)
        shader.setFloatUniform("uFieldOffset", field?.offset?.x ?: 0f, field?.offset?.y ?: 0f)
        shader.setFloatUniform("uFieldScale", field?.texelsPerCell ?: 0f, field?.texelsPerCell ?: 0f)
        shader.setFloatUniform("uFieldSize", field?.before?.width?.toFloat() ?: 0f, field?.before?.height?.toFloat() ?: 0f)
        shader.setFloatUniform("uHourMix", field?.hourMix ?: 0f)
        shader.setFloatUniform("uRampLast", palette.bitmap.width - 1f)
        shader.setFloatUniform("uHasSnow", if (palette.hasSnow) 1f else 0f)
        drawRect(brush)
    }

    /** Input buffers are read as raw values, without colour management. */
    private fun bind(name: String, bitmap: Bitmap, linear: Boolean) {
        if (bound[name] === bitmap) return
        bound[name] = bitmap
        shader.setInputBuffer(
            name,
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = if (linear) BitmapShader.FILTER_MODE_LINEAR else BitmapShader.FILTER_MODE_NEAREST
            }
        )
    }
}
