package com.fongmi.android.tv.player.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Six-band port of apple-like-waves a9599c679a7e (MIT, see third_party/apple-like-waves). */
internal class AlwaveAnalyzer(private val sampleRate: Int) {
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / SIZE)).toFloat() }
    private val reversed = IntArray(SIZE) { Integer.reverse(it) ushr (32 - 11) }
    private val cosines = FloatArray(SIZE) { cos(-2.0 * PI * it / SIZE).toFloat() }
    private val sines = FloatArray(SIZE) { sin(-2.0 * PI * it / SIZE).toFloat() }
    private val real = FloatArray(SIZE)
    private val imaginary = FloatArray(SIZE)
    private val magnitudes = FloatArray(SIZE / 2)
    private val history = Array(3) { DoubleArray(6) }
    private val slow = DoubleArray(6)
    private val bands = DoubleArray(6)
    private val values = DoubleArray(6)

    fun analyze(samples: FloatArray, dt: Double, output: FloatArray) {
        require(samples.size == SIZE && output.size == 6)
        for (i in 0 until SIZE) {
            real[reversed[i]] = samples[i] * window[i]
            imaginary[reversed[i]] = 0f
        }
        var size = 2
        while (size <= SIZE) {
            val half = size / 2
            val step = SIZE / size
            for (j in 0 until half) {
                val wr = cosines[j * step]
                val wi = sines[j * step]
                var i = j
                while (i < SIZE) {
                    val other = i + half
                    val tr = wr * real[other] - wi * imaginary[other]
                    val ti = wr * imaginary[other] + wi * real[other]
                    real[other] = real[i] - tr
                    imaginary[other] = imaginary[i] - ti
                    real[i] += tr
                    imaginary[i] += ti
                    i += size
                }
            }
            size *= 2
        }
        magnitudes[0] = (2f * hypot(real[0].toDouble(), real[SIZE / 2].toDouble()).toFloat()) / (SIZE / 2)
        for (i in 1 until SIZE / 2) {
            magnitudes[i] = (2f * hypot(real[i].toDouble(), imaginary[i].toDouble()).toFloat()) / (SIZE / 2)
        }
        bands.fill(0.0)
        var band = 0
        for (i in magnitudes.indices) {
            val frequency = i * sampleRate.toDouble() / SIZE
            val low = EDGES[band]
            val high = EDGES[band + 1]
            // Preserve upstream's coarse-band boundary weighting, including out-of-range bins.
            if (frequency < low || frequency > high) {
                if (band < 5 && frequency >= high) while (band < 5 && frequency >= EDGES[band + 1]) band++
                bands[band] += magnitudes[i] / (high - low)
            } else bands[band] += magnitudes[i].toDouble()
        }
        val alpha = 1.0 - exp(-dt.coerceIn(0.001, 0.2) / 0.8)
        for (i in 0 until 6) {
            val energy = bands[i] * (2.0 * sqrt(8.0 / 3.0)) / CALIBRATION[i]
            val value = max(0.0, energy * GAINS[i]).pow(EXPONENTS[i]).coerceIn(0.0, 1.0)
            values[i] = value
            slow[i] += (value - slow[i]) * alpha
            val reference = history[0][i] * 0.5 + history[1][i] * 0.3 + history[2][i] * 0.2
            val rise = max(0.0, value - reference)
            val gate = (1.0 - slow[i] / 0.35).coerceIn(0.0, 1.0)
            val amount = PUNCH[i] * gate + 1.05
            val shape = ((rise - 0.01) / (0.06 - 0.01)).coerceIn(0.0, 1.0)
            output[i] = (value + amount * rise * shape).coerceIn(0.0, 1.0).toFloat()
        }
        history[1].copyInto(history[2])
        history[0].copyInto(history[1])
        values.copyInto(history[0])
    }

    fun reset() {
        history.forEach { it.fill(0.0) }
        slow.fill(0.0)
    }

    companion object {
        const val SIZE = 2048
        private val EDGES = doubleArrayOf(20.0, 81.0, 170.0, 527.0, 1500.0, 4500.0, 10000.0)
        private val GAINS = doubleArrayOf(0.706, 0.706, 0.433, 0.433, 0.339, 0.300)
        private val EXPONENTS = doubleArrayOf(1.15, 0.85, 0.75, 0.85, 0.70, 0.75)
        private val PUNCH = doubleArrayOf(3.45, 2.07, 3.45, 11.5, 1.38, 1.38)
        private val CALIBRATION = doubleArrayOf(1.828, 1.765, 1.324, 1.351, 1.369, 1.424)
    }
}
