package com.fongmi.android.tv.ui.activity;

import static android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;

import androidx.compose.runtime.State;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import androidx.test.uiautomator.UiDevice;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.setting.PauseScreensaver;
import com.fongmi.android.tv.setting.PlaybackClockMode;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.test.NativeUiEvidence;
import com.fongmi.android.tv.ui.custom.JetStreamSettingView;
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView;
import com.fongmi.android.tv.ui.custom.ProgressLayout;
import com.github.catvod.utils.Prefers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Uses the same local core-fixtures/base.mp4 as PlayerRebuildStateTest. */
@RunWith(AndroidJUnit4.class)
public class PauseScreensaverAndroidTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Map<String, Object> saved = new HashMap<>();
    private TvPlaybackActivity activity;
    private SettingActivity settings;

    @Before public void setUp() {
        for (String key : List.of(PauseScreensaver.KEY, PlayerSetting.KEY_PLAYBACK_CLOCK_MODE, "player_engine", "background", "tunnel")) {
            saved.put(key, Prefers.getPrefers().getAll().get(key));
        }
        Prefers.remove(PauseScreensaver.KEY);
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
        PlayerSetting.putBackground(0);
        PlayerSetting.putPlaybackClockMode(PlaybackClockMode.ALWAYS);
    }

    @After public void tearDown() {
        if (settings != null) main(settings::finish);
        closePlayback();
        saved.forEach((key, value) -> {
            if (value == null) Prefers.remove(key);
            else Prefers.put(key, value);
        });
    }

    @Test public void settingsDefaultToSystemAndPersistSelection() throws Exception {
        assertEquals(PauseScreensaver.SYSTEM, PauseScreensaver.get());
        settings = (SettingActivity) launch(SettingActivity.class);
        await(settings::hasWindowFocus);
        main(() -> {
            JetStreamSettingView view = settings.findViewById(R.id.settingView);
            view.showSection(JetStreamSettingView.SECTION_PLAYBACK);
            view.requestInitialFocus();
        });
        UiDevice remote = UiDevice.getInstance(instrumentation);
        // As in ExoSpectrumAndroidTest, follow actual D-pad focus even when Compose merges row text.
        var field = JetStreamSettingView.class.getDeclaredField("focusedRowKey$delegate");
        field.setAccessible(true);
        State<?> focus = (State<?>) field.get(settings.findViewById(R.id.settingView));
        instrumentation.waitForIdleSync();
        for (int i = 0; i < 15 && !PauseScreensaver.KEY.equals(focus.getValue()); ++i) {
            remote.pressDPadDown();
            SystemClock.sleep(200);
        }
        assertEquals(PauseScreensaver.KEY, focus.getValue());
        remote.pressDPadCenter();
        await(() -> !settings.hasWindowFocus());
        NativeUiEvidence.capture("pause-screensaver-options");
        // On touch-capable devices the first Down can focus the checked row without advancing.
        remote.pressDPadDown();
        if (PauseScreensaver.SYSTEM.label(settings).equals(awaitFocusedOption())) remote.pressDPadDown();
        assertEquals(PauseScreensaver.ONE_MINUTE.label(settings), awaitFocusedOption());
        remote.pressDPadCenter();
        await(() -> settings.hasWindowFocus() && PauseScreensaver.get() == PauseScreensaver.ONE_MINUTE);
        NativeUiEvidence.capture("pause-screensaver-selected");
        main(settings::finish);
        await(settings::isDestroyed);
        settings = null;
        assertEquals(PauseScreensaver.ONE_MINUTE, PauseScreensaver.get());
    }

    private Object awaitFocusedOption() {
        AtomicReference<Object> option = new AtomicReference<>();
        await(() -> {
            try {
                for (View root : WindowInspectorCompat.getGlobalWindowViews()) {
                    if (root.hasWindowFocus() && root.findFocus() instanceof ListView choices) {
                        option.set(choices.getSelectedItem());
                        return option.get() != null;
                    }
                }
            } catch (WindowInspectorCompat.ViewRetrievalException error) {
                throw new AssertionError("Cannot inspect pause screensaver options", error);
            }
            return false;
        });
        return option.get();
    }

    @Test public void allTvPlayersReleaseScreenAndConsumeTheEntireWakePress() throws Exception {
        File media = new File(instrumentation.getTargetContext().getFilesDir(), "core-fixtures/base.mp4");
        assertTrue("Install the local video fixture first", media.isFile());
        PauseScreensaver.ONE_MINUTE.save();
        // Exercise the production scheduler without waiting a full minute for each interaction.
        var delay = TvPlaybackActivity.class.getDeclaredField("delayMs");
        delay.setAccessible(true);
        for (Class<?> type : List.of(VideoActivity.class, LiveActivity.class, CastActivity.class)) {
            activity = (TvPlaybackActivity) launch(type);
            await(() -> activity.hasWindowFocus() && activity.isPlaybackReady());
            if (type == VideoActivity.class) {
                await(() -> progress().isEmpty());
                main(() -> {
                    // Match VideoActivity.updateFullscreenViews after restoring the empty fixture.
                    progress().showContent();
                    activity.findViewById(R.id.detail).setVisibility(View.GONE);
                    activity.findViewById(R.id.scroll).setVisibility(View.GONE);
                });
            }
            main(() -> {
                String key = activity.getPlaybackKey();
                activity.player().start(PlaySpec.from(key == null ? "fixture" : key,
                        Uri.fromFile(media).toString(), Map.of(), MediaMetadata.EMPTY), 20_000);
            });
            await(() -> activity.player().isPlaying() && keepsScreenOn() && activity.player().getPosition() > 300);
            main(() -> assertTrue(activity.findViewById(R.id.playbackClock).isShown()));
            if (type == VideoActivity.class || type == CastActivity.class) checkRemotePauseInfo();
            assertEquals(60_000L, delay.getLong(activity));
            delay.setLong(activity, 1500);
            main(() -> activity.controller().pause());
            await(() -> paused() && !keepsScreenOn());
            SystemClock.sleep(900);
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_SHIFT_LEFT);
            SystemClock.sleep(850);
            main(() -> assertFalse(covered()));
            await(this::covered);
            if (type == VideoActivity.class) NativeUiEvidence.capture("pause-screensaver-black");
            assertBlackScreen();
            main(() -> {
                long now = SystemClock.uptimeMillis();
                for (int repeat : new int[]{0, 1, 2}) {
                    assertTrue(activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat)));
                }
                assertTrue(activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0)));
                assertFalse(covered());
            });
            instrumentation.waitForIdleSync();
            main(() -> assertTrue(paused()));
            if (type == VideoActivity.class) NativeUiEvidence.capture("pause-screensaver-awake");
            await(this::covered);
            main(() -> {
                long now = SystemClock.uptimeMillis();
                for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                    MotionEvent event = MotionEvent.obtain(now, now, action, 200, 200, 0);
                    try {
                        assertTrue(activity.dispatchTouchEvent(event));
                    } finally {
                        event.recycle();
                    }
                }
                assertTrue(paused() && !covered());
            });
            await(this::covered);
            main(() -> activity.getOnBackPressedDispatcher().onBackPressed());
            main(() -> assertTrue(paused() && !covered() && !activity.isFinishing()));
            await(this::covered);
            main(() -> activity.controller().play());
            await(() -> activity.player().isPlaying() && !covered() && keepsScreenOn());
            if (type != LiveActivity.class) main(() -> {
                JetStreamVodControlView controls = activity.findViewById(R.id.jetstream);
                assertFalse(controls.isInfoVisible());
            });
            closePlayback();
        }
    }

    private void checkRemotePauseInfo() {
        JetStreamVodControlView controls = activity.findViewById(R.id.jetstream);
        await(() -> activity.controller().isPlaying());
        main(() -> {
            pressCenter();
            // Before the service processes pause(), the key release must already show the card.
            assertTrue(controls.isShown() && controls.isCenterInfoVisible());
            assertEquals(1f, activity.findViewById(R.id.control).getAlpha(), 0f);
            assertFalse(controls.isControlsVisible() || controls.isSeekPreviewVisible());
        });
        Rect icon = new Rect();
        await(() -> {
            ArrayList<View> icons = new ArrayList<>();
            controls.findViewsWithText(icons, activity.getString(R.string.pause), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            return paused() && icons.size() == 1 && icons.get(0).isShown() && icons.get(0).getGlobalVisibleRect(icon);
        });
        assertPauseIconDrawn(icon);
        if (activity instanceof VideoActivity) NativeUiEvidence.capture("remote-pause-info");
        main(() -> {
            pressCenter();
            assertFalse(controls.isInfoVisible());
        });
        await(() -> activity.player().isPlaying() && !controls.isShown());

        // A media session can also pause the player without a local center key.
        main(() -> activity.player().getPlayer().pause());
        await(() -> paused() && controls.isShown() && controls.isCenterInfoVisible());
        main(() -> {
            activity.getOnBackPressedDispatcher().onBackPressed();
            activity.onSizeChanged(activity.player().getPlayer().getVideoSize());
            assertTrue(paused());
            assertFalse(controls.isInfoVisible());
            pressCenter();
            assertFalse(controls.isInfoVisible());
        });
        await(() -> activity.player().isPlaying() && keepsScreenOn() && !controls.isShown());
    }

    private void assertPauseIconDrawn(Rect icon) {
        // isShown() can be true before the first frame is on screen. Check the two white bars.
        long until = SystemClock.uptimeMillis() + 3000;
        do {
            Bitmap frame = instrumentation.getUiAutomation().takeScreenshot();
            assertNotNull(frame);
            try {
                int bars = 0;
                boolean white = false;
                for (int x = icon.left + icon.width() / 4; x < icon.right - icon.width() / 4; x++) {
                    int color = frame.getPixel(x, icon.centerY());
                    boolean bright = Color.red(color) > 235 && Color.green(color) > 235 && Color.blue(color) > 235;
                    if (bright && !white) bars++;
                    white = bright;
                }
                if (bars == 2) return;
            } finally {
                frame.recycle();
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < until);
        fail("Pause icon was not drawn in " + icon);
    }

    private void pressCenter() {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(now, now, action, KeyEvent.KEYCODE_DPAD_CENTER, 0)));
        }
    }

    private ProgressLayout progress() {
        return activity.findViewById(R.id.progressLayout);
    }

    private boolean paused() {
        Player player = activity.player().getPlayer();
        return !player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY;
    }

    private boolean keepsScreenOn() {
        return (activity.getWindow().getAttributes().flags & FLAG_KEEP_SCREEN_ON) != 0;
    }

    private boolean covered() {
        return activity.findViewById(R.id.pause_screensaver) != null;
    }

    private void assertBlackScreen() {
        instrumentation.waitForIdleSync();
        SystemClock.sleep(150);
        Bitmap image = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(image);
        try {
            for (int x = 10; x < image.getWidth(); x += 30) {
                for (int y = 10; y < image.getHeight(); y += 30) assertEquals(Color.BLACK, image.getPixel(x, y));
            }
        } finally {
            image.recycle();
        }
    }

    private Activity launch(Class<?> type) {
        return instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), type)
                .putExtra("empty", false).putExtra("cast", true).putExtra("name", "Pause test").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void closePlayback() {
        if (activity == null) return;
        main(activity::finish);
        await(activity::isDestroyed);
        activity = null;
    }

    private void main(Runnable action) {
        instrumentation.runOnMainSync(action);
    }

    private void await(BooleanSupplier condition) {
        long until = SystemClock.uptimeMillis() + 15_000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < until) {
            main(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            SystemClock.sleep(50);
        }
        fail("Timed out on " + (activity == null ? "settings" : activity.getClass().getSimpleName()));
    }
}
