package com.sparkweather.core.shaders

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Foreground precipitation + card-top physics at display rate: terminal-velocity rain, splashes,
 * and snow accumulation caps on opted-in cards (top Conditions/Hourly card only). All registered
 * cards occlude falling rain and snow so precipitation always stays behind the frosted glass.
 *
 * Must be a sibling ABOVE the sceneLayer Box and BELOW the overlay chrome. The empty
 * [graphicsLayer] gives this Canvas its own RenderNode, so a tick re-records only this display
 * list and never the 24 Hz sky / sceneLayer. It allocates no offscreen buffer.
 *
 * The simulation is stepped in the draw phase: [tick] is read only there (no recomposition), and
 * card bounds written during this frame's layout pass are already current, so everything attached
 * to a card scrolls in lockstep with it. The frame loop parks itself once the sky is dry and
 * every particle and snow cap is gone.
 *
 * What falls is read from [sky] while drawing, so it follows a change of weather under the finger:
 * as rain thins out, the drops in the air still reach the ground and no new ones start.
 *
 * Everything falls the way [lean] says. It listens to [gravity] only while something falls here; a
 * dry, covered or paused sky does not.
 *
 * With the screen turned to the ground, what falls comes out of the picture and reaches the glass:
 * [hits] says how much of the fall goes that way, and is told where it arrives.
 */
@Composable
internal fun PixelPrecipitationOverlay(
    sky: SkyDirector,
    backdrop: LiquidGlassBackdropState,
    registry: WeatherCardBoundsRegistry,
    lean: FallLean,
    gravity: ScreenGravity,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
    hits: GlassHits? = null
) {
    val simulation = remember(registry) { PrecipitationSimulation(registry) }
    val batch = remember { PixelQuadBatch() }
    val tick = remember { mutableLongStateOf(0L) }

    LaunchedEffect(simulation, sky, gravity, isPaused) {
        if (isPaused) return@LaunchedEffect
        val onFrame: (Long) -> Unit = { tick.longValue = it }
        // Parked while the sky is dry; woken when rain or snow starts, also in the middle of a swipe
        snapshotFlow { sky.precipStarts }.collectLatest {
            simulation.wake()
            try {
                while (simulation.isActive) {
                    gravity.listen(simulation, simulation.isFalling)
                    withFrameNanos(onFrame)
                }
            } finally {
                gravity.listen(simulation, false)
            }
        }
    }

    Canvas(modifier = modifier.graphicsLayer { }) {
        val frameNanos = tick.longValue
        val origin = backdrop.rootOrigin
        if (frameNanos != 0L) lean.advance(frameNanos, gravity.read(frameNanos))
        simulation.step(
            frameNanos = frameNanos,
            precip = sky.frame.precip,
            isSnow = sky.frame.isSnowing,
            windSpeed = sky.frame.wind,
            rightPageFrom = sky.rightPageFrom,
            snowsOnLeft = sky.snowsOnLeft,
            snowsOnRight = sky.snowsOnRight,
            viewportW = size.width,
            viewportH = size.height,
            pixelSizePx = backdrop.pixelSizePx,
            density = density,
            rootX = origin.x,
            rootY = origin.y,
            rainLeanX = lean.rainX,
            rainLeanY = lean.rainY,
            snowLeanX = lean.snowX,
            snowLeanY = lean.snowY,
            towards = hits?.towards ?: 0f,
            hits = hits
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
class PixelQuadBatch {
    val verts = FloatArray(MAX_QUADS * 8)
    val colors = IntArray(MAX_QUADS * 4)
    var quadCount = 0
        private set

    private val indices = ShortArray(MAX_QUADS * 6)
    // Made when first drawn with, so that the cells can be counted where there is nothing to draw on
    private val paint by lazy(LazyThreadSafetyMode.NONE) {
        Paint().apply {
            isAntiAlias = false
            color = android.graphics.Color.WHITE
        }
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
        const val MAX_QUADS = 8191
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

/** How much dimmer a drop or flake is at the back of the picture than on the glass, coming towards it. */
private const val FAR_DIMMER = 0.6f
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

    /**
     * How long until the next of things that happen by chance, like drops landing, 1 on average:
     * often short, now and then long. Equal waits would tick like a clock.
     */
    fun wait(): Float = -ln(1f - next()).coerceAtMost(LONGEST_WAIT)

    private companion object {
        const val LONGEST_WAIT = 4f
    }
}

/**
 * Pooled structure-of-arrays particle simulation. [step] and [draw] never allocate; storage is
 * created only when cards are registered / unregistered or change width or pixel size.
 */
internal class PrecipitationSimulation(private val registry: WeatherCardBoundsRegistry) {
    var isActive = true
        private set

    /** Rain or snow is in the air. Not so while only the last snow on a card melts. */
    var isFalling = false
        private set

    private val rng = FastRandom(0x5EED1E55)
    private val cards = ArrayList<CardPhysics>()

    /** The first [visibleCount] of these are the cards on screen, the only ones that can hide a drop. */
    private var visibleCards = arrayOfNulls<CardPhysics>(16)
    private var visibleCount = 0
    private var syncedVersion = -1

    private var lastNanos = 0L
    private var w = 0f
    private var h = 0f
    private var px = 2f
    private var density = REFERENCE_DENSITY
    private var unit = 1f
    private var wind = 0f

    // Which way rain and snow fall, see [FallLean]
    private var rainLeanX = 0f
    private var rainLeanY = 1f
    private var snowLeanX = 0f
    private var snowLeanY = 1f

    // How much of the fall comes out of the picture, see [DropTilt], what is left of it along the
    // picture, and who is told of what reaches the glass
    private var towards = 0f
    private var along = 1f
    private var hits: GlassHits? = null
    private var collidableCards = 0

    // Rain: (x, y) is the streak head. Speed, length and slope (dx/dy, the wind's part) are those of
    // upright rain; what the lean makes of them is worked out as they are used.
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

    /** How far behind the glass a drop is: 1 at the back of the picture, 0 on the glass. */
    private val rainZ = FloatArray(RAIN_CAPACITY)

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
    private val flakeZ = FloatArray(FLAKE_CAPACITY)
    private var flakeVisibility = 0f

    fun wake() {
        if (!isActive) lastNanos = 0L
        isActive = true
    }

    fun step(
        frameNanos: Long,
        precip: Float,
        isSnow: Boolean,
        windSpeed: Float,
        /** Where the page on the right begins, as a fraction of the width; 1 and more with one page. */
        rightPageFrom: Float,
        /** Whether it snows in the weather of the page on the left, and of the one on the right. */
        snowsOnLeft: Boolean,
        snowsOnRight: Boolean,
        viewportW: Float,
        viewportH: Float,
        pixelSizePx: Float,
        density: Float,
        rootX: Float,
        rootY: Float,
        rainLeanX: Float = 0f,
        rainLeanY: Float = 1f,
        snowLeanX: Float = 0f,
        snowLeanY: Float = 1f,
        towards: Float = 0f,
        hits: GlassHits? = null
    ) {
        if (viewportW < 2f || viewportH < 2f) return
        w = viewportW
        h = viewportH
        px = pixelSizePx
        this.density = density
        unit = density / REFERENCE_DENSITY
        wind = windSpeed
        this.rainLeanX = rainLeanX
        this.rainLeanY = rainLeanY
        this.snowLeanX = snowLeanX
        this.snowLeanY = snowLeanY
        this.towards = towards
        along = DropTilt.foreshortening(towards)
        this.hits = hits
        syncCards(rootX, rootY, rightPageFrom * viewportW, snowsOnLeft, snowsOnRight)

        // Tick 0 is the pre-loop composition draw. A repeated tick is a redraw of the same frame.
        if (frameNanos == 0L || frameNanos == lastNanos) return
        val dt = if (lastNanos == 0L) {
            1f / 60f
        } else {
            ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, MAX_STEP_SECONDS)
        }
        lastNanos = frameNanos

        val raining = precip > SkyDirector.PRECIP_SEEN && !isSnow
        val snowing = precip > SkyDirector.PRECIP_SEEN && isSnow

        var busy = raining || snowing
        busy = stepRain(dt, raining, precip) or busy
        busy = stepFlakes(dt, snowing, precip) or busy
        isFalling = busy
        busy = stepSplashes(dt) or busy
        for (i in 0 until cards.size) {
            val card = cards[i]
            if (card.bounds.collidesWithWeather) {
                busy = card.stepSnow(dt, snowing, raining, density, px) or busy
            }
        }
        isActive = busy
    }

    fun draw(out: PixelQuadBatch) {
        if (w < 2f) return
        for (i in 0 until cards.size) {
            val card = cards[i]
            if (!card.visible || !card.bounds.collidesWithWeather) continue
            card.drawSnow(out, px)
        }
        drawRain(out)
        drawSplashes(out)
        drawFlakes(out)
    }

    // ----------------------------------------------------------------------------------- Cards

    private fun syncCards(rootX: Float, rootY: Float, rightPageX: Float, snowsOnLeft: Boolean, snowsOnRight: Boolean) {
        if (syncedVersion != registry.structureVersion) {
            syncedVersion = registry.structureVersion
            // Splashes know their card by its index. Cards of other pages come and go during a
            // swipe, which must not take away the splashes on those that stay.
            var kept = 0
            for (i in 0 until cards.size) {
                val isKept = registry.cards.values.any { it === cards[i].bounds }
                moveSplashes(from = i, to = if (isKept) kept++ else -1)
            }
            cards.removeAll { card -> registry.cards.values.none { it === card.bounds } }
            for (bounds in registry.cards.values) {
                if (cards.none { it.bounds === bounds }) {
                    cards.add(CardPhysics(bounds, seed = (rng.next() * 100_000f).toInt()))
                }
            }
        }
        collidableCards = 0
        visibleCount = 0
        if (visibleCards.size < cards.size) visibleCards = arrayOfNulls(cards.size + 8)
        for (i in 0 until cards.size) {
            val card = cards[i]
            card.updateFrame(rootX, rootY, w, h, px, density)
            card.isInSnow = if (card.centerX >= rightPageX) snowsOnRight else snowsOnLeft
            if (card.bounds.collidesWithWeather && card.topVisible) collidableCards++
            if (card.visible) visibleCards[visibleCount++] = card
        }
    }

    /** [to] is never above [from] and indices are moved in order, so none is moved twice. */
    private fun moveSplashes(from: Int, to: Int) {
        if (from == to) return
        for (s in 0 until SPLASH_CAPACITY) {
            if (splashLife[s] <= 0f || splashCard[s] != from) continue
            if (to < 0) splashLife[s] = 0f else splashCard[s] = to
        }
    }

    /**
     * Most foreground particles collide with the top opted-in card; a smaller background fraction
     * passes behind it so precipitation stays visible in the gaps below.
     */
    private fun pickSkip(): Int {
        if (collidableCards <= 0) return 0
        val r = rng.next()
        if (collidableCards == 1) return if (r < 0.70f) 0 else 1
        val skip = if (r < 0.58f) 0 else if (r < 0.88f) 1 else 2
        return min(skip, collidableCards - 1)
    }

    private fun occluded(x: Float, y: Float): Boolean {
        for (i in 0 until visibleCount) if (visibleCards[i]!!.contains(x, y)) return true
        return false
    }

    // ------------------------------------------------------------------------------------ Rain

    private fun stepRain(dt: Float, raining: Boolean, precip: Float): Boolean {
        // Same leftward slant as the far rain in WEATHER_SKY_AGSL so both depths agree on wind.
        val slant = SkyFlow.rainSlant(wind)
        val spread = slant * h
        // Leaning, drops come in over two edges and leave by the others, so none is ever beside the screen
        val target = if (raining) {
            ((40f + 70f * precip) * (if (rainLeanX == 0f) 1f + spread / w else 1f)).toInt().coerceAtMost(RAIN_CAPACITY)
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

            if (towards > 0f) {
                // The picture is as deep as it is high: a drop is as long on its way out of it
                rainZ[i] -= rainVy[i] * towards * dt / h
                if (rainZ[i] <= 0f) {
                    if (rainStopY[i].isNaN() && isOnScreen(rainX[i], rainY[i])) hits?.rain(rainX[i], rainY[i])
                    if (i < target) spawnRain(i, slant, spread) else rainLive[i] = false
                    continue
                }
            }

            val prevY = rainY[i]
            val dy = rainVy[i] * rainLeanY * along * dt
            val slope = rainSlopeNow(i)
            val nextY = prevY + dy
            if (rainStopY[i].isNaN()) {
                val hit = findRainHit(i, prevY, nextY)
                if (hit >= 0) {
                    val card = cards[hit]
                    val hitX = rainX[i] + (card.top - prevY) * slope
                    rainStopY[i] = card.top
                    spawnSplash(hit, hitX - card.left)
                }
            }
            rainX[i] += dy * slope
            rainY[i] = nextY

            // After a hit the head is held at the card top while the tail drains into it.
            val stop = if (rainStopY[i].isNaN()) h else rainStopY[i]
            val height = streakHeight(i)
            if (nextY - height > stop || isPastSide(rainX[i] - height * slope, slope)) {
                if (i < target) spawnRain(i, slant, spread) else rainLive[i] = false
            }
        }
        return any
    }

    /**
     * How high a streak stands in the picture. Seen from the front it is all its length; seen ever
     * more end on, as it comes towards the glass, less of it, down to the one cell of a point.
     */
    private fun streakHeight(i: Int): Float =
        if (towards > 0f) max(rainLen[i] * rainLeanY * along, px * 1.001f) else rainLen[i] * rainLeanY

    /** What comes nearer is brighter. Upright it is as bright as it ever was. */
    private fun rainAlphaNow(i: Int): Float = rainAlpha[i] * (1f - FAR_DIMMER * towards * rainZ[i])

    private fun isOnScreen(x: Float, y: Float): Boolean = x >= 0f && x < w && y >= 0f && y < h

    /**
     * How deep in the picture something in slot [i] starts when it comes in over an edge: anywhere,
     * and the same for a slot every time, so that upright rain is what it was to the last number.
     */
    private fun depthOfSlot(i: Int): Float {
        val z = i * 0.618034f
        return 0.04f + 0.96f * (z - floor(z))
    }

    /**
     * With the screen towards the ground, rain also comes in through the back of the picture, as
     * often as it crosses that and not the edges. True if this drop did, and is now somewhere on it.
     */
    private fun entersFromBehind(): Boolean = towards > 0f && rng.next() * (towards + along) < towards

    /** dx/dy of a drop right now: gravity where the phone leans, and the wind on top of it. */
    private fun rainSlopeNow(i: Int): Float = (rainLeanX + rainSlope[i]) / rainLeanY

    /** True if the end of a leaning streak at [tailX] has left the screen on the side it falls to. */
    private fun isPastSide(tailX: Float, slope: Float): Boolean =
        rainLeanX != 0f && (if (slope < 0f) tailX < 0f else tailX > w)

    /**
     * Where a drop comes in when the phone leans: anywhere along the top or the side the rain comes
     * from, as often as rain crosses each. From the top alone it would leave a corner dry.
     */
    private fun enterLeaning(i: Int, slant: Float) {
        val across = rainLeanX - slant
        val throughSide = h * abs(across)
        val throughBoth = throughSide + w * rainLeanY
        if (rng.next() * throughBoth < throughSide) {
            rainX[i] = if (across < 0f) w else 0f
            rainY[i] = rng.next() * h
        } else {
            rainX[i] = rng.next() * w
        }
        // Its way through the screen is shorter, and so is the pause: as much rain as upright
        rainWait[i] *= w / throughBoth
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
        rainZ[i] = depthOfSlot(i)
        if (rainLeanX != 0f) enterLeaning(i, slant)
        if (entersFromBehind()) {
            rainX[i] = rng.next() * w
            rainY[i] = rng.next() * h
            rainZ[i] = 1f
        }
    }

    /** Index of the first collidable card whose top edge the head crosses this step, or -1. */
    private fun findRainHit(i: Int, prevY: Float, nextY: Float): Int {
        var hit = -1
        var hitTop = Float.MAX_VALUE
        for (c in 0 until cards.size) {
            val card = cards[c]
            val top = card.top
            if (!card.bounds.collidesWithWeather || !card.topVisible || top <= prevY || top > nextY || top >= hitTop) continue
            if (!card.canLandAt(rainX[i] + (top - prevY) * rainSlopeNow(i))) continue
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
            val slope = rainSlopeNow(i)
            val height = streakHeight(i)
            if (abs(slope) <= 1f) drawSteepStreak(out, i, slope, height) else drawShallowStreak(out, i, slope, height)
        }
    }

    private fun drawSteepStreak(out: PixelQuadBatch, i: Int, slope: Float, len: Float) {
        val headY = rainY[i]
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
                val x = rainX[i] + (y - headY) * slope
                if (x >= 0f && x < w && !occluded(x, y)) col = floor(x / px).toInt()
            }
            if (col != runCol || row - runStart >= RAIN_MAX_RUN_CELLS) {
                if (runCol != Int.MIN_VALUE) {
                    val mid = (runStart + row) * 0.5f * px
                    val t = (1f - (headY - mid) / len).coerceIn(0f, 1f)
                    out.quad(
                        runCol * px, runStart * px, (runCol + 1) * px, row * px,
                        argb(RAIN_RGB, rainAlphaNow(i) * (0.12f + 0.88f * t * sqrt(t)))
                    )
                }
                runStart = row
                runCol = col
            }
        }
    }

    /** The same for a streak that is wider than it is high: column by column, so that it has no gaps. */
    private fun drawShallowStreak(out: PixelQuadBatch, i: Int, slope: Float, height: Float) {
        val headX = rainX[i]
        val stopY = if (rainStopY[i].isNaN()) h else min(rainStopY[i], h)
        val tailX = headX - height * slope
        val firstCol = max(floor(min(headX, tailX) / px).toInt(), 0)
        val lastCol = min(floor(max(headX, tailX) / px).toInt(), floor(w / px).toInt())

        var runStart = firstCol
        var runRow = Int.MIN_VALUE
        for (col in firstCol..lastCol + 1) {
            var row = Int.MIN_VALUE
            if (col <= lastCol) {
                val x = (col + 0.5f) * px
                val y = rainY[i] + (x - headX) / slope
                if (x < w && y >= 0f && y < stopY && !occluded(x, y)) row = floor(y / px).toInt()
            }
            if (row != runRow || col - runStart >= RAIN_MAX_RUN_CELLS) {
                if (runRow != Int.MIN_VALUE) {
                    val mid = (runStart + col) * 0.5f * px
                    val t = (1f - (headX - mid) / (headX - tailX)).coerceIn(0f, 1f)
                    out.quad(
                        runStart * px, runRow * px, col * px, (runRow + 1) * px,
                        argb(RAIN_RGB, rainAlphaNow(i) * (0.12f + 0.88f * t * sqrt(t)))
                    )
                }
                runStart = col
                runRow = row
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
        val g = SPLASH_GRAVITY * unit * rainLeanY
        val gx = SPLASH_GRAVITY * unit * rainLeanX
        for (s in 0 until SPLASH_CAPACITY) {
            if (splashLife[s] <= 0f) continue
            splashAge[s] += dt
            splashX[s] += splashVx[s] * dt + 0.5f * gx * dt * dt
            splashVx[s] += gx * dt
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
            if (towards > 0f) {
                flakeZ[i] -= flakeVy[i] * towards * dt / h
                if (flakeZ[i] <= 0f) {
                    if (isOnScreen(flakeX[i], flakeY[i])) hits?.snow(flakeX[i], flakeY[i], flakeTier[i] * 0.5f)
                    if (i < target) spawnFlake(i) else flakeLive[i] = false
                    continue
                }
            }
            val nextY = prevY + flakeVy[i] * (1f - 0.16f * sway * sway) * snowLeanY * along * dt
            flakeY[i] = nextY
            // The wind blows and gravity pulls it across; flutter fades as that turns into its way
            flakeX[i] += (drift * (0.55f + 0.25f * flakeTier[i]) + flakeSway[i] * sway * snowLeanY + flakeVy[i] * snowLeanX * along) * dt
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
        // Slow, so that a flake makes less than one wide arc on its way down: faster, snow seems to dance
        flakeFreq[i] = rng.range(0.40f, 1.0f)
        flakeSway[i] = rng.range(8f, 20f) * density
        flakeAlpha[i] = (if (tier == 0) 0.46f else if (tier == 1) 0.70f else 0.90f) *
            rng.range(0.85f, 1.10f)
        flakeSkip[i] = pickSkip()
        flakeZ[i] = depthOfSlot(i)
        if (entersFromBehind()) {
            flakeY[i] = rng.next() * h
            flakeZ[i] = 1f
        }
    }

    private fun landFlake(i: Int, prevY: Float, nextY: Float): Boolean {
        val x = flakeX[i]
        for (c in 0 until cards.size) {
            val card = cards[c]
            if (!card.bounds.collidesWithWeather || !card.isInSnow || !card.topVisible || prevY >= card.top || !card.canLandAt(x)) continue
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
            val color = argb(FLAKE_RGB, flakeAlpha[i] * flakeVisibility * (1f - FAR_DIMMER * towards * flakeZ[i]))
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
 * Occlusion geometry and (for opted-in cards) snow heightfield belonging to one card. Snow is
 * stored card-local and drawn on the card's own cell grid (the one CARD_GLASS_OVERLAY_AGSL uses),
 * so it stays glued to the card during scroll instead of shimmering against a screen-space grid.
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

    val centerX: Float get() = left + width * 0.5f

    /**
     * It snows in the weather of the page this card is on. During a swipe that is not the same as
     * snow falling right now: the cap of a card that leaves stays as it is, and no snow settles on
     * the card of a dry city that comes in while the last flakes of the other still fall.
     */
    var isInSnow = false

    /** Past the left or right edge of the screen. */
    private var isBeside = false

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
        isBeside = left >= viewW || left + width <= 0f
        if (bounds.collidesWithWeather && width > 8f && (abs(width - binsForWidth) > 0.5f || px != binsForPx)) {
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
        if (isBeside) {
            // On another city's page. Its snow starts to settle as the page comes into view
            if (hasSnow) snow.fill(0f)
            hasSnow = false
            wasSnowing = false
            return false
        }
        val settles = snowing && isInSnow
        if (settles && !wasSnowing) seedLeft = SNOW_SEED_SECONDS
        wasSnowing = settles
        if (!settles && !hasSnow) return false

        val n = snow.size
        var peak = 0f
        if (settles) {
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
        } else if (!isInSnow) {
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
}
