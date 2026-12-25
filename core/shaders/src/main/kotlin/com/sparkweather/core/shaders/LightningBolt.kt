package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The channel of one discharge: a tree of short straight steps, as the leader left them.
 *
 * Lengths are heights of the sky: y runs from 0 at the top to 1 at the bottom, x from 0 to [aspect].
 * A step is drawn from its [parent] to itself. Parents come before their children.
 */
internal class BoltShape(
    val aspect: Float,
    val size: Int,
    val x: FloatArray,
    val y: FloatArray,
    /** The step this one grew from, -1 for the first. */
    val parent: IntArray,
    /** 0 for the channel that reached the ground, 1 for its branches, 2 for theirs, and so on. */
    val order: IntArray,
    /** Share of the channel's light: 1 for the channel itself, less along a branch towards its tip. */
    val level: FloatArray,
    /**
     * When the leader came by: 0 as it left the cloud, 1 as the channel reached the ground or left
     * the picture. Never earlier than at the step it grew from, so a branch cannot be there before
     * its fork.
     */
    val arrival: FloatArray,
    /**
     * When the return stroke comes by, in the same measure: 0 where the channel ends, 1 at its top.
     * It runs up the channel and out along each branch from its fork.
     */
    val struck: FloatArray,
    /** Which branch a step belongs to; the channel is 0. */
    val branch: IntArray,
    val branches: Int
) {
    /** How many steps have [order]. */
    fun count(order: Int): Int = (0 until size).count { this.order[it] == order }
}

/** Where a channel should not run: fractions of the sky's width and height. */
internal class KeepClear(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        /**
         * The header's city, temperature and conditions on the main screen, measured on an 18:9 and a
         * 20:9 phone. A white channel behind white figures is the one place a bolt cannot be read
         * around, so it comes down beside them.
         */
        val HEADER = KeepClear(left = 0.27f, top = 0.19f, right = 0.75f, bottom = 0.47f)
    }
}

/**
 * Grows a cloud-to-ground strike the way a stepped leader does, which is where its look comes from.
 *
 *  - The leader advances in short steps. Each one turns a little from the last, now and then
 *    sharply (measured channels turn about 17 degrees on average at every scale), while the field
 *    pulls it back towards the ground: a walk that wanders but arrives.
 *  - Now and then a step forks. Both arms lean away from each other, the new one more, and both
 *    keep going down: branches point along the leader's travel.
 *  - All tips advance at the same time and carry charge of the same sign, so they keep clear of
 *    each other and fan out.
 *  - Branches run out of supply and stop, short ones far more often than long ones. When the
 *    first tip reaches the ground everything stops where it is: that path becomes the channel of
 *    the return stroke, bright from top to bottom, and the rest are its branches, dimmer towards
 *    their tips. A branch that left low down had little time to grow.
 *
 * The same [seed] gives the same strike. Nothing here is drawn: see [BoltRaster].
 */
internal object StepLeader {
    /** Length of a step. About fifty from the cloud to the ground, as with a real leader. */
    const val STEP = 0.021f

    /** Most that the channel leans from straight down, and a branch: neither ever runs upwards. */
    const val MAX_LEAN = 1.22f
    const val MAX_BRANCH_LEAN = 1.3f

    /** The angle a new arm leaves at, from the way the leader was going. */
    const val FORK_MIN = 0.42f
    const val FORK_MAX = 1.08f

    private const val MAX_STEPS = 220
    private const val MAX_NODES = 2600
    private const val MAX_TIPS = 56

    private class Tip(
        var x: Float,
        var y: Float,
        var heading: Float,
        val order: Int,
        var node: Int,
        /** The heading it settles to: outwards and down. */
        val home: Float,
        var left: Int,
        val light: Float,
        val branch: Int,
        var lastSide: Float,
        /** The run it is on: it holds a course for a few steps, then takes another. */
        var course: Float = 0f,
        var courseLeft: Int = 0
    )

    fun grow(seed: Long, aspect: Float, keepClear: KeepClear? = KeepClear.HEADER): BoltShape {
        val random = Random(seed)
        val x = FloatArray(MAX_NODES)
        val y = FloatArray(MAX_NODES)
        val parent = IntArray(MAX_NODES)
        val order = IntArray(MAX_NODES)
        val light = FloatArray(MAX_NODES)
        val born = IntArray(MAX_NODES)
        val branch = IntArray(MAX_NODES)
        var size = 0
        var branches = 1

        // No two strikes alike: how much it forks, where it starts and where it is headed
        val rich = random.nextFloat()
        val forking = if (rich < 0.14f) 0.18f + 0.22f * random.nextFloat() else 0.55f + 0.45f * random.nextFloat()
        val fromLeft = random.nextBoolean()
        val across = 0.08f + 0.17f * random.nextFloat()
        val startX = aspect * if (fromLeft) across else 1f - across
        val startY = -0.04f + 0.07f * random.nextFloat()
        val leavesAtSide = random.nextFloat() < 0.2f
        val ground = 1.10f + 0.22f * random.nextFloat()
        val targetX: Float
        val targetY: Float
        if (leavesAtSide) {
            targetX = if (random.nextBoolean()) -0.14f else aspect + 0.14f
            targetY = 0.66f + 0.3f * random.nextFloat()
        } else {
            targetX = aspect * (0.08f + 0.84f * random.nextFloat())
            targetY = ground
        }

        fun add(px: Float, py: Float, from: Int, tip: Tip, step: Int): Int {
            x[size] = px
            y[size] = py
            parent[size] = from
            order[size] = tip.order
            light[size] = tip.light
            born[size] = step
            branch[size] = tip.branch
            return size++
        }

        val trunk = Tip(startX, startY, gaussian(random) * 0.3f, 0, 0, 0f, Int.MAX_VALUE, 1f, 0, if (random.nextBoolean()) 1f else -1f)
        trunk.node = add(startX, startY, -1, trunk, 0)
        val tips = arrayListOf(trunk)
        val recent = IntArray(RECENT)

        var step = 0
        var landed = false
        while (!landed && step < MAX_STEPS && size < MAX_NODES - MAX_TIPS * 2) {
            step++
            // Those born in this step take their first one in the next
            for (i in 0 until tips.size) {
                val tip = tips[i]
                if (tip.left <= 0) continue
                val isTrunk = tip.order == 0

                // A channel is made of runs: it holds a course for a while and then breaks to another
                if (tip.courseLeft <= 0) {
                    tip.course = gaussian(random) * if (isTrunk) COURSE else BRANCH_COURSE
                    tip.courseLeft = 3 + random.nextInt(9)
                }
                tip.courseLeft--
                var want = tip.home + tip.course
                var pull = BRANCH_PULL
                if (isTrunk) {
                    want = tip.course +
                        atan2(targetX - tip.x, (targetY - tip.y).coerceAtLeast(0.02f)).coerceIn(-MAX_TARGET_LEAN, MAX_TARGET_LEAN)
                    pull = TRUNK_PULL
                    // On the screen until it is meant to leave
                    if (!leavesAtSide || tip.y < targetY - 0.3f) {
                        if (tip.x < WALL * aspect) { want = maxOf(want, 0.5f); pull = 0.4f }
                        if (tip.x > (1f - WALL) * aspect) { want = minOf(want, -0.5f); pull = 0.4f }
                    }
                }
                if (keepClear != null && tip.y > keepClear.top - CLEAR_AHEAD && tip.y < keepClear.bottom) {
                    val l = (keepClear.left - CLEAR_BESIDE) * aspect
                    val r = (keepClear.right + CLEAR_BESIDE) * aspect
                    if (tip.x > l && tip.x < r) {
                        want = if (tip.x - l < r - tip.x) -CLEAR_LEAN else CLEAR_LEAN
                        pull = 0.5f
                        // A branch that strays in there has not long to live
                        if (!isTrunk) tip.left = minOf(tip.left, 2)
                    }
                }

                val isSharp = random.nextFloat() < SHARP_SHARE
                var heading = tip.heading + gaussian(random) * if (isSharp) SHARP_TURN else TURN
                heading += pull * (want - heading)
                heading += repulsion(tip, x, y, parent, light, size, recent)
                val most = if (isTrunk) MAX_LEAN else MAX_BRANCH_LEAN
                heading = heading.coerceIn(-most, most)

                // A fork: the new arm leaves to one side, and this one gives way to the other
                val chance = forking * FORK_CHANCE[minOf(tip.order, FORK_CHANCE.lastIndex)]
                val mayFork = step > 2 && tip.left > 2 && tips.size < MAX_TIPS && tip.y > 0f && tip.y < 1.02f
                if (mayFork && random.nextFloat() < chance) {
                    // The channel sheds branches to both sides in turn; a branch mostly outwards
                    val side = if (isTrunk) {
                        if (random.nextFloat() < 0.68f) -tip.lastSide else tip.lastSide
                    } else {
                        val outwards = if (tip.home >= 0f) 1f else -1f
                        if (random.nextFloat() < 0.7f) outwards else -outwards
                    }
                    tip.lastSide = side
                    val isMajor = isTrunk && random.nextFloat() < MAJOR_SHARE
                    val armHeading = (heading + side * (FORK_MIN + (FORK_MAX - FORK_MIN) * random.nextFloat()))
                        .coerceIn(-MAX_BRANCH_LEAN, MAX_BRANCH_LEAN)
                    heading = (heading - side * GIVE_WAY * random.nextFloat() * if (isTrunk) 1f else 0.6f).coerceIn(-most, most)
                    val share = if (isMajor) 0.62f + 0.18f * random.nextFloat() else 0.34f + 0.26f * random.nextFloat()
                    val life = when (tip.order) {
                        0 -> ((3f + wait(random, 6f + 8f * forking)) * if (isMajor) MAJOR_LIFE else 1f).toInt()
                        1 -> (2f + wait(random, 4.2f)).toInt()
                        else -> (2f + wait(random, 2.2f)).toInt()
                    }
                    val arm = Tip(
                        tip.x, tip.y, armHeading, tip.order + 1, tip.node,
                        home = armHeading * HOME_SHARE,
                        left = life.coerceAtMost(70),
                        light = tip.light * share,
                        branch = branches++,
                        lastSide = side
                    )
                    tips += arm
                }

                val length = STEP * kotlin.math.exp(gaussian(random) * 0.45f) * if (isTrunk) 1f else 0.92f
                tip.heading = heading
                tip.x += sin(heading) * length
                tip.y += cos(heading) * length
                tip.node = add(tip.x, tip.y, tip.node, tip, step)
                if (!isTrunk) tip.left--

                if (isTrunk) {
                    val isOut = tip.x < -OUTSIDE || tip.x > aspect + OUTSIDE
                    if (tip.y >= ground || isOut && tip.y > 0.5f) landed = true
                }
            }
            tips.removeAll { it.left <= 0 }
        }

        // Light along each branch: from its share at the fork down to a faint tip
        val lengths = IntArray(branches)
        val firstStep = IntArray(branches) { Int.MAX_VALUE }
        for (i in 0 until size) {
            lengths[branch[i]]++
            firstStep[branch[i]] = minOf(firstStep[branch[i]], born[i])
        }
        val level = FloatArray(size)
        val arrival = FloatArray(size)
        // The growth that is watched ends where the channel leaves the picture, not at the ground below it
        var total = step.coerceAtLeast(1)
        for (i in 0 until size) {
            if (branch[i] == 0 && (y[i] > 1f || (x[i] < 0f || x[i] > aspect) && y[i] > 0.5f)) {
                total = born[i].coerceAtLeast(1)
                break
            }
        }
        val struck = FloatArray(size)
        for (i in 0 until size) {
            val b = branch[i]
            level[i] = if (b == 0) 1f else {
                val along = (born[i] - firstStep[b] + 1f) / lengths[b]
                (light[i] * (1f - TIP_FADE * along * sqrt(along))).coerceAtLeast(FAINTEST)
            }
            arrival[i] = (born[i] / total.toFloat()).coerceAtMost(1f)
            // Parents come first, so a branch's fork already has its time
            struck[i] = if (b == 0) 1f - arrival[i] else struck[parent[i]] + (arrival[i] - arrival[parent[i]])
        }
        return BoltShape(
            aspect, size, x.copyOf(size), y.copyOf(size), parent.copyOf(size), order.copyOf(size), level, arrival, struck,
            branch.copyOf(size), branches
        )
    }

    /**
     * How much the other arms turn a tip away, in radians. Charge of the same sign repels, and less
     * with distance; its own last steps do not count, or it could never go straight.
     */
    private fun repulsion(tip: Tip, x: FloatArray, y: FloatArray, parent: IntArray, light: FloatArray, size: Int, recent: IntArray): Float {
        var n = tip.node
        for (k in 0 until RECENT) {
            recent[k] = n
            if (n >= 0) n = parent[n]
        }
        var pushX = 0f
        var pushY = 0f
        for (i in 0 until size) {
            val dx = tip.x - x[i]
            val dy = tip.y - y[i]
            val d2 = dx * dx + dy * dy
            if (d2 > REPEL_REACH * REPEL_REACH || d2 < 1e-8f) continue
            var isOwn = false
            for (k in 0 until RECENT) if (recent[k] == i) isOwn = true
            if (isOwn) continue
            val w = (0.4f + 0.6f * light[i]) / (d2 + REPEL_SOFT)
            pushX += dx * w
            pushY += dy * w
        }
        // Only the part across its way turns it
        val turn = (pushX * cos(tip.heading) - pushY * sin(tip.heading)) * REPEL_GAIN
        return turn.coerceIn(-REPEL_MOST, REPEL_MOST)
    }

    internal fun gaussian(random: Random): Float {
        val u = 1f - random.nextFloat()
        return sqrt(-2f * ln(u)) * cos(2f * PI.toFloat() * random.nextFloat())
    }

    /** An exponential wait: many short, a few long. */
    private fun wait(random: Random, mean: Float): Float = -mean * ln(1f - random.nextFloat())

    /** A plain turn and a sharp one, in radians, and how often it is sharp. */
    private const val TURN = 0.13f
    private const val SHARP_TURN = 0.75f
    private const val SHARP_SHARE = 0.14f

    /** How far a run's course lies from the way to the ground, for the channel and for a branch. */
    private const val COURSE = 0.55f
    private const val BRANCH_COURSE = 0.4f

    /** How strongly the field turns the channel towards the ground, and a branch towards its own way. */
    private const val TRUNK_PULL = 0.3f
    private const val BRANCH_PULL = 0.2f
    private const val MAX_TARGET_LEAN = 0.85f

    /** A branch keeps this much of the lean it left with. */
    private const val HOME_SHARE = 0.55f

    /** Chance of a fork in a step of the channel, of a branch and of a branch's branch, at full forking. */
    private val FORK_CHANCE = floatArrayOf(0.30f, 0.16f, 0.08f, 0f)

    /** The arm that goes on turns away from the new one by up to this. */
    private const val GIVE_WAY = 0.38f

    /** A few branches rival the channel: brighter, and much longer. */
    private const val MAJOR_SHARE = 0.14f
    private const val MAJOR_LIFE = 2.6f

    private const val TIP_FADE = 0.72f
    private const val FAINTEST = 0.10f

    private const val RECENT = 7
    private const val REPEL_REACH = 0.075f
    private const val REPEL_SOFT = 0.0004f
    private const val REPEL_GAIN = 0.0016f
    private const val REPEL_MOST = 0.32f

    /** The channel stays this far from the sides, and counts as gone this far beyond them. */
    private const val WALL = 0.07f
    private const val OUTSIDE = 0.1f

    /** How far above and beside the box a tip starts to turn away, and how hard. */
    private const val CLEAR_AHEAD = 0.1f
    private const val CLEAR_BESIDE = 0.02f
    private const val CLEAR_LEAN = 0.9f
}

/**
 * A discharge that stays inside the cloud: a short channel that runs along the bank and is never
 * seen itself. Only its light comes out, see [CloudScatter].
 */
internal object CloudDischarge {
    /**
     * [reach] is how far it runs, in heights. It starts at [x], [y] and crawls to one side, so
     * that the pulses of one flash can light one stretch of it after another.
     */
    fun grow(seed: Long, aspect: Float, x: Float, y: Float, reach: Float): BoltShape {
        val random = Random(seed)
        val steps = (reach / StepLeader.STEP).toInt().coerceIn(3, 40)
        val most = steps * 3 + 2
        val xs = FloatArray(most)
        val ys = FloatArray(most)
        val parent = IntArray(most)
        val order = IntArray(most)
        val level = FloatArray(most)
        val arrival = FloatArray(most)
        val branch = IntArray(most)
        var size = 1
        var branches = 1
        xs[0] = x; ys[0] = y; parent[0] = -1; level[0] = 1f
        // Mostly sideways, a little up or down
        var heading = (if (random.nextBoolean()) 1f else -1f) * (PI.toFloat() / 2f) + StepLeader.gaussian(random) * 0.35f
        var at = 0
        for (s in 1..steps) {
            heading += StepLeader.gaussian(random) * 0.34f
            val length = StepLeader.STEP * (0.7f + 0.6f * random.nextFloat())
            xs[size] = xs[at] + sin(heading) * length
            ys[size] = ys[at] + cos(heading) * length * 0.6f
            parent[size] = at
            level[size] = 1f
            arrival[size] = s / steps.toFloat()
            at = size++
            // Short spurs, as an anvil crawler has
            if (random.nextFloat() < 0.3f && size < most - 3) {
                val spur = heading + (if (random.nextBoolean()) 1f else -1f) * (0.5f + 0.7f * random.nextFloat())
                var from = at
                val id = branches++
                repeat(1 + random.nextInt(2)) {
                    xs[size] = xs[from] + sin(spur) * length
                    ys[size] = ys[from] + cos(spur) * length * 0.6f
                    parent[size] = from
                    order[size] = 1
                    level[size] = 0.5f
                    arrival[size] = s / steps.toFloat()
                    branch[size] = id
                    from = size++
                }
            }
        }
        return BoltShape(
            aspect, size, xs.copyOf(size), ys.copyOf(size), parent.copyOf(size), order.copyOf(size),
            level.copyOf(size), arrival.copyOf(size), FloatArray(size), branch.copyOf(size), branches
        )
    }
}

/** The angle of a step from straight down, in radians: 0 down, a quarter turn sideways. */
internal fun BoltShape.leanOf(step: Int): Float {
    val from = parent[step]
    if (from < 0) return 0f
    return abs(atan2(x[step] - x[from], y[step] - y[from]))
}
