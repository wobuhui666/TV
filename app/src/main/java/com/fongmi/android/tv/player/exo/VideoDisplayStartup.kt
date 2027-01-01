package com.fongmi.android.tv.player.exo

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.ui.PlayerView
import java.util.WeakHashMap

/** The transfer function belongs to the video layer, which can outlive the player. */
internal class VideoDisplayStartup {
    private var transfer = C.COLOR_TRANSFER_SDR
    @Volatile private var recoveryMs = 0L

    @Synchronized
    fun transitionTo(next: Int): Boolean {
        if (next != C.COLOR_TRANSFER_SDR && next != C.COLOR_TRANSFER_ST2084 &&
            next != C.COLOR_TRANSFER_HLG) return false
        if (next == transfer) return false
        transfer = next
        return true
    }

    /** Gate only initial readiness. Once playing, measure output starvation without stopping Exo. */
    class Transition(val layer: VideoDisplayStartup, private val startMs: Long) {
        private val prerollMs = layer.recoveryMs
        private var released = false
        private var hadHeadroom = false
        private var starvedAtMs = C.TIME_UNSET
        private var dropsAtStall = 0

        fun ready(nowMs: Long, held: Boolean, inputAhead: Boolean): Boolean {
            if (released) return true
            val elapsed = nowMs - startMs
            if (!inputAhead && !held) released = true
            if (released) return true
            val nextReady = held ||
                elapsed >= MediaCodecVideoRenderer.DEFAULT_EARLY_SCHEDULING_THRESHOLD_US / 1000
            released = nextReady && elapsed >= prerollMs
            return released
        }

        // All positions are in the renderer timebase. Learn only from an output gap with
        // buffered input and actual drops, never from a network stall or a held future frame.
        fun finished(nowMs: Long, positionUs: Long, processedUs: Long, queuedUs: Long,
                     held: Boolean, drops: Int): Boolean {
            released = true
            if (nowMs - startMs >= DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS) return true
            if (processedUs > positionUs) hadHeadroom = true
            if (!hadHeadroom || processedUs == C.TIME_UNSET) return false
            if (starvedAtMs == C.TIME_UNSET) {
                if (queuedUs <= positionUs) return true
                if (!held && processedUs <= positionUs) {
                    starvedAtMs = nowMs
                    dropsAtStall = drops
                }
                return false
            }
            if (drops > dropsAtStall) {
                layer.recoveryMs = nowMs - starvedAtMs
                return true
            }
            return held || processedUs > positionUs
        }
    }

    companion object : SurfaceHolder.Callback {
        private val layers = WeakHashMap<Surface, VideoDisplayStartup>()

        @JvmStatic
        fun bind(view: PlayerView?) {
            val holder = (view?.videoSurfaceView as? SurfaceView)?.holder ?: return
            holder.addCallback(this)
            if (holder.surface.isValid) surfaceCreated(holder)
        }

        @Synchronized
        override fun surfaceCreated(holder: SurfaceHolder) {
            layers.getOrPut(holder.surface) { VideoDisplayStartup() }
        }

        @Synchronized
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            layers.remove(holder.surface)
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        @Synchronized
        fun layer(surface: Surface?): VideoDisplayStartup? = surface?.let { layers[it] }
    }
}
