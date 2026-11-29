package com.fongmi.android.tv.service

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.ui.activity.PlaybackRetentionPreviewActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class PlaybackRecreationAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private var activity: PlaybackRetentionPreviewActivity? = null
    private var savedEngine = 0
    private var savedBackground = 0
    private lateinit var sample: File

    @Before fun open() {
        assertTrue(context.packageName.endsWith(".preview"))
        savedEngine = PlayerSetting.getEngine()
        savedBackground = PlayerSetting.getBackground()
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO)
        PlayerSetting.putBackground(0)
        sample = File(context.cacheDir, "retention-fixture.wav")
        val pcm = ByteArray(8000 * 2 * 60)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(pcm.size)
        sample.outputStream().use { it.write(header.array()); it.write(pcm) }
        PlaybackRetentionPreviewActivity.starts = 0
        activity = instrumentation.startActivitySync(Intent(context, PlaybackRetentionPreviewActivity::class.java)
            .putExtra("uri", Uri.fromFile(sample).toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackRetentionPreviewActivity
        await("player prepares") { activity?.ready == true && activity!!.manager().player.playbackState == Player.STATE_READY }
    }

    @After fun close() {
        val current = PlaybackRetentionPreviewActivity.current
        if (current != null) {
            main { current.finish() }
            await("page closes") { current.isDestroyed }
        }
        PlayerSetting.putEngine(savedEngine)
        PlayerSetting.putBackground(savedBackground)
        if (::sample.isInitialized) sample.delete()
    }

    @Test fun shouldRetainPausedPlayerPositionAndSpeedAcrossRepeatedRecreation() {
        val manager = activity!!.manager()
        val service = activity!!.playbackService()
        main { manager.pause(); manager.seekTo(12_000); manager.setSpeed(1.5f) }
        await("seek settles") { manager.position >= 11_900 }
        repeat(2) {
            val previous = activity!!
            main { previous.recreate() }
            await("replacement attaches") {
                val next = PlaybackRetentionPreviewActivity.current
                next != null && next !== previous && next.ready
            }
            activity = PlaybackRetentionPreviewActivity.current
            main {
                assertTrue(previous.isDestroyed)
                assertTrue(activity!!.restored)
                assertSame(service, activity!!.playbackService())
                assertSame(manager, activity!!.manager())
                assertSame(manager.player, activity!!.surfacePlayer())
                assertEquals(Player.STATE_READY, manager.player.playbackState)
                assertFalse(manager.player.playWhenReady)
                assertTrue(manager.position in 11_900..12_100)
                assertEquals(1.5f, manager.speed, 0.001f)
                assertEquals(1, PlaybackRetentionPreviewActivity.starts)
            }
        }
        main { activity!!.finish() }
        await("last owner stops the service") { !PlaybackService.isRunning() }
    }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < end) {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(30)
        }
        fail(label)
    }
}
