package com.sparkweather.core.shaders

import android.graphics.RuntimeShader

internal const val ROUND_BOX_SDF_AGSL = """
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
"""

/**
 * Clear glass, from crystal to milk. [GlassClearStyle] says how the transparency setting moves it.
 * Milk lifts black and flattens what is behind, as frosted glass does, but keeps its colour.
 */
internal const val CLEAR_GLASS_AGSL = """
float3 clearGlass(float3 lin, float y, float milk) {
    float3 crystal = float3(y) + 1.14 * (lin - float3(y));
    float3 milky = float3(mix(0.20, 0.52, y)) + float3(-0.012, 0.002, 0.022) + 0.80 * (lin - float3(y));
    return clamp(mix(crystal, milky, milk), 0.0, 1.0);
}
"""

/**
 * Frosted glass fill, premultiplied, at [p] px from the centre of a pixel-stepped rounded box.
 * The including shader declares uDensity, uPixelSize, uIsDark, uTintAmount, uSpecularBoost and
 * uCustomTint. `edge` is the strength of its bright rim and dark contour, 0..1.
 */
private const val FROSTED_GLASS_AGSL = """
half4 frostedGlass(float2 p, float2 halfSize, float radiusPx, float edge) {
    float px = max(uPixelSize, 1.0);
    float3 shp = sdRoundBoxGrad(p, halfSize, radiusPx);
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
    float contourMask = edge * smoothstep(2.6 * uDensity, 0.5 * uDensity, depthPx) * (1.0 - clamp(specLobe * 2.0, 0.0, 1.0));
    rgb = mix(rgb, float3(0.02, 0.04, 0.07), contourMask * 0.8);
    a = mix(a, 0.72, contourMask * uIsDark);

    outerCell *= edge;
    rimMask *= edge;
    float rimBoost = (outerCell * (0.08 + 0.42 * specLobe) + rimMask * specLobe * 0.30) * uSpecularBoost;
    rgb = clamp(rgb + float3(0.88, 0.94, 1.0) * rimBoost, 0.0, 1.0);
    a = clamp(a + outerCell * (0.34 + 0.28 * specLobe) + rimMask * specLobe * 0.20, 0.0, 0.98);

    float outA = a * cov;
    return half4(half3(rgb * outA), half(outA));
}

half4 frostedGlass(float2 p, float2 halfSize, float radiusPx) {
    return frostedGlass(p, halfSize, radiusPx, 1.0);
}

/**
 * Translucent glass pill without the card's dark flank contour, so a control sitting on a bright
 * sky reflects a delicate light rim instead of drawing a black outline.
 */
half4 frostedGlassLightRim(float2 p, float2 halfSize, float radiusPx, float edge) {
    half4 o = frostedGlass(p, halfSize, radiusPx, 0.0);
    if (o.a <= 0.0 || edge <= 0.001) return o;
    float px = max(uPixelSize, 1.0);
    float3 shp = sdRoundBoxGrad(p, halfSize, radiusPx);
    float depthPx = max(-shp.x, 0.0);
    float2 n = shp.yz;
    float outerCell = step(depthPx, max(px * 1.25, uDensity * 0.85));
    float rimPx = max(1.8 * uDensity, px * 2.5);
    float rimMask = smoothstep(rimPx, px * 0.35, depthPx);
    float2 L1 = float2(-0.70710678, -0.70710678);
    float2 L2 = float2( 0.70710678,  0.70710678);
    float specLobe = pow(max(dot(n, L1), 0.0), 4.0) + 0.65 * pow(max(dot(n, L2), 0.0), 4.0);
    half rim = half(edge * (outerCell * (0.08 + 0.42 * specLobe) + rimMask * specLobe * 0.28) * uSpecularBoost);
    return half4(half3(0.90, 0.95, 1.0) * rim, rim) + o * (1.0 - rim);
}
"""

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
uniform float uTopPx;         // The card starts this far down, where a pinned header cuts it
uniform float uFill;          // 0.0 = edge only
uniform float uEdge;          // 1.0 = hard light edge (Increase Contrast)
$ROUND_BOX_SDF_AGSL
$FROSTED_GLASS_AGSL
half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cellCenter = (floor(fragCoord / px) + 0.5) * px;
    float2 origin = float2(0.0, uTopPx);
    float2 halfSize = 0.5 * (uSize - origin);
    float2 p = cellCenter - origin - halfSize;
    float radius = min(uRadiusPx, min(halfSize.x, halfSize.y));
    half4 o = (uFill > 0.5) ? frostedGlass(p, halfSize, radius) : half4(0.0);
    if (uEdge > 0.5) {
        float d = sdRoundBoxGrad(p, halfSize, radius).x;
        if (d <= 0.0 && d > -1.05 * max(px, uDensity)) {
            half e = 0.62;
            o = half4(half3(0.86, 0.91, 0.97) * e, e) + o * (1.0 - e);
        }
    }
    return o;
}
"""

/**
 * 2. 1-tap high-DPI pixel quantizer for crisp tall iOS-proportioned hero typography.
 */
internal const val PIXEL_TEXT_QUANTIZE_AGSL = """
uniform shader uContent;
uniform float2 uSize;
uniform float uPixelSize;
half4 main(float2 fragCoord) {
    if (fragCoord.x < 0.0 || fragCoord.y < 0.0 || fragCoord.x >= uSize.x || fragCoord.y >= uSize.y) {
        return half4(0.0);
    }
    float px = max(uPixelSize, 1.0);
    float2 q = clamp(floor(fragCoord / px) * px + 0.5 * px, float2(0.5), max(uSize - float2(0.5), float2(0.5)));
    half4 c = uContent.eval(q);
    half a = smoothstep(half(0.28), half(0.56), c.a);
    half3 rgb = (c.a > half(0.01)) ? clamp(c.rgb / c.a, half3(0.0), half3(1.0)) : half3(0.0);
    return half4(rgb * a, a);
}
"""

/**
 * 3. Full refractive pixelated iOS 27 Liquid Glass AGSL shader for the floating circular
 *    dock buttons (sampling full sceneLayer!) and the search capsule.
 *
 *    Includes convex spherical center magnification + strong cubic inward rim fold +
 *    subtle resting / vivid stretch chromatic RGB dispersion so foreground cards, text,
 *    and bars visibly magnify & bend inside the circular glass rims!
 */
internal const val PIXEL_LIQUID_GLASS_AGSL = """
uniform shader uSharp;        // Full sceneLayer (dock buttons) OR sharp skyLowResLayer (capsule)
uniform float2 uSize;         // View physical size in px
uniform float uDensity;       // Screen density px/dp
uniform float uPixelSize;     // Fine virtual pixel grid cell size in px (default 2.0)
uniform float uPreBlurred;    // 1.0 = uSharp is already frosted (panels and the controls on them)
uniform float uRadiusPx;      // Effective visual corner radius in px
uniform float uGradRadiusPx;  // CoreAnimation 5/3 * r normal radius clamped to min(w,h)/2
uniform float uOvalization;   // 0.0 for h <= 64 dp
uniform float uBevelPx;       // W = 0.6 * r
uniform float uFoldStrength;  // 0.50 resting dock button -> 0.90 pressed/stretched
uniform float uDispersion;    // 0.028 resting -> 0.115 stretched
uniform float uIsDark;        // 1.0 = Dark mode
uniform float uIsClear;       // 1.0 = Clear (crystal refraction)
uniform float uTintAmount;    // iOS 27 Transparency Slider [0.0 .. 1.0]
uniform float uSoftness;      // Clear glass: share of the four soft taps
uniform float uMilk;          // Clear glass: 0.0 crystal .. 1.0 milk
uniform float uMaxLumaSDR;    // 0.725 compact pill
uniform float uBleedAmount;   // 0.0 compact
uniform float uPressProgress; // 0.0 rest -> 1.0 held
uniform float2 uTouchPos;     // Touch position in view-local px
uniform float uShineReach;    // How far the light of a touch has come, px
uniform float uShineMost;     // Luminance that what lies on the lit glass can stand
uniform float uShineBody;     // 1.0 = in HDR the body and what lies on it go above white too
uniform float uSpecularBoost; // 1.60 dock buttons
uniform float uBlurScale;     // 0.22 clear crystal glass
layout(color) uniform half4 uCustomTint;

$ROUND_BOX_SDF_AGSL
$CLEAR_GLASS_AGSL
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

$TOUCH_SHINE_AGSL
float computeShiftPx(float u) {
    float invU = 1.0 - u;
    return -(uFoldStrength * invU * invU * invU * uBevelPx);
}

float ignDither(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
}

half4 main(float2 fragCoord) {
    if (fragCoord.x < 0.0 || fragCoord.y < 0.0 || fragCoord.x >= uSize.x || fragCoord.y >= uSize.y) {
        return half4(0.0);
    }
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
    float magFactor = 0.04 + 0.06 * uPressProgress;
    float2 spineHalf = max(halfSize - float2(uRadiusPx), float2(0.0));
    float2 fromSpine = p - clamp(p, -spineHalf, spineHalf);
    float2 magOffset = -magFactor * (1.0 - 0.30 * u) * fromSpine;
    float2 touchRipple = float2(0.0);
    if (uPressProgress > 0.001) {
        float touchSigma = max(min(min(uSize.x, uSize.y) * 1.15, 84.0 * uDensity), 1.0);
        float2 toTouch = cellCenter - uTouchPos;
        float dTouchN = length(toTouch) / touchSigma;
        touchRipple = -toTouch * exp(-1.5 * dTouchN * dTouchN) * 0.08 * uPressProgress;
    }
    float2 sampleCoord = safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftPx, px));

    // 4. Compact 5-tap sampling with subtle resting / vivid stretch RGB chromatic dispersion
    float uFold = (uFoldStrength > 0.334) ? (1.0 - 1.0 / sqrt(3.0 * uFoldStrength)) : 0.0;
    float mirrorMask = smoothstep(uFold + 0.14, max(uFold - 0.14, 0.0), u);
    float dispPx = uDispersion * uBevelPx * mirrorMask;
    float3 D;
    if (dispPx > 0.25) {
        float shiftR = shiftPx - dispPx;
        float shiftB = shiftPx + dispPx;
        D.r = uSharp.eval(safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftR, px))).r;
        D.g = uSharp.eval(sampleCoord).g;
        D.b = uSharp.eval(safeClampPx(snapToGrid(cellCenter + magOffset + touchRipple + n * shiftB, px))).b;
    } else {
        D = uSharp.eval(sampleCoord).rgb;
    }

    float3 lin = D;
    if (uPreBlurred < 0.5) {
        float rBlur = 3.6 * uDensity * uBlurScale;
        float3 b0 = uSharp.eval(safeClampPx(sampleCoord + float2( rBlur,  rBlur))).rgb;
        float3 b1 = uSharp.eval(safeClampPx(sampleCoord + float2(-rBlur,  rBlur))).rgb;
        float3 b2 = uSharp.eval(safeClampPx(sampleCoord + float2( rBlur, -rBlur))).rgb;
        float3 b3 = uSharp.eval(safeClampPx(sampleCoord + float2(-rBlur, -rBlur))).rgb;
        float3 B = 0.25 * (b0 + b1 + b2 + b3);

        float blurMix = (uIsClear > 0.5) ? uSoftness : 0.42;
        lin = mix(D, B, blurMix);
    }

    // 5. Vibrant chroma lift + subtle glass tone curve
    float3 LUMA_709 = float3(0.212639, 0.715169, 0.072192);
    float y = clamp(dot(lin, LUMA_709), 0.0, 1.0);
    float3 col;
    if (uPreBlurred > 0.5) {
        // Dark platter curve: lifts black, then eases into the ceiling, so a bright sky keeps its
        // shapes instead of clipping flat. Chroma is kept, as on the iPhone.
        float eased = mix(0.105, uMaxLumaSDR, y * (1.7 - 0.7 * y));
        col = clamp(float3(eased) + 0.95 * (lin - float3(y)), 0.0, 1.0);
    } else if (uIsClear > 0.5) {
        col = clearGlass(lin, y, uMilk);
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

    col = clamp(col + ignDither(cell) / 255.0, 0.0, 1.0);

    // 8. A finger lights up the whole body from below, nearly evenly, and the rim a little more
    if (uPressProgress > 0.001) {
        float light = shineLight(cellCenter - uTouchPos, uShineReach, uPressProgress, bayer8(cell));
        col = touchFill(col, light, uShineMost);
        col = touchBoost(col, light, c0 * (0.25 + 0.45 * clamp(lobeQ, 0.0, 1.0)), uShineBody);
    }
    return half4(half3(col * cov), half(cov));
}
"""

/**
 * 4. Segmented selector: track, icons and the lifted iOS 27 lens resolved in one pass over the
 *    whole control, so every pixel is either plain or refracted and nothing shows through twice.
 *
 *    The lens applies two opposite warps, both identity in its middle:
 *     - icons sample INWARD near the left and right caps, so they keep their size until the rim
 *       reaches them and then flare out along it;
 *     - the track samples OUTWARD, pulling its edges and the space beyond them into the lens.
 *    Icon dispersion is signed by the quadrant: blue leads at top-left and bottom-right, red at
 *    top-right and bottom-left.
 */
internal const val PIXEL_SEGMENTED_LENS_AGSL = """
uniform shader uIcons;        // Icons only, on transparency
uniform float2 uTrackCenter;  // Layer-local px
uniform float2 uTrackHalf;
uniform float2 uLensCenter;
uniform float2 uLensHalf;
uniform float uLift;          // 0.0 = resting selection .. 1.0 = lifted glass
uniform float uDensity;
uniform float uPixelSize;
uniform float uIsDark;
uniform float uTintAmount;
uniform float uSpecularBoost; // Track rim
uniform float uBackdropDrop;  // How far below the track its backdrop is drawn; 0.0 = none
uniform float2 uTouchPos;     // Finger, layer-local px
uniform float uPressProgress; // 0.0 rest -> 1.0 held
uniform float uShine;         // The touch as HDR sees it; also for sliders, which have no glow in SDR
uniform float uBody;          // Opacity of a resting solid thumb over the icons (sliders)
layout(color) uniform half4 uCustomTint; // Track tint
$ROUND_BOX_SDF_AGSL
$FROSTED_GLASS_AGSL
float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

$TOUCH_SHINE_AGSL
// Seen through the lens the track has no `edge`: on the iPhone its fill just ends there, in a soft
// step of shade, and its rim never shows as a line inside the lens. Even at rest the track omits
// the card's dark flank contour so it never draws a black outline on bright daytime skies.
half4 track(float2 pos, float edge) {
    float2 p = pos - uTrackCenter;
    half4 o = frostedGlassLightRim(p, uTrackHalf, uTrackHalf.y, edge);
    if (o.a <= 0.0) return o;
    float px = max(uPixelSize, 1.0);
    float3 shape = sdRoundBoxGrad(p, uTrackHalf, uTrackHalf.y);
    float depth = max(-shape.x, 0.0);

    if (uBackdropDrop > 0.0) {
        // The same inward fold at the rim as every other piece of resting glass
        float bevel = 0.62 * uTrackHalf.y;
        float e = 1.0 - clamp(depth / bevel, 0.0, 1.0);
        float2 q = pos - shape.yz * (0.72 * bevel * e * e);
        q = (floor(q / px) + 0.5) * px;
        half4 behind = uIcons.eval(q + float2(0.0, uBackdropDrop));
        o = o + behind * (1.0 - o.a);
    }

    if (uPressProgress > 0.001) {
        float2 cell = floor(pos / px);
        float2 dt = (pos - uTouchPos) / (1.5 * uTrackHalf.y);
        float d2 = dot(dt, dt);
        float g = edge * (0.10 * exp(-0.5 * d2) + 0.07 * exp(-2.5 * d2));
        half glow = half(floor(g * uPressProgress * 32.0 + bayer8(cell)) / 32.0);
        o = half4(half3(0.90, 0.96, 1.0) * glow, glow) + o * (1.0 - glow);
    }
    return o;
}

half4 main(float2 fragCoord) {
    // Below the control lies only the backdrop that the track samples
    if (uBackdropDrop > 0.0 && fragCoord.y >= uBackdropDrop) return half4(0.0);
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    float2 cellCenter = (cell + 0.5) * px;
    float2 p = cellCenter - uLensCenter;
    float R = min(uLensHalf.x, uLensHalf.y);
    float3 shape = sdRoundBoxGrad(p, uLensHalf, R);
    float depth = -shape.x;

    if (depth < 0.0) {
        half4 plain = track(cellCenter, 1.0);
        half4 ic = uIcons.eval(fragCoord);
        half4 o = ic + plain * (1.0 - ic.a);
        // One dark cell hugging the lifted silhouette
        half shade = half(0.34 * uLift * step(-depth, px * 1.25));
        return half4(o.rgb * (1.0 - shade), o.a + (1.0 - o.a) * shade);
    }

    float2 n = shape.yz;

    // Track: outward
    float tu = 1.0 - clamp(depth / R, 0.0, 1.0);
    half4 o = track(cellCenter + n * (0.45 * R * uLift * tu * tu), 1.0 - uLift);

    // Resting selection fill thins into nearly clear glass as the lens lifts, and sits below
    // the icons so they keep their colour
    half veil = half(mix(0.12, 0.05, uLift));
    o = half4(half3(0.557, 0.706, 0.847) * veil, veil) + o * (1.0 - veil);

    // Icons: inward, left and right caps only. The radial pull stretches them out to the rim and
    // the vertical one flares them along it; more radial pull would hide more of an icon that the
    // rim has only just reached.
    float iu = 1.0 - clamp(depth / (0.88 * R), 0.0, 1.0);
    float2 pull = (n * (0.28 * R) + float2(0.0, 0.22 * p.y)) * (uLift * iu * iu * n.x * n.x);
    if (dot(pull, pull) < 0.25) {
        half4 ic = uIcons.eval(fragCoord);
        o = ic + o * (1.0 - ic.a);
    } else {
        float2 q = p / uLensHalf;
        float split = 0.52 * clamp(2.6 * q.x * q.y, -1.0, 1.0);
        float2 mid = cellCenter - pull;
        float2 spread = pull * split;
        // Five wavelengths, red to blue. One sample point per cell keeps the bands stepped.
        half4 s0 = uIcons.eval(mid + spread);
        half4 s1 = uIcons.eval(mid + 0.5 * spread);
        half4 s2 = uIcons.eval(mid);
        half4 s3 = uIcons.eval(mid - 0.5 * spread);
        half4 s4 = uIcons.eval(mid - spread);
        half3 w0 = half3(0.50, 0.00, 0.00);
        half3 w1 = half3(0.35, 0.30, 0.00);
        half3 w2 = half3(0.15, 0.40, 0.15);
        half3 w3 = half3(0.00, 0.30, 0.35);
        half3 w4 = half3(0.00, 0.00, 0.50);
        half3 light = w0 * s0.rgb + w1 * s1.rgb + w2 * s2.rgb + w3 * s3.rgb + w4 * s4.rgb;
        half3 cover = w0 * s0.a + w1 * s1.a + w2 * s2.a + w3 * s3.a + w4 * s4.a;
        half hi = max(cover.r, max(cover.g, cover.b));
        half lo = min(cover.r, min(cover.g, cover.b));
        // Where wavelengths disagree show pure spectrum, so tinted icons fringe as vividly
        light = mix(light, cover, 0.85 * (hi - lo));
        o = half4(light + o.rgb * (half3(1.0) - cover), max(o.a, hi));
    }

    // A resting slider thumb is a solid bead that turns to glass as it lifts
    half body = half(uBody * (1.0 - uLift));
    if (body > 0.0) {
        float shade = floor(3.0 * clamp(0.5 + 0.5 * p.y / R, 0.0, 1.0) + bayer8(cell)) / 3.0;
        half3 bead = mix(half3(0.97, 0.985, 1.0), half3(0.78, 0.85, 0.92), half(shade));
        o = half4(bead * body, body) + o * (1.0 - body);
    }

    // Bayer-stepped +45 / -135 degree specular rim over a faint all-round edge
    float lobe = pow(max(dot(n, float2(-0.70710678)), 0.0), 6.0)
        + 0.55 * pow(max(dot(n, float2(0.70710678)), 0.0), 6.0);
    float lobeQ = floor(lobe * 4.0 + bayer8(cell)) / 4.0;
    float c0 = step(depth, max(px * 1.35, uDensity * 0.9));
    float c1 = step(depth, max(px * 2.6, uDensity * 1.8)) - c0;
    half rim = half(c0 * (0.16 + 0.42 * lobeQ) + c1 * 0.12 * lobeQ);
    o = half4(half3(0.92, 0.96, 1.0) * rim, rim) + o * (1.0 - rim);
    if (uShinePeak > 1.0) {
        float light = shineLight(cellCenter - uTouchPos, 56.0 * uDensity, uShine * uLift, bayer8(cell));
        o = touchShineOver(o, light, lensEdge(depth, R, c0, lobeQ));
    }
    return o;
}
"""

internal fun createCardGlassOverlayShader(): RuntimeShader = hdrAwareShader(CARD_GLASS_OVERLAY_AGSL)
internal fun createPixelTextQuantizeShader(): RuntimeShader = RuntimeShader(PIXEL_TEXT_QUANTIZE_AGSL)
internal fun createPixelLiquidGlassShader(): RuntimeShader = hdrAwareShader(PIXEL_LIQUID_GLASS_AGSL)
internal fun createPixelSegmentedLensShader(): RuntimeShader = hdrAwareShader(PIXEL_SEGMENTED_LENS_AGSL)
