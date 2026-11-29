package com.fongmi.android.tv.player.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Native port of apple-like-waves geometry.ts / spring.ts, a9599c679a7e.
 * Copyright (c) 2026 apple-like-waves contributors, MIT; see third_party/apple-like-waves.
 * Double precision, step clamping and the 120 Hz substeps match the upstream renderer.
 */
class AlwaveCapsules(count: Int = 6) {
    val count = max(1, count)
    val positions = DoubleArray(this.count)
    private val velocities = DoubleArray(this.count)
    private val state = DoubleArray(2)

    fun step(targets: DoubleArray, rawDt: Double, playing: Boolean) {
        val dt = rawDt.coerceIn(0.0, 1.0 / 30.0)
        if (dt <= 0.0) return
        val duration = if (playing) 0.325 else 0.60
        val damping = if (playing) 0.83 else 1.0
        val response = (2.0 * PI) / (8.95 / duration)
        val omega = (2.0 * PI) / max(0.001, response)
        var remaining = dt
        while (remaining > 0.0) {
            val stepDt = min(remaining, 1.0 / 120.0)
            for (i in 0 until min(count, targets.size)) {
                solve(positions[i], velocities[i], if (playing) targets[i] else 0.0,
                    omega, damping, stepDt, state)
                positions[i] = state[0]
                velocities[i] = state[1]
            }
            remaining -= stepDt
        }
    }

    fun isSettled(targets: DoubleArray, playing: Boolean): Boolean {
        for (i in 0 until min(count, targets.size)) {
            val target = if (playing) targets[i] else 0.0
            if (abs(target - positions[i]) > 0.0008 || abs(velocities[i]) > 0.0016) return false
        }
        return true
    }

    fun reset() {
        positions.fill(0.0)
        velocities.fill(0.0)
    }

    companion object {
        const val BAR_WIDTH = 4.0
        const val SPACING = 3.0
        const val MAX_HEIGHT_RATIO = 0.9
        const val WIDTH_EXPANSION = 0.145

        /** Writes x, y, width, height and corner radius into a reused five-element buffer. */
        @JvmStatic
        fun frame(boundsWidth: Double, boundsHeight: Double, count: Int, index: Int,
                  normalizedHeight: Double, output: DoubleArray) {
            val value = normalizedHeight.coerceIn(0.0, 1.0)
            val totalWidth = count * BAR_WIDTH + max(0, count - 1) * SPACING
            val height = BAR_WIDTH + (boundsHeight * MAX_HEIGHT_RATIO - BAR_WIDTH) * value
            val width = BAR_WIDTH * (1.0 + WIDTH_EXPANSION * value)
            val centerX = (boundsWidth - totalWidth) * 0.5 + index * (BAR_WIDTH + SPACING) + BAR_WIDTH * 0.5
            output[0] = centerX - width * 0.5
            output[1] = boundsHeight * 0.5 - height * 0.5
            output[2] = width
            output[3] = height
            output[4] = width * 0.5
        }

        /** Exact closed-form damped oscillator from upstream CapsuleSpringSolver.step. */
        internal fun solve(position: Double, velocity: Double, target: Double, omega: Double,
                           zeta: Double, dt: Double, output: DoubleArray) {
            if (omega <= 0.0 || dt <= 0.0) {
                output[0] = position
                output[1] = velocity
                return
            }
            val d0 = position - target
            val edge = 0.0001
            if (zeta < 1.0 - edge) {
                val omegaD = omega * sqrt(max(0.0, 1.0 - zeta * zeta))
                val decay = exp(-zeta * omega * dt)
                val cosw = cos(omegaD * dt)
                val sinw = sin(omegaD * dt)
                val b = (velocity + zeta * omega * d0) / max(1e-12, omegaD)
                output[0] = target + decay * (d0 * cosw + b * sinw)
                output[1] = decay * (-zeta * omega * (d0 * cosw + b * sinw)
                    + omegaD * (-d0 * sinw + b * cosw))
            } else if (zeta <= 1.0 + edge) {
                val decay = exp(-omega * dt)
                val b = velocity + omega * d0
                output[0] = target + (d0 + b * dt) * decay
                output[1] = (b - omega * (d0 + b * dt)) * decay
            } else {
                val s = sqrt(max(0.0, zeta * zeta - 1.0))
                val r1 = -omega * (zeta - s)
                val r2 = -omega * (zeta + s)
                val denominator = r2 - r1
                val c2 = if (abs(denominator) > 1e-12) (velocity - r1 * d0) / denominator else 0.0
                val c1 = d0 - c2
                val e1 = exp(r1 * dt)
                val e2 = exp(r2 * dt)
                output[0] = target + c1 * e1 + c2 * e2
                output[1] = c1 * r1 * e1 + c2 * r2 * e2
            }
        }
    }
}
