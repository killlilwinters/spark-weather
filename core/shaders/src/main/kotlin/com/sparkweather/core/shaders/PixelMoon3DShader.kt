package com.sparkweather.core.shaders

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Analytic ray-sphere Moon with real near-side geography, quantized by an 8x8 Bayer matrix into a
 * 10-stop lunar ramp. Like the sky, it is evaluated at virtual pixel resolution (one fragment per
 * virtual pixel) and then enlarged with [NEAREST_UPSCALE_AGSL].
 *
 * Everything constant across the disc (globe rotation, light direction, phase photometry) is
 * resolved on the CPU in [PixelMoon3DShaderHolder.drawLowRes]. Lighting happens in the selenographic
 * frame: +X = lunar east (Mare Crisium), +Y = lunar north, +Z = centre of the near side.
 *
 * Mare lobes are ellipses in (lon, lat), stored as `coord * k + c` with k = (180/PI) / halfSizeDeg
 * and c = -centreDeg / halfSizeDeg, so each axis costs one MAD:
 *
 *     lobe                        centre lon,lat   half-size lon,lat (degrees)
 *     A.x Oceanus Procellarum N      -54, +24           17, 24
 *     A.y Oceanus Procellarum S      -43,  +3           19, 14
 *     A.z Mare Imbrium               -18, +34         20.5, 16
 *     A.w Mare Serenitatis           +18, +27           12, 11
 *     B.x Mare Tranquillitatis       +31,  +8           15, 11.5
 *     B.y Mare Crisium               +59, +17          9.5, 7.5
 *     B.z Mare Foecunditatis         +51,  -6          9.5, 12.5
 *     B.w Mare Nectaris              +35, -15            7, 6.5
 *     C.x Mare Nubium                -16, -20           11, 10
 *     C.y Mare Humorum               -39, -24          7.5, 7
 *     C.z Mare Frigoris               -6, +57           42, 5
 *     C.w Mare Cognitum / Insularum  -25,  -4           12, 10
 */
internal const val PIXEL_MOON_3D_AGSL = """
uniform float2 uCenter;      // disc centre in virtual pixels, on a pixel corner
uniform float uInvRadius;    // 1 / radius in virtual pixels
uniform float3 uAxisX;       // view axes expressed in the selenographic frame
uniform float3 uAxisY;
uniform float3 uAxisZ;
uniform float3 uLight;       // sun direction, selenographic frame
uniform float2 uLightView;   // sun direction on screen (x right, y up)
uniform float uSurge;        // opposition surge gain
uniform float uEarthshine;
uniform float uGlow;         // 0 disables the halo

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

// Value noise with all four corner hashes evaluated as one vector
float noise2(float2 p) {
    float2 i = floor(p);
    float2 f = p - i;
    f = f * f * (3.0 - 2.0 * f);
    float4 h = fract(sin(i.x + i.y * 57.0 + float4(0.0, 1.0, 57.0, 58.0)) * 4375.85);
    float2 m = mix(h.xz, h.yw, f.x);
    return mix(m.x, m.y, f.y);
}

// One jittered crater per cell. Returns the change in N.L caused by its bowl and raised rim.
// Longitude is scaled per latitude row so craters stay round on the sphere at any latitude.
float craterRelief(float2 ll, float freq, float seed, float2 lightEN) {
    float y = ll.y * freq;
    float row = floor(y);
    float x = ll.x * freq * cos((row + 0.5) / freq) + row * 0.618;
    float2 id = float2(floor(x), row);
    float3 h = fract(sin(dot(id, float2(12.99, 78.23)) + float3(0.0, 1.7, 3.9) + seed) * 4375.85);

    float radius = 0.11 + 0.25 * h.z * h.z;
    float2 q = float2(x, y) - id - 0.5 - (h.xy - 0.5) * (1.0 - 2.8 * radius);
    float d = length(q);
    float t = d / radius;
    // Inside: wall climbs outward. Outside: rim apron falls away, reaching zero at t = 1.6
    float slope = t < 1.0 ? t : min((t - 1.6) * 0.9, 0.0);
    return -slope * dot(q, lightEN) / max(d, 0.001);
}

half3 lunarRamp(float band) {
    if (band < 4.5) {
        if (band < 1.5) return band < 0.5 ? half3(0.039, 0.063, 0.098) : half3(0.086, 0.129, 0.184);  // #0A1019 #16212F
        if (band < 2.5) return half3(0.145, 0.196, 0.259);                                              // #253242
        return band < 3.5 ? half3(0.220, 0.267, 0.325) : half3(0.306, 0.345, 0.392);                    // #384453 #4E5864
    }
    if (band < 6.5) return band < 5.5 ? half3(0.408, 0.439, 0.478) : half3(0.529, 0.553, 0.580);        // #68707A #878D94
    if (band < 7.5) return half3(0.671, 0.690, 0.710);                                                  // #ABB0B5
    return band < 8.5 ? half3(0.820, 0.839, 0.859) : half3(0.957, 0.973, 0.992);                        // #D1D6DB #F4F8FD
}

half4 main(float2 fragCoord) {
    float2 cell = floor(fragCoord);
    float2 p = (cell + 0.5 - uCenter) * uInvRadius;
    p.y = -p.y;
    float r2 = dot(p, p);

    if (r2 > 1.0) {
        // Halo: leans toward the sunlit limb, fades to nothing at r = 1.16
        if (uGlow < 0.001 || r2 > 1.3456) return half4(0.0);
        float r = sqrt(r2);
        float fall = (1.16 - r) * 6.25;
        float side = clamp(0.55 + 0.75 * dot(p, uLightView) / r, 0.0, 1.0);
        float a = floor(fall * fall * side * uGlow * 5.0 + bayer8(cell)) * 0.11;
        return half4(half3(0.62, 0.74, 0.88) * half(a), half(a));
    }

    // 1. Analytic ray-sphere hit, rotated into selenographic coordinates
    float mu = sqrt(1.0 - r2);
    float3 r = p.x * uAxisX + p.y * uAxisY + mu * uAxisZ;
    float2 ll = float2(atan(r.x, r.z), asin(clamp(r.y, -1.0, 1.0)));

    // 2. Near-side maria: smooth union of 12 ellipses with noise-warped coastlines
    // Equal-area texture space: no pinch at the poles; its shear builds up behind the limb, so fade it there
    float cosLat = sqrt(max(1.0 - r.y * r.y, 0.002));
    float2 tex = float2(ll.x * cosLat, ll.y);
    float nearSide = clamp(1.0 + 1.6 * r.z, 0.0, 1.0);
    float grain = mix(0.5, noise2(tex * 11.0 + 40.0), nearSide);
    float2 w = ll + float2(0.034, 0.026) * sin(ll.yx * float2(15.0, 12.0) + float2(0.6, 1.3));
    float4 ax = w.x * float4(3.370, 3.016, 2.795, 4.775) + float4(3.176, 2.263, 0.878, -1.500);
    float4 ay = w.y * float4(2.387, 4.093, 3.581, 5.209) + float4(-1.000, -0.214, -2.125, -2.455);
    float4 bx = w.x * float4(3.820, 6.031, 6.031, 8.185) + float4(-2.067, -6.211, -5.368, -5.000);
    float4 by = w.y * float4(4.982, 7.639, 4.584, 8.815) + float4(-0.696, -2.267, 0.480, 2.308);
    float4 cx = w.x * float4(5.209, 7.639, 1.364, 4.775) + float4(1.455, 5.200, 0.143, 2.083);
    float4 cy = w.y * float4(5.730, 8.185, 11.459, 5.730) + float4(2.000, 3.429, -11.400, 0.400);
    float4 f = max(1.4 - ax * ax - ay * ay, 0.0) + max(1.4 - bx * bx - by * by, 0.0)
        + max(1.4 - cx * cx - cy * cy, 0.0);
    float fray = nearSide * sin(tex.x * 33.0 + grain * 5.0) * sin(tex.y * 29.0 - grain * 4.0);
    float field = f.x + f.y + f.z + f.w;
    float mare = smoothstep(0.26, 0.72, field + (grain - 0.5) * 0.75 + fray * 0.13);

    // Montes Apenninus / Caucasus / Alpes: bright arc on Imbrium's eastern rim
    float imb = ax.z * ax.z + ay.z * ay.z;
    float rim = max(1.0 - abs(imb - 1.22) * 3.2, 0.0) * clamp(ax.z * 1.8 - 0.2, 0.0, 1.0);
    mare *= 1.0 - 0.85 * rim;

    // 3. Rayed craters: x = Tycho, y = Copernicus, z = Kepler, w = Aristarchus
    float4 kx = ll.x * float4(0.731, 0.985, 0.990, 0.914) + float4(0.140, 0.344, 0.657, 0.749);
    float4 ky = ll.y + float4(0.750, -0.175, -0.140, -0.419);
    float4 k2 = kx * kx + ky * ky;
    float4 splat = max(1.0 - k2 * float4(70.0, 80.0, 130.0, 150.0), 0.0);
    splat *= splat;
    float ejecta = dot(splat * splat, float4(0.42, 0.44, 0.40, 0.56));

    // Spokes for whichever of Copernicus / Tycho owns this fragment (integer harmonics: no seam)
    bool cop = k2.y < 0.075;
    float rayD2 = cop ? k2.y * 13.3 : k2.x * 1.05;
    if (rayD2 < 1.0) {
        float2 q = cop ? float2(kx.y, ky.y) : float2(kx.x, ky.x);
        float ang = atan(q.y, q.x);
        float spoke = sin(ang * 8.0 + 2.0 * sin(ang * 3.0 + 0.9) + 2.4);
        float reach = 1.0 - sqrt(rayD2);
        ejecta += smoothstep(0.92 - 0.55 * reach, 1.0, spoke) * reach * (0.10 + 0.40 * grain);
    }

    float albedo = mix(0.72, 0.38, mare) + (grain - 0.5) * 0.18 + fray * 0.03 + rim * 0.12 + ejecta;

    // 4. Crater relief, only where sunlight can graze it
    float ndotl = dot(r, uLight);
    float mu0 = ndotl;
    if (ndotl > -0.15) {
        float2 lightEN = float2(r.z * uLight.x - r.x * uLight.z, uLight.y - r.y * ndotl) / cosLat;
        float relief = craterRelief(ll, 5.5, 0.0, lightEN) + 0.8 * craterRelief(ll, 12.0, 9.0, lightEN);
        mu0 += relief * (0.36 - 0.22 * mare) * clamp(mu * 1.9, 0.15, 1.0);
    }

    // 5. Regolith BRDF: Lommel-Seeliger blended with Lambert for a soft limb, plus earthshine
    mu0 = clamp(mu0, 0.0, 1.0);
    float lit = mu0 * (1.30 / (mu0 + mu + 0.10) + 0.36) * uSurge;
    lit = min(lit, 1.12) * smoothstep(-0.02, 0.10, ndotl + mu0 * 0.5);
    float lum = albedo * (lit + uEarthshine * (0.65 + 0.35 * mu));

    // 6. 8x8 Bayer quantization into the lunar ramp
    float band = floor(clamp(lum, 0.0, 0.9999) * 9.0 + bayer8(cell));
    return half4(lunarRamp(band), 1.0);
}
"""

/** Disc radius as a fraction of the shorter side; the glow variant leaves room for the halo. */
private const val RADIUS_WITH_GLOW = 0.43f
private const val RADIUS_WITHOUT_GLOW = 0.5f

internal class PixelMoon3DShaderHolder {
    private val shader = hdrAwareShader(PIXEL_MOON_3D_AGSL)
    private val brush = ShaderBrush(shader)

    private var upscale: RenderEffect? = null
    private var upscaleSize = Size.Unspecified
    private var upscalePixelSizePx = 0f

    /** Enlarges what [drawLowRes] or [drawPose] drew into a layer of [size]. */
    fun upscaleEffect(size: Size, pixelSizePx: Float): RenderEffect {
        upscale?.let { if (upscaleSize == size && upscalePixelSizePx == pixelSizePx) return it }
        val shader = RuntimeShader(NEAREST_UPSCALE_AGSL)
        shader.setFloatUniform("uPixelSize", pixelSizePx)
        // Without the grid size every pixel reads the empty top-left cell and the Moon disappears
        shader.setFloatUniform("uGridSize", ceil(size.width / pixelSizePx), ceil(size.height / pixelSizePx))
        val effect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "uLowRes").asComposeRenderEffect()
        upscale = effect
        upscaleSize = size
        upscalePixelSizePx = pixelSizePx
        return effect
    }

    /** Draws at virtual pixel resolution into the top-left corner; [upscaleEffect] enlarges it. */
    fun drawLowRes(
        drawScope: DrawScope,
        phase: Float,
        pixelSizePx: Float,
        yawRad: Float,
        pitchRad: Float,
        rollRad: Float,
        showAtmosphereGlow: Boolean
    ) {
        val fraction = if (showAtmosphereGlow) RADIUS_WITH_GLOW else RADIUS_WITHOUT_GLOW
        // 0 = new (sun behind the Moon), 0.25 = right half lit, 0.5 = full, 0.75 = left half lit
        val angle = phase * 2f * PI.toFloat()
        draw(
            drawScope = drawScope,
            pixelSizePx = pixelSizePx,
            radiusCells = floor(shortSideCells(drawScope, pixelSizePx) * fraction),
            yawRad = yawRad,
            pitchRad = pitchRad,
            rollRad = rollRad,
            lightX = sin(angle),
            lightY = 0f,
            lightZ = -cos(angle),
            showAtmosphereGlow = showAtmosphereGlow
        )
    }

    /**
     * Draws [pose] without a halo. Libration is rounded to turns of one virtual pixel at the disc
     * centre: craters then step from cell to cell together instead of crawling through the dither
     * pattern, while the terminator still moves continuously.
     */
    fun drawPose(
        drawScope: DrawScope,
        pose: MoonPose,
        pixelSizePx: Float
    ) {
        val radius = floor(shortSideCells(drawScope, pixelSizePx) * RADIUS_WITHOUT_GLOW * pose.scale)
        if (radius < 1f) return
        draw(
            drawScope = drawScope,
            pixelSizePx = pixelSizePx,
            radiusCells = radius,
            yawRad = -(pose.librationLon * radius).roundToInt() / radius,
            pitchRad = (pose.librationLat * radius).roundToInt() / radius,
            rollRad = pose.rollRad,
            lightX = pose.lightX,
            lightY = pose.lightY,
            lightZ = pose.lightZ,
            showAtmosphereGlow = false
        )
    }

    private fun shortSideCells(drawScope: DrawScope, pixelSizePx: Float): Float =
        min(drawScope.size.width, drawScope.size.height) / pixelSizePx

    /**
     * [lightX], [lightY] and [lightZ] are in the lunar-north-up view frame: x right, y up, z
     * towards the viewer. [rollRad] rotates the whole disc counter-clockwise on screen so lunar
     * north tilts from local zenith (and by PI in the southern hemisphere).
     */
    private fun draw(
        drawScope: DrawScope,
        pixelSizePx: Float,
        radiusCells: Float,
        yawRad: Float,
        pitchRad: Float,
        rollRad: Float,
        lightX: Float,
        lightY: Float,
        lightZ: Float,
        showAtmosphereGlow: Boolean
    ) {
        val gridW = drawScope.size.width / pixelSizePx
        val gridH = drawScope.size.height / pixelSizePx
        if (min(gridW, gridH) < 2f) return

        // Whole-cell radius around a cell corner keeps the pixel silhouette symmetric
        shader.setFloatUniform("uInvRadius", 1f / radiusCells.coerceAtLeast(1f))
        shader.setFloatUniform("uCenter", floor(gridW * 0.5f), floor(gridH * 0.5f))

        // Base view axes with lunar north up, then rotated counter-clockwise on screen by rollRad
        val sy = sin(yawRad)
        val cy = cos(yawRad)
        val sp = sin(pitchRad)
        val cp = cos(pitchRad)
        val bxX = cy
        val bxZ = sy
        val byX = sy * sp
        val byY = cp
        val byZ = -cy * sp
        val bzX = -sy * cp
        val bzY = sp
        val bzZ = cy * cp

        val sr = sin(rollRad)
        val cr = cos(rollRad)
        shader.setFloatUniform("uAxisX", cr * bxX - sr * byX, -sr * byY, cr * bxZ - sr * byZ)
        shader.setFloatUniform("uAxisY", sr * bxX + cr * byX, cr * byY, sr * bxZ + cr * byZ)
        shader.setFloatUniform("uAxisZ", bzX, bzY, bzZ)

        shader.setFloatUniform("uLightView", lightX * cr - lightY * sr, lightX * sr + lightY * cr)
        shader.setFloatUniform(
            "uLight",
            lightX * bxX + lightY * byX + lightZ * bzX,
            lightY * byY + lightZ * bzY,
            lightX * bxZ + lightY * byZ + lightZ * bzZ
        )

        val litFraction = 0.5f + 0.5f * lightZ
        val nearFull = litFraction * litFraction * litFraction * litFraction
        shader.setFloatUniform("uSurge", 1f + 0.14f * nearFull * nearFull)
        // Earth is itself full in the lunar sky at new moon, so earthshine peaks there
        shader.setFloatUniform("uEarthshine", 0.17f - 0.07f * litFraction)
        shader.setFloatUniform("uGlow", if (showAtmosphereGlow) 0.10f + 0.70f * litFraction else 0f)

        drawScope.drawRect(brush = brush, size = Size(ceil(gridW), ceil(gridH)))
    }
}

/**
 * Mutable view of the Moon for [PixelMoon3D]'s per-frame variant, reused between frames.
 * Light and libration follow the axes of `MoonGeometry` in core:model.
 */
class MoonPose {
    var lightX = 0f
    var lightY = 0f
    var lightZ = 1f
    var librationLon = 0f
    var librationLat = 0f

    /** Counter-clockwise roll of lunar north from screen up, radians. */
    var rollRad = 0f

    /** Disc diameter as a fraction of the shorter side. */
    var scale = 1f
}

/**
 * Moon for continuous motion. [updatePose] runs while drawing, so state it reads redraws the Moon
 * without recomposing anything. Returning false keeps the previous pose.
 */
@Composable
fun PixelMoon3D(
    pixelSizePx: Float,
    modifier: Modifier = Modifier,
    updatePose: (MoonPose) -> Boolean
) {
    val px = pixelSizePx.coerceAtLeast(1f)
    val holder = remember { PixelMoon3DShaderHolder() }
    val pose = remember { MoonPose() }
    val hasPose = remember { booleanArrayOf(false) }
    Spacer(
        modifier = modifier
            .graphicsLayer {
                renderEffect = holder.upscaleEffect(size, px)
                clip = true
            }
            .drawBehind {
                if (updatePose(pose)) hasPose[0] = true
                if (hasPose[0]) holder.drawPose(this, pose, px)
            }
    )
}

/**
 * Pixel-art 3D Moon. Has no animation clock: the shader runs only when an argument or the size
 * changes, and its layer is reused when only the parent redraws.
 *
 * @param phase synodic phase: 0 = new, 0.25 = first quarter, 0.5 = full, 0.75 = last quarter.
 * @param pixelSizePx virtual pixel size in physical pixels.
 * @param yawRad positive values turn the globe so the surface moves right on screen.
 * @param pitchRad positive values turn the globe so the surface moves down on screen.
 * @param rollRad counter-clockwise rotation of lunar north from screen up; overrides
 *   [isSouthernHemisphere] when non-null.
 * @param showAtmosphereGlow draws a dithered halo; the disc shrinks slightly to make room for it.
 */
@Composable
fun PixelMoon3D(
    phase: Float,
    pixelSizePx: Float,
    modifier: Modifier = Modifier,
    yawRad: Float = 0f,
    pitchRad: Float = 0f,
    rollRad: Float? = null,
    isSouthernHemisphere: Boolean = false,
    showAtmosphereGlow: Boolean = true
) {
    val px = pixelSizePx.coerceAtLeast(1f)
    val holder = remember { PixelMoon3DShaderHolder() }
    val resolvedRoll = rollRad ?: if (isSouthernHemisphere) PI.toFloat() else 0f
    Spacer(
        modifier = modifier
            .graphicsLayer {
                renderEffect = holder.upscaleEffect(size, px)
                clip = true
            }
            .drawBehind {
                holder.drawLowRes(
                    drawScope = this,
                    phase = phase,
                    pixelSizePx = px,
                    yawRad = yawRad,
                    pitchRad = pitchRad,
                    rollRad = resolvedRoll,
                    showAtmosphereGlow = showAtmosphereGlow
                )
            }
    )
}
