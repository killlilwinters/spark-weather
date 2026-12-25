package com.sunsetweather.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sunsetweather.core.model.WeatherSceneState
import com.sunsetweather.core.shaders.HDR_MIN_SDK
import com.sunsetweather.core.shaders.HdrLight
import com.sunsetweather.core.shaders.HeadroomTracker
import com.sunsetweather.core.shaders.LightLevel
import com.sunsetweather.core.shaders.SkyDisc
import com.sunsetweather.core.shaders.nightClarity
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.function.Consumer

/** How long the window stays in HDR mode without light, so passing clouds or a sheet switch nothing. */
private const val LINGER_MS = 4000L

/**
 * Whether this device can show light brighter than white: offer the HDR setting only if it can.
 *
 * It needs Android 15, where the app can ask for a limited headroom. Android 14 reports the
 * headroom but picks it itself, up to five times white, which can make the rest of the screen look
 * grey and, on 8-bit windows, leaves dark skies too few steps.
 */
fun isHdrLightSupported(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < HDR_MIN_SDK) return false
    // Contexts that belong to no display throw here
    val display = runCatching { context.display }.getOrNull() ?: return false
    return hasHdrHeadroom(context, display)
}

@RequiresApi(HDR_MIN_SDK)
private fun hasHdrHeadroom(context: Context, display: Display): Boolean {
    // Without the ratio, Android swaps HDR for a wide-gamut window, which would shift every colour
    if (!display.isHdrSdrRatioAvailable || !context.resources.configuration.isScreenWideColorGamut) return false
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || display.highestHdrSdrRatio > 1.05f
}

/** The headroom that suits [scene], or 1 when nothing in it gives off light. */
internal fun desiredHeadroom(scene: WeatherSceneState): Float {
    val disc = SkyDisc.of(scene)
    val bright = scene.condition.isStorm || disc.isShown && disc.isSun && disc.light > 0f
    val night = disc.isShown && !disc.isSun || nightClarity(scene) > 0.05f
    return when {
        bright -> LightLevel.BRIGHT_HEADROOM
        night -> LightLevel.NIGHT_HEADROOM
        else -> 1f
    }
}

/**
 * Puts the window in HDR while [scene] has light to show, and tells the sky how bright it may be.
 * Off when [isEnabled] is false, behind something opaque ([isCovered]), in the background, in power
 * saver, and wherever [isHdrLightSupported] is false; the sky is then drawn in SDR.
 */
@Composable
internal fun rememberHdrLight(isEnabled: Boolean, scene: WeatherSceneState, isCovered: Boolean): HdrLight {
    val light = remember { HdrLight() }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val isSupported = remember(context) { isHdrLightSupported(context) }
    if (activity == null || !isSupported || Build.VERSION.SDK_INT < HDR_MIN_SDK) return light

    val isSaving = rememberPowerSaver(context)
    val wanted = if (isEnabled && !isSaving && !isCovered) desiredHeadroom(scene) else 1f
    val currentWanted by rememberUpdatedState(wanted)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(activity, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            runHdrWindow(activity, light) { currentWanted }
        }
    }
    return light
}

@Composable
private fun rememberPowerSaver(context: Context): Boolean {
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var isSaving by remember(power) { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                isSaving = power.isPowerSaveMode
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        isSaving = power.isPowerSaveMode
        onDispose { context.unregisterReceiver(receiver) }
    }
    return isSaving
}

/** Runs until cancelled, then leaves the window in SDR. Works only while something changes. */
@RequiresApi(HDR_MIN_SDK)
private suspend fun runHdrWindow(activity: Activity, light: HdrLight, wanted: () -> Float) {
    val window = activity.window
    val display = activity.display ?: return
    val tracker = HeadroomTracker()
    val firstEpoch = light.layerEpoch
    val wake = Channel<Unit>(Channel.CONFLATED)
    val listener = Consumer<Display> { wake.trySend(Unit) }
    var isHdr = false
    var asked = 0f

    fun ask(headroom: Float) {
        if (headroom == asked) return
        asked = headroom
        window.desiredHdrHeadroom = headroom
    }

    fun leave() {
        light.headroom = 1f
        ask(1f)
        if (isHdr) window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        isHdr = false
        tracker.reset()
    }

    display.registerHdrSdrRatioChangedListener(activity.mainExecutor, listener)
    try {
        coroutineScope {
            launch { snapshotFlow(wanted).collect { wake.trySend(Unit) } }
            var last = SystemClock.uptimeMillis()
            while (true) {
                val now = SystemClock.uptimeMillis()
                val desired = wanted()
                val target = if (desired > 1f) {
                    if (!isHdr) window.colorMode = ActivityInfo.COLOR_MODE_HDR
                    isHdr = true
                    ask(desired)
                    tracker.target(display.hdrSdrRatio, desired, now)
                } else {
                    1f
                }
                light.layerEpoch = firstEpoch + tracker.layerEpoch
                light.headroom = HeadroomTracker.ease(light.headroom, target, (now - last).coerceIn(1L, 50L))
                last = now

                val isLit = desired > 1f
                if (light.headroom != target || isLit && tracker.isSettling) {
                    withFrameNanos { }
                    continue
                }
                if (!isLit && isHdr) {
                    // The light has faded: give the room back, and the mode too if it stays dark
                    ask(1f)
                    if (withTimeoutOrNull(LINGER_MS) { wake.receive() } == null) leave()
                } else {
                    wake.receive()
                }
            }
        }
    } finally {
        display.unregisterHdrSdrRatioChangedListener(listener)
        leave()
    }
}
