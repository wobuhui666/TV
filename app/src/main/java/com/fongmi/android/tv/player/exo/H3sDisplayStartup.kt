package com.fongmi.android.tv.player.exo

import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.ui.PlayerView
import java.util.WeakHashMap

/** Keep the playback clock stopped while the H3S switches the video layer to or from PQ. */
internal class H3sDisplayStartup {
    private var pq = false
    private var readyAtMs = 0L

    @Synchronized
    fun firstFrame(transfer: Int, nowMs: Long): Long {
        val next = when (transfer) {
            C.COLOR_TRANSFER_ST2084 -> true
            C.COLOR_TRANSFER_SDR -> false
            else -> return 0
        }
        if (next != pq) {
            pq = next
            // SurfaceFlinger reported 1.12-1.16 s on this firmware. Never sleep the codec thread.
            readyAtMs = nowMs + 1_150
        }
        return if (readyAtMs > nowMs) readyAtMs else 0
    }

    companion object : SurfaceHolder.Callback {
        private val layers = WeakHashMap<Surface, H3sDisplayStartup>()

        fun supported(model: String?, sdk: Int) = sdk == 30 && model == "DBBOXH3S"

        @JvmStatic
        fun bind(view: PlayerView?) {
            if (!supported(Build.MODEL, Build.VERSION.SDK_INT)) return
            val holder = (view?.videoSurfaceView as? SurfaceView)?.holder ?: return
            holder.addCallback(this)
            if (holder.surface.isValid) surfaceCreated(holder)
        }

        @Synchronized
        override fun surfaceCreated(holder: SurfaceHolder) {
            layers.getOrPut(holder.surface) { H3sDisplayStartup() }
        }

        @Synchronized
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            layers.remove(holder.surface)
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        @Synchronized
        fun layer(surface: Surface?): H3sDisplayStartup? = surface?.let { layers[it] }
    }
}
