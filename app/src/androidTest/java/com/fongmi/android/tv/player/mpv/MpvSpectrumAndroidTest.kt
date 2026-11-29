package com.fongmi.android.tv.player.mpv

import android.content.Intent
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.view.TextureView
import android.view.ViewGroup
import androidx.media3.common.Player
import androidx.media3.common.ForwardingPlayer
import androidx.media3.ui.danmaku.DanmakuConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.player.PlayerManager
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.test.MpvRegressionActivity
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView
import com.github.catvod.utils.Prefers
import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin

/** Uses a disposable package and generated tones; never changes the installed user's player. */
@RunWith(AndroidJUnit4::class)
class MpvSpectrumAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test(timeout = 180000)
    fun shouldFollowRealBandsAndReleaseAnalysisWithControls() {
        assertEquals("Disposable spectrum package only", "com.fongmi.android.tv.spectrum", context.packageName)
        val report = JSONObject().put("device", android.os.Build.MODEL).put("sdk", android.os.Build.VERSION.SDK_INT)
        val media = makeTones()
        val saved = Prefers.getPrefers().all.toMap()
        var activity: MpvRegressionActivity? = null
        var manager: PlayerManager? = null
        try {
            main { PlayerSetting.putPlaybackSpectrum(true) }
            Prefers.put("player_engine", PlayerSetting.ENGINE_MPV)
            Prefers.put("mpv_gpu_next", false)
            Prefers.put("mpv_vulkan", false)
            Prefers.put("mpv_hdr", 2)
            Prefers.put("audio_effect_preset", 0)
            Prefers.put("audio_pass_through", false)
            Prefers.put("ai_subtitle_enabled", false)
            val host = instrumentation.startActivitySync(Intent(context, MpvRegressionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MpvRegressionActivity
            activity = host
            await("available surface") { main { (host.view.videoSurfaceView as? TextureView)?.isAvailable == true } }
            lateinit var controls: JetStreamVodControlView
            val playerManager = main {
                PlayerManager(object : PlayerManager.Callback {
                    override fun onPrepare() {}
                    override fun onTracksChanged() {}
                    override fun onDecodeChanged() {}
                    override fun onMediaOptionsChanged() {}
                    override fun onError(msg: String?) { report.put("playerError", msg) }
                    override fun onPlayerRebuild(newPlayer: Player?) {}
                    override fun onDanmakuSourceChanged(uri: Uri?) {}
                    override fun onDanmakuConfigChanged(config: DanmakuConfig?) {}
                    override fun onDanmakuEnabledChanged(enabled: Boolean) {}
                    override fun onDanmakuSent(text: String?) {}
                }).also { current ->
                    manager = current
                    host.manager = current
                    host.view.player = current.player
                    current.bindPlayerView(host.view)
                    controls = JetStreamVodControlView(host)
                    host.view.addView(controls, ViewGroup.LayoutParams(-1, -1))
                    controls.setPlayer(object : ForwardingPlayer(current.player) {})
                    controls.setSpectrumSource(current.spectrumSource)
                    controls.setMediaTitle("音频频谱", "MPV · 六频段", "")
                    controls.setControlsVisible(false)
                    current.start(PlaySpec.from("spectrum-fixture", Uri.fromFile(media).toString(), emptyMap(),
                        PlayerManager.buildMetadata("Spectrum fixture", "", null)), 30000, 0)
                    current.player.volume = 0f
                }
            }
            val source = requireNotNull(playerManager.spectrumSource)
            await("playing") { main { playerManager.player.isPlaying } }
            assertFalse(hasFilter())
            val spdifBefore = MPVLib.getPropertyString("audio-spdif")
            report.put("outputFormat", MPVLib.getPropertyString("audio-out-params/format"))
            main { controls.setControlsVisible(true) }
            await("spectrum filter") { hasFilter() }
            val measurements = JSONArray()
            val levels = FloatArray(6)
            main { playerManager.player.seekTo(4500) }
            await("first band before transition") {
                source.readSpectrum(levels) && levels.indices.maxByOrNull { levels[it] } == 0
            }
            await("second band transition") {
                source.readSpectrum(levels) && levels.indices.maxByOrNull { levels[it] } == 1
            }
            report.put("transitionLeadMs", 6000 - main { playerManager.player.currentPosition })
            for (band in 0 until 6) {
                main { playerManager.player.seekTo(band * 6000L + 1500) }
                SystemClock.sleep(700)
                await("dominant band $band") {
                    source.readSpectrum(levels) && levels.indices.maxByOrNull { levels[it] } == band
                        && levels[band] > 0.3f
                }
                measurements.put(JSONArray(levels.toList()))
            }
            report.put("sixTones", measurements)
            main { playerManager.player.seekTo(37500) }
            await("silence") { source.readSpectrum(levels) && levels.all { it < 0.03f } }
            report.put("silence", JSONArray(levels.toList()))
            main { playerManager.player.seekTo(13500) }
            await("signal after silence") { source.readSpectrum(levels) && levels[2] > 0.3f }
            SystemClock.sleep(450)
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                File(context.filesDir, "spectrum-controls.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
            main { playerManager.pause() }
            await("paused filter removal") { !hasFilter() }
            assertFalse(source.readSpectrum(levels))
            main { playerManager.play() }
            await("resume") { hasFilter() && source.readSpectrum(levels) && levels[2] > 0.3f }
            val originalPlayer = main { playerManager.player }
            main { PlayerSetting.putPlaybackSpectrum(false) }
            await("setting removes MPV analysis while controls stay visible") { !hasFilter() }
            assertFalse(source.readSpectrum(levels))
            assertTrue(main { controls.isControlsVisible() && playerManager.player.isPlaying })
            assertSame(originalPlayer, main { playerManager.player })
            main { PlayerSetting.putPlaybackSpectrum(true) }
            await("setting resumes MPV analysis") { hasFilter() && source.readSpectrum(levels) }
            report.put("spectrumSetting", "live off/on releases and restores filter without rebuilding player")
            main { controls.setControlsVisible(false) }
            await("hidden filter removal") { !hasFilter() }
            assertFalse(source.readSpectrum(levels))
            report.put("hiddenCpu", cpuWindow())
            main { controls.setControlsVisible(true) }
            await("show again") { hasFilter() && source.readSpectrum(levels) }
            report.put("visibleCpu", cpuWindow())
            source.setSpectrumEnabled(false)
            await("analysis off with controls still visible") { !hasFilter() }
            report.put("visibleWithoutAnalysisCpu", cpuWindow())
            source.setSpectrumEnabled(true)
            await("analysis on with controls still visible") { hasFilter() && source.readSpectrum(levels) }
            report.put("visibleWithAnalysisCpu", cpuWindow())
            assertEquals("Passthrough preference must not change", spdifBefore, MPVLib.getPropertyString("audio-spdif"))
            MPVLib.setPropertyString("audio-spdif", "ac3,dts")
            await("passthrough preference removes analysis") { !hasFilter() }
            assertEquals("ac3,dts", MPVLib.getPropertyString("audio-spdif"))
            MPVLib.setPropertyString("audio-spdif", spdifBefore.orEmpty())
            await("PCM analysis after restoring preference") { hasFilter() }
            main { controls.visibility = android.view.View.GONE }
            await("invisible view filter removal") { !hasFilter() }
            main { controls.visibility = android.view.View.VISIBLE }
            await("visible view reattach") { hasFilter() }
            main {
                controls.setPlayer(null)
                controls.setSpectrumSource(null)
                playerManager.release()
                manager = null
            }
            await("native release") { MpvPlayerEngine.isAvailable() }
            assertFalse(source.readSpectrum(levels))
            report.put("passed", true)
        } finally {
            File(context.filesDir, "spectrum-result.json").writeText(report.toString(2))
            main { manager?.release(); activity?.finish() }
            val edit = Prefers.getPrefers().edit().clear()
            saved.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                }
            }
            edit.commit()
        }
    }

    private fun hasFilter(): Boolean {
        val filters = MPVLib.getPropertyNode("af") as? MPVNode.ArrayNode ?: return false
        return filters.value.any { ((it as? MPVNode.MapNode)?.value?.get("label") as? MPVNode.StringNode)?.value == "tv-spectrum" }
    }

    private fun cpuWindow(): JSONObject {
        val wall = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        SystemClock.sleep(4000)
        return JSONObject().put("wallMs", SystemClock.elapsedRealtime() - wall)
            .put("processCpuMs", Process.getElapsedCpuTime() - cpu)
    }

    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 12000
        while (!condition()) {
            assertTrue(label, SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(50)
        }
    }

    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(block()) }
        return result.get()
    }

    private fun makeTones(): File {
        val rate = 48000
        val seconds = 72
        val frames = rate * seconds
        val bytes = frames * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes).array()
        val frequencies = intArrayOf(80, 200, 500, 1250, 3150, 8000, 0)
        return File(context.filesDir, "spectrum-tones.wav").also { file ->
            file.outputStream().buffered().use { output ->
                output.write(header)
                val buffer = ByteBuffer.allocate(rate * 2).order(ByteOrder.LITTLE_ENDIAN)
                repeat(seconds) { second ->
                    buffer.clear()
                    val frequency = frequencies[(second / 6) % frequencies.size]
                    repeat(rate) { sample -> buffer.putShort((16000 * sin(2 * PI * frequency * sample / rate)).toInt().toShort()) }
                    output.write(buffer.array())
                }
            }
        }
    }
}
