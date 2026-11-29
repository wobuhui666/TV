package com.fongmi.android.tv.player.audio

import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.math.max

/** Bounded mono history in output-frame coordinates. Audio writes never wait for the reader. */
internal class PcmSpectrumBuffer(val channels: Int, val encoding: Encoding, capacityFrames: Int) {
    enum class Encoding(val bytes: Int) { U8(1), S16(2), S24(3), S32(4), FLOAT(4) }
    val frameSize = channels * encoding.bytes
    private val samples = FloatArray(capacityFrames)
    private val lock = ReentrantLock()
    private var first = 0L
    private var end = 0L

    init {
        require(channels in 1..8 && capacityFrames >= AlwaveAnalyzer.SIZE)
    }

    /** Reads only bytes accepted by the output. Does not change content, position, limit or order. */
    fun offer(buffer: ByteBuffer, offset: Int, length: Int, firstFrame: Long) {
        if (firstFrame < 0 || offset < 0 || length <= 0 || length % frameSize != 0
            || offset > buffer.limit() - length || !lock.tryLock()) return
        try {
            if (firstFrame != end) first = firstFrame
            val frames = length / frameSize
            val skip = max(0, frames - samples.size)
            for (frame in skip until frames) {
                var sum = 0.0
                var index = offset + frame * frameSize
                repeat(channels) { sum += sample(buffer, index); index += encoding.bytes }
                samples[((firstFrame + frame) % samples.size).toInt()] = (sum / channels).toFloat()
            }
            end = firstFrame + frames
            first = max(first, end - samples.size)
        } finally { lock.unlock() }
    }

    fun copyWindow(playheadFrame: Long, output: FloatArray): Boolean {
        if (!lock.tryLock()) return false
        try {
            if (playheadFrame <= first || playheadFrame > end) return false
            val start = playheadFrame - output.size
            output.fill(0f)
            for (frame in max(first, start) until playheadFrame) {
                output[(frame - start).toInt()] = samples[(frame % samples.size).toInt()]
            }
            return true
        } finally { lock.unlock() }
    }

    private fun sample(buffer: ByteBuffer, offset: Int): Double {
        fun byte(index: Int) = buffer.get(index).toInt() and 255
        val value = when (encoding) {
            Encoding.U8 -> (byte(offset) - 128) / 128.0
            Encoding.S16 -> ((byte(offset) or (byte(offset + 1) shl 8)).toShort()) / 32768.0
            Encoding.S24 -> ((byte(offset) shl 8 or (byte(offset + 1) shl 16) or (byte(offset + 2) shl 24)) shr 8) / 8388608.0
            Encoding.S32, Encoding.FLOAT -> {
                val bits = byte(offset) or (byte(offset + 1) shl 8) or (byte(offset + 2) shl 16) or (byte(offset + 3) shl 24)
                if (encoding == Encoding.FLOAT) Float.fromBits(bits).toDouble() else bits / 2147483648.0
            }
        }
        return if (value.isFinite()) value.coerceIn(-1.0, 1.0) else 0.0
    }
}
