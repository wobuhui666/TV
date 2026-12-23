package com.fongmi.android.tv.ui.activity

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.media3.common.MediaMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.R
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.test.NativeUiEvidence
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView
import com.fongmi.android.tv.ui.custom.PlaybackFeedbackView
import com.fongmi.android.tv.ui.custom.SeekPreview
import com.github.catvod.utils.Prefers
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlaybackFeedbackAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: CastActivity
    private val saved = mutableMapOf<String, Any?>()

    @Before fun setup() {
        val context = instrumentation.targetContext
        assertEquals("com.fongmi.android.tv.preview", context.packageName)
        for (key in listOf("player_engine", "background", "tunnel", "render")) saved[key] = Prefers.getPrefers().all[key]
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO)
        PlayerSetting.putBackground(0)
        activity = instrumentation.startActivitySync(
            Intent(context, CastActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as CastActivity
        await("Playback window") { activity.hasWindowFocus() && activity.isPlaybackReady }
    }

    @After fun cleanup() {
        if (::activity.isInitialized) {
            main { activity.finish() }
            await("Playback closed") { activity.isDestroyed }
        }
        saved.forEach { (key, value) -> if (value == null) Prefers.remove(key) else Prefers.put(key, value) }
    }

    @Test fun repeatedSeeksKeepTheirLayoutAndSwitchCleanlyToOtherFeedback() {
        val view = requireNotNull(activity.findViewById<PlaybackFeedbackView>(R.id.feedback))
        main {
            requireNotNull(activity.findViewById<View>(R.id.progress)).visibility = View.GONE
            view.showSeek(SeekPreview.offset(3_580_000, 7_200_000, 0))
        }
        await("Initial measurement") { view.isShown && view.width > 0 && !view.isLayoutRequested }
        main {
            for (seconds in -60L..60L) view.showSeek(SeekPreview.offset(3_580_000, 7_200_000, seconds * 1000))
            assertFalse("Repeated seeks across the hour must not relayout", view.isLayoutRequested)
            assertTrue(requireNotNull(view.contentDescription).endsWith("+ 60 s"))
            view.showSeek(SeekPreview.offset(27_000, 499_000, -25_000))
        }
        NativeUiEvidence.capture("feedback-rewind")
        main {
            view.showBriefSeek(SeekPreview.offset(27_000, 0, -5_000))
            assertFalse(requireNotNull(view.contentDescription).contains("/"))
            view.showSpeed(1.75f)
        }
        NativeUiEvidence.capture("feedback-speed")
        main {
            assertEquals("1.75×", view.contentDescription)
            view.showBrightness(68)
            assertEquals("68%", view.contentDescription)
        }
        NativeUiEvidence.capture("feedback-brightness")
        main {
            view.showVolume(42)
            assertEquals("42%", view.contentDescription)
        }
        NativeUiEvidence.capture("feedback-volume")
        main {
            assertTrue(view.isShown)
            view.visibility = View.GONE
            view.showBriefSeek(SeekPreview.offset(27_000, 499_000, 10_000))
        }
        await("Media key timeout") { view.visibility == View.GONE }
    }

    @Test fun remoteReleaseSeeksThePlayingVideoAndCanceledReleaseDoesNot() {
        val media = File(activity.filesDir, "core-fixtures/base.mp4")
        assertTrue(media.isFile)
        val controls = requireNotNull(activity.findViewById<JetStreamVodControlView>(R.id.jetstream))
        main {
            activity.player().start(PlaySpec.from("feedback", Uri.fromFile(media).toString(), emptyMap(), MediaMetadata.EMPTY), 20_000)
        }
        await("Seekable Exo playback") { activity.canSeek() && activity.player().isPlaying && activity.player().position > 300 }
        val right = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        main { assertTrue(activity.dispatchKeyEvent(right)) }
        await("Preview while holding Right") { controls.isSeekPreviewVisible() && controls.isShown }
        NativeUiEvidence.capture("feedback-exo-forward")
        main {
            assertTrue(activity.player().position < 10_000)
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(right, KeyEvent.ACTION_UP)))
        }
        await("Resumed after one forward jump") {
            !controls.isSeekPreviewVisible() && activity.player().isPlaying && activity.player().position >= 10_000
        }
        val left = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        main {
            assertTrue(activity.player().position < 20_000)
            assertTrue(activity.dispatchKeyEvent(left))
            assertTrue(controls.isSeekPreviewVisible())
            val release = KeyEvent.changeAction(left, KeyEvent.ACTION_UP)
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeFlags(release, KeyEvent.FLAG_CANCELED)))
            assertFalse(controls.isSeekPreviewVisible())
        }
        SystemClock.sleep(500)
        main { assertTrue(activity.player().isPlaying && activity.player().position >= 10_000) }
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(description: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < end) {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(50)
        }
        fail(description)
    }
}
