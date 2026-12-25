package com.sparkweather.core.shaders

import android.graphics.RuntimeShader

/**
 * A button and the menu that grows out of it as one body of glass: two rounded boxes joined by a
 * smooth union, so there is a single silhouette, rim and shadow, and one normal to bend light with.
 *
 * Its only input is an atlas of the stage, stacked downwards: the backdrop, the frosted backdrop,
 * the rows at their final place, the same rows blurred, and the button's glyph. The first stage of
 * the atlas is also where the result goes.
 *
 * With the droplet gone this gives exactly what [PIXEL_LIQUID_GLASS_AGSL] gives for a resting
 * circle button, and with the button gone what it gives for a panel, so neither end shows a seam.
 */
internal const val GLASS_MENU_AGSL = """
uniform shader uAtlas;
uniform float2 uStage;         // Size of one atlas entry
uniform float uDensity;
uniform float uPixelSize;
uniform float2 uButtonCenter;
uniform float2 uButtonHalf;    // 0 = no button
uniform float uButtonRadius;
uniform float2 uMenuCenter;
uniform float2 uMenuHalf;
uniform float uMenuRadius;
uniform float uNeck;           // Reach of the smooth union, px
uniform float uPlatter;        // 0 = button glass, 1 = menu glass
uniform float uFrost;          // 0 = sharp backdrop, 1 = frosted
uniform float uVisibility;     // Dissolves the glass
uniform float uShineMost;      // Luminance the pressed button stops at, as in PIXEL_LIQUID_GLASS_AGSL
uniform float uFlush;          // Light left over from the press
uniform float2 uRowShift;
uniform float2 uRowScale;      // From a stretched menu back to the rows as they were laid out
uniform float2 uRowOrigin;
uniform float uLight;          // The row under the finger, in the same place as the rows
uniform float2 uLightCenter;
uniform float2 uLightHalf;
uniform float uLightRadius;
uniform float uRows;
uniform float uRowBlur;
uniform float uWarp;           // How strongly the rim bends the rows
uniform float2 uGlyphSize;
uniform float uGlyph;
uniform float2 uTouch;
uniform float uGlow;
uniform float uButtonSoft;      // Clear glass of the button, as on every other round button
uniform float uButtonFrost;     // Share of the frosted backdrop in it
uniform float uButtonMilk;
uniform float uButtonLuma;
uniform float uSolid;          // Reduce Transparency: an opaque plate that bends nothing
uniform float uEdge;           // Increase Contrast: a hard edge all round
uniform float uMaxLuma;        // Menu ceiling; the button has its own
layout(color) uniform half4 uMenuTint;
layout(color) uniform half4 uButtonTint;
$ROUND_BOX_SDF_AGSL
$CLEAR_GLASS_AGSL
const float3 LUMA = float3(0.212639, 0.715169, 0.072192);

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

$TOUCH_SHINE_AGSL
float ign(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
}

float2 inStage(float2 p) {
    return clamp(p, float2(0.5), uStage - float2(0.5));
}

float2 snapped(float2 p, float px) {
    return (floor(p / px) + 0.5) * px;
}

half4 entry(float2 p, float index) {
    return uAtlas.eval(inStage(p) + float2(0.0, index * uStage.y));
}

// Tint and ceiling, as on every other piece of glass
float3 stained(float3 col, float y, half4 tint, float ceiling) {
    float a = float(tint.a);
    float mixBy = (a > 0.75) ? a : a * (0.45 + 0.55 * smoothstep(0.98, 0.15, y));
    col = mix(col, float3(tint.rgb), mixBy);
    return col * min(1.0, ceiling / max(dot(col, LUMA), 0.001));
}

float2 toRows(float2 p) {
    return (p - uRowShift) * uRowScale + uRowOrigin;
}

half4 rowsAt(float2 p) {
    if (uRowBlur <= 0.01) return entry(p, 2.0);
    float r = 2.2 * uDensity * uRowBlur;
    half4 near = 0.25 * (entry(p + float2(r, r), 2.0) + entry(p + float2(-r, r), 2.0)
        + entry(p + float2(r, -r), 2.0) + entry(p + float2(-r, -r), 2.0));
    return mix(near, entry(p, 3.0), half(smoothstep(0.15, 0.85, uRowBlur)));
}

half4 main(float2 fragCoord) {
    if (fragCoord.y >= uStage.y) return half4(0.0);
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    float2 c = (cell + 0.5) * px;

    float2 pm = c - uMenuCenter;
    float3 menu = sdRoundBoxGrad(pm, uMenuHalf, uMenuRadius);
    float d = menu.x;
    float isButton = 0.0;
    float2 pb = float2(0.0);
    float3 button = float3(1e5, 0.0, -1.0);
    if (uButtonHalf.x > 0.5) {
        pb = c - uButtonCenter;
        button = sdRoundBoxGrad(pb, uButtonHalf, uButtonRadius);
        if (uNeck > 0.5) {
            isButton = clamp(0.5 + 0.5 * (d - button.x) / uNeck, 0.0, 1.0);
            d = mix(d, button.x, isButton) - uNeck * isButton * (1.0 - isButton);
        } else {
            isButton = step(button.x, d);
            d = min(d, button.x);
        }
    }

    if (d > 0.0) {
        // Wide soft shadow under the menu, in Bayer steps
        float3 below = sdRoundBoxGrad(pm - float2(0.0, 7.0 * uDensity), uMenuHalf, uMenuRadius);
        float far = max(below.x, 0.0) / (13.0 * uDensity);
        float shade = mix(0.10, 0.20, uFrost) * uPlatter * uVisibility * exp(-0.5 * far * far);
        shade = floor(shade * 40.0 + bayer8(cell)) / 40.0;
        return half4(0.0, 0.0, 0.0, half(shade));
    }

    // Rounder normals than the outline, as on the panel
    float softRadius = min(uMenuRadius * 1.6667, min(uMenuHalf.x, uMenuHalf.y));
    float2 n = mix(sdRoundBoxGrad(pm, uMenuHalf, softRadius).yz, button.yz, isButton);
    n = n / max(length(n), 0.001);
    float depth = -d;
    float bevel = max(mix(min(0.6 * uMenuRadius, 20.0 * uDensity), 0.6 * uButtonRadius, isButton), 1.0);
    float u = clamp(depth / bevel, 0.0, 1.0);
    float inv = 1.0 - u;
    float asButton = max(isButton, 1.0 - uPlatter);

    // The backdrop: slight magnification, inward fold at the rim, ripple under the finger
    float2 menuSpine = max(uMenuHalf - float2(uMenuRadius), float2(0.0));
    float2 buttonSpine = max(uButtonHalf - float2(uButtonRadius), float2(0.0));
    float2 fromSpine = mix(
        pm - clamp(pm, -menuSpine, menuSpine),
        pb - clamp(pb, -buttonSpine, buttonSpine),
        isButton
    );
    float2 bend = -(0.04 + 0.06 * uGlow) * (1.0 - 0.30 * u) * fromSpine;
    float2 toTouch = c - uTouch;
    if (uGlow > 0.001) {
        float t = length(toTouch) / (84.0 * uDensity);
        bend -= toTouch * exp(-1.5 * t * t) * 0.08 * uGlow;
    }
    float shift = -mix(0.62, 0.30, asButton) * inv * inv * inv * bevel;
    float2 q = snapped(c + bend + n * shift, px);
    // Light splits only where it is bent and held. The iPhone's moving glass stays neutral, and over
    // a dark gap a split shows as red and green patches
    float split = 0.05 * uGlow * bevel * smoothstep(0.40, 0.12, u);

    float3 clear = float3(0.0);
    if (uSolid < 0.5 && (uFrost < 0.999 || asButton > 0.001)) {
        clear = entry(q, 0.0).rgb;
        if (split > 0.25) {
            clear.r = entry(snapped(c + bend + n * (shift - split), px), 0.0).r;
            clear.b = entry(snapped(c + bend + n * (shift + split), px), 0.0).b;
        }
        float r = 0.792 * uDensity;
        float3 around = 0.25 * float3(entry(q + float2(r, r), 0.0).rgb + entry(q + float2(-r, r), 0.0).rgb
            + entry(q + float2(r, -r), 0.0).rgb + entry(q + float2(-r, -r), 0.0).rgb);
        clear = mix(clear, around, uButtonSoft);
    }

    float3 col = float3(0.110, 0.157, 0.212);
    if (uSolid < 0.5 && asButton < 0.999) {
        float3 lin = clear;
        // The rim is softer than the middle, so an edge folded into it is not cut out hard
        float frost = max(uFrost, 0.9 * uPlatter * smoothstep(1.0, 0.25, u));
        if (frost > 0.001) {
            float3 frosted = entry(q, 1.0).rgb;
            if (split > 0.25) {
                frosted.r = entry(snapped(c + bend + n * (shift - split), px), 1.0).r;
                frosted.b = entry(snapped(c + bend + n * (shift + split), px), 1.0).b;
            }
            lin = mix(clear, frosted, frost);
        }
        float y = clamp(dot(lin, LUMA), 0.0, 1.0);
        float eased = mix(0.105, uMaxLuma, y * (1.7 - 0.7 * y));
        col = clamp(float3(eased) + 0.95 * (lin - float3(y)), 0.0, 1.0);
        col = stained(col, y, uMenuTint, uMaxLuma);
    }
    // The light of the press stays in the tip when the droplet drops out of it
    float lit = mix(1.0, smoothstep(0.30, 0.50, isButton), smoothstep(0.0, 0.3, uPlatter));
    if (uSolid < 0.5 && asButton > 0.001) {
        float3 lin = clear;
        if (uButtonFrost > 0.001) lin = mix(clear, entry(q, 1.0).rgb, uButtonFrost);
        float y = clamp(dot(lin, LUMA), 0.0, 1.0);
        float3 glass = stained(clearGlass(lin, y, uButtonMilk), y, uButtonTint, uButtonLuma);
        glass = touchFill(glass, uFlush * lit, uShineMost);
        col = mix(col, glass, asButton);
    }

    // Opposing specular rims over a dark contour
    float lobe = pow(max(dot(n, float2(-0.70710678)), 0.0), 6.0)
        + 0.55 * pow(max(dot(n, float2(0.70710678)), 0.0), 6.0);
    float lobeQ = floor(lobe * 4.0 + bayer8(cell)) / 4.0;
    float c0 = step(depth, max(px * 1.35, uDensity * 0.9));
    float c1 = step(depth, max(px * 2.6, uDensity * 1.8)) - c0;
    float shine = lobeQ * mix(0.8, 1.0, asButton);
    float3 rim = float3(0.92, 0.96, 1.0) * (c0 * (0.08 + 0.38 * shine) + c1 * 0.14 * shine);
    float contour = 1.0 - (c0 + c1) * (1.0 - clamp(lobe * 2.5, 0.0, 1.0)) * 0.30;
    float sheen = smoothstep(bevel * 0.85, 0.0, depth) * (1.0 - c0);
    col = col * contour + rim
        + float3(0.045, 0.062, 0.080) * sheen * max(0.0, -dot(n, float2(-0.70710678)) * 0.35 + 0.65);

    col = mix(col, float3(0.86, 0.91, 0.96), 0.75 * uEdge * (c0 + c1));

    if (uGlow > 0.001) {
        float sigma = 56.0 * uDensity;
        float d2 = dot(toTouch, toTouch) / (sigma * sigma);
        float g = 0.09 * exp(-0.5 * d2) + 0.06 * exp(-2.5 * d2) + (c0 * 0.44 + c1 * 0.22) * exp(-0.9 * d2);
        col += float3(0.90, 0.96, 1.0) * (floor(g * uGlow * 32.0 + bayer8(cell)) / 32.0);
    }
    col = clamp(col + ign(cell) / 255.0, 0.0, 1.0);

    if (uLight > 0.001 && isButton < 0.5) {
        float held = sdRoundBoxGrad(toRows(c) - uLightCenter, uLightHalf, uLightRadius).x;
        col = mix(col, float3(0.941, 0.965, 1.0), uLight * uRows * step(held, 0.0));
    }

    // Text in the glass: the growing rim stretches it and folds it back on itself
    if (uRows > 0.004) {
        float reach = min(36.0 * uDensity, 0.8 * min(uMenuHalf.x, uMenuHalf.y));
        float ri = 1.0 - clamp(depth / reach, 0.0, 1.0);
        float pull = 0.62 * reach * ri * ri * ri * uWarp;
        half4 text;
        if (pull < 0.5) {
            text = rowsAt(toRows(fragCoord));
        } else {
            text = rowsAt(toRows(c - n * pull));
        }
        text *= half(uRows * (1.0 - isButton));
        col = float3(text.rgb) + col * (1.0 - float(text.a));
    }

    if (uGlyph > 0.004) {
        float2 g = fragCoord - uButtonCenter + 0.5 * uGlyphSize;
        if (g.x >= 0.0 && g.y >= 0.0 && g.x < uGlyphSize.x && g.y < uGlyphSize.y) {
            float2 at = g + float2(0.0, 4.0 * uStage.y);
            float2 low = float2(0.5, 4.0 * uStage.y + 0.5);
            float2 high = low + uGlyphSize - float2(1.0);
            half4 mark = uAtlas.eval(at);
            float r = 3.0 * uDensity * (1.0 - uGlyph);
            if (r > 0.5) {
                mark = 0.2 * (mark + uAtlas.eval(clamp(at + float2(r, 0.0), low, high))
                    + uAtlas.eval(clamp(at - float2(r, 0.0), low, high))
                    + uAtlas.eval(clamp(at + float2(0.0, r), low, high))
                    + uAtlas.eval(clamp(at - float2(0.0, r), low, high)));
            }
            mark *= half(uGlyph);
            col = float3(mark.rgb) + col * (1.0 - float(mark.a));
        }
    }

    if (uShinePeak > 1.0) {
        // HDR: the finger on the rows, and what is left of the press on the button, text and all
        float light = max(shineLight(toTouch, 70.0 * uDensity, uGlow, bayer8(cell)), uFlush * lit * asButton);
        // The rows are hardly filled with light, so their text needs only a little of it
        col = touchBoost(col, light, c0 * (0.25 + 0.45 * clamp(lobeQ, 0.0, 1.0)), mix(0.4, 1.0, asButton));
    }

    // Really see-through: the button it trades places with may not be in the backdrop
    return half4(half3(col * uVisibility), half(uVisibility));
}
"""

internal fun createGlassMenuShader(): RuntimeShader = hdrAwareShader(GLASS_MENU_AGSL)
