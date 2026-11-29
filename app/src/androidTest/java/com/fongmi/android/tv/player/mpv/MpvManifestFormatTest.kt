package com.fongmi.android.tv.player.mpv

import android.content.Intent
import android.os.SystemClock
import android.view.TextureView
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.cache.CacheLease
import com.fongmi.android.tv.player.engine.PlayerEngine
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.test.MpvRegressionActivity
import com.github.catvod.utils.Path
import `is`.xyz.mpv.MPVLib
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Real HTTP response with an HLS body, a .php path and image/png Content-Type. */
@RunWith(AndroidJUnit4::class)
class MpvManifestFormatTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test(timeout = 120_000)
    fun declaredHlsOverridesWrongServerMimeAndDoesNotLeakIntoFollowingMp4() {
        val context = instrumentation.targetContext
        assertEquals("Disposable diagnostic package only", "com.wobuhui666.android.tv.mpv134verify", context.packageName)
        val origin = InstrumentationRegistry.getArguments().getString("mpv_manifest_origin")!!
        assertTrue(origin.matches(Regex("http://127\\.0\\.0\\.1:[0-9]{1,5}")))
        val activity = instrumentation.startActivitySync(Intent(context, MpvRegressionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MpvRegressionActivity
        var engine: MpvPlayerEngine? = null
        try {
            await(15_000) { main {
                activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && activity.hasWindowFocus() &&
                    (activity.view.videoSurfaceView as? TextureView)?.isAvailable == true
            } }
            main {
                engine = MpvPlayerEngine(PlayerEngine.HARD, object : Player.Listener {})
                activity.view.player = engine!!.player
                engine!!.player.volume = 0f
            }
            val url = "$origin/stream.php"
            fun play(address: String, mime: String?) = main {
                val spec = PlaySpec.from("manifest-regression", address, emptyMap(), MediaMetadata.EMPTY)
                spec.setFormat(mime)
                engine!!.start(spec, C.TIME_UNSET)
            }
            // Content probing must work even when both HTTP MIME and extension are wrong.
            play(url, null)
            awaitVideo(engine!!, activity)
            assertEquals("hls", main { MPVLib.getPropertyString("file-format") })

            play(url, "application/x-mpegURL")
            awaitVideo(engine!!, activity)
            assertEquals("hls", main { MPVLib.getPropertyString("file-format") })
            assertNotEquals("hls", main { MPVLib.getPropertyString("options/demuxer-lavf-format") })

            // Loading plain MP4 in the same native instance must restore auto detection.
            play("$origin/long-motion.mp4", "application/x-mpegURL")
            awaitVideo(engine!!, activity)
            assertTrue(main { MPVLib.getPropertyString("file-format") }.orEmpty().contains("mp4"))
            assertNotEquals("hls", main { MPVLib.getPropertyString("options/demuxer-lavf-format") })
        } finally {
            main {
                activity.view.player = null
                engine?.release()
                activity.finish()
            }
            await(15_000) { !CacheLease.isInUse(Path.mpvCache()) }
        }
    }

    private fun awaitVideo(engine: MpvPlayerEngine, activity: MpvRegressionActivity) {
        await(30_000) { main {
            assertNull("Unexpected playback failure", engine.player.playerError)
            engine.player.playbackState == Player.STATE_READY && engine.player.currentPosition > 1_000 &&
                engine.player.videoSize.width == 1920 && engine.player.videoSize.height == 1080
        } }
        val bitmap = main { (activity.view.videoSurfaceView as TextureView).getBitmap(160, 90) }
        assertNotNull("Expected a rendered TextureView", bitmap)
        try {
            var colorful = 0
            for (y in 0 until bitmap!!.height step 3) for (x in 0 until bitmap.width step 3) {
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16) and 255
                val g = (pixel shr 8) and 255
                val b = pixel and 255
                if (maxOf(r, g, b) - minOf(r, g, b) > 40) colorful++
            }
            assertTrue("Ready must include real color pixels", colorful > 100)
        } finally { bitmap?.recycle() }
    }

    private fun await(timeout: Long, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (!predicate()) {
            assertTrue("Timed out waiting for playback/lifecycle condition", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(80)
        }
    }

    private fun <T> main(action: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(action()) }
        return result.get()
    }
}
