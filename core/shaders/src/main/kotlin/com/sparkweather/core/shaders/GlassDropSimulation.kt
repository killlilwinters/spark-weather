package com.sparkweather.core.shaders

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How the fall is shared between the picture and the way out of the glass, towards whoever looks
 * at it. [ScreenGravity.Down.z] is 1 with the screen facing the ground.
 *
 * Only that side counts. Upright, leaning back or lying on its back, a phone shows rain exactly as
 * it always did: nothing comes towards the viewer and nothing lands on the glass.
 */
internal object DropTilt {
    /** About 7 degrees past upright. A phone held upright never quite is, and must not start it. */
    const val DEAD_ZONE = 0.12f

    /** Over this much more the effect comes in, so that it never starts with a jump. */
    private const val EASE_IN = 0.20f

    /** The share of the fall, 0..1, that goes out of the glass. */
    fun towards(z: Float): Float =
        if (z <= DEAD_ZONE) 0f else min(z, 1f) * SkyMath.smoothstep(DEAD_ZONE, DEAD_ZONE + EASE_IN, z)

    /** What is left of a streak's length and speed in the picture: seen end on, it is a point. */
    fun foreshortening(towards: Float): Float = sqrt((1f - towards * towards).coerceAtLeast(0f))
}

/**
 * The part of gravity that pulls a drop along the glass, as a share of all of it.
 *
 * With the screen turned to the ground it is what physics says, and is nothing on a level phone.
 * Upright and tipped back there is no physics to follow, because rain keeps falling down such a
 * picture however far back it leans: there the pull is whole, and points where the picture's rain
 * falls. The two meet on an upright phone, so drops never jump as it is turned through.
 */
internal class DropPull {
    var x = 0f
        private set
    var y = 1f
        private set

    /** The last direction that was clear enough to tell, kept while the phone lies level. */
    private var keptX = 0f
    private var keptY = 1f

    fun set(downX: Float, downY: Float, downZ: Float) {
        if (downZ >= 0f) {
            x = downX
            y = downY
            if (hypot(downX, downY) >= CLEAR) keep(downX, downY)
            return
        }
        // On its back a phone has no way down to speak of. As one appears it is turned to, not
        // jumped to.
        val along = hypot(downX, downY)
        val clear = SkyMath.smoothstep(UNCLEAR, CLEAR, along)
        var towardsX = keptX
        var towardsY = keptY
        if (clear > 0f) {
            towardsX += (downX / along - keptX) * clear
            towardsY += (downY / along - keptY) * clear
            val length = hypot(towardsX, towardsY)
            if (length > 1e-3f) {
                towardsX /= length
                towardsY /= length
            } else {
                towardsX = keptX
                towardsY = keptY
            }
        }
        x = towardsX
        y = towardsY
        if (clear >= 1f) keep(downX, downY)
    }

    private fun keep(downX: Float, downY: Float) {
        val along = hypot(downX, downY)
        keptX = downX / along
        keptY = downY / along
    }

    private companion object {
        /** Below the first, about 7 degrees from level, the way down is anyone's guess. */
        const val UNCLEAR = 0.12f
        const val CLEAR = 0.30f
    }
}

/**
 * Water on the inside of the screen: raindrops that splash on it, snowflakes that land and melt,
 * and the drops they leave, which sit, slide, join and dry.
 *
 * Lengths are dp and volumes dp³, so a drop is the same size on every screen. A drop is a
 * spherical cap of contact angle [CONTACT_DEG], whose volume gives its radius on the glass.
 *
 * What holds a drop is the contact line, which grows with its radius; what pulls is its weight,
 * which grows with the cube. So a drop slides once [SLIDES_FROM_DP]² < pull × radius², big ones
 * first, and tiny ones never. The glass is not even ([roughness]): a sliding drop slows, stops at a
 * rough place and breaks loose again. It leaves beads behind, takes in what it meets, and is faster
 * the more it has taken in.
 *
 * Stepped at [STEP_S] whatever the frame rate. Nothing is allocated after construction.
 */
internal class GlassDropSimulation(seed: Int = 0x0D120B5) {
    var width = 0f
        private set
    var height = 0f
        private set

    // --- Drops -------------------------------------------------------------------------------
    val live = BooleanArray(MAX_DROPS)
    val x = FloatArray(MAX_DROPS)
    val y = FloatArray(MAX_DROPS)
    val vx = FloatArray(MAX_DROPS)
    val vy = FloatArray(MAX_DROPS)
    val volume = FloatArray(MAX_DROPS)

    /** Radius on the glass of the drop at rest. */
    val radius = FloatArray(MAX_DROPS)

    /** How much wider than at rest the drop is right now, as a share: a splash flattens it, then it rings. */
    val wobble = FloatArray(MAX_DROPS)
    private val wobbleSpeed = FloatArray(MAX_DROPS)

    /** 1 at the moment of a hit, 0 a moment later: the crown of the splash. */
    val crown = FloatArray(MAX_DROPS)

    /** 0 at rest, 1 running fast: how far the drop is drawn out behind itself. */
    val stretch = FloatArray(MAX_DROPS)

    /** Unit vector of the way it last moved. */
    val dirX = FloatArray(MAX_DROPS)
    val dirY = FloatArray(MAX_DROPS)

    /** A bead left by a sliding drop starts as a piece of its trail, 1, and pulls itself round, 0. */
    val drawnOut = FloatArray(MAX_DROPS)

    /** A drop just taken in: where it was, seen from this one, how wide, and how much of it still shows. */
    val gulpX = FloatArray(MAX_DROPS)
    val gulpY = FloatArray(MAX_DROPS)
    val gulpRadius = FloatArray(MAX_DROPS)
    val gulp = FloatArray(MAX_DROPS)

    /** Makes each outline its own. */
    val shape = IntArray(MAX_DROPS)

    private val grip = FloatArray(MAX_DROPS)
    private val stuckFor = FloatArray(MAX_DROPS)
    private val sinceBead = FloatArray(MAX_DROPS)
    private val nextBead = FloatArray(MAX_DROPS)
    private val isFed = BooleanArray(MAX_DROPS)
    private val isMoving = BooleanArray(MAX_DROPS)

    // --- Droplets thrown out by a splash, in flight just above the glass ------------------------
    val sprayLive = BooleanArray(MAX_SPRAY)
    val sprayX = FloatArray(MAX_SPRAY)
    val sprayY = FloatArray(MAX_SPRAY)
    private val sprayVx = FloatArray(MAX_SPRAY)
    private val sprayVy = FloatArray(MAX_SPRAY)
    private val sprayLeft = FloatArray(MAX_SPRAY)
    private val sprayVolume = FloatArray(MAX_SPRAY)

    // --- Hits too small to leave a drop: a ring that is gone at once ---------------------------
    val rippleLive = BooleanArray(MAX_RIPPLES)
    val rippleX = FloatArray(MAX_RIPPLES)
    val rippleY = FloatArray(MAX_RIPPLES)

    /** 0 as it hits, 1 gone. */
    val rippleAge = FloatArray(MAX_RIPPLES)
    private var rippleCursor = 0

    // --- Snowflakes on the glass ---------------------------------------------------------------
    val flakeLive = BooleanArray(MAX_FLAKES)
    val flakeX = FloatArray(MAX_FLAKES)
    val flakeY = FloatArray(MAX_FLAKES)

    /** Length of an arm as it landed. */
    val flakeArm = FloatArray(MAX_FLAKES)

    /** True for a flake with an arm pointing up, false for one lying across. */
    val flakeUpright = BooleanArray(MAX_FLAKES)

    /** 0 touching the glass, 1 lying on it. */
    val flakeSettled = FloatArray(MAX_FLAKES)

    /** The water still frozen in it, and all the water it brought. */
    val flakeIce = FloatArray(MAX_FLAKES)
    val flakeWater = FloatArray(MAX_FLAKES)
    private val flakeAge = FloatArray(MAX_FLAKES)
    private val flakeHold = FloatArray(MAX_FLAKES)
    private val flakeMelt = FloatArray(MAX_FLAKES)
    private val flakeDrop = IntArray(MAX_FLAKES)

    // --- Hits to be felt, until [takeHits] ------------------------------------------------------
    var hitCount = 0
        private set
    val hitStrength = FloatArray(MAX_HITS)
    val hitIsSnow = BooleanArray(MAX_HITS)

    /** Water that has dried up and water that ran off an edge, for whoever keeps the books. */
    var dried = 0f
        private set
    var ranOff = 0f
        private set

    /** True while something moves or changes shape: there is a new picture every frame. */
    var isBusy = false
        private set

    /** True while there is anything at all on the glass. */
    var hasWater = false
        private set

    var dropCount = 0
        private set

    /** Those of them that are drops to look at, and not the beads of a trail or a splash. */
    var fullDrops = 0
        private set

    private val rng = FastRandom(seed)
    private var owed = 0f

    /** The size of the glass. Another one is another picture, turned or cut, and starts dry. */
    fun resize(widthDp: Float, heightDp: Float) {
        if (widthDp == width && heightDp == height) return
        if (width > 0f) clear()
        width = widthDp
        height = heightDp
    }

    /** Everything on the glass, in the air above it and still frozen. */
    fun water(): Float {
        var sum = 0f
        for (i in 0 until MAX_DROPS) if (live[i]) sum += volume[i]
        for (i in 0 until MAX_SPRAY) if (sprayLive[i]) sum += sprayVolume[i]
        for (i in 0 until MAX_FLAKES) if (flakeLive[i]) sum += flakeIce[i]
        return sum
    }

    fun isSliding(i: Int): Boolean = live[i] && isMoving[i]

    fun clear() {
        live.fill(false)
        sprayLive.fill(false)
        rippleLive.fill(false)
        flakeLive.fill(false)
        hitCount = 0
        owed = 0f
        isBusy = false
        hasWater = false
        dropCount = 0
        fullDrops = 0
    }

    /** Forgets the hits that were to be felt, once they have been. */
    fun takeHits() {
        hitCount = 0
    }

    // ------------------------------------------------------------------------------------ Hits

    /**
     * A raindrop hits the glass at ([px], [py]). [strength], 0..1, is how heavy the rain is: it
     * sets the size of the drop, how far it splashes and how much it throws out.
     */
    fun rainHit(px: Float, py: Float, strength: Float) {
        val force = strength.coerceIn(0f, 1f)
        val size = (HIT_RADIUS_LIGHT + (HIT_RADIUS_HEAVY - HIT_RADIUS_LIGHT) * force) * rng.range(0.78f, 1.22f)
        var water = CAP_VOLUME * size * size * size

        val thrown = (1f + force * 4.5f * rng.next() + rng.next()).toInt()
        val turn = rng.next() * TWO_PI
        for (n in 0 until thrown) {
            val part = water * rng.range(0.006f, 0.02f)
            val angle = turn + (n + rng.range(-0.3f, 0.3f)) * TWO_PI / thrown
            val speed = rng.range(SPRAY_SLOW, SPRAY_FAST) * (0.6f + 0.6f * force)
            if (spray(px + cos(angle) * size, py + sin(angle) * size, cos(angle) * speed, sin(angle) * speed, part)) {
                water -= part
            }
        }

        val into = dropAt(px, py)
        val splash = SPLASH_WIDER * (0.55f + 0.45f * force)
        if (into >= 0) {
            val before = volume[into]
            // Lands where the two would balance, as one drop
            x[into] = (x[into] * before + px * water) / (before + water)
            y[into] = (y[into] * before + py * water) / (before + water)
            setVolume(into, before + water)
            wobble[into] = max(wobble[into], splash * cbrt(water / (before + water)))
            crown[into] = 1f
            stuckFor[into] = 0f
        } else {
            val i = newDrop(px, py, water)
            if (i < 0) return
            wobble[i] = splash
            crown[i] = 1f
        }
        feel(0.35f + 0.65f * force * rng.range(0.35f, 1f), isSnow = false)
    }

    /** A drop of [radius] at rest at ([px], [py]), as if it had always been there. Returns it, or -1. */
    fun place(px: Float, py: Float, radius: Float): Int = newDrop(px, py, CAP_VOLUME * radius * radius * radius)

    /** A hit that leaves nothing behind: one of the many drops of a downpour, seen for a moment. */
    fun ripple(px: Float, py: Float) {
        val i = rippleCursor
        rippleCursor = (i + 1) % MAX_RIPPLES
        rippleLive[i] = true
        rippleX[i] = px
        rippleY[i] = py
        rippleAge[i] = 0f
        isBusy = true
        hasWater = true
    }

    /** One of the small drops of a downpour is felt, softly, though it leaves nothing. */
    fun patter() = feel(rng.range(0.1f, 0.45f), isSnow = false)

    /** A snowflake lands at ([px], [py]). [size], 0..1, from a small flake to a large one. */
    fun snowHit(px: Float, py: Float, size: Float) {
        var i = -1
        for (n in 0 until MAX_FLAKES) if (!flakeLive[n]) { i = n; break }
        if (i < 0) return
        val arm = (FLAKE_ARM_SMALL + (FLAKE_ARM_LARGE - FLAKE_ARM_SMALL) * size.coerceIn(0f, 1f)) * rng.range(0.9f, 1.1f)
        val into = dropAt(px, py)
        // Snow is mostly air: the drop it leaves is much smaller than the flake
        val drop = arm * FLAKE_DROP_RADIUS
        flakeLive[i] = true
        flakeX[i] = px
        flakeY[i] = py
        flakeArm[i] = arm
        flakeUpright[i] = rng.next() < 0.6f
        flakeSettled[i] = 0f
        flakeWater[i] = CAP_VOLUME * drop * drop * drop
        flakeIce[i] = flakeWater[i]
        flakeAge[i] = 0f
        // On water it has no dry glass to lie on, and goes at once
        flakeHold[i] = if (into >= 0) 0.05f else rng.range(FLAKE_HOLD_SHORT, FLAKE_HOLD_LONG)
        flakeMelt[i] = (if (into >= 0) 0.3f else 1f) * rng.range(FLAKE_MELT_SHORT, FLAKE_MELT_LONG)
        flakeDrop[i] = into
        if (into >= 0) isFed[into] = true
        isBusy = true
        hasWater = true
        feel(0.3f + 0.7f * size, isSnow = true)
    }

    private fun feel(strength: Float, isSnow: Boolean) {
        if (hitCount == MAX_HITS) return
        hitStrength[hitCount] = strength
        hitIsSnow[hitCount] = isSnow
        hitCount++
    }

    /** The drop that covers ([px], [py]), or -1. */
    private fun dropAt(px: Float, py: Float): Int {
        var found = -1
        var nearest = Float.MAX_VALUE
        for (i in 0 until MAX_DROPS) {
            if (!live[i]) continue
            val dx = px - x[i]
            val dy = py - y[i]
            val d2 = dx * dx + dy * dy
            val reach = radius[i] * LANDS_ON
            if (d2 < reach * reach && d2 < nearest) {
                nearest = d2
                found = i
            }
        }
        return found
    }

    private fun newDrop(px: Float, py: Float, water: Float): Int {
        var i = -1
        for (n in 0 until MAX_DROPS) if (!live[n]) { i = n; break }
        if (i < 0) {
            // Full: a bead gives way to anything clearly bigger
            var least = Float.MAX_VALUE
            for (n in 0 until MAX_DROPS) {
                if (!isFed[n] && volume[n] < least) {
                    least = volume[n]
                    i = n
                }
            }
            if (i < 0 || least * 8f > water) return -1
            dried += volume[i]
            release(i)
        }
        live[i] = true
        x[i] = px
        y[i] = py
        vx[i] = 0f
        vy[i] = 0f
        wobble[i] = 0f
        wobbleSpeed[i] = 0f
        crown[i] = 0f
        stretch[i] = 0f
        dirX[i] = 0f
        dirY[i] = 1f
        drawnOut[i] = 0f
        gulp[i] = 0f
        shape[i] = (rng.next() * 0x7FFFFF).toInt()
        grip[i] = rng.range(GRIP_LEAST, GRIP_MOST)
        stuckFor[i] = 0f
        sinceBead[i] = 0f
        nextBead[i] = rng.range(BEAD_EVERY_LEAST, BEAD_EVERY_MOST)
        isFed[i] = false
        isMoving[i] = false
        setVolume(i, water)
        isBusy = true
        hasWater = true
        return i
    }

    private fun setVolume(i: Int, water: Float) {
        volume[i] = water
        radius[i] = cbrt(water / CAP_VOLUME)
    }

    private fun release(i: Int) {
        live[i] = false
        isFed[i] = false
        isMoving[i] = false
        for (f in 0 until MAX_FLAKES) if (flakeLive[f] && flakeDrop[f] == i) flakeDrop[f] = -1
    }

    private fun spray(px: Float, py: Float, speedX: Float, speedY: Float, water: Float): Boolean {
        for (i in 0 until MAX_SPRAY) {
            if (sprayLive[i]) continue
            sprayLive[i] = true
            sprayX[i] = px
            sprayY[i] = py
            sprayVx[i] = speedX
            sprayVy[i] = speedY
            sprayLeft[i] = rng.range(SPRAY_FLIGHT_SHORT, SPRAY_FLIGHT_LONG)
            sprayVolume[i] = water
            return true
        }
        return false
    }

    // ------------------------------------------------------------------------------------ Time

    /** Moves everything on by [seconds], pulled along the glass by ([pullX], [pullY]), see [DropPull]. */
    fun step(seconds: Float, pullX: Float, pullY: Float) {
        owed += seconds.coerceIn(0f, LONGEST_FRAME_S)
        while (owed >= STEP_S) {
            owed -= STEP_S
            advance(STEP_S, pullX, pullY)
        }
    }

    private fun advance(dt: Float, pullX: Float, pullY: Float) {
        var busy = false
        val pull = hypot(pullX, pullY)
        val downX = if (pull > 1e-4f) pullX / pull else 0f
        val downY = if (pull > 1e-4f) pullY / pull else 0f
        // A crowded glass dries faster, so that the screen stays usable in a long downpour
        val dryness = 1f + max(dropCount - CROWDED, 0) * CROWDED_DRIES

        for (i in 0 until MAX_DROPS) {
            if (!live[i]) continue

            // The ring of a splash: a spring around the width at rest
            if (wobble[i] != 0f || wobbleSpeed[i] != 0f) {
                wobbleSpeed[i] += (-RING * RING * wobble[i] - 2f * RING_DAMPING * RING * wobbleSpeed[i]) * dt
                wobble[i] += wobbleSpeed[i] * dt
                if (abs(wobble[i]) < 0.004f && abs(wobbleSpeed[i]) < 0.08f) {
                    wobble[i] = 0f
                    wobbleSpeed[i] = 0f
                }
                busy = true
            }
            if (crown[i] > 0f) {
                crown[i] = max(crown[i] - dt / CROWN_S, 0f)
                busy = true
            }
            if (gulp[i] > 0f) {
                gulp[i] = max(gulp[i] - dt / GULP_S, 0f)
                busy = true
            }
            if (drawnOut[i] > 0f) {
                drawnOut[i] = max(drawnOut[i] - dt / BEAD_ROUNDS_S, 0f)
                busy = true
            }

            if (!isFed[i]) {
                val r = radius[i]
                val shrinks = (DRIES + DRIES_SMALL / (1f + r * r / (DRIES_SMALL_UP_TO * DRIES_SMALL_UP_TO))) * dryness
                val next = r - shrinks * dt
                if (next < GONE_BELOW) {
                    dried += volume[i]
                    release(i)
                    busy = true
                    continue
                }
                val water = CAP_VOLUME * next * next * next
                dried += volume[i] - water
                volume[i] = water
                radius[i] = next
            }

            val r = radius[i]
            val speed = hypot(vx[i], vy[i])
            val wasMoving = isMoving[i]
            // The hold of the contact line: less once it moves, and less the longer it has strained
            val hold = SLIDES_FROM_DP * SLIDES_FROM_DP * grip[i] * roughness(x[i], y[i]) *
                (if (wasMoving) MOVING_HOLD else 1f) *
                (1f - STRAIN_GIVES * min(stuckFor[i] / STRAIN_S, 1f))
            val excess = if (r < NEVER_SLIDES_BELOW) -1f else pull * r * r - hold
            if (excess > 0f) {
                val pace = MOBILITY * excess / r
                // Glass has easier ways and harder ones: a drop wanders a little as it runs
                val side = (dropNoise(x[i] / WANDER_EVERY + 31.7f, y[i] / WANDER_EVERY + 5.3f) - 0.5f) * 2f * WANDER
                val gain = 1f - exp(-dt / PICKS_UP_S)
                vx[i] += (pace * (downX - downY * side) - vx[i]) * gain
                vy[i] += (pace * (downY + downX * side) - vy[i]) * gain
                stuckFor[i] = 0f
                isMoving[i] = true
            } else if (wasMoving) {
                val keep = exp(-dt / STOPS_S)
                vx[i] *= keep
                vy[i] *= keep
                if (speed < AT_REST) {
                    vx[i] = 0f
                    vy[i] = 0f
                    isMoving[i] = false
                }
            } else if (r >= NEVER_SLIDES_BELOW && pull > 0.02f) {
                stuckFor[i] += dt
            }

            if (isMoving[i]) {
                busy = true
                x[i] += vx[i] * dt
                y[i] += vy[i] * dt
                val now = hypot(vx[i], vy[i])
                if (now > AT_REST) {
                    dirX[i] = vx[i] / now
                    dirY[i] = vy[i] / now
                    leaveTrail(i, now * dt)
                }
                stretch[i] += (min(now / STRETCHED_AT, 1f) - stretch[i]) * (1f - exp(-dt / STRETCHES_S))
                val past = radius[i] * PAST_THE_EDGE
                if (x[i] < -past || x[i] > width + past || y[i] < -past || y[i] > height + past) {
                    ranOff += volume[i]
                    release(i)
                    continue
                }
            } else if (stretch[i] > 0f) {
                stretch[i] = if (stretch[i] < 0.01f) 0f else stretch[i] * exp(-dt / STRETCHES_S)
                busy = true
            }
        }

        join()
        busy = stepSpray(dt) or busy
        busy = stepFlakes(dt) or busy
        var ripples = false
        for (i in 0 until MAX_RIPPLES) {
            if (!rippleLive[i]) continue
            rippleAge[i] += dt / RIPPLE_S
            if (rippleAge[i] >= 1f) rippleLive[i] = false else ripples = true
        }

        var flakes = false
        for (i in 0 until MAX_FLAKES) if (flakeLive[i]) flakes = true
        var inFlight = false
        for (i in 0 until MAX_SPRAY) if (sprayLive[i]) inFlight = true
        var count = 0
        var full = 0
        for (i in 0 until MAX_DROPS) {
            if (!live[i]) continue
            count++
            if (radius[i] >= NEVER_SLIDES_BELOW) full++
        }
        dropCount = count
        fullDrops = full
        isBusy = busy || ripples
        hasWater = count > 0 || flakes || inFlight || ripples
    }

    /** A sliding drop pays for its trail with its own water. */
    private fun leaveTrail(i: Int, moved: Float) {
        sinceBead[i] += moved
        if (sinceBead[i] < nextBead[i]) return
        sinceBead[i] = 0f
        val r = radius[i]
        nextBead[i] = rng.range(BEAD_EVERY_LEAST, BEAD_EVERY_MOST) + 0.5f * r
        val bead = min(rng.range(BEAD_RADIUS_LEAST, BEAD_RADIUS_MOST) + 0.05f * r, 0.42f * r)
        val water = CAP_VOLUME * bead * bead * bead
        if (volume[i] - water < CAP_VOLUME * NEVER_SLIDES_BELOW * NEVER_SLIDES_BELOW * NEVER_SLIDES_BELOW) return
        // Behind it, a little to one side: a trail is never a ruled line
        val back = r * (0.95f + 0.9f * stretch[i]) + bead
        val side = rng.range(-0.25f, 0.25f) * r
        val n = newDrop(x[i] - dirX[i] * back - dirY[i] * side, y[i] - dirY[i] * back + dirX[i] * side, water)
        if (n < 0) return
        setVolume(i, volume[i] - water)
        dirX[n] = dirX[i]
        dirY[n] = dirY[i]
        drawnOut[n] = 1f
        // Lies in the wet of the trail and will not be the first to move
        grip[n] = GRIP_MOST * 1.5f
    }

    /** Drops that touch become one. */
    private fun join() {
        for (i in 0 until MAX_DROPS) {
            if (!live[i] || !(isMoving[i] || wobble[i] != 0f || isFed[i])) continue
            for (j in 0 until MAX_DROPS) {
                if (j == i || !live[j]) continue
                val dx = x[j] - x[i]
                val dy = y[j] - y[i]
                val reach = (radius[i] * (1f + max(wobble[i], 0f)) + radius[j] * (1f + max(wobble[j], 0f))) * TOUCHING
                if (dx * dx + dy * dy >= reach * reach) continue
                // A bead in the wake of the drop that left it stays there
                if (drawnOut[j] > 0f || drawnOut[i] > 0f) continue
                if (volume[i] >= volume[j]) {
                    swallow(i, j)
                } else {
                    swallow(j, i)
                    break
                }
            }
        }
    }

    private fun swallow(big: Int, small: Int) {
        val a = volume[big]
        val b = volume[small]
        val all = a + b
        val nx = (x[big] * a + x[small] * b) / all
        val ny = (y[big] * a + y[small] * b) / all
        gulpX[big] = x[small] - nx
        gulpY[big] = y[small] - ny
        gulpRadius[big] = radius[small]
        gulp[big] = 1f
        x[big] = nx
        y[big] = ny
        // What moved keeps moving, with more to carry
        vx[big] = (vx[big] * a + vx[small] * b) / all
        vy[big] = (vy[big] * a + vy[small] * b) / all
        isMoving[big] = isMoving[big] || isMoving[small]
        wobbleSpeed[big] += JOIN_KICK * cbrt(b / all)
        if (wobble[big] == 0f) wobble[big] = 0.001f
        stuckFor[big] = 0f
        setVolume(big, all)
        val wasFed = isFed[small]
        for (f in 0 until MAX_FLAKES) if (flakeLive[f] && flakeDrop[f] == small) flakeDrop[f] = big
        release(small)
        isFed[big] = isFed[big] || wasFed
    }

    private fun stepSpray(dt: Float): Boolean {
        var any = false
        for (i in 0 until MAX_SPRAY) {
            if (!sprayLive[i]) continue
            any = true
            sprayX[i] += sprayVx[i] * dt
            sprayY[i] += sprayVy[i] * dt
            val keep = exp(-dt / SPRAY_SLOWS_S)
            sprayVx[i] *= keep
            sprayVy[i] *= keep
            sprayLeft[i] -= dt
            if (sprayLeft[i] > 0f) continue
            sprayLive[i] = false
            val isOnGlass = sprayX[i] >= 0f && sprayX[i] <= width && sprayY[i] >= 0f && sprayY[i] <= height
            val into = if (isOnGlass) dropAt(sprayX[i], sprayY[i]) else -1
            when {
                !isOnGlass -> ranOff += sprayVolume[i]
                into >= 0 -> setVolume(into, volume[into] + sprayVolume[i])
                newDrop(sprayX[i], sprayY[i], sprayVolume[i]) < 0 -> dried += sprayVolume[i]
            }
        }
        return any
    }

    private fun stepFlakes(dt: Float): Boolean {
        var any = false
        for (i in 0 until MAX_FLAKES) {
            if (!flakeLive[i]) continue
            flakeAge[i] += dt
            if (flakeSettled[i] < 1f) {
                flakeSettled[i] = min(flakeSettled[i] + dt / FLAKE_SETTLES_S, 1f)
                any = true
            }
            val since = flakeAge[i] - flakeHold[i]
            if (since <= 0f) continue
            any = true
            val frozen = flakeWater[i] * (1f - min(since / flakeMelt[i], 1f))
            val melted = flakeIce[i] - frozen
            var drop = flakeDrop[i]
            if (drop < 0 || !live[drop]) {
                drop = newDrop(flakeX[i], flakeY[i], melted)
                // No room for its drop yet: it stays frozen a little longer
                if (drop < 0) continue
                flakeDrop[i] = drop
                // Too small to count as a hit, and must not dry while it grows
                grip[drop] = GRIP_MOST
            } else {
                setVolume(drop, volume[drop] + melted)
            }
            isFed[drop] = true
            flakeIce[i] = frozen
            if (frozen <= 0f) {
                flakeLive[i] = false
                var others = false
                for (f in 0 until MAX_FLAKES) if (flakeLive[f] && flakeDrop[f] == drop) others = true
                if (!others) isFed[drop] = false
            }
        }
        return any
    }

    /** How hard the glass holds at a place, around 1: smooth here, rough there. */
    private fun roughness(px: Float, py: Float): Float =
        ROUGH_LEAST + (ROUGH_MOST - ROUGH_LEAST) * dropNoise(px / ROUGH_EVERY, py / ROUGH_EVERY)

    companion object {
        const val MAX_DROPS = 128
        const val MAX_SPRAY = 40
        const val MAX_RIPPLES = 48
        const val MAX_FLAKES = 16
        const val MAX_HITS = 8

        /** 120 steps a second: fine enough for a drop to stop and start within a cell. */
        const val STEP_S = 1f / 120f
        private const val LONGEST_FRAME_S = 0.05f
        private const val TWO_PI = 6.2831855f

        /**
         * Water on glass that has been handled: steeper than on clean glass, which makes the rim
         * of a drop dark, as it is on a window. Its sine and cosine, and the volume of a cap of
         * radius 1 on the glass: π(2 - 3cos + cos³) / (3 sin³).
         */
        const val CONTACT_DEG = 52f
        const val CONTACT_SIN = 0.7880f
        const val CONTACT_COS = 0.6157f
        const val CAP_VOLUME = 0.8257f

        /** Radius from which a drop slides down an upright screen. The square of it is the hold. */
        const val SLIDES_FROM_DP = 6.6f

        /** Below this nothing ever moves a drop: it dries where it is. */
        const val NEVER_SLIDES_BELOW = 4.2f

        /** A drop the size of the hold slides with this many dp a second for each dp² of excess pull per dp. */
        private const val MOBILITY = 72f

        /** The hold differs from drop to drop, and from place to place on the glass. */
        private const val GRIP_LEAST = 0.8f
        private const val GRIP_MOST = 1.3f
        private const val ROUGH_LEAST = 0.55f
        private const val ROUGH_MOST = 1.6f
        private const val ROUGH_EVERY = 26f

        /** A moving contact line holds less than one at rest, which is what makes a drop stick and slip. */
        private const val MOVING_HOLD = 0.72f

        /** A stuck drop under strain creeps: after [STRAIN_S] it holds this much less. */
        private const val STRAIN_GIVES = 0.4f
        private const val STRAIN_S = 1.6f

        private const val PICKS_UP_S = 0.16f
        private const val STOPS_S = 0.05f
        private const val AT_REST = 2.5f
        private const val WANDER = 0.3f
        private const val WANDER_EVERY = 34f

        /** Speed at which a drop is drawn out to its full length, dp a second. */
        private const val STRETCHED_AT = 520f
        private const val STRETCHES_S = 0.12f

        /** Gone once this many radii past an edge, where none of it shows. */
        private const val PAST_THE_EDGE = 2.6f

        // A raindrop on the glass: radius in a drizzle and in a downpour
        private const val HIT_RADIUS_LIGHT = 5.8f
        private const val HIT_RADIUS_HEAVY = 11.5f

        /** A hit within this share of a drop's radius goes into it. */
        private const val LANDS_ON = 0.95f

        /** How much wider than at rest a heavy drop is as it hits. */
        private const val SPLASH_WIDER = 0.95f

        /** The ring of a drop, radians a second, and how fast it dies away: it draws in, a little too far, and settles. */
        private const val RING = 62f
        private const val RING_DAMPING = 0.5f
        private const val CROWN_S = 0.11f
        private const val JOIN_KICK = 7f
        private const val GULP_S = 0.16f

        /** Drops join when their edges overlap by this share of their radii. */
        private const val TOUCHING = 0.86f

        private const val SPRAY_SLOW = 120f
        private const val SPRAY_FAST = 380f
        private const val SPRAY_FLIGHT_SHORT = 0.07f
        private const val SPRAY_FLIGHT_LONG = 0.17f
        private const val SPRAY_SLOWS_S = 0.12f
        private const val RIPPLE_S = 0.16f

        // The beads of a trail: how far apart, how big, how long they take to pull themselves round
        private const val BEAD_EVERY_LEAST = 7f
        private const val BEAD_EVERY_MOST = 18f
        private const val BEAD_RADIUS_LEAST = 1.3f
        private const val BEAD_RADIUS_MOST = 2.6f
        private const val BEAD_ROUNDS_S = 0.3f

        /** dp a second that every radius loses, and what the smallest lose on top: a bead is gone in seconds. */
        private const val DRIES = 0.03f
        private const val DRIES_SMALL = 0.5f
        private const val DRIES_SMALL_UP_TO = 3f
        private const val GONE_BELOW = 0.45f

        /** From this many drops on, each further one makes all of them dry faster. */
        private const val CROWDED = 36
        private const val CROWDED_DRIES = 0.12f

        // A snowflake: the length of an arm, and the radius of its drop as a share of that
        private const val FLAKE_ARM_SMALL = 10f
        private const val FLAKE_ARM_LARGE = 16f
        private const val FLAKE_DROP_RADIUS = 0.42f
        private const val FLAKE_SETTLES_S = 0.14f
        private const val FLAKE_HOLD_SHORT = 0.5f
        private const val FLAKE_HOLD_LONG = 1.2f
        private const val FLAKE_MELT_SHORT = 1.5f
        private const val FLAKE_MELT_LONG = 2.6f
    }
}

private fun dropHash(ix: Int, iy: Int): Float {
    var h = ix * 374761393 + iy * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

/** Smooth noise, 0..1, the same at the same place every time. */
internal fun dropNoise(px: Float, py: Float): Float {
    val fx = floor(px)
    val fy = floor(py)
    val ix = fx.toInt()
    val iy = fy.toInt()
    val tx = (px - fx).let { it * it * (3f - 2f * it) }
    val ty = (py - fy).let { it * it * (3f - 2f * it) }
    val top = dropHash(ix, iy) + (dropHash(ix + 1, iy) - dropHash(ix, iy)) * tx
    val bottom = dropHash(ix, iy + 1) + (dropHash(ix + 1, iy + 1) - dropHash(ix, iy + 1)) * tx
    return top + (bottom - top) * ty
}
