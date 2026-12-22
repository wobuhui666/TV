package com.fongmi.android.tv.player.mpv

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.view.TextureView
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.danmaku.DanmakuConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.diagnostics.DiagnosticManager
import com.fongmi.android.tv.player.PlayerManager
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.test.MpvRegressionActivity
import com.github.catvod.crawler.diagnostics.DiagnosticLog
import com.github.catvod.crawler.diagnostics.DiagnosticRedactor
import com.github.catvod.utils.Prefers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32

/** A real ARM player and texture, with a short smoke mode and an explicit 35 minute qualification. */
@RunWith(AndroidJUnit4::class)
class NativePlaybackLongRunAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val firstPlayerError = AtomicReference<JSONObject>()
    private val firstCallbackError = AtomicReference<String>()
    private var activity: MpvRegressionActivity? = null
    private var manager: PlayerManager? = null
    private var began = 0L
    @Volatile private var closed = false

    @Test(timeout = 2_700_000)
    fun continuousPlaybackKeepsTheRequestedEngineAndAdvancesPast29Minutes() {
        assertTrue("Use the disposable native playback package",
            target.packageName.matches(Regex("com\\.fongmi\\.android\\.tv\\.p152native(?:_[0-9]+_[0-9]+)?")))
        assertTrue("This test requires ARM hardware", Build.SUPPORTED_ABIS.any { it.startsWith("arm") })
        assertTrue("An ARM emulator cannot count as a physical device",
            !Build.HARDWARE.contains("ranchu") && !Build.HARDWARE.contains("goldfish"))
        val arguments = InstrumentationRegistry.getArguments()
        val windowMs = arguments.getString("native_longplay_ms", "2100000")!!.toLong()
        require(windowMs in 60_000..2_100_000)
        val engineName = arguments.getString("native_longplay_engine", "mpv")!!
        require(engineName == "mpv" || engineName == "exo")
        val expectedEngine = if (engineName == "mpv") PlayerSetting.ENGINE_MPV else PlayerSetting.ENGINE_EXO
        val media = File(target.filesDir, "native-longplay.mp4")
        assertTrue("Push the generated 45 minute fixture before running", media.isFile)
        val directory = File(target.filesDir, "native-longplay-$engineName").apply { mkdirs() }
        val reportFile = File(directory, "result.json")
        val samplesFile = File(directory, "samples.jsonl").apply { writeText("") }
        val samples = JSONArray()
        val hashes = mutableListOf<Long>()
        val saved = HashMap(Prefers.getPrefers().all)
        val report = JSONObject().put("schema", "tv.native-longplay.v1")
            .put("requestedEngine", engineName).put("windowMs", windowMs)
            .put("sdk", Build.VERSION.SDK_INT).put("model", Build.MODEL)
            .put("hardware", Build.HARDWARE).put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("fixtureBytes", media.length())
            .put("mediaKind", "local-continuous-mp4").put("samples", samples)
            .put("passed", false).put("longRunComplete", false)
        began = SystemClock.elapsedRealtime()
        try {
            DiagnosticManager.start(target)
            main {
                PlayerSetting.putEngine(expectedEngine)
                Prefers.put("preload", false)
                Prefers.put("preload_next", false)
                Prefers.put("community_skip_enabled", false)
                Prefers.put("audio_effect_preset", 0)
                Prefers.put("audio_pass_through", false)
                Prefers.put("ai_subtitle_enabled", false)
                Prefers.put("tunnel", false)
            }
            activity = instrumentation.startActivitySync(Intent(target, MpvRegressionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MpvRegressionActivity
            main {
                activity!!.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity!!.view.setUseController(false)
            }
            await(15_000) { value {
                activity!!.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && activity!!.hasWindowFocus()
                    && (activity!!.view.videoSurfaceView as? TextureView)?.isAvailable == true
            } }
            main {
                val active = PlayerManager(callback)
                manager = active
                activity!!.manager = active
                // PlayerManager's constructor does not invoke the rebuild callback.
                callback.onPlayerRebuild(active.player)
                active.bindPlayerView(activity!!.view)
                active.start(PlaySpec.from("native-longplay-fixture", Uri.fromFile(media).toString(),
                    emptyMap(), MediaMetadata.EMPTY), 30_000, 0)
                active.setSpeed(1.0f)
                active.setRepeatOne(false)
                active.player.volume = 0f
                assertEquals("A factory fallback cannot count as MPV coverage", expectedEngine, active.engine)
                if (engineName == "mpv") assertTrue(active.player is MpvPlayer)
                report.put("initialPlayerClass", active.player.javaClass.name)
            }
            await(45_000) { value { manager!!.player.playbackState == Player.STATE_READY && manager!!.position >= 500 } }
            val firstPosition = value { manager!!.position }
            val samplingBegan = SystemClock.elapsedRealtime()
            assertTrue("Fixture must outlast the entire observation", value { manager!!.duration } >= firstPosition + windowMs + 5_000)
            report.put("firstReadyMs", samplingBegan - began).put("firstPositionMs", firstPosition)
            var lastAdvanceAt = samplingBegan
            var lastFrameChangeAt = samplingBegan
            var previousHash: Long? = null
            var previousPosition = firstPosition
            while (SystemClock.elapsedRealtime() - samplingBegan < windowMs) {
                val sample = value {
                    val active = manager!!
                    JSONObject().put("elapsedMs", SystemClock.elapsedRealtime() - samplingBegan)
                        .put("positionMs", active.position).put("state", active.player.playbackState)
                        .put("engine", active.engine).put("playing", active.player.isPlaying)
                        .put("focused", activity!!.hasWindowFocus())
                        .put("javaHeapBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
                        .put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize()).put("pssKiB", Debug.getPss())
                }
                val hash = frameHash(directory, samples.length())
                if (hash != null) {
                    hashes.add(hash)
                    sample.put("frameCrc32", hash)
                    if (hash != previousHash) lastFrameChangeAt = SystemClock.elapsedRealtime()
                    previousHash = hash
                }
                samples.put(sample)
                samplesFile.appendText(sample.toString() + "\n")
                reportFile.writeText(report.toString(2))
                assertEquals("Engine changed during continuous playback", expectedEngine, sample.getInt("engine"))
                assertTrue("First player error: ${firstPlayerError.get()}", firstPlayerError.get() == null)
                assertTrue("Playback callback failed: ${firstCallbackError.get()}", firstCallbackError.get() == null)
                assertTrue("The playback host lost window focus", sample.getBoolean("focused"))
                val position = sample.getLong("positionMs")
                if (position > previousPosition + 100) lastAdvanceAt = SystemClock.elapsedRealtime()
                assertTrue("Playback stopped advancing for 30 seconds", SystemClock.elapsedRealtime() - lastAdvanceAt < 30_000)
                assertTrue("Texture output stopped changing for 30 seconds", SystemClock.elapsedRealtime() - lastFrameChangeAt < 30_000)
                previousPosition = position
                SystemClock.sleep(10_000)
            }
            val observedMs = SystemClock.elapsedRealtime() - samplingBegan
            val advanceMs = value { manager!!.position } - firstPosition
            assertEquals("Engine changed at the end of playback", expectedEngine, value { manager!!.engine })
            assertTrue("First player error: ${firstPlayerError.get()}", firstPlayerError.get() == null)
            assertTrue("Playback callback failed: ${firstCallbackError.get()}", firstCallbackError.get() == null)
            assertTrue("Continuous playback did not advance through the observation", advanceMs >= windowMs * 9 / 10)
            assertTrue("Texture output froze in the final observation window", hashes.takeLast(6).distinct().size >= 2)
            report.put("observedMs", observedMs).put("positionAdvanceMs", advanceMs)
                .put("crossed29Minutes", advanceMs >= 1_740_000)
                .put("passed", true).put("longRunComplete", windowMs >= 2_100_000 && observedMs >= 2_100_000)
        } catch (failure: Throwable) {
            report.put("failure", DiagnosticRedactor.redact(failure.toString()).take(2048))
            throw failure
        } finally {
            report.put("firstPlayerError", firstPlayerError.get() ?: JSONObject.NULL)
                .put("firstCallbackError", firstCallbackError.get() ?: JSONObject.NULL)
            closed = true
            val cleanupFailure = runCatching { main {
                activity?.view?.player = null
                manager?.release()
                activity?.finish()
                Prefers.getPrefers().edit().clear().commit()
                saved.forEach { (key, value) -> Prefers.put(key, value) }
            } }.exceptionOrNull()
            if (cleanupFailure != null) report.put("cleanupError", cleanupFailure.javaClass.simpleName)
                .put("passed", false).put("longRunComplete", false)
            runCatching {
                DiagnosticLog.flushIncident("native longplay completed")
                DiagnosticManager.exportZip(target).copyTo(File(directory, "diagnostics.zip"), overwrite = true)
            }.onFailure { report.put("diagnosticExportError", it.javaClass.simpleName) }
            DiagnosticManager.stop()
            reportFile.writeText(report.toString(2))
            if (cleanupFailure != null && !report.has("failure")) throw cleanupFailure
        }
    }

    private fun frameHash(directory: File, index: Int): Long? = value {
        val texture = activity!!.view.videoSurfaceView as? TextureView ?: return@value null
        val bitmap = texture.getBitmap(160, 90) ?: return@value null
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val crc = CRC32()
            for (pixel in pixels) { crc.update(pixel); crc.update(pixel ushr 8); crc.update(pixel ushr 16) }
            if (index == 0 || index % 30 == 0) File(directory, "frame-$index.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            crc.value
        } finally { bitmap.recycle() }
    }

    private fun await(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            assertTrue("Player failed during setup: ${firstPlayerError.get()} ${firstCallbackError.get()}",
                firstPlayerError.get() == null && firstCallbackError.get() == null)
            assertTrue("Setup deadline exceeded", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }

    private fun main(block: () -> Unit) {
        val failure = AtomicReference<Throwable>()
        instrumentation.runOnMainSync { try { block() } catch (error: Throwable) { failure.set(error) } }
        failure.get()?.let { throw it }
    }
    private fun <T> value(block: () -> T): T {
        val result = AtomicReference<T>()
        main { result.set(block()) }
        return result.get()
    }

    private val callback = object : PlayerManager.Callback {
        override fun onPlayerRebuild(player: Player) {
            activity?.view?.player = player
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (closed) return
                    firstPlayerError.compareAndSet(null, JSONObject().put("elapsedMs", SystemClock.elapsedRealtime() - began)
                        .put("errorCode", error.errorCode).put("errorName", error.errorCodeName)
                        .put("originPlayer", player.javaClass.simpleName)
                        .put("message", DiagnosticRedactor.redact(error.message ?: "").take(2048))
                        .put("cause", error.cause?.javaClass?.name ?: JSONObject.NULL))
                    DiagnosticLog.flushIncident("First native longplay player error")
                }
            })
        }
        override fun onError(message: String) {
            if (closed) return
            firstCallbackError.compareAndSet(null, DiagnosticRedactor.redact(message))
            DiagnosticLog.flushIncident("Native longplay playback callback failed")
        }
        override fun onPrepare() = Unit
        override fun onTracksChanged() = Unit
        override fun onDecodeChanged() = Unit
        override fun onMediaOptionsChanged() = Unit
        override fun onDanmakuSourceChanged(uri: Uri?) = Unit
        override fun onDanmakuConfigChanged(config: DanmakuConfig) = Unit
        override fun onDanmakuEnabledChanged(enabled: Boolean) = Unit
        override fun onDanmakuSent(text: String) = Unit
    }
}
