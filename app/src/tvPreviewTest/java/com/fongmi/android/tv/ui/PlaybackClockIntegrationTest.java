package com.fongmi.android.tv.ui;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextClock;

import androidx.compose.runtime.State;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.PlaybackClockMode;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.test.NativeUiEvidence;
import com.fongmi.android.tv.ui.activity.CastActivity;
import com.fongmi.android.tv.ui.activity.LiveActivity;
import com.fongmi.android.tv.ui.activity.SettingActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.custom.JetStreamSettingView;
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView;
import com.fongmi.android.tv.ui.custom.PlaybackFeedbackView;
import com.fongmi.android.tv.ui.custom.ProgressLayout;
import com.github.catvod.utils.Prefers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Actual TV activities with empty media requests; no provider or playback fixture is needed. */
@RunWith(AndroidJUnit4.class)
public final class PlaybackClockIntegrationTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Map<String, Object> saved = new HashMap<>();
    private static final String LEGACY_KEY = "playback_clock";
    private static final String[] KEYS = {LEGACY_KEY, PlayerSetting.KEY_PLAYBACK_CLOCK_MODE, "player_engine", "background"};
    private Activity activity;
    private SettingActivity settings;
    private boolean preferencesSaved;

    @Before public void setup() {
        assertTrue("Disposable preview only", BuildConfig.APPLICATION_ID.endsWith(".preview"));
        assertEquals(BuildConfig.APPLICATION_ID, instrumentation.getTargetContext().getPackageName());
        for (String key : KEYS) if (Prefers.getPrefers().contains(key)) saved.put(key, Prefers.getPrefers().getAll().get(key));
        preferencesSaved = true;
        Prefers.remove(LEGACY_KEY);
        Prefers.remove(PlayerSetting.KEY_PLAYBACK_CLOCK_MODE);
        PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
        PlayerSetting.putBackground(0);
    }

    @After public void cleanup() {
        closeSettings();
        closePlayback();
        if (preferencesSaved) for (String key : KEYS) {
            if (saved.containsKey(key)) Prefers.put(key, saved.get(key));
            else Prefers.remove(key);
        }
    }

    @Test public void shouldDefaultToHiddenInEveryTvPlaybackActivity() {
        assertEquals(PlaybackClockMode.OFF, PlayerSetting.getPlaybackClockMode());
        for (Class<? extends Activity> type : playbackActivities()) {
            open(type);
            assertClock(false);
            showInfo();
            assertClock(false);
            showControls();
            assertClock(false);
            closePlayback();
        }

        Prefers.put(LEGACY_KEY, true);
        open(CastActivity.class);
        assertEquals(PlaybackClockMode.ALWAYS, PlayerSetting.getPlaybackClockMode());
        assertClock(true);
        closePlayback();
        PlayerSetting.putPlaybackClockMode(PlaybackClockMode.OFF);
        open(CastActivity.class);
        assertClock(false);
    }

    @Test public void shouldApplySettingsChoiceWhenReturningToPlayback() throws Exception {
        open(CastActivity.class);
        settings = (SettingActivity) instrumentation.startActivitySync(new Intent(
                instrumentation.getTargetContext(), SettingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("Settings window", settings::hasWindowFocus);
        JetStreamSettingView view = settings.findViewById(R.id.settingView);
        main(() -> {
            view.showSection(JetStreamSettingView.SECTION_PLAYBACK);
            view.requestInitialFocus();
        });
        UiDevice device = UiDevice.getInstance(instrumentation);
        // Follow D-pad focus because Compose can merge the row's label and value.
        var field = JetStreamSettingView.class.getDeclaredField("focusedRowKey$delegate");
        field.setAccessible(true);
        State<?> focus = (State<?>) field.get(view);
        for (int step = 0; step < 15 && !JetStreamSettingView.KEY_PLAYBACK_CLOCK.equals(focus.getValue()); step++) {
            device.pressDPadDown();
            SystemClock.sleep(200);
        }
        assertEquals(JetStreamSettingView.KEY_PLAYBACK_CLOCK, focus.getValue());
        device.pressDPadCenter();
        await("Clock choices dialog opened", () -> !settings.hasWindowFocus());
        assertTrue(clockChoice(device, R.string.player_clock_off).isChecked());
        assertFalse(clockChoice(device, R.string.player_clock_always).isChecked());
        UiObject2 withControls = clockChoice(device, R.string.player_clock_with_controls);
        assertFalse(withControls.isChecked());
        NativeUiEvidence.capture("playback-clock-options");
        withControls.click();
        await("Saved clock preference", () -> settings.hasWindowFocus()
                && PlayerSetting.getPlaybackClockMode() == PlaybackClockMode.WITH_CONTROLS);
        NativeUiEvidence.capture("playback-clock-settings");
        closeSettings();
        await("Playback window after settings", activity::hasWindowFocus);
        assertClock(false);
        showControls();
        assertClock(true);
        NativeUiEvidence.capture("playback-clock-cast");
        hideControls();
        assertClock(false);
    }

    @Test public void shouldFollowControlsOrStayVisibleAccordingToModeInEveryTvActivity() {
        for (Class<? extends Activity> type : playbackActivities()) {
            PlayerSetting.putPlaybackClockMode(PlaybackClockMode.WITH_CONTROLS);
            open(type);
            assertClock(false);
            showInfo();
            assertClock(false);
            showControls();
            assertClock(true);
            hideControls();
            assertClock(false);
            showInfo();
            assertClock(false);
            closePlayback();

            PlayerSetting.putPlaybackClockMode(PlaybackClockMode.ALWAYS);
            open(type);
            await("Visible clock", () -> clock().isShown() && clock().getWidth() > 0);
            main(() -> {
                TextClock clock = clock();
                assertFalse("Clock must not take remote focus", clock.isFocusable());
                assertFalse("Clock must not consume taps", clock.isClickable());
                assertEquals(Color.WHITE, clock.getCurrentTextColor());
                int[] location = new int[2];
                clock.getLocationOnScreen(location);
                assertTrue("Clock at top right", location[0] > activity.getWindow().getDecorView().getWidth() / 2);
                assertTrue("Clock stays within the top inset", location[1] < 150);
                clock.setTimeZone("GMT+08:00");
                SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.getDefault());
                format.setTimeZone(TimeZone.getTimeZone("GMT+08:00"));
                assertEquals(format.format(new Date()), clock.getText().toString());
                clock.setTimeZone(null);
            });
            showInfo();
            assertClock(true);
            ArrayList<View> matches = new ArrayList<>();
            await("Pause in the title row", () -> {
                matches.clear();
                controls().findViewsWithText(matches, activity.getString(R.string.pause), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                return matches.size() == 1 && matches.get(0).getWidth() > 0;
            });
            NativeUiEvidence.capture("playback-clock-" + type.getSimpleName().toLowerCase(Locale.ROOT) + "-paused");
            main(() -> {
                View pause = matches.get(0);
                int[] location = new int[2];
                pause.getLocationOnScreen(location);
                assertTrue("Pause leaves the center and subtitles clear", location[0] < controls().getWidth() / 4 && location[1] < controls().getHeight() / 4);
                assertFalse(pause.isClickable() || pause.isFocusable());
                controls().showSeekPreview(activity.findViewById(R.id.feedback), 2_000, 499_000, 25_000);
                assertTrue(controls().isSeekPreviewVisible());
            });
            await("Seek feedback", () -> {
                matches.clear();
                activity.getWindow().getDecorView().findViewsWithText(matches, "+25 s", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                return matches.size() == 1 && matches.get(0).getWidth() > 0;
            });
            NativeUiEvidence.capture("playback-clock-" + type.getSimpleName().toLowerCase(Locale.ROOT) + "-seek");
            main(() -> {
                PlaybackFeedbackView feedback = (PlaybackFeedbackView) matches.get(0);
                assertFalse(feedback.isFocusable());
                assertFalse(feedback.isClickable());
                int[] location = new int[2];
                feedback.getLocationOnScreen(location);
                int right = location[0] + feedback.getWidth();
                clock().getLocationOnScreen(location);
                assertTrue("Seek feedback leaves the clock clear", right < location[0]);
                assertTrue(clock().isShown());
                controls().setInfoState(false, false, "", 0, 0);
                assertFalse(controls().isInfoVisible());
            });
            showControls();
            assertClock(true);
            if (type == VideoActivity.class) {
                main(() -> {
                    controls().setCommand("danmaku", activity.getString(R.string.danmaku), true, false);
                    controls().showGroup(JetStreamVodControlView.GROUP_CAPTIONS);
                });
                assertNotNull("The drawer identifies the danmaku entry", UiDevice.getInstance(instrumentation).wait(
                        Until.findObject(By.text(activity.getString(R.string.vod_control_group_captions_title))), 5000));
                assertClock(true);
                NativeUiEvidence.capture("playback-clock-danmaku-drawer");
            }
            hideControls();
            main(() -> invokePlayback("hideInfo", new Class<?>[0]));
            assertClock(true);
            NativeUiEvidence.capture("playback-clock-" + type.getSimpleName().toLowerCase(Locale.ROOT));
            closePlayback();
        }
    }

    private UiObject2 clockChoice(UiDevice device, int label) {
        UiObject2 item = device.wait(Until.findObject(By.text(settings.getString(label)).checkable(true)), 5000);
        assertNotNull("Clock mode " + settings.getString(label), item);
        return item;
    }

    private void showInfo() {
        main(() -> {
            controls().setInfoState(true, true, "1920 x 1080", 600_000L, 3_600_000L);
            invokePlayback("updateJetStreamVisibility", new Class<?>[0]);
            assertTrue(controls().isInfoVisible());
            assertFalse(controls().isControlsVisible());
        });
    }

    private void showControls() {
        main(() -> {
            if (activity instanceof CastActivity) invokePlayback("showControl", new Class<?>[0]);
            else invokePlayback("showControl", new Class<?>[]{View.class}, controls());
            assertTrue(controls().isControlsVisible());
        });
    }

    private void hideControls() {
        main(() -> {
            invokePlayback("hideControl", new Class<?>[0]);
            assertFalse(controls().isControlsVisible());
        });
    }

    private void invokePlayback(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            var method = activity.getClass().getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            method.invoke(activity, arguments);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Could not invoke " + name + " in " + activity.getClass().getSimpleName(), error);
        }
    }

    private void assertClock(boolean shown) {
        main(() -> {
            assertEquals(activity.getClass().getSimpleName(), shown ? View.VISIBLE : View.GONE, clock().getVisibility());
            assertEquals(shown, clock().isShown());
        });
    }

    private java.util.List<Class<? extends Activity>> playbackActivities() {
        return java.util.List.of(VideoActivity.class, LiveActivity.class, CastActivity.class);
    }

    private void open(Class<? extends Activity> type) {
        activity = instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), type)
                .putExtra("empty", false).putExtra("cast", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("Playback window", activity::hasWindowFocus);
        if (type == VideoActivity.class) {
            await("Empty VOD request completed", () -> ((ProgressLayout) activity.findViewById(R.id.progressLayout)).isEmpty());
        }
        instrumentation.waitForIdleSync();
        main(() -> {
            ProgressLayout progress = activity.findViewById(R.id.progressLayout);
            if (progress != null) progress.showContent();
            activity.findViewById(R.id.progress).setVisibility(View.GONE);
        });
    }

    private TextClock clock() { return activity.findViewById(R.id.playbackClock); }
    private JetStreamVodControlView controls() { return activity.findViewById(R.id.jetstream); }
    private void main(Runnable action) { instrumentation.runOnMainSync(action); }
    private void closeSettings() {
        if (settings == null) return;
        main(settings::finish);
        await("Settings closed", settings::isDestroyed);
        settings = null;
    }
    private void closePlayback() {
        if (activity == null) return;
        main(activity::finish);
        await("Playback closed", activity::isDestroyed);
        activity = null;
    }
    private void await(String description, BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < deadline) {
            main(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            SystemClock.sleep(50);
        }
        fail(description);
    }
}
