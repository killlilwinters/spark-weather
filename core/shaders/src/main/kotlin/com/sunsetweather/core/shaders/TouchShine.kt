package com.sunsetweather.core.shaders

import android.graphics.RuntimeShader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer

/**
 * What HDR adds to glass under a finger, on top of the glow it has anyway. Without HDR uShinePeak is
 * 1 and both functions return what they are given.
 *
 * On the iPhone a touched button does not get a white spot: all of its glass gets seven to nine times
 * brighter and keeps the hue of what is behind it, most at the finger and still well over half 60 pt
 * away. So does ours, but white icons have to stay readable on it. The middle is therefore lit no
 * further than the glass's own ceiling, and the light goes above white where it leaves the glass: at
 * the rim and in the bevel, which are also what a finger does not cover.
 *
 * It goes after bayer8 in a shader; `light` comes from shineLight and is in Bayer steps.
 */
internal const val TOUCH_SHINE_AGSL = """
uniform float uShinePeak;     // Brightest light under a finger, times white; 1 = SDR

float shineNear(float2 toTouch, float reach) {
    return exp(-0.5 * dot(toTouch, toTouch) / (reach * reach));
}

// In x how much of a touch reaches the middle of the glass here, in y how much reaches its edge,
// where light arrives from further away
float2 shineLight(float2 toTouch, float amount, float density, float grain) {
    float close = shineNear(toTouch, 56.0 * density);
    float2 light = float2(close, 0.5 * (close + shineNear(toTouch, 110.0 * density)));
    // Panels are held at 0.7, for their text. Their rim is clear of it and may shine like a button's
    float held = clamp(amount, 0.0, 1.0);
    return floor(light * float2(held, held * (2.0 - held)) * 32.0 + grain) / 32.0;
}

float3 shineLinear(float3 c) {
    return mix(c / 12.92, pow((max(c, float3(0.04045)) + 0.055) / 1.055, float3(2.4)), step(float3(0.04045), c));
}

float3 shineCoded(float3 l) {
    return mix(12.92 * l, 1.055 * pow(max(l, float3(0.0031308)), float3(1.0 / 2.4)) - 0.055, step(float3(0.0031308), l));
}

// The rim, and the bevel falling off inwards: 1 at the edge, 0 from `bevel` px on
float shineEdge(float depth, float bevel, float rim) {
    float e = 1.0 - clamp(depth / bevel, 0.0, 1.0);
    return clamp(rim + 0.55 * e * e, 0.0, 1.0);
}

// The same for a clear lens. The iPhone's hardly lights up, so it is only a fine line, strongest
// where the lens has its highlights anyway
float lensEdge(float depth, float radius, float rim, float lobe) {
    float e = 1.0 - clamp(depth / (0.35 * radius), 0.0, 1.0);
    return clamp(rim * (0.45 + 0.55 * clamp(lobe, 0.0, 1.0)) + 0.28 * e * e, 0.0, 1.0);
}

// For glass that is opaque. `ceiling` is the brightness that its icons or text can stand
float3 touchShine(float3 col, float2 light, float edge, float ceiling) {
    float room = min(uShinePeak - 1.0, 1.0);
    if (room <= 0.0) return col;
    float3 luma = float3(0.212639, 0.715169, 0.072192);
    float most = shineLinear(float3(ceiling)).x;
    float3 l = shineLinear(clamp(col, 0.0, 1.0));
    // Glass is never quite black: this is what the iPhone's has over a black screen, for light to act on
    l += float3(0.023, 0.026, 0.034) * light.x * room * clamp(1.0 - dot(l, luma) / most, 0.0, 1.0);
    float y = dot(l, luma);
    // Rolls off towards the ceiling, so what is behind the glass keeps its shapes instead of going flat
    float push = 7.0 * light.x * room;
    float gain = (1.0 + push) / (1.0 + push * y / most);
    float strongest = max(max(l.r, max(l.g, l.b)), 0.0001);
    l *= max(min(gain, 1.0 / strongest), 1.0);
    float3 lamp = mix(float3(0.92, 0.96, 1.0), l / max(max(l.r, max(l.g, l.b)), 0.0001), 0.35);
    return shineCoded(mix(l, lamp * uShinePeak, clamp(light.y * room * edge, 0.0, 1.0)));
}

// For glass that is drawn over what is behind it, premultiplied
half4 touchShineOver(half4 o, float light, float edge) {
    float room = min(uShinePeak - 1.0, 1.0);
    if (room <= 0.0) return o;
    half w = half(clamp(light * room * edge, 0.0, 1.0));
    return half4(half3(shineCoded(float3(0.92, 0.96, 1.0) * uShinePeak)) * w, w) + o * (1.0 - w);
}
"""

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
