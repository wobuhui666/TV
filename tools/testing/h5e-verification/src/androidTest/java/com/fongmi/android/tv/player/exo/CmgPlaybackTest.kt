package com.fongmi.android.tv.player.exo

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Optional private fixture/URI arguments stay outside the repository and test output. */
@RunWith(AndroidJUnit4::class)
class CmgPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()

    @Test fun shouldRenderActualCmgSegmentOnExoAndKeepClearControlUnchanged() {
        val path = args.getString("cmg_sample")
        assumeTrue("Pass a private CMG sample path", path != null)
        val input = File(path!!).readBytes()
        val session = CmgSession("https://www.yangshipin.cn/tv/home?pid=600002264")
        val output = session.transform(input, emptyMap()) {}
        assertFalse(input.contentEquals(output))
        assertEquals(input.size, output.size)
        val controlPath = args.getString("cmg_control")
        if (controlPath != null) {
            val control = File(controlPath).readBytes()
            assertSame(control, session.transform(control, emptyMap()) {})
        }
        val outputName = File(instrumentation.targetContext.filesDir, "cmg-transformed.ts")
        outputName.writeBytes(output)
        val source = DataSource.Factory { H5eDataSource(ByteArrayDataSource(input), session) }
        play(source, "https://example.invalid/cctv4k.ts", MimeTypes.VIDEO_MP2T, 2_000)
    }

    @Test fun shouldRenderQualityPriorityLiveCmgHlsWithoutChangingSource() {
        val path = args.getString("cmg_live_uri_file")
        assumeTrue("Pass a private quality-priority live URI file", path != null)
        val uri = File(path!!).readText().trim()
        val session = CmgSession.create(Uri.parse(uri))
        assertNotNull("Expected the tagged quality-priority source", session)
        val factory = H5eDataSource.Factory(OkHttpDataSource.Factory(OkHttpClient()), session)
        play(factory, uri, MimeTypes.APPLICATION_M3U8, 10_000)
    }

    private fun play(factory: DataSource.Factory, uri: String, mime: String, position: Long) {
        val activity = instrumentation.startActivitySync(Intent(instrumentation.context, H5ePlaybackActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as H5ePlaybackActivity
        val player = AtomicReference<ExoPlayer>()
        val error = AtomicReference<PlaybackException>()
        val frames = AtomicInteger()
        val firstFrameAt = AtomicLong()
        try {
            instrumentation.runOnMainSync {
                val exo = ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build()
                player.set(exo)
                exo.setVideoSurfaceView(activity.video)
                exo.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        frames.incrementAndGet()
                        firstFrameAt.compareAndSet(0, SystemClock.elapsedRealtime())
                    }
                    override fun onPlayerError(failure: PlaybackException) { error.set(failure) }
                })
                exo.setMediaItem(MediaItem.Builder().setUri(uri).setMimeType(mime).build())
                exo.prepare()
                exo.play()
            }
            var advanced = false
            val deadline = SystemClock.elapsedRealtime() + 45_000
            while (SystemClock.elapsedRealtime() < deadline && error.get() == null) {
                instrumentation.runOnMainSync {
                    val rendered = player.get().videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    advanced = firstFrameAt.get() > 0 && SystemClock.elapsedRealtime() - firstFrameAt.get() >= position
                        && player.get().isPlaying && rendered >= position * 15 / 1000
                }
                if (advanced) break
                SystemClock.sleep(100)
            }
            // Do not print exception messages containing private CDN URLs.
            assertNull("Exo error code ${error.get()?.errorCode}", error.get()?.errorCode)
            assertTrue("No decoded first frame", frames.get() > 0)
            assertTrue("Playback did not advance", advanced)
            instrumentation.runOnMainSync {
                val exo = player.get()
                assertTrue("No video size", exo.videoSize.width > 0 && exo.videoSize.height > 0)
                assertTrue("No audio track", exo.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
                assertTrue("No video track", exo.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO))
                assertTrue("Too few rendered frames", (exo.videoDecoderCounters?.renderedOutputBufferCount ?: 0) >= 25)
                android.util.Log.i("CmgVerification", "size=${exo.videoSize.width}x${exo.videoSize.height} rendered=${exo.videoDecoderCounters?.renderedOutputBufferCount}")
            }
        } finally {
            instrumentation.runOnMainSync { player.get()?.release(); activity.finish() }
        }
    }
}
