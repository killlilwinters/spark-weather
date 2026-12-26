package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The surface of a sea with waves of a given height, as it really moves: some thousands of wave trains
 * of every length that wind raises (Pierson and Moskowitz), each at the speed that deep water gives its
 * length, and with the water going round in circles, which makes crests sharp and troughs flat. Added up
 * by Fourier transforms, as Tessendorf does it ("Simulating Ocean Water").
 *
 * The periods are rounded to whole parts of [loopS], so the sea is after that time exactly what it was.
 */
class SeaSurface(val heightM: Float, seed: Int, val loopS: Float) {
    /** Length of the highest waves. Steep, as near a coast: a grown ocean swell would hardly show. */
    val peakM: Float = max(LEAST_PEAK_M, heightM * PEAK_TO_HEIGHT)

    // Three sheets of water, each for waves too short for the one before it. Their sizes have no common
    // measure, so that the eye finds no repeating pattern.
    internal val sheets: List<Sheet>

    init {
        val random = SeaRandom(seed)
        val long = peakM * 5f
        val sizes = floatArrayOf(long, long / 5.63f, long / 37.7f)
        val cuts = floatArrayOf(0f, wave(sizes[1]) * 5f, wave(sizes[2]) * 5f, Float.MAX_VALUE)
        sheets = sizes.mapIndexed { i, size -> Sheet(128, size, cuts[i], cuts[i + 1], random) }
        // The significant height is four times the standard deviation of the surface
        val variance = sheets.sumOf { it.variance.toDouble() }
        val scale = (heightM / 4f / sqrt(variance)).toFloat()
        sheets.forEach { it.scale(scale) }
        // Foam starts where the circling water is about to fold over itself
        sheets[0].prepareFoam(breaking(heightM))
    }

    /** Works out the water at [t], a share of the loop. The sheets know nothing of each other, so [atOnce] they take a thread each. */
    fun moveTo(t: Float, atOnce: Boolean = false) {
        if (atOnce) sheets.parallelStream().forEach { it.moveTo(t) } else sheets.forEach { it.moveTo(t) }
    }

    /** Lets foam form and fade up to the moment [moveTo] went to last. */
    fun foamAfter(seconds: Float) = sheets[0].foamAfter(seconds)

    internal inner class Sheet(val n: Int, val size: Float, from: Float, to: Float, random: SeaRandom) {
        private val step = 2f * PI.toFloat() / size
        private val real = FloatArray(n * n)
        private val imaginary = FloatArray(n * n)
        private val turns = IntArray(n * n)
        var variance = 0f
            private set

        /** The slopes of everything in this sheet, for places too far away to see its waves one by one. */
        var slopeVariance = 0f
            private set

        /**
         * How high the water of a place stands, how steep it is, where it comes from and its foam: [HEIGHT] to
         * [FOAM] of each place side by side. Whoever draws asks for all of them at once, for a million places in
         * no order, and a phone waits longer for memory than it reckons.
         */
        val water = FloatArray(n * n * FIELDS)

        /** False where the waves are too low for it. */
        val hasFoam: Boolean get() = breaksBelow != -1f
        private var fold = FloatArray(0)
        private var breaksBelow = -1f

        private val a = FloatArray(n * n)
        private val b = FloatArray(n * n)
        private val c = FloatArray(n * n)
        private val d = FloatArray(n * n)
        private val fourier = Fourier(n)

        init {
            val peak = wave(peakM)
            for (z in 0 until n) for (x in 0 until n) {
                val kx = signed(x) * step
                val kz = signed(z) * step
                val k = sqrt(kx * kx + kz * kz)
                // Both draws for every wave, so that a sea keeps its waves when its height changes a little
                val u = random.normal()
                val v = random.normal()
                if (k < max(from, step * 0.5f) || k >= to || k > step * n * 0.45f) continue
                val spread = SPREAD_AT_PEAK * min(1f, (peak / k).pow(0.7f)) + 1.2f
                val across = cos(atan2(kx, -kz) / 2f).coerceAtLeast(0f).pow(2f * spread)
                val density = k.pow(-4f) * exp(-1.25f * (peak / k).pow(2)) * across * (2f * spread + 1f)
                val amplitude = sqrt(density) * step
                val i = z * n + x
                real[i] = u * amplitude
                imaginary[i] = v * amplitude
                turns[i] = (sqrt(GRAVITY * k) * loopS / (2f * PI.toFloat())).roundToInt().coerceAtLeast(1)
                variance += amplitude * amplitude
                slopeVariance += amplitude * amplitude * k * k
            }
        }

        fun scale(by: Float) {
            for (i in real.indices) {
                real[i] *= by
                imaginary[i] *= by
            }
            variance *= by * by
            slopeVariance *= by * by
        }

        private fun signed(i: Int) = if (i < n / 2) i else i - n

        fun moveTo(t: Float) {
            // The height of a wave and how far it carries the water along or back, as real numbers in
            // one transform each: hence both halves of every wave
            for (z in 0 until n) for (x in 0 until n) {
                val i = z * n + x
                val j = (n - z) % n * n + (n - x) % n
                var re = 0f
                var im = 0f
                if (turns[i] != 0) {
                    val angle = turns[i] * t
                    val co = SeaTables.cos(angle)
                    val si = SeaTables.sin(angle)
                    re += (real[i] * co + imaginary[i] * si) * 0.5f
                    im += (imaginary[i] * co - real[i] * si) * 0.5f
                }
                if (turns[j] != 0) {
                    val angle = turns[j] * t
                    val co = SeaTables.cos(angle)
                    val si = SeaTables.sin(angle)
                    re += (real[j] * co + imaginary[j] * si) * 0.5f
                    im -= (imaginary[j] * co - real[j] * si) * 0.5f
                }
                val kx = signed(x).toFloat()
                val kz = signed(z).toFloat()
                val k = sqrt(kx * kx + kz * kz).coerceAtLeast(0.5f)
                // i * k/|k| * wave, across and along
                val ox = kx / k * SHARPNESS
                val oz = kz / k * SHARPNESS
                a[i] = re - ox * re
                b[i] = im - ox * im
                c[i] = -im * oz
                d[i] = re * oz
            }
            fourier.inverse(a, b)
            fourier.inverse(c, d)
            // a is now the height, b the shift to the side, c the shift away
            settle()
        }

        /**
         * The transform tells where each bit of water has gone. For drawing, the question is the other way
         * round: which water is at a place now. Three guesses, each from the one before, are enough.
         */
        private fun settle() {
            val perMetre = n / size
            for (z in 0 until n) for (x in 0 until n) {
                var fx = x.toFloat()
                var fz = z.toFloat()
                repeat(3) {
                    val sx = sample(b, fx, fz)
                    val sz = sample(c, fx, fz)
                    fx = x - sx * perMetre
                    fz = z - sz * perMetre
                }
                val i = z * n + x
                water[i * FIELDS + HEIGHT] = sample(a, fx, fz)
                water[i * FIELDS + FROM_X] = (fx - x) / perMetre
                water[i * FIELDS + FROM_Z] = (fz - z) / perMetre
            }
            val twice = perMetre / 2f
            for (z in 0 until n) for (x in 0 until n) {
                val i = (z * n + x) * FIELDS
                water[i + SLOPE_X] = (heightAt(x + 1, z) - heightAt(x - 1, z)) * twice
                water[i + SLOPE_Z] = (heightAt(x, z + 1) - heightAt(x, z - 1)) * twice
            }
        }

        private fun heightAt(x: Int, z: Int) = water[((z and n - 1) * n + (x and n - 1)) * FIELDS + HEIGHT]

        fun prepareFoam(share: Float) {
            fold = FloatArray(n * n)
            if (share <= 0f) return
            // Folds are sharper on some moments than on others, so the limit is taken over several
            val all = FloatArray(n * n / 4 * MOMENTS)
            for (m in 0 until MOMENTS) {
                moveTo(m / MOMENTS.toFloat())
                foldNow()
                for (i in 0 until n * n / 4) all[m * n * n / 4 + i] = fold[i * 4 + m % 4]
            }
            all.sort()
            breaksBelow = all[(share * all.size).toInt()]
        }

        /** How much the water of a place is pressed together: 1 is not at all, 0 folded. */
        private fun foldNow() {
            val half = n / size / 2f
            for (z in 0 until n) for (x in 0 until n) {
                val right = z * n + (x + 1 and n - 1)
                val left = z * n + (x - 1 and n - 1)
                val far = (z + 1 and n - 1) * n + x
                val near = (z - 1 and n - 1) * n + x
                val xx = 1f + (b[right] - b[left]) * half
                val zz = 1f + (c[far] - c[near]) * half
                val xz = (b[far] - b[near]) * half
                fold[z * n + x] = xx * zz - xz * xz
            }
        }

        fun foamAfter(seconds: Float) {
            if (!hasFoam) return
            foldNow()
            val stays = exp(-seconds / FOAM_S)
            val rises = 1f - exp(-seconds / 0.12f)
            for (i in fold.indices) {
                val fresh = ((breaksBelow - fold[i]) * 9f).coerceIn(0f, 1f)
                val old = water[i * FIELDS + FOAM] * stays
                water[i * FIELDS + FOAM] = if (fresh > old) old + (fresh - old) * rises else old
            }
        }

        /** The height at a place, for whoever wants nothing else. */
        fun heightAt(fx: Float, fz: Float): Float {
            place(fx, fz) { corner00, corner10, corner01, corner11, tx, tz ->
                val p = water[corner00] + (water[corner10] - water[corner00]) * tx
                val q = water[corner01] + (water[corner11] - water[corner01]) * tx
                return p + (q - p) * tz
            }
        }

        /** The four entries of [water] around a place in the fields, and how far it is from the first towards the others. */
        inline fun <T> place(fx: Float, fz: Float, use: (Int, Int, Int, Int, Float, Float) -> T): T {
            val x0 = floor(fx)
            val z0 = floor(fz)
            val left = x0.toInt() and n - 1
            val right = left + 1 and n - 1
            val near = (z0.toInt() and n - 1) * n
            val far = (z0.toInt() + 1 and n - 1) * n
            return use((near + left) * FIELDS, (near + right) * FIELDS, (far + left) * FIELDS, (far + right) * FIELDS, fx - x0, fz - z0)
        }

        private fun sample(field: FloatArray, fx: Float, fz: Float): Float {
            val x0 = floor(fx)
            val z0 = floor(fz)
            val tx = fx - x0
            val tz = fz - z0
            val left = x0.toInt() and n - 1
            val near = (z0.toInt() and n - 1) * n
            val right = left + 1 and n - 1
            val far = (z0.toInt() + 1 and n - 1) * n
            val p = field[near + left] + (field[near + right] - field[near + left]) * tx
            val q = field[far + left] + (field[far + right] - field[far + left]) * tx
            return p + (q - p) * tz
        }

        /** Meters to places in the fields. */
        val perMetre = n / size
    }

    companion object {
        // What stands side by side for each place of a sheet, and room to begin the next one evenly
        internal const val HEIGHT = 0
        internal const val SLOPE_X = 1
        internal const val SLOPE_Z = 2
        internal const val FROM_X = 3
        internal const val FROM_Z = 4
        internal const val FOAM = 5
        internal const val FIELDS = 8

        private const val GRAVITY = 9.81f
        private const val PEAK_TO_HEIGHT = 13f
        private const val LEAST_PEAK_M = 2.4f
        private const val SPREAD_AT_PEAK = 9f
        private const val SHARPNESS = 1.05f
        private const val FOAM_S = 1.5f
        private const val MOMENTS = 8

        /** The wave number of a length. */
        private fun wave(metres: Float) = 2f * PI.toFloat() / metres

        /**
         * The share of the sea where foam forms. By Monahan it grows with the 3.4th power of the wind,
         * whose square the height of the waves follows; the first caps show at about half a meter.
         */
        internal fun breaking(heightM: Float): Float =
            if (heightM < 0.45f) 0f else min(0.06f, 0.0036f * heightM.pow(1.9f))
    }
}

/** Random numbers that are the same on every phone and for every seed of the same sea. */
internal class SeaRandom(seed: Int) {
    private var state = seed * 0x9E3779B97F4A7C15uL.toLong() xor 0x2545F4914F6CDD1DL

    fun next(): Float {
        state = state xor (state shl 13)
        state = state xor (state ushr 7)
        state = state xor (state shl 17)
        return (state ushr 40).toFloat() / (1 shl 24)
    }

    fun normal(): Float = sqrt(-2f * ln(next().coerceAtLeast(1e-7f))) * cos(2f * PI.toFloat() * next())
}

/** Sines of whole turns. */
internal object SeaTables {
    private const val SIZE = 4096
    private val table = FloatArray(SIZE) { sin(it * 2.0 * PI / SIZE).toFloat() }

    fun sin(turns: Float): Float = table[((turns - floor(turns)) * SIZE).toInt() and SIZE - 1]
    fun cos(turns: Float): Float = sin(turns + 0.25f)
}

/** A plain Fourier transform of a square of [n] by [n], [n] a power of two. */
internal class Fourier(private val n: Int) {
    private val bits = 31 - Integer.numberOfLeadingZeros(n)
    private val swapped = IntArray(n) { Integer.reverse(it) ushr 32 - bits }
    private val co = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val si = FloatArray(n / 2) { sin(2.0 * PI * it / n).toFloat() }
    private val re = FloatArray(n)
    private val im = FloatArray(n)

    fun inverse(real: FloatArray, imaginary: FloatArray) {
        for (row in 0 until n) line(real, imaginary, row * n, 1)
        for (column in 0 until n) line(real, imaginary, column, n)
    }

    private fun line(real: FloatArray, imaginary: FloatArray, start: Int, step: Int) {
        for (i in 0 until n) {
            val from = start + swapped[i] * step
            re[i] = real[from]
            im[i] = imaginary[from]
        }
        var half = 1
        while (half < n) {
            val turn = n / (2 * half)
            var group = 0
            while (group < n) {
                for (i in 0 until half) {
                    val p = group + i
                    val q = p + half
                    val wr = co[i * turn]
                    val wi = si[i * turn]
                    val r = re[q] * wr - im[q] * wi
                    val m = re[q] * wi + im[q] * wr
                    re[q] = re[p] - r
                    im[q] = im[p] - m
                    re[p] += r
                    im[p] += m
                }
                group += 2 * half
            }
            half *= 2
        }
        for (i in 0 until n) {
            real[start + i * step] = re[i]
            imaginary[start + i * step] = im[i]
        }
    }
}
