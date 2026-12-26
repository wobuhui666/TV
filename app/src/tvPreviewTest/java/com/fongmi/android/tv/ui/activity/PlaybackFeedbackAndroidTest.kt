package com.fongmi.android.tv.ui.activity

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.MediaMetadata
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.R
import com.fongmi.android.tv.dlna.CastAction
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.player.skip.SkipSegment.Type
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.test.NativeUiEvidence
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView
import com.fongmi.android.tv.ui.custom.PlaybackFeedbackView
import com.fongmi.android.tv.ui.custom.PlaybackSpecsBackdrop
import com.fongmi.android.tv.ui.custom.SeekPreview
import com.fongmi.android.tv.ui.custom.SkipPromptView
import com.github.catvod.utils.Prefers
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

@RunWith(AndroidJUnit4::class)
class PlaybackFeedbackAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val seekFixture = File(instrumentation.targetContext.cacheDir, "feedback-seek.mp4")
    private lateinit var activity: CastActivity
    private val saved = mutableMapOf<String, Any?>()

    @Before fun setup() {
        val context = instrumentation.targetContext
        assertEquals("com.fongmi.android.tv.preview", context.packageName)
        for (key in listOf("player_engine", "background", "tunnel", "render", "speed")) saved[key] = Prefers.getPrefers().all[key]
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO)
        PlayerSetting.putBackground(0)
        PlayerSetting.putRender(PlayerSetting.RENDER_SURFACE)
        activity = instrumentation.startActivitySync(
            Intent(context, CastActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as CastActivity
        await("Playback window") { activity.hasWindowFocus() && activity.isPlaybackReady }
    }

    @After fun cleanup() {
        if (::activity.isInitialized) {
            main { activity.finish() }
            await("Playback closed") { activity.isDestroyed }
            seekFixture.delete()
        }
        saved.forEach { (key, value) -> if (value == null) Prefers.remove(key) else Prefers.put(key, value) }
    }

    private fun paintScene() {
        val player = requireNotNull(activity.findViewById<PlayerView>(R.id.player))
        await("Surface ready") {
            (player.videoSurfaceView as? SurfaceView)?.holder?.surface?.isValid == true
        }
        val fixture = File(activity.filesDir, "core-fixtures/scene.jpg")
        val image = requireNotNull(BitmapFactory.decodeFile(fixture.path)
            ?: BitmapFactory.decodeResource(activity.resources, R.drawable.wallpaper_4))
        main {
            requireNotNull(activity.findViewById<View>(R.id.progress)).visibility = View.GONE
            player.setShutterBackgroundColor(Color.TRANSPARENT)
            val holder = (player.videoSurfaceView as SurfaceView).holder
            val canvas = requireNotNull(holder.lockCanvas())
            try {
                canvas.drawBitmap(image, null, Rect(0, 0, canvas.width, canvas.height), null)
            } finally {
                holder.unlockCanvasAndPost(canvas)
                image.recycle()
            }
        }
        SystemClock.sleep(400)
    }

    @Test fun skipUndoSupportsRemoteAndTouchAndExpiresWithoutInput() {
        paintScene()
        lateinit var prompt: SkipPromptView
        var clicks = 0
        var dismissed = 0
        val onDismiss = Runnable { dismissed++ }
        main {
            val frame = requireNotNull(activity.findViewById<ViewGroup>(R.id.video))
            val config = Configuration(activity.resources.configuration).apply { setLocale(java.util.Locale.SIMPLIFIED_CHINESE) }
            val context = ContextThemeWrapper(activity, 0).apply { applyOverrideConfiguration(config) }
            val layout = LayoutInflater.from(activity).cloneInContext(context)
                .inflate(R.layout.view_widget_vod, frame, false) as ViewGroup
            prompt = requireNotNull(layout.findViewById(R.id.skipPrompt))
            layout.removeView(prompt)
            frame.addView(prompt)
            prompt.setOnClickListener {
                clicks++
                prompt.hidePrompt()
            }
            prompt.showUndo(Type.INTRO, onDismiss)
        }
        await("Prompt on video") { prompt.isOffering() && prompt.background != null && prompt.alpha == 1f }
        NativeUiEvidence.capture("skip-intro")
        val key = keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        main {
            assertFalse(prompt.isFocusable)
            assertTrue(prompt.left > requireNotNull(activity.findViewById<View>(R.id.video)).width / 2)
            assertTrue(prompt.consumeConfirm(key, true))
            assertTrue(prompt.consumeConfirm(KeyEvent.changeTimeRepeat(key, SystemClock.uptimeMillis(), 1), true))
            assertEquals(0, clicks)
            assertTrue(prompt.consumeConfirm(KeyEvent.changeAction(key, KeyEvent.ACTION_UP), true))
            assertEquals(1, clicks)
            assertFalse(prompt.isClickable)
            assertFalse(prompt.consumeConfirm(key, true))
        }
        await("Return closes the prompt") { !prompt.isShown && prompt.background == null }
        main {
            assertEquals(1, dismissed)
            prompt.showUndo(Type.CREDITS, onDismiss)
        }
        await("Credits on video") { prompt.isOffering() && prompt.background != null && prompt.alpha == 1f }
        NativeUiEvidence.capture("skip-credits")
        main {
            assertTrue(prompt.consumeConfirm(key, true))
            prompt.clear()
            prompt.showUndo(Type.INTRO, onDismiss)
            assertTrue(prompt.consumeConfirm(KeyEvent.changeAction(key, KeyEvent.ACTION_UP), true))
            assertEquals(1, clicks)
            assertTrue(prompt.performClick())
            assertEquals(2, clicks)
            assertEquals(3, dismissed)
            prompt.showUndo(Type.CREDITS, onDismiss)
        }
        SystemClock.sleep(4_000)
        main { assertTrue(prompt.isOffering()) }
        await("Undo expires", 4_000) { !prompt.isShown && prompt.background == null }
        main {
            assertFalse(prompt.isActive())
            assertFalse(prompt.performClick())
            assertEquals(2, clicks)
            assertEquals(4, dismissed)
        }
    }

    @Test fun blurIsBoundedAndCancelledWhenTheAnimatedPillCloses() {
        val view = requireNotNull(activity.findViewById<PlaybackFeedbackView>(R.id.feedback))
        paintScene()
        main { view.showSeek(SeekPreview.offset(2_000, 499_000, 25_000)) }
        await("Sampling started") { field(view, "backdrop") != null }
        val sampler = requireNotNull(field(view, "backdrop") as? PlaybackSpecsBackdrop)
        await("Blurred pixels and completed entrance") {
            field(sampler, "displayed") != null && view.scaleX == 1f && view.alpha == 1f
        }
        main {
            val pixels = field(sampler, "displayed") as Bitmap
            assertTrue(pixels.width in 1..80 && pixels.height in 1..20)
            assertFalse(view.isFocusable || view.isClickable)
        }
        NativeUiEvidence.capture("feedback-glass")
        main { view.dismiss() }
        await("Animated exit") { view.visibility == View.GONE }
        main {
            assertNull(field(sampler, "displayed"))
            assertFalse(field(sampler, "running") as Boolean)
            assertTrue(field(sampler, "samples") as Int in 1..4)
            view.showSeek(SeekPreview.offset(245_000, 499_000, -25_000))
        }
        NativeUiEvidence.capture("feedback-glass-rewind")
        main {
            view.dismiss()
            view.showSpeed(1.75f)
        }
        NativeUiEvidence.capture("feedback-glass-speed")
        main {
            assertTrue("A cancelled exit must not hide new feedback", view.isShown)
            view.dismiss()
        }
        await("Speed exit") { !view.isShown }
        main { view.showBrightness(68) }
        NativeUiEvidence.capture("feedback-glass-brightness")
        main { view.dismiss() }
        await("Brightness exit") { !view.isShown }
        main { view.showVolume(42) }
        NativeUiEvidence.capture("feedback-glass-volume")
        main { view.dismiss() }
        await("Volume exit") { !view.isShown }
        val controls = requireNotNull(activity.findViewById<JetStreamVodControlView>(R.id.jetstream))
        val matches = ArrayList<View>()
        main {
            controls.setMediaTitle("The Last Flight", "", "")
            controls.setInfoState(true, true, "1920 × 1080", 1_230_000L, 3_600_000L)
            requireNotNull(activity.findViewById<View>(R.id.control)).visibility = View.VISIBLE
        }
        await("Pause icon with a single blurred sample") {
            matches.clear()
            controls.findViewsWithText(matches, activity.getString(R.string.pause), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            val icon = matches.singleOrNull() as? PlaybackFeedbackView ?: return@await false
            val blur = field(icon, "backdrop") as? PlaybackSpecsBackdrop ?: return@await false
            field(blur, "displayed") != null && field(blur, "samples") == 1 && icon.alpha == 1f
        }
        NativeUiEvidence.capture("feedback-glass-paused")
        val icon = matches.single() as PlaybackFeedbackView
        main { controls.setInfoState(false, false, "", 0, 0) }
        await("Pause exit") { !icon.isActive() && field(icon, "backdrop") == null }
    }

    private fun field(owner: Any, name: String): Any? =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)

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
            assertTrue(requireNotNull(view.contentDescription).endsWith("+60 s"))
            view.showSeek(SeekPreview.offset(27_000, 499_000, -25_000))
        }
        NativeUiEvidence.capture("feedback-rewind")
        main {
            val lineHeight = view.resources.getDimension(R.dimen.playback_feedback_text)
            assertTrue("Stacked seek feedback", view.height in (3.5f * lineHeight).toInt()..(3.9f * lineHeight).toInt())
            assertTrue("Short clocks fit the capsule", view.width.toFloat() / view.height in 2.5f..3.0f)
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
        main {
            view.showBriefSeek(SeekPreview.offset(27_000, 499_000, 10_000))
            view.showSeek(SeekPreview.offset(37_000, 499_000, -10_000))
        }
        SystemClock.sleep(900)
        main { assertTrue("A media key timeout must not dismiss a held seek", view.isShown) }
    }

    @Test fun progressFollowsThePreviewEvenWithinTheSameDisplayedSecond() {
        main {
            val view = PlaybackFeedbackView(activity)
            view.showSeek(SeekPreview.scrub(0, 1_000, 100))
            val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            view.measure(spec, spec)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                val x = view.width / 3
                val y = (view.height * 0.55f).toInt()
                view.draw(Canvas(bitmap))
                val empty = Color.red(bitmap.getPixel(x, y))
                val description = view.contentDescription
                view.showSeek(SeekPreview.scrub(0, 1_000, 400))
                assertEquals(description, view.contentDescription)
                assertFalse(view.isLayoutRequested)
                bitmap.eraseColor(Color.TRANSPARENT)
                view.draw(Canvas(bitmap))
                val filled = Color.red(bitmap.getPixel(x, y))
                assertTrue("Track fill at 40% ($filled) must exceed 10% ($empty)", filled > empty + 80)

                // A scrub on the existing time bar retains both labels and omits the track.
                view.showScrub(SeekPreview.scrub(0, 1_000, 400))
                assertEquals(description, view.contentDescription)
                view.measure(spec, spec)
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                assertTrue(view.height < bitmap.height)
                bitmap.eraseColor(Color.TRANSPARENT)
                view.draw(Canvas(bitmap))
                assertTrue("No duplicate track", Color.red(bitmap.getPixel(x, view.height / 2)) < empty)
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test fun committedSeekDoesNotReappearWhenItsParentBecomesVisibleAgain() {
        val view = requireNotNull(activity.findViewById<PlaybackFeedbackView>(R.id.feedback))
        val widget = requireNotNull(activity.findViewById<View>(R.id.widget))
        main { view.showSeek(SeekPreview.offset(27_000, 499_000, 25_000)) }
        await("Seek feedback shown") { view.isShown && view.isActive() }
        main {
            view.dismissSeekAfter()
            widget.visibility = View.INVISIBLE
            assertFalse(view.isActive())
            widget.visibility = View.VISIBLE
            assertEquals(View.GONE, view.visibility)
            assertFalse(view.isShown)
        }
    }

    @Test fun shortClipSupportsTheSameSeekCommandAsMobileVideoGestures() {
        val uri = Uri.fromFile(File(activity.filesDir, "core-fixtures/base.mp4")).toString()
        main { activity.player().start(PlaySpec.from("short", uri, emptyMap(), MediaMetadata.EMPTY), 20_000) }
        await("Short seekable clip") {
            activity.player().isPlaying && activity.player().duration in 1L..59_999L && activity.canSeekInCurrentItem()
        }
        main {
            assertTrue(activity.isNativePlaybackCurrent)
            assertTrue(activity.player().position < 10_000)
            activity.seekTo(10_000L)
        }
        await("Seek on a clip under one minute") { activity.player().isPlaying && activity.player().position >= 10_000 }
    }

    @Test fun releasingSpeedKeyAfterCastReplacementKeepsTheNewSpeed() {
        val first = Uri.fromFile(seekableVideo()).toString()
        val next = Uri.fromFile(File(activity.filesDir, "core-fixtures/base.mp4")).toString()
        main {
            PlayerSetting.putSpeed(2f)
            activity.player().start(PlaySpec.from("first", first, emptyMap(), MediaMetadata.EMPTY), 20_000)
        }
        await("First cast playing") { activity.player().isPlaying && activity.player().position > 300 }
        val feedback = requireNotNull(activity.findViewById<PlaybackFeedbackView>(R.id.feedback))
        val up = keyDown(KeyEvent.KEYCODE_DPAD_UP)
        main {
            activity.player().setSpeed(1.5f)
            assertEquals(1.5f, activity.player().speed, 0f)
            activity.dispatchKeyEvent(up)
            activity.dispatchKeyEvent(KeyEvent.changeTimeRepeat(up, SystemClock.uptimeMillis(), 1, KeyEvent.FLAG_LONG_PRESS))
            assertEquals(2f, activity.player().speed, 0f)
            assertTrue(feedback.isShown)
            instrumentation.callActivityOnNewIntent(activity, Intent(activity, CastActivity::class.java)
                .putExtra(CastAction.KEY_EXTRA, CastAction(next, "", emptyMap())))
        }
        await("Replacement cast playing") {
            activity.player().key == next && activity.player().isPlaying && !feedback.isShown
        }
        main {
            assertEquals(1f, activity.player().speed, 0f)
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(up, KeyEvent.ACTION_UP)))
            assertEquals(1f, activity.player().speed, 0f)
            assertFalse(requireNotNull(activity.findViewById<JetStreamVodControlView>(R.id.jetstream)).isControlsVisible())
        }
    }

    @Test fun remoteReleaseSeeksThePlayingVideoAndCanceledReleaseDoesNot() {
        val media = seekableVideo()
        val controls = requireNotNull(activity.findViewById<JetStreamVodControlView>(R.id.jetstream))
        main {
            activity.player().start(PlaySpec.from("feedback", Uri.fromFile(media).toString(), emptyMap(), MediaMetadata.EMPTY), 20_000)
        }
        await("Seekable Exo playback") { activity.canSeek() && activity.player().isPlaying && activity.player().position > 300 }
        val right = keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        main { assertTrue(activity.dispatchKeyEvent(right)) }
        val feedback = requireNotNull(activity.findViewById<PlaybackFeedbackView>(R.id.feedback))
        await("Preview while holding Right") {
            controls.isSeekPreviewVisible() && feedback.isShown && feedback.width > 0 && !controls.isShown
        }
        NativeUiEvidence.capture("feedback-exo-forward")
        main {
            assertTrue(activity.player().position < 10_000)
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(right, KeyEvent.ACTION_UP)))
        }
        await("Remote seek committed") { !controls.isSeekPreviewVisible() }
        SystemClock.sleep(900)
        main { assertTrue("Playback callbacks must not cut the hold short", feedback.isShown) }
        await("Committed feedback exits", 2_000) { !feedback.isShown }
        await("Resumed after one forward jump", 5_000) {
            activity.player().isPlaying && activity.player().position >= 10_000
        }
        val left = keyDown(KeyEvent.KEYCODE_DPAD_LEFT)
        main {
            assertTrue(activity.player().position < 20_000)
            assertTrue(activity.dispatchKeyEvent(left))
            assertTrue(controls.isSeekPreviewVisible())
            val release = KeyEvent.changeAction(left, KeyEvent.ACTION_UP)
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeFlags(release, KeyEvent.FLAG_CANCELED)))
            assertFalse(controls.isSeekPreviewVisible())
        }
        SystemClock.sleep(500)
        main {
            assertTrue(activity.player().isPlaying && activity.player().position >= 10_000)
            val rewind = keyDown(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue(activity.dispatchKeyEvent(rewind))
            assertTrue(controls.isSeekPreviewVisible())
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(rewind, KeyEvent.ACTION_UP)))
        }
        await("Rewind on the next valid press", 5_000) {
            !controls.isSeekPreviewVisible() && activity.player().isPlaying && activity.player().position < 10_000
        }
        main {
            val forward = keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(activity.dispatchKeyEvent(forward))
            assertTrue(activity.dispatchKeyEvent(KeyEvent.changeAction(forward, KeyEvent.ACTION_UP)))
            val menu = keyDown(KeyEvent.KEYCODE_MENU)
            activity.dispatchKeyEvent(menu)
            activity.dispatchKeyEvent(KeyEvent.changeAction(menu, KeyEvent.ACTION_UP))
            assertTrue(controls.isControlsVisible())
            assertFalse(controls.isSeekPreviewVisible() || feedback.isShown)
        }
        SystemClock.sleep(500)
        main { assertTrue("Opening controls cancels a queued seek", activity.player().position < 10_000) }
    }

    // Preserve one downTime per physical press, including its release, as SeekKeySequence requires.
    private fun keyDown(code: Int): KeyEvent {
        val now = SystemClock.uptimeMillis()
        return KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0)
    }

    // ExoPlayerEngine treats clips under a minute as live. Remux the 30 s fixture three times.
    private fun seekableVideo(): File {
        val source = File(activity.filesDir, "core-fixtures/base.mp4")
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(seekFixture.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(source.path)
            extractor.selectTrack(0)
            val track = muxer.addTrack(extractor.getTrackFormat(0))
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(64 * 1024)
            val info = MediaCodec.BufferInfo()
            repeat(3) { pass ->
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (extractor.sampleTime >= 0) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, size, pass * 30_000_000L + extractor.sampleTime, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(track, buffer, info)
                    if (!extractor.advance()) break
                }
            }
            muxer.stop()
        } finally {
            muxer.release()
            extractor.release()
        }
        return seekFixture
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(description: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(50)
        }
        fail(description)
    }
}
