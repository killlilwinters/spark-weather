package com.sparkweather.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.HardwareBufferRenderer
import android.graphics.RecordingCanvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Half
import android.view.FrameMetrics
import android.view.PixelCopy
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.model.MapRamps
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.shaders.HDR_MIN_SDK
import com.sparkweather.core.shaders.MapEffects
import com.sparkweather.core.shaders.MapFieldSlice
import com.sparkweather.core.shaders.MapFlash
import com.sparkweather.core.shaders.MapGround
import com.sparkweather.core.shaders.MapPalette
import com.sparkweather.core.shaders.WeatherMapShader
import com.sparkweather.core.shaders.WeatherSkyShaderHolder
import com.sparkweather.core.shaders.hdrAwareShader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.pow

/**
 * Reports what HDR does on a real display, with the HDR setting on and off: the headroom, how many
 * pixels of the window are brighter than white, frame times and battery temperature. About 80 s.
 *
 *     ./gradlew :app:installDebug :app:installDebugAndroidTest
 *     adb shell am instrument -w com.sparkweather.app.test/com.sparkweather.app.HdrCheck
 *
 * With `-e brief true` it only reports what the display and the renderer can do.
 *
 * It first draws the sky off screen with Android's own renderer, into a half-float buffer. That shows
 * whether light above white gets through the layers and effects, even on a display without HDR.
 *
 * Leave the screen on, unlocked and at medium brightness: at full brightness there is no headroom.
 * Cities under cloud have no light to show, and are only listed.
 */
class HdrCheck : Instrumentation() {
    private var isBrief = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        isBrief = arguments?.getString("brief") == "true"
        start()
    }

    override fun onStart() {
        super.onStart()
        val prefs = PreferencesRepository(targetContext.applicationContext)
        val before = runBlocking { prefs.preferences.first() }.hdrEnabled
        try {
            for (city in listOf("tokyo_jp", "reykjavik_is", "kyiv_ua", "my_location")) {
                val activity = open(city)
                if (city == "tokyo_jp") describe(activity)
                if (isBrief) break
                say("\n$city")
                for (isOn in listOf(true, false)) {
                    runBlocking { prefs.setHdrEnabled(isOn) }
                    SystemClock.sleep(SETTLE_MS)
                    measure(activity, if (isOn) "HDR on " else "HDR off")
                }
            }
        } finally {
            runBlocking { prefs.setHdrEnabled(before) }
        }
        finish(Activity.RESULT_OK, Bundle())
    }

    private fun open(city: String): Activity = startActivitySync(
        Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(MainActivity.EXTRA_LOCATION_ID, city)
    )

    private fun describe(activity: Activity) {
        say("${Build.MANUFACTURER} ${Build.MODEL}, API ${Build.VERSION.SDK_INT}, supported by the app: ${isHdrLightSupported(activity)}")
        val display = activity.display ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            say("display reports its HDR/SDR ratio: ${display.isHdrSdrRatioAvailable}, now ${display.hdrSdrRatio}")
        }
        if (Build.VERSION.SDK_INT >= HDR_MIN_SDK) {
            say("Android's renderer, headroom 1: ${renderOffScreen(activity, 1f, isLayered = false)}")
            say("Android's renderer, headroom 2: ${renderOffScreen(activity, 2f, isLayered = false)}")
            say("   the same in layers not made for HDR: ${renderOffScreen(activity, 2f, isLayered = true)}")
            say("lightning on the map, headroom 1: ${renderMapFlash(activity, 1f)}")
            say("lightning on the map, headroom 2: ${renderMapFlash(activity, 2f)}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) say("highest ratio: ${display.highestHdrSdrRatio}")
        say("wide colour gamut: ${activity.resources.configuration.isScreenWideColorGamut}")
    }

    private fun measure(activity: Activity, label: String) {
        val window = activity.window
        val isHdr = window.colorMode == ActivityInfo.COLOR_MODE_HDR
        val asked = if (Build.VERSION.SDK_INT >= HDR_MIN_SDK) window.desiredHdrHeadroom else 0f
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) activity.display?.hdrSdrRatio else null
        say("  $label window in HDR: $isHdr, asked for $asked, granted $granted")
        say("          ${pixels(window)}")
        say("          ${frames(window)}, battery ${temperature()} °C")
    }

    /**
     * A clear night along the way it takes on screen: low resolution layer, upscaling effect, scene
     * layer, and an effect that reads the scene as glass does.
     *
     * This renderer always makes 8-bit layers, which clip light at white: [isLayered] shows that, and
     * why HdrLight.layerEpoch exists. Otherwise nodes are taller than any texture, and Android then
     * draws effects in the half-float format of the target, as an HDR window's layers are.
     */
    @RequiresApi(HDR_MIN_SDK)
    private fun renderOffScreen(activity: Activity, headroom: Float, isLayered: Boolean): String {
        val width = 1080
        val height = 2160
        val holder = WeatherSkyShaderHolder()
        fun node(name: String, w: Int, h: Int, effect: RenderEffect?, draw: (RecordingCanvas) -> Unit) = RenderNode(name).apply {
            setPosition(0, 0, w, if (isLayered) h else OVER_TEXTURE_SIZE)
            setUseCompositingLayer(isLayered, null)
            setRenderEffect(effect)
            draw(beginRecording())
            endRecording()
        }
        val sky = node("sky", width / 2, height / 2, null) { canvas ->
            CanvasDrawScope().draw(
                Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width / 2f, height / 2f)
            ) {
                holder.drawLowRes(
                    this, width / 2f, height / 2f, WeatherCondition.CLEAR_NIGHT.toSceneState(moonPhase = 0.5f),
                    timeSeconds = 3f, transitionProgress = 1f, headroom = headroom
                )
            }
        }
        holder.upscaleShader.setFloatUniform("uPixelSize", 2f)
        holder.upscaleShader.setFloatUniform("uGridSize", width / 2f, height / 2f)
        val upscaled = node("upscaled", width, height, RenderEffect.createRuntimeShaderEffect(holder.upscaleShader, "uLowRes")) {
            it.drawRenderNode(sky)
        }
        val scene = node("scene", width, height, null) { it.drawRenderNode(upscaled) }
        val glass = hdrAwareShader("uniform shader uScene; half4 main(float2 p) { return uScene.eval(p); }")
        val root = node("glass", width, height, RenderEffect.createRuntimeShaderEffect(glass, "uScene")) { it.drawRenderNode(scene) }

        return brightnessOf(activity, root, width, height)
    }

    /**
     * One flash at its brightest in heavy rain, drawn by the weather map's own shader. Without
     * headroom nothing of it may be above white; with it, only its middle is.
     */
    @RequiresApi(HDR_MIN_SDK)
    private fun renderMapFlash(activity: Activity, headroom: Float): String {
        val cells = 64
        val cellPx = 4f
        val shader = WeatherMapShader()
        val plate = Bitmap.createBitmap(IntArray(cells * cells) { MapGround.LAND.plateColor }, cells, cells, Bitmap.Config.ARGB_8888)
        // 8 mm an hour everywhere, none of it snow
        val position = (MapRamps.rainMm.position(8f) * 255f + 0.5f).toInt()
        val rain = Bitmap.createBitmap(IntArray(4) { (0xFF shl 24) or (position shl 16) or 0xFF }, 2, 2, Bitmap.Config.ARGB_8888)
        val steps = MapRamps.rainMm.steps(15) + MapRamps.snowMm.steps(15)
        val palette = MapPalette(Bitmap.createBitmap(steps, 15, 2, Bitmap.Config.ARGB_8888))
        val effects = MapEffects().apply {
            addFlash(cells / 2f, cells / 2f, 14f, 1f)
            flashPeak = MapFlash.peakGain(headroom)
        }
        val side = (cells * cellPx).toInt()
        val root = RenderNode("map").apply {
            setPosition(0, 0, side, OVER_TEXTURE_SIZE)
            val canvas = beginRecording()
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(side.toFloat(), side.toFloat())) {
                with(shader) {
                    drawMap(
                        plate, Offset.Zero, cellPx,
                        MapFieldSlice(rain, rain, 0f, Offset(1f, 1f), 0f, hasSnow = false, coverScale = MapRamps.rainMm.values.size - 1f),
                        palette, effects = effects
                    )
                }
            }
            endRecording()
        }
        return brightnessOf(activity, root, side, side)
    }

    /** Draws [root] into a half-float buffer, which keeps what is above white. */
    @RequiresApi(HDR_MIN_SDK)
    private fun brightnessOf(activity: Activity, root: RenderNode, width: Int, height: Int): String {
        val target = HardwareBuffer.create(
            width, height, HardwareBuffer.RGBA_FP16, 1,
            HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
        )
        val space = ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB)
        val done = CountDownLatch(1)
        HardwareBufferRenderer(target).use { renderer ->
            renderer.setContentRoot(root)
            renderer.obtainRenderRequest().setColorSpace(space).draw(activity.mainExecutor) { result ->
                result.fence.awaitForever()
                done.countDown()
            }
            if (!done.await(5, TimeUnit.SECONDS)) return "timed out"
        }
        val shared = Bitmap.wrapHardwareBuffer(target, space) ?: return "no buffer"
        return brightness(shared.copy(Bitmap.Config.RGBA_F16, false))
    }

    /** A half-float copy of the window keeps what is above white. */
    private fun pixels(window: Window): String {
        val view = window.decorView
        val copy = Bitmap.createBitmap(
            view.width, view.height, Bitmap.Config.RGBA_F16, true, ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB)
        )
        val done = CountDownLatch(1)
        var result = PixelCopy.ERROR_TIMEOUT
        PixelCopy.request(window, copy, { result = it; done.countDown() }, Handler(targetContext.mainLooper))
        done.await(3, TimeUnit.SECONDS)
        return if (result == PixelCopy.SUCCESS) brightness(copy) else "window could not be copied: $result"
    }

    /** Linear light, 1 = white. */
    private fun brightness(copy: Bitmap): String {
        val raw = ByteBuffer.allocate(copy.byteCount).order(ByteOrder.nativeOrder())
        copy.copyPixelsToBuffer(raw)
        raw.rewind()
        val halves = raw.asShortBuffer()
        var most = 0f
        var above = 0
        val count = copy.width * copy.height
        for (i in 0 until count) {
            val peak = max(max(Half.toFloat(halves[4 * i]), Half.toFloat(halves[4 * i + 1])), Half.toFloat(halves[4 * i + 2]))
            most = max(most, peak)
            if (peak > 1.01f) above++
        }
        val linear = if (most <= 0.04045f) most / 12.92f else ((most + 0.055f) / 1.055f).pow(2.4f)
        return "brightest pixel %.2f x white, %.2f %% of it above white".format(linear, 100f * above / count)
    }

    private fun frames(window: Window): String {
        val total = Collections.synchronizedList(ArrayList<Float>())
        val gpu = Collections.synchronizedList(ArrayList<Float>())
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            total += metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6f
            gpu += metrics.getMetric(FrameMetrics.GPU_DURATION) / 1e6f
        }
        runOnMainSync { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
        SystemClock.sleep(MEASURE_MS)
        runOnMainSync { window.removeOnFrameMetricsAvailableListener(listener) }
        thread.quitSafely()
        fun List<Float>.at(share: Float) = synchronized(this) { sorted().let { it.getOrElse((it.size * share).toInt()) { 0f } } }
        return "%d frames, total %.1f ms (90 %% %.1f), GPU %.1f ms (90 %% %.1f)"
            .format(total.size, total.at(0.5f), total.at(0.9f), gpu.at(0.5f), gpu.at(0.9f))
    }

    private fun temperature(): Float =
        (targetContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f

    private fun say(line: String) = sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, line + "\n") })

    private companion object {
        const val OVER_TEXTURE_SIZE = 40_000
        const val SETTLE_MS = 5000L
        const val MEASURE_MS = 4000L
    }
}
