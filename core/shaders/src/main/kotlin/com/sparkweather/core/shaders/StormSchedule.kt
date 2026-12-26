package com.sparkweather.core.shaders

import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class StrikeKind {
    /** A channel from the cloud to the ground, seen from top to bottom. */
    BOLT,

    /** A discharge inside the cloud: only its light comes out. The usual event. */
    CLOUD_FLASH
}

/** Everything that makes one discharge this one and no other. */
internal class StrikePlan(
    val kind: StrikeKind,
    val seed: Long,
    /** On the sky's clock, in seconds. */
    val startsAt: Float,
    /** 0..1: how much light it gives off. With [depth] and the place this is what makes a flash faint or bright. */
    val energy: Float,
    /** How far behind the cloud's face it runs, in heights of the sky. A bolt only above the cloud's base. */
    val depth: Float,
    /** Where a flash in the cloud begins, as fractions of the sky, and how far it runs in heights. */
    val x: Float,
    val y: Float,
    val reach: Float,
    val timeline: StrikeTimeline
)

/** The light of a strike at one moment, as the sky shader takes it. */
internal class StrikeMoment {
    /** Brightness of the light in the clouds, a plain factor on [CloudScatter]'s map. */
    var light = 0f

    /** The first return stroke, which lights the channel and all its branches: 1 and then fading. */
    var first = 0f

    /** Later strokes, which run down the channel alone. */
    var again = 0f

    /**
     * How far the leader has come, as cells know it ([BoltShape.arrival]), the length of its last
     * step, whose cells are the bright tips, and its light, which is gone once the stroke has passed.
     */
    var leader = 0f
    var tipSpan = 0f
    var leaderLight = 0f

    /** How far up the return stroke has raced, as cells know it ([BoltShape.struck]). */
    var front = 0f

    /** Which pulse this is: each pulse of a flash in the cloud lights another stretch of it. */
    var pulse = 0

    fun clear() {
        light = 0f; first = 0f; again = 0f; leader = 0f; tipSpan = 0f; leaderLight = 0f; front = 0f; pulse = 0
    }
}

/**
 * A strike in time. A bolt grows: the leader comes down in quick uneven steps, branches leaving
 * their forks as it passes. As it arrives the return stroke races up the channel, the brightest
 * moment by far. Some bolts are then gone; others flicker once or twice, weaker and down the
 * channel alone. All of it is over in about half a second.
 * A flash in the cloud: one to three soft pulses, each further along the bank.
 *
 * A strike never has more than [MOST_PULSES] rises of light (the growth and its stroke are one),
 * which with [StormSchedule.MIN_QUIET_S] keeps any second at or below the three flashes that are
 * safe to look at.
 */
internal class StrikeTimeline private constructor(
    val kind: StrikeKind,
    /** When each stroke or pulse begins, in seconds after the start, and how strong it is. */
    val starts: FloatArray,
    val strengths: FloatArray,
    private val holds: FloatArray,
    private val decays: FloatArray,
    /** The leader's steps: when each is taken, as a share of the growth, and how far it has come then. */
    private val stepsAt: FloatArray = FloatArray(0),
    private val stepsTo: FloatArray = FloatArray(0)
) {
    val pulses: Int get() = starts.size

    /** From the first light to the last. */
    val length: Float = starts.last() + (if (kind == StrikeKind.CLOUD_FLASH) RISE_S else 0f) + holds.last() + decays.last() * GONE_AFTER

    /** The moment the first return stroke is there: what is felt. */
    val strokeAt: Float get() = starts[0]

    fun at(seconds: Float, out: StrikeMoment) {
        out.clear()
        if (seconds < 0f || seconds >= length) return
        if (kind == StrikeKind.BOLT) {
            out.leaderLight = LEADER_LIGHT
            if (seconds < starts[0]) {
                val share = seconds / starts[0]
                var k = 0
                while (k + 1 < stepsAt.size && share >= stepsAt[k + 1]) k++
                out.leader = stepsTo[k]
                out.tipSpan = stepsTo[k] - if (k > 0) stepsTo[k - 1] else 0f
                // The shader shows it only where the leader has been
                out.light = LEADER_GLOW
                return
            }
            // All of it is there, and the stroke comes up from the ground
            val since = seconds - starts[0]
            out.leader = 1f
            out.front = RACE_HEAD + since / RACE_S
            if (out.front >= BoltRaster.STRUCK_SPAN) {
                out.front = STRUCK_EVERYWHERE
                out.leaderLight = 0f
            }
            out.first = stroke(since, holds[0], decays[0])
            for (k in 1 until pulses) {
                out.again = maxOf(out.again, strengths[k] * stroke(seconds - starts[k], holds[k], decays[k]))
            }
            // The clouds are at their brightest as the stroke reaches them
            out.light = maxOf(out.first * minOf(0.45f + 0.55f * out.front, 1f), AGAIN_LIGHT * out.again)
        } else {
            var k = 0
            while (k + 1 < pulses && seconds >= starts[k + 1]) k++
            val since = seconds - starts[k]
            var light = strengths[k] * smoothstep(0f, RISE_S, since) * stroke(since - RISE_S, holds[k], decays[k])
            // Gone before the next pulse lights another stretch
            if (k + 1 < pulses) {
                val gap = starts[k + 1] - starts[k]
                light *= 1f - smoothstep(gap - HANDOVER_S, gap, since)
            }
            out.pulse = k
            out.light = light
        }
    }

    /** There at once, held, then dying away. */
    private fun stroke(since: Float, hold: Float, decay: Float): Float = when {
        since < 0f -> if (kind == StrikeKind.BOLT) 0f else 1f
        since < hold -> 1f
        else -> exp(-(since - hold) / decay)
    }

    companion object {
        const val MOST_PULSES = 3

        /**
         * The leader's way down. A real one takes a few hundredths of a second; this one is slowed
         * just enough to be seen growing at the sky's 26 pictures a second, three or four of them,
         * and still feels like a snap. Each strike has its own.
         */
        const val SHORTEST_GROWTH_S = 0.10f
        const val LONGEST_GROWTH_S = 0.15f

        /** One step of the leader takes about this long: a little less than a picture, so each shows a new one. */
        private const val STEP_S = 0.03f

        /**
         * How unlike each other the steps are in length and in the time they take (deviation of the
         * logarithm). In time only a little, so that every picture of the growth shows it further down.
         */
        private const val STEP_SPREAD = 0.55f
        private const val STEP_TIME_SPREAD = 0.25f

        /** The leader's light as a share of the stroke's, and the glow of the cloud around it. */
        const val LEADER_LIGHT = 0.4f
        private const val LEADER_GLOW = 0.16f

        /**
         * The return stroke's way up the channel. The real one needs a ten-thousandth of a second;
         * here it is a picture or two, the first of which already shows the lowest part lit.
         */
        const val RACE_S = 0.05f
        private const val RACE_HEAD = 0.3f
        private const val STRUCK_EVERYWHERE = 9f

        /**
         * The stroke stays at its brightest this long after it has lit everything, so that a
         * picture catches it even when the sky is painted in bands and its pictures come further
         * apart; then it goes out this fast (time to fall to 37 %).
         */
        const val HOLD_S = 0.05f
        private const val STROKE_DECAY_S = 0.035f

        /** How many bolts strike once and are gone, and how many flicker once; the rest flicker twice. */
        private const val ONCE_SHARE = 0.4f
        private const val TWICE_SHARE = 0.35f

        /** Flickers come about this far apart, each this long at its brightest and gone this fast. */
        const val FLICKER_GAP_S = 0.05f
        private const val FLICKER_S = 0.022f
        private const val FLICKER_DECAY_S = 0.028f

        /** A flicker lights the clouds this much of what it does to the channel. */
        private const val AGAIN_LIGHT = 0.85f

        /** A pulse inside the cloud comes up softly: the cloud blurs it in time too. */
        private const val RISE_S = 0.05f
        private const val HANDOVER_S = 0.07f

        /** Decay times after which less than 2 % is left. */
        private const val GONE_AFTER = 3.9f

        fun bolt(random: Random): StrikeTimeline {
            // Some strike once and are gone; others flicker once or twice after it
            val roll = random.nextFloat()
            val strokes = if (roll < ONCE_SHARE) 1 else if (roll < ONCE_SHARE + TWICE_SHARE) 2 else 3
            val starts = FloatArray(strokes)
            val strengths = FloatArray(strokes)
            val holds = FloatArray(strokes)
            val decays = FloatArray(strokes)
            val growth = SHORTEST_GROWTH_S + (LONGEST_GROWTH_S - SHORTEST_GROWTH_S) * random.nextFloat()
            starts[0] = growth
            strengths[0] = 1f
            holds[0] = RACE_S + HOLD_S
            decays[0] = STROKE_DECAY_S
            for (k in 1 until strokes) {
                // The first flicker comes as the stroke has begun to go out, the next right after it
                val after = if (k == 1) holds[0] else 0f
                starts[k] = starts[k - 1] + after + FLICKER_GAP_S * (0.85f + 0.3f * random.nextFloat())
                strengths[k] = if (k == 1) 0.45f + 0.25f * random.nextFloat() else 0.3f + 0.2f * random.nextFloat()
                holds[k] = FLICKER_S
                decays[k] = FLICKER_DECAY_S
            }
            // Jerky: steps unlike in length and in the time they take, the last one arriving with the stroke
            val steps = (growth / STEP_S).toInt().coerceAtLeast(3)
            val stepsAt = FloatArray(steps)
            val stepsTo = FloatArray(steps)
            var time = 0f
            var way = 0f
            for (k in 0 until steps) {
                stepsAt[k] = time
                time += exp(gaussian(random).coerceIn(-2f, 2f) * STEP_TIME_SPREAD)
                way += exp(gaussian(random) * STEP_SPREAD)
                stepsTo[k] = way
            }
            way += exp(gaussian(random) * STEP_SPREAD)
            for (k in 0 until steps) {
                stepsAt[k] /= time
                stepsTo[k] /= way
            }
            return StrikeTimeline(StrikeKind.BOLT, starts, strengths, holds, decays, stepsAt, stepsTo)
        }

        private fun gaussian(random: Random): Float =
            sqrt(-2f * ln(1f - random.nextFloat())) * cos(2f * PI.toFloat() * random.nextFloat())

        fun cloudFlash(random: Random): StrikeTimeline {
            val roll = random.nextFloat()
            val pulses = if (roll < 0.45f) 1 else if (roll < 0.8f) 2 else 3
            val starts = FloatArray(pulses)
            val strengths = FloatArray(pulses)
            val holds = FloatArray(pulses)
            val decays = FloatArray(pulses)
            val strongest = random.nextInt(pulses)
            for (k in 0 until pulses) {
                starts[k] = if (k == 0) 0f else starts[k - 1] + 0.27f + 0.17f * random.nextFloat()
                strengths[k] = if (k == strongest) 1f else 0.4f + 0.4f * random.nextFloat()
                holds[k] = 0.03f + 0.04f * random.nextFloat()
                decays[k] = 0.08f + 0.06f * random.nextFloat()
            }
            return StrikeTimeline(StrikeKind.CLOUD_FLASH, starts, strengths, holds, decays)
        }
    }
}

/**
 * When lightning comes, and what kind. Mostly the cloud flashes by itself; now and then a bolt
 * comes down. The waits are random (exponential), so there is never a beat to it, and long enough
 * that the sky flashes no more often than it did with one bolt every [FORMER_PERIOD_S].
 */
internal class StormSchedule(
    private val random: Random = Random.Default,
    /** Without, it only ever flashes inside the clouds. */
    private val hasBolts: Boolean = true
) {
    // The first bolt of a storm does not keep anyone waiting for long
    private var flashesBeforeBolt = 1 + random.nextInt(3)

    /** The strike after one that ends at [earliest], or after lightning became possible then. */
    fun next(earliest: Float): StrikePlan {
        val quiet = (MIN_QUIET_S - (MEAN_QUIET_S - MIN_QUIET_S) * ln(1f - random.nextFloat())).coerceAtMost(LONGEST_QUIET_S)
        val kind = if (hasBolts && flashesBeforeBolt <= 0) StrikeKind.BOLT else StrikeKind.CLOUD_FLASH
        return plan(kind, earliest + quiet)
    }

    /** A strike of [kind] at a given time; also what Display Lab asks for. */
    fun plan(kind: StrikeKind, startsAt: Float): StrikePlan {
        if (kind == StrikeKind.BOLT) {
            flashesBeforeBolt = FEWEST_FLASHES_PER_BOLT + random.nextInt(MOST_FLASHES_PER_BOLT - FEWEST_FLASHES_PER_BOLT + 1)
            return StrikePlan(
                kind, random.nextLong(), startsAt,
                energy = 0.72f + 0.28f * random.nextFloat(),
                depth = 0.035f + 0.05f * random.nextFloat(),
                x = 0f, y = 0f, reach = 0f,
                timeline = StrikeTimeline.bolt(random)
            )
        }
        flashesBeforeBolt--
        return StrikePlan(
            kind, random.nextLong(), startsAt,
            // More faint ones than bright ones, as with everything in a storm
            energy = 0.3f + 0.7f * random.nextFloat().pow(1.7f),
            depth = 0.03f + 0.19f * random.nextFloat(),
            // Some begin beyond the edge, and only their glow comes into the picture
            x = -0.08f + 1.16f * random.nextFloat(),
            y = 0.02f + 0.76f * random.nextFloat(),
            reach = 0.08f + 0.30f * random.nextFloat(),
            timeline = StrikeTimeline.cloudFlash(random)
        )
    }

    companion object {
        /** Average and shortest time without any lightning between two strikes. */
        const val MEAN_QUIET_S = 3.4f

        /**
         * More than a second, so that a second never holds pulses of two strikes: three flashes a
         * second is the limit for people sensitive to them.
         */
        const val MIN_QUIET_S = 1.3f
        const val LONGEST_QUIET_S = 12f

        /** One bolt for every four to six flashes in the cloud, on average: this many between two. */
        const val FEWEST_FLASHES_PER_BOLT = 3
        const val MOST_FLASHES_PER_BOLT = 6

        /** The sky used to flash once in each of these, on the beat. */
        const val FORMER_PERIOD_S = 3.125f
    }
}
