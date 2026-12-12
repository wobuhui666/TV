package com.fongmi.android.tv.player.exo

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.fongmi.android.tv.player.engine.PlayerEngine
import java.io.File

/** Debug-only physical-device check using the production source and renderer factories. */
class CmgPlaybackPreviewActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val metrics = object : Runnable {
        override fun run() {
            player?.let {
                Log.i("CmgPreview", "state=${it.playbackState} position=${it.currentPosition} " +
                    "size=${it.videoSize.width}x${it.videoSize.height} " +
                    "rendered=${it.videoDecoderCounters?.renderedOutputBufferCount}")
                handler.postDelayed(this, 5_000)
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val uri = File(filesDir, "cmg-preview-uri.txt").takeIf { it.isFile }?.readText()?.trim()
        if (uri.isNullOrEmpty()) { finish(); return }
        val surface = SurfaceView(this)
        setContentView(surface)
        val decode = intent.getIntExtra("decode", PlayerEngine.HARD)
        player = ExoPlayer.Builder(this, ExoUtil.buildPlaybackRenderersFactory(decode))
            .setTrackSelector(ExoUtil.buildTrackSelector(decode))
            .setMediaSourceFactory(MediaSourceFactory()).build().also { exo ->
                exo.setVideoSurfaceView(surface)
                exo.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { Log.i("CmgPreview", "first-frame") }
                    override fun onPlayerError(error: PlaybackException) {
                        Log.e("CmgPreview", "error-code=${error.errorCode}")
                    }
                })
                exo.setMediaItem(MediaItem.Builder().setUri(uri).setMimeType(MimeTypes.APPLICATION_M3U8).build())
                exo.prepare()
                exo.play()
            }
        handler.post(metrics)
    }

    override fun onDestroy() {
        handler.removeCallbacks(metrics)
        player?.release()
        player = null
        super.onDestroy()
    }
}
