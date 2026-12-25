package com.sparkweather.core.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.SystemClock
import java.util.IdentityHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Lightning as glass sees it at one moment: a light, and the channel it comes from. */
internal class StrikeGlint {
    /** 0..1 of the brightest a bolt gets. */
    var level = 0f
    var x = 0.5f
    var y = 0.3f
    var radius = 0.05f

    /** The visible channel as x, y fractions of the sky from top to bottom, or null for a flash in the cloud. */
    var path: FloatArray? = null
}

/** A bolt at the moment its return stroke lights the channel, for whoever lets it be felt. */
class LightningStroke(
    /** 0..1: how much light it gives off; the strongest are 1. */
    val energy: Float,
    /** Makes this strike this one: the same seed, the same thunder. */
    val seed: Long
)

/**
 * What the screen has to say about lightning: whether a bolt may be felt right now, what to do
 * when one strikes, and strikes asked for by hand from Display Lab.
 */
class LightningControl {
    /** Asked each time a bolt strikes. False keeps it silent: in a sheet, the map, the city list, between two cities. */
    var mayBeFelt: () -> Boolean = { false }

    /** Called as the picture with a bolt's return stroke is shown, if it [mayBeFelt]. */
    var onStroke: ((LightningStroke) -> Unit)? = null
    internal var asked: StrikeKind? = null

    /** A bolt as soon as it can be made. Only a sky with lightning in it takes it. */
    fun strikeBolt() { asked = StrikeKind.BOLT }

    /** The same for a flash inside the cloud. */
    fun flashCloud() { asked = StrikeKind.CLOUD_FLASH }
}

/**
 * Lightning in one sky: plans the next strike, has it made on another thread well before it is due,
 * and gives the sky shader its light for each picture. Between strikes it does nothing at all.
 */
internal class SkyLightning {
    private val schedule = StormSchedule()
    private val moment = StrikeMoment()
    val glint = StrikeGlint()

    var control: LightningControl? = null

    /** True while a strike gives off light: the sky is then drawn with [withStrikes]. */
    var isLit = false
        private set

    private class Made(val art: StrikeArt, val bolt: Shader?, val lights: Array<Shader>, val stroke: LightningStroke?)
    private class Pending(val plan: StrikePlan, val gridW: Int, val gridH: Int, val made: Future<Made>)

    private var pending: Pending? = null
    private var current: Made? = null
    private var startedAt = 0f
    private var isStrokeFelt = false

    private var lastTime = Float.NaN
    private var lastUptimeMs = 0L
    private var lastClouds = 0f
    private var cloudSpeed = 0f

    // What each sky program has bound, so that nothing is set twice
    private val bound = IdentityHashMap<RuntimeShader, Array<Shader?>>()

    /**
     * The lightning of the sky [frame] at [time] on its clock, for a picture of [gridW] by [gridH]
     * cells. [clouds] is [SkyFlow.clouds], from which the clouds at the moment of the next strike
     * are known ahead.
     */
    fun advance(time: Float, frame: SkyFrame, gridW: Int, gridH: Int, clouds: Float, isStill: Boolean) {
        val nowMs = SystemClock.uptimeMillis()
        // The first picture, the clock went back, or the sky stood still behind a sheet: whatever
        // was going on is over, and the next strike waits its time anew
        val isFresh = lastTime.isNaN() || time < lastTime || nowMs - lastUptimeMs > LONGEST_PAUSE_MS
        if (!isFresh && time > lastTime) cloudSpeed = (clouds - lastClouds) / (time - lastTime)
        lastTime = time
        lastUptimeMs = nowMs
        lastClouds = clouds
        if (isStill || isFresh) {
            drop()
            if (isStill) return
        }

        current?.let { strike ->
            val since = time - startedAt
            if (since >= strike.art.plan.timeline.length) {
                current = null
                moment.clear()
            } else {
                strike.art.plan.timeline.at(since, moment)
            }
        }

        if (!frame.hasLightning) {
            // None begins during a change of weather; one that has begun is let finish
            pending?.made?.cancel(false)
            pending = null
            control?.asked = null
        } else if (gridW > 0 && gridH > 0) {
            val asked = control?.asked
            if (asked != null && current == null) {
                control?.asked = null
                pending?.made?.cancel(false)
                pending = make(schedule.plan(asked, time), time, frame, gridW, gridH, clouds)
            }
            var next = pending
            if (next == null || next.gridW != gridW || next.gridH != gridH) {
                next?.made?.cancel(false)
                val plan = next?.plan ?: schedule.next(current?.let { startedAt + it.art.plan.timeline.length } ?: time)
                next = make(plan, time, frame, gridW, gridH, clouds)
                pending = next
            }
            if (current == null && time >= next.plan.startsAt && next.made.isDone) {
                pending = null
                val made = runCatching { next.made.get() }.getOrNull()
                if (made != null) {
                    current = made
                    startedAt = time
                    isStrokeFelt = false
                    made.art.plan.timeline.at(0f, moment)
                }
            }
        }

        val strike = current
        isLit = strike != null
        if (strike == null) {
            glint.level = 0f
            glint.path = null
        } else {
            val art = strike.art
            val isBolt = art.bolt != null
            glint.level = if (isBolt) maxOf(moment.first, moment.again) else FLASH_GLINT * art.plan.energy * moment.light
            glint.x = art.glintX
            glint.y = art.glintY
            glint.radius = art.glintRadius
            glint.path = art.path
        }
    }

    /** Sets the light of the moment on a sky made [withStrikes]. */
    fun applyTo(shader: RuntimeShader) {
        val strike = current
        shader.setFloatUniform("uStrike", moment.light, moment.first, moment.again, moment.leader)
        shader.setFloatUniform(
            "uStrikeMore",
            moment.leaderLight,
            if (strike?.bolt != null) 1f else 0f,
            (strike?.art?.columns ?: 1).toFloat(),
            (strike?.art?.rows ?: 1).toFloat()
        )
        shader.setFloatUniform(
            "uStrikeGrow",
            moment.tipSpan,
            moment.front,
            // Once the stroke is there, and in a flash without a channel, the light is everywhere
            if (strike?.bolt != null && moment.first <= 0f) strike.art.leaderDepth(moment.leader) else EVERYWHERE,
            0f
        )
        val light = strike?.lights?.get(moment.pulse.coerceAtMost(strike.lights.lastIndex)) ?: nothing
        val bolt = strike?.bolt ?: nothing
        val has = bound.getOrPut(shader) { arrayOfNulls(2) }
        if (has[0] !== light) {
            has[0] = light
            // Buffers, not pictures: raw values
            shader.setInputBuffer("uStrikeLight", light as BitmapShader)
        }
        if (has[1] !== bolt) {
            has[1] = bolt
            shader.setInputBuffer("uBoltCells", bolt as BitmapShader)
        }
    }

    /** The picture last [advance]d to is on the screen. This is when a bolt is felt. */
    fun shown() {
        val strike = current ?: return
        if (isStrokeFelt || strike.bolt == null || moment.first <= 0f) return
        isStrokeFelt = true
        val control = control ?: return
        val stroke = strike.stroke ?: return
        if (control.mayBeFelt()) control.onStroke?.invoke(stroke)
    }

    private fun drop() {
        pending?.made?.cancel(false)
        pending = null
        current = null
        moment.clear()
        isLit = false
        glint.level = 0f
        glint.path = null
    }

    private fun make(plan: StrikePlan, time: Float, frame: SkyFrame, gridW: Int, gridH: Int, clouds: Float): Pending {
        // The clouds as they will be when it is at its brightest
        val ahead = (plan.startsAt - time).coerceAtLeast(0f) + plan.timeline.strokeAt
        val field = CloudField(
            aspect = gridW / gridH.toFloat(),
            flow = clouds + cloudSpeed * ahead,
            cover = frame.cloudCover,
            discX = frame.discX,
            discY = frame.discY,
            discLight = frame.discLight,
            storm = frame.storm
        )
        val haze = (HAZE_DRY + (1f - HAZE_DRY) * frame.precip).coerceIn(0f, 1f)
        return Pending(plan, gridW, gridH, worker.submit<Made> {
            val art = StrikeArt.make(plan, gridW, gridH, field, haze)
            val bolt = art.bolt?.let { buffer(it, gridW, gridH, isSmooth = false) }
            val stroke = if (bolt == null) null else LightningStroke(plan.energy, plan.seed)
            Made(art, bolt, Array(art.lights.size) { buffer(art.lights[it], art.columns, art.rows, isSmooth = true) }, stroke)
        })
    }

    private companion object {
        /** A pause longer than this in real time, and a strike that was going on is not taken up again. */
        const val LONGEST_PAUSE_MS = 400L

        /** A flash in the cloud is spread out and dim: this much of a bolt's glint on glass, at its strongest. */
        const val FLASH_GLINT = 0.3f

        /** Further down than any sky goes, for the reach of the leader's light. */
        const val EVERYWHERE = 4f

        /** Dry air glows this much of what rain does around a channel. */
        const val HAZE_DRY = 0.3f

        /** One thread for every sky: strikes are rare, and are made one at a time. */
        val worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "sky-lightning").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 2
            }
        }

        val nothing: Shader by lazy { buffer(intArrayOf(0xFF shl 24), 1, 1, isSmooth = false) }

        /** [argb] as a texture the shader reads values from. Uploaded now, not in the frame that first draws it. */
        fun buffer(argb: IntArray, width: Int, height: Int, isSmooth: Boolean): Shader {
            val bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
            bitmap.prepareToDraw()
            return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = if (isSmooth) BitmapShader.FILTER_MODE_LINEAR else BitmapShader.FILTER_MODE_NEAREST
            }
        }
    }
}
