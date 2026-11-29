package com.fongmi.android.tv.player.mpv

import android.os.SystemClock
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Visible-controls-only analysis. Native reads/commands stay on one background worker. */
internal class MpvAudioSpectrum : AudioSpectrumSource, AutoCloseable {
    private val nativeGate = Any()
    private val stateGate = Any()
    private val snapshotGate = Any()
    private val snapshot = FloatArray(MpvSpectrumFilter.BAND_COUNT)
    private var sampledAt = 0L
    @Volatile private var closed = false
    @Volatile private var enabled = false
    @Volatile private var loaded = false
    @Volatile private var generation = 0L
    private var observedGeneration = -1L
    private var attached = false
    private var attachedAt = 0L
    private var attemptedFormat: String? = null
    private var task: ScheduledFuture<*>? = null
    private val worker = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "mpv-spectrum").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(1, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    override fun setSpectrumEnabled(enabled: Boolean) = synchronized(stateGate) {
        if (closed || this.enabled == enabled) return@synchronized
        this.enabled = enabled
        generation++
        schedule()
    }

    fun setLoaded(loaded: Boolean) = synchronized(stateGate) {
        if (closed) return@synchronized
        this.loaded = loaded
        generation++
        clearSnapshot()
        schedule()
    }

    /** Remove a graph tied to the old channel layout before mpv loads another stream. */
    fun beforeMediaChange() {
        setLoaded(false)
        synchronized(nativeGate) { if (!closed) detach() }
    }

    private fun schedule() {
        task?.cancel(false)
        task = null
        if (enabled && loaded) {
            task = worker.scheduleWithFixedDelay(::tick, 0, 50, TimeUnit.MILLISECONDS)
        } else if (worker.poolSize > 0) {
            worker.execute { synchronized(nativeGate) { if (!closed && (!enabled || !loaded)) detach() } }
        }
    }

    override fun readSpectrum(bands: FloatArray): Boolean = synchronized(snapshotGate) {
        if (closed || !enabled || !loaded || bands.size != snapshot.size || sampledAt == 0L
            || SystemClock.elapsedRealtime() - sampledAt > 250) {
            bands.fill(0f)
            return@synchronized false
        }
        snapshot.copyInto(bands)
        true
    }

    private fun tick() = synchronized(nativeGate) {
        if (closed || !enabled || !loaded) return@synchronized
        try {
            if (observedGeneration != generation) {
                detach()
                attemptedFormat = null
                observedGeneration = generation
            }
            val output = MPVLib.getPropertyString("audio-out-params/format").orEmpty()
            val passthrough = MPVLib.getPropertyString("audio-spdif").orEmpty()
            // Also honor configured passthrough before a subsequent encoded track starts.
            if (!MpvSpectrumFilter.supportsOutput(output, passthrough)) {
                detach(); attemptedFormat = null; return@synchronized
            }
            val layout = MPVLib.getPropertyString("audio-params/channels").orEmpty()
            val rate = MPVLib.getPropertyInt("audio-params/samplerate") ?: 0
            val sampleFormat = MPVLib.getPropertyString("audio-params/format").orEmpty()
            val format = "$layout/$rate/$sampleFormat"
            if (attemptedFormat != format) {
                detach()
                attemptedFormat = format
                // A user filter may remap/resample before us; decoder params would then be wrong.
                val filters = MPVLib.getPropertyNode("af") as? MPVNode.ArrayNode
                if (filters?.value?.any {
                        ((it as? MPVNode.MapNode)?.value?.get("label") as? MPVNode.StringNode)?.value != "tv-core-audio"
                    } == true) return@synchronized
                val graph = MpvSpectrumFilter.graph(layout, rate, sampleFormat) ?: return@synchronized
                MPVLib.commandNode("af", "add", "@${MpvSpectrumFilter.LABEL}:lavfi=[$graph]:o=[threads=1]")
                    ?: return@synchronized
                attached = true
                attachedAt = SystemClock.elapsedRealtime()
            }
            if (!attached) return@synchronized
            if (MPVLib.getPropertyBoolean("pause") == true || MPVLib.getPropertyBoolean("paused-for-cache") == true
                || MPVLib.getPropertyBoolean("seeking") == true) { clearSnapshot(); return@synchronized }
            val metadata = MPVLib.getPropertyNode("af-metadata/${MpvSpectrumFilter.LABEL}") as? MPVNode.MapNode
            if (metadata?.value?.containsKey("lavfi.astats.1.RMS_level") != true) {
                clearSnapshot()
                if (SystemClock.elapsedRealtime() - attachedAt > 1000) detach()
                return@synchronized
            }
            synchronized(snapshotGate) {
                repeat(snapshot.size) { band ->
                    val value = metadata.value["lavfi.astats.${band + 1}.RMS_level"] as? MPVNode.StringNode
                    snapshot[band] = MpvSpectrumFilter.level(value?.value)
                }
                sampledAt = SystemClock.elapsedRealtime()
            }
        } catch (_: RuntimeException) {
            // An optional decoration must not change the player's failure/recovery policy.
            detach()
        }
    }

    private fun clearSnapshot() = synchronized(snapshotGate) {
        snapshot.fill(0f)
        sampledAt = 0L
    }

    private fun detach() {
        if (attached) runCatching { MPVLib.command("af", "remove", "@${MpvSpectrumFilter.LABEL}") }
        attached = false
        clearSnapshot()
    }

    override fun close() {
        synchronized(stateGate) {
            if (closed) return
            closed = true
            task?.cancel(false)
        }
        // Complete any in-flight JNI call before MpvPlayer destroys its native generation.
        synchronized(nativeGate) { detach() }
        worker.shutdownNow()
    }
}
