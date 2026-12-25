package com.sunsetweather.core.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.sunsetweather.core.model.WeatherSceneState
import kotlin.math.abs

/**
 * Procedural weather sky shader evaluated natively at VIRTUAL PIXEL GRID resolution
 * (e.g. 540x1080 at 2px on a 1080x2160 phone — 4x fewer fragments than physical res).
 *
 * Features:
 *  - Physically inspired 2-step volumetric cloud light march toward sun/moon position:
 *    Beer-Lambert optical depth attenuation + multi-scatter powder effect +
 *    Henyey-Greenstein forward-scattering silver lining (g = 0.68).
 *  - Unmistakable 6-stop curated tonal palette quantized strictly via 8x8 ordered Bayer
 *    dithering (exact dot-matrix "missing pixel" look matching twitter_2135593746108387464_0.mp4).
 *  - Detailed fbm3 moon craters (hidden on heavy overcast storm/snow), far diagonal rain mist,
 *    drifting snowflakes, lightning bolts, and Bayer-dissolve transitions.
 *  - A dark, dense [StarField] on clear nights, with [NightSkyEvents]: flares and falling stars.
 */
internal const val WEATHER_SKY_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uSolarElev;
uniform float uCloudCover;
uniform float uPrecip;
uniform float uWindSpeed;
uniform float uIsSnow;
uniform float uIsStorm;
uniform float uIsFog;
uniform float uLightning;
uniform float uMoonPhase;
uniform float uTransition;
uniform float uPrevMode; // 0=HEAVY_RAIN, 1=CLOUDY_NIGHT, 2=CLEAR_DAY, 3=SUNSET, 4=THUNDERSTORM, 5=SNOW, 6=FOG, 7=CLEAR_NIGHT
uniform float4 uDisc;         // SkyDisc: x, y, light, 1 = sun or 0 = moon
uniform shader uStars;        // StarField.map: r brightness, g star id, b clarity it appears at
uniform float uClarity;       // nightClarity(): 1 = dark, clear night
uniform float3 uFlareA;       // cell x, cell y, light
uniform float3 uFlareB;
uniform float4 uFallingStar;  // head cell x, y, unit direction x, y
uniform float2 uFallingTail;  // tail length in cells, light

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise2(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm3(float2 p) {
    float val = 0.54 * noise2(p);
    val += 0.30 * noise2(p * 2.07 + float2(19.7, 37.3));
    val += 0.16 * noise2(p * 4.19 + float2(39.4, 74.6));
    return val;
}

float fbm2(float2 p) {
    return 0.65 * noise2(p) + 0.35 * noise2(p * 2.13 + float2(11.3, 27.1));
}

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

// Fast cloud density evaluator shared between main sample and 2-step light march
float sampleCloudDens(float2 cp, float2 uv, float2 celPos, float aspect, float windShift, float cover) {
    float nBase = fbm3(cp * float2(0.86, 1.04) - float2(windShift, 0.0));
    float nDet = noise2(cp * 3.05 - float2(windShift * 2.1, 0.0) + float2(nBase * 1.15, -nBase * 0.55));
    float shape = nBase * 0.74 + nDet * 0.30;

    float verticalMask = smoothstep(1.02, 0.16, uv.y) * smoothstep(-0.08, 0.08, uv.y);
    float breakDist = length((uv - celPos) * float2(aspect * 1.12, 1.48));
    float breakHole = smoothstep(0.28, 0.04, breakDist) * uDisc.z * (1.0 - 0.30 * uIsStorm) * 0.26;

    float threshold = mix(0.73, 0.28, cover);
    return clamp(
        smoothstep(threshold - 0.13, threshold + 0.24, shape - breakHole) * (0.50 + 0.50 * verticalMask),
        0.0,
        1.0
    );
}

float sampleCloudDensCheap(float2 cp, float windShift, float cover) {
    float shape = fbm2(cp * float2(0.86, 1.04) - float2(windShift, 0.0)) * 0.96;
    float threshold = mix(0.73, 0.28, cover);
    return clamp(smoothstep(threshold - 0.12, threshold + 0.26, shape), 0.0, 1.0);
}

float sampleCloudDensCoarse(float2 cp, float windShift, float cover) {
    float shape = noise2(cp * float2(0.86, 1.04) - float2(windShift, 0.0)) * 0.96;
    float threshold = mix(0.73, 0.28, cover);
    return clamp(smoothstep(threshold - 0.12, threshold + 0.26, shape), 0.0, 1.0);
}

// Integer-stepped 6-stop palette lookup (branchless-safe for Adreno 630 API 33)
float3 selectRamp6(float band, float3 c0, float3 c1, float3 c2, float3 c3, float3 c4, float3 c5) {
    if (band < 0.5) return c0;
    if (band < 1.5) return c1;
    if (band < 2.5) return c2;
    if (band < 3.5) return c3;
    if (band < 4.5) return c4;
    return c5;
}

float3 applyWeatherPalette(float lum, float2 cell, float mode, float clarity) {
    // Pure 8x8 ordered Bayer threshold into 6 discrete tonal stops (zero smooth banding!)
    float b = bayer8(cell);
    float band = floor(clamp(lum, 0.0, 0.9999) * 5.0 + b);

    // Default: Heavy Rain / Storm moody blue-slate ramp (matches 32352.png)
    float3 c0 = float3(0.063, 0.102, 0.141); // #101A24
    float3 c1 = float3(0.114, 0.173, 0.227); // #1D2C3A
    float3 c2 = float3(0.180, 0.255, 0.322); // #2E4152
    float3 c3 = float3(0.286, 0.373, 0.443); // #495F71
    float3 c4 = float3(0.486, 0.573, 0.643); // #7C92A4
    float3 c5 = float3(0.804, 0.863, 0.902); // #CDDCE6

    if (abs(mode - 1.0) < 0.5 || abs(mode - 7.0) < 0.5) {
        // Cloudy Night / Clear Night
        c0 = float3(0.043, 0.071, 0.114); // #0B121D
        c1 = float3(0.090, 0.141, 0.208); // #172435
        c2 = float3(0.153, 0.227, 0.314); // #273A50
        c3 = float3(0.263, 0.357, 0.451); // #435B73
        c4 = float3(0.490, 0.584, 0.671); // #7D95AB
        c5 = float3(0.851, 0.902, 0.949); // #D9E6F2
        // A clear night is near black-blue, with a slightly violet navy lower down
        c0 = mix(c0, float3(0.012, 0.018, 0.063), clarity); // #030510
        c1 = mix(c1, float3(0.051, 0.057, 0.125), clarity); // #0D0F20
        c2 = mix(c2, float3(0.114, 0.145, 0.247), clarity); // #1D253F
        c3 = mix(c3, float3(0.208, 0.271, 0.404), clarity); // #354567
        c4 = mix(c4, float3(0.420, 0.502, 0.624), clarity); // #6B809F
    } else if (abs(mode - 2.0) < 0.5) {
        // Sunny Day
        c0 = float3(0.059, 0.208, 0.384); // #0F3562
        c1 = float3(0.106, 0.333, 0.580); // #1B5594
        c2 = float3(0.180, 0.478, 0.757); // #2E7AC1
        c3 = float3(0.357, 0.655, 0.875); // #5BA7DF
        c4 = float3(0.659, 0.847, 0.961); // #A8D8F5
        c5 = float3(0.965, 0.980, 1.000); // #F6FAFF
    } else if (abs(mode - 3.0) < 0.5) {
        // Sunset
        c0 = float3(0.149, 0.078, 0.129); // #261421
        c1 = float3(0.369, 0.141, 0.180); // #5E242E
        c2 = float3(0.620, 0.235, 0.184); // #9E3C2F
        c3 = float3(0.839, 0.388, 0.208); // #D66335
        c4 = float3(0.957, 0.616, 0.298); // #F49D4C
        c5 = float3(1.000, 0.902, 0.600); // #FFE699
    } else if (abs(mode - 5.0) < 0.5) {
        // Snow
        c0 = float3(0.149, 0.196, 0.247); // #26323F
        c1 = float3(0.247, 0.310, 0.369); // #3F4F5E
        c2 = float3(0.373, 0.439, 0.502); // #5F7080
        c3 = float3(0.537, 0.604, 0.659); // #899AA8
        c4 = float3(0.737, 0.788, 0.831); // #BCC9D4
        c5 = float3(0.949, 0.969, 0.988); // #F2F7FC
    } else if (abs(mode - 6.0) < 0.5) {
        // Morning Mist / Fog (inspired by twitter_2135593746108387464_0.mp4)
        c0 = float3(0.137, 0.169, 0.227); // #232B3A
        c1 = float3(0.353, 0.243, 0.282); // #5A3E48
        c2 = float3(0.580, 0.329, 0.341); // #945457
        c3 = float3(0.769, 0.459, 0.400); // #C47566
        c4 = float3(0.894, 0.659, 0.545); // #E4A88B
        c5 = float3(0.988, 0.902, 0.780); // #FCE6C7
    }

    return selectRamp6(band, c0, c1, c2, c3, c4, c5);
}

// Crisp diagonal rain streak layer (downward Y-down flow, per-column desynchronized speed & phase)
float rainLayer(
    float2 cell,
    float t,
    float speed,
    float scaleX,
    float scaleY,
    float density,
    float slant,
    float minLen,
    float maxLen,
    float layerSeed
) {
    float2 p = cell;
    p.x += p.y * slant;

    float colId = floor(p.x / scaleX);
    float fx = fract(p.x / scaleX);

    // Independent per-column speed & phase so neighboring drops never march in sync
    float colHash = hash21(float2(colId, layerSeed + 3.1));
    float colSpeed = speed * (0.72 + 0.56 * colHash);
    float colPhase = fract(colHash * 17.31) * scaleY * 6.0;

    // Subtract t * colSpeed in Y-down coordinates so drops fall DOWNWARD
    float yFlow = p.y - t * colSpeed + colPhase;
    float rowId = floor(yFlow / scaleY);
    float fy = fract(yFlow / scaleY);

    float2 id = float2(colId, rowId);
    float r = hash21(id + float2(layerSeed * 7.3, 13.1));
    if (r > density) return 0.0;

    float xTarget = 0.14 + 0.72 * hash21(id * 1.9 + float2(layerSeed, 11.3));
    float distX = abs(fx - xTarget);

    float segLen = mix(minLen, maxLen, hash21(id * 3.1 + float2(layerSeed, 5.7)));
    float segStart = (1.0 - segLen) * hash21(id * 4.7 + float2(layerSeed, 9.3));
    float inY = step(segStart, fy) * step(fy, segStart + segLen);

    // Thin 1-virtual-pixel streak; faint tail at top (segStart), bright droplet tip at bottom (segStart + segLen)
    float w = 0.65 / max(scaleX, 1.0);
    float headFade = pow(clamp((fy - segStart) / max(segLen, 0.001), 0.0, 1.0), 1.4);
    float dropBright = 0.50 + 0.50 * hash21(id * 5.3 + float2(layerSeed, 2.1));
    return step(distX, w) * inY * dropBright * (0.10 + 0.90 * headFade);
}

float lightningBolt(float2 uv, float aspect, float t) {
    if (uIsStorm < 0.5 && uLightning < 0.01) return 0.0;
    float cycle = floor(t * 0.32);
    float pulse = fract(t * 0.32);
    float boltActive = max(uLightning, step(0.91, pulse) * (1.0 - smoothstep(0.91, 0.99, pulse)));
    if (boltActive <= 0.01) return 0.0;

    float originX = 0.22 + 0.56 * hash21(float2(cycle, 7.1));
    if (uv.y < 0.04 || uv.y > 0.48) return 0.0;

    float ny = (uv.y - 0.04) / 0.44;
    float zig = (noise2(float2(ny * 10.0, cycle * 3.3)) - 0.5) * 0.16;
    zig += (noise2(float2(ny * 24.0, cycle * 9.7)) - 0.5) * 0.06;
    float dx = abs(uv.x - (originX + zig)) * aspect;
    float core = smoothstep(0.011, 0.002, dx);
    float halo = smoothstep(0.055, 0.005, dx) * 0.45;
    return (core + halo) * boltActive;
}

// A flaring star: its core and four stepped arms grow with the light
float starFlare(float2 cell, float3 flare) {
    if (flare.z <= 0.01) return 0.0;
    float2 d = abs(cell - flare.xy);
    float along = max(d.x, d.y);
    float across = min(d.x, d.y);
    float arm = 1.0 + floor(5.0 * flare.z);
    if (along > arm || across > 1.0) return 0.0;
    if (across > 0.5) return (along < 1.5) ? 0.45 * flare.z : 0.0;
    return flare.z * (1.0 - 0.82 * along / (arm + 1.0));
}

// One cell wide pixel line behind the head, thinning out through the Bayer matrix
float fallingStar(float2 cell) {
    if (uFallingTail.y <= 0.01) return 0.0;
    float2 rel = cell - floor(uFallingStar.xy);
    float2 dir = uFallingStar.zw;
    float back = -dot(rel, dir);
    if (back < -2.0 || back > uFallingTail.x) return 0.0;
    float off = (abs(dir.x) >= abs(dir.y))
        ? rel.y - floor(rel.x * dir.y / dir.x + 0.5)
        : rel.x - floor(rel.y * dir.x / dir.y + 0.5);
    float2 d = abs(rel);
    if (d.x + d.y < 1.5) return uFallingTail.y * ((d.x + d.y < 0.5) ? 1.0 : 0.72);
    if (abs(off) > 0.5 || back < 0.0) return 0.0;
    float left = 1.0 - back / max(uFallingTail.x, 1.0);
    float level = left * left;
    return uFallingTail.y * level * step(bayer8(cell) * 0.55, level + 0.10);
}

half4 main(float2 fragCoord) {
    float2 cell = floor(fragCoord);
    float2 gridSize = max(uResolution, float2(1.0));
    float2 uv = (cell + 0.5) / gridSize;
    float aspect = gridSize.x / max(gridSize.y, 1.0);

    float isDay = smoothstep(-6.0, 16.0, uSolarElev);
    float isSunset = (1.0 - smoothstep(10.0, 26.0, abs(uSolarElev - 4.0))) * (1.0 - smoothstep(0.55, 0.85, uCloudCover));
    float stormFactor = clamp(uIsStorm * 0.95 + uPrecip * 0.72 * uCloudCover * (1.0 - uIsSnow), 0.0, 1.0);

    // 1. Light source (sun / moon break) position
    float2 celPos = uDisc.xy;
    float discLight = uDisc.z;
    float2 dCel = (uv - celPos) * float2(aspect, 1.0);
    float distCel = length(dCel);

    // 2. Base scalar sky luminance gradient (0.0 shadow -> 1.0 highlight)
    float skyLum = mix(0.18, 0.46, pow(clamp(uv.y, 0.0, 1.0), 0.82));
    if (isDay > 0.5 && stormFactor < 0.4 && uIsSnow < 0.4 && uIsFog < 0.4) {
        skyLum = mix(0.20, 0.62, pow(clamp(uv.y, 0.0, 1.0), 0.85));
    }
    if (isSunset > 0.25 || uIsFog > 0.25) {
        skyLum = mix(0.26, 0.72, pow(clamp(uv.y, 0.0, 1.0), 0.78));
    }

    // Clear night: darkest overhead, and only a tight glow is left around the moon
    float clear = clamp(uClarity, 0.0, 1.0);
    skyLum = mix(skyLum, mix(0.02, 0.46, pow(clamp(uv.y * 1.15, 0.0, 1.0), 0.95)), clear);

    // Atmospheric forward-scattered glow halo around sun / moon break (softer so moon pops cleanly)
    // Tighter around a low sun, which stands beside the header's text
    float lowSun = uDisc.w * smoothstep(0.24, 0.42, celPos.y);
    float haloGlow = discLight * exp(-distCel * distCel * mix(mix(11.5, 26.0, clear), 19.0, lowSun))
        * mix(mix(0.46, 0.56, stormFactor), 0.27, lowSun);
    skyLum += haloGlow * (1.0 - uIsSnow * 0.35);

    // 3. Physically inspired volumetric clouds: 2-step light march toward celPos
    //    Beer-Lambert optical depth + multi-scatter powder + Henyey-Greenstein silver lining
    float windShift = uTime * (0.025 + 0.048 * uWindSpeed);
    float yWarp = mix(1.02, 1.60, clamp(uv.y, 0.0, 1.0));
    float2 cp = float2(uv.x * aspect * 2.35, uv.y * yWarp * 2.55);

    float dens = sampleCloudDens(cp, uv, celPos, aspect, windShift, uCloudCover);
    if (dens > 0.005) {
        float2 toLight = celPos - uv;
        float lenL = max(length(toLight), 0.001);
        float2 lightDir = (toLight / lenL) * float2(aspect * 1.3, 1.3);

        float d1 = sampleCloudDensCheap(cp + lightDir * 0.14, windShift, uCloudCover);
        float d2 = sampleCloudDensCoarse(cp + lightDir * 0.32, windShift, uCloudCover);

        // Optical depth tau -> Beer-Lambert attenuation & powder scattering
        float tau = dens * 1.05 + d1 * 1.45 + d2 * 1.10;
        float beer = exp(-tau * 1.95);
        float powder = 1.0 - exp(-dens * 3.8);
        // Henyey-Greenstein forward scattering phase function (g = 0.68)
        float cosTheta = clamp(1.0 - distCel * 1.85, -1.0, 1.0);
        float hg = (1.0 - 0.4624) / (12.566 * pow(max(1.4624 - 1.36 * cosTheta, 0.08), 1.5));

        float directLight = beer * (0.52 + 0.72 * powder) * (0.45 + clamp(hg * 0.95, 0.0, 1.35));
        float silverLining = discLight * exp(-distCel * 3.2) * (1.0 - dens * 0.58) * (0.45 + 0.55 * beer);
        float ambientLight = mix(0.11, 0.36, isDay * (1.0 - stormFactor * 0.68)) * (1.0 - dens * 0.38);

        float cloudLum = clamp(ambientLight + directLight * 0.68 + silverLining * 0.48, 0.04, 1.0);
        // Mist/fog keeps bright warm clouds softly veiled
        if (uIsFog > 0.2) {
            cloudLum = mix(cloudLum, 0.68 + 0.22 * beer, uIsFog * 0.45);
        }
        skyLum = mix(skyLum, cloudLum, dens * (0.94 - 0.14 * smoothstep(0.68, 1.0, uv.y)));
    }

    // Distant horizon darkening behind bottom dock so cards & buttons pop
    skyLum *= mix(1.0, mix(0.64, 0.92, clear), smoothstep(0.56, 1.0, uv.y));

    // Lightning sky-wide luminance flash
    float flashPulse = fract(uTime * 0.32);
    float skyFlash = (uIsStorm > 0.5) ? step(0.93, flashPulse) * (1.0 - smoothstep(0.93, 0.99, flashPulse)) * 0.55 : 0.0;
    skyFlash = max(skyFlash, uLightning * 0.60);
    skyLum = clamp(skyLum + skyFlash * (0.45 + 0.55 * dens), 0.0, 0.9999);

    // 4. Crisp 6-stop curated palette with 8x8 ordered Bayer dithering!
    float3 col = applyWeatherPalette(skyLum, cell, uPrevMode, clear);

    // 5. Crisp sun, or moon disc with real phase and near-side maria (hidden on heavy overcast storm/snow)
    float showDisc = (1.0 - step(0.62, uCloudCover)) * (1.0 - step(0.12, uPrecip)) * (1.0 - step(0.35, stormFactor)) * (1.0 - step(0.6, uIsSnow));
    if (showDisc > 0.5) {
        float discMask = discLight * smoothstep(0.056, 0.048, distCel);
        if (discMask > 0.01) {
            float discLum = 0.98;
            float lit = 1.0;
            if (uDisc.w < 0.5) {
                float2 m = float2(dCel.x, -dCel.y) * 18.6;
                float mz = sqrt(max(1.0 - dot(m, m), 0.0));
                // Procellarum, Imbrium, Crisium, Nubium-Humorum + sheared Serenitatis-Tranquillitatis
                float2 w = m + 0.035 * sin(m.yx * 17.0 + float2(0.6, 1.3));
                float4 ex = (w.x - float4(-0.68, -0.25, 0.82, -0.40)) * float4(4.4, 3.4, 10.0, 3.7);
                float4 ey = (w.y - float4(0.24, 0.55, 0.29, -0.34)) * float4(2.6, 4.0, 7.5, 5.2);
                float4 e = ex * ex + ey * ey;
                float2 st = float2(w.x + 0.75 * w.y - 0.61, w.y - 0.28) * float2(5.0, 2.9);
                float mare = smoothstep(1.35, 0.65, min(min(min(e.x, e.y), min(e.z, e.w)), dot(st, st)));
                float ang = uMoonPhase * 6.2831853;
                lit = smoothstep(-0.04, 0.22, m.x * sin(ang) - mz * cos(ang));
                // Unlit side sinks just below the surrounding sky glow; maria stay faintly visible
                discLum = mix(skyLum * (0.80 - 0.16 * mare), 0.98 - 0.30 * mare, lit);
            }
            float3 discCol = applyWeatherPalette(discLum, cell, uPrevMode, clear * (1.0 - lit));
            col = mix(col, discCol, discMask * (1.0 - dens * 0.25));
        }
    }

    // 6. Stars, behind the clouds, the haze and the glow of the moon
    float starVis = (1.0 - isDay)
        * smoothstep(0.55, 0.08, dens)
        * smoothstep(mix(0.08, 0.10, clear), mix(0.18, 0.20, clear), distCel);
    float starHigh = smoothstep(mix(0.62, 0.86, clear), mix(0.05, 0.42, clear), uv.y);
    if (starVis > 0.04) {
        half4 star = uStars.eval(cell + 0.5);
        float starAlpha = float(star.r);
        if (starAlpha > 0.01) {
            float id = float(star.g);
            float appears = float(star.b);
            starAlpha *= (appears < 0.002) ? 1.0 : clamp((clear - appears) * 7.0, 0.0, 1.0);
            // Calm: only a flare makes a star stand out for a moment
            float sway = mix(0.24, 0.07, clear);
            float tw = 1.0 - sway + sway * sin(uTime * (0.40 + 0.50 * fract(id * 31.0)) + id * 62.83);
            float tint = fract(id * 17.0);
            float3 starCol = mix(float3(0.86, 0.94, 1.0), float3(1.0, 0.96, 0.86), step(0.65, tint));
            starCol = mix(starCol, float3(0.72, 0.82, 1.0), step(tint, 0.18));
            starCol = mix(starCol, float3(1.0, 0.86, 0.72), step(0.93, tint));
            col = mix(col, starCol, clamp(starAlpha * tw * starVis * starHigh, 0.0, 0.96));
        }
        float flare = max(starFlare(cell, uFlareA), starFlare(cell, uFlareB)) * starHigh;
        float shine = max(flare, fallingStar(cell)) * starVis * clear;
        if (shine > 0.01) col = mix(col, float3(0.94, 0.97, 1.0), clamp(shine, 0.0, 1.0));
    }

    // 7. Lightning bolt core on top of dithered clouds
    float bolt = lightningBolt(uv, aspect, uTime);
    col = mix(col, float3(0.97, 0.99, 1.0), clamp(bolt, 0.0, 1.0));

    // 8. Fast, sparse far-distance rain mist (foreground rain is PixelPrecipitationOverlay)
    if (uPrecip > 0.04 && uIsSnow < 0.5) {
        float slant = 0.16 + 0.10 * uWindSpeed;
        float baseSpeed = 510.0 + 315.0 * uPrecip;
        float rFar = rainLayer(cell, uTime, baseSpeed * 0.85, 46.0, 120.0, 0.14 * uPrecip, slant,        0.18, 0.34, 1.0);
        float rMid = rainLayer(cell, uTime, baseSpeed * 1.10, 58.0, 148.0, 0.15 * uPrecip, slant * 1.04, 0.22, 0.40, 2.0);
        float3 rainTint = float3(0.86, 0.93, 0.98);
        col = mix(col, rainTint, clamp(rFar * 0.15 + rMid * 0.26, 0.0, 0.26));
    }

    // 9. Crisp drifting pixel snowflakes
    if (uIsSnow > 0.5 && uPrecip > 0.04) {
        float snowHit = 0.0;
        for (int i = 0; i < 3; i++) {
            float layer = float(i) + 1.0;
            float sz = mix(14.0, 30.0, float(i) * 0.5);
            float drift = sin(uTime * (0.7 + layer * 0.3) + cell.y * 0.02 + layer * 2.1) * (6.0 * layer);
            float2 sp = float2(cell.x + drift + uTime * (8.0 * uWindSpeed * layer), cell.y - uTime * (18.0 + 12.0 * layer));
            float2 id = floor(sp / sz);
            float2 f = fract(sp / sz);
            float rnd = hash21(id + layer * 17.3);
            if (rnd < 0.24 * uPrecip) {
                float2 pos = float2(0.25 + 0.5 * hash21(id * 2.1), 0.25 + 0.5 * hash21(id * 3.7));
                float d = length(f - pos);
                float rad = (i == 2) ? 0.13 : 0.085;
                snowHit = max(snowHit, step(d, rad) * (0.55 + 0.22 * float(i)));
            }
        }
        col = mix(col, float3(0.96, 0.98, 1.0), clamp(snowHit, 0.0, 0.94));
    }

    // 10. Bayer-threshold transition dissolve when switching conditions
    if (uTransition < 0.999) {
        float bMask = bayer8(cell);
        float reveal = smoothstep(uTransition - 0.08, uTransition + 0.02, bMask);
        float edge = 1.0 - smoothstep(0.0, 0.08, abs(bMask - uTransition));
        col = mix(col, col * 0.38 + float3(0.14, 0.20, 0.26), reveal * 0.68);
        col += float3(0.26, 0.34, 0.42) * edge;
    }

    return half4(half3(col), 1.0);
}
"""

internal const val NEAREST_UPSCALE_AGSL = """
uniform shader uLowRes;
uniform float uPixelSize;
uniform float2 uGridSize;
half4 main(float2 fragCoord) {
    float2 cell = floor(fragCoord / max(uPixelSize, 1.0)) + 0.5;
    float2 maxCoord = max(uGridSize - float2(0.5), float2(0.5));
    return uLowRes.eval(clamp(cell, float2(0.5), maxCoord));
}
"""

class WeatherSkyShaderHolder {
    val shader = RuntimeShader(WEATHER_SKY_AGSL)
    val brush = ShaderBrush(shader)
    val upscaleShader = RuntimeShader(NEAREST_UPSCALE_AGSL)
    private val events = NightSkyEvents()
    private var stars: StarField? = null

    /** Scattered once per grid size, and uploaded once. */
    private fun starField(width: Int, height: Int): StarField {
        stars?.let { if (it.width == width && it.height == height) return it }
        val field = StarField(width, height)
        val bitmap = Bitmap.createBitmap(field.map, width, height, Bitmap.Config.ARGB_8888)
        // A buffer, not a picture: raw values, one per cell
        shader.setInputBuffer("uStars", BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        stars = field
        return field
    }

    fun drawLowRes(
        drawScope: DrawScope,
        gridW: Float,
        gridH: Float,
        scene: WeatherSceneState,
        timeSeconds: Float,
        transitionProgress: Float,
        isStill: Boolean = false
    ) {
        val field = starField(gridW.toInt(), gridH.toInt())
        events.advance(timeSeconds, field, isStill)
        val (flareA, flareB) = events.flares
        val fall = events.fallingStar
        val disc = SkyDisc.of(scene)
        shader.setFloatUniform("uDisc", disc.x, disc.y, disc.light, if (disc.isSun) 1f else 0f)
        shader.setFloatUniform("uClarity", nightClarity(scene))
        shader.setFloatUniform("uFlareA", flareA.x, flareA.y, flareA.light)
        shader.setFloatUniform("uFlareB", flareB.x, flareB.y, flareB.light)
        shader.setFloatUniform("uFallingStar", fall.x, fall.y, fall.dirX, fall.dirY)
        shader.setFloatUniform("uFallingTail", fall.tail, fall.light)
        shader.setFloatUniform("uResolution", gridW, gridH)
        shader.setFloatUniform("uTime", timeSeconds)
        shader.setFloatUniform("uSolarElev", scene.solarElevationDeg)
        shader.setFloatUniform("uCloudCover", scene.cloudCover)
        shader.setFloatUniform("uPrecip", scene.precipIntensity)
        shader.setFloatUniform("uWindSpeed", scene.windSpeed)
        shader.setFloatUniform("uIsSnow", if (scene.condition.isSnow) 1f else 0f)
        shader.setFloatUniform("uIsStorm", if (scene.condition.isStorm) 1f else 0f)
        shader.setFloatUniform("uIsFog", if (scene.condition.isFog) 1f else 0f)
        shader.setFloatUniform("uLightning", scene.lightningFlash)
        shader.setFloatUniform("uMoonPhase", scene.moonPhase)
        shader.setFloatUniform("uTransition", transitionProgress)
        shader.setFloatUniform("uPrevMode", abs(scene.condition.ordinal.toFloat()))
        drawScope.drawRect(brush = brush)
    }
}
