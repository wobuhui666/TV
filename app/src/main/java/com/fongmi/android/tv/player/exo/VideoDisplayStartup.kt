package com.fongmi.android.tv.player.exo

import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.ui.PlayerView
import java.util.WeakHashMap

/** The transfer function belongs to the video layer, which can outlive the player. */
internal class VideoDisplayStartup {
    private var transfer = C.COLOR_TRANSFER_SDR

    fun transitionTo(next: Int): Boolean {
        if (next != C.COLOR_TRANSFER_SDR && next != C.COLOR_TRANSFER_ST2084 &&
            next != C.COLOR_TRANSFER_HLG) return false
        if (next == transfer) return false
        transfer = next
        return true
    }

    /** One listener per transition. A callback from a retired codec can only finish its own wait. */
    class FirstFrame(
        val layer: VideoDisplayStartup,
        private val expectedUs: Long,
        val startMs: Long
    ) {
        var rendered = false
            private set

        fun onRendered(timeUs: Long) {
            if (timeUs == expectedUs) rendered = true
        }

        fun waiting(current: VideoDisplayStartup?, nowMs: Long): Boolean =
            !rendered && layer === current &&
                nowMs - startMs < DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS
    }

    fun listen(codec: MediaCodecAdapter, next: Int, ptsUs: Long, nowMs: Long): FirstFrame? {
        if (!transitionTo(next)) return null
        val looper = Looper.myLooper() ?: return null
        val frame = FirstFrame(this, ptsUs, nowMs)
        return try {
            // Register before releaseOutputBuffer. The playback looper also polls isReady().
            codec.setOnFrameRenderedListener({ _, timeUs, _ -> frame.onRendered(timeUs) }, Handler(looper))
            frame
        } catch (_: IllegalStateException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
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
