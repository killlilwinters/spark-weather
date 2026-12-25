package com.sunsetweather.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.ColorSpace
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
import com.sunsetweather.core.data.PreferencesRepository
import com.sunsetweather.core.shaders.HDR_MIN_SDK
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
 *     adb shell am instrument -w com.sunsetweather.app.test/com.sunsetweather.app.HdrCheck
 *
 * Leave the screen on, unlocked and at medium brightness: at full brightness there is no headroom.
 * Cities under cloud have no light to show, and are only listed.
 */
class HdrCheck : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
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

    /** Linear light, 1 = white. A half-float copy keeps what is above it. */
    private fun pixels(window: Window): String {
        val view = window.decorView
        val copy = Bitmap.createBitmap(
            view.width, view.height, Bitmap.Config.RGBA_F16, true, ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB)
        )
        val done = CountDownLatch(1)
        var result = PixelCopy.ERROR_TIMEOUT
        PixelCopy.request(window, copy, { result = it; done.countDown() }, Handler(targetContext.mainLooper))
        done.await(3, TimeUnit.SECONDS)
        if (result != PixelCopy.SUCCESS) return "window could not be copied: $result"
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
        return "brightest pixel %.2f x white, %.2f %% of the window above white".format(linear, 100f * above / count)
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
        const val SETTLE_MS = 5000L
        const val MEASURE_MS = 4000L
    }
}
