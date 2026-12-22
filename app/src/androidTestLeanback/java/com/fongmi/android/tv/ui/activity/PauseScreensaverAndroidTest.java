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
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.setting.PauseScreensaver;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.test.CoreFixtureServer;
import com.fongmi.android.tv.ui.custom.JetStreamSettingView;
import com.fongmi.android.tv.ui.custom.ProgressLayout;
import com.github.catvod.utils.Prefers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Uses the same base.mp4 loopback fixture as PlayerRebuildStateTest. */
@RunWith(AndroidJUnit4.class)
public class PauseScreensaverAndroidTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Map<String, Object> saved = new HashMap<>();
    private TvPlaybackActivity activity;
    private SettingActivity settings;

    @Before public void setUp() {
        for (String key : List.of(PauseScreensaver.KEY, "playback_clock", "player_engine", "background", "tunnel")) {
            saved.put(key, Prefers.getPrefers().getAll().get(key));
        }
        Prefers.remove(PauseScreensaver.KEY);
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
        PlayerSetting.putBackground(0);
        PlayerSetting.putPlaybackClock(true);
    }

    @After public void tearDown() {
        if (settings != null) main(settings::finish);
        closePlayback();
        CoreFixtureServer.stop();
        saved.forEach((key, value) -> {
            if (value == null) Prefers.remove(key);
            else Prefers.put(key, value);
        });
    }

    @Test public void settingsDefaultToSystemAndPersistSelection() {
        assertEquals(PauseScreensaver.SYSTEM, PauseScreensaver.get());
        settings = (SettingActivity) launch(SettingActivity.class);
        main(() -> {
            JetStreamSettingView view = settings.findViewById(R.id.settingView);
            view.showSection(JetStreamSettingView.SECTION_PLAYBACK);
            view.requestInitialFocus();
        });
        UiDevice remote = UiDevice.getInstance(instrumentation);
        UiObject2 row = null;
        for (int i = 0; i < 12 && row == null; ++i) {
            row = remote.wait(Until.findObject(By.text(settings.getString(R.string.player_pause_screensaver))), 500);
            if (row == null) remote.pressDPadDown();
        }
        assertNotNull(row);
        row.click();
        UiObject2 choice = remote.wait(Until.findObject(By.text(PauseScreensaver.ONE_MINUTE.label(settings))), 4000);
        assertNotNull(choice);
        choice.click();
        await(() -> settings.hasWindowFocus() && PauseScreensaver.get() == PauseScreensaver.ONE_MINUTE);
        main(settings::finish);
        await(settings::isDestroyed);
        settings = null;
        assertEquals(PauseScreensaver.ONE_MINUTE, PauseScreensaver.get());
    }

    @Test public void allTvPlayersReleaseScreenAndConsumeTheEntireWakePress() throws Exception {
        CoreFixtureServer.ensureStarted();
        PauseScreensaver.ONE_MINUTE.save();
        for (Class<?> type : List.of(VideoActivity.class, LiveActivity.class, CastActivity.class)) {
            activity = (TvPlaybackActivity) launch(type);
            await(() -> activity.hasWindowFocus() && activity.isPlaybackReady());
            if (type == VideoActivity.class) {
                ProgressLayout progress = activity.findViewById(R.id.progressLayout);
                await(progress::isEmpty);
                main(progress::showContent);
            }
            main(() -> {
                String key = activity.getPlaybackKey();
                activity.player().start(PlaySpec.from(key == null ? "fixture" : key,
                        CoreFixtureServer.baseUrl() + "base.mp4", Map.of("X-Core-Media", "base.mp4"),
                        MediaMetadata.EMPTY), 20_000);
            });
            await(() -> activity.player().isPlaying() && keepsScreenOn());
            // Shorten only the test's wait, exercising the production scheduler and overlay.
            var delay = TvPlaybackActivity.class.getDeclaredField("delayMs");
            delay.setAccessible(true);
            assertEquals(60_000L, delay.getLong(activity));
            delay.setLong(activity, 1500);
            main(() -> activity.controller().pause());
            await(() -> paused() && !keepsScreenOn());
            SystemClock.sleep(900);
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            SystemClock.sleep(850);
            main(() -> assertFalse(covered()));
            await(this::covered);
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
            await(this::covered);
            main(() -> activity.getOnBackPressedDispatcher().onBackPressed());
            main(() -> assertTrue(paused() && !covered() && !activity.isFinishing()));
            await(this::covered);
            main(() -> activity.controller().play());
            await(() -> activity.player().isPlaying() && !covered() && keepsScreenOn());
            closePlayback();
        }
    }

    private boolean paused() {
        Player player = activity.player().getPlayer();
        return !player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY;
    }

    private boolean keepsScreenOn() {
        return (activity.getWindow().getAttributes().flags & FLAG_KEEP_SCREEN_ON) != 0;
    }

    private boolean covered() {
        ViewGroup content = activity.findViewById(android.R.id.content);
        return content.getChildAt(content.getChildCount() - 1).getClass() == View.class;
    }

    private void assertBlackScreen() {
        instrumentation.waitForIdleSync();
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
                .putExtra("empty", false).putExtra("cast", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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
