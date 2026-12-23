package com.fongmi.android.tv.player;

import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Tracks;
import androidx.media3.ui.danmaku.DanmakuConfig;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.engine.PlayerEngineFactory;
import com.fongmi.android.tv.player.engine.SoftwareEngineFallback;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.mpv.MpvPlayerEngine;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.test.CoreFixtureServer;
import com.fongmi.android.tv.test.CorePlaybackActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

/** Exercises the manager's actual rebuild/start ordering, including asynchronous prepare. */
@RunWith(AndroidJUnit4.class)
public class PlayerRebuildStateTest {
    private PlayerManager manager;
    private final AtomicReference<String> error = new AtomicReference<>();

    @Test @SdkSuppress(minSdkVersion = 29)
    public void pendingRecoveryFollowsThePreparingItemAndStopsOnRelease() {
        int originalEngine = PlayerSetting.getEngine();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        // Inspect the real main queue in one turn, before asynchronous media errors can arrive.
        main(() -> {
            try {
                PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
                manager = new PlayerManager(new EmptyCallback());
                Handler queue = field(App.get(), "handler");
                Runnable timeout = field(manager, "playTimeout");
                Runnable recheck = field(manager, "audioRecheck");
                Player.Listener listener = field(manager, "listener");
                PlaySpec first = PlaySpec.from("pending-first", "file:///pending-first.mp4", Map.of(), MediaMetadata.EMPTY);
                manager.start(first, 37_000);
                assertTrue(queue.hasCallbacks(timeout));
                manager.setRepeatOne(true);
                manager.pause();
                assertFalse(queue.hasCallbacks(timeout));
                Player previous = manager.getPlayer();
                manager.rebuildAudioPipeline();
                assertNotSame(previous, manager.getPlayer());
                assertFalse(manager.getPlayer().getPlayWhenReady());
                assertTrue(manager.isRepeatOne());
                assertFalse(queue.hasCallbacks(timeout));
                manager.play();
                assertTrue(queue.hasCallbacks(timeout));
                assertEquals(37_000L, (long) field(manager, "prepareTimeoutMs"));
                manager.pause();
                listener.onPlaybackStateChanged(Player.STATE_READY);
                manager.play();
                assertFalse(queue.hasCallbacks(timeout));

                manager.pause();
                listener.onPlayerError(new PlaybackException("retry as HLS", null,
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED));
                assertEquals(MimeTypes.APPLICATION_M3U8, first.getFormat());
                assertFalse(manager.getPlayer().getPlayWhenReady());
                assertFalse(queue.hasCallbacks(timeout));
                assertEquals(37_000L, (long) field(manager, "prepareTimeoutMs"));
                manager.setAudioOffsetMs(-500);
                manager.setTextOffsetMs(2000);
                App.post(recheck, 800);
                manager.start(PlaySpec.from("pending-second", "file:///pending-second.mp4", Map.of(), MediaMetadata.EMPTY), 15_000);
                assertTrue(manager.getPlayer().getPlayWhenReady());
                assertEquals(15_000L, (long) field(manager, "prepareTimeoutMs"));
                assertEquals(0, manager.getAudioOffsetMs());
                assertEquals(0, manager.getTextOffsetMs());
                assertFalse(queue.hasCallbacks(recheck));
                assertTrue(queue.hasCallbacks(timeout));
                App.post(recheck, 800);
                manager.clearMediaItems();
                assertFalse(queue.hasCallbacks(recheck));
                assertFalse(queue.hasCallbacks(timeout));
                manager.start(first, 37_000);
                App.post(recheck, 800);
                manager.release();
                manager = null;
                assertFalse(queue.hasCallbacks(recheck));
                assertFalse(queue.hasCallbacks(timeout));
                recheck.run();
                timeout.run();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                if (manager != null) manager.release();
                PlayerSetting.putEngine(originalEngine);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    @Test public void audioRecoveryOnlyForgetsTheSavedAudioTrack() {
        String key = "audio-reselect-" + UUID.randomUUID();
        try {
            for (int type : new int[]{C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_TEXT}) {
                new Track(type, "saved", "format-" + type).toggle().key(key).save();
            }
            assertEquals(3, Track.find(key).size());
            withPreparingExo(PlaySpec.from(key, "file:///pending.mp4", Map.of(), MediaMetadata.EMPTY), () -> {
                TrackGroup audio = new TrackGroup(new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build());
                Player.Listener listener = field(manager, "listener");
                listener.onTracksChanged(new Tracks(List.of(new Tracks.Group(audio, false,
                        new int[]{C.FORMAT_HANDLED}, new boolean[]{false}))));
            });
            List<Track> remaining = Track.find(key);
            assertEquals(2, remaining.size());
            assertTrue(remaining.stream().anyMatch(t -> t.getType() == C.TRACK_TYPE_VIDEO && t.isSelected()));
            assertTrue(remaining.stream().anyMatch(t -> t.getType() == C.TRACK_TYPE_TEXT && t.isSelected()));
        } finally {
            Track.delete(key);
        }
    }

    @Test @SdkSuppress(minSdkVersion = 29)
    public void failedTimeshiftFallbackRestoresOnlyTheConsumedPrepareTimeout() {
        Result source = Result.empty();
        source.setUrl("file:///pending.mp4");
        source.setTimeshift(new Timeshift("http://127.0.0.1/resolve?time={time}", System.currentTimeMillis() - 120_000, 60_000));
        withPreparingExo(PlaySpec.from(source, "pending-timeshift", MediaMetadata.EMPTY), () -> {
            Handler queue = field(App.get(), "handler");
            Runnable timeout = field(manager, "playTimeout");
            SoftwareEngineFallback fallback = field(manager, "softwareEngineFallback");
            assertTrue(manager.getTimeshift().isActive());
            assertEquals(Player.STATE_BUFFERING, manager.getPlaybackState());
            assertTrue(queue.hasCallbacks(timeout));

            // A failed user seek alone must not start a new prepare deadline.
            manager.reset();
            manager.onTimeshiftError();
            assertFalse(queue.hasCallbacks(timeout));
            assertTrue(fallback.canAttempt());

            // Simulate the spent Exo timeout while waiting for the replacement URL.
            assertTrue(fallback.tryFallback());
            manager.onTimeshiftError();
            assertFalse(fallback.canAttempt());
            assertFalse(fallback.isActive());
            assertEquals(37_000L, (long) field(manager, "prepareTimeoutMs"));
            assertTrue(queue.hasCallbacks(timeout));
            manager.pause();
            assertFalse(queue.hasCallbacks(timeout));
            manager.play();
            assertTrue(queue.hasCallbacks(timeout));
            manager.release();
            manager = null;
            assertFalse(queue.hasCallbacks(timeout));
        });
    }

    private interface PendingCheck {
        void run() throws ReflectiveOperationException;
    }

    private void withPreparingExo(PlaySpec spec, PendingCheck check) {
        int original = PlayerSetting.getEngine();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        main(() -> {
            try {
                PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
                manager = new PlayerManager(new EmptyCallback());
                manager.start(spec, 37_000);
                check.run();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                if (manager != null) manager.release();
                PlayerSetting.putEngine(original);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    @Test public void automaticRecoveryHonorsExoOnlySources() {
        PlaySpec plain = PlaySpec.from("plain", "file:///pending.mp4", Map.of(), MediaMetadata.EMPTY);
        assertFalse(PlayerEngineFactory.requiresExo(plain));
        assertTrue(PlayerEngineFactory.requiresExo(plain.withSource("SMB://example.invalid/file", null, Map.of())));
        String local = "content://example.invalid/video/1";
        assertTrue(PlayerEngineFactory.requiresExo(plain.withSource(local, null, Map.of())));
        Result drm = Result.empty();
        drm.setUrl("https://example.invalid/movie.mpd");
        drm.setDrm(Drm.create("", "widevine", Map.of(), false));
        assertTrue(PlayerEngineFactory.requiresExo(PlaySpec.from(drm, "drm", MediaMetadata.EMPTY)));

        int originalEngine = PlayerSetting.getEngine();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        main(() -> {
            try {
                PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
                manager = new PlayerManager(new EmptyCallback());
                manager.start(plain, 30_000);
                Player before = manager.getPlayer();
                SoftwareEngineFallback fallback = field(manager, "softwareEngineFallback");
                assertTrue(fallback.tryFallback());
                manager.applyTimeshift(local, null, Map.of());
                assertSame(before, manager.getPlayer());
                assertFalse(fallback.isActive());
                assertFalse(fallback.canAttempt());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                if (manager != null) manager.release();
                PlayerSetting.putEngine(originalEngine);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    @Test public void mpvRetryKeepsPauseAndNewItemAutoplays() {
        org.junit.Assume.assumeTrue(MpvPlayerEngine.isAvailable());
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        File fixture = new File(instrumentation.getTargetContext().getFilesDir(), "core-fixtures/base.mp4");
        assertTrue("MPV needs the real local fixture", fixture.isFile());
        var activity = (CorePlaybackActivity) instrumentation.startActivitySync(new Intent(
                instrumentation.getTargetContext(), CorePlaybackActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        MpvPlayerEngine[] engine = new MpvPlayerEngine[1];
        PlaySpec first = PlaySpec.from("first", Uri.fromFile(fixture).toString(), Map.of(), MediaMetadata.EMPTY);
        try {
            main(() -> {
                engine[0] = new MpvPlayerEngine(PlayerEngine.HARD, new Player.Listener() {
                    @Override public void onPlayerError(PlaybackException failure) { error.set(failure.getErrorCodeName()); }
                });
                activity.view.setPlayer(engine[0].getPlayer());
                engine[0].start(first, 0);
            });
            awaitPlayer(() -> engine[0].getPlayer().isPlaying()
                    && engine[0].getPlayer().getCurrentPosition() >= 500, "MPV did not begin playback");
            main(() -> {
                engine[0].getPlayer().pause();
                assertFalse(engine[0].getPlayer().getPlayWhenReady());
                PlaybackException timeout = new PlaybackException("network timeout", null,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT);
                assertEquals(PlayerEngine.ErrorAction.RECOVERED, engine[0].handleError(timeout));
                assertFalse(engine[0].getPlayer().getPlayWhenReady());
                assertEquals(PlayerEngine.ErrorAction.FATAL, engine[0].handleError(timeout));
            });
            awaitPlayer(() -> engine[0].getPlayer().getPlaybackState() == Player.STATE_READY,
                    "MPV did not become ready after retry");
            long[] pausedPosition = new long[1];
            main(() -> pausedPosition[0] = engine[0].getPlayer().getCurrentPosition());
            SystemClock.sleep(500);
            main(() -> {
                assertFalse(engine[0].getPlayer().getPlayWhenReady());
                assertEquals(pausedPosition[0], engine[0].getPlayer().getCurrentPosition());
                engine[0].start(PlaySpec.from("second", Uri.fromFile(fixture).toString(), Map.of(), MediaMetadata.EMPTY), 0);
                assertTrue(engine[0].getPlayer().getPlayWhenReady());
            });
            awaitPlayer(() -> engine[0].getPlayer().isPlaying()
                    && engine[0].getPlayer().getCurrentPosition() >= 500, "MPV new item did not autoplay");
        } finally {
            main(() -> {
                activity.view.setPlayer(null);
                if (engine[0] != null) engine[0].release();
                activity.finish();
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object target, String name) throws ReflectiveOperationException {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }

    @Test public void pausedSpeedSurvivesAudioAndDecodeRebuilds() {
        CoreFixtureServer.ensureStarted();
        int originalEngine = PlayerSetting.getEngine();
        boolean originalTunnel = PlayerSetting.isTunnel();
        try {
            main(() -> {
                PlayerSetting.putEngine(PlayerSetting.ENGINE_EXO);
                PlayerSetting.putTunnel(false);
                manager = new PlayerManager(new EmptyCallback() {
                    @Override public void onError(String message) { error.set(message); }
                });
                manager.start(PlaySpec.from("rebuild-state", CoreFixtureServer.baseUrl() + "base.mp4",
                        Map.of("X-Core-Media", "base.mp4"), MediaMetadata.EMPTY), 25_000, 0);
            });
            awaitReady();
            main(() -> {
                manager.setSpeed(1.5f);
                manager.setAudioOffsetMs(-500);
                manager.setTextOffsetMs(2000);
                manager.setRepeatOne(true);
                manager.getPlayer().pause();
                Player previous = manager.getPlayer();
                manager.rebuildAudioPipeline();
                assertNotSame(previous, manager.getPlayer());
                assertPausedSpeed();
            });
            awaitReady();
            main(() -> {
                assertPausedSpeed();
                Player previous = manager.getPlayer();
                manager.toggleDecode();
                assertNotSame(previous, manager.getPlayer());
                assertPausedSpeed();
            });
            awaitReady();
            main(() -> {
                assertPausedSpeed();
                // Retire the replacement before it has finished preparing. Queued events
                // from either previous player must not change the final player's state.
                manager.rebuildAudioPipeline();
                manager.rebuildAudioPipeline();
                assertPausedSpeed();
            });
            awaitReady();
            long[] pausedPosition = new long[1];
            main(() -> {
                assertPausedSpeed();
                pausedPosition[0] = manager.getPlayer().getCurrentPosition();
            });
            SystemClock.sleep(500);
            main(() -> {
                assertPausedSpeed();
                assertEquals(pausedPosition[0], manager.getPlayer().getCurrentPosition());
                manager.play();
            });
            awaitPlayer(() -> manager.getPlayer().isPlaying()
                    && manager.getPlayer().getCurrentPosition() >= pausedPosition[0] + 500,
                    "Playback did not advance after resuming");
            main(() -> assertEquals(1.5f, manager.getSpeed(), 0.001f));
            assertNull(error.get());
        } finally {
            main(() -> {
                if (manager != null) manager.release();
                PlayerSetting.putEngine(originalEngine);
                com.github.catvod.utils.Prefers.put("tunnel", originalTunnel);
            });
            CoreFixtureServer.stop();
        }
    }

    private void assertPausedSpeed() {
        assertFalse("Rebuilding must not resume paused playback", manager.getPlayer().getPlayWhenReady());
        assertEquals(1.5f, manager.getSpeed(), 0.001f);
        assertTrue("Rebuilding must preserve single-episode repeat", manager.isRepeatOne());
        assertEquals(-500, manager.getAudioOffsetMs());
        assertEquals(2000, manager.getTextOffsetMs());
    }

    private void awaitReady() {
        awaitPlayer(() -> manager.getPlaybackState() == Player.STATE_READY, "Player did not become ready");
    }

    private void awaitPlayer(BooleanSupplier condition, String failure) {
        long deadline = SystemClock.elapsedRealtime() + 25_000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < deadline) {
            if (error.get() != null) fail(error.get());
            main(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            SystemClock.sleep(100);
        }
        fail(failure);
    }

    private void main(Runnable action) { InstrumentationRegistry.getInstrumentation().runOnMainSync(action); }

    private static class EmptyCallback implements PlayerManager.Callback {
        @Override public void onPrepare() {}
        @Override public void onTracksChanged() {}
        @Override public void onDecodeChanged() {}
        @Override public void onMediaOptionsChanged() {}
        @Override public void onError(String msg) {}
        @Override public void onPlayerRebuild(Player player) {}
        @Override public void onDanmakuSourceChanged(Uri uri) {}
        @Override public void onDanmakuConfigChanged(DanmakuConfig config) {}
        @Override public void onDanmakuEnabledChanged(boolean enabled) {}
        @Override public void onDanmakuSent(String text) {}
    }
}
