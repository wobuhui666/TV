package com.fongmi.android.tv.player.exo

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.AudioOutputProvider.OutputConfig
import com.fongmi.android.tv.player.audio.AlwaveAnalyzer
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import com.fongmi.android.tv.player.audio.PcmSpectrumBuffer
import java.nio.ByteBuffer
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Analyses the PCM window reaching the output playhead, never the decoder's lookahead window. */
class ExoAudioSpectrum : AudioSpectrumSource, AutoCloseable {
    internal class Capture(val encoding: PcmSpectrumBuffer.Encoding, val rate: Int, val channels: Int, val capacity: Int) {
        @Volatile var history: PcmSpectrumBuffer? = null
        @Volatile var playing = false
        @Volatile var playheadUs = 0L
        @Volatile var clockAt = 0L
        val frameSize = channels * encoding.bytes
    }

    private val stateGate = Any()
    private val snapshotGate = Any()
    @Volatile private var enabled = false
    @Volatile private var closed = false
    @Volatile private var generation = 0L
    @Volatile private var capture: Capture? = null
    private val snapshot = FloatArray(6)
    private var sampledAt = 0L
    private var task: ScheduledFuture<*>? = null
    private val worker = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "exo-spectrum").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.apply { removeOnCancelPolicy = true; setKeepAliveTime(1, TimeUnit.SECONDS); allowCoreThreadTimeOut(true) }

    override fun setSpectrumEnabled(enabled: Boolean) = synchronized(stateGate) {
        if (closed || this.enabled == enabled) return@synchronized
        this.enabled = enabled
        generation++
        task?.cancel(false)
        task = null
        clearSnapshot()
        if (enabled) task = worker.scheduleWithFixedDelay(Sampler(generation), 0, 50, TimeUnit.MILLISECONDS)
        else capture?.history = null
    }

    internal fun open(config: OutputConfig): Capture? = synchronized(stateGate) {
        val encoding = encoding(config.encoding)
        val channels = Integer.bitCount(config.channelMask)
        val frameSize = channels * (encoding?.bytes ?: 0)
        val result = if (!closed && encoding != null && !config.isOffload && !config.isTunneling
            && config.sampleRate in 8000..192000 && channels in 1..8 && frameSize > 0
            && config.bufferSize >= 0 && config.bufferSize.toLong() <= config.sampleRate.toLong() * frameSize * 11) {
            val capacity = (config.bufferSize / frameSize + config.sampleRate).coerceAtLeast(AlwaveAnalyzer.SIZE)
            Capture(encoding, config.sampleRate, channels, capacity)
        } else null
        capture?.history = null
        capture = result
        clearSnapshot()
        result
    }

    internal fun accept(current: Capture?, buffer: ByteBuffer, offset: Int, bytes: Int, writtenBytes: Long) {
        if (!enabled || closed || current == null || current !== capture) return
        // An unusual byte-partial write may split a frame. Skip that frame instead of mixing channels.
        val skip = ((current.frameSize - writtenBytes % current.frameSize) % current.frameSize).toInt()
        val completeBytes = (bytes - skip).coerceAtLeast(0) / current.frameSize * current.frameSize
        current.history?.offer(buffer, offset + skip, completeBytes, (writtenBytes + skip) / current.frameSize)
    }

    internal fun clock(current: Capture?, positionUs: Long) {
        if (!enabled || closed || current == null || current !== capture) return
        current.playheadUs = positionUs
        current.clockAt = SystemClock.elapsedRealtime()
    }

    internal fun flush(current: Capture?) = synchronized(stateGate) {
        if (current == null || current !== capture) return@synchronized
        current.history = null
        current.playheadUs = 0
        current.clockAt = 0
        clearSnapshot()
    }

    internal fun retired(current: Capture?) = synchronized(stateGate) {
        if (current == null || current !== capture) return@synchronized
        current.history = null
        capture = null
        clearSnapshot()
    }

    override fun readSpectrum(bands: FloatArray): Boolean = synchronized(snapshotGate) {
        if (closed || !enabled || capture?.playing != true || bands.size != 6 || sampledAt == 0L
            || SystemClock.elapsedRealtime() - sampledAt > 250) {
            bands.fill(0f)
            return@synchronized false
        }
        snapshot.copyInto(bands)
        true
    }

    // The cancelled task owns its work buffers, so hiding controls releases the PCM history too.
    private inner class Sampler(private val token: Long) : Runnable {
        private var lastHistory: PcmSpectrumBuffer? = null
        private var analyzer: AlwaveAnalyzer? = null
        private val window = FloatArray(AlwaveAnalyzer.SIZE)
        private val values = FloatArray(6)
        private var lastTick = 0L

        override fun run() {
            val current: Capture
            val history: PcmSpectrumBuffer
            synchronized(stateGate) {
                if (closed || !enabled || generation != token) return
                current = capture ?: run { lastHistory = null; analyzer = null; return }
                history = current.history ?: PcmSpectrumBuffer(current.channels, current.encoding, current.capacity)
                    .also { current.history = it }
            }
            if (history !== lastHistory) {
                analyzer = AlwaveAnalyzer(current.rate)
                lastHistory = history
                lastTick = 0
            }
            val now = SystemClock.elapsedRealtime()
            if (!current.playing || current.clockAt == 0L || current.playheadUs < 0 || now - current.clockAt > 250
                || !history.copyWindow(current.playheadUs * current.rate / 1_000_000, window)) {
                clearSnapshot()
                return
            }
            analyzer?.analyze(window, if (lastTick == 0L) 0.05 else (now - lastTick) / 1000.0, values)
            lastTick = now
            synchronized(snapshotGate) {
                if (!closed && enabled && generation == token && current.playing
                    && capture === current && current.history === history) {
                    values.copyInto(snapshot)
                    sampledAt = now
                }
            }
        }
    }

    private fun clearSnapshot() = synchronized(snapshotGate) { snapshot.fill(0f); sampledAt = 0L }

    override fun close() = synchronized(stateGate) {
        if (closed) return@synchronized
        closed = true
        enabled = false
        capture?.history = null
        capture = null
        task?.cancel(false)
        task = null
        worker.shutdownNow()
        clearSnapshot()
    }

    internal companion object {
        fun encoding(encoding: Int): PcmSpectrumBuffer.Encoding? = when (encoding) {
            C.ENCODING_PCM_8BIT -> PcmSpectrumBuffer.Encoding.U8
            C.ENCODING_PCM_16BIT -> PcmSpectrumBuffer.Encoding.S16
            C.ENCODING_PCM_24BIT -> PcmSpectrumBuffer.Encoding.S24
            C.ENCODING_PCM_32BIT -> PcmSpectrumBuffer.Encoding.S32
            C.ENCODING_PCM_FLOAT -> PcmSpectrumBuffer.Encoding.FLOAT
            else -> null
        }
    }
}
