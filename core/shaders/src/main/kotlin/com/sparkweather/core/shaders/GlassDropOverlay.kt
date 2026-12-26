package com.sparkweather.core.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.collectLatest
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.min

/** How dark the shadow beside a drop is, how dark its darkest water, and how light its lightest. */
internal const val DROP_SHADOW = 0.30f
internal const val DROP_DARKEST = 0.30f
internal const val DROP_LIGHT_MOST = 0.92f

/**
 * The picture of the water on the glass, from what [GlassDropRaster] worked out for each cell.
 *
 * `uScene` is everything behind the drops, drawn small: one pixel of it to a cell, in the upper left
 * corner. `uMap` holds one texel per cell, see [GlassDropRaster]. A cell of water shows the scene
 * from somewhere else, the place its light is bent from; less of it where the dome throws light
 * back, and more light where it gathers. Shade and light go through the 8x8 Bayer matrix in a few
 * steps, like every other surface here. Only the glint is ever brighter than white, and only in HDR.
 */
internal const val GLASS_DROPS_AGSL = """
uniform shader uScene;
uniform shader uMap;
uniform float2 uGrid;     // Cells across and down
uniform float uPixelSize;
uniform float uShiftPx;   // Screen pixels to one step of the stored shift
uniform float uBends;     // 0.0 = nothing is bent (Reduce Transparency)
uniform float uGlint;     // Brightness of the glint: 1.0 is white, more only in HDR
uniform float4 uCards[${GlassDropShelter.MOST_CARDS}];     // The cards over the water, see GlassDropShelter
uniform float uCardRadii[${GlassDropShelter.MOST_CARDS}];

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

// By the pixel and not by the cell: a card moves by pixels, and its edge is what cuts the drop
bool isUnderCard(float2 p) {
    for (int i = 0; i < ${GlassDropShelter.MOST_CARDS}; i++) {
        float4 card = uCards[i];
        if (p.x >= card.x && p.x < card.z && p.y >= card.y && p.y < card.w) {
            float r = uCardRadii[i];
            float2 e = max(r - min(p - card.xy, card.zw - p), float2(0.0));
            if (dot(e, e) <= r * r) return true;
        }
    }
    return false;
}

half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    half4 m = uMap.eval(cell + 0.5);
    if (m.a <= 0.0 && m.b <= 0.0) return half4(0.0);
    if (isUnderCard(fragCoord)) return half4(0.0);

    float dither = bayer8(cell);
    if (m.a <= 0.0) {
        // The shadow of a drop
        float depth = floor(float(m.b) * 2.0 + dither) * 0.5 * $DROP_SHADOW;
        return half4(0.0, 0.0, 0.0, half(depth));
    }

    float kind = float(m.a) * 255.0;
    if (kind > 127.5) {
        // Ice. A tip that is melting lets the scene through in between
        if (dither >= float(m.b) * 1.02) return half4(0.0);
        float tone = clamp(floor((kind - 128.0) / 127.0 * 3.0 + dither) / 3.0, 0.0, 1.0);
        return half4(half3(mix(float3(0.66, 0.78, 0.92), float3(0.98, 0.99, 1.0), tone)), 1.0);
    }
    if (kind > 126.5) return half4(half3(uGlint), 1.0);

    float2 shift = (float2(m.rg) * 255.0 - 128.0) * uShiftPx * uBends;
    float2 from = clamp(floor(cell + 0.5 + shift / px), float2(0.0), uGrid - 1.0);
    float3 c = float3(uScene.eval(from + 0.5).rgb);

    float through = clamp(floor(float(m.b) * 4.0 + dither) * 0.25, 0.0, 1.0);
    c *= mix($DROP_DARKEST, 1.0, through);
    float lit = clamp(floor((kind - 1.0) / ${GlassDropRaster.LIGHT_STEPS} * 4.0 + dither) * 0.25, 0.0, 1.0) * $DROP_LIGHT_MOST;
    c += (float3(0.93, 0.97, 1.0) - c) * lit;
    return half4(half3(c), 1.0);
}
"""

/** Where rain and snow that come out of the picture reach the glass. Positions in screen pixels. */
internal interface GlassHits {
    /** How much of the fall goes towards the glass, 0..1, see [DropTilt.towards]. */
    val towards: Float

    fun rain(x: Float, y: Float)

    /** [size] 0..1, from a small flake to a large one. */
    fun snow(x: Float, y: Float, size: Float)
}

/**
 * Rain and snow come in waves: a few seconds thicker, a few thinner. 1 on average, and always on
 * the way from one height drawn by lot to the next, so that it never jumps.
 */
internal class Gusts(private val rng: FastRandom) {
    private var from = 1f
    private var to = 1f
    private var at = 1f
    private var lasts = 1f

    fun advance(dt: Float): Float {
        at += dt / lasts
        if (at >= 1f) {
            from = to
            to = rng.range(THINNEST, THICKEST)
            lasts = rng.range(SHORTEST_S, LONGEST_S)
            at = 0f
        }
        return from + (to - from) * at
    }

    companion object {
        const val THINNEST = 0.4f
        const val THICKEST = 1.6f
        private const val SHORTEST_S = 1f
        private const val LONGEST_S = 4f
    }
}

/**
 * The water on the inside of the screen of one city screen: its [GlassDropSimulation], the picture
 * of it, and what goes in and out. Made by [rememberGlassDrops], kept by [HoistedBackdropHost].
 *
 * Main thread only. [frame] is called once a frame while there is weather or water, and nothing
 * here runs while there is neither.
 */
@Stable
internal class GlassDrops(private val haptics: GlassDropHaptics?) : GlassHits {
    val simulation = GlassDropSimulation()
    private val raster = GlassDropRaster()
    private val pull = DropPull()
    private val gate = DropTickGate()

    override var towards = 0f
        private set

    /** True while there is anything to draw. Composition reads it; it changes rarely. */
    var isShown by mutableStateOf(false)
        private set

    /** Counts the pictures. Read by [effectUnder], so that a new one is shown. */
    var picture by mutableIntStateOf(0)
        private set

    private val shelter = GlassDropShelter()

    private val shader by lazy(LazyThreadSafetyMode.NONE) { hdrAwareShader(GLASS_DROPS_AGSL, rawInputs = setOf("uMap")) }
    private var bitmap: Bitmap? = null
    private var buffer: IntBuffer? = null

    private var lastNanos = 0L
    private var density = 1f
    private var precip = 0f
    private var downpour = 0f

    // A drop lands when as much is owed as was drawn by lot for it, 1 on average
    private val rng = FastRandom(0x0D20B5)
    private var rainOwed = 0f
    private var rainDue = rng.wait()
    private var snowOwed = 0f
    private var snowDue = rng.wait()
    private val gusts = Gusts(rng)
    private var sinceDrawn = 0
    // Dry to begin with: a city without rain asks for no second frame
    private var dryFor = LAST_ARRIVE_S
    private var seen = 0
    private var drawnWith = 0L

    /** Forgets the time, after a pause: what is on the glass goes on from where it was. */
    fun resume() {
        lastNanos = 0L
    }

    override fun rain(x: Float, y: Float) {
        if (towards <= 0f) return
        seen++
        if (rainOwed >= rainDue) {
            rainOwed -= rainDue
            rainDue = rng.wait()
            simulation.rainHit(x / density, y / density, strength = precip)
        } else if (seen % RIPPLE_EVERY == 0 || rng.next() < downpour) {
            simulation.ripple(x / density, y / density)
            if (rng.next() < downpour) simulation.patter()
        }
    }

    override fun snow(x: Float, y: Float, size: Float) {
        if (towards <= 0f || snowOwed < snowDue) return
        snowOwed -= snowDue
        snowDue = rng.wait()
        simulation.snowHit(x / density, y / density, size)
    }

    /**
     * One frame of what happens on the glass, without the picture of it, see [show]. [down] is
     * where gravity points, or null if nobody knows, which is as good as a phone held upright.
     * [falls] is how hard it rains or snows, 0 for a dry sky. Returns false when there is nothing
     * left to do until it rains again.
     */
    fun frame(frameNanos: Long, down: ScreenGravity.Down?, size: IntSize, density: Float, falls: Float): Boolean {
        val dt = if (lastNanos == 0L) 0f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
        lastNanos = frameNanos
        this.density = density
        precip = falls
        downpour = downpourOf(falls)

        val z = down?.z ?: 0f
        towards = DropTilt.towards(z)
        pull.set(down?.x ?: 0f, down?.y ?: 1f, z)
        // What is in the air when the rain stops still arrives
        dryFor = if (falls > 0f) 0f else dryFor + dt

        // How many of the drops that arrive stay as drops: more in heavier rain, fewer on a full glass
        val room = (1f - simulation.fullDrops / (FULL_AT + (FULL_AT_DOWNPOUR - FULL_AT) * downpour)).coerceAtLeast(0f)
        if (falls > 0f) {
            val gust = gusts.advance(dt)
            rainOwed = min(rainOwed + gust * towards * room * (DROPS_LIGHT + (DROPS_HEAVY - DROPS_LIGHT) * falls + DOWNPOUR_MORE * downpour) * dt, rainDue + MOST_OWED)
            snowOwed = min(snowOwed + gust * towards * (FLAKES_LIGHT + (FLAKES_HEAVY - FLAKES_LIGHT) * falls) * dt, snowDue + MOST_OWED)
        }

        if (size.width > 0 && size.height > 0) {
            simulation.resize(size.width / density, size.height / density)
            simulation.step(dt, pull.x, pull.y)
        }
        if (simulation.hitCount > 0) {
            val nowMs = frameNanos / 1_000_000L
            // Of hits in the same frame the heaviest is felt, not the first
            var most = 0
            for (i in 1 until simulation.hitCount) if (simulation.hitStrength[i] > simulation.hitStrength[most]) most = i
            val strength = simulation.hitStrength[most]
            val isSnow = simulation.hitIsSnow[most]
            if (gate.allows(nowMs, strength, if (isSnow) 0f else downpour)) haptics?.tick(strength, isSnow)
            simulation.takeHits()
        }

        return falls > 0f || simulation.hasWater || dryFor < LAST_ARRIVE_S
    }

    /** The picture of this frame, if it is another than the last. Call it after [frame]. */
    fun show(size: IntSize, density: Float, pixelSizePx: Float, lights: SkyLights, glint: Float, bends: Boolean) {
        val hasWater = simulation.hasWater && size.width > 0
        if (hasWater) {
            // A new picture whenever something moves, and now and then for what only dries. The
            // light and the look are part of it too.
            val with = (pixelSizePx * 16f).toLong() * 1_000_003L + lights.revision * 31L +
                (glint * 64f).toLong() * 7L + (if (bends) 1L else 0L) + size.width * 131L + size.height * 17L
            sinceDrawn++
            if (simulation.isBusy || sinceDrawn >= SLOW_PICTURE_EVERY || with != drawnWith || !isShown) {
                draw(size, density, pixelSizePx, lights, glint, bends)
                drawnWith = with
                sinceDrawn = 0
            }
        }
        if (hasWater != isShown) isShown = hasWater
    }

    /** Nothing comes towards the glass while nobody steps what is on it. */
    fun rest() {
        towards = 0f
    }

    private fun draw(size: IntSize, density: Float, pixelSizePx: Float, lights: SkyLights, glint: Float, bends: Boolean) {
        val columns = ceil(size.width / pixelSizePx).toInt().coerceAtLeast(1)
        val rows = ceil(size.height / pixelSizePx).toInt().coerceAtLeast(1)
        raster.resize(columns, rows)
        val disc = lights.disc
        raster.draw(
            sim = simulation,
            cell = pixelSizePx / density,
            lightX = disc.x * size.width / density,
            lightY = disc.y * size.height / density,
            hasLight = disc.level > LIGHT_SEEN,
            pullX = pull.x,
            pullY = pull.y
        )

        var map = bitmap
        if (map == null || map.width != columns || map.height != rows) {
            map?.recycle()
            map = Bitmap.createBitmap(columns, rows, Bitmap.Config.ARGB_8888)
            bitmap = map
            buffer = null
        }
        // The bytes as they are: four numbers to a cell, not a colour
        val bytes = buffer?.takeIf { it.array() === raster.map } ?: IntBuffer.wrap(raster.map).also { buffer = it }
        bytes.rewind()
        map.copyPixelsFromBuffer(bytes)

        // A shader keeps the texture it first saw, so each picture needs its own small object.
        // Only while something on the glass moves.
        shader.setInputBuffer(
            "uMap",
            BitmapShader(map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_NEAREST }
        )
        shader.setFloatUniform("uGrid", columns.toFloat(), rows.toFloat())
        shader.setFloatUniform("uPixelSize", pixelSizePx)
        shader.setFloatUniform("uShiftPx", GlassDropRaster.SHIFT_STEP_DP * density)
        shader.setFloatUniform("uBends", if (bends) 1f else 0f)
        shader.setFloatUniform("uGlint", glint)
        picture++
    }

    /**
     * The latest picture, without what [cards] cover. For a layer block: it runs again when there
     * is a new picture, and when a card has moved, in the same frame as the card itself. An effect
     * keeps the uniforms it was made with, so each time takes a new one, a small object.
     */
    fun effectUnder(cards: WeatherCardBoundsRegistry, origin: Offset, size: Size): androidx.compose.ui.graphics.RenderEffect? {
        if (picture == 0 || cards.moves < 0) return null
        shelter.take(cards.cards.values, origin, size.width, size.height)
        shader.setFloatUniform("uCards", shelter.rects)
        shader.setFloatUniform("uCardRadii", shelter.radii)
        return RenderEffect.createRuntimeShaderEffect(shader, "uScene").asComposeRenderEffect()
    }

    companion object {
        /** 0 up to moderate rain, 1 in the heaviest: what makes it sound and feel like under an umbrella. */
        fun downpourOf(falls: Float): Float {
            val k = ((falls - DOWNPOUR_FROM) / (1f - DOWNPOUR_FROM)).coerceIn(0f, 1f)
            return k * k * (3f - 2f * k)
        }

        /** 2.5 mm an hour, the most that still counts as light rain. */
        private const val DOWNPOUR_FROM = 0.5f

        /** Drops that stay on the glass each second, in a drizzle and in steady rain, screen down. */
        const val DROPS_LIGHT = 1.1f
        const val DROPS_HEAVY = 5f

        /** And this many more in a downpour. */
        const val DOWNPOUR_MORE = 8f
        const val FLAKES_LIGHT = 0.5f
        const val FLAKES_HEAVY = 1.8f

        /** What is kept for the next one while nothing arrives that could land. */
        const val MOST_OWED = 0.5f

        /** With this many drops on it, beads not counted, the glass takes no more: the screen stays usable. */
        const val FULL_AT = 40f
        const val FULL_AT_DOWNPOUR = 60f

        /** Frames between pictures while nothing moves and drops only dry: ten a second. */
        const val SLOW_PICTURE_EVERY = 6

        /** Of the drops that leave nothing behind, every so many is seen for a moment as it hits. */
        const val RIPPLE_EVERY = 2

        /** As long as the slowest rain is on its way after the sky has stopped sending more. */
        const val LAST_ARRIVE_S = 1.5f

        /** Dimmer than this, the sun or moon is behind clouds and the light comes from all of the sky. */
        const val LIGHT_SEEN = 0.25f
    }
}

@Composable
internal fun rememberGlassDrops(): GlassDrops {
    val view = LocalView.current
    return remember(view) { GlassDrops(GlassDropHaptics(view.context, view)) }
}

/**
 * Draws [drops] over the city screen, but not over its [cards], and keeps them going.
 *
 * It refracts [LiquidGlassBackdropState.sceneLayer], the sky with the cards and text on it, and so
 * must lie outside that layer: above it, beside the dock. It takes no touches and does not move
 * with the pages. While there is no water there is no layer and no frame is asked for; while the
 * water only sits, the scene behind it still moves in the drops without anything being done here.
 *
 * A drop shows one colour to a cell, so the scene is drawn for it as small as that: a cell to a
 * pixel. That is a twenty-fifth of the work of drawing it again in full at the default Pixel Size.
 */
@Composable
internal fun GlassDropOverlay(
    drops: GlassDrops,
    sky: SkyDirector,
    backdrop: LiquidGlassBackdropState,
    cards: WeatherCardBoundsRegistry,
    gravity: ScreenGravity?,
    isPaused: Boolean,
    modifier: Modifier = Modifier
) {
    val hdr = LocalHdrLight.current
    val bends = !LocalAccessibilityStyle.current.reduceTransparency
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val current = remember { DropFrame() }
    current.size = size
    current.density = density
    current.pixelSizePx = backdrop.pixelSizePx
    current.lights = backdrop.lights
    // A glint is small enough to stand a little more than white where the display has it to give
    current.glint = min(hdr.headroom, LightLevel.atIntensity(GLINT_HEADROOM, hdr.intensity))
    current.bends = bends

    LaunchedEffect(drops, sky, gravity, isPaused) {
        if (isPaused) return@LaunchedEffect
        try {
            // Asleep while the sky is dry and the glass too; woken when rain or snow starts
            snapshotFlow { sky.precipStarts }.collectLatest {
                drops.resume()
                gravity?.listen(drops, true)
                var goesOn = true
                while (goesOn) {
                    withFrameNanos { nanos ->
                        val falls = if (sky.frame.precip > SkyDirector.PRECIP_SEEN) sky.frame.precip else 0f
                        goesOn = drops.frame(nanos, gravity?.read(nanos), current.size, current.density, falls)
                        drops.show(current.size, current.density, current.pixelSizePx, current.lights, current.glint, current.bends)
                    }
                }
                gravity?.listen(drops, false)
                drops.rest()
            }
        } finally {
            gravity?.listen(drops, false)
            drops.rest()
        }
    }

    Box(modifier.onSizeChanged { size = it }) {
        if (drops.isShown) {
            key(hdr.layerEpoch) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            renderEffect = drops.effectUnder(cards, backdrop.rootOrigin, this.size)
                            clip = true
                        }
                        .drawBehind {
                            val small = 1f / backdrop.pixelSizePx.coerceAtLeast(1f)
                            scale(small, small, pivot = Offset.Zero) { drawLayer(backdrop.sceneLayer) }
                        }
                )
            }
        }
    }
}

/** What a frame is drawn with, as composition last knew it. Plain: the frame loop reads it, nothing observes it. */
private class DropFrame {
    var size = IntSize.Zero
    var density = 1f
    var pixelSizePx = 2f
    var lights = SkyLights()
    var glint = 1f
    var bends = true
}

/** The most that the glint of a drop is brighter than white, in HDR. */
private const val GLINT_HEADROOM = 1.5f
