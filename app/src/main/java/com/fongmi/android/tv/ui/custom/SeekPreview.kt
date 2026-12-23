package com.fongmi.android.tv.ui.custom

import kotlin.math.abs

/** A display snapshot only. The player still owns the pending seek and its eventual commit. */
@ConsistentCopyVisibility
data class SeekPreview private constructor(val positionMs: Long, val durationMs: Long, val deltaMs: Long) {
    val fraction: Float
        get() = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f

    val deltaSeconds: Long
        get() {
            val magnitude = abs(deltaMs)
            val rounded = magnitude / 1000 + if (magnitude % 1000 >= 500) 1 else 0
            return if (deltaMs < 0) -rounded else rounded
        }

    companion object {
        @JvmStatic
        fun offset(positionMs: Long, durationMs: Long, deltaMs: Long): SeekPreview {
            val end = if (durationMs > 0) durationMs else Long.MAX_VALUE
            val origin = positionMs.coerceIn(0, end)
            val delta = deltaMs.coerceIn(-origin, end - origin)
            return SeekPreview(origin + delta, durationMs.coerceAtLeast(0), delta)
        }

        @JvmStatic
        fun scrub(originMs: Long, durationMs: Long, targetMs: Long): SeekPreview {
            val end = if (durationMs > 0) durationMs else Long.MAX_VALUE
            val origin = originMs.coerceIn(0, end)
            val target = targetMs.coerceIn(0, end)
            return SeekPreview(target, durationMs.coerceAtLeast(0), target - origin)
        }
    }
}
