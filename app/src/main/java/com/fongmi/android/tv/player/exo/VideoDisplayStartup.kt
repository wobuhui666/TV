package com.fongmi.android.tv.player.exo

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.PlayerView
import java.util.WeakHashMap

/** The transfer function belongs to the video layer, which can outlive the player. */
internal class VideoDisplayStartup {
    private var transfer = C.COLOR_TRANSFER_SDR

    @Synchronized
    fun transitionTo(next: Int): Boolean {
        if (next != C.COLOR_TRANSFER_SDR && next != C.COLOR_TRANSFER_ST2084 &&
            next != C.COLOR_TRANSFER_HLG) return false
        if (next == transfer) return false
        transfer = next
        return true
    }

    /** Observe a single transition. Playback starts immediately, even without codec callbacks. */
    class Transition(val layer: VideoDisplayStartup, private val startMs: Long) {
        private var hadHeadroom = false
        var stalled = false
            private set
        var finished = false
            private set

        // Use renderer timestamps throughout. A decoded frame held for a future release is ready.
        fun update(nowMs: Long, positionUs: Long, processedUs: Long, queuedUs: Long, held: Boolean) {
            if (finished) return
            if (nowMs - startMs >= DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS) {
                finished = true
                stalled = false
                return
            }
            if (processedUs > positionUs) hadHeadroom = true
            val starved = hadHeadroom && !held && processedUs != C.TIME_UNSET &&
                processedUs <= positionUs && queuedUs > positionUs
            if (stalled && !starved) finished = true
            stalled = starved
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
