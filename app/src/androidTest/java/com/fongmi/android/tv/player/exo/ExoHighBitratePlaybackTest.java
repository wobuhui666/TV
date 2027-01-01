package com.fongmi.android.tv.player.exo;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Debug;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.ui.danmaku.Danmaku;
import androidx.media3.ui.danmaku.DanmakuConfig;
import androidx.media3.ui.danmaku.DanmakuView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.setting.AdvancedSubtitleSetting;
import com.fongmi.android.tv.test.CoreFixtureServer;
import com.fongmi.android.tv.test.CorePlaybackActivity;
import com.github.catvod.utils.Prefers;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Real local-file/HTTP playback comparisons. Performance results are measurements, not device claims. */
@RunWith(AndroidJUnit4.class)
public final class ExoHighBitratePlaybackTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private CorePlaybackActivity activity;
    private final JSONArray cases = new JSONArray();
    private File fixtureRoot;
    private boolean allowRecovery;
    private long windowMs = 10_000;

    @Test(timeout = 1_500_000)
    public void measureSameMediaAcrossPipelineSurfaceCodecAndDanmakuModes() throws Exception {
        boolean regressionOnly = Boolean.parseBoolean(InstrumentationRegistry.getArguments()
                .getString("playback_regression_only", "false"));
        String profile = InstrumentationRegistry.getArguments().getString("playback_profile",
                regressionOnly ? "regression" : "comparison");
        fixtureRoot = new File(instrumentation.getTargetContext().getFilesDir(), "core-fixtures");
        boolean emulator = profile.equals("api30");
        boolean dolby = emulator || profile.equals("h3s");
        JSONObject manifest = dolby ? new JSONObject() : new JSONObject(Files.readString(new File(fixtureRoot, "manifest.json").toPath()));
        if (!dolby) assertEquals(4, manifest.getJSONArray("files").length());
        CoreFixtureServer.ensureStarted();
        activity = (CorePlaybackActivity) instrumentation.startActivitySync(new Intent(
                instrumentation.getTargetContext(), CorePlaybackActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Map<String, ?> saved = Prefers.getPrefers().getAll();
        JSONObject report = new JSONObject();
        report.put("sdk", Build.VERSION.SDK_INT).put("model", Build.MODEL).put("hardware", Build.HARDWARE)
                .put("profile", profile)
                .put("fixtureManifest", manifest).put("cases", cases)
                .put("scope", "Local fixtures on the reported device. Decoder counts do not measure display presentation or audible output.")
                .put("reference", "DefaultRenderersFactory and default source using the same pinned Media3; not another installed app");
        try {
            main(() -> {
                Prefers.put("player_engine", 0); Prefers.put("tunnel", false);
                Prefers.put("audio_pass_through", false); Prefers.put("audio_prefer", false);
                Prefers.put("video_prefer", false); Prefers.put("preload", false); Prefers.put("preload_next", false);
                Prefers.put("ai_subtitle_enabled", false); Prefers.put("audio_effect_preset", 0);
                activity.view.setDanmakuEnabled(false);
            });
            if (dolby) {
                if (emulator) assertEquals(30, Build.VERSION.SDK_INT);
                allowRecovery = emulator;
                main(() -> {
                    Prefers.put("dv7_hevc", false);
                    com.fongmi.android.tv.player.engine.DecoderChoice.save(
                            com.fongmi.android.tv.setting.PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_VIDEO,
                            com.fongmi.android.tv.player.engine.DecoderChoice.AUTO);
                });
                var args = InstrumentationRegistry.getArguments();
                windowMs = Long.parseLong(args.getString("window", "5500"));
                assertTrue(windowMs >= 5500 && windowMs <= 1200000);
                main(() -> activity.view.setKeepScreenOn(true));
                String plan = args.getString("sequence", "ABBA");
                String pipeline = args.getString("pipeline", "production");
                assertTrue(plan.matches("[AB]{1,6}"));
                boolean texture = "1".equals(args.getString("texture"));
                SystemClock.sleep(Integer.parseInt(args.getString("delay", "0")));
                for (int trial = 0; trial < plan.length(); trial++) {
                    runCase(plan.charAt(trial) == 'A' ? "base.mp4" : "fel.mp4", pipeline,
                            texture, false, "none", trial);
                }
                assertEquals(plan.length(), cases.length());
                for (int i = 0; i < cases.length(); i++) {
                    JSONObject r = cases.getJSONObject(i);
                    assertEquals(r.toString(), "measured", r.getString("status"));
                    assertTrue(r.toString(), r.getLong("firstFrameMs") >= 0);
                    assertTrue(r.toString(), r.getInt("decoderRenderedBuffers") > (emulator ? 20 : 50));
                    assertTrue(r.toString(), r.getLong("positionAdvanceMs") > 3000);
                    if (!pipeline.equals("production")) continue;
                    if (!emulator) assertTrue(r.toString(), r.getBoolean("hardware"));
                    assertTrue(r.toString(), r.getString("videoDecoder").toLowerCase(java.util.Locale.ROOT).contains("hevc"));
                    if (plan.charAt(i) == 'A' || "1".equals(args.getString("hevcOnly"))) {
                        assertEquals(r.toString(), "video/hevc", r.getString("inputMime"));
                        assertEquals(r.toString(), 0, r.getInt("inputProfile"));
                    } else {
                        assertEquals(r.toString(), "video/dolby-vision", r.getString("inputMime"));
                        assertEquals(r.toString(), 7, r.getInt("inputProfile"));
                        if (emulator) {
                            assertFalse(r.toString(), r.getString("dvOutput").equals("FEL"));
                        } else if (Build.VERSION.SDK_INT < 33) {
                            assertEquals(r.toString(), "BASE", r.getString("dvOutput"));
                        }
                    }
                }
                report.put("controlsPassed", true);
                return;
            }
            if (profile.equals("benchmark") || profile.equals("live")) {
                windowMs = Long.parseLong(InstrumentationRegistry.getArguments().getString("playback_window_ms", "60000"));
                assertTrue(windowMs >= 10_000 && windowMs <= 300_000);
                if (profile.equals("live")) {
                    report.remove("fixtureManifest");
                    report.put("scope", "Private HLS input. Decoder counts do not measure display presentation.");
                    runCase("live", "production", false, false, "none", 0);
                } else {
                    report.remove("fixtureManifest");
                    for (String file : new String[]{"h264-1080p-bench.mp4", "hevc-2160p-bench.mp4"}) {
                        runCase("quality-d14/" + file, "production", false, false, "none", 0);
                    }
                }
                for (int i = 0; i < cases.length(); i++) {
                    JSONObject result = cases.getJSONObject(i);
                    assertEquals(result.toString(), "measured", result.getString("status"));
                    assertTrue(result.toString(), result.getLong("firstFrameMs") >= 0);
                    assertTrue(result.toString(), result.getInt("decoderRenderedBuffers") > 20);
                    // A live playlist can move its timeline origin while playback advances.
                    if (!profile.equals("live")) {
                        assertTrue(result.toString(), result.getLong("positionAdvanceMs") > 500);
                    }
                }
                report.put("controlsPassed", true);
                return;
            }
            if (regressionOnly) {
                runCase("baseline1080p.mp4", "reference", false, false, "none", 0);
                for (String file : new String[]{"baseline1080p.mp4", "high1080p.mp4", "high2160p.mp4"}) {
                    runCase(file, "production", false, false, "none", 0);
                }
                runCase("high1080p-ass.mkv", "production", false, true, "none", 0);
            } else {
                for (String file : new String[]{"baseline1080p.mp4", "high1080p.mp4", "high2160p.mp4"}) {
                    for (int repeat = 0; repeat < 2; repeat++) {
                        // Reverse pair order to avoid consistently attributing warm-up to the reference.
                        String[] pair = repeat == 0 ? new String[]{"reference", "production"} : new String[]{"production", "reference"};
                        for (String mode : pair) runCase(file, mode, false, false, "none", repeat);
                    }
                }
                runCase("high1080p.mp4", "production", true, false, "none", 0);
                runCase("high1080p.mp4", "async_reference", false, false, "none", 0);
                for (String density : new String[]{"", "_default"}) {
                    for (int repeat = 0; repeat < 2; repeat++) {
                        String[] pair = repeat == 0 ? new String[]{"patched", "legacy"} : new String[]{"legacy", "patched"};
                        for (String overlay : pair) runCase("high1080p.mp4", "production", false, false, overlay + density, repeat);
                    }
                }
                runCase("high1080p-ass.mkv", "production", false, false, "none", 0);
                for (int repeat = 0; repeat < 2; repeat++) {
                    String[] pair = repeat == 0 ? new String[]{"legacy_ass", "production"} : new String[]{"production", "legacy_ass"};
                    for (String mode : pair) runCase("high1080p-ass.mkv", mode, false, true, "none", repeat);
                }
            }
            int referenceControls = 0;
            for (int i = 0; i < cases.length(); i++) {
                JSONObject result = cases.getJSONObject(i);
                if (result.getString("file").equals("baseline1080p.mp4") && result.getString("pipeline").equals("reference")) {
                    assertTrue("1080p control must decode real frames: " + result, result.getInt("submittedFrames") > 20);
                    assertTrue("1080p control clock must advance: " + result, result.getLong("positionAdvanceMs") > 500);
                    referenceControls++;
                }
                if (result.getString("pipeline").equals("production")
                        && !result.getString("file").equals("high2160p.mp4")) {
                    assertEquals(result.toString(), "measured", result.getString("status"));
                    assertTrue(result.toString(), result.getInt("decoderRenderedBuffers") > 20);
                    assertTrue(result.toString(), result.getLong("positionAdvanceMs") > 500);
                }
            }
            assertEquals(regressionOnly ? 1 : 2, referenceControls);
            assertTrue("Native ASS case must actually select a text track",
                    cases.getJSONObject(cases.length() - 1).getBoolean("selectedText"));
            report.put("controlsPassed", true);
        } finally {
            main(() -> {
                activity.view.setPlayer(null);
                activity.finish();
                var editor = Prefers.getPrefers().edit().clear();
                for (var entry : saved.entrySet()) {
                    Object value = entry.getValue(); String key = entry.getKey();
                    if (value instanceof Boolean v) editor.putBoolean(key, v);
                    else if (value instanceof Integer v) editor.putInt(key, v);
                    else if (value instanceof Long v) editor.putLong(key, v);
                    else if (value instanceof Float v) editor.putFloat(key, v);
                    else if (value instanceof String v) editor.putString(key, v);
                }
                editor.apply();
            });
            CoreFixtureServer.stop();
            File out = new File(instrumentation.getTargetContext().getFilesDir(), "playback-stutter-evidence");
            assertTrue(out.isDirectory() || out.mkdirs());
            Files.writeString(new File(out, "playback-summary.json").toPath(), report.toString(2), StandardCharsets.UTF_8);
        }
    }

    private void runCase(String file, String mode, boolean texture, boolean nativeAss, String danmaku, int repeat) throws Exception {
        boolean live = file.equals("live");
        String url = live ? Files.readString(new File(fixtureRoot.getParentFile(), "cmg-preview-uri.txt").toPath()).trim()
                : CoreFixtureServer.baseUrl() + file;
        if (live) assertTrue("Expected HTTPS HLS", url.startsWith("https://"));
        Map<String, String> headers = live ? Map.of() : Map.of("X-Core-Media", new File(file).getName());
        Metrics metrics = new Metrics();
        ExoPlayer[] player = new ExoPlayer[1];
        PlayerEngine[] engine = new PlayerEngine[1];
        View[] overlay = new View[1];
        long beforeGc = runtimeStat("art.gc.gc-count"), beforeGcTime = runtimeStat("art.gc.gc-time");
        long started = SystemClock.elapsedRealtime();
        boolean ready = false;
        boolean lateView = "1".equals(InstrumentationRegistry.getArguments().getString("lateView"));
        try {
            main(() -> {
                if (nativeAss) assertTrue("Pinned native libass must be available for this comparison",
                        com.fongmi.android.tv.player.subtitle.AssTextRenderer.available());
                AdvancedSubtitleSetting.ass(nativeAss);
                activity.view.setRender(texture ? 1 : 0);
                if (mode.equals("production") || mode.equals("legacy_ass")) {
                    try {
                        engine[0] = mode.equals("production") ? new ExoPlayerEngine(1, metrics)
                                : (PlayerEngine) Class.forName("com.fongmi.android.tv.player.exo.LegacyExoPlayerEngine")
                                        .getConstructor(int.class, Player.Listener.class).newInstance(1, metrics);
                    } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                    player[0] = (ExoPlayer) engine[0].getPlayer();
                    if (!lateView) {
                        activity.view.setPlayer(player[0]);
                        engine[0].bindPlayerView(activity.view);
                    }
                } else {
                    DefaultRenderersFactory renderers = new DefaultRenderersFactory(activity);
                    if (mode.equals("async_reference")) renderers.forceEnableMediaCodecAsynchronousQueueing();
                    var upstream = new DefaultDataSource.Factory(activity, new OkHttpDataSource.Factory(
                            new okhttp3.OkHttpClient()).setDefaultRequestProperties(Map.of("X-Core-Media", file)));
                    player[0] = new ExoPlayer.Builder(activity).setRenderersFactory(renderers)
                            .setMediaSourceFactory(new DefaultMediaSourceFactory(upstream)).build();
                    player[0].addListener(metrics);
                    activity.view.setPlayer(player[0]);
                }
                player[0].setVolume(windowMs > 5500 ? 0.01f : 1f);
                player[0].addAnalyticsListener(metrics);
                if ("1".equals(InstrumentationRegistry.getArguments().getString("noRate"))) {
                    player[0].setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
                }
                metrics.probe.start(player[0].getPlaybackLooper());
                player[0].setVideoFrameMetadataListener((pts, release, format, codecFormat) -> {
                    metrics.probe.frame(pts, release);
                    if (windowMs > 5500) metrics.observe(pts, release);
                    metrics.frame();
                });
                metrics.startMs = SystemClock.elapsedRealtime();
                if (engine[0] != null) engine[0].start(PlaySpec.from("stutter-" + file,
                        url, headers, MediaMetadata.EMPTY), live ? C.TIME_UNSET : 0);
                else { player[0].setMediaItem(MediaItem.fromUri(CoreFixtureServer.baseUrl() + file)); player[0].prepare(); player[0].play(); }
                if (nativeAss) player[0].setTrackSelectionParameters(player[0].getTrackSelectionParameters()
                        .buildUpon().setPreferredTextLanguage("en").build());
            });
            if (lateView) {
                long attachDeadline = SystemClock.elapsedRealtime() + 10_000;
                boolean[] advanced = new boolean[1];
                while (!advanced[0] && SystemClock.elapsedRealtime() < attachDeadline) {
                    SystemClock.sleep(50);
                    main(() -> advanced[0] = player[0].getCurrentPosition() > 1_000);
                }
                main(() -> {
                    activity.view.setPlayer(player[0]);
                    engine[0].bindPlayerView(activity.view);
                });
                assertTrue("Playback must have started before attachment", advanced[0]);
            }
            String[] retry = new String[]{"none"};
            long deadline = SystemClock.elapsedRealtime() + (live ? 90_000 : 20_000);
            while (SystemClock.elapsedRealtime() < deadline) {
                if (metrics.error != null) {
                    if (!allowRecovery || !retry[0].equals("none")) break;
                    main(() -> {
                        var action = engine[0].handleError(metrics.error);
                        retry[0] = metrics.videoDecoder + "/" + metrics.error.getErrorCodeName() + "/" + action.name();
                        android.util.Log.i("HighBitrateMetrics", file + " retry=" + retry[0]);
                        if (action != PlayerEngine.ErrorAction.DECODE_TRACK) return;
                        assertEquals(PlaybackException.ERROR_CODE_DECODING_FAILED, metrics.error.errorCode);
                        assertEquals("OMX.google.hevc.decoder", metrics.videoDecoder);
                        activity.view.setPlayer(null);
                        player[0] = (ExoPlayer) engine[0].rebuild();
                        metrics.firstFrameMs = -1;
                        metrics.error = null;
                        metrics.videoDecoder = "unknown";
                        metrics.inputProfile = -1;
                        metrics.inputMime = null;
                        activity.view.setPlayer(player[0]);
                        engine[0].bindPlayerView(activity.view);
                        player[0].addAnalyticsListener(metrics);
                        player[0].setVideoFrameMetadataListener((pts, release, format, codecFormat) -> metrics.frame());
                        engine[0].start(PlaySpec.from("stutter-" + file,
                                url, headers, MediaMetadata.EMPTY), 0);
                    });
                    if (metrics.error != null) break;
                }
                boolean[] state = new boolean[1];
                main(() -> state[0] = player[0].getPlaybackState() == Player.STATE_READY && metrics.firstFrameMs >= 0);
                if (state[0]) { ready = true; break; }
                SystemClock.sleep(100);
            }
            long preparationMs = SystemClock.elapsedRealtime() - started;
            if (ready && "1".equals(InstrumentationRegistry.getArguments().getString("pauseSeek"))) {
                main(() -> player[0].pause());
                SystemClock.sleep(300);
                long[] paused = new long[2];
                main(() -> paused[0] = player[0].getCurrentPosition());
                SystemClock.sleep(300);
                main(() -> {
                    paused[1] = player[0].getCurrentPosition();
                    player[0].seekTo(1000);
                    player[0].play();
                });
                assertTrue(Math.abs(paused[0] - paused[1]) < 50);
                long resume = SystemClock.elapsedRealtime();
                boolean[] playing = new boolean[1];
                while (!playing[0] && SystemClock.elapsedRealtime() - resume < 5000) {
                    SystemClock.sleep(50);
                    main(() -> playing[0] = player[0].isPlaying() && player[0].getCurrentPosition() >= 1100);
                }
                assertTrue("Playback did not resume after seek", playing[0]);
                android.util.Log.i("HighBitrateMetrics", "pauseSeekMs=" + (SystemClock.elapsedRealtime() - resume));
            }
            long overlayPreparationMs = 0;
            if (!danmaku.equals("none") && ready) {
                long overlayStarted = SystemClock.elapsedRealtime();
                main(() -> {
                    try { overlay[0] = addDanmaku(danmaku); }
                    catch (Exception error) { throw new AssertionError(error); }
                });
                awaitDanmaku(overlay[0]);
                overlayPreparationMs = SystemClock.elapsedRealtime() - overlayStarted;
                // Pool setup is not part of the steady playback window. Restart media afterward.
                main(() -> player[0].seekTo(0));
                long restartDeadline = SystemClock.elapsedRealtime() + 10_000;
                boolean[] restarted = new boolean[1];
                while (SystemClock.elapsedRealtime() < restartDeadline && metrics.error == null) {
                    main(() -> restarted[0] = player[0].getPlaybackState() == Player.STATE_READY
                            && player[0].getCurrentPosition() >= 500 && player[0].getCurrentPosition() < 5_000);
                    if (restarted[0]) break;
                    SystemClock.sleep(100);
                }
                assertTrue("Comparison playback must restart after pool preparation", restarted[0]);
            }
            long[] position = new long[2], buffers = new long[]{Long.MAX_VALUE, 0};
            int[] activeRange = new int[]{Integer.MAX_VALUE, 0};
            Method activeCount = overlay[0] == null ? null : overlay[0].getClass().getDeclaredMethod("getActiveItemCount");
            if (activeCount != null) activeCount.setAccessible(true);
            main(() -> position[0] = player[0].getCurrentPosition());
            int[] initialCounters = new int[3];
            main(() -> {
                metrics.resetWindow(player[0].getPlaybackState() == Player.STATE_BUFFERING);
                DecoderCounters counters = player[0].getVideoDecoderCounters();
                if (counters != null) {
                    counters.ensureUpdated();
                    initialCounters[0] = counters.renderedOutputBufferCount;
                    initialCounters[1] = counters.droppedBufferCount;
                    initialCounters[2] = counters.skippedOutputBufferCount;
                }
            });
            beforeGc = runtimeStat("art.gc.gc-count"); beforeGcTime = runtimeStat("art.gc.gc-time");
            UiFrames ui = new UiFrames();
            main(ui::start);
            long window = SystemClock.elapsedRealtime();
            while (ready && SystemClock.elapsedRealtime() - window < windowMs && metrics.error == null) {
                main(() -> {
                    buffers[0] = Math.min(buffers[0], player[0].getTotalBufferedDuration());
                    buffers[1] = player[0].getCurrentPosition();
                    if (windowMs > 5500 && player[0].isPlaying()) metrics.sample(buffers[1]);
                    if (activeCount != null) {
                        try {
                            int active = (int) activeCount.invoke(overlay[0]);
                            activeRange[0] = Math.min(activeRange[0], active);
                            activeRange[1] = Math.max(activeRange[1], active);
                        } catch (Exception failure) { throw new AssertionError(failure); }
                    }
                });
                SystemClock.sleep(250);
            }
            main(() -> {
                ui.stop();
                metrics.finishBuffering();
                position[1] = player[0].getCurrentPosition();
            });
            JSONObject result = new JSONObject().put("file", file).put("pipeline", mode).put("surface", texture ? "texture" : "surface")
                    .put("nativeAss", nativeAss).put("danmaku", danmaku).put("repeat", repeat).put("ready", ready)
                    .put("status", metrics.error != null ? "decode_error" : ready ? "measured" : "not_ready")
                    .put("overlayPreparationMs", overlayPreparationMs)
                    .put("minActiveDanmaku", activeCount == null ? 0 : activeRange[0])
                    .put("maxActiveDanmaku", activeRange[1])
                    .put("preparationMs", preparationMs).put("wallWindowMs", SystemClock.elapsedRealtime() - window)
                    .put("videoMinusClockMs", new JSONArray(metrics.offsets))
                    .put("firstFrameMs", metrics.firstFrameMs).put("bufferingMs", metrics.bufferingMs)
                    .put("positionAdvanceMs", position[1] - position[0])
                    .put("minMediaBufferedMs", buffers[0] == Long.MAX_VALUE ? JSONObject.NULL : buffers[0])
                    .put("submittedFrames", metrics.frames.get()).put("maxFrameSubmitGapMs", metrics.maxGapNs.get() / 1_000_000d)
                    .put("audioUnderruns", metrics.underruns).put("maxAudioFeedGapMs", metrics.maxAudioFeedGapMs)
                    .put("bufferingEvents", metrics.buffering).put("droppedFrameEvents", metrics.dropped)
                    .put("videoDecoder", metrics.videoDecoder).put("audioDecoder", metrics.audioDecoder)
                    .put("videoWidth", metrics.width).put("videoHeight", metrics.height).put("videoFps", metrics.fps)
                    .put("gcCountDelta", runtimeStat("art.gc.gc-count") - beforeGc)
                    .put("gcTimeDelta", runtimeStat("art.gc.gc-time") - beforeGcTime)
                    .put("javaUsedBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
                    .put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize())
                    .put("uiFrames", ui.frames).put("uiOver50ms", ui.over50).put("uiMaxGapMs", ui.maxGapNs / 1_000_000d)
                    .put("error", metrics.error == null ? JSONObject.NULL : metrics.error.getErrorCodeName());
            main(() -> {
                try {
                    DecoderCounters counters = player[0].getVideoDecoderCounters();
                    if (counters != null) {
                        counters.ensureUpdated();
                        result.put("initCount", counters.decoderInitCount)
                                .put("releaseCount", counters.decoderReleaseCount)
                                .put("dropIn", counters.droppedInputBufferCount)
                                .put("dropTotal", counters.droppedBufferCount)
                                .put("dropKey", counters.droppedToKeyframeCount)
                                .put("maxDrop", counters.maxConsecutiveDroppedBufferCount);
                        result.put("decoderRenderedBuffers", counters.renderedOutputBufferCount - initialCounters[0])
                                .put("decoderDroppedBuffers", counters.droppedBufferCount - initialCounters[1])
                                .put("decoderSkippedBuffers", counters.skippedOutputBufferCount - initialCounters[2]);
                    }
                    result.put("selectedText", player[0].getCurrentTracks().isTypeSelected(C.TRACK_TYPE_TEXT));
                    if (nativeAss) assertTrue("ASS comparison must select text", result.getBoolean("selectedText"));
                } catch (Exception failure) { throw new AssertionError(failure); }
            });
            if (engine[0] instanceof ExoPlayerEngine) {
                var field = ExoPlayerEngine.class.getDeclaredField("decodeFallback");
                field.setAccessible(true);
                var fallback = (ExoDecodeFallback) field.get(engine[0]);
                result.put("initialErrorAndAction", retry[0]);
                result.put("dvOutput", fallback.getDolby().getOutput().name());
                result.put("inputProfile", metrics.inputProfile);
                result.put("inputMime", metrics.inputMime);
                result.put("codecs", metrics.codecs);
                boolean hw = false;
                if (Build.VERSION.SDK_INT >= 29) {
                    for (var codec : new android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).getCodecInfos()) {
                        if (codec.getName().equals(metrics.videoDecoder)) hw = codec.isHardwareAccelerated() && !codec.isSoftwareOnly();
                    }
                }
                result.put("hardware", hw);
            }
            metrics.probe.record(result);
            cases.put(result);
            if (activeCount != null) assertTrue("Danmaku comparison must draw active items: " + result, activeRange[1] > 0);
            android.util.Log.i("HighBitrateMetrics", file + " trace saved");
        } finally {
            metrics.probe.stop();
            main(() -> {
                if (overlay[0] != null) {
                    try { overlay[0].getClass().getMethod("release").invoke(overlay[0]); }
                    catch (Exception failure) { throw new AssertionError(failure); }
                    ((ViewGroup) overlay[0].getParent()).removeView(overlay[0]);
                }
                activity.view.setPlayer(null);
                if (engine[0] != null) engine[0].release();
                else if (player[0] != null) player[0].release();
            });
            SystemClock.sleep(500);
        }
    }

    private View addDanmaku(String mode) throws Exception {
        Class<?> type = mode.startsWith("legacy") ? Class.forName("androidx.media3.ui.danmaku.LegacyDanmakuView") : DanmakuView.class;
        View view = (View) type.getConstructor(android.content.Context.class).newInstance(activity);
        ViewGroup root = (ViewGroup) activity.view.getParent();
        root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Dense overlap reproduces the earlier bottleneck; default uses the shipping configuration.
        DanmakuConfig config = mode.endsWith("_default") ? DanmakuConfig.DEFAULT
                : new DanmakuConfig.Builder().setTextSizeSp(18).setMaxOnScreen(150)
                        .setAllowScrollOverlap(true).build();
        type.getMethod("setConfig", DanmakuConfig.class).invoke(view, config);
        Method add = type.getMethod("addItems", List.class);
        for (int chunk = 0; chunk < 80; chunk++) {
            List<Danmaku> items = new ArrayList<>(1_200);
            for (int i = 0; i < 1_200; i++) items.add(new Danmaku("Synthetic comment " + (i % 200), chunk * 90_000L + i * 100L));
            add.invoke(view, items);
        }
        return view;
    }

    private void awaitDanmaku(View view) throws Exception {
        var field = view.getClass().getDeclaredField("renderPool");
        field.setAccessible(true);
        Object pool = field.get(view);
        Method size = pool.getClass().getDeclaredMethod("size");
        size.setAccessible(true);
        long deadline = SystemClock.elapsedRealtime() + 30_000;
        boolean[] layout = new boolean[1];
        while (SystemClock.elapsedRealtime() < deadline) {
            main(() -> layout[0] = view.getWidth() > 0 && view.getHeight() > 0);
            if ((int) size.invoke(pool) == 96_000 && layout[0]) break;
            SystemClock.sleep(100);
        }
        assertEquals("Both legacy and patched pools must contain the same history", 96_000, size.invoke(pool));
        assertTrue("Danmaku overlay must be laid out before measurement", layout[0]);
        main(() -> {
            try { view.getClass().getMethod("start", long.class).invoke(view, 79 * 90_000L + 60_000L); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
    }

    private static long runtimeStat(String name) {
        try { return Long.parseLong(Debug.getRuntimeStat(name)); }
        catch (RuntimeException error) { return -1; }
    }

    private void main(Runnable job) { instrumentation.runOnMainSync(job); }

    private static final class Metrics implements Player.Listener, AnalyticsListener {
        private final ArrayList<Long> offsets = new ArrayList<>();
        private long ptsUs, releaseNs;
        synchronized void observe(long pts, long release) {
            ptsUs = pts;
            releaseNs = release;
        }
        synchronized void sample(long position) {
            long elapsed = System.nanoTime() - releaseNs;
            if (Math.abs(elapsed) < 150_000_000L) {
                offsets.add((ptsUs + elapsed / 1000) / 1000 - position);
            }
        }
        final TimingProbe probe = new TimingProbe();
        @Override public void onVideoEnabled(EventTime t, DecoderCounters c) { probe.counters = c; }
        volatile PlaybackException error;
        String videoDecoder = "unknown", audioDecoder = "unknown";
        int inputProfile;
        String inputMime, codecs;
        int width, height, dropped, buffering, underruns;
        float fps;
        long maxAudioFeedGapMs;
        long startMs, firstFrameMs = -1, bufferingStartMs, bufferingMs;
        final AtomicInteger frames = new AtomicInteger();
        final AtomicLong lastFrameNs = new AtomicLong(), maxGapNs = new AtomicLong();
        void frame() {
            long now = System.nanoTime(), last = lastFrameNs.getAndSet(now);
            if (last > 0) maxGapNs.accumulateAndGet(now - last, Math::max);
            frames.incrementAndGet();
        }
        void resetWindow(boolean bufferingNow) {
            frames.set(0); lastFrameNs.set(0); maxGapNs.set(0);
            dropped = buffering = underruns = 0;
            maxAudioFeedGapMs = bufferingMs = bufferingStartMs = 0;
            if (bufferingNow) {
                buffering = 1;
                bufferingStartMs = SystemClock.elapsedRealtime();
            }
        }
        void finishBuffering() {
            if (bufferingStartMs > 0) bufferingMs += SystemClock.elapsedRealtime() - bufferingStartMs;
            bufferingStartMs = 0;
        }
        @Override public void onRenderedFirstFrame(EventTime time, Object output, long renderTimeMs) {
            if (firstFrameMs < 0) firstFrameMs = renderTimeMs - startMs;
        }
        @Override public void onPlayerError(PlaybackException failure) { error = failure; }
        @Override public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_BUFFERING) {
                buffering++;
                bufferingStartMs = SystemClock.elapsedRealtime();
            } else finishBuffering();
        }
        @Override public void onVideoDecoderInitialized(EventTime time, String name, long when, long duration) { videoDecoder = name; }
        @Override public void onAudioDecoderInitialized(EventTime time, String name, long when, long duration) { audioDecoder = name; }
        @Override public void onVideoInputFormatChanged(EventTime time, Format format, DecoderReuseEvaluation reuse) {
            inputMime = format.sampleMimeType;
            codecs = format.codecs;
            var dv = DolbyVisionRoute.Companion.from(format);
            inputProfile = dv == null ? 0 : dv.getProfile();
            width = format.width; height = format.height; fps = format.frameRate;
        }
        @Override public void onDroppedVideoFrames(EventTime time, int count, long elapsed) { dropped += count; }
        @Override public void onAudioUnderrun(EventTime time, int bytes, long duration, long elapsed) { underruns++; maxAudioFeedGapMs = Math.max(maxAudioFeedGapMs, elapsed); }
    }

    private static final class TimingProbe implements Runnable {
        final long[][] frames = new long[256][3];
        final long[][] samples = new long[400][8];
        final ArrayList<String> blocked = new ArrayList<>();
        volatile int count;
        volatile DecoderCounters counters;
        volatile boolean done;
        volatile long beat;
        int size;
        long epoch;
        Thread playback, watcher;
        android.os.Handler handler;
        final Runnable pulse = new Runnable() {
            public void run() {
                beat = System.nanoTime();
                if (!done) handler.postDelayed(this, 35);
            }
        };

        void start(android.os.Looper looper) {
            epoch = System.nanoTime();
            playback = looper.getThread();
            handler = new android.os.Handler(looper);
            watcher = new Thread(this, "FrameWatch");
            watcher.start();
        }

        void frame(long pts, long release) {
            int n = count;
            if (n >= frames.length) return;
            long[] f = frames[n];
            f[0] = System.nanoTime(); f[1] = pts; f[2] = release;
            count = n + 1;
        }

        @Override public void run() {
            while (!done && size < samples.length) {
                SystemClock.sleep(30);
                DecoderCounters c = counters;
                int n = count;
                if (n == 0 || c == null || done) continue;
                if (size == 0) handler.post(pulse);
                long now = System.nanoTime();
                c.ensureUpdated();
                long[] s = samples[size++];
                s[0] = (now - epoch) / 1000;
                s[1] = (now - frames[n - 1][0]) / 1000;
                s[2] = beat == 0 ? -1 : (now - beat) / 1000;
                s[3] = c.queuedInputBufferCount;
                s[4] = c.renderedOutputBufferCount;
                s[5] = c.droppedBufferCount;
                s[6] = c.skippedOutputBufferCount;
                s[7] = n;
                if (s[1] > 110000 && blocked.size() < 14) {
                    var stack = playback.getStackTrace();
                    StringBuilder text = new StringBuilder().append(s[0]).append(" ");
                    for (int i = 0; i < Math.min(stack.length, 15); i++) {
                        text.append(stack[i].toString()).append(" / ");
                    }
                    blocked.add(text.toString());
                }
            }
        }

        void stop() {
            done = true;
            if (handler != null) handler.removeCallbacks(pulse);
        }

        void record(JSONObject result) throws Exception {
            stop();
            if (watcher == null) return;
            watcher.join(1500);
            JSONArray fs = new JSONArray(), cs = new JSONArray();
            int limit = count;
            for (int i = 0; i < limit; i++) {
                long[] f = frames[i];
                fs.put(new JSONArray().put((f[0] - epoch) / 1000).put(f[1]).put((f[2] - f[0]) / 1000));
            }
            for (int i = 0; i < size; i++) cs.put(new JSONArray(samples[i]));
            result.put("framesUs", fs).put("counterSamples", cs).put("stackSamples", new JSONArray(blocked));
        }
    }

    private static final class UiFrames implements Choreographer.FrameCallback {
        boolean running; int frames, over50; long previous, maxGapNs;
        void start() { running = true; Choreographer.getInstance().postFrameCallback(this); }
        void stop() { running = false; Choreographer.getInstance().removeFrameCallback(this); }
        @Override public void doFrame(long now) {
            if (!running) return;
            if (previous > 0) { long delta = now - previous; maxGapNs = Math.max(maxGapNs, delta); if (delta > 50_000_000) over50++; }
            previous = now; frames++; Choreographer.getInstance().postFrameCallback(this);
        }
    }
}
