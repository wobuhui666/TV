package com.fongmi.android.tv.player.mpv

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.ui.danmaku.DanmakuConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.BuildConfig
import com.fongmi.android.tv.cache.CacheLease
import com.fongmi.android.tv.player.PlayerManager
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.test.MpvRegressionActivity
import com.fongmi.android.tv.utils.MpvLogCollector
import com.github.catvod.utils.Path
import com.github.catvod.utils.Prefers
import `is`.xyz.mpv.MPVLib
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** All inputs are synthetic and served by tools/testing/mpv-format-fixture.py. */
@RunWith(AndroidJUnit4::class)
class MpvFormatMatrixTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var activity: MpvRegressionActivity
    private lateinit var manager: PlayerManager
    private var callbackError: String? = null

    @Test(timeout = 1_800_000)
    fun playsFormatsAndRecordsDetectionBoundariesWithoutLeavingMpv() {
        assertEquals("Disposable package only", "com.wobuhui666.android.tv.mpv134verify", context.packageName)
        val origin = InstrumentationRegistry.getArguments().getString("mpv_format_origin")!!
        assertTrue(origin.matches(Regex("http://127\\.0\\.0\\.1:[0-9]{1,5}")))
        val connection = URL("$origin/cases.json").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        val cases = try { JSONArray(connection.inputStream.bufferedReader().use { it.readText() }) }
            finally { connection.disconnect() }
        val selection = InstrumentationRegistry.getArguments().getString("mpv_format_cases", "")!!.split(',').filter { it.isNotBlank() }
        val repeats = InstrumentationRegistry.getArguments().getString("mpv_format_repeat", "1")!!.toInt()
        assertTrue(repeats in 1..20)
        val saved = HashMap(Prefers.getPrefers().all)
        val settings = mapOf("player_engine" to PlayerSetting.ENGINE_MPV, "mpv_gpu_next" to false,
            "mpv_vulkan" to false, "mpv_hdr" to 2, "mpv_anime4k" to 0, "mpv_log_enabled" to true,
            "preload" to false, "preload_next" to false, "audio_effect_preset" to 0,
            "audio_pass_through" to false, "tunnel" to false)
        settings.forEach { (key, value) -> Prefers.put(key, value) }
        val rows = JSONArray()
        val report = JSONObject().put("appVersion", BuildConfig.VERSION_NAME)
            .put("model", Build.MODEL).put("sdk", Build.VERSION.SDK_INT).put("process64", Process.is64Bit())
            .put("results", rows).put("syntheticInputs", true).put("muted", true)
        val output = File(context.filesDir, "mpv-format-matrix.json")
        var failures = 0
        try {
            activity = instrumentation.startActivitySync(Intent(context, MpvRegressionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MpvRegressionActivity
            await(15_000) { main {
                activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && activity.hasWindowFocus() &&
                    (activity.view.videoSurfaceView as? TextureView)?.isAvailable == true
            } }
            main {
                manager = PlayerManager(Callback())
                activity.manager = manager
                activity.view.player = manager.player
                manager.bindPlayerView(activity.view)
                assertTrue(manager.player is MpvPlayer)
                manager.player.volume = 0f
            }
            for (i in 0 until cases.length() * repeats) {
                val input = cases.getJSONObject(i % cases.length())
                val name = input.getString("id")
                if (selection.isNotEmpty() && name !in selection) continue
                assertTrue(name.matches(Regex("[a-z0-9_-]+")))
                val path = input.getString("path")
                assertTrue(path.startsWith('/') && !path.contains(".."))
                val row = JSONObject().put("id", name).put("expected", input.getString("expected"))
                    .put("iteration", i / cases.length() + 1)
                rows.put(row)
                val started = SystemClock.elapsedRealtime()
                main { MpvLogCollector.clear(); callbackError = null }
                try {
                    main {
                        val spec = PlaySpec.from("format-$name", origin + path,
                            mapOf("User-Agent" to "TV-MPV-format-fixture"), MediaMetadata.EMPTY)
                        spec.setFormat(input.optString("mime").ifEmpty { null })
                        manager.start(spec, 25_000, C.TIME_UNSET)
                        manager.player.volume = 0f
                    }
                    await(25_000) { main {
                        manager.player.playerError != null || callbackError != null ||
                            manager.player.playbackState == Player.STATE_ENDED ||
                            (manager.player.playbackState == Player.STATE_READY && manager.player.currentPosition > 1_200)
                    } }
                    val error = main { manager.player.playerError?.toString() ?: callbackError }
                    row.put("rejectedByPlayer", error != null)
                    if (error != null) throw AssertionError(error)
                    assertTrue("Actual MPV must remain selected", main { manager.player is MpvPlayer })
                    assertEquals(input.getInt("width"), main { manager.player.videoSize.width })
                    assertEquals(input.getInt("height"), main { manager.player.videoSize.height })
                    val before = frame(name, "first")
                    val position = main { manager.player.currentPosition }
                    SystemClock.sleep(1_200)
                    assertTrue("Media clock must advance", main { manager.player.currentPosition } > position + 500)
                    val after = frame(name, "second")
                    assertTrue("Decoded pixels must change", before != after)
                    snapshot(row)
                    if (input.optBoolean("audio")) {
                        assertTrue("Audio output must initialize", !row.optString("current-ao").let { it.isEmpty() || it == "null" })
                        assertTrue("Audio sample rate required", row.optString("audio-params/samplerate").toIntOrNull()?.let { it > 0 } == true)
                    }
                    row.put("played", true).put("pixelHashBefore", before).put("pixelHashAfter", after)
                    if (input.optBoolean("seek")) {
                        main { manager.player.seekTo(8_000) }
                        await(15_000) { main {
                            assertNull(manager.player.playerError)
                            manager.player.currentPosition in 7_500..12_000 && manager.player.playbackState == Player.STATE_READY &&
                                MPVLib.getPropertyBoolean("seeking") == false &&
                                (MPVLib.getPropertyDouble("time-pos") ?: 0.0) in 7.5..12.0
                        } }
                        SystemClock.sleep(200)
                        val seekFrame = frame(name, "seek")
                        assertNotEquals("Seek must update the image", after, seekFrame)
                        row.put("seekPassed", true)
                    }
                } catch (error: Throwable) {
                    row.put("played", false).put("error", error.toString())
                    if (main { manager.player is MpvPlayer }) snapshot(row)
                } finally {
                    val expected = input.getString("expected")
                    val played = row.optBoolean("played")
                    val passed = expected == "probe" || (expected == "play" && played) ||
                        (expected == "reject" && !played && row.optBoolean("rejectedByPlayer"))
                    row.put("passedExpectation", passed).put("elapsedMs", SystemClock.elapsedRealtime() - started)
                    row.put("diagnostics", JSONArray(MpvLogCollector.getLogs().takeLast(24)))
                    if (!passed) failures++
                    main { manager.player.stop() }
                    output.writeText(report.toString(2))
                    Log.i("MpvFormatMatrix", "$name played=$played expected=$expected passed=$passed")
                }
            }
        } finally {
            main {
                if (::activity.isInitialized) { activity.view.player = null; activity.finish() }
                if (::manager.isInitialized) manager.release()
            }
            await(15_000) { !CacheLease.isInUse(Path.mpvCache()) }
            val edit = Prefers.getPrefers().edit()
            settings.keys.forEach { key ->
                val value = saved[key]
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    else -> edit.remove(key)
                }
            }
            edit.commit()
            report.put("completed", true).put("unexpectedFailures", failures)
            output.writeText(report.toString(2))
        }
        assertEquals("Unexpected format failures; see mpv-format-matrix.json", 0, failures)
    }

    private fun snapshot(row: JSONObject) = main {
        for (name in listOf("file-format", "video-format", "hwdec-current", "video-dec-params/w", "video-dec-params/h",
            "video-dec-params/pixelformat", "current-vo", "options/gpu-dumb-mode",
            "audio-codec-name", "audio-params/samplerate", "audio-params/channels", "current-ao", "time-pos",
            "frame-drop-count", "decoder-frame-drop-count", "options/demuxer-lavf-format")) {
            row.put(name, MPVLib.getPropertyString(name) ?: JSONObject.NULL)
        }
    }

    private fun frame(name: String, phase: String): Int {
        val bitmap = main { (activity.view.videoSurfaceView as TextureView).getBitmap(192, 108) }
        assertNotNull("Rendered frame required", bitmap)
        return try {
            val pixels = IntArray(bitmap!!.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertTrue("Frame must contain colored pixels", pixels.count {
                val r = (it shr 16) and 255; val g = (it shr 8) and 255; val b = it and 255
                maxOf(r, g, b) - minOf(r, g, b) > 40
            } > 1_000)
            File(context.filesDir, "format-$name-$phase.jpg").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it)
            }
            pixels.contentHashCode()
        } finally { bitmap?.recycle() }
    }

    private inner class Callback : PlayerManager.Callback {
        override fun onPrepare() {}
        override fun onTracksChanged() {}
        override fun onDecodeChanged() {}
        override fun onMediaOptionsChanged() {}
        override fun onError(msg: String) { callbackError = msg }
        override fun onPlayerRebuild(newPlayer: Player) {
            activity.view.player = newPlayer
            manager.bindPlayerView(activity.view)
            newPlayer.volume = 0f
        }
        override fun onDanmakuSourceChanged(uri: Uri?) {}
        override fun onDanmakuConfigChanged(config: DanmakuConfig?) {}
        override fun onDanmakuEnabledChanged(enabled: Boolean) {}
        override fun onDanmakuSent(text: String?) {}
    }

    private fun await(timeout: Long, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (!predicate()) {
            assertTrue("Timed out", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(80)
        }
    }

    private fun <T> main(action: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(action()) }
        return result.get()
    }
}
