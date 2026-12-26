package com.sparkweather.core.shaders

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.abs
import kotlin.math.exp

/**
 * How much brighter than white light may be right now. 1 is SDR, where the sky is drawn exactly as
 * it is without HDR. Only the sky's light sources, their light in the glass and the light of a finger
 * on glass ever use the rest; text, icons and resting controls stay at or below white.
 */
@Stable
class HdrLight {
    /** Brightest light, as a multiple of white in linear light. Changes smoothly. */
    var headroom by mutableFloatStateOf(1f)

    /**
     * The same for glass under a finger, up to [LightLevel.TOUCH_HEADROOM]. On its own, because a touch
     * on a cloudy day or in Settings must not brighten the sky.
     */
    var touchHeadroom by mutableFloatStateOf(1f)

    /**
     * Headroom that lightning on the weather map asks for while a storm is on it, 1 for none, and
     * what it may use of it: the sky is covered then and asks for nothing.
     */
    var mapRequest by mutableFloatStateOf(1f)
    var mapHeadroom by mutableFloatStateOf(1f)

    /**
     * The user's HDR Intensity: what is above white is this many times what it is by itself. 1 is
     * the look the lights were tuned to. Follows the slider while it is dragged.
     */
    var intensity by mutableFloatStateOf(1f)

    /** How many pieces of glass a finger lights up, until their glow has faded. */
    internal var litGlass by mutableIntStateOf(0)
    val isGlassLit: Boolean get() = litGlass > 0

    /**
     * Counts up when every layer that carries light has to be made anew. Android gives a layer its
     * pixel format and range once, when it is created, and keeps them when the window goes HDR: an
     * older layer would go on clipping light at white. Use it as a composition key.
     */
    var layerEpoch by mutableIntStateOf(0)
}

val LocalHdrLight = staticCompositionLocalOf { HdrLight() }

/** Radiance of each light source in the scene, where 1 is SDR white. */
object LightLevel {
    const val SUN = 16f

    /**
     * The channel of a bolt at its return stroke: brighter than the sun's disc, so it takes all the
     * room there is, whatever the display gives. A few thin cells for a few pictures.
     */
    const val LIGHTNING = 18f
    const val MOON = 5f
    const val FALLING_STAR = 4f
    const val FLARE = 4f
    const val STAR = 2.2f

    /** Headroom to ask for. Little enough for the white text around the light not to look grey. */
    const val NIGHT_HEADROOM = 2f
    const val BRIGHT_HEADROOM = 2.5f

    /**
     * A thunderstorm asks for more, for as long as it lasts and not for each strike, or the screen's
     * brightness would pump: its sky is dark, and a bolt is the one thing in the app that should hurt
     * a little. Two stops above white is where displays that have them still keep white text white.
     */
    const val STORM_HEADROOM = 4f

    /** Glass under a finger: as bright as the moon's surroundings allow, so it is there at once at night. */
    const val TOUCH_HEADROOM = 2f

    /** The least that any light asks for: the last to reach the display's limit as intensity rises. */
    val FAINTEST_HEADROOM = minOf(NIGHT_HEADROOM, TOUCH_HEADROOM, BRIGHT_HEADROOM, STORM_HEADROOM)

    /** A brightness of ours at the user's [intensity], which scales only what is above white. */
    fun atIntensity(brightness: Float, intensity: Float): Float = 1f + (brightness - 1f) * intensity

    /**
     * Fits scene light [level] into [headroom]. It leaves white as steeply as it reached it, rolls
     * off, and only the sun gets all of the room. Used as a gain on all three channels alike, so a
     * light keeps its hue.
     *
     * [intensity] scales the light just as [atIntensity] scales the room asked for, so with both
     * every light is exactly that many times as far above white, and all keep their proportions.
     */
    fun shown(level: Float, headroom: Float, intensity: Float = 1f): Float {
        val room = headroom - 1f
        if (level <= 1f || room <= 0f) return minOf(level, 1f)
        val x = (level - 1f) * intensity / room
        val most = (SUN - 1f) * intensity / room
        // More room than light: nothing to roll off
        if (most <= 1f) return minOf(atIntensity(level, intensity), headroom)
        return minOf(1f + room * x * (1f + x / (most * most)) / (1f + x), headroom)
    }
}

/**
 * Turns the headroom a display reports, which jumps about, into one that light can follow: it
 * waits for a rise to settle, has the layers remade for it, and then eases towards it.
 */
class HeadroomTracker {
    /** The most that the current layers can hold. */
    var layerHeadroom = 1f
        private set
    var layerEpoch = 0
        private set
    private var candidate = 1f
    private var candidateSinceMs = 0L

    /** True while a rise waits to settle, so the caller has to keep asking. */
    var isSettling = false
        private set

    /** The headroom light should be heading for. */
    fun target(reported: Float, desired: Float, nowMs: Long): Float {
        val usable = if (reported.isFinite()) minOf(reported, desired).coerceAtLeast(1f) else 1f
        isSettling = usable > layerHeadroom * 1.04f
        if (isSettling) {
            if (abs(usable - candidate) > 0.03f * candidate) {
                candidate = usable
                candidateSinceMs = nowMs
            } else if (nowMs - candidateSinceMs >= SETTLE_MS) {
                layerHeadroom = usable
                layerEpoch++
                isSettling = false
            }
        } else {
            candidate = 1f
        }
        return minOf(usable, layerHeadroom)
    }

    /**
     * Layers may have been made anew while the display [reported] this. They hold no more than that,
     * so a rise beyond it has to remake them, however much the ones before them held.
     */
    fun onLayersMade(reported: Float) {
        val room = if (reported.isFinite()) reported.coerceAtLeast(1f) else 1f
        if (room >= layerHeadroom) return
        layerHeadroom = room
        // The next rise settles anew
        candidate = 1f
    }

    /** The room has been given back, and layers made from now on hold nothing above white. */
    fun reset() {
        layerHeadroom = 1f
        candidate = 1f
        isSettling = false
    }

    companion object {
        private const val SETTLE_MS = 250L

        /** One frame of easing: unhurried up, quicker down. */
        fun ease(from: Float, to: Float, elapsedMs: Long): Float {
            val next = to + (from - to) * exp(-elapsedMs / if (to > from) 420f else 140f)
            return if (abs(next - to) < 0.004f) to else next
        }
    }
}

/**
 * A [RuntimeShader] that is also right in an HDR window.
 *
 * AGSL works on raw numbers in the colour space of whatever it draws to. In SDR that is sRGB, and
 * the constants in our shaders mean what they say. In an HDR window it is often Display P3 with
 * white scaled down to make room, where the same constants are too bright and too saturated. So
 * there, inputs are converted to sRGB (light above white stays above 1) and the result back.
 *
 * Every shader that computes colours needs this; ones that only pass them on do not. [rawInputs]
 * are data, not colours. Before Android 15 there is no HDR here and the source is used as it is.
 */
fun hdrAwareShader(agsl: String, rawInputs: Set<String> = emptySet()): RuntimeShader =
    RuntimeShader(
        if (Build.VERSION.SDK_INT >= HDR_MIN_SDK) managedSources.getOrPut(agsl) { colorManagedAgsl(agsl, rawInputs) } else agsl
    )

/** The rewriting takes longer than one would think, and most shaders are made more than once. */
private val managedSources = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Android 15: the first version where a window can limit its headroom. */
const val HDR_MIN_SDK = Build.VERSION_CODES.VANILLA_ICE_CREAM

internal fun colorManagedAgsl(agsl: String, rawInputs: Set<String> = emptySet()): String {
    var source = agsl
    Regex("""uniform shader (\w+);([ \t]*//[^\n]*)?""").findAll(agsl).toList()
        .filter { it.groupValues[1] !in rawInputs }
        .forEach { match ->
            val name = match.groupValues[1]
            source = source.replace("$name.eval(", "read_$name(")
                .replace(match.value, "${match.value}\nhalf4 read_$name(float2 p) { return cmIn($name.eval(p)); }")
        }
    Regex("""layout\(color\) uniform half4 (\w+);([ \t]*//[^\n]*)?""").findAll(agsl).toList().forEach { match ->
        val name = match.groupValues[1]
        val (before, after) = source.split(match.value).let { it[0] to it.drop(1).joinToString(match.value) }
        source = before + match.value + "\nhalf4 srgb_$name() { return cmInStraight($name); }" +
            after.replace(Regex("""\b$name\b"""), "srgb_$name()")
    }
    source = source.replace(Regex("""half4 main\(\s*float2 \w+\s*\)""")) { it.value.replace("main", "srgbMain") }
    return COLOR_MANAGEMENT_AGSL + source + """
half4 main(float2 p) { return cmOut(srgbMain(p)); }
"""
}

/** sRGB transfer functions that carry on past white, and the conversions of [colorManagedAgsl]. */
private const val COLOR_MANAGEMENT_AGSL = """
bool cmIsSrgb() {
    // Red tells both a scaled white and a wider gamut from plain sRGB
    float3 red = float3(fromLinearSrgb(half3(1.0, 0.0, 0.0)));
    return abs(red.x - 1.0) + abs(red.y) + abs(red.z) < 0.02;
}
float3 cmEncode(float3 l) {
    return mix(12.92 * l, 1.055 * pow(max(l, float3(0.0031308)), float3(1.0 / 2.4)) - 0.055, step(float3(0.0031308), l));
}
float3 cmDecode(float3 c) {
    return mix(c / 12.92, pow((max(c, float3(0.04045)) + 0.055) / 1.055, float3(2.4)), step(float3(0.04045), c));
}
half4 cmInStraight(half4 c) {
    if (cmIsSrgb()) return c;
    return half4(half3(cmEncode(float3(toLinearSrgb(c.rgb)))), c.a);
}
half4 cmIn(half4 c) {
    if (c.a <= 0.0 || cmIsSrgb()) return c;
    half4 s = cmInStraight(half4(c.rgb / c.a, c.a));
    return half4(s.rgb * c.a, c.a);
}
half4 cmOut(half4 c) {
    if (cmIsSrgb()) return c;
    // Pure added light has no colour of its own to convert, only the scale of white
    if (c.a <= 0.001) return half4(c.rgb * fromLinearSrgb(half3(1.0)).g, c.a);
    return half4(fromLinearSrgb(half3(cmDecode(float3(c.rgb / c.a)))) * c.a, c.a);
}
"""
