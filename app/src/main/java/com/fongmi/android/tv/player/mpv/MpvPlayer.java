package com.fongmi.android.tv.player.mpv;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.SimpleBasePlayer;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.cache.CacheLease;
import com.fongmi.android.tv.player.HdrDisplayCapabilities;
import com.fongmi.android.tv.player.PlaybackSpecs;
import com.fongmi.android.tv.player.audio.AudioSpectrumSource;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.MpvLogCollector;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.Path;
import com.github.catvod.crawler.diagnostics.DiagnosticLog;
import com.google.common.collect.ImmutableList;
import com.google.common.net.HttpHeaders;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import is.xyz.mpv.MPVLib;
import is.xyz.mpv.MPVLib.MpvEvent;
import is.xyz.mpv.MPVLib.MpvFormat;
import is.xyz.mpv.MPVLib.MpvLogLevel;
import is.xyz.mpv.MPVNode;

@UnstableApi
public final class MpvPlayer extends SimpleBasePlayer implements MPVLib.EventObserver, MPVLib.LogObserver, AudioSpectrumSource {

    private static final int[] SELECTABLE_TRACK_TYPES = {C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT};
    private static final Object NATIVE_LOCK = new Object();
    private static final long DESTROY_TIMEOUT_MS = 5_000L;
    private static NativeState nativeState = NativeState.IDLE;
    private static long nativeGeneration;
    private static long nativeDestroyStartedAtMs;
    private static volatile String nativeDestroyStage = "not-started";
    private static boolean nativeLogObserverRegistered;
    // Outlives the released player. It only records bridge phases, never reads
    // native properties or posts work against the handle being destroyed.
    private static final MPVLib.LogObserver NATIVE_LOG_OBSERVER = (prefix, level, text) -> {
        if (!"bridge-lifecycle".equals(prefix)) return;
        nativeDestroyStage = text;
        MpvLogCollector.log("MpvNative", "destroy-stage=" + text);
    };
    // MPV writes shader/ICC cache files while native destruction runs after Player.release().
    // This belongs to the native generation, not to any one Java PlayerManager instance.
    private static CacheLease nativeCacheLease;

    private enum NativeState {
        IDLE,
        CREATING,
        ALIVE,
        DESTROYING
    }

    private final Context context;
    private final Player.Commands commands;
    private final Map<String, Integer> trackIdsByGroupId;
    private final MpvSeekPreroll seekPreroll = new MpvSeekPreroll();
    private final MpvVideoOutputRecovery videoOutputRecovery = new MpvVideoOutputRecovery();
    private final MpvVideoPath videoPath = new MpvVideoPath();
    private boolean outputReloadPending;
    private boolean awaitingOutputStart;
    private boolean recoveryHasVideo;
    private int audioUnderruns;

    private PlaybackParameters playbackParameters;
    private TrackSelectionParameters trackSelectionParameters;
    private @Player.State int playbackState;
    private @Player.RepeatMode int repeatMode;
    private @Nullable PlaybackException playerError;
    private @Nullable MediaItem mediaItem;
    private @Nullable PlaySpec spec;
    private Locale subtitleLocale;
    private @Nullable Object videoOutput;
    private @Nullable SurfaceHolder surfaceHolder;
    private @Nullable SurfaceHolder.Callback surfaceCallback;
    private @Nullable TextureView textureView;
    private @Nullable TextureView.SurfaceTextureListener textureListener;
    private @Nullable Surface attachedSurface;
    private @Nullable String pendingUrl;
    private VideoSize videoSize;
    private Size surfaceSize;
    private Tracks tracks;
    private boolean ownsSurface;
    private boolean playWhenReady;
    private boolean loading;
    private boolean closed;
    private boolean fileLoaded;
    private boolean renderedFirstFrame;
    private boolean newlyRenderedFirstFrame;
    private long positionMs;
    private long durationMs;
    private boolean nativeLive;
    private boolean fullySeekable;
    private double cachedDurationSeconds = Double.NaN;
    private long pendingStartPositionMs;
    private long pendingSeekAfterLoadMs;
    private long pendingResumeSeekMs = C.TIME_UNSET;
    private boolean verifyPlaylistStart;
    private @Nullable String suspendedVideoTrack;
    private long audioOffsetMs;
    private long textOffsetMs;
    private float volume;
    private int decode;
    private boolean dolbySoftwareOverride;
    private int dolbyHardwareProfile = -1;
    private boolean dolbyPlatformFallbackRequested;
    private @Nullable SurfaceView osdSurfaceView;
    private @Nullable SurfaceHolder.Callback osdSurfaceCallback;
    private boolean osdSurfaceAttached;
    private boolean videoSurfaceIsSurfaceView;
    private @Nullable MpvDolbyPolicy.Options dolbyOptions;
    private final Runnable loadWithoutOsd = () -> loadPendingUrl(false);
    private final MpvAudioSpectrum spectrum = new MpvAudioSpectrum();

    @Override
    public void setSpectrumEnabled(boolean enabled) {
        spectrum.setSpectrumEnabled(enabled);
    }

    @Override
    public boolean readSpectrum(float[] bands) {
        return spectrum.readSpectrum(bands);
    }

    MpvPlayer(Context context, int decode) {
        super(Looper.getMainLooper());
        this.context = context.getApplicationContext();
        this.decode = decode;
        this.commands = buildCommands();
        this.trackIdsByGroupId = new HashMap<>();
        this.playbackParameters = PlaybackParameters.DEFAULT;
        this.trackSelectionParameters = TrackSelectionParameters.DEFAULT;
        this.playbackState = Player.STATE_IDLE;
        this.repeatMode = Player.REPEAT_MODE_OFF;
        this.videoSize = VideoSize.UNKNOWN;
        this.surfaceSize = Size.UNKNOWN;
        this.tracks = Tracks.EMPTY;
        this.positionMs = 0;
        this.durationMs = C.TIME_UNSET;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.pendingSeekAfterLoadMs = C.TIME_UNSET;
        this.volume = 1f;
        initialize();
    }

    /**
     * Called reflectively by Media3's PlayerView when the MPV runtime supports a
     * transparent OSD surface. The old bridge simply has no matching JNI method,
     * in which case the configured GPU path remains active.
     */
    @Keep
    public void setOsdSurfaceView(SurfaceView view) {
        runOnApplicationThread(() -> setOsdSurfaceViewInternal(view));
    }

    /** Removes the transparent OSD plane owned by {@code view}. */
    @Keep
    public void clearOsdSurfaceView(@Nullable SurfaceView view) {
        runOnApplicationThread(() -> {
            if (view != null && view != osdSurfaceView) return;
            clearOsdSurfaceViewInternal();
        });
    }

    private void setOsdSurfaceViewInternal(SurfaceView view) {
        if (closed || view == null) return;
        if (view == osdSurfaceView) {
            attachOsdSurfaceIfReady();
            return;
        }
        clearOsdSurfaceViewInternal();
        osdSurfaceView = view;
        osdSurfaceCallback = new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) { attachOsdSurfaceIfReady(); }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                if (closed || holder != view.getHolder() || osdSurfaceView != view) return;
                attachOsdSurfaceIfReady();
                if (width > 0 && height > 0) MPVLib.INSTANCE.setPropertyString("android-osd-surface-size", width + "x" + height);
            }
            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                if (closed || osdSurfaceView != view) return;
                MpvNativeFeatures.detachOsdSurface();
                osdSurfaceAttached = false;
                updateDirectOutput();
            }
        };
        view.getHolder().addCallback(osdSurfaceCallback);
        attachOsdSurfaceIfReady();
    }

    private void attachOsdSurfaceIfReady() {
        if (closed || osdSurfaceView == null) return;
        Surface surface = osdSurfaceView.getHolder().getSurface();
        if (surface == null || !surface.isValid()) return;
        boolean attached = osdSurfaceAttached
                ? MpvNativeFeatures.replaceOsdSurface(surface)
                : MpvNativeFeatures.attachOsdSurface(surface);
        osdSurfaceAttached = attached;
        updateDirectOutput();
        if (attached) {
            Rect frame = osdSurfaceView.getHolder().getSurfaceFrame();
            if (frame.width() > 0 && frame.height() > 0) {
                MPVLib.INSTANCE.setPropertyString("android-osd-surface-size", frame.width() + "x" + frame.height());
            }
            loadPendingUrl();
        }
    }

    private void clearOsdSurfaceViewInternal() {
        if (osdSurfaceView != null && osdSurfaceCallback != null) {
            osdSurfaceView.getHolder().removeCallback(osdSurfaceCallback);
        }
        if (osdSurfaceAttached) MpvNativeFeatures.detachOsdSurface();
        osdSurfaceAttached = false;
        osdSurfaceCallback = null;
        osdSurfaceView = null;
        updateDirectOutput();
    }

    private void updateDirectOutput() {
        if (closed) return;
        boolean ready = PlayerSetting.isMpvDirectVideoOutput() && videoSurfaceIsSurfaceView
                && attachedSurface != null && attachedSurface.isValid() && osdSurfaceAttached;
        boolean direct = MpvOptions.setDirectVideoOutput(ready) && ready;
        if (!MpvOptions.hasNativeDolbyPolicy()) return;
        boolean hardware = wantsDolbyHardware();
        boolean hdrDirect = hardware && direct && PlayerSetting.getMpvHdr() != PlayerSetting.MPV_HDR_OFF;
        boolean dolbyDisplay = hdrDirect && HdrDisplayCapabilities.supportsDolbyVision(context);
        boolean hdr10PlusDisplay = hdrDirect && !dolbyDisplay && HdrDisplayCapabilities.supportsHdr10Plus(context);
        MpvDolbyPolicy.Options options = MpvDolbyPolicy.options(hardware, hdrDirect, dolbyDisplay,
                hdr10PlusDisplay, PlayerSetting.getMpvAnime4K() != PlayerSetting.MPV_ANIME4K_OFF);
        if (!options.equals(dolbyOptions)) {
            MpvOptions.applyDolbyVisionFeatures(options);
            dolbyOptions = options;
        }
    }

    private boolean wantsDolbyHardware() {
        return !dolbySoftwareOverride && !MpvDecoderOptions.softwareVideoRequested(decode)
                && PlayerSetting.isMpvDolbyHwdecEnabled();
    }

    void start(PlaySpec spec, long startPositionMs, int decode, boolean playWhenReady) {
        runOnApplicationThread(() -> startInternal(spec, startPositionMs, decode, playWhenReady));
    }

    boolean addSubtitle(Sub sub) {
        if (sub == null || sub.isEmpty()) return false;
        return command("sub-add", sub.getUrl(), "select", sub.getName(), sub.getLang());
    }

    void setSubtitleStyle() {
        runOnApplicationThread(this::applySubtitleStyle);
    }

    private void applySubtitleStyle() {
        float size = PlayerSetting.getSubtitleTextSize();
        command("set", "sub-scale", Float.toString(size == 0 ? 1 : Math.clamp(size / .0533f, .5f, 3f)));
        command("set", "sub-pos", Float.toString(Math.clamp(100 - PlayerSetting.getSubtitlePosition() * 100, 0, 100)));
        command("set", "secondary-sub-pos", "80");
        command("set", "sub-ass-override", com.fongmi.android.tv.setting.AdvancedSubtitleSetting.ass() ? "scale" : "strip");
        command("set", "secondary-sub-ass-override", com.fongmi.android.tv.setting.AdvancedSubtitleSetting.ass() ? "scale" : "strip");
        command("set", "sub-fonts-dir", com.fongmi.android.tv.player.subtitle.SubtitleFonts.directory().getAbsolutePath());
    }

    private String secondaryTrack;
    void setSecondaryTrack(String format) {
        secondaryTrack = format;
        runOnApplicationThread(this::applySecondaryTrack);
    }
    String getSecondaryTrack() { return secondaryTrack; }
    private void applySecondaryTrack() {
        String id = "no";
        if (secondaryTrack != null) for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < group.length; i++) if (secondaryTrack.equals(com.fongmi.android.tv.player.util.PlayerHelper.describeFormat(group.getTrackFormat(i)))) {
                Integer nativeId = trackIdsByGroupId.get(group.getMediaTrackGroup().id);
                if (nativeId != null && nativeId != propInt("sid", -1)) id = nativeId.toString();
            }
        }
        if (!id.equals(propString("secondary-sid", "no"))) command("set", "secondary-sid", id);
    }

    private boolean audioEffectsAdded;
    private String spdifBeforeEffects;
    private String effectsAudioLayout = "";

    void applyAudioEffects() {
        runOnApplicationThread(() -> {
            if (audioEffectsAdded) command("af", "remove", "@tv-core-audio");
            audioEffectsAdded = false;
            if (!com.fongmi.android.tv.setting.AudioEffectSetting.enabled()) {
                if (spdifBeforeEffects != null) command("set", "audio-spdif", spdifBeforeEffects);
                spdifBeforeEffects = null;
                return;
            }
            if (spdifBeforeEffects == null) spdifBeforeEffects = propString("audio-spdif", "");
            command("set", "audio-spdif", "");
            float[] bands = com.fongmi.android.tv.setting.AudioEffectSetting.bands();
            StringBuilder filters = new StringBuilder();
            int channels = propInt("audio-params/channel-count", 2);
            float center = com.fongmi.android.tv.setting.AudioEffectSetting.centerDb();
            String layout = propString("audio-params/channels", "");
            effectsAudioLayout = layout;
            boolean hasCenter = java.util.Set.of("3.0", "4.0", "5.0", "5.0(side)", "5.1", "5.1(side)", "6.1", "7.1", "7.1(wide)").contains(layout);
            if (hasCenter && channels >= 3 && channels <= 8 && center != 0) {
                filters.append("pan=").append(layout);
                for (int i = 0; i < channels; i++) filters.append("|c").append(i).append('=')
                        .append(i == 2 ? Double.toString(Math.pow(10, center / 20)) + "*" : "").append('c').append(i);
                filters.append(',');
            }
            for (int i = 0; i < bands.length; i++) {
                filters.append("equalizer=f=").append(com.fongmi.android.tv.player.audio.AudioDsp.FREQUENCIES[i])
                        .append(":t=q:w=1:g=").append(bands[i]).append(',');
            }
            if (com.fongmi.android.tv.setting.AudioEffectSetting.normalize()) filters.append("dynaudnorm=f=150:g=15:p=0.95:m=4,");
            filters.append("alimiter=limit=0.97:level=false");
            audioEffectsAdded = command("af", "add", "@tv-core-audio:lavfi=[" + filters + "]");
        });
    }

    /** Applies soft/hard decode in the current native context and reopens the media. */
    void setDecode(int decode) {
        this.decode = decode;
        if (Looper.myLooper() != getApplicationLooper()) {
            runOnApplicationThread(() -> reloadForDecoderChange(
                    "切换解码模式", this::restorePlaybackOptions));
            return;
        }
        reloadForDecoderChange("切换解码模式", this::restorePlaybackOptions);
    }

    boolean isLive() {
        return mediaItem != null && !isVod();
    }

    boolean isVod() {
        return mediaItem != null && !nativeLive && PlayerEngine.hasVodDuration(durationMs, fullySeekable);
    }

    static boolean isNativeAvailable() {
        synchronized (NATIVE_LOCK) {
            return nativeState != NativeState.CREATING && nativeState != NativeState.DESTROYING;
        }
    }

    static void notifyNativeUnavailable() {
        int message;
        String details;
        synchronized (NATIVE_LOCK) {
            if (nativeState != NativeState.CREATING && nativeState != NativeState.DESTROYING) return;
            long elapsed = nativeState == NativeState.DESTROYING
                    ? SystemClock.elapsedRealtime() - nativeDestroyStartedAtMs : 0;
            message = elapsed >= DESTROY_TIMEOUT_MS ? R.string.error_mpv_restart : R.string.error_mpv_busy;
            details = "state=" + nativeState + " generation=" + nativeGeneration
                    + " elapsedMs=" + elapsed + " destroy-stage=" + nativeDestroyStage;
        }
        MpvLogCollector.logError("MpvPlayer", "MPV 切换不可用: " + details);
        App.post(() -> Notify.show(message));
    }

    @Override
    protected State getState() {
        State.Builder builder = new State.Builder()
                .setAvailableCommands(commands)
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(mediaItem == null && playbackState != Player.STATE_ENDED ? Player.STATE_IDLE : playbackState)
                .setPlayerError(playerError)
                .setRepeatMode(repeatMode)
                .setIsLoading(loading && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED)
                .setPlaybackParameters(playbackParameters)
                .setTrackSelectionParameters(trackSelectionParameters)
                .setVideoSize(videoSize)
                .setSurfaceSize(surfaceSize)
                .setNewlyRenderedFirstFrame(newlyRenderedFirstFrame)
                .setVolume(volume)
                .setAudioOffsetMs(audioOffsetMs)
                .setTextOffsetMs(textOffsetMs);
        newlyRenderedFirstFrame = false;
        if (mediaItem == null) return builder.build();
        long bufferedPositionMs = getBufferedPositionMs();
        builder.setPlaylist(ImmutableList.of(buildMediaItemData()))
                .setCurrentMediaItemIndex(0)
                .setContentPositionMs(Math.max(0, positionMs))
                .setContentBufferedPositionMs(PositionSupplier.getConstant(bufferedPositionMs))
                .setTotalBufferedDurationMs(PositionSupplier.getConstant(
                        Math.max(0, bufferedPositionMs - Math.max(0, positionMs))));
        return builder.build();
    }

    @Override
    protected ListenableFuture<?> handleSetPlayWhenReady(boolean playWhenReady) {
        this.playWhenReady = playWhenReady;
        if (playWhenReady && attachedSurface != null && !TextUtils.isEmpty(pendingUrl)) loadPendingUrl();
        else command("set", "pause", playWhenReady ? "no" : "yes");
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handlePrepare() {
        if (spec != null && playbackState == Player.STATE_IDLE) startInternal(spec, positionMs, decode, playWhenReady);
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleStop() {
        spectrum.setLoaded(false);
        reportPlaybackDiagnostics("stop", 0);
        beginVideoOutputPlayback();
        command("stop");
        pendingUrl = null;
        pendingStartPositionMs = C.TIME_UNSET;
        pendingSeekAfterLoadMs = C.TIME_UNSET;
        fileLoaded = false;
        renderedFirstFrame = false;
        newlyRenderedFirstFrame = false;
        loading = false;
        playbackState = Player.STATE_IDLE;
        playerError = null;
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleRelease() {
        if (closed) return Futures.immediateVoidFuture();
        App.removeCallbacks(loadWithoutOsd);
        reportPlaybackDiagnostics("release", 0);
        closed = true;
        spectrum.close();
        MpvLogCollector.log("MpvPlayer", "handleRelease: stop + async destroy");
        try {
            MPVLib.removeObserver(this);
            MPVLib.removeLogObserver(this);
        } catch (Throwable ignored) {
        }
        try {
            clearVideoOutputInternal(null);
            clearOsdSurfaceViewInternal();
        } catch (Throwable ignored) {
        }
        try {
            command("stop");
        } catch (Throwable ignored) {
        }
        try {
            command("quit");
        } catch (Throwable ignored) {
        }
        destroyNativeAsync("release");
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetRepeatMode(int repeatMode) {
        this.repeatMode = repeatMode;
        command("set", "loop-file", repeatMode == Player.REPEAT_MODE_ONE ? "inf" : "no");
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetPlaybackParameters(PlaybackParameters playbackParameters) {
        this.playbackParameters = playbackParameters;
        command("set", "speed", Float.toString(playbackParameters.speed));
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetTrackSelectionParameters(TrackSelectionParameters trackSelectionParameters) {
        this.trackSelectionParameters = trackSelectionParameters;
        applyTrackSelectionParameters();
        readTracks();
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetAudioOffsetMs(long audioOffsetMs) {
        this.audioOffsetMs = audioOffsetMs;
        command("set", "audio-delay", seconds(audioOffsetMs));
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetTextOffsetMs(long textOffsetMs) {
        this.textOffsetMs = textOffsetMs;
        command("set", "sub-delay", seconds(textOffsetMs));
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetVolume(float volume, int volumeOperationType) {
        this.volume = volume;
        command("set", "volume", Float.toString(volume * 100f));
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetVideoOutput(Object videoOutput) {
        setVideoOutputInternal(videoOutput);
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleClearVideoOutput(@Nullable Object videoOutput) {
        clearVideoOutputInternal(videoOutput);
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSetMediaItems(List<MediaItem> mediaItems, int startIndex, long startPositionMs) {
        if (mediaItems.isEmpty()) clearPlaylist();
        else startMediaItem(mediaItems.get(resolveStartIndex(mediaItems, startIndex)), startPositionMs);
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleAddMediaItems(int index, List<MediaItem> mediaItems) {
        if (mediaItem == null && !mediaItems.isEmpty()) startMediaItem(mediaItems.get(0), C.TIME_UNSET);
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleRemoveMediaItems(int fromIndex, int toIndex) {
        if (fromIndex == 0) clearPlaylist();
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleReplaceMediaItems(int fromIndex, int toIndex, List<MediaItem> mediaItems) {
        if (fromIndex == 0 && !mediaItems.isEmpty()) {
            mediaItem = mediaItems.get(0);
        } else if (fromIndex == 0) {
            clearPlaylist();
        }
        return Futures.immediateVoidFuture();
    }

    @Override
    protected ListenableFuture<?> handleSeek(int mediaItemIndex, long positionMs, int seekCommand) {
        long targetMs = positionMs == C.TIME_UNSET ? 0 : Math.max(0, positionMs);
        if (durationMs > 0) targetMs = Math.min(targetMs, durationMs);
        this.positionMs = targetMs;
        cachedDurationSeconds = Double.NaN;
        verifyPlaylistStart = false;
        if (playbackState == Player.STATE_ENDED && mediaItem != null && mediaItem.localConfiguration != null) {
            // At EOF libmpv has closed the file. Reopen it to make replay seekable.
            beginVideoOutputPlayback();
            loading = true;
            playbackState = Player.STATE_BUFFERING;
            renderedFirstFrame = false;
            newlyRenderedFirstFrame = false;
            loadUrl(mediaItem.localConfiguration.uri.toString(), targetMs);
            return Futures.immediateVoidFuture();
        }
        if (!fileLoaded || outputReloadPending) {
            pendingResumeSeekMs = C.TIME_UNSET;
            if (!TextUtils.isEmpty(pendingUrl)) pendingStartPositionMs = targetMs;
            pendingSeekAfterLoadMs = targetMs;
            return Futures.immediateVoidFuture();
        }
        if (pendingResumeSeekMs != C.TIME_UNSET) pendingResumeSeekMs = targetMs;
        command("seek", seconds(targetMs), "absolute+exact");
        return Futures.immediateVoidFuture();
    }

    @Override
    public void eventProperty(String property) {
        if ("track-list".equals(property)) refreshTracksOnApplicationThread();
        else if ("demuxer-cache-duration".equals(property)) runForPlayback(() -> {
            if (outputReloadPending) return;
            readBufferedDuration();
            invalidateState();
        });
    }

    @Override
    public void eventProperty(String property, long value) {
        runForPlayback(() -> {
            if (outputReloadPending) return;
            if ("time-pos".equals(property)) acceptPosition();
            invalidateState();
        });
    }

    @Override
    public void eventProperty(String property, boolean value) {
        runForPlayback(() -> {
            if (outputReloadPending) return;
            switch (property) {
                case "pause" -> {
                    if (canReadPosition()) {
                        Boolean paused = MPVLib.INSTANCE.getPropertyBoolean("pause");
                        if (paused != null) playWhenReady = !paused;
                    }
                }
                case "media-live", "seekable", "partially-seekable" -> {
                    if (fileLoaded) readStreamCapabilities();
                }
                case "paused-for-cache", "seeking" -> {
                    if (fileLoaded) updateBufferingState();
                    if ("paused-for-cache".equals(property)) {
                        reportPlaybackDiagnostics(value ? "cache-paused" : "cache-resumed", 0);
                    }
                }
            }
            invalidateState();
        });
    }

    @Override
    public void eventProperty(String property, String value) {
        runForPlayback(() -> {
            if (outputReloadPending) return;
            if ("speed".equals(property)) readPlaybackSpeed();
            if ("hwdec-current".equals(property) && "no".equals(value) && fileLoaded
                    && !awaitingOutputStart && applyDolbyPolicy()) return;
            invalidateState();
        });
    }

    @Override
    public void eventProperty(String property, double value) {
        runForPlayback(() -> {
            if (outputReloadPending) return;
            switch (property) {
                case "time-pos/full" -> acceptPosition();
                case "duration/full", "duration" -> durationMs = secondsToMs(value, C.TIME_UNSET);
                case "speed" -> readPlaybackSpeed();
                case "audio-delay" -> {
                    if (fileLoaded) audioOffsetMs = offsetMs(value);
                }
                case "sub-delay" -> {
                    if (fileLoaded) textOffsetMs = offsetMs(value);
                }
            }
            invalidateState();
        });
    }

    /**
     * Extended-JNI callback (v0.0.3). Gold {@code MPVLib} has no Node overload;
     * when present we only treat it as a track-list change signal and re-read via strings.
     */
    @Override
    public void eventProperty(String property, MPVNode value) {
        if ("track-list".equals(property)) refreshTracksOnApplicationThread();
    }

    /**
     * Extended-JNI callback (v0.0.3): {@code event(id, node)}.
     * Gold public API uses {@code event(id)} + {@code eventEndFile}; keep this for current AAR.
     */
    @Override
    public void event(int eventId, MPVNode data) {
        runForPlayback(() -> handleEvent(eventId, data));
    }

    /** Gold-compatible shape if JNI dispatches bare event ids without node payload. */
    public void event(int eventId) {
        runForPlayback(() -> handleEvent(eventId, null));
    }

    /** Gold MPVLib.EventObserver default path for END_FILE with reason/error strings. */
    public void eventEndFile(int reason, int error, @Nullable String errorString) {
        runForPlayback(() -> handleEndFile(reason, error, errorString));
    }

    @Override
    public void logMessage(String prefix, int level, String text) {
        if (TextUtils.isEmpty(text)) return;
        if (level > MpvLogLevel.MPV_LOG_LEVEL_WARN
                && !MpvVideoPath.isNativeDiagnostics(prefix, text)) return;
        String message = (TextUtils.isEmpty(prefix) ? "" : prefix + ": ") + text.trim();
        if (level <= MpvLogLevel.MPV_LOG_LEVEL_ERROR) MpvLogCollector.logError("MPV", message);
        else MpvLogCollector.log("MPV", message);
        if ("cplayer".equals(prefix) && text.contains("Audio device underrun detected.")) {
            runForPlayback(() -> {
                audioUnderruns++;
                reportPlaybackDiagnostics("audio-underrun", 2_000);
            });
        }
        if (level <= MpvLogLevel.MPV_LOG_LEVEL_ERROR && MpvVideoOutputRecovery.isContextFailure(prefix, text)) {
            long observedGeneration = videoOutputRecovery.generation();
            runForPlayback(() -> {
                if (videoOutputRecovery.recordFailure(observedGeneration)) recoverVideoOutputIfNeeded();
            });
        }
    }

    private void initialize() {
        MpvLogCollector.log("MpvPlayer", "诊断版本: app=" + BuildConfig.VERSION_NAME
                + " package=" + BuildConfig.APPLICATION_ID + " sdk=" + Build.VERSION.SDK_INT
                + " manufacturer=" + Build.MANUFACTURER + " model=" + Build.MODEL
                + " hardware=" + Build.HARDWARE + " board=" + Build.BOARD
                + " process64=" + android.os.Process.is64Bit()
                + " abis=" + String.join(",", Build.SUPPORTED_ABIS));
        MpvLogCollector.log("MpvPlayer", "initialize 开始 decode=" + (decode == PlayerEngine.HARD ? "硬解" : "软解")
                + " vulkan=" + PlayerSetting.isMpvVulkan()
                + " hdr=" + PlayerSetting.getMpvHdr());
        File configDir = Path.mpv();
        boolean ownsNative = false;
        boolean initialized = false;
        try {
            createNative(context);
            ownsNative = true;
            MpvLogCollector.log("MpvPlayer", "MPVLib.create 完成");
            MPVLib.addLogObserver(this);
            // All pre-init options (config/vo/vulkan/hwdec/tls/...) live in MpvOptions.
            MpvOptions.applyPreInit(context, decode);
            MPVLib.INSTANCE.init();
            MpvLogCollector.log("MpvPlayer", "MPVLib.init 完成 vo=" + MpvOptions.videoOutputDriver()
                    + " vulkan=" + PlayerSetting.isMpvVulkan()
                    + " gpu-next=" + PlayerSetting.isMpvGpuNext());
            MpvOptions.applyPostInit(configDir);
            MpvLogCollector.log("MpvPlayer", "原生版本: mpv=" + propString("mpv-version", "?")
                    + " ffmpeg=" + propString("ffmpeg-version", "?"));
            MPVLib.addObserver(this);
            observeProperties();
            initialized = true;
        } finally {
            if (!initialized && ownsNative) rollbackInitialization();
        }
    }

    private static void createNative(Context context) {
        long generation;
        synchronized (NATIVE_LOCK) {
            if (nativeState != NativeState.IDLE) {
                throw new IllegalStateException("MPV native 当前不可创建: " + nativeState);
            }
            if (!nativeLogObserverRegistered) {
                MPVLib.addLogObserver(NATIVE_LOG_OBSERVER);
                nativeLogObserverRegistered = true;
            }
            // acquire() leaves the cache gate before we enter any blocking native call.
            nativeCacheLease = CacheLease.acquire(Path.mpvCache());
            nativeState = NativeState.CREATING;
            generation = ++nativeGeneration;
        }
        try {
            // The process-wide function table must stay fixed from creation through teardown.
            boolean modern = MpvDecoderOptions.requiresModernEngine() || PlayerSetting.isMpvDirectVideoOutput();
            int runtime = MpvNativeFeatures.selectRuntime(context, modern);
            MpvLogCollector.log("MpvPlayer", "native runtime=" + (runtime > 0 ? "fongmi" : "compat"));
            MPVLib.INSTANCE.create(context);
            synchronized (NATIVE_LOCK) {
                if (nativeGeneration != generation || nativeState != NativeState.CREATING) {
                    throw new IllegalStateException("MPV native 创建状态异常: " + nativeState);
                }
                nativeState = NativeState.ALIVE;
            }
        } catch (Throwable e) {
            destroyNativeAsync("create rollback");
            if (e instanceof Error error) throw error;
            if (e instanceof RuntimeException runtimeException) throw runtimeException;
            throw new IllegalStateException("MPV native 创建失败", e);
        }
    }

    private void rollbackInitialization() {
        MpvLogCollector.logError("MpvPlayer", "初始化失败, 异步回滚 native");
        try {
            MPVLib.removeObserver(this);
        } catch (Throwable ignored) {
        }
        try {
            MPVLib.removeLogObserver(this);
        } catch (Throwable ignored) {
        }
        destroyNativeAsync("initialize rollback");
    }

    private static void destroyNativeAsync(String reason) {
        long generation;
        synchronized (NATIVE_LOCK) {
            if (nativeState == NativeState.IDLE) {
                MpvLogCollector.log("MpvPlayer", "destroy 跳过: native 已空闲");
                return;
            }
            if (nativeState == NativeState.DESTROYING) {
                MpvLogCollector.log("MpvPlayer", "destroy 跳过: 已在释放, reason=" + reason);
                return;
            }
            nativeState = NativeState.DESTROYING;
            nativeDestroyStartedAtMs = SystemClock.elapsedRealtime();
            nativeDestroyStage = "scheduled";
            generation = nativeGeneration;
        }
        Thread destroy = new Thread(() -> {
            boolean destroyed = false;
            try {
                nativeDestroyStage = "jni-enter";
                MPVLib.INSTANCE.destroy();
                destroyed = true;
                MpvLogCollector.log("MpvPlayer", "destroy 完成, reason=" + reason
                        + " elapsedMs=" + (SystemClock.elapsedRealtime() - nativeDestroyStartedAtMs));
            } catch (Throwable e) {
                MpvLogCollector.logError("MpvPlayer", "destroy 异常, MPV 保持不可用: " + e.getMessage());
                DiagnosticLog.record("mpv-cache", "Native destroy failed; cache ownership retained until process exit");
            } finally {
                CacheLease finishedLease = null;
                synchronized (NATIVE_LOCK) {
                    if (destroyed && nativeGeneration == generation && nativeState == NativeState.DESTROYING) {
                        finishedLease = nativeCacheLease;
                        nativeCacheLease = null;
                        nativeState = NativeState.IDLE;
                    }
                }
                // Close only the completed generation's lease; a new native instance may
                // already have acquired its own lease after the IDLE transition above.
                if (finishedLease != null) finishedLease.close();
            }
        }, "mpv-destroy");
        destroy.setDaemon(true);
        destroy.start();

        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(DESTROY_TIMEOUT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            synchronized (NATIVE_LOCK) {
                if (destroy.isAlive() && nativeGeneration == generation && nativeState == NativeState.DESTROYING) {
                    MpvLogCollector.logError("MpvPlayer", "destroy 超时, MPV 保持不可用, reason=" + reason
                            + " generation=" + generation + " destroy-stage=" + nativeDestroyStage
                            + " elapsedMs=" + (SystemClock.elapsedRealtime() - nativeDestroyStartedAtMs));
                }
            }
        }, "mpv-destroy-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private static Player.Commands buildCommands() {
        return new Player.Commands.Builder()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_PREPARE)
                .add(Player.COMMAND_STOP)
                .add(Player.COMMAND_RELEASE)
                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
                .add(Player.COMMAND_SEEK_BACK)
                .add(Player.COMMAND_SEEK_FORWARD)
                .add(Player.COMMAND_SET_SPEED_AND_PITCH)
                .add(Player.COMMAND_SET_REPEAT_MODE)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_TIMELINE)
                .add(Player.COMMAND_GET_METADATA)
                .add(Player.COMMAND_SET_MEDIA_ITEM)
                .add(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .add(Player.COMMAND_GET_TRACKS)
                .add(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
                .add(Player.COMMAND_GET_VOLUME)
                .add(Player.COMMAND_SET_VOLUME)
                .add(Player.COMMAND_SET_VIDEO_SURFACE)
                .add(Player.COMMAND_GET_AUDIO_OFFSET)
                .add(Player.COMMAND_SET_AUDIO_OFFSET)
                .add(Player.COMMAND_GET_TEXT_OFFSET)
                .add(Player.COMMAND_SET_TEXT_OFFSET)
                .build();
    }

    private SimpleBasePlayer.MediaItemData buildMediaItemData() {
        long durationUs = durationMs == C.TIME_UNSET ? C.TIME_UNSET : Util.msToUs(durationMs);
        return new SimpleBasePlayer.MediaItemData.Builder("mpv")
                .setMediaItem(mediaItem)
                .setMediaMetadata(mediaItem.mediaMetadata)
                .setTracks(tracks)
                .setIsSeekable(durationMs > 0 && !nativeLive)
                .setLiveConfiguration(nativeLive ? mediaItem.liveConfiguration : null)
                .setIsDynamic(isLive())
                .setDurationUs(durationUs)
                .build();
    }

    private void startInternal(PlaySpec spec, long startPositionMs, int decode, boolean playWhenReady) {
        resetSuspendedVideoTrack();
        beginVideoOutputPlayback();
        this.spec = spec;
        this.decode = decode;
        this.mediaItem = MediaItemFactory.from(spec);
        this.positionMs = startPositionMs == C.TIME_UNSET ? 0 : Math.max(0, startPositionMs);
        this.durationMs = C.TIME_UNSET;
        this.videoSize = VideoSize.UNKNOWN;
        this.tracks = Tracks.EMPTY;
        this.trackIdsByGroupId.clear();
        this.pendingUrl = null;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.pendingSeekAfterLoadMs = C.TIME_UNSET;
        this.fileLoaded = false;
        this.renderedFirstFrame = false;
        this.newlyRenderedFirstFrame = false;
        this.playWhenReady = playWhenReady;
        this.loading = true;
        this.playerError = null;
        this.playbackState = Player.STATE_BUFFERING;

        // Log playback start
        MpvLogCollector.log("MpvPlayer", "=== 开始播放 ===");
        MpvLogCollector.log("MpvPlayer", "URL: " + spec.getUrl());
        MpvLogCollector.log("MpvPlayer", "起始位置: " + startPositionMs + "ms");
        MpvLogCollector.log("MpvPlayer", "解码模式: " + (decode == PlayerEngine.HARD ? "硬解" : "软解"));

        restorePlaybackOptions();
        applyHeaders(spec.getHeaders());
        loadUrl(spec.getUrl(), this.positionMs);
        invalidateState();
    }

    private void startMediaItem(MediaItem item, long startPositionMs) {
        if (item.localConfiguration == null) return;
        resetSuspendedVideoTrack();
        beginVideoOutputPlayback();
        this.spec = null;
        this.mediaItem = item;
        this.positionMs = startPositionMs == C.TIME_UNSET ? 0 : Math.max(0, startPositionMs);
        this.durationMs = C.TIME_UNSET;
        this.tracks = Tracks.EMPTY;
        this.trackIdsByGroupId.clear();
        this.pendingUrl = null;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.pendingSeekAfterLoadMs = C.TIME_UNSET;
        this.fileLoaded = false;
        this.renderedFirstFrame = false;
        this.newlyRenderedFirstFrame = false;
        this.playWhenReady = true;
        this.loading = true;
        this.playerError = null;
        this.playbackState = Player.STATE_BUFFERING;
        restorePlaybackOptions();
        loadUrl(item.localConfiguration.uri.toString(), this.positionMs);
        invalidateState();
    }

    private void clearPlaylist() {
        reportPlaybackDiagnostics("clear-playlist", 0);
        beginVideoOutputPlayback();
        command("stop");
        restoreSeekPreroll();
        mediaItem = null;
        spec = null;
        positionMs = 0;
        durationMs = C.TIME_UNSET;
        tracks = Tracks.EMPTY;
        trackIdsByGroupId.clear();
        pendingUrl = null;
        pendingStartPositionMs = C.TIME_UNSET;
        pendingSeekAfterLoadMs = C.TIME_UNSET;
        fileLoaded = false;
        renderedFirstFrame = false;
        newlyRenderedFirstFrame = false;
        loading = false;
        playerError = null;
        playbackState = Player.STATE_IDLE;
    }

    private void loadUrl(String url, long startPositionMs) {
        if (TextUtils.isEmpty(url)) return;
        pendingUrl = url;
        pendingStartPositionMs = startPositionMs;
        if (attachedSurface != null) loadPendingUrl();
    }

    private void loadPendingUrl() {
        loadPendingUrl(true);
    }

    private void loadPendingUrl(boolean waitForOsd) {
        if (closed || TextUtils.isEmpty(pendingUrl)) return;
        if (attachedSurface == null || !attachedSurface.isValid()) {
            MpvLogCollector.log("MpvPlayer", "延迟加载: Surface未准备好");
            return;
        }
        // The two SurfaceViews are created independently. Direct HDR10+ conversion is
        // selected at demux open, so give the overlay a frame to attach, with a GPU fallback.
        if (waitForOsd && !osdSurfaceAttached && osdSurfaceView != null && videoSurfaceIsSurfaceView
                && PlayerSetting.isMpvDirectVideoOutput() && MpvOptions.hasNativeDolbyPolicy()) {
            awaitingOutputStart = true;
            App.post(loadWithoutOsd, 100);
            return;
        }
        App.removeCallbacks(loadWithoutOsd);
        updateDirectOutput();
        spectrum.beforeMediaChange();
        String url = pendingUrl;
        long startPositionMs = pendingStartPositionMs;
        pendingUrl = null;
        pendingStartPositionMs = C.TIME_UNSET;

        MpvLogCollector.log("MpvPlayer", "开始加载URL: " + url);
        MpvLogCollector.log("MpvPlayer", "起始位置: " + startPositionMs + "ms");

        // ASS override changes rebuild native subtitle tracks. Apply them before
        // demuxing: doing this at FILE_LOADED can discard an already decoded long
        // dialogue when a later, shorter event has the same starting timestamp.
        restoreSeekPreroll();
        applySeekPreroll(false);
        applySubtitleStyle();
        restoreSuspendedVideoTrack();
        pendingSeekAfterLoadMs = startPositionMs > 0 && MpvLoadFile.deferInitialSeek(url)
                ? startPositionMs : C.TIME_UNSET;
        verifyPlaylistStart = startPositionMs > 0 && MpvLoadFile.networkPlaylist(url);
        pendingResumeSeekMs = verifyPlaylistStart ? startPositionMs : C.TIME_UNSET;
        awaitingOutputStart = true;
        String mimeType = mediaItem != null && mediaItem.localConfiguration != null
                ? mediaItem.localConfiguration.mimeType : null;
        String manifestFormat = MpvLoadFile.manifestFormat(mimeType);
        if (!manifestFormat.isEmpty()) MpvLogCollector.log("MpvPlayer", "来源声明 " + manifestFormat + "，由内容探测实际格式");
        subtitleLocale = LangUtil.getLocale();
        String subtitleLanguages = LangUtil.isChinese(subtitleLocale)
                ? String.join(",", LangUtil.getPreferredTextLanguages(subtitleLocale)) : "";
        command(MpvLoadFile.command(url, startPositionMs, mimeType, subtitleLanguages));
        command("set", "pause", playWhenReady ? "no" : "yes");
    }

    private void handleEvent(int eventId, @Nullable MPVNode data) {
        // Queued events may land after release, racing the async native destroy thread.
        if (closed) return;
        if (awaitingOutputStart && eventId != MpvEvent.MPV_EVENT_START_FILE) return;
        switch (eventId) {
            case MpvEvent.MPV_EVENT_START_FILE -> {
                spectrum.setLoaded(false);
                awaitingOutputStart = false;
                fileLoaded = false;
                loading = true;
                playbackState = Player.STATE_BUFFERING;
                playerError = null;
                invalidateState();
            }
            case MpvEvent.MPV_EVENT_FILE_LOADED -> {
                if (recoverVideoOutputIfNeeded()) return;
                if (rejectStandaloneImage()) return;
                restorePlaybackControls();
                readStreamCapabilities();
                fileLoaded = true;
                loading = false;
                playbackState = Player.STATE_READY;
                MpvLogCollector.log("MpvPlayer", "文件加载成功");
                // The demuxer also identifies extension-less HLS URLs here, before
                // a deferred resume seek is issued.
                applySeekPreroll(true);
                seekAfterLoadIfNeeded();
                readRuntimeState();
                if (applyDolbyPolicy()) return;
                addInitialSubtitles();
                applyAudioEffects();
                spectrum.setLoaded(true);
                updateBufferingState();
                reportPlaybackDiagnostics("file-loaded", 0);
                invalidateState();
            }
            case MpvEvent.MPV_EVENT_AUDIO_RECONFIG -> {
                if (com.fongmi.android.tv.setting.AudioEffectSetting.enabled()
                        && !effectsAudioLayout.equals(propString("audio-params/channels", ""))) applyAudioEffects();
            }
            case MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                if (recoverVideoOutputIfNeeded()) return;
                MpvLogCollector.log("MpvPlayer", "视频重新配置");
                seekAfterLoadIfNeeded();
                readVideoSize();
                // DV metadata may surface late (HLS) or via track switch; policy is idempotent.
                if (applyDolbyPolicy()) return;
                reportVideoPath();
                invalidateState();
            }
            case MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                if (!fileLoaded) return;
                if (recoverVideoOutputIfNeeded()) return;
                if (outputReloadPending) restorePlaybackControls();
                if (verifyPlaylistStart) {
                    verifyPlaylistStart = false;
                    // A playlist may ignore mpv's per-file start. Retry once with the existing
                    // exact seek after native playback has actually restarted at the wrong time.
                    if (!finishResumeSeek()) {
                        pendingSeekAfterLoadMs = pendingResumeSeekMs;
                        seekAfterLoadIfNeeded();
                        return;
                    }
                } else if (!finishResumeSeek()) return;
                seekAfterLoadIfNeeded();
                readRuntimeState();
                if (applyDolbyPolicy()) return;
                // The first reconfiguration can precede the first decoded frame.
                if (!videoPath.isReported() || dolbyHardwareProfile > 0) reportVideoPath();
                updateBufferingState();
                invalidateState();
            }
            case MpvEvent.MPV_EVENT_END_FILE -> {
                // Prefer gold-style reason/error ints when node payload is absent.
                if (data == null) {
                    handleEndFile(MpvEndFile.REASON_EOF, /*error*/ 0, null);
                } else {
                    String reason = nodeString(data, "reason");
                    String errorMsg = nodeString(data, "file_error");
                    if (errorMsg.isEmpty()) errorMsg = nodeString(data, "error");
                    int fileError = nodeInt(data, "file_error", 0);
                    handleEndFile(MpvEndFile.mapReason(reason), fileError, errorMsg.isEmpty() ? reason : errorMsg);
                }
            }
        }
    }

    private void handleEndFile(int reason, int error, @Nullable String errorString) {
        if (closed || awaitingOutputStart) return;
        spectrum.setLoaded(false);
        if (recoverVideoOutputIfNeeded()) return;
        reportPlaybackDiagnostics("end-file-" + reason, 0);
        loading = false;
        fileLoaded = false;
        boolean isError = reason == MpvEndFile.REASON_ERROR || error != 0
                || (errorString != null && errorString.toLowerCase(Locale.US).contains("error"));
        if (isError) {
            String errorMsg = errorString == null ? "" : errorString;
            int fileError = error;

            MpvLogCollector.logError("MpvPlayer", "=== MPV播放错误详情 ===");
            MpvLogCollector.logError("MpvPlayer", "错误原因码: " + reason);
            MpvLogCollector.logError("MpvPlayer", "错误消息: " + errorMsg);
            MpvLogCollector.logError("MpvPlayer", "文件错误码: " + fileError);
            MpvLogCollector.logError("MpvPlayer", "URL: " + (mediaItem != null && mediaItem.localConfiguration != null ? mediaItem.localConfiguration.uri.toString() : "null"));
            MpvLogCollector.logError("MpvPlayer", "Surface已附加: " + (attachedSurface != null));
            MpvLogCollector.logError("MpvPlayer", "Surface有效: " + (attachedSurface != null && attachedSurface.isValid()));

            String hwdec = MPVLib.INSTANCE.getPropertyString("hwdec");
            String hwdecCurrent = MPVLib.INSTANCE.getPropertyString("hwdec-current");
            MpvLogCollector.logError("MpvPlayer", "硬解配置: " + hwdec);
            MpvLogCollector.logError("MpvPlayer", "当前硬解: " + hwdecCurrent);

            String videoCodec = MPVLib.INSTANCE.getPropertyString("video-codec");
            MpvLogCollector.logError("MpvPlayer", "视频编码: " + videoCodec);

            StringBuilder msgBuilder = new StringBuilder("MPV播放失败");
            if (!errorMsg.isEmpty()) {
                msgBuilder.append(": ").append(errorMsg);
            }
            if (fileError != 0) {
                msgBuilder.append(" (错误码: ").append(fileError).append(")");
            }

            int errorCode = PlaybackException.ERROR_CODE_IO_UNSPECIFIED;
            String errorLower = errorMsg.toLowerCase(Locale.US);
            if (dolbyHardwareProfile > 0 && MpvDolbyPolicy.videoFailure(fileError, errorLower)) {
                requestDolbyPlatformFallback(dolbyHardwareProfile);
                return;
            }
            if (errorLower.contains("decode") || errorLower.contains("codec")) {
                errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED;
            } else if (errorLower.contains("format") || errorLower.contains("demux")) {
                errorCode = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED;
            } else if (errorLower.contains("network") || errorLower.contains("connection") || errorLower.contains("http")) {
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED;
            }

            fail(new PlaybackException(msgBuilder.toString(), null, errorCode));
            return;
        }
        // Only a genuine EOF may surface STATE_ENDED — upstream treats it as "auto play next".
        if (reason == MpvEndFile.REASON_EOF) playbackState = Player.STATE_ENDED;
        else if (reason == MpvEndFile.REASON_STOP && mediaItem == null) playbackState = Player.STATE_IDLE;
        else if (reason == MpvEndFile.REASON_QUIT) playbackState = Player.STATE_IDLE;
        invalidateState();
    }

    private boolean rejectStandaloneImage() {
        int count = Math.min(propInt("track-list/count", 0), 64);
        boolean image = false;
        for (int i = 0; i < count; i++) {
            String prefix = "track-list/" + i + "/";
            String type = propString(prefix + "type", "");
            if ("audio".equals(type)) return false; // Audio with cover art is playable.
            if (!"video".equals(type)) continue;
            if (!propBoolean(prefix + "image")) return false;
            image = true;
        }
        if (!image) return false;
        command("stop");
        fail(new PlaybackException("播放地址返回图片，无法作为视频播放", null,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED));
        return true;
    }

    private void seekAfterLoadIfNeeded() {
        if (!fileLoaded || pendingSeekAfterLoadMs == C.TIME_UNSET) return;
        long seekMs = Math.max(0, pendingSeekAfterLoadMs);
        pendingSeekAfterLoadMs = C.TIME_UNSET;
        pendingResumeSeekMs = seekMs;
        positionMs = seekMs;
        loading = true;
        playbackState = Player.STATE_BUFFERING;
        MpvLogCollector.log("MpvPlayer", "加载后定位: " + seekMs + "ms");
        if (!command("seek", seconds(seekMs), "absolute+exact")) pendingResumeSeekMs = C.TIME_UNSET;
    }

    private boolean finishResumeSeek() {
        if (pendingResumeSeekMs == C.TIME_UNSET) return true;
        Double actual = MPVLib.INSTANCE.getPropertyDouble("time-pos");
        if (actual == null || !Double.isFinite(actual) || propBoolean("seeking")
                || actual * 1000 < pendingResumeSeekMs - 1000
                || !playWhenReady && actual * 1000 > pendingResumeSeekMs + 1000) return false;
        pendingResumeSeekMs = C.TIME_UNSET;
        return true;
    }

    private void acceptPosition() {
        if (pendingResumeSeekMs != C.TIME_UNSET && fileLoaded && !awaitingOutputStart && finishResumeSeek()) {
            updateBufferingState();
        }
        // Property notifications can be queued before a reload or seek completes.
        // Read the current native clock rather than publishing their stale payload.
        readPosition();
        reportPlaybackDiagnostics("playing", 5_000);
    }

    private void updateBufferingState() {
        if (!fileLoaded || playerError != null || mediaItem == null) return;
        loading = pendingSeekAfterLoadMs != C.TIME_UNSET || pendingResumeSeekMs != C.TIME_UNSET
                || propBoolean("paused-for-cache") || propBoolean("seeking");
        playbackState = loading ? Player.STATE_BUFFERING : Player.STATE_READY;
    }

    private boolean canReadPosition() {
        return fileLoaded && !awaitingOutputStart && pendingSeekAfterLoadMs == C.TIME_UNSET
                && pendingResumeSeekMs == C.TIME_UNSET;
    }

    private void applySeekPreroll(boolean demuxerKnown) {
        MediaItem.LocalConfiguration local = mediaItem == null ? null : mediaItem.localConfiguration;
        if (!MpvSeekPreroll.isHls(local == null ? null : local.mimeType,
                local == null ? null : local.uri.getPath(),
                demuxerKnown ? propString("file-format", "") : null)) return;
        Double current = MPVLib.INSTANCE.getPropertyDouble("hr-seek-demuxer-offset");
        if (current == null) return;
        double target = seekPreroll.apply(current);
        if (Double.compare(current, target) != 0) command("set", "hr-seek-demuxer-offset", Double.toString(target));
    }

    private void restoreSeekPreroll() {
        Double current = MPVLib.INSTANCE.getPropertyDouble("hr-seek-demuxer-offset");
        if (current == null) return;
        double target = seekPreroll.restore(current);
        if (Double.compare(current, target) != 0) command("set", "hr-seek-demuxer-offset", Double.toString(target));
    }

    private void readRuntimeState() {
        readPosition();
        readDuration();
        readBufferedDuration();
        readVideoSize();
        readTracks();
        if (!canReadPosition()) return;
        readPlaybackSpeed();
        Double audioDelay = MPVLib.INSTANCE.getPropertyDouble("audio-delay");
        if (audioDelay != null) audioOffsetMs = offsetMs(audioDelay);
        Double subDelay = MPVLib.INSTANCE.getPropertyDouble("sub-delay");
        if (subDelay != null) textOffsetMs = offsetMs(subDelay);
    }

    private void readPlaybackSpeed() {
        // Keep app controls authoritative while loadfile and its resume seek reset native state.
        if (!canReadPosition()) return;
        Double speed = MPVLib.INSTANCE.getPropertyDouble("speed");
        if (speed != null) playbackParameters = new PlaybackParameters(speed.floatValue());
    }

    private void readPosition() {
        if (!canReadPosition()) return;
        Double value = MPVLib.INSTANCE.getPropertyDouble("time-pos/full");
        if (value == null) value = MPVLib.INSTANCE.getPropertyDouble("time-pos");
        if (value != null) positionMs = secondsToMs(value, positionMs);
    }

    private void readStreamCapabilities() {
        // A live demuxer may only allow seeking inside its buffered range.
        nativeLive = propBoolean("media-live");
        fullySeekable = propBoolean("seekable") && !propBoolean("partially-seekable");
    }

    private void readDuration() {
        Double value = MPVLib.INSTANCE.getPropertyDouble("duration/full");
        if (value == null) value = MPVLib.INSTANCE.getPropertyDouble("duration");
        durationMs = value == null ? C.TIME_UNSET : secondsToMs(value, C.TIME_UNSET);
    }

    private void readBufferedDuration() {
        cachedDurationSeconds = canReadPosition() && !propBoolean("seeking")
                ? propDouble("demuxer-cache-duration", Double.NaN) : Double.NaN;
    }

    private void readVideoSize() {
        int codedWidth = getInt("width", 0);
        int codedHeight = getInt("height", 0);
        if (codedWidth <= 0 || codedHeight <= 0) {
            codedWidth = getInt("video-params/w", 0);
            codedHeight = getInt("video-params/h", 0);
        }
        int displayWidth = getInt("dwidth", 0);
        int displayHeight = getInt("dheight", 0);
        int width = codedWidth > 0 ? codedWidth : displayWidth;
        int height = codedHeight > 0 ? codedHeight : displayHeight;
        if (width > 0 && height > 0) {
            videoSize = new VideoSize(width, height);
            MpvLogCollector.log("MpvPlayer", "视频尺寸: " + width + "x" + height + ", 显示尺寸: " + displayWidth + "x" + displayHeight);
            markRenderedFirstFrame();
        } else {
            MpvLogCollector.log("MpvPlayer", "暂未取得视频尺寸，不能据此判断为纯音频");
        }
    }

    /** A wrong picture on one device depends on which of these paths decoded and converted it. */
    private void reportVideoPath() {
        int profile = selectedVideoDolbyProfile();
        String description = MpvVideoPath.describe(name -> propString(name, null), profile);
        if (profile > 0 && !description.isEmpty() && MpvOptions.hasNativeDolbyPolicy()) {
            description += MpvVideoPath.dolbyDetails(name -> propString(name, null));
        }
        String line = videoPath.changed(description);
        if (line != null) MpvLogCollector.log("MpvPlayer", "视频链路: " + line);
    }

    private void reportPlaybackDiagnostics(String reason, long intervalMs) {
        if (closed || !fileLoaded || (!MpvLogCollector.isEnabled() && !DiagnosticLog.isEnabled())) return;
        if (!videoPath.takeSample(SystemClock.elapsedRealtime(), intervalMs)) return;
        MpvLogCollector.log("MpvPlayer", "播放采样: reason=" + reason + " "
                + MpvVideoPath.performance(name -> propString(name, null), audioUnderruns));
    }

    PlaybackSpecs getPlaybackSpecs() {
        if (closed || !fileLoaded) return PlaybackSpecs.EMPTY;
        Format video = PlaybackSpecs.selectedFormat(tracks, C.TRACK_TYPE_VIDEO);
        Format audio = PlaybackSpecs.selectedFormat(tracks, C.TRACK_TYPE_AUDIO);
        if (video != null && hasPlaybackSpecsDolbyVision(video.id)) {
            // This display-only marker must not change track identities or saved selections.
            video = video.buildUpon().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).build();
        }
        String pixelFormat = video == null ? null : propString("video-dec-params/hw-pixelformat", null);
        if (TextUtils.isEmpty(pixelFormat) || "unknown".equals(pixelFormat)) {
            pixelFormat = video == null ? null : propString("video-dec-params/pixelformat", null);
        }
        // Raw decoder input avoids reporting the display's tone mapping, scaling or audio downmix.
        return PlaybackSpecs.fromMpv(video, audio,
                video == null ? null : propString("video-dec-params/gamma", null),
                pixelFormat,
                audio == null ? null : propString("audio-params/channels", null));
    }

    private boolean hasPlaybackSpecsDolbyVision(@Nullable String trackId) {
        if (trackId == null) return false;
        int count = Math.min(propInt("track-list/count", 64), 64);
        for (int i = 0; i < count; i++) {
            String prefix = "track-list/" + i + "/";
            String type = propString(prefix + "type", "");
            if (type.isEmpty()) break;
            if (!"video".equals(type)) continue;
            if (!trackId.equals(propString(prefix + "id", ""))) continue;
            if (!propBoolean(prefix + "selected")) return false;
            return propInt(prefix + "dolby-vision-profile", -1) > 0;
        }
        return false;
    }

    private void markRenderedFirstFrame() {
        if (renderedFirstFrame) return;
        if (!fileLoaded) return;
        if (attachedSurface == null || !attachedSurface.isValid()) return;
        if (videoSize.width <= 0 || videoSize.height <= 0) return;
        renderedFirstFrame = true;
        newlyRenderedFirstFrame = true;
        MpvLogCollector.log("MpvPlayer", "通知首帧已渲染");
        invalidateState();
    }

    /**
     * Read tracks via gold-compatible string properties:
     * {@code track-list/count} + {@code track-list/N/{type,id,title,lang,...}}.
     * Does not call {@code getPropertyNode} (absent from gold libplayer).
     */
    private void readTracks() {
        try {
            int count = trackListCount();
            if (count <= 0) {
                tracks = Tracks.EMPTY;
                trackIdsByGroupId.clear();
                return;
            }
            List<Tracks.Group> groups = new ArrayList<>();
            Map<String, Integer> idsByGroupId = new HashMap<>();
            for (int i = 0; i < count; i++) {
                String prefix = "track-list/" + i + "/";
                int type = toTrackType(propString(prefix + "type", ""));
                int id = propInt(prefix + "id", C.INDEX_UNSET);
                if (type == C.TRACK_TYPE_UNKNOWN || id == C.INDEX_UNSET) continue;
                if (type == C.TRACK_TYPE_VIDEO && !propBoolean(prefix + "albumart")) recoveryHasVideo = true;
                String groupId = trackGroupId(type, id);
                TrackGroup group = new TrackGroup(groupId, buildTrackFormat(prefix, type, id));
                boolean selected = type == C.TRACK_TYPE_TEXT ? id == propInt("sid", -1) : propBoolean(prefix + "selected");
                groups.add(new Tracks.Group(group, false, new int[]{C.FORMAT_HANDLED}, new boolean[]{selected}));
                idsByGroupId.put(groupId, id);
            }
            tracks = groups.isEmpty() ? Tracks.EMPTY : new Tracks(groups);
            String videoTracks = videoPath.changedTracks(MpvVideoPath.videoTracks(name -> propString(name, null)));
            if (videoTracks != null) MpvLogCollector.log("MpvPlayer", "可用视频轨: " + videoTracks);
            trackIdsByGroupId.clear();
            trackIdsByGroupId.putAll(idsByGroupId);
            applySecondaryTrack();
        } catch (Throwable e) {
            MpvLogCollector.logError("MpvPlayer", "读取 track-list 失败: " + e.getMessage());
            tracks = Tracks.EMPTY;
            trackIdsByGroupId.clear();
        }
    }

    private int trackListCount() {
        Integer count = MPVLib.INSTANCE.getPropertyInt("track-list/count");
        if (count != null && count >= 0) return count;
        // Fallback: probe until type is empty (cap to avoid runaway).
        for (int i = 0; i < 64; i++) {
            String type = propString("track-list/" + i + "/type", null);
            if (type == null) return i;
        }
        return 64;
    }

    private Format buildTrackFormat(String prefix, int type, int id) {
        String codec = emptyToNull(propString(prefix + "codec", ""));
        Format.Builder builder = new Format.Builder()
                .setId(Integer.toString(id))
                .setLabel(buildTrackLabel(prefix, type, id))
                .setLanguage(emptyToNull(propString(prefix + "lang", "")))
                .setCodecs(codec)
                .setSampleMimeType(getSampleMimeType(type, codec))
                .setSelectionFlags(trackSelectionFlags(prefix));
        if (type == C.TRACK_TYPE_TEXT && propBoolean(prefix + "external")) {
            builder.setMetadata(com.fongmi.android.tv.player.subtitle.LocalSubtitleOrigin.forUrl(
                    propString(prefix + "external-filename", "")));
        }
        int bitrate = propInt(prefix + "demux-bitrate", C.LENGTH_UNSET);
        if (bitrate > 0) builder.setAverageBitrate(bitrate);
        if (type == C.TRACK_TYPE_VIDEO) {
            int width = propInt(prefix + "demux-w", C.LENGTH_UNSET);
            int height = propInt(prefix + "demux-h", C.LENGTH_UNSET);
            double frameRate = propDouble(prefix + "demux-fps", 0);
            if (width > 0) builder.setWidth(width);
            if (height > 0) builder.setHeight(height);
            if (frameRate > 0) builder.setFrameRate((float) frameRate);
        } else if (type == C.TRACK_TYPE_AUDIO) {
            int channelCount = propInt(prefix + "demux-channel-count", C.LENGTH_UNSET);
            int sampleRate = propInt(prefix + "demux-samplerate", C.RATE_UNSET_INT);
            if (channelCount > 0) builder.setChannelCount(channelCount);
            if (sampleRate > 0) builder.setSampleRate(sampleRate);
        }
        return builder.build();
    }

    private String buildTrackLabel(String prefix, int type, int id) {
        String title = propString(prefix + "title", "");
        if (!TextUtils.isEmpty(title)) return title;
        String lang = propString(prefix + "lang", "");
        String codec = propString(prefix + "codec", "");
        String trackPrefix = switch (type) {
            case C.TRACK_TYPE_VIDEO -> "Video";
            case C.TRACK_TYPE_AUDIO -> "Audio";
            case C.TRACK_TYPE_TEXT -> "Subtitle";
            default -> "Track";
        };
        List<String> parts = new ArrayList<>();
        parts.add(trackPrefix + " " + id);
        if (!TextUtils.isEmpty(lang)) parts.add(lang);
        if (!TextUtils.isEmpty(codec)) parts.add(codec);
        return String.join(" - ", parts);
    }

    private static int trackSelectionFlags(String prefix) {
        int flags = 0;
        if (propBoolean(prefix + "default")) flags |= C.SELECTION_FLAG_DEFAULT;
        if (propBoolean(prefix + "forced")) flags |= C.SELECTION_FLAG_FORCED;
        return flags;
    }

    private static String propString(String name, @Nullable String fallback) {
        try {
            String value = MPVLib.INSTANCE.getPropertyString(name);
            return value == null ? fallback : value;
        } catch (Throwable e) {
            return fallback;
        }
    }

    private static int propInt(String name, int fallback) {
        try {
            Integer value = MPVLib.INSTANCE.getPropertyInt(name);
            if (value != null) return value;
            Double d = MPVLib.INSTANCE.getPropertyDouble(name);
            return d == null ? fallback : (int) Math.round(d);
        } catch (Throwable e) {
            return fallback;
        }
    }

    private static double propDouble(String name, double fallback) {
        try {
            Double value = MPVLib.INSTANCE.getPropertyDouble(name);
            return value == null ? fallback : value;
        } catch (Throwable e) {
            return fallback;
        }
    }

    private static boolean propBoolean(String name) {
        try {
            Boolean value = MPVLib.INSTANCE.getPropertyBoolean(name);
            if (value != null) return value;
            String s = MPVLib.INSTANCE.getPropertyString(name);
            return "yes".equalsIgnoreCase(s) || "true".equalsIgnoreCase(s);
        } catch (Throwable e) {
            return false;
        }
    }

    private void applyTrackSelectionParameters() {
        for (int type : SELECTABLE_TRACK_TYPES) {
            if (trackSelectionParameters.disabledTrackTypes.contains(type)) {
                setMpvTrack(type, "no");
                continue;
            }
            TrackSelectionOverride override = findOverride(type);
            if (override == null) {
                setMpvTrack(type, "auto");
                continue;
            }
            if (override.trackIndices.isEmpty()) {
                setMpvTrack(type, "no");
                continue;
            }
            Integer trackId = trackIdsByGroupId.get(override.mediaTrackGroup.id);
            if (trackId != null) setMpvTrack(type, Integer.toString(trackId));
        }
    }

    private @Nullable TrackSelectionOverride findOverride(int type) {
        for (TrackSelectionOverride override : trackSelectionParameters.overrides.values()) {
            if (override.getType() == type) return override;
        }
        return null;
    }

    private void setMpvTrack(int type, String value) {
        String property = switch (type) {
            case C.TRACK_TYPE_VIDEO -> "vid";
            case C.TRACK_TYPE_AUDIO -> "aid";
            case C.TRACK_TYPE_TEXT -> "sid";
            default -> "";
        };
        boolean audioChange = type == C.TRACK_TYPE_AUDIO && !value.equals(propString(property, ""));
        if (audioChange) spectrum.beforeMediaChange();
        if (!TextUtils.isEmpty(property)) command("set", property, value);
        if (audioChange && fileLoaded) spectrum.setLoaded(true);
    }

    private void addInitialSubtitles() {
        if (spec == null || spec.getSubs() == null) return;
        List<Sub> subs = spec.getSubs();
        int selected = LangUtil.isChinese(subtitleLocale) ? preferredSubtitleIndex(subs) : 0;
        for (int i = 0; i < subs.size(); i++) {
            Sub sub = subs.get(i);
            if (sub == null || sub.isEmpty()) continue;
            command("sub-add", sub.getUrl(), i == selected ? "select" : "auto", sub.getName(), sub.getLang());
        }
    }

    private int preferredSubtitleIndex(List<Sub> subs) {
        int score = LangUtil.getPreferredTextLanguageScore(subtitleLocale, propString("current-tracks/sub/lang", ""));
        int selected = score == 0 ? 0 : C.INDEX_UNSET;
        for (int i = 0; i < subs.size(); i++) {
            Sub sub = subs.get(i);
            if (sub == null || sub.isEmpty()) continue;
            if (sub.isForced()) return i;
            int candidate = LangUtil.getPreferredTextLanguageScore(subtitleLocale, sub.getLang());
            if (candidate > score) {
                score = candidate;
                selected = i;
            }
        }
        return selected;
    }

    private void observeProperties() {
        MPVLib.INSTANCE.observeProperty("time-pos", MpvFormat.MPV_FORMAT_INT64);
        MPVLib.INSTANCE.observeProperty("time-pos/full", MpvFormat.MPV_FORMAT_DOUBLE);
        MPVLib.INSTANCE.observeProperty("seeking", MpvFormat.MPV_FORMAT_FLAG);
        MPVLib.INSTANCE.observeProperty("media-live", MpvFormat.MPV_FORMAT_FLAG);
        MPVLib.INSTANCE.observeProperty("seekable", MpvFormat.MPV_FORMAT_FLAG);
        MPVLib.INSTANCE.observeProperty("partially-seekable", MpvFormat.MPV_FORMAT_FLAG);
        MPVLib.INSTANCE.observeProperty("duration/full", MpvFormat.MPV_FORMAT_DOUBLE);
        MPVLib.INSTANCE.observeProperty("duration", MpvFormat.MPV_FORMAT_DOUBLE);
        MPVLib.INSTANCE.observeProperty("pause", MpvFormat.MPV_FORMAT_FLAG);
        MPVLib.INSTANCE.observeProperty("paused-for-cache", MpvFormat.MPV_FORMAT_FLAG);
        // NONE also reports unavailable values, clearing an earlier buffer estimate.
        MPVLib.INSTANCE.observeProperty("demuxer-cache-duration", MpvFormat.MPV_FORMAT_NONE);
        MPVLib.INSTANCE.observeProperty("speed", MpvFormat.MPV_FORMAT_DOUBLE);
        MPVLib.INSTANCE.observeProperty("audio-delay", MpvFormat.MPV_FORMAT_DOUBLE);
        MPVLib.INSTANCE.observeProperty("sub-delay", MpvFormat.MPV_FORMAT_DOUBLE);
        if (MpvOptions.hasNativeDolbyPolicy()) {
            MPVLib.INSTANCE.observeProperty("hwdec-current", MpvFormat.MPV_FORMAT_STRING);
        }
        // Prefer flag/none notify; gold has no node format requirement for refresh.
        // MPV_FORMAT_NONE (0) if present triggers eventProperty(name) only.
        try {
            MPVLib.INSTANCE.observeProperty("track-list", MpvFormat.MPV_FORMAT_NONE);
        } catch (Throwable e) {
            MPVLib.INSTANCE.observeProperty("track-list", MpvFormat.MPV_FORMAT_NODE);
        }
    }

    private void applyHeaders(@Nullable Map<String, String> headers) {
        String userAgent = "";
        String referrer = "";
        List<String> fields = new ArrayList<>();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().trim();
                String value = entry.getValue();
                if (TextUtils.isEmpty(key) || value == null) continue;
                if (HttpHeaders.USER_AGENT.equalsIgnoreCase(key)) {
                    userAgent = value;
                    continue;
                }
                if (isReferrerHeader(key)) {
                    referrer = value;
                    continue;
                }
                if (HttpHeaders.RANGE.equalsIgnoreCase(key)) {
                    MpvLogCollector.log("MpvPlayer", "跳过静态 Range 请求头");
                    continue;
                }
                fields.add(key + ": " + value);
            }
        }
        // Never write an empty UA: it would wipe the pre-init default from MpvOptions.
        if (TextUtils.isEmpty(userAgent)) userAgent = MpvOptions.defaultUserAgent();
        MPVLib.INSTANCE.setPropertyString("user-agent", userAgent);
        MPVLib.INSTANCE.setPropertyString("referrer", referrer);
        applyHttpHeaderFields(fields);
        MpvLogCollector.log("MpvPlayer", "请求头: User-Agent=" + !TextUtils.isEmpty(userAgent) + ", Referer=" + !TextUtils.isEmpty(referrer) + ", extra=" + fields.size());
    }

    private void applyHttpHeaderFields(List<String> fields) {
        if (!command("change-list", "http-header-fields", "clr", "")) return;
        for (String field : fields) if (!command("change-list", "http-header-fields", "append", field)) return;
    }

    private static boolean isReferrerHeader(String key) {
        return HttpHeaders.REFERER.equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key);
    }

    private void beginVideoOutputPlayback() {
        App.removeCallbacks(loadWithoutOsd);
        dolbyHardwareProfile = -1;
        nativeLive = false;
        fullySeekable = false;
        videoOutputRecovery.beginPlayback();
        videoPath.reset();
        audioUnderruns = 0;
        cachedDurationSeconds = Double.NaN;
        verifyPlaylistStart = false;
        pendingResumeSeekMs = C.TIME_UNSET;
        outputReloadPending = false;
        awaitingOutputStart = false;
        recoveryHasVideo = false;
    }

    private boolean recoverVideoOutputIfNeeded() {
        if (!videoOutputRecovery.hasFailure() || awaitingOutputStart || closed || mediaItem == null
                || playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED
                || attachedSurface == null || !attachedSurface.isValid()) return false;
        if (MpvOptions.hasNativeDolbyPolicy() && wantsDolbyHardware()) {
            int profile = selectedVideoDolbyProfile();
            if (profile > 0) {
                // Direct MediaCodec and FEL can log VO errors before mpv retries the
                // configured renderer/base layer. Wait for hwdec-current or END_FILE.
                dolbyHardwareProfile = profile;
                videoOutputRecovery.clearFailure();
                return false;
            }
        }
        // A missing size alone is not a GPU failure, and audio/cover-art-only files must not reload.
        if (!recoveryHasVideo) {
            for (int i = 0; i < trackListCount(); i++) {
                if ("video".equals(propString("track-list/" + i + "/type", ""))
                        && !propBoolean("track-list/" + i + "/albumart")) {
                    recoveryHasVideo = true; break;
                }
            }
        }
        if (!recoveryHasVideo) return false;
        // Late errors from the discarded VO must not replace an already configured new output.
        if (propBoolean("vo-configured") && activeVideoOutputDriver().equals(propString("current-vo", ""))) {
            videoOutputRecovery.clearFailure(); return false;
        }
        return recoverVideoOutput();
    }

    private boolean recoverVideoOutput() {
        String driver = videoOutputRecovery.next(PlayerSetting.isMpvVulkan(), activeVideoOutputDriver());
        if (driver == null) {
            outputReloadPending = false; awaitingOutputStart = false;
            try { MPVLib.INSTANCE.command(new String[]{"stop"}); } catch (RuntimeException ignored) { }
            if (dolbyHardwareProfile > 0) return requestDolbyPlatformFallback(dolbyHardwareProfile);
            fail(new PlaybackException("MPV播放失败: 视频输出初始化失败，兼容 OpenGL 输出也不可用", null,
                    PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED));
            return true;
        }
        long resumePosition = pendingSeekAfterLoadMs != C.TIME_UNSET ? pendingSeekAfterLoadMs
                : pendingStartPositionMs != C.TIME_UNSET ? pendingStartPositionMs : positionMs;
        String url = spec != null ? spec.getUrl() : mediaItem.localConfiguration == null ? null : mediaItem.localConfiguration.uri.toString();
        outputReloadPending = true; awaitingOutputStart = true;
        try {
            MpvLogCollector.log("MpvPlayer", "GPU context失败，兼容重载 OpenGL/" + driver + " position=" + Math.max(0, resumePosition) + "ms");
            MPVLib.INSTANCE.command(new String[]{"stop"});
            pendingUrl = null; pendingStartPositionMs = C.TIME_UNSET; pendingSeekAfterLoadMs = C.TIME_UNSET;
            fileLoaded = false; renderedFirstFrame = false; newlyRenderedFirstFrame = false;
            videoSize = VideoSize.UNKNOWN; loading = true; playerError = null; playbackState = Player.STATE_BUFFERING;
            MpvOptions.applyOpenGlVideoOutput(driver);
            if (spec != null) applyHeaders(spec.getHeaders());
            if (!rebindVideoOutputForDecoderChange("兼容视频输出")) throw new IllegalStateException("Video surface rebind failed");
            positionMs = Math.max(0, resumePosition);
            if (TextUtils.isEmpty(url)) throw new IllegalStateException("No media to reload");
            loadUrl(url, positionMs);
            invalidateState();
        } catch (RuntimeException failure) {
            // This is a renderer failure, not a network retry or a reason to switch decode repeatedly.
            MpvLogCollector.logError("MpvPlayer", "兼容视频输出配置失败: " + failure.getClass().getSimpleName());
            return recoverVideoOutput();
        }
        return true;
    }

    private void restorePlaybackControls() {
        // Loadfile can reset native controls after PlayerManager restores a paused session.
        // Reapply the latest app values once the file can receive them.
        MPVLib.INSTANCE.setPropertyString("pause", playWhenReady ? "no" : "yes");
        MPVLib.INSTANCE.setPropertyString("speed", Float.toString(playbackParameters.speed));
        MPVLib.INSTANCE.setPropertyString("volume", Float.toString(volume * 100f));
        MPVLib.INSTANCE.setPropertyString("audio-delay", seconds(audioOffsetMs));
        MPVLib.INSTANCE.setPropertyString("sub-delay", seconds(textOffsetMs));
        outputReloadPending = false;
    }

    private void reloadForDecoderChange(String reason, Runnable applyOptions) {
        if (closed) return;
        String url = spec != null ? spec.getUrl() : mediaItem != null && mediaItem.localConfiguration != null
                ? mediaItem.localConfiguration.uri.toString() : null;
        try {
            if (TextUtils.isEmpty(url)) {
                applyOptions.run();
                return;
            }
            long resumePositionMs = nativeLive ? 0 : Math.max(0, positionMs);
            MpvLogCollector.log("MpvPlayer", reason + ": stop/rebind/loadfile, position=" + resumePositionMs + "ms");
            if (!command("stop")) return;
            pendingUrl = null;
            pendingStartPositionMs = C.TIME_UNSET;
            pendingSeekAfterLoadMs = C.TIME_UNSET;
            fileLoaded = false;
            renderedFirstFrame = false;
            newlyRenderedFirstFrame = false;
            loading = true;
            playerError = null;
            playbackState = Player.STATE_BUFFERING;
            // A decoder switch that leaves the path unchanged is worth seeing in the log too.
            videoPath.reset();
            applyOptions.run();
            if (!rebindVideoOutputForDecoderChange(reason)) {
                fail(new PlaybackException(reason + "时重绑视频输出失败", null,
                        PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK));
                return;
            }
            loadUrl(url, resumePositionMs);
            invalidateState();
        } catch (Throwable e) {
            MpvLogCollector.logError("MpvPlayer", reason + "失败: " + e.getMessage());
            fail(new PlaybackException(reason + "失败", e, PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK));
        }
    }

    private boolean rebindVideoOutputForDecoderChange(String reason) {
        if (attachedSurface == null || !attachedSurface.isValid()) {
            MpvLogCollector.log("MpvPlayer", reason + " rebind 跳过: 无有效 Surface");
            return true;
        }
        try {
            try {
                MPVLib.INSTANCE.detachSurface();
            } catch (Throwable ignored) {
            }
            MPVLib.INSTANCE.attachSurface(attachedSurface);
            MPVLib.INSTANCE.setOptionString("force-window", "yes");
            if (surfaceSize.getWidth() > 0 && surfaceSize.getHeight() > 0) {
                MPVLib.INSTANCE.setPropertyString("android-surface-size",
                        surfaceSize.getWidth() + "x" + surfaceSize.getHeight());
            }
            MpvLogCollector.log("MpvPlayer", reason + " rebind Surface 完成");
            return true;
        } catch (Throwable e) {
            MpvLogCollector.logError("MpvPlayer", reason + " rebind 失败: " + e.getMessage());
            return false;
        }
    }

    private boolean applyDolbyPolicy() {
        if (dolbyPlatformFallbackRequested) return true;
        int profile = selectedVideoDolbyProfile();
        if (profile <= 0) {
            // A temporarily detached surface can leave the video unselected.
            if (dolbyHardwareProfile > 0 && propBoolean("current-tracks/video/selected")) dolbyHardwareProfile = -1;
            return false;
        }
        boolean software = dolbySoftwareOverride || MpvDecoderOptions.softwareVideoRequested(decode);
        boolean enabled = PlayerSetting.isMpvDolbyHwdecEnabled();
        dolbyHardwareProfile = enabled && !software ? profile : -1;
        // FILE_LOADED and track notifications can precede the first decoded picture.
        String hwdec = fileLoaded && !TextUtils.isEmpty(propString("video-dec-params/pixelformat", null))
                ? propString("hwdec-current", "") : "";
        // Respect an earlier GPU recovery. A failed backend must not be retried on every track event.
        boolean softwareOutputReady = software && MpvDolbyPolicy.softwareOutputReady(videoOutputRecovery, activeVideoOutputDriver());
        MpvDolbyPolicy.Action action = MpvDolbyPolicy.action(profile, software, enabled,
                MpvOptions.hasNativeDolbyPolicy(), hwdec, softwareOutputReady);
        if (action == MpvDolbyPolicy.Action.KEEP) return false;
        if (action == MpvDolbyPolicy.Action.PLATFORM) return requestDolbyPlatformFallback(profile);
        dolbySoftwareOverride = true;
        reloadForDecoderChange("Dolby Vision 软件解码", () ->
                MpvOptions.applyDolbyVisionSoftwareDecode(videoOutputRecovery.driver(MpvDolbyPolicy.SOFTWARE_DRIVER)));
        return true;
    }

    private boolean requestDolbyPlatformFallback(int profile) {
        if (dolbyPlatformFallbackRequested) return true;
        dolbyPlatformFallbackRequested = true;
        MpvDolbyVisionException cause = new MpvDolbyVisionException(profile);
        fail(new PlaybackException(cause.getMessage(), cause, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED));
        return true;
    }

    private void restorePlaybackOptions() {
        dolbySoftwareOverride = false;
        dolbyHardwareProfile = -1;
        dolbyPlatformFallbackRequested = false;
        try {
            MpvOptions.applyPlaybackDefaults(decode, videoOutputRecovery.openGlDriver());
            MpvDecoderOptions.apply(decode);
        } catch (Throwable e) {
            MpvLogCollector.logError("MpvPlayer", "恢复默认视频输出失败: " + e.getMessage());
        }
    }

    private String activeVideoOutputDriver() {
        return videoOutputRecovery.driver(dolbySoftwareOverride ? MpvDolbyPolicy.SOFTWARE_DRIVER : MpvOptions.videoOutputDriver());
    }

    private int selectedVideoDolbyProfile() {
        int profile = propInt("current-tracks/video/dolby-vision-profile", -1);
        int source = MpvOptions.hasNativeDolbyPolicy()
                ? propInt("current-tracks/video/source-dolby-vision-profile", -1) : -1;
        return MpvDolbyPolicy.sourceProfile(profile, source);
    }

    private void setVideoOutputInternal(Object output) {
        clearVideoOutputInternal(null);
        videoOutput = output;
        if (output instanceof SurfaceView view) {
            attachHolder(view.getHolder());
        } else if (output instanceof SurfaceHolder holder) {
            attachHolder(holder);
        } else if (output instanceof TextureView view) {
            attachTexture(view);
        } else if (output instanceof Surface surface) {
            attachSurface(surface, C.LENGTH_UNSET, C.LENGTH_UNSET, false);
        }
    }

    private void clearVideoOutputInternal(@Nullable Object output) {
        if (output != null && output != videoOutput) return;
        if (surfaceHolder != null && surfaceCallback != null) surfaceHolder.removeCallback(surfaceCallback);
        if (textureView != null && textureView.getSurfaceTextureListener() == textureListener) textureView.setSurfaceTextureListener(null);
        surfaceHolder = null;
        surfaceCallback = null;
        textureView = null;
        textureListener = null;
        videoOutput = null;
        renderedFirstFrame = false;
        newlyRenderedFirstFrame = false;
        detachSurface(true);
        surfaceSize = Size.UNKNOWN;
    }

    private void attachHolder(SurfaceHolder holder) {
        surfaceHolder = holder;
        surfaceCallback = new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                if (holder != surfaceHolder) return;
                attachHolderSurface(holder);
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                if (holder != surfaceHolder) return;
                updateSurfaceSize(width, height);
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                if (holder != surfaceHolder) return;
                detachSurface(false);
            }
        };
        holder.addCallback(surfaceCallback);
        attachHolderSurface(holder);
    }

    private void attachHolderSurface(SurfaceHolder holder) {
        Surface surface = holder.getSurface();
        if (surface == null || !surface.isValid()) return;
        Rect frame = holder.getSurfaceFrame();
        attachSurface(surface, frame.width(), frame.height(), false);
    }

    private void attachTexture(TextureView view) {
        textureView = view;
        textureListener = new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
                if (view != textureView) return;
                attachSurface(new Surface(surfaceTexture), width, height, true);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
                if (view != textureView) return;
                updateSurfaceSize(width, height);
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
                if (view != textureView) return true;
                detachSurface(true);
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
            }
        };
        view.setSurfaceTextureListener(textureListener);
        if (view.isAvailable()) attachSurface(new Surface(view.getSurfaceTexture()), view.getWidth(), view.getHeight(), true);
    }

    private void attachSurface(Surface surface, int width, int height, boolean ownsSurface) {
        if (surface == null || !surface.isValid()) return;
        if (surface == attachedSurface) {
            updateSurfaceSize(width, height);
            loadPendingUrl();
            return;
        }
        detachSurface(true);
        attachedSurface = surface;
        videoSurfaceIsSurfaceView = surfaceHolder != null;
        this.ownsSurface = ownsSurface;
        renderedFirstFrame = false;

        MpvLogCollector.log("MpvPlayer", "=== 附加 Surface ===");
        MpvLogCollector.log("MpvPlayer", "Surface有效: " + surface.isValid());
        MpvLogCollector.log("MpvPlayer", "尺寸: " + width + "x" + height);

        MPVLib.INSTANCE.attachSurface(surface);
        MPVLib.INSTANCE.setOptionString("force-window", "yes");
        updateDirectOutput();
        updateSurfaceSize(width, height);
        if (TextUtils.isEmpty(pendingUrl)) MPVLib.INSTANCE.setPropertyString("vo", activeVideoOutputDriver());
        if (suspendedVideoTrack != null && fileLoaded) readPosition();
        boolean videoRestored = restoreSuspendedVideoTrack();
        if (videoRestored && fileLoaded && TextUtils.isEmpty(pendingUrl)) {
            // Refill the new decoder at the current timestamp, including for HTTP
            // demuxers which discarded video packets while the track was disabled.
            pendingSeekAfterLoadMs = Math.max(0, positionMs);
            seekAfterLoadIfNeeded();
        }
        markRenderedFirstFrame();
        loadPendingUrl();
    }

    private void detachSurface(boolean releaseOwned) {
        if (attachedSurface == null) return;
        MpvLogCollector.log("MpvPlayer", "=== 分离 Surface ===");
        try {
            // Disable video while its window is still valid so the decoder creates
            // a fresh output for the replacement Surface, including a paused frame.
            if (suspendedVideoTrack == null && mediaItem != null) {
                suspendedVideoTrack = propString("vid", "auto");
                MPVLib.INSTANCE.setPropertyString("vid", "no");
            }
            MPVLib.INSTANCE.setPropertyString("vo", "null");
            MPVLib.INSTANCE.setOptionString("force-window", "no");
            MPVLib.INSTANCE.detachSurface();
        } catch (RuntimeException e) {
            MpvLogCollector.logError("MpvPlayer", "分离Surface异常: " + e.getMessage());
        }
        if (releaseOwned && ownsSurface) {
            attachedSurface.release();
        }
        attachedSurface = null;
        ownsSurface = false;
        videoSurfaceIsSurfaceView = false;
        updateDirectOutput();
    }

    private boolean restoreSuspendedVideoTrack() {
        if (suspendedVideoTrack == null) return false;
        boolean enabled = !"no".equals(suspendedVideoTrack);
        MPVLib.INSTANCE.setPropertyString("vid", suspendedVideoTrack);
        suspendedVideoTrack = null;
        return enabled;
    }

    private void resetSuspendedVideoTrack() {
        if (suspendedVideoTrack == null) return;
        // A native track ID belongs to the previous file. New files use the current
        // selection policy rather than inheriting an unavailable numeric video ID.
        suspendedVideoTrack = trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) ? "no" : "auto";
        restoreSuspendedVideoTrack();
    }

    private void updateSurfaceSize(int width, int height) {
        if ((width <= 0 || height <= 0) && surfaceSize.getWidth() > 0 && surfaceSize.getHeight() > 0) {
            width = surfaceSize.getWidth();
            height = surfaceSize.getHeight();
        }
        if (width > 0 && height > 0) {
            boolean changed = surfaceSize.getWidth() != width || surfaceSize.getHeight() != height;
            surfaceSize = new Size(width, height);
            if (attachedSurface != null && attachedSurface.isValid()) {
                MPVLib.INSTANCE.setPropertyString("android-surface-size", width + "x" + height);
                if (changed) MpvLogCollector.log("MpvPlayer", "Surface尺寸更新: " + width + "x" + height);
            }
        }
        invalidateOnApplicationThread();
    }

    private void fail(PlaybackException exception) {
        loading = false;
        playerError = exception;
        playbackState = Player.STATE_IDLE;
        invalidateState();
    }

    private boolean command(String... args) {
        try {
            MPVLib.INSTANCE.command(args);
            return true;
        } catch (RuntimeException e) {
            runOnApplicationThread(() -> fail(new PlaybackException(e.getMessage(), e, PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK)));
            return false;
        }
    }

    private int resolveStartIndex(List<MediaItem> mediaItems, int startIndex) {
        return startIndex >= 0 && startIndex < mediaItems.size() ? startIndex : 0;
    }

    private long getBufferedPositionMs() {
        double cache = canReadPosition() && !outputReloadPending ? cachedDurationSeconds : Double.NaN;
        return MpvBuffering.bufferedPositionMs(positionMs, durationMs, cache);
    }

    private int getInt(String property, int fallback) {
        Integer value = MPVLib.INSTANCE.getPropertyInt(property);
        return value == null ? fallback : value;
    }

    private static int toTrackType(String type) {
        return switch (type) {
            case "video" -> C.TRACK_TYPE_VIDEO;
            case "audio" -> C.TRACK_TYPE_AUDIO;
            case "sub" -> C.TRACK_TYPE_TEXT;
            default -> C.TRACK_TYPE_UNKNOWN;
        };
    }

    private static String trackGroupId(int type, int id) {
        return "mpv:" + type + ":" + id;
    }

    private static String getSampleMimeType(int type, @Nullable String codec) {
        String normalized = codec == null ? "" : codec.toLowerCase(Locale.US);
        return switch (type) {
            case C.TRACK_TYPE_VIDEO -> switch (normalized) {
                case "h264", "avc1" -> MimeTypes.VIDEO_H264;
                case "h265", "hevc", "hev1" -> MimeTypes.VIDEO_H265;
                case "av1" -> MimeTypes.VIDEO_AV1;
                case "vp8" -> MimeTypes.VIDEO_VP8;
                case "vp9" -> MimeTypes.VIDEO_VP9;
                case "mpeg2video" -> MimeTypes.VIDEO_MPEG2;
                case "mpeg4" -> MimeTypes.VIDEO_MP4V;
                default -> MimeTypes.VIDEO_UNKNOWN;
            };
            case C.TRACK_TYPE_AUDIO -> switch (normalized) {
                case "aac" -> MimeTypes.AUDIO_AAC;
                case "amr_nb" -> MimeTypes.AUDIO_AMR_NB;
                case "amr_wb" -> MimeTypes.AUDIO_AMR_WB;
                case "ac3" -> MimeTypes.AUDIO_AC3;
                case "eac3" -> MimeTypes.AUDIO_E_AC3;
                case "dts" -> MimeTypes.AUDIO_DTS;
                case "flac" -> MimeTypes.AUDIO_FLAC;
                case "mp3" -> MimeTypes.AUDIO_MPEG;
                case "opus" -> MimeTypes.AUDIO_OPUS;
                case "vorbis" -> MimeTypes.AUDIO_VORBIS;
                default -> MimeTypes.AUDIO_UNKNOWN;
            };
            case C.TRACK_TYPE_TEXT -> switch (normalized) {
                case "ass", "ssa" -> MimeTypes.TEXT_SSA;
                case "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP;
                case "webvtt", "vtt" -> MimeTypes.TEXT_VTT;
                case "mov_text", "tx3g" -> MimeTypes.APPLICATION_TX3G;
                case "hdmv_pgs_subtitle" -> MimeTypes.APPLICATION_PGS;
                case "dvb_subtitle" -> MimeTypes.APPLICATION_DVBSUBS;
                default -> MimeTypes.TEXT_UNKNOWN;
            };
            default -> MimeTypes.APPLICATION_OCTET_STREAM;
        };
    }

    /** Best-effort field read from extended-JNI END_FILE node payload (v0.0.3 only). */
    private static String nodeString(@Nullable MPVNode node, String key) {
        if (node == null) return "";
        try {
            MPVNode child = node.get(key);
            String value = child == null ? null : child.asString();
            return value == null ? "" : value;
        } catch (Throwable e) {
            return "";
        }
    }

    private static int nodeInt(@Nullable MPVNode node, String key, int fallback) {
        if (node == null) return fallback;
        try {
            MPVNode child = node.get(key);
            Long value = child == null ? null : child.asInt();
            if (value != null) return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
            Double d = child == null ? null : child.asDouble();
            return d == null ? fallback : (int) Math.round(d);
        } catch (Throwable e) {
            return fallback;
        }
    }

    private static @Nullable String emptyToNull(String value) {
        return TextUtils.isEmpty(value) ? null : value;
    }

    static long offsetMs(double seconds) {
        return Double.isFinite(seconds) ? Math.round(seconds * 1000.0) : 0;
    }

    private static long secondsToMs(double seconds, long fallback) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds) || seconds < 0) return fallback;
        return (long) Math.ceil(seconds * 1000.0);
    }

    private static String seconds(long milliseconds) {
        return String.format(Locale.US, "%.3f", milliseconds / 1000.0);
    }

    private void runForPlayback(Runnable runnable) {
        long observedGeneration = videoOutputRecovery.generation();
        runOnApplicationThread(() -> {
            if (!closed && !videoOutputRecovery.isTerminal()
                    && observedGeneration == videoOutputRecovery.generation()) runnable.run();
        });
    }

    private void runOnApplicationThread(Runnable runnable) {
        if (Looper.myLooper() == getApplicationLooper()) runnable.run();
        else App.post(runnable);
    }

    private void invalidateOnApplicationThread() {
        runOnApplicationThread(() -> {
            if (!closed) invalidateState();
        });
    }

    private void refreshTracksOnApplicationThread() {
        runForPlayback(() -> {
            if (outputReloadPending || awaitingOutputStart) return;
            readTracks();
            if (fileLoaded && applyDolbyPolicy()) return;
            if (recoverVideoOutputIfNeeded()) return;
            invalidateState();
        });
    }
}
