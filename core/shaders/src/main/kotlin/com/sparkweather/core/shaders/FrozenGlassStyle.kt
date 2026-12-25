package com.sparkweather.core.shaders

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.exp

/**
 * Everything that decides how frozen glass looks and feels, in one place to tune it. The frost lies on
 * the usual glass and changes nothing in it.
 */
object FrozenGlassStyle {
    // How cold. Above zero there is none; just below it a hint, and from FullBelowC all of it.
    const val FreezingC = 0f
    const val FullBelowC = -10f
    const val Hint = 0.4f

    // Frost, at full strength
    /** The most the longest crystal reaches in from the edge. The icon starts about 12 dp in. */
    val Needle = 11.dp
    val NeedleGap = 3.1.dp
    val Barb = 3.6.dp
    val BarbGap = 2.dp
    /** The thin pale line on the very edge. */
    val Rime = 1.1.dp
    /** Breath between the crystals. */
    val Haze = 5.5.dp
    /** Where the frost is thinnest, as a share of where it is thickest: bottom, and a little to the right. */
    const val ThinSide = 0.22f
    const val HeavyX = 0.42f
    const val HeavyY = 0.91f
    /** Share of crystal cells that catch the light, and how much more do where they face it. */
    const val Facets = 0.05f
    const val LitFacets = 0.20f

    val FacetTone = Color(0xC7F4FBFF)
    val IceTone = Color(0x8CDAEDFA)
    val PaleTone = Color(0x52BCDBF1)
    val RimeTone = Color(0x4DCFE5F6)
    val HazeTone = Color(0x24BFDDF2)

    const val Opacity = 1f
    /** Under Increase Contrast, so that the icon stands out no less than on plain glass. */
    const val ContrastOpacity = 0.6f

    /** Steps in which frost grows and recedes, each a small picture drawn once. */
    const val Steps = 12

    /** All of the frost comes or goes in this time when no finger moves the pages. */
    const val ChangeSeconds = 0.45f

    // Pull, in dp the finger has moved
    /**
     * A release this near is a tap. The glass measures 44 dp on itself, and usual glass has by then
     * grown and moved along with the finger; stiff glass has not and would count a tap as a pull.
     */
    const val TapWithin = 54f
    /** Of the drag that stretches usual glass, frozen glass gets no more than this. */
    const val MostGive = 4f
    const val GiveOver = 60f
    const val CracksFrom = 56f
    const val BreaksAt = 120f
    /** A flick that crosses the button is no pull: the strain has to last. */
    const val StrainMs = 220L

    // Cracks and shards
    val CrackTone = Color(0xE6F6FCFF)
    val CrackShade = Color(0x590C2438)
    const val CloseMs = 200
    const val Shards = 11
    const val ShardSeconds = 0.7f

    /** The same frost on the edges of a frozen city's cards. An experiment, not decided yet. */
    const val OnCards = false
    /** Cards are read, so theirs is fainter. */
    const val CardOpacity = 0.8f
}

/**
 * How much frost there is at [tempC], 0 to 1. Null is an unknown temperature. It is compared as it
 * comes, before any rounding or change of unit.
 */
fun frostStrength(tempC: Float?): Float {
    if (tempC == null || tempC.isNaN() || tempC >= FrozenGlassStyle.FreezingC) return 0f
    val cold = ((tempC - FrozenGlassStyle.FreezingC) / (FrozenGlassStyle.FullBelowC - FrozenGlassStyle.FreezingC)).coerceIn(0f, 1f)
    return FrozenGlassStyle.Hint + (1f - FrozenGlassStyle.Hint) * cold
}

/** Frost between two cities whose pages are [fraction] of the way from [left] to [right]. Exact at both. */
fun frostBetween(left: Float, right: Float, fraction: Float): Float = when {
    fraction <= 0f -> left
    fraction >= 1f -> right
    else -> left + (right - left) * fraction
}

/** One step of frost that changes in its own time. Lands on [target] exactly. */
fun frostTowards(shown: Float, target: Float, seconds: Float): Float {
    val most = seconds.coerceAtLeast(0f) / FrozenGlassStyle.ChangeSeconds
    return if (target > shown) minOf(target, shown + most) else maxOf(target, shown - most)
}

/** The drag, in dp, that frozen glass gives way to when the finger has moved by [distance] dp. */
fun frozenGive(distance: Float): Float =
    FrozenGlassStyle.MostGive * (1f - exp(-distance.coerceAtLeast(0f) / FrozenGlassStyle.GiveOver))

/** How far cracks have run at a pull of [distance] dp: 0 none, 1 about to break. */
fun iceStrain(distance: Float): Float =
    ((distance - FrozenGlassStyle.CracksFrom) / (FrozenGlassStyle.BreaksAt - FrozenGlassStyle.CracksFrom)).coerceIn(0f, 1f)

/** [strainedMs] is for how long the pull has been past where the cracks start. */
fun iceBreaks(distance: Float, strainedMs: Long): Boolean =
    distance >= FrozenGlassStyle.BreaksAt && strainedMs >= FrozenGlassStyle.StrainMs

/** True if a finger that lifts after [distance] dp tapped usual glass, but not the stiffer [isFrozen] one. */
fun isMissedTap(isFrozen: Boolean, wasTapped: Boolean, distance: Float): Boolean =
    isFrozen && !wasTapped && distance < FrozenGlassStyle.TapWithin
