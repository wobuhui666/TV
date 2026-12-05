package com.fongmi.android.tv.player.exo

/** Evaluates only periods in which the player has video input and a usable output. */
internal class VideoDecodeTrialWindow {
    data class Sample(
        val timeMs: Long,
        val positionMs: Long,
        val rendered: Int,
        val dropped: Int,
        val queued: Int,
        val pending: Int,
    )

    enum class Result { WAIT, VERIFIED, FAILED }

    private var start: Sample? = null
    private var slowWindows = 0

    fun reset() {
        start = null
        slowWindows = 0
    }

    fun sample(current: Sample, frameRate: Float, playing: Boolean): Result {
        val previous = start ?: run {
            start = current
            return Result.WAIT
        }
        if (current.timeMs - previous.timeMs < WINDOW_MS) return Result.WAIT
        start = current

        val rendered = current.rendered - previous.rendered
        val dropped = current.dropped - previous.dropped
        val queued = current.queued - previous.queued
        val elapsed = current.positionMs - previous.positionMs
        if (rendered < 0 || dropped < 0 || queued < 0 || elapsed < 0) {
            reset()
            return Result.WAIT
        }
        if (rendered == 0 && minOf(previous.pending, current.pending) >= MIN_PENDING) return Result.FAILED
        if (!playing || elapsed < MIN_PLAYED_MS) {
            slowWindows = 0
            return Result.WAIT
        }

        val expected = frameRate * elapsed / 1_000f
        if (rendered >= expected * 0.75f && dropped <= rendered / 4) return Result.VERIFIED
        val slow = queued >= expected * 0.75f && rendered < expected * 0.5f
        slowWindows = if (slow) slowWindows + 1 else 0
        return if (slowWindows >= 2) Result.FAILED else Result.WAIT
    }

    private companion object {
        const val WINDOW_MS = 5_000
        const val MIN_PLAYED_MS = 3_000
        const val MIN_PENDING = 4
    }
}
