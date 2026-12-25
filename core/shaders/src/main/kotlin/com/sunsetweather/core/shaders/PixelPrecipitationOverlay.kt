package com.sunsetweather.core.shaders

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import com.sunsetweather.core.model.WeatherSceneState
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Foreground precipitation + glass-card physics at display rate: terminal-velocity rain, card-top
 * splashes, snow accumulation caps, and beading / trickling droplets on every registered card.
 *
 * Must be a sibling ABOVE the sceneLayer Box and BELOW the overlay chrome. The empty
 * [graphicsLayer] gives this Canvas its own RenderNode, so a tick re-records only this display
 * list and never the 24 Hz sky / sceneLayer. It allocates no offscreen buffer.
 *
 * The simulation is stepped in the draw phase: [tick] is read only there (no recomposition), and
 * card bounds written during this frame's layout pass are already current, so everything attached
 * to a card scrolls in lockstep with it. The frame loop parks itself once the sky is dry and
 * every particle, bead and snow cap is gone.
 */
@Composable
internal fun PixelPrecipitationOverlay(
    scene: WeatherSceneState,
    backdrop: LiquidGlassBackdropState,
    registry: WeatherCardBoundsRegistry,
    isPaused: Boolean,
    modifier: Modifier = Modifier
) {
    val simulation = remember(registry) { PrecipitationSimulation(registry) }
    val batch = remember { PixelQuadBatch() }
    val tick = remember { mutableLongStateOf(0L) }

    LaunchedEffect(simulation, scene, isPaused) {
        if (isPaused) return@LaunchedEffect
        simulation.wake()
        val onFrame: (Long) -> Unit = { tick.longValue = it }
        while (simulation.isActive) withFrameNanos(onFrame)
    }

    Canvas(modifier = modifier.graphicsLayer { }) {
        val frameNanos = tick.longValue
        val origin = backdrop.rootOrigin
        simulation.step(
            frameNanos = frameNanos,
            scene = scene,
            viewportW = size.width,
            viewportH = size.height,
            pixelSizePx = backdrop.pixelSizePx,
            density = density,
            rootX = origin.x,
            rootY = origin.y
        )
        drawIntoCanvas { canvas ->
            batch.begin(canvas.nativeCanvas)
            simulation.draw(batch)
            batch.end()
        }
    }
}

/**
 * Accumulates solid pixel cells into one indexed triangle mesh with per-vertex color, so the whole
 * overlay is a single draw call. All buffers are preallocated; a full buffer is flushed and reused.
 */
internal class PixelQuadBatch {
    val verts = FloatArray(MAX_QUADS * 8)
    val colors = IntArray(MAX_QUADS * 4)
    var quadCount = 0
        private set

    private val indices = ShortArray(MAX_QUADS * 6)
    private val paint = Paint().apply {
        isAntiAlias = false
        color = android.graphics.Color.WHITE
    }
    private var target: android.graphics.Canvas? = null

    init {
        for (q in 0 until MAX_QUADS) {
            val v = q * 4
            val i = q * 6
            indices[i] = v.toShort()
            indices[i + 1] = (v + 1).toShort()
            indices[i + 2] = (v + 2).toShort()
            indices[i + 3] = (v + 2).toShort()
            indices[i + 4] = (v + 1).toShort()
            indices[i + 5] = (v + 3).toShort()
        }
    }

    fun begin(canvas: android.graphics.Canvas?) {
        target = canvas
        quadCount = 0
    }

    fun end() {
        flush()
        target = null
    }

    fun quad(left: Float, top: Float, right: Float, bottom: Float, argb: Int) {
        if (right <= left || bottom <= top || argb ushr 24 == 0) return
        if (quadCount == MAX_QUADS) flush()
        val v = quadCount * 8
        verts[v] = left
        verts[v + 1] = top
        verts[v + 2] = right
        verts[v + 3] = top
        verts[v + 4] = left
        verts[v + 5] = bottom
        verts[v + 6] = right
        verts[v + 7] = bottom
        val c = quadCount * 4
        colors[c] = argb
        colors[c + 1] = argb
        colors[c + 2] = argb
        colors[c + 3] = argb
        quadCount++
    }

    private fun flush() {
        if (quadCount > 0) {
            target?.drawVertices(
                android.graphics.Canvas.VertexMode.TRIANGLES,
                quadCount * 8, verts, 0,
                null, 0,
                colors, 0,
                indices, 0, quadCount * 6,
                paint
            )
        }
        quadCount = 0
    }

    companion object {
        const val MAX_QUADS = 4096
    }
}

// Pixel-space tuning constants below were authored on a 2.75x density panel and are rescaled by
// density / REFERENCE_DENSITY so motion covers the same physical distance on every screen.
private const val REFERENCE_DENSITY = 2.75f
private const val MAX_STEP_SECONDS = 0.05f

// --- Rain -------------------------------------------------------------------------------------
private const val RAIN_CAPACITY = 224
private const val RAIN_TRANSIT_FAR_S = 0.85f
private const val RAIN_TRANSIT_NEAR_S = 0.45f
private const val RAIN_MAX_RUN_CELLS = 6
private const val RAIN_RGB = 0xDCEDFA

// --- Splashes ---------------------------------------------------------------------------------
private const val SPLASH_CAPACITY = 384
private const val SPLASH_GRAVITY = 1500f
private const val SPLASH_VY_MIN = 180f
private const val SPLASH_VY_MAX = 440f
private const val SPLASH_LIFE_MIN_S = 0.16f
private const val SPLASH_LIFE_MAX_S = 0.36f
private const val SPLASH_RGB = 0xE8F7FF

/** Fraction of the corner radius at each end of a card top that cannot be landed on. */
private const val LANDING_CORNER_INSET = 0.45f

// --- Snow -------------------------------------------------------------------------------------
private const val FLAKE_CAPACITY = 176
private const val FLAKE_RGB = 0xF5FAFF
private const val SNOW_CREST_RGB = 0xF7FBFF
private const val SNOW_BODY_RGB = 0xD4E4F2
private const val SNOW_RIM_RGB = 0x9BB2C7
private const val SNOW_SEED_FRACTION = 0.30f
private const val SNOW_SEED_SECONDS = 0.8f
private const val SNOW_AMBIENT_DP_PER_S = 0.06f

// --- Glass droplets ---------------------------------------------------------------------------
// Mass is measured in cells^3: a droplet is cbrt(mass) virtual cells across.
private const val BEAD_CAPACITY = 48
private const val BEAD_MASS_STOP = 5f
private const val BEAD_MASS_CRIT_MIN = 8f
private const val BEAD_MASS_CRIT_MAX = 13f
private const val BEAD_MASS_MAX = 90f
private const val BEAD_GRAVITY = 900f
private const val BEAD_BASE_TERMINAL = 62f
private const val BEAD_SCAN_AHEAD = 52f
private const val BEAD_SCAN_HALF_WIDTH = 28f
private const val BEAD_EDGE_RGB = 0x1A2E40
private const val BEAD_BODY_RGB = 0xB4D3E8
private const val BEAD_CAUSTIC_RGB = 0xE8F7FF

private const val BEAD_FREE = 0
private const val BEAD_PINNED = 1
private const val BEAD_SLIDING = 2
private const val BEAD_TRAIL = 3

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun smooth01(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Packs color with alpha quantized to 1/16 steps so fades read as discrete pixel-art levels. */
private fun argb(rgb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 16f).roundToInt() * 255 / 16
    return (a shl 24) or rgb
}

private fun hash01(n: Int): Float {
    var h = n * 374761393 + 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

private fun valueNoise(x: Float, seed: Int): Float {
    val i = floor(x)
    val n = i.toInt() + seed
    return lerp(hash01(n), hash01(n + 1), smooth01(x - i))
}

/** Allocation-free xorshift generator. */
internal class FastRandom(private var state: Int) {
    fun next(): Float {
        var s = state
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        state = s
        return (s ushr 8) / 16777216f
    }

    fun range(a: Float, b: Float): Float = a + (b - a) * next()
}

/**
 * Pooled structure-of-arrays particle simulation. [step] and [draw] never allocate; storage is
 * created only when cards are registered / unregistered or change width or pixel size.
 */
internal class PrecipitationSimulation(private val registry: WeatherCardBoundsRegistry) {
    var isActive = true
        private set

    private val rng = FastRandom(0x5EED1E55)
    private val cards = ArrayList<CardPhysics>()
    private var syncedVersion = -1

    private var lastNanos = 0L
    private var w = 0f
    private var h = 0f
    private var px = 2f
    private var density = REFERENCE_DENSITY
    private var unit = 1f
    private var wind = 0f
    private var collidableCards = 0

    // Rain: (x, y) is the streak head; slope is dx/dy.
    private val rainLive = BooleanArray(RAIN_CAPACITY)
    private val rainX = FloatArray(RAIN_CAPACITY)
    private val rainY = FloatArray(RAIN_CAPACITY)
    private val rainVy = FloatArray(RAIN_CAPACITY)
    private val rainSlope = FloatArray(RAIN_CAPACITY)
    private val rainLen = FloatArray(RAIN_CAPACITY)
    private val rainAlpha = FloatArray(RAIN_CAPACITY)
    private val rainWait = FloatArray(RAIN_CAPACITY)
    private val rainSkip = IntArray(RAIN_CAPACITY)
    private val rainStopY = FloatArray(RAIN_CAPACITY)

    // Splashes: positions are relative to the top-left corner of the card that was hit.
    private val splashLife = FloatArray(SPLASH_CAPACITY)
    private val splashAge = FloatArray(SPLASH_CAPACITY)
    private val splashX = FloatArray(SPLASH_CAPACITY)
    private val splashY = FloatArray(SPLASH_CAPACITY)
    private val splashVx = FloatArray(SPLASH_CAPACITY)
    private val splashVy = FloatArray(SPLASH_CAPACITY)
    private val splashCard = IntArray(SPLASH_CAPACITY)
    private val splashBig = BooleanArray(SPLASH_CAPACITY)
    private var splashCursor = 0

    private val flakeLive = BooleanArray(FLAKE_CAPACITY)
    private val flakeTier = IntArray(FLAKE_CAPACITY)
    private val flakeX = FloatArray(FLAKE_CAPACITY)
    private val flakeY = FloatArray(FLAKE_CAPACITY)
    private val flakeVy = FloatArray(FLAKE_CAPACITY)
    private val flakePhase = FloatArray(FLAKE_CAPACITY)
    private val flakeFreq = FloatArray(FLAKE_CAPACITY)
    private val flakeSway = FloatArray(FLAKE_CAPACITY)
    private val flakeAlpha = FloatArray(FLAKE_CAPACITY)
    private val flakeSkip = IntArray(FLAKE_CAPACITY)
    private var flakeVisibility = 0f

    fun wake() {
        if (!isActive) lastNanos = 0L
        isActive = true
    }

    fun step(
        frameNanos: Long,
        scene: WeatherSceneState,
        viewportW: Float,
        viewportH: Float,
        pixelSizePx: Float,
        density: Float,
        rootX: Float,
        rootY: Float
    ) {
        if (viewportW < 2f || viewportH < 2f) return
        w = viewportW
        h = viewportH
        px = pixelSizePx
        this.density = density
        unit = density / REFERENCE_DENSITY
        wind = scene.windSpeed
        syncCards(rootX, rootY)

        // Tick 0 is the pre-loop composition draw. A repeated tick is a redraw of the same frame.
        if (frameNanos == 0L || frameNanos == lastNanos) return
        val dt = if (lastNanos == 0L) {
            1f / 60f
        } else {
            ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, MAX_STEP_SECONDS)
        }
        lastNanos = frameNanos

        val precip = scene.precipIntensity
        val raining = precip > 0.05f && !scene.condition.isSnow
        val snowing = precip > 0.05f && scene.condition.isSnow

        var busy = raining || snowing
        busy = stepRain(dt, raining, precip) or busy
        busy = stepSplashes(dt) or busy
        busy = stepFlakes(dt, snowing, precip) or busy
        for (i in 0 until cards.size) {
            val card = cards[i]
            busy = card.stepSnow(dt, snowing, raining, density, px) or busy
            busy = card.stepBeads(dt, raining, precip, density, unit, px, rng) or busy
        }
        isActive = busy
    }

    fun draw(out: PixelQuadBatch) {
        if (w < 2f) return
        for (i in 0 until cards.size) {
            val card = cards[i]
            if (!card.visible) continue
            card.drawBeads(out, px)
            card.drawSnow(out, px)
        }
        drawRain(out)
        drawSplashes(out)
        drawFlakes(out)
    }

    // ----------------------------------------------------------------------------------- Cards

    private fun syncCards(rootX: Float, rootY: Float) {
        if (syncedVersion != registry.structureVersion) {
            syncedVersion = registry.structureVersion
            cards.removeAll { card -> registry.cards.values.none { it === card.bounds } }
            for (bounds in registry.cards.values) {
                if (cards.none { it.bounds === bounds }) {
                    cards.add(CardPhysics(bounds, seed = (rng.next() * 100_000f).toInt()))
                }
            }
            // Splashes address cards by index, which has just been reshuffled.
            splashLife.fill(0f)
        }
        collidableCards = 0
        for (i in 0 until cards.size) {
            val card = cards[i]
            card.updateFrame(rootX, rootY, w, h, px, density)
            if (card.topVisible) collidableCards++
        }
    }

    /**
     * Cards stack vertically, so the first one would shadow every card under it. Some particles
     * therefore fall in a plane behind the first one or two card tops they meet: they are hidden
     * by those cards, reappear in the gap, and land on a lower card.
     */
    private fun pickSkip(): Int {
        val r = rng.next()
        val skip = if (r < 0.58f) 0 else if (r < 0.88f) 1 else 2
        return min(skip, max(collidableCards - 1, 0))
    }

    private fun occluded(x: Float, y: Float): Boolean {
        for (i in 0 until cards.size) {
            val card = cards[i]
            if (card.visible && card.contains(x, y)) return true
        }
        return false
    }

    // ------------------------------------------------------------------------------------ Rain

    private fun stepRain(dt: Float, raining: Boolean, precip: Float): Boolean {
        // Same leftward slant as the far rain in WEATHER_SKY_AGSL so both depths agree on wind.
        val slant = 0.16f + 0.10f * wind
        val spread = slant * h
        val target = if (raining) {
            ((40f + 70f * precip) * (1f + spread / w)).toInt().coerceAtMost(RAIN_CAPACITY)
        } else {
            0
        }
        var any = false
        for (i in 0 until RAIN_CAPACITY) {
            if (!rainLive[i]) {
                if (i >= target) continue
                spawnRain(i, slant, spread)
                rainWait[i] = rng.next() * RAIN_TRANSIT_FAR_S
            }
            any = true
            if (rainWait[i] > 0f) {
                rainWait[i] -= dt
                if (!raining) rainLive[i] = false
                continue
            }

            val prevY = rainY[i]
            val dy = rainVy[i] * dt
            val nextY = prevY + dy
            if (rainStopY[i].isNaN()) {
                val hit = findRainHit(i, prevY, nextY)
                if (hit >= 0) {
                    val card = cards[hit]
                    val hitX = rainX[i] + (card.top - prevY) * rainSlope[i]
                    rainStopY[i] = card.top
                    spawnSplash(hit, hitX - card.left)
                }
            }
            rainX[i] += dy * rainSlope[i]
            rainY[i] = nextY

            // After a hit the head is held at the card top while the tail drains into it.
            val stop = if (rainStopY[i].isNaN()) h else rainStopY[i]
            if (nextY - rainLen[i] > stop) {
                if (i < target) spawnRain(i, slant, spread) else rainLive[i] = false
            }
        }
        return any
    }

    private fun spawnRain(i: Int, slant: Float, spread: Float) {
        val r = rng.next()
        val depth = r * sqrt(r)
        val transit = (lerp(RAIN_TRANSIT_FAR_S, RAIN_TRANSIT_NEAR_S, depth) * rng.range(0.90f, 1.10f))
            .coerceIn(RAIN_TRANSIT_NEAR_S, RAIN_TRANSIT_FAR_S)
        val vy = h / transit
        rainLive[i] = true
        rainVy[i] = vy
        rainSlope[i] = -slant * rng.range(0.93f, 1.07f)
        rainLen[i] = vy * rng.range(0.014f, 0.026f)
        rainAlpha[i] = lerp(0.20f, 0.50f, depth) * rng.range(0.75f, 1.25f)
        rainX[i] = rng.next() * (w + spread)
        rainY[i] = 0f
        rainWait[i] = rng.next() * 0.34f
        rainSkip[i] = pickSkip()
        rainStopY[i] = Float.NaN
    }

    /** Index of the first card whose top edge the head crosses this step, or -1. */
    private fun findRainHit(i: Int, prevY: Float, nextY: Float): Int {
        var hit = -1
        var hitTop = Float.MAX_VALUE
        for (c in 0 until cards.size) {
            val card = cards[c]
            val top = card.top
            if (!card.topVisible || top <= prevY || top > nextY || top >= hitTop) continue
            if (!card.canLandAt(rainX[i] + (top - prevY) * rainSlope[i])) continue
            hit = c
            hitTop = top
        }
        if (hit >= 0 && rainSkip[i] > 0) {
            rainSkip[i]--
            return -1
        }
        return hit
    }

    private fun drawRain(out: PixelQuadBatch) {
        for (i in 0 until RAIN_CAPACITY) {
            if (!rainLive[i] || rainWait[i] > 0f) continue
            val headY = rainY[i]
            val len = rainLen[i]
            val stopY = if (rainStopY[i].isNaN()) h else min(rainStopY[i], h)
            val lastRow = floor(min(headY, stopY) / px).toInt() - 1
            val firstRow = max(floor((headY - len) / px).toInt(), 0)

            // Walk the slanted streak row by row, merging rows that share a cell column.
            var runStart = firstRow
            var runCol = Int.MIN_VALUE
            for (row in firstRow..lastRow + 1) {
                var col = Int.MIN_VALUE
                if (row <= lastRow) {
                    val y = (row + 0.5f) * px
                    val x = rainX[i] + (y - headY) * rainSlope[i]
                    if (x >= 0f && x < w && !occluded(x, y)) col = floor(x / px).toInt()
                }
                if (col != runCol || row - runStart >= RAIN_MAX_RUN_CELLS) {
                    if (runCol != Int.MIN_VALUE) {
                        val mid = (runStart + row) * 0.5f * px
                        val t = (1f - (headY - mid) / len).coerceIn(0f, 1f)
                        out.quad(
                            runCol * px, runStart * px, (runCol + 1) * px, row * px,
                            argb(RAIN_RGB, rainAlpha[i] * (0.12f + 0.88f * t * sqrt(t)))
                        )
                    }
                    runStart = row
                    runCol = col
                }
            }
        }
    }

    // -------------------------------------------------------------------------------- Splashes

    private fun spawnSplash(cardIndex: Int, localX: Float) {
        val count = 2 + (rng.next() * 3f).toInt()
        var side = if (rng.next() < 0.5f) -1f else 1f
        for (n in 0 until count) {
            val s = splashCursor
            splashCursor = (s + 1) % SPLASH_CAPACITY
            splashCard[s] = cardIndex
            splashX[s] = localX
            splashY[s] = 0f
            splashVx[s] = (side * rng.range(45f, 190f) - 34f * wind) * unit
            splashVy[s] = -rng.range(SPLASH_VY_MIN, SPLASH_VY_MAX) * unit
            splashAge[s] = 0f
            splashLife[s] = rng.range(SPLASH_LIFE_MIN_S, SPLASH_LIFE_MAX_S)
            splashBig[s] = rng.next() < 0.34f
            side = -side
        }
    }

    private fun stepSplashes(dt: Float): Boolean {
        var any = false
        val g = SPLASH_GRAVITY * unit
        for (s in 0 until SPLASH_CAPACITY) {
            if (splashLife[s] <= 0f) continue
            splashAge[s] += dt
            splashX[s] += splashVx[s] * dt
            splashY[s] += splashVy[s] * dt + 0.5f * g * dt * dt
            splashVy[s] += g * dt
            // Expired, or fell back onto the card top it bounced from.
            if (splashAge[s] >= splashLife[s] || splashY[s] > 0f) splashLife[s] = 0f else any = true
        }
        return any
    }

    private fun drawSplashes(out: PixelQuadBatch) {
        for (s in 0 until SPLASH_CAPACITY) {
            if (splashLife[s] <= 0f) continue
            val card = cards[splashCard[s]]
            if (!card.topVisible) continue
            val x = card.left + splashX[s]
            val y = card.top + splashY[s] - px * 0.5f
            if (occluded(x, y)) continue
            val t = splashAge[s] / splashLife[s]
            val cell = if (splashBig[s] && t < 0.55f) 2f * px else px
            val left = floor(x / px) * px
            val bottom = (floor(y / px) + 1f) * px
            out.quad(left, bottom - cell, left + cell, bottom, argb(SPLASH_RGB, 0.88f * (1f - t * t)))
        }
    }

    // ------------------------------------------------------------------------------ Snowflakes

    private fun stepFlakes(dt: Float, snowing: Boolean, precip: Float): Boolean {
        val entering = snowing && flakeVisibility == 0f
        flakeVisibility = if (snowing) {
            min(flakeVisibility + dt / 0.8f, 1f)
        } else {
            max(flakeVisibility - dt / 1.2f, 0f)
        }
        if (flakeVisibility == 0f) {
            flakeLive.fill(false)
            return false
        }
        val target = if (snowing) (44f + 116f * precip).toInt().coerceAtMost(FLAKE_CAPACITY) else 0
        val drift = -(12f + 34f * wind) * density
        var any = false
        for (i in 0 until FLAKE_CAPACITY) {
            if (!flakeLive[i]) {
                if (i >= target) continue
                spawnFlake(i)
                // Fill the whole sky on entry instead of waiting seconds for the first flakes.
                if (entering) flakeY[i] = rng.next() * h
            }
            any = true
            flakePhase[i] += flakeFreq[i] * dt
            val prevY = flakeY[i]
            val sway = sin(flakePhase[i])
            // Fluttering flakes fall slightly slower at the ends of each swing.
            val nextY = prevY + flakeVy[i] * (1f - 0.16f * sway * sway) * dt
            flakeY[i] = nextY
            flakeX[i] += (drift * (0.55f + 0.25f * flakeTier[i]) + flakeSway[i] * sway) * dt
            if (flakeX[i] < -4f * px) flakeX[i] += w + 8f * px
            if (flakeX[i] > w + 4f * px) flakeX[i] -= w + 8f * px

            if (landFlake(i, prevY, nextY) || nextY > h + 4f * px) {
                if (i < target) spawnFlake(i) else flakeLive[i] = false
            }
        }
        return any
    }

    private fun spawnFlake(i: Int) {
        val r = rng.next()
        val tier = if (r < 0.46f) 0 else if (r < 0.82f) 1 else 2
        flakeLive[i] = true
        flakeTier[i] = tier
        flakeX[i] = rng.next() * w
        flakeY[i] = -rng.next() * 0.12f * h - 4f * px
        flakeVy[i] = (if (tier == 0) 85f else if (tier == 1) 130f else 185f) *
            rng.range(0.82f, 1.18f) * density
        flakePhase[i] = rng.next() * 6.2832f
        flakeFreq[i] = rng.range(1.1f, 2.6f)
        flakeSway[i] = rng.range(10f, 26f) * density
        flakeAlpha[i] = (if (tier == 0) 0.46f else if (tier == 1) 0.70f else 0.90f) *
            rng.range(0.85f, 1.10f)
        flakeSkip[i] = pickSkip()
    }

    private fun landFlake(i: Int, prevY: Float, nextY: Float): Boolean {
        val x = flakeX[i]
        for (c in 0 until cards.size) {
            val card = cards[c]
            if (!card.topVisible || prevY >= card.top || !card.canLandAt(x)) continue
            if (flakeSkip[i] > 0) {
                if (nextY >= card.top) {
                    flakeSkip[i]--
                    return false
                }
            } else if (nextY >= card.top - card.snowHeightAt(x)) {
                card.depositSnow(x, (1.2f + 0.9f * flakeTier[i]) * unit)
                return true
            }
        }
        return false
    }

    private fun drawFlakes(out: PixelQuadBatch) {
        if (flakeVisibility == 0f) return
        for (i in 0 until FLAKE_CAPACITY) {
            if (!flakeLive[i] || flakeY[i] < -4f * px) continue
            val x = flakeX[i]
            val y = flakeY[i]
            if (occluded(x, y)) continue
            val l = floor(x / px) * px
            val t = floor(y / px) * px
            val color = argb(FLAKE_RGB, flakeAlpha[i] * flakeVisibility)
            when (flakeTier[i]) {
                0 -> out.quad(l, t, l + px, t + px, color)
                1 -> out.quad(l, t, l + 2f * px, t + 2f * px, color)
                else -> {
                    out.quad(l, t - px, l + px, t + 2f * px, color)
                    out.quad(l - px, t, l, t + px, color)
                    out.quad(l + px, t, l + 2f * px, t + px, color)
                }
            }
        }
    }
}

/**
 * Snow heightfield and droplet pool belonging to one card. Everything is stored card-local and
 * drawn on the card's own cell grid (the one CARD_GLASS_OVERLAY_AGSL uses), so it stays glued to
 * the card during scroll instead of shimmering against a screen-space grid.
 */
internal class CardPhysics(val bounds: CardWeatherBounds, private val seed: Int) {
    var left = 0f
        private set
    var top = 0f
        private set
    var visible = false
        private set
    var topVisible = false
        private set

    private var width = 0f
    private var height = 0f
    private var radius = 0f

    private var binWidth = 4f
    private var snow = FloatArray(0)
    private var snowCap = FloatArray(0)
    private var binsForWidth = -1f
    private var binsForPx = -1f
    private var seedLeft = 0f
    private var wasSnowing = false
    private var hasSnow = false

    private val state = IntArray(BEAD_CAPACITY)
    private val bx = FloatArray(BEAD_CAPACITY)
    private val by = FloatArray(BEAD_CAPACITY)
    private val mass = FloatArray(BEAD_CAPACITY)
    private val vx = FloatArray(BEAD_CAPACITY)
    private val vy = FloatArray(BEAD_CAPACITY)
    private val critMass = FloatArray(BEAD_CAPACITY)
    private val feedRate = FloatArray(BEAD_CAPACITY)
    private val fade = FloatArray(BEAD_CAPACITY)
    private val trailLife = FloatArray(BEAD_CAPACITY)
    private val slipTimer = FloatArray(BEAD_CAPACITY)
    private val slipping = BooleanArray(BEAD_CAPACITY)
    private val untilShed = FloatArray(BEAD_CAPACITY)
    private var nucleateIn = 0f

    fun updateFrame(rootX: Float, rootY: Float, viewW: Float, viewH: Float, px: Float, density: Float) {
        val rect = bounds.rectInRoot
        left = (rect.left - rootX).roundToInt().toFloat()
        top = (rect.top - rootY).roundToInt().toFloat()
        width = rect.width
        height = rect.height
        radius = min(bounds.cornerRadiusPx, min(width, height) * 0.5f)
        visible = width > 8f && height > 8f &&
            top < viewH && top + height > 0f && left < viewW && left + width > 0f
        topVisible = visible && top > 0f
        if (width > 8f && (abs(width - binsForWidth) > 0.5f || px != binsForPx)) {
            rebuildBins(px, density)
        }
    }

    fun contains(x: Float, y: Float): Boolean {
        val lx = x - left
        val ly = y - top
        if (lx < 0f || ly < 0f || lx >= width || ly >= height) return false
        val ex = radius - min(lx, width - lx)
        val ey = radius - min(ly, height - ly)
        return ex <= 0f || ey <= 0f || ex * ex + ey * ey <= radius * radius
    }

    fun canLandAt(x: Float): Boolean {
        val inset = radius * LANDING_CORNER_INSET
        return x >= left + inset && x <= left + width - inset
    }

    /** Vertical distance from the card's flat edge to its rounded silhouette at [localX]. */
    private fun cornerInset(localX: Float): Float {
        val e = (radius - min(localX, width - localX)).coerceIn(0f, radius)
        return if (e <= 0f) 0f else radius - sqrt(radius * radius - e * e)
    }

    // ------------------------------------------------------------------------------------ Snow

    private fun rebuildBins(px: Float, density: Float) {
        val oldSnow = snow
        val oldBinWidth = binWidth
        binWidth = 2f * px
        val count = floor(width / binWidth).toInt().coerceAtLeast(1)
        val maxDepth = lerp(9.6f, 10.4f, hash01(seed)) * density
        snowCap = FloatArray(count) { i ->
            val x = (i + 0.5f) * binWidth
            val edge = min(x, width - x)
            val taper = smooth01((edge - radius * 0.14f) / max(radius * 0.96f, 1f))
            // Two octaves of mounds give the cap its scalloped drift profile.
            val mounds = 0.61f + 0.30f * smooth01(valueNoise(x / (24f * density), seed)) +
                0.09f * valueNoise(x / (12f * density), seed + 7919)
            maxDepth * taper * mounds
        }
        snow = FloatArray(count) { i ->
            if (oldSnow.isEmpty()) {
                0f
            } else {
                val old = ((i + 0.5f) * binWidth / oldBinWidth).toInt().coerceIn(0, oldSnow.size - 1)
                min(oldSnow[old], snowCap[i])
            }
        }
        binsForWidth = width
        binsForPx = px
    }

    fun snowHeightAt(x: Float): Float {
        if (snow.isEmpty()) return 0f
        return snow[((x - left) / binWidth).toInt().coerceIn(0, snow.size - 1)]
    }

    fun depositSnow(x: Float, amount: Float) {
        val center = ((x - left) / binWidth).toInt()
        for (i in max(center - 5, 0)..min(center + 5, snow.size - 1)) {
            val cap = snowCap[i]
            if (cap <= 0f) continue
            val d = (i - center).toFloat()
            snow[i] += amount * exp(-d * d * 0.2f) * max(1f - snow[i] / cap, 0f)
        }
    }

    fun stepSnow(dt: Float, snowing: Boolean, raining: Boolean, density: Float, px: Float): Boolean {
        if (snowing && !wasSnowing) seedLeft = SNOW_SEED_SECONDS
        wasSnowing = snowing
        if (!snowing && !hasSnow) return false

        val n = snow.size
        var peak = 0f
        if (snowing) {
            val seeding = seedLeft > 0f
            seedLeft -= dt
            val seedEase = min(dt * 7f, 1f)
            val ambient = SNOW_AMBIENT_DP_PER_S * density * dt
            for (i in 0 until n) {
                val cap = snowCap[i]
                if (cap <= 0f) continue
                val seedHeight = cap * SNOW_SEED_FRACTION
                if (seeding && snow[i] < seedHeight) snow[i] += (seedHeight - snow[i]) * seedEase
                snow[i] += ambient * max(1f - snow[i] / cap, 0f)
            }
        } else {
            val warmth = if (raining) 1.8f else 1f
            val keep = exp(-0.5f * warmth * dt)
            val melt = 0.5f * density * warmth * dt
            for (i in 0 until n) snow[i] = max(snow[i] * keep - melt, 0f)
        }

        // Neighbor smoothing: slow creep everywhere, plus fast slumping of slopes past repose.
        val creep = 0.12f * dt
        val repose = 0.5f * px
        for (i in 0 until n - 1) {
            val diff = snow[i] - snow[i + 1]
            var flow = diff * creep
            if (diff > repose) flow += (diff - repose) * 0.25f
            if (diff < -repose) flow += (diff + repose) * 0.25f
            snow[i] -= flow
            snow[i + 1] += flow
        }
        for (i in 0 until n) {
            snow[i] = min(snow[i], snowCap[i])
            peak = max(peak, snow[i])
        }
        hasSnow = peak > 0.05f
        return hasSnow
    }

    fun drawSnow(out: PixelQuadBatch, px: Float) {
        if (!hasSnow || top + radius < 0f) return
        val n = snow.size
        var runStart = 0
        var runCells = 0
        var runBase = 0
        for (i in 0..n) {
            var cells = 0
            var base = 0
            if (i < n) {
                cells = (snow[i] / px).roundToInt()
                base = floor(cornerInset((i + 0.5f) * binWidth) / px).toInt()
            }
            if (i == n || cells != runCells || base != runBase) {
                if (runCells > 0) {
                    val l = left + runStart * binWidth
                    val r = left + i * binWidth
                    // The rim overlaps the card's own top specular row so the cap sits ON the glass.
                    val bottom = top + (runBase + 1) * px
                    val crestTop = bottom - (runCells + 1) * px
                    val crestBottom = crestTop + (if (runCells >= 6) 2f else 1f) * px
                    val rimTop = bottom - px
                    out.quad(l, crestTop, r, crestBottom, argb(SNOW_CREST_RGB, 1f))
                    out.quad(l, crestBottom, r, rimTop, argb(SNOW_BODY_RGB, 1f))
                    out.quad(l, rimTop, r, bottom, argb(SNOW_RIM_RGB, 0.94f))
                }
                runStart = i
                runCells = cells
                runBase = base
            }
        }
    }

    // --------------------------------------------------------------------------- Glass droplets

    fun stepBeads(
        dt: Float,
        raining: Boolean,
        precip: Float,
        density: Float,
        unit: Float,
        px: Float,
        rng: FastRandom
    ): Boolean {
        if (width < 8f || height < 8f) return false
        var beads = 0
        var trails = 0
        for (i in 0 until BEAD_CAPACITY) {
            when (state[i]) {
                BEAD_FREE -> Unit
                BEAD_TRAIL -> trails++
                else -> beads++
            }
        }

        if (raining) {
            // ~8 beads on a square Bento card, 14..22 on the full-width cards.
            val areaDp = width * height / (density * density)
            val large = areaDp > 45_000f
            val full = if (large) 14f + ((areaDp - 60_000f) / 10_000f).coerceIn(0f, 8f) else 6f + areaDp / 11_000f
            val target = (full * (0.72f + 0.28f * precip)).roundToInt()
            val maxTrails = if (large) 14 else 6
            nucleateIn -= dt
            if (nucleateIn <= 0f && beads < target) {
                val filling = beads < target * 0.6f
                nucleate(filling, density, rng)
                nucleateIn = if (filling) rng.range(0.03f, 0.12f) else rng.range(0.35f, 1.0f)
            }
            stepWetBeads(dt, precip, maxTrails - trails, density, unit, px, rng)
        } else {
            nucleateIn = 0f
            if (beads + trails == 0) return false
            stepWetBeads(dt, 0f, 0, density, unit, px, rng)
        }

        for (i in 0 until BEAD_CAPACITY) if (state[i] != BEAD_FREE) return true
        return false
    }

    /** Condenses one bead, preferring the card margins so it rarely forms on top of text. */
    private fun nucleate(filling: Boolean, density: Float, rng: FastRandom) {
        var slot = -1
        for (i in 0 until BEAD_CAPACITY) if (state[i] == BEAD_FREE) { slot = i; break }
        if (slot < 0) return

        val margin = 5f * density
        val minGap = 11f * density
        for (attempt in 0 until 4) {
            val zone = rng.next()
            val along = rng.next()
            val r = rng.next()
            val band = margin + r * r * 24f * density
            val spanX = margin + along * (width - 2f * margin)
            val spanY = margin + along * (height - 2f * margin)
            val x: Float
            val y: Float
            if (zone < 0.26f) {
                x = band; y = spanY
            } else if (zone < 0.52f) {
                x = width - band; y = spanY
            } else if (zone < 0.68f) {
                x = spanX; y = band
            } else if (zone < 0.76f) {
                x = spanX; y = height - band
            } else {
                x = spanX; y = margin + rng.next() * (height - 2f * margin)
            }
            val inset = cornerInset(x) + margin * 0.6f
            if (y < inset || y > height - inset) continue

            var crowded = false
            for (j in 0 until BEAD_CAPACITY) {
                if (state[j] == BEAD_FREE) continue
                if (abs(bx[j] - x) < minGap && abs(by[j] - y) < minGap) { crowded = true; break }
            }
            if (crowded) continue

            state[slot] = BEAD_PINNED
            bx[slot] = x
            by[slot] = y
            // The first wave is staggered in size so breakaways never happen in unison.
            mass[slot] = if (filling) rng.range(0.8f, 7f) else rng.range(0.6f, 1.6f)
            vx[slot] = 0f
            vy[slot] = 0f
            critMass[slot] = rng.range(BEAD_MASS_CRIT_MIN, BEAD_MASS_CRIT_MAX)
            feedRate[slot] = rng.range(0.14f, 0.62f)
            fade[slot] = 0f
            return
        }
    }

    private fun stepWetBeads(
        dt: Float,
        precip: Float,
        trailBudget: Int,
        density: Float,
        unit: Float,
        px: Float,
        rng: FastRandom
    ) {
        val wet = precip > 0f
        var trailsLeft = trailBudget
        for (i in 0 until BEAD_CAPACITY) {
            val s = state[i]
            if (s == BEAD_FREE) continue

            if (s == BEAD_TRAIL) {
                trailLife[i] -= if (wet) dt else dt * 2f
                fade[i] = (trailLife[i] / 1.1f).coerceIn(0f, 1f)
                if (trailLife[i] <= 0f) state[i] = BEAD_FREE
                continue
            }

            if (wet) {
                fade[i] = min(fade[i] + dt / 0.35f, 1f)
            } else {
                fade[i] -= dt * (0.18f + 0.5f * feedRate[i])
                if (fade[i] <= 0f) {
                    state[i] = BEAD_FREE
                    continue
                }
            }

            if (s == BEAD_PINNED) {
                // Surface tension holds the bead while rain feeds it.
                mass[i] += feedRate[i] * precip * dt
                if (mass[i] >= critMass[i]) {
                    state[i] = BEAD_SLIDING
                    slipping[i] = true
                    slipTimer[i] = rng.range(0.35f, 0.9f)
                    untilShed[i] = rng.range(18f, 34f) * unit
                }
            } else {
                mass[i] = min(mass[i] + 0.8f * precip * dt, BEAD_MASS_MAX)
                trailsLeft = slide(i, dt, trailsLeft, density, unit, px, rng)
            }
        }
    }

    private fun slide(
        i: Int,
        dt: Float,
        trailBudget: Int,
        density: Float,
        unit: Float,
        px: Float,
        rng: FastRandom
    ): Int {
        var trailsLeft = trailBudget

        // Slip-stick: heavier drops slip for longer and barely catch.
        slipTimer[i] -= dt
        if (slipTimer[i] <= 0f) {
            slipping[i] = !slipping[i]
            val heft = (mass[i] / BEAD_MASS_CRIT_MIN).coerceIn(0.6f, 4f)
            slipTimer[i] = if (slipping[i]) {
                rng.range(0.25f, 0.85f) * sqrt(heft)
            } else {
                rng.range(0.08f, 0.36f) / heft
            }
        }

        // Gravity minus viscous drag; drag is set so terminal speed grows with radius squared.
        val r = cbrt(mass[i]) * 0.5f
        val terminal = min(BEAD_BASE_TERMINAL * r * r, 330f) * unit
        val g = BEAD_GRAVITY * unit
        val drag = g / terminal * (if (slipping[i]) 1f else 9f)
        vy[i] = (vy[i] + g * dt) / (1f + drag * dt)

        // Look ahead for the nearest smaller resting droplet and lean toward it.
        val ahead = BEAD_SCAN_AHEAD * unit
        val halfWidth = BEAD_SCAN_HALF_WIDTH * unit
        var prey = -1
        var preyDist = Float.MAX_VALUE
        for (j in 0 until BEAD_CAPACITY) {
            if (j == i || state[j] == BEAD_FREE || mass[j] > mass[i]) continue
            val dx = bx[j] - bx[i]
            val dy = by[j] - by[i]
            val reach = (r + cbrt(mass[j]) * 0.5f + 0.75f) * px
            if (abs(dx) <= reach && dy <= reach && dy >= -0.25f * r * px) {
                absorb(i, j, unit)
                continue
            }
            if (state[j] == BEAD_SLIDING || dy <= 0f || dy > ahead || abs(dx) >= halfWidth) continue
            val dist = dx * dx + dy * dy
            if (dist < preyDist) {
                preyDist = dist
                prey = j
            }
        }
        val steer = if (prey >= 0) {
            // Lateral speed that closes the gap by the time the droplet gets there.
            val dy = max(by[prey] - by[i], px)
            ((bx[prey] - bx[i]) / dy * vy[i] * 1.25f).coerceIn(-70f * unit, 70f * unit)
        } else {
            0f
        }
        vx[i] += (steer - vx[i]) * min(dt * 11f, 1f)

        val travel = vy[i] * dt
        by[i] += travel
        bx[i] = (bx[i] + vx[i] * dt).coerceIn(4f * density, width - 4f * density)

        // Shed the receding trail.
        untilShed[i] -= travel
        if (untilShed[i] <= 0f) {
            untilShed[i] = rng.range(18f, 34f) * unit
            val shed = rng.range(0.25f, 0.6f)
            mass[i] -= shed
            if (trailsLeft > 0 && leaveTrail(i, shed, r, px, rng)) trailsLeft--
        }

        if (by[i] - r * px >= height - cornerInset(bx[i])) {
            state[i] = BEAD_FREE
        } else if (mass[i] < BEAD_MASS_STOP) {
            state[i] = BEAD_PINNED
            vx[i] = 0f
            vy[i] = 0f
            critMass[i] = rng.range(BEAD_MASS_CRIT_MIN, BEAD_MASS_CRIT_MAX)
        }
        return trailsLeft
    }

    private fun absorb(i: Int, j: Int, unit: Float) {
        val total = min(mass[i] + mass[j], BEAD_MASS_MAX)
        bx[i] += (bx[j] - bx[i]) * (mass[j] / (mass[i] + mass[j]))
        mass[i] = total
        val r = cbrt(total) * 0.5f
        val terminal = min(BEAD_BASE_TERMINAL * r * r, 330f) * unit
        vy[i] = min(vy[i] + (24f + 7f * mass[j]) * unit, terminal * 1.7f)
        slipping[i] = true
        slipTimer[i] = max(slipTimer[i], 0.35f)
        state[j] = BEAD_FREE
    }

    private fun leaveTrail(i: Int, shed: Float, r: Float, px: Float, rng: FastRandom): Boolean {
        for (j in 0 until BEAD_CAPACITY) {
            if (state[j] != BEAD_FREE) continue
            state[j] = BEAD_TRAIL
            bx[j] = bx[i] + (rng.next() - 0.5f) * px
            by[j] = by[i] - (r + 2f) * px
            mass[j] = shed
            vx[j] = 0f
            vy[j] = 0f
            fade[j] = 1f
            trailLife[j] = rng.range(1.6f, 3.4f)
            return true
        }
        return false
    }

    fun drawBeads(out: PixelQuadBatch, px: Float) {
        for (i in 0 until BEAD_CAPACITY) {
            val s = state[i]
            if (s == BEAD_FREE) continue
            val f = fade[i]
            val d = cbrt(mass[i]).roundToInt().coerceIn(1, 5)
            // Moving drops stretch into a teardrop.
            val rows = if (s == BEAD_SLIDING && d > 1 && vy[i] > 40f) d + 1 else d
            val cx = floor(bx[i] / px - d * 0.5f + 0.5f)
            val cy = floor(by[i] / px - rows * 0.5f + 0.5f)
            val x0 = left + cx * px
            val y0 = top + cy * px
            val x1 = x0 + d * px
            val y1 = y0 + rows * px
            val floorY = top + floor((height - cornerInset(bx[i])) / px) * px

            if (d == 1) {
                out.quad(x0, y0, x1, min(y1, floorY), argb(BEAD_BODY_RGB, f * (if (s == BEAD_TRAIL) 0.42f else 0.56f)))
                continue
            }
            val edge = argb(BEAD_EDGE_RGB, 0.62f * f)
            val body = argb(BEAD_BODY_RGB, 0.44f * f)
            val caustic = argb(BEAD_CAUSTIC_RGB, 0.75f * f)
            if (d == 2) {
                // Dark refracted sky on the upper-left, caustic at the bottom-right.
                out.quad(x0, y0, x0 + px, min(y0 + px, floorY), edge)
                out.quad(x0 + px, y0, x1, min(y1 - px, floorY), body)
                out.quad(x0, y0 + px, x0 + px, min(y1, floorY), body)
                out.quad(x0 + px, y1 - px, x1, min(y1, floorY), caustic)
            } else {
                // Corner cells are left open so the silhouette reads as round.
                out.quad(x0 + px, y0, x1 - px, min(y0 + px, floorY), edge)
                out.quad(x0, y0 + px, x0 + px, min(y1 - px, floorY), edge)
                out.quad(x0 + px, y0 + px, x1, min(y1 - 2f * px, floorY), body)
                val glint = x1 - (if (d == 3) 1f else 2f) * px
                out.quad(x0 + px, y1 - 2f * px, glint, min(y1 - px, floorY), body)
                out.quad(glint, y1 - 2f * px, x1, min(y1 - px, floorY), caustic)
                out.quad(x0 + px, y1 - px, x1 - px, min(y1, floorY), body)
            }
        }
    }
}
