package com.sparkweather.core.shaders

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * The lights in the sky that glass reacts to: the sun or moon, a falling star and lightning.
 *
 * Positions are fractions of the window, radii fractions of its height. [level] is what is shown on
 * this display: 1 is white, more only in HDR.
 */
@Stable
class SkyLights {
    class Light {
        var x = 0f
            internal set
        var y = 0f
            internal set
        var radius = 0f
            internal set
        var level = 0f
            internal set
    }

    val disc = Light()
    val fallingStar = Light()
    val lightning = Light()
    val all = arrayOf(disc, fallingStar, lightning)

    /** False for a sky with no light in it. Follows [revision], so it can be read while drawing. */
    val isAnyOn: Boolean
        get() = revision >= 0 && all.any { it.level > 0f }

    /** The disc is the sun, whose light is warmer when it is [warmth] of the way down. */
    var warmth = 0f
        private set

    /** Read while drawing: glass is drawn anew when a light has really changed, not on every tick. */
    var revision by mutableIntStateOf(0)
        private set
    private var changes = 0

    /** See [HdrLight.intensity]. */
    internal var intensity = 1f
        private set

    /**
     * The channel of a bolt where it is in the open, x and y as fractions of the window from top
     * to bottom, while it is lit; null for a flash inside the cloud.
     */
    internal var boltPath: FloatArray? = null
        private set

    /**
     * Lightning as glass between [left] and [right], [top] and [bottom] has it (fractions of a window
     * [aspect] times as wide as high). A bolt runs down the whole sky, so one place for all glass
     * will not do: each takes the stretch of the channel nearest to it and still outside it. Where
     * the bolt passes behind a card that is where it goes in, and the rim there catches its light.
     */
    internal fun lightningBeside(left: Float, top: Float, right: Float, bottom: Float, aspect: Float, into: Light): Light {
        val path = boltPath
        into.x = lightning.x
        into.y = lightning.y
        into.radius = lightning.radius
        into.level = lightning.level
        if (path == null || lightning.level <= 0f) return into
        var nearest = Float.MAX_VALUE
        for (i in path.indices step 2) {
            val dx = max(max(left - path[i], path[i] - right), 0f) * aspect
            val dy = max(max(top - path[i + 1], path[i + 1] - bottom), 0f)
            val d = hypot(dx, dy)
            // Behind the glass it is in the blurred sky already; its light is for the rim it passes
            if (d <= 0f || d >= nearest) continue
            nearest = d
            into.x = path[i]
            into.y = path[i + 1]
        }
        return into
    }

    internal fun update(sky: SkyFrame, fall: FallingStar, gridW: Float, gridH: Float, headroom: Float, strike: StrikeGlint?, intensity: Float = 1f) {
        var changed = intensity != this.intensity
        this.intensity = intensity
        fun Light.set(x: Float, y: Float, radius: Float, level: Float) {
            // Out is out, wherever it was
            if (level <= 0f && this.level <= 0f) return
            if (abs(level - this.level) < 0.01f && hypot(x - this.x, y - this.y) < 0.0005f) return
            this.x = x
            this.y = y
            this.radius = radius
            this.level = level
            changed = true
        }
        val body = if (sky.discIsSun) LightLevel.SUN else LightLevel.MOON * moonShare(sky.moonPhase)
        disc.set(
            sky.discX, sky.discY, SkyDisc.RADIUS,
            sky.discShown * sky.discLight * (1f - 0.6f * sky.cloudCover) * LightLevel.shown(body, headroom, intensity)
        )
        fallingStar.set(
            fall.x / gridW, fall.y / gridH, 0.004f,
            0.55f * fall.light * sky.clarity * LightLevel.shown(LightLevel.FALLING_STAR, headroom, intensity)
        )
        val bolt = strike?.level ?: 0f
        lightning.set(strike?.x ?: 0.5f, strike?.y ?: 0.3f, strike?.radius ?: 0f, bolt * LightLevel.shown(LightLevel.LIGHTNING, headroom, intensity))
        val path = if (bolt > 0f) strike?.path else null
        if (path !== boltPath) {
            boltPath = path
            changed = true
        }
        val low = if (sky.discIsSun) SkyMath.smoothstep(0.24f, 0.42f, sky.discY) else 0f
        if (low != warmth) {
            warmth = low
            changed = true
        }
        if (changed) revision = ++changes
    }

    companion object {
        /** A thin crescent gives less light than a full moon. [phase] is 0 at new, 0.5 at full. */
        internal fun moonShare(phase: Float): Float = 0.25f + 0.75f * (1f - abs(2f * phase - 1f))
    }
}

/**
 * Light on top of a frosted card. It is blended towards a brightness, not added, so however many
 * lights meet, frost never passes white and a rim never passes uRimPeak.
 *  - In the frost it scatters into a wide, faint veil around the source, too faint to trouble text.
 *  - The rim catches a glint where it faces the source, by its brightness and distance. Only here,
 *    clear of any text, does a card go above white.
 * The source itself, seen through the glass, is in the blurred sky under the frost already.
 */
internal const val LIGHT_THROUGH_GLASS_AGSL = """
uniform float2 uSize;
uniform float uTop;        // Where a pinned header cuts the card
uniform float uDensity;
uniform float uPixelSize;
uniform float uRadiusPx;
uniform float uWarmth;
uniform float uRimPeak;    // Brightest a rim gets, encoded; 1 is white
uniform float4 uDisc;      // x, y, radius in card px; level
uniform float4 uFall;
uniform float4 uBolt;

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

// Veil in x, glint in y
float2 lightOn(float2 at, float2 n, float4 light) {
    if (light.w <= 0.0) return float2(0.0);
    float2 to = light.xy - at;
    float d = max(length(to), 1.0);
    float s = 2.0 * light.z + 10.0 * uDensity;
    // Under text, so it hardly grows with HDR; the rim is where light shows its strength
    float veil = 0.045 * light.w / max(sqrt(light.w), 1.0) * exp(-0.5 * d * d / (s * s));
    float facing = max(dot(n, to / d), 0.0);
    float reach = max(d - light.z, 0.0) / (64.0 * uDensity);
    float glint = 0.62 * light.w * facing * facing / (1.0 + reach * reach);
    return float2(veil, glint);
}

half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    float2 at = (cell + 0.5) * px;
    float2 halfSize = 0.5 * float2(uSize.x, uSize.y - uTop);
    float2 p = at - float2(0.0, uTop) - halfSize;
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - (halfSize - uRadiusPx);
    float2 n = (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);
    float d = max(q.x, q.y) - uRadiusPx;
    if (q.x > 0.0 && q.y > 0.0) {
        float l = max(length(q), 0.001);
        n = s * q / l;
        d = l - uRadiusPx;
    }
    if (d > 0.0) return half4(0.0);

    float2 a = lightOn(at, n, uDisc);
    float2 b = lightOn(at, n, uFall) + lightOn(at, n, uBolt);
    float rim = step(-d, max(px * 1.35, uDensity * 0.9)) + 0.35 * step(-d, max(px * 2.6, uDensity * 1.8));
    float grain = bayer8(cell);
    // Each light covers a share of what is below, never more than all of it
    float2 v = 1.0 - exp(-float2(a.x + a.y * rim, b.x + b.y * rim));
    v = floor(v * 72.0 + grain) / 72.0;
    float3 cool = float3(0.92, 0.96, 1.0);
    float3 warm = mix(cool, float3(1.0, 0.84, 0.58), uWarmth);
    float shine = (rim > 0.0) ? uRimPeak : 1.0;
    float3 light = warm * v.x * (1.0 - v.y) + cool * v.y;
    return half4(half3(light * shine), 1.0 - (1.0 - v.x) * (1.0 - v.y));
}
"""

/** Draws nothing, and costs nothing, while no light is near. One does for all cards. */
class LightThroughGlass {
    private val shader: RuntimeShader by lazy(LazyThreadSafetyMode.NONE) { hdrAwareShader(LIGHT_THROUGH_GLASS_AGSL) }
    private val brush by lazy(LazyThreadSafetyMode.NONE) { ShaderBrush(shader) }
    private val boltBeside = SkyLights.Light()

    /** [origin] is the card's corner in the window that [backdrop] fills; [top] is where it is cut. */
    fun draw(scope: DrawScope, backdrop: LiquidGlassBackdropState, origin: Offset, radiusPx: Float, top: Float) = with(scope) {
        val lights = backdrop.lights
        @Suppress("UNUSED_EXPRESSION") lights.revision
        val window = Size(backdrop.blurScaleX * SKY_BLUR_W, backdrop.blurScaleY * SKY_BLUR_H)
        val card = Rect(0f, top, size.width, size.height)
        if (card.height <= 2f) return@with

        var most = 0f
        var veil: Rect? = null
        fun set(name: String, light: SkyLights.Light) {
            val x = light.x * window.width - origin.x
            val y = light.y * window.height - origin.y
            val r = light.radius * window.height
            val away = hypot(max(max(card.left - x, x - card.right), 0f), max(max(card.top - y, y - card.bottom), 0f))
            val isNear = light.level > 0f && away - r < REACH_DP * density
            shader.setFloatUniform(name, x, y, r, if (isNear) light.level else 0f)
            if (!isNear) return
            most = max(most, light.level)
            val spread = 2.6f * (2f * r + 10f * density)
            val seen = Rect(x - spread, y - spread, x + spread, y + spread).intersect(card)
            if (seen.width > 0f && seen.height > 0f) {
                veil = veil?.let { Rect(minOf(it.left, seen.left), minOf(it.top, seen.top), max(it.right, seen.right), max(it.bottom, seen.bottom)) } ?: seen
            }
        }
        set("uDisc", lights.disc)
        set("uFall", lights.fallingStar)
        set(
            "uBolt",
            lights.lightningBeside(
                left = (origin.x + card.left) / window.width,
                top = (origin.y + card.top) / window.height,
                right = (origin.x + card.right) / window.width,
                bottom = (origin.y + card.bottom) / window.height,
                aspect = window.width / window.height,
                into = boltBeside
            )
        )
        if (most <= 0f) return@with

        val cell = backdrop.pixelSizePx
        val radius = radiusPx.coerceAtMost(minOf(card.width, card.height) / 2f)
        shader.setFloatUniform("uSize", size.width, size.height)
        shader.setFloatUniform("uTop", top)
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uPixelSize", cell)
        shader.setFloatUniform("uRadiusPx", radius)
        shader.setFloatUniform("uWarmth", lights.warmth)
        shader.setFloatUniform("uRimPeak", rimPeak(most, lights.intensity))

        // The rim, corners whole, then what the veil covers of the middle
        val band = ceil(max(2.6f * cell, 1.8f * density) / cell) * cell + cell
        val corner = ceil(max(radius, band))
        if (card.width <= 2 * corner || card.height <= 2 * corner) {
            drawRect(brush, card.topLeft, card.size)
            return@with
        }
        fun part(left: Float, upper: Float, right: Float, lower: Float) =
            drawRect(brush, Offset(left, upper), Size(right - left, lower - upper))
        part(0f, top, card.right, top + corner)
        part(0f, card.bottom - corner, card.right, card.bottom)
        part(0f, top + corner, band, card.bottom - corner)
        part(card.right - band, top + corner, card.right, card.bottom - corner)
        veil?.intersect(Rect(band, top + corner, card.right - band, card.bottom - corner))?.let {
            if (it.width > 0f && it.height > 0f) drawRect(brush, it.topLeft, it.size)
        }
    }

    internal companion object {
        private const val REACH_DP = 260f

        /** As on the iPhone, whose rims reach 1.25 to 1.65 times white beside a bright light. */
        private const val RIM_MOST = 1.65f

        /** The sRGB code value of the brightest glint that light of [level] leaves on a rim. */
        fun rimPeak(level: Float, intensity: Float = 1f): Float =
            1.055f * minOf(level, LightLevel.atIntensity(RIM_MOST, intensity)).coerceAtLeast(1f).pow(1f / 2.4f) - 0.055f
    }
}

/** Size of the blurred sky that all cards share. */
internal const val SKY_BLUR_W = 180
internal const val SKY_BLUR_H = 360

/**
 * What the frost of a card lets through of the blurred sky: nothing brighter than white, because
 * every card has white text on it. Light above white has been spread by the blur first, so a small
 * bright source ends up as a wider patch, and never as a brighter one than in SDR.
 */
internal const val FROST_CEILING_AGSL = """
uniform shader uSky;
half4 main(float2 p) {
    half4 c = uSky.eval(p);
    half peak = max(c.r, max(c.g, c.b));
    return half4(c.rgb * min(half(1.0), half(1.0) / max(peak, half(0.001))), c.a);
}
"""

/** [blur], with [FROST_CEILING_AGSL] after it where there can be light above white. */
internal fun withFrostCeiling(blur: RenderEffect, isHdr: Boolean): RenderEffect = if (isHdr) {
    RenderEffect.createChainEffect(
        RenderEffect.createRuntimeShaderEffect(hdrAwareShader(FROST_CEILING_AGSL), "uSky"),
        blur
    )
} else {
    blur
}

internal fun frostBlur(): RenderEffect = RenderEffect.createBlurEffect(5.0f, 5.0f, Shader.TileMode.CLAMP)
