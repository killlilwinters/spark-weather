package com.sparkweather.core.shaders

import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.core.model.WeatherSceneState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.ceil
import kotlin.math.min
import kotlin.random.Random

/**
 * The living skies of the city list: each card is a window onto the top of that city's own sky, drawn by
 * the same shader as the main screen's and just as alive, with its clouds, stars, rain and lightning.
 *
 * All cards in view have together fewer cells than the one sky of the main screen, which stands
 * still meanwhile, so the list costs no more than that does. They share the compiled shaders and
 * one clock. At rest they are painted in one frame per tick, like the big sky; while something
 * moves they take turns, so that no frame has to paint them all.
 */
@Stable
class CitySkies internal constructor(private val graphics: GraphicsContext) : RememberObserver {
    private val skies = LinkedHashMap<String, CitySky>()
    internal val programs = SkyPrograms(::asCardSky)
    internal val upscale = android.graphics.RuntimeShader(NEAREST_UPSCALE_AGSL)

    /** Seconds the skies have been seen for. Stands still while they are not. */
    internal var time = 0f
        private set
    private val turns = ArrayList<CitySky>()
    private var isTouched = false
    private var touchedAtMs = Long.MIN_VALUE / 2

    /** A finger is on the list, or has left it: what it sets in motion runs on for a while. */
    fun onTouch(isDown: Boolean) {
        isTouched = isDown
        touchedAtMs = SystemClock.uptimeMillis()
    }

    private fun isAfterTouch(): Boolean = isTouched || SystemClock.uptimeMillis() - touchedAtMs < TOUCH_LASTS_MS

    internal fun of(id: String): CitySky = skies.getOrPut(id) { CitySky(id, programs, graphics) }

    internal fun leave(sky: CitySky) {
        if (--sky.places > 0) return
        // Its clock and its clouds go on where they were if it is scrolled back in
        sky.release()
        while (skies.size > MOST_KEPT) {
            val oldest = skies.values.firstOrNull { it.places == 0 } ?: return
            skies.remove(oldest.id)
        }
    }

    /** Ticks until cancelled. [isMoving] is asked on every tick, [refreshRate] is the display's. */
    internal suspend fun run(isMoving: () -> Boolean, refreshRate: () -> Float) {
        var startNanos = -1L
        while (true) {
            var began = 0L
            var groups = 1
            fun show(frameNanos: Long, group: Int) {
                time = (frameNanos - startNanos) / 1_000_000_000f
                var i = group
                while (i < turns.size) {
                    turns[i].tick.longValue = frameNanos
                    i += groups
                }
            }
            withFrameNanos { frameNanos ->
                // Carries on from the time it was paused at
                if (startNanos < 0L) startNanos = frameNanos - (time * 1e9).toLong()
                began = frameNanos
                turns.clear()
                skies.values.forEach { if (it.places > 0) turns.add(it) }
                if (isMoving() || isAfterTouch()) groups = min(SkyBands.countFor(refreshRate()), turns.size).coerceAtLeast(1)
                show(frameNanos, group = 0)
            }
            for (group in 1 until groups) withFrameNanos { show(it, group) }
            val spent = if (groups > 1) (System.nanoTime() - began) / 1_000_000L else 0L
            delay((SKY_TICK_MS - spent).coerceAtLeast(0L))
        }
    }

    override fun onRemembered() = Unit
    override fun onAbandoned() = Unit
    override fun onForgotten() = skies.values.forEach { it.release() }

    private companion object {
        /** Skies of cities that are scrolled out or gone are kept up to here. */
        const val MOST_KEPT = 24

        /** Cards that change size, slide back or close up are at rest again by then. */
        const val TOUCH_LASTS_MS = 700L
    }
}

/** The sky of one city, and its picture at one pixel per cell. Two places may show it: a list card and its flying twin. */
internal class CitySky(val id: String, programs: SkyPrograms, private val graphics: GraphicsContext) {
    val tick = mutableLongStateOf(0L)
    var places = 0

    /** 0 to 1, the same for a city every time: how its sky differs from its neighbours' of the same weather. */
    private val chance = Random(id.hashCode()).nextFloat()
    private val holder = WeatherSkyShaderHolder(
        hasLightning = true,
        programs = programs,
        starSeed = id.hashCode(),
        // Only the light of a storm: a bolt would come down through the card's text
        hasBolts = false
    )
    private val director = SkyDirector()
    private val aim = SkyAim()
    private val frame = SkyFrame()
    private var picture: GraphicsLayer? = null
    private var isPainted = false
    private var paintedTick = 0L
    private var paintedEpoch = -1
    private var paintedAt = 0f
    private var paintedPx = 0f
    private var paintedSize = Size.Zero
    private var paintedHeadroom = 0f
    private var paintedIntensity = 0f

    fun DrawScope.draw(scene: WeatherSceneState, time: Float, pixelSizePx: Float, skyHeightPx: Float, isStill: Boolean, hdr: HdrLight) {
        val tickNow = tick.longValue
        val epoch = hdr.layerEpoch
        val isOther = !isPainted || epoch != paintedEpoch || pixelSizePx != paintedPx || size != paintedSize ||
            hdr.headroom != paintedHeadroom || hdr.intensity != paintedIntensity
        val isNextTick = tickNow != paintedTick
        if (isOther || isNextTick || !isNextTick && !director.isAt(scene) && !director.isChanging) {
            // Weather that changes in sight goes through the same stages as on the main screen.
            // Anything else, such as a city that has just come into view, is simply there.
            if (isPainted && isNextTick && !isStill && time - paintedAt < LONGEST_STEP_S) {
                aim.rest(scene, place = this@CitySky)
                director.advance(aim, time)
            } else if (!director.isAt(scene)) {
                director.snapTo(scene, place = this@CitySky)
            }
            paint(time, pixelSizePx, skyHeightPx, isStill, hdr, epoch)
            paintedTick = tickNow
            paintedAt = time
        }
        picture?.let { drawLayer(it) }
    }

    private fun DrawScope.paint(time: Float, pixelSizePx: Float, skyHeightPx: Float, isStill: Boolean, hdr: HdrLight, epoch: Int) {
        if (epoch != paintedEpoch) release()
        val layer = picture ?: graphics.createGraphicsLayer().also { picture = it }
        isPainted = true
        paintedEpoch = epoch
        paintedPx = pixelSizePx
        paintedSize = size
        paintedHeadroom = hdr.headroom
        paintedIntensity = hdr.intensity
        val columns = ceil(size.width / pixelSizePx).toInt().coerceAtLeast(1)
        val rows = ceil(size.height / pixelSizePx).toInt().coerceAtLeast(1)
        frame.copyFrom(director.frame)
        CardSky.fit(frame, chance)
        holder.intensity = hdr.intensity
        holder.prepare(
            gridW = columns.toFloat(),
            gridH = ceil(skyHeightPx / pixelSizePx),
            frame = frame,
            // Each at another time, or every overcast city would have the same clouds
            timeSeconds = chance * CardSky.LARGEST_HEAD_START_S + if (isStill) 0f else time,
            // Everything that falls is as much smaller as the card is than the screen
            pixelSizePx = pixelSizePx * CardSky.FALL_SCALE,
            isStill = isStill,
            headroom = min(hdr.headroom, LightLevel.atIntensity(ownRoom(), hdr.intensity))
        )
        layer.record(this, layoutDirection, IntSize(columns, rows)) { holder.drawPrepared(this) }
    }

    /** A storm further down the list asks the display for more room than the sun of this city should take. */
    private fun ownRoom(): Float = when {
        frame.hasLightning -> LightLevel.STORM_HEADROOM
        frame.discIsSun -> LightLevel.BRIGHT_HEADROOM
        else -> LightLevel.NIGHT_HEADROOM
    }

    fun release() {
        picture?.let(graphics::releaseGraphicsLayer)
        picture = null
        isPainted = false
    }

    private companion object {
        /** After a longer pause the weather is not seen to change: it has. */
        const val LONGEST_STEP_S = 1f
    }
}

/** How the main screen's sky is fitted behind a card. */
internal object CardSky {
    /** The sky is this high, and the card shows its top: the clouds are as large as on the iPhone's cards. */
    val Height = 266.dp

    /** Rain and snow fall this many times smaller and slower than on the whole screen. */
    const val FALL_SCALE = 1.6f

    /** The moon stands between the name and the temperature. */
    const val MOON_X = 0.56f
    const val MOON_Y = 0.17f

    // The sun goes the same way as on the main screen, but along the card's upper edge, which cuts it
    // as on the iPhone. Lower down it would shine through the name or the temperature: a rising or setting
    // sun stands between the two
    private const val ARC_TOP = 0.03f
    private const val EDGE_Y = -0.015f
    private const val ARC_SHARE = 0.3f
    private const val LOW_FROM = 0.2f
    private const val LOW_TO = 0.45f
    private const val LOW_X_SHARE = 0.3f
    private const val LOW_DROP = 0.06f

    /** The hidden lights of two overcast cities are up to this much of the width apart. */
    private const val SPREAD = 0.4f

    /** Minutes of drifting clouds, for cities to be anywhere in. */
    const val LARGEST_HEAD_START_S = 900f

    /** Moves the sun or moon of the main screen's sky to its place in a card. */
    fun fit(frame: SkyFrame, chance: Float = 0.5f) {
        // A sun or moon in sight is where it is, and only its light behind closed clouds is anywhere
        val aside = (chance - 0.5f) * SPREAD * (1f - frame.discShown)
        if (frame.discIsSun) {
            val low = SkyMath.smoothstep(LOW_FROM, LOW_TO, frame.discY)
            frame.discX = SkyMath.mix(frame.discX, 0.5f + (frame.discX - 0.5f) * LOW_X_SHARE, low) + aside
            frame.discY = EDGE_Y + (frame.discY - ARC_TOP) * ARC_SHARE + LOW_DROP * low
        } else {
            frame.discX = MOON_X + aside
            frame.discY = MOON_Y
        }
    }
}

/**
 * The main sky leaves near rain to a simulation of its own. A card has only what its shader draws,
 * so there the far rain is denser and brighter. And a card is wide and low: under a closed sky the
 * hidden light reaches the clouds on all of it, not only one of them in the middle.
 */
internal fun asCardSky(agsl: String): String = agsl
    .replace("float2(46.0, 120.0), 0.14 * uPrecip", "float2(15.0, 62.0), 0.08 + 0.42 * uPrecip")
    .replace("float2(58.0, 148.0), 0.15 * uPrecip", "float2(21.0, 84.0), 0.08 + 0.42 * uPrecip")
    .replace("rFar * 0.15 + rMid * 0.26, 0.0, 0.26", "rFar * 0.38 + rMid * 0.66, 0.0, 0.66")
    // Flakes as large as the letters would cover them
    .replace("(i == 2) ? 0.13 : 0.085", "(i == 2) ? 0.08 : 0.07")
    .replace("exp(-distCel * 3.2)", "exp(-distCel * mix(1.1, 3.2, uDiscShown))")
    .replace("1.0 - distCel * 1.85", "1.0 - distCel * mix(0.75, 1.85, uDiscShown)")
    .replace(AMBIENT, "($AMBIENT + (1.0 - uDiscShown) * 0.26 * (1.0 - d1))")

/**
 * The skies of a list of cities, moving while [isRunning]. They stand still under Reduce Motion.
 * [isMoving] says that something moves over the screen, whose frames must not wait for them.
 */
@Composable
fun rememberCitySkies(isRunning: () -> Boolean, isMoving: () -> Boolean): CitySkies {
    val graphics = LocalGraphicsContext.current
    val skies = remember(graphics) { CitySkies(graphics) }
    val view = LocalView.current
    val isStill = LocalAccessibilityStyle.current.reduceMotion
    val currentRunning by rememberUpdatedState(isRunning)
    val currentMoving by rememberUpdatedState(isMoving)
    LaunchedEffect(skies, isStill) {
        if (isStill) return@LaunchedEffect
        snapshotFlow { currentRunning() }.collectLatest { runs ->
            if (runs) skies.run({ currentMoving() }) { view.display?.refreshRate ?: 60f }
        }
    }
    return skies
}

/** The sky of the city [id] with the weather [scene]. Its ticks redraw this one node and nothing else. */
@Composable
fun CitySkyPicture(skies: CitySkies, id: String, scene: WeatherSceneState, pixelSizePx: Float, modifier: Modifier = Modifier) {
    val sky = remember(skies, id) { skies.of(id) }
    DisposableEffect(sky) {
        sky.places++
        onDispose { skies.leave(sky) }
    }
    val hdr = LocalHdrLight.current
    val isStill = LocalAccessibilityStyle.current.reduceMotion
    val skyHeightPx = with(LocalDensity.current) { CardSky.Height.toPx() }
    val cell = pixelSizePx.coerceAtLeast(2f)
    val effect = remember { UpscaleEffectCache() }
    key(hdr.layerEpoch) {
        Spacer(
            modifier
                .graphicsLayer {
                    renderEffect = effect.getOrCreate(
                        shader = skies.upscale,
                        pixelSizePx = cell,
                        gridW = ceil(size.width / cell).coerceAtLeast(1f),
                        gridH = ceil(size.height / cell).coerceAtLeast(1f)
                    )
                    clip = true
                }
                .drawBehind { with(sky) { draw(scene, skies.time, cell, skyHeightPx, isStill, hdr) } }
        )
    }
}

/** The light in the clouds that comes from everywhere. */
private const val AMBIENT = "mix(0.11, 0.36, isDay * (1.0 - stormFactor * 0.68))"
