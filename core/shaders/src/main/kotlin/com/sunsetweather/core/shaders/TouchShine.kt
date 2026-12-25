package com.sunsetweather.core.shaders

import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.pow

/**
 * Glass under a finger. Measured on the iPhone, all of a touched button gets seven to eight times
 * brighter and keeps the hue of what is behind it, as evenly as a lamp behind frosted glass: the edge
 * is within a tenth of the middle. On a tall pill the light starts at the finger and has reached the
 * other end a few frames later. What is behind stays where it is, and nothing splits into colours.
 *
 * In HDR the lit glass and what lies on it, such as its icon, get brighter still by the same factor,
 * so the picture is that of SDR, only shining, and the icon keeps its contrast. Without HDR uShinePeak
 * is 1. A clear lens hardly lights up on the iPhone; it gets a fine line, and only in HDR.
 *
 * It goes after bayer8 in a shader.
 */
internal const val TOUCH_SHINE_AGSL = """
uniform float uShinePeak;     // Brightest light under a finger, times white; 1 = SDR

// Share of a touch that arrives here, in Bayer steps. `reach` is in px
float shineLight(float2 toTouch, float reach, float amount, float grain) {
    float light = exp(-0.5 * dot(toTouch, toTouch) / (reach * reach)) * clamp(amount, 0.0, 1.0);
    return floor(light * 32.0 + grain) / 32.0;
}

float3 shineLinear(float3 c) {
    return mix(c / 12.92, pow((max(c, float3(0.04045)) + 0.055) / 1.055, float3(2.4)), step(float3(0.04045), c));
}

float3 shineCoded(float3 l) {
    return mix(12.92 * l, 1.055 * pow(max(l, float3(0.0031308)), float3(1.0 / 2.4)) - 0.055, step(float3(0.0031308), l));
}

float shineBoost(float light) {
    return 1.0 + light * max(uShinePeak - 1.0, 0.0);
}

// Lights up the body. `most` is the luminance, 1 = white, that its icons or text can stand
float3 touchFill(float3 col, float light, float most) {
    float3 luma = float3(0.212639, 0.715169, 0.072192);
    float3 l = shineLinear(clamp(col, 0.0, 1.0));
    // Glass is never quite black: this is what the iPhone's has over a black screen, for light to act on
    l += float3(0.023, 0.026, 0.034) * light * clamp(1.0 - dot(l, luma) / most, 0.0, 1.0);
    float y = max(dot(l, luma), 0.0001);
    float lit = y * (1.0 + 6.5 * light);
    // Rolls off, so what is behind bright glass keeps its shapes instead of going flat
    lit = max(lit / pow(1.0 + pow(lit / most, 3.0), 1.0 / 3.0), y);
    l *= lit / y;
    // Where one channel is full, such as the blue of a bright sky, the light turns paler instead
    float strongest = max(l.r, max(l.g, l.b));
    if (strongest > 1.0) l = mix(float3(lit), l, clamp((1.0 - lit) / max(strongest - lit, 0.0001), 0.0, 1.0));
    return shineCoded(l);
}

// HDR for the body and everything on it. The rim, 0..1, turns towards plain light
float3 touchBoost(float3 col, float light, float rim, float share) {
    float3 l = shineLinear(max(col, float3(0.0))) * shineBoost(light * share);
    float3 lamp = mix(float3(0.92, 0.96, 1.0), l / max(max(l.r, max(l.g, l.b)), 0.0001), 0.35);
    return shineCoded(mix(l, lamp * max(uShinePeak, 1.0), clamp(light * rim, 0.0, 1.0)));
}

// A fine line at the edge of a clear lens, strongest where it has its highlights anyway
float lensEdge(float depth, float radius, float rim, float lobe) {
    float e = 1.0 - clamp(depth / (0.35 * radius), 0.0, 1.0);
    return clamp(rim * (0.45 + 0.55 * clamp(lobe, 0.0, 1.0)) + 0.28 * e * e, 0.0, 1.0);
}

// For glass that is drawn over what is behind it, premultiplied. HDR only
half4 touchShineOver(half4 o, float light, float edge) {
    float room = min(uShinePeak - 1.0, 1.0);
    if (room <= 0.0) return o;
    // Faint: this is a hint of light, not a lit body
    half w = half(0.35 * clamp(light * room * edge, 0.0, 1.0));
    return half4(half3(shineCoded(float3(0.92, 0.96, 1.0) * uShinePeak)) * w, w) + o * (1.0 - w);
}
"""

/** An icon or text on lit glass gets brighter with it, or it would be darker than the glass. HDR only. */
internal const val CONTENT_SHINE_AGSL = """
uniform shader uContent;
uniform float2 uTouch;
uniform float uReach;
uniform float uAmount;
$TOUCH_SHINE_AGSL
half4 main(float2 p) {
    half4 c = uContent.eval(p);
    if (c.a <= 0.0) return c;
    float2 d = p - uTouch;
    float light = exp(-0.5 * dot(d, d) / (uReach * uReach)) * clamp(uAmount, 0.0, 1.0);
    return half4(half3(shineCoded(shineLinear(float3(c.rgb / c.a)) * shineBoost(light))) * c.a, c.a);
}
"""

/** Light in a piece of glass: how strong, and how far it has come from the finger. */
@Stable
internal class GlassGlow {
    private val spread = Animatable(1f)

    var amount by mutableFloatStateOf(0f)
        private set

    /** Px at which the light is down to 0.6, on its way from right under the finger to [far]. */
    fun Density.reach(far: Dp = FarReach): Float = (NearReach + (far - NearReach) * spread.value).toPx()

    suspend fun animateTo(isLit: Boolean) = coroutineScope {
        if (isLit) {
            // A second touch while the first still glows carries on from there
            if (amount < 0.05f) spread.snapTo(0f)
            launch { spread.animateTo(1f, tween(SPREAD_MS, easing = LinearEasing)) }
            animate(amount, 1f, animationSpec = tween(RISE_MS, easing = LinearOutSlowInEasing)) { value, _ -> amount = value }
        } else {
            var last = 0L
            while (amount > 0f) withFrameNanos { now ->
                if (last != 0L) amount = faded(amount, (now - last) / 1e9f)
                last = now
            }
        }
    }

    companion object {
        /** The iPhone shows 0.16, 0.47, 0.74, 0.91 and 0.99 in the frames after a touch. */
        const val RISE_MS = 85
        private const val FADE_SECONDS = 0.1f
        private const val LONGEST_STEP_SECONDS = 0.02f
        private const val SPREAD_MS = 300
        private val NearReach = 30.dp

        /** Small glass with icons: nearly even in a round button, and still leaning to the finger in a pill. */
        val FarReach = 120.dp

        /** Glass with text, which is large and has to stay easy to read away from the finger. */
        val TextReach = 70.dp

        /** What white icons and their glass share on the iPhone at the brightest, of white. */
        const val ICON_FILL = 0.5f

        /**
         * What is left of [amount] one frame later. A frame that comes late does not count in full: a
         * button that opens a menu would go dark for a frame before the menu takes its light over.
         */
        fun faded(amount: Float, seconds: Float): Float {
            val left = amount * exp(-seconds.coerceAtMost(LONGEST_STEP_SECONDS) / FADE_SECONDS)
            return if (left < 0.01f) 0f else left
        }

        /** The same for text on glass whose ceiling at rest is [maxLuma], an sRGB code value. */
        fun textFill(maxLuma: Float): Float =
            (1.4f * ((maxLuma + 0.055f) / 1.055f).pow(2.4f)).coerceIn(0.05f, ICON_FILL)
    }
}

@Composable
internal fun rememberGlassGlow(isLit: Boolean): GlassGlow {
    val glow = remember { GlassGlow() }
    LaunchedEffect(isLit) { glow.animateTo(isLit) }
    return glow
}

/** For the layer that holds the icon or text of touched glass. */
internal class ContentShine(private val hdr: HdrLight) {
    private val shader by lazy(LazyThreadSafetyMode.NONE) { hdrAwareShader(CONTENT_SHINE_AGSL) }

    /** [touch] is in px of that layer. Null, and so no extra layer, wherever nothing is above white. */
    fun effect(amount: Float, touch: Offset, reachPx: Float): RenderEffect? {
        if (amount <= 0f || hdr.touchHeadroom <= 1f) return null
        shader.setFloatUniform("uTouch", touch.x, touch.y)
        shader.setFloatUniform("uReach", reachPx)
        shader.setFloatUniform("uAmount", amount)
        shader.setFloatUniform("uShinePeak", hdr.touchHeadroom)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "uContent").asComposeRenderEffect()
    }
}

@Composable
internal fun rememberContentShine(): ContentShine {
    val hdr = LocalHdrLight.current
    return remember(hdr) { ContentShine(hdr) }
}

/** Reads the headroom only while the glass is lit, so it costs resting glass nothing. */
internal fun RuntimeShader.setShinePeak(light: HdrLight, isLit: Boolean) =
    setFloatUniform("uShinePeak", if (isLit) light.touchHeadroom else 1f)

/** Tells the window that a finger lights up glass, so that it can make room above white for it. */
@Composable
internal fun GlassTouchLight(isLit: () -> Boolean) {
    val light = LocalHdrLight.current
    val current by rememberUpdatedState(isLit)
    val isLitNow by remember { derivedStateOf { current() } }
    if (isLitNow) {
        DisposableEffect(light) {
            light.litGlass++
            onDispose { light.litGlass-- }
        }
    }
}

/** An offscreen surface that is made anew when it has to hold light above white. For [drawIn]. */
@Composable
fun rememberLightSurface(): GraphicsLayer = key(LocalHdrLight.current.layerEpoch) {
    val layer = rememberGraphicsLayer()
    remember(layer) { layer.apply { compositingStrategy = CompositingStrategy.Offscreen } }
}

/**
 * Flattens the content into [surface]. Like a graphicsLayer with an offscreen strategy, but the
 * surface can be swapped without losing the state of what is in it.
 */
fun Modifier.drawIn(surface: GraphicsLayer): Modifier = drawWithContent {
    surface.record { this@drawWithContent.drawContent() }
    drawLayer(surface)
}
