package com.sparkweather.app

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
import com.sparkweather.core.model.HdrIntensity
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.HDR_MIN_SDK
import com.sparkweather.core.shaders.HdrLight
import com.sparkweather.core.shaders.HeadroomTracker
import com.sparkweather.core.shaders.LightLevel
import com.sparkweather.core.shaders.SkyDisc
import com.sparkweather.core.shaders.nightClarity
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.function.Consumer

/** How long the window stays in HDR mode without light, so passing clouds or a sheet switch nothing. */
private const val LINGER_MS = 4000L

/** How long room for a finger's light is kept after the last touch, so a row of taps is one change. */
internal const val TOUCH_HOLD_MS = 8000L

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

/**
 * How far HDR Intensity goes on this display, from the highest ratio Android reports for it, and not
 * from the one it has right now, which moves with the screen's brightness. Android 15 cannot tell.
 */
internal fun hdrIntensityEnd(context: Context): Float {
    val display = runCatching { context.display }.getOrNull()
    val highest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) display?.highestHdrSdrRatio else null
    return HdrIntensity.end(highest, LightLevel.FAINTEST_HEADROOM)
}

/** The headroom that suits [scene], or 1 when nothing in it gives off light. */
internal fun desiredHeadroom(scene: WeatherSceneState): Float {
    val disc = SkyDisc.of(scene)
    val bright = disc.isShown && disc.isSun && disc.light > 0f
    val night = disc.isShown && !disc.isSun || nightClarity(scene) > 0.05f
    return when {
        scene.condition.isStorm -> LightLevel.STORM_HEADROOM
        bright -> LightLevel.BRIGHT_HEADROOM
        night -> LightLevel.NIGHT_HEADROOM
        else -> 1f
    }
}

/** Whose sky is in sight. Each has layers of its own, and Android drops the textures of the other. */
internal enum class ShownSky { NONE, CITY, LIST }

/** Remembers for [TOUCH_HOLD_MS] that a finger lit up glass. */
internal class TouchHold {
    private var isLit = false
    private var untilMs = Long.MIN_VALUE

    fun update(isLitNow: Boolean, nowMs: Long): Boolean {
        if (isLitNow || isLit) untilMs = nowMs + TOUCH_HOLD_MS
        isLit = isLitNow
        return nowMs < untilMs
    }

    /** Time until [update] will answer something else by itself, or null if it will not. */
    fun leftMs(nowMs: Long): Long? = if (isLit || nowMs >= untilMs) null else untilMs - nowMs
}

/**
 * Puts the window in HDR while a sky has light to show, which wants [skyRoom], see [desiredHeadroom],
 * or a finger lights up glass, and tells both
 * how bright they may be.
 *
 * The sky's light counts only while it is in sight, see [shownSky]. The light of a finger counts
 * everywhere, and so does lightning on the weather map, which asks through [HdrLight.mapRequest]. Under a sky with light the room for it is there already; elsewhere the first touch asks
 * for it, so the glow of that touch grows into HDR only if it is held, and the ones after it have it
 * at once. Off when [isEnabled] is false, in the background, in power saver, and wherever
 * [isHdrLightSupported] is false; everything is then drawn in SDR. The stored [intensity] scales
 * the room asked for and the light in it alike, see [LightLevel.atIntensity].
 */
@Composable
internal fun rememberHdrLight(isEnabled: Boolean, intensity: Float, skyRoom: Float, shownSky: ShownSky): HdrLight {
    val light = remember { HdrLight() }
    val context = LocalContext.current
    val intensityEnd = remember(context) { hdrIntensityEnd(context) }
    LaunchedEffect(intensity, intensityEnd) { light.intensity = minOf(intensity, intensityEnd) }
    val activity = LocalActivity.current
    val isSupported = remember(context) { isHdrLightSupported(context) }
    if (activity == null || !isSupported || Build.VERSION.SDK_INT < HDR_MIN_SDK) return light

    val isSaving = rememberPowerSaver(context)
    val isAllowed by rememberUpdatedState(isEnabled && !isSaving)
    val forSky by rememberUpdatedState(if (isEnabled && !isSaving && shownSky != ShownSky.NONE) skyRoom else 1f)
    val currentSky by rememberUpdatedState(shownSky)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(activity, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            runHdrWindow(
                activity, light,
                forSky = { forSky },
                forMap = { if (isAllowed) light.mapRequest else 1f },
                isTouched = { isAllowed && light.isGlassLit },
                shownSky = { currentSky },
                isAllowed = { isAllowed }
            )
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
private suspend fun runHdrWindow(
    activity: Activity,
    light: HdrLight,
    forSky: () -> Float,
    forMap: () -> Float,
    isTouched: () -> Boolean,
    shownSky: () -> ShownSky,
    isAllowed: () -> Boolean
) {
    val window = activity.window
    val display = activity.display ?: return
    val tracker = HeadroomTracker()
    val hold = TouchHold()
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
        light.touchHeadroom = 1f
        light.mapHeadroom = 1f
        ask(1f)
        if (isHdr) window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        isHdr = false
        tracker.reset()
    }

    display.registerHdrSdrRatioChangedListener(activity.mainExecutor, listener)
    try {
        coroutineScope {
            launch { snapshotFlow { listOf(forSky(), forMap(), isTouched(), shownSky(), isAllowed(), light.intensity) }.collect { wake.trySend(Unit) } }
            var last = SystemClock.uptimeMillis()
            var lastSky = shownSky()
            while (true) {
                val now = SystemClock.uptimeMillis()
                // Android drops the textures of what is not drawn. The sky's are made anew as it comes
                // back, with the room of that moment, which may be a finger's or none
                val skyNow = shownSky()
                if (skyNow != lastSky && skyNow != ShownSky.NONE) tracker.onLayersMade(display.hdrSdrRatio)
                lastSky = skyNow
                val intensity = light.intensity
                val sky = LightLevel.atIntensity(forSky(), intensity)
                val map = LightLevel.atIntensity(forMap(), intensity)
                val touchRoom = LightLevel.atIntensity(LightLevel.TOUCH_HEADROOM, intensity)
                val touch = if (hold.update(isTouched(), now) && isAllowed()) touchRoom else 1f
                val desired = maxOf(sky, map, touch)
                val target = if (desired > 1f) {
                    if (!isHdr) window.colorMode = ActivityInfo.COLOR_MODE_HDR
                    isHdr = true
                    ask(desired)
                    tracker.target(display.hdrSdrRatio, desired, now)
                } else {
                    1f
                }
                light.layerEpoch = firstEpoch + tracker.layerEpoch
                val elapsed = (now - last).coerceIn(1L, 50L)
                last = now
                val skyTarget = minOf(target, sky)
                // Whatever the room is there for, a finger may use it
                val touchTarget = minOf(target, touchRoom)
                light.headroom = HeadroomTracker.ease(light.headroom, skyTarget, elapsed)
                light.touchHeadroom = HeadroomTracker.ease(light.touchHeadroom, touchTarget, elapsed)
                val mapTarget = minOf(target, map)
                light.mapHeadroom = HeadroomTracker.ease(light.mapHeadroom, mapTarget, elapsed)

                val isLit = desired > 1f
                val isEasing = light.headroom != skyTarget || light.touchHeadroom != touchTarget ||
                    light.mapHeadroom != mapTarget
                if (isEasing || isLit && tracker.isSettling) {
                    withFrameNanos { }
                    continue
                }
                if (!isLit && isHdr) {
                    // The light has faded: give the room back, and the mode too if it stays dark
                    ask(1f)
                    // Whatever is made while it lingers holds nothing above white, so light that
                    // returns before the end must not trust the layers
                    tracker.reset()
                    if (withTimeoutOrNull(LINGER_MS) { wake.receive() } == null) leave()
                } else {
                    val left = hold.leftMs(now)
                    if (left == null) wake.receive() else withTimeoutOrNull(left) { wake.receive() }
                }
            }
        }
    } finally {
        display.unregisterHdrSdrRatioChangedListener(listener)
        leave()
    }
}
