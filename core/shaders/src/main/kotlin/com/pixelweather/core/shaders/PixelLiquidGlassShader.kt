package com.pixelweather.core.shaders

import android.graphics.RuntimeShader

/**
 * 1. ZERO-FBO card glass overlay (ShaderBrush drawn directly over clipped blurred sky).
 *    Delivers exact pixelated rounded corners, iOS 27 frost tint, opposing +45°/-135°
 *    specular rims, and dark flank contour with ZERO RenderEffect FBO allocations!
 */
internal const val CARD_GLASS_OVERLAY_AGSL = """
uniform float2 uSize;
uniform float uDensity;
uniform float uPixelSize;
uniform float uRadiusPx;
uniform float uIsDark;
uniform float uTintAmount;
uniform float uSpecularBoost;
layout(color) uniform half4 uCustomTint;

float3 sdRoundBoxGrad(float2 p, float2 b, float r) {
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - (b - float2(r));
    if (q.x > 0.0 || q.y > 0.0) {
        float2 m = max(q, float2(0.0));
        float l = length(m);
        float2 n = (l > 1e-5) ? (s * (m / l)) : normalize(s);
        return float3(l - r, n.x, n.y);
    }
    float d = max(q.x, q.y) - r;
    float2 n = (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);
    return float3(d, n.x, n.y);
}

half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cellCenter = (floor(fragCoord / px) + 0.5) * px;
    float2 halfSize = 0.5 * uSize;
    float2 p = cellCenter - halfSize;

    float3 shp = sdRoundBoxGrad(p, halfSize, uRadiusPx);
    float d = shp.x;
    float cov = step(d, 0.0);
    if (cov <= 0.001) return half4(0.0);

    float2 n = shp.yz;
    float depthPx = max(-d, 0.0);

    // Base iOS 27 translucent glass veil driven by Transparency Slider (uTintAmount)
    float baseAlpha = mix(0.20, 0.58, clamp(uTintAmount, 0.0, 1.0));
    float3 baseCol = mix(float3(0.88, 0.92, 0.96), float3(0.10, 0.14, 0.19), uIsDark);
    float3 rgb = baseCol;
    float a = baseAlpha;

    if (uCustomTint.a > 0.001) {
        float ta = float(uCustomTint.a);
        float3 tRgb = float3(uCustomTint.rgb);
        rgb = mix(rgb, tRgb, ta * 0.82);
        a = clamp(a + ta * 0.36, 0.0, 0.92);
    }

    // Crisp all-around pixelated rounded rim + opposing +45°/-135° specular glints
    float outerCell = step(depthPx, max(px * 1.25, uDensity * 0.85));
    float rimPx = max(1.8 * uDensity, px * 2.5);
    float rimMask = smoothstep(rimPx, px * 0.35, depthPx);
    float2 L1 = float2(-0.70710678, -0.70710678);
    float2 L2 = float2( 0.70710678,  0.70710678);
    float specLobe = pow(max(dot(n, L1), 0.0), 4.0) + 0.65 * pow(max(dot(n, L2), 0.0), 4.0);

    // Subtle dark inner contour on perpendicular flanks (iOS 27 depth separation)
    float contourMask = smoothstep(2.6 * uDensity, 0.5 * uDensity, depthPx) * (1.0 - clamp(specLobe * 2.0, 0.0, 1.0));
    rgb = mix(rgb, float3(0.02, 0.04, 0.07), contourMask * 0.8);
    a = mix(a, 0.72, contourMask * uIsDark);

    float rimBoost = (outerCell * (0.08 + 0.42 * specLobe) + rimMask * specLobe * 0.30) * uSpecularBoost;
    rgb = clamp(rgb + float3(0.88, 0.94, 1.0) * rimBoost, 0.0, 1.0);
    a = clamp(a + outerCell * (0.34 + 0.28 * specLobe) + rimMask * specLobe * 0.20, 0.0, 0.98);

    float outA = a * cov;
    return half4(half3(rgb * outA), half(outA));
}
"""

/**
 * 2. 1-tap high-DPI pixel quantizer for crisp tall iOS-proportioned hero typography.
 */
internal const val PIXEL_TEXT_QUANTIZE_AGSL = """
uniform shader uContent;
uniform float uPixelSize;
half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 q = floor(fragCoord / px) * px + 0.5 * px;
    half4 c = uContent.eval(q);
    half a = smoothstep(half(0.28), half(0.56), c.a);
    half3 rgb = (c.a > half(0.01)) ? clamp(c.rgb / c.a, half3(0.0), half3(1.0)) : half3(0.0);
    return half4(rgb * a, a);
}
"""

/**
 * 3. Full refractive pixelated iOS 27 Liquid Glass AGSL shader for the floating circular
 *    dock buttons (sampling full sceneLayer!) and 3-tab lifted-lens capsule pill.
 *
 *    Includes convex spherical center magnification + strong cubic inward rim fold +
 *    subtle resting / vivid stretch chromatic RGB dispersion so foreground cards, text,
 *    and bars visibly magnify & bend inside the circular glass rims!
 */
internal const val PIXEL_LIQUID_GLASS_AGSL = """
uniform shader uSharp;        // Full sceneLayer (dock buttons) OR sharp skyLowResLayer (capsule/thumb)
uniform float2 uSize;         // View physical size in px
uniform float uDensity;       // Screen density px/dp
uniform float uPixelSize;     // Fine virtual pixel grid cell size in px (default 2.0)
uniform float uPreBlurred;    // Reserved (0.0 for buttons/lens)
uniform float uRadiusPx;      // Effective visual corner radius in px
uniform float uGradRadiusPx;  // CoreAnimation 5/3 * r normal radius clamped to min(w,h)/2
uniform float uOvalization;   // 0.0 for h <= 64 dp
uniform float uBevelPx;       // W = 0.6 * r
uniform float uFoldStrength;  // 0.50 resting dock button -> 0.90 pressed/stretched
uniform float uIsLiftedLens;  // 0.0 = convex + inward fold, 1.0 = outward lifted lens
uniform float uDispersion;    // 0.028 resting -> 0.115 stretched
uniform float uIsDark;        // 1.0 = Dark mode
uniform float uIsClear;       // 1.0 = Clear (crystal refraction)
uniform float uTintAmount;    // iOS 27 Transparency Slider [0.0 .. 1.0]
uniform float uMaxLumaSDR;    // 0.725 compact pill
uniform float uBleedAmount;   // 0.0 compact
uniform float uPressProgress; // 0.0 rest -> 1.0 held
uniform float2 uTouchPos;     // Touch position in view-local px
uniform float uSpecularBoost; // 1.60 dock buttons
uniform float uBlurScale;     // 0.22 clear crystal glass
layout(color) uniform half4 uCustomTint;

float3 sdRoundBoxGrad(float2 p, float2 b, float r) {
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - (b - float2(r));
    if (q.x > 0.0 || q.y > 0.0) {
        float2 m = max(q, float2(0.0));
        float l = length(m);
        float2 n = (l > 1e-5) ? (s * (m / l)) : normalize(s);
        return float3(l - r, n.x, n.y);
    }
    float d = max(q.x, q.y) - r;
    float2 n = (q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y);
    return float3(d, n.x, n.y);
}

float2 safeClampPx(float2 p) {
    return clamp(p, float2(0.5), max(uSize - float2(0.5), float2(1.0)));
}

float2 snapToGrid(float2 p, float px) {
    return (floor(p / px) + 0.5) * px;
}

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

float computeShiftPx(float u) {
    if (uIsLiftedLens > 0.5) {
        float rim = 1.0 - smoothstep(0.0, 1.0, u);
        return rim * rim * 0.42 * uBevelPx * uPressProgress;
    }
    float invU = 1.0 - u;
    return -(uFoldStrength * invU * invU * invU * uBevelPx);
}

float ignDither(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
}

half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    float2 cellCenter = (cell + 0.5) * px;
    float2 halfSize = 0.5 * uSize;
    float2 p = cellCenter - halfSize;

    // 1. Pixel-quantized circular/capsule SDF mask
    float3 shape = sdRoundBoxGrad(p, halfSize, uRadiusPx);
    float d = shape.x;
    float cov = step(d, 0.0);
    if (cov <= 0.001) return half4(0.0);

    // 2. Rounder-box normal (5/3 * r)
    float3 gradShape = sdRoundBoxGrad(p, halfSize, uGradRadiusPx);
    float2 n = gradShape.yz;

    // 3. Convex spherical center magnification + strong cubic inward rim fold
    float depthPx = max(-d, 0.0);
    float u = clamp(depthPx / max(uBevelPx, 1.0), 0.0, 1.0);
    float shiftPx = computeShiftPx(u);
    float magFactor = (uIsLiftedLens > 0.5)
        ? (0.18 * uPressProgress)
        : (0.04 + 0.06 * uPressProgress);
    float2 spineHalf = max(halfSize - float2(uRadiusPx), float2(0.0));
    float2 fromSpine = p - clamp(p, -spineHalf, spineHalf);
    float2 magOffset = -magFactor * (1.0 - 0.30 * u) * fromSpine;
    float2 touchRipple = float2(0.0);
    if (uPressProgress > 0.001) {
        float touchSigma = max(min(uSize.x, uSize.y) * 1.15, 1.0);
        float2 toTouch = cellCenter - uTouchPos;
        float dTouchN = length(toTouch) / touchSigma;
        touchRipple = -toTouch * exp(-1.5 * dTouchN * dTouchN) * 0.08 * uPressProgress;
    }
    float2 sampleCoord = safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftPx, px));

    // 4. Compact 5-tap sampling with subtle resting / vivid stretch RGB chromatic dispersion
    float uFold = (uFoldStrength > 0.334) ? (1.0 - 1.0 / sqrt(3.0 * uFoldStrength)) : 0.0;
    float mirrorMask = (uIsLiftedLens > 0.5)
        ? pow(1.0 - u, 2.2)
        : smoothstep(uFold + 0.14, max(uFold - 0.14, 0.0), u);
    float dispPx = uDispersion * uBevelPx * mirrorMask;
    float3 D;
    if (dispPx > 0.25) {
        float shiftR = (uIsLiftedLens > 0.5) ? max(shiftPx - dispPx, 0.0) : (shiftPx - dispPx);
        float shiftB = shiftPx + dispPx;
        D.r = uSharp.eval(safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftR, px))).r;
        D.g = uSharp.eval(sampleCoord).g;
        D.b = uSharp.eval(safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftB, px))).b;
    } else {
        D = uSharp.eval(sampleCoord).rgb;
    }

    float rBlur = 3.6 * uDensity * uBlurScale;
    float3 b0 = uSharp.eval(safeClampPx(sampleCoord + float2( rBlur,  rBlur))).rgb;
    float3 b1 = uSharp.eval(safeClampPx(sampleCoord + float2(-rBlur,  rBlur))).rgb;
    float3 b2 = uSharp.eval(safeClampPx(sampleCoord + float2( rBlur, -rBlur))).rgb;
    float3 b3 = uSharp.eval(safeClampPx(sampleCoord + float2(-rBlur, -rBlur))).rgb;
    float3 B = 0.25 * (b0 + b1 + b2 + b3);

    float blurMix = (uIsLiftedLens > 0.5) ? 0.10 : ((uIsClear > 0.5) ? mix(0.04, 0.32, clamp(uTintAmount, 0.0, 1.0)) : 0.42);
    float3 lin = mix(D, B, blurMix);

    // 5. Vibrant chroma lift + subtle glass tone curve
    float3 LUMA_709 = float3(0.212639, 0.715169, 0.072192);
    float y = clamp(dot(lin, LUMA_709), 0.0, 1.0);
    float3 col;
    if (uIsClear > 0.5) {
        float satGain = (uIsLiftedLens > 0.5) ? 1.06 : 1.14;
        col = clamp(float3(y) + satGain * (lin - float3(y)), 0.0, 1.0);
    } else {
        float mappedY = (1.0 - 0.34) * y + (28.0 / 255.0);
        mappedY = min(mappedY, uMaxLumaSDR);
        col = clamp(float3(mappedY) + 1.10 * (lin - float3(y)), 0.0, 1.0);
    }

    // 6. Subtle custom glass tint (AGSL layout(color) is already unpremultiplied)
    if (uCustomTint.a > 0.001) {
        float tintA = float(uCustomTint.a);
        float3 tintRGB = float3(uCustomTint.rgb);
        float lumaBracket = smoothstep(0.98, 0.15, y);
        float tintMix = (tintA > 0.75) ? tintA : tintA * (0.45 + 0.55 * lumaBracket);
        col = mix(col, tintRGB, tintMix);
    }

    // SDR luma ceiling before rim & finger glow so foreground glyphs stay high-contrast
    col *= min(1.0, uMaxLumaSDR / max(dot(col, LUMA_709), 0.001));

    // 7. 8x8 Bayer-stepped opposing +45° / -135° specular rim + dark flank contour
    float2 L1 = float2(-0.70710678, -0.70710678);
    float2 L2 = float2( 0.70710678,  0.70710678);
    float lobe = pow(max(dot(n, L1), 0.0), 6.0) + 0.55 * pow(max(dot(n, L2), 0.0), 6.0);
    float lobeQ = floor(lobe * 4.0 + bayer8(cell)) / 4.0;
    float c0 = step(depthPx, max(px * 1.35, uDensity * 0.9));
    float c1 = step(depthPx, max(px * 2.6, uDensity * 1.8)) - c0;
    col *= 1.0 - (c0 + c1) * (1.0 - clamp(lobe * 2.5, 0.0, 1.0)) * mix(0.10, 0.30, uIsDark);
    col += float3(0.92, 0.96, 1.0) * (c0 * (0.08 + 0.38 * lobeQ * uSpecularBoost) + c1 * 0.14 * lobeQ * uSpecularBoost);

    // Subtle inner glass bevel sheen
    float bevelBand = smoothstep(uBevelPx * 0.85, 0.0, depthPx) * (1.0 - c0);
    col += float3(0.045, 0.062, 0.080) * bevelBand * max(0.0, -dot(n, L1) * 0.35 + 0.65);

    // 8. Interactive Liquid Glass press & drag finger illumination (Bayer-stepped body pool + traveling rim)
    if (uPressProgress > 0.001) {
        float sigma = max(min(uSize.x, uSize.y) * 0.75, 1.0);
        float2 dt = cellCenter - uTouchPos;
        float d2 = dot(dt, dt) / (sigma * sigma);
        float g = 0.09 * exp(-0.5 * d2)
                + 0.06 * exp(-2.5 * d2)
                + (c0 * 0.44 + c1 * 0.22) * exp(-0.9 * d2);
        g = floor(g * uPressProgress * 32.0 + bayer8(cell)) / 32.0;
        col += float3(0.90, 0.96, 1.0) * g;
    }

    col = clamp(col + ignDither(cell) / 255.0, 0.0, 1.0);
    float outA = 1.0;
    if (uIsLiftedLens > 0.5) {
        float srcA = uSharp.eval(sampleCoord).a;
        outA = clamp(max(srcA + 0.12, max(col.r, max(col.g, col.b))), 0.0, 1.0);
    }
    float finalA = outA * cov;
    return half4(half3(col * finalA), half(finalA));
}
"""

internal fun createCardGlassOverlayShader(): RuntimeShader = RuntimeShader(CARD_GLASS_OVERLAY_AGSL)
internal fun createPixelTextQuantizeShader(): RuntimeShader = RuntimeShader(PIXEL_TEXT_QUANTIZE_AGSL)
internal fun createPixelLiquidGlassShader(): RuntimeShader = RuntimeShader(PIXEL_LIQUID_GLASS_AGSL)
