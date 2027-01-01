package com.fongmi.android.tv.player.exo;

import androidx.media3.common.MediaItem;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.ExoPlaybackException;

import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.audio.AudioSpectrumSource;
import com.fongmi.android.tv.player.PlaybackSpecs;
import com.fongmi.android.tv.ai.subtitle.AiSubtitleRuntime;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.github.catvod.crawler.diagnostics.DiagnosticLog;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class ExoPlayerEngine implements PlayerEngine {

    static final int MAX_FORMAT_RETRIES = 2;
    static final int MAX_CONSECUTIVE_BEHIND_LIVE_WINDOW = 5;
    static final long BEHIND_LIVE_WINDOW_RESET_MS = 30_000L;

    private final ErrorMsgProvider provider;
    private final Player.Listener listener;
    private final PreCache preCache;
    private final PreloadCoordinator preloadCoordinator;
    private final ExoDecodeFallback decodeFallback;
    private final Set<String> attemptedFormats = new HashSet<>();
    private ExoPlayer player;
    private PlaySpec spec;
    private Locale subtitleLocale;
    private int decode;
    private int formatRetries;
    private long requestedStartMs = C.TIME_UNSET;
    private boolean awaitingHlsTimeline;
    private int behindLiveWindowRetries;
    private long lastBehindLiveWindowMs;
    private NextMediaPreload next;
    private com.fongmi.android.tv.player.subtitle.AdvancedSubtitleController subtitles;

    private final Player.Listener formatListener = new Player.Listener() {
        @Override
        public void onTimelineChanged(Timeline timeline, int reason) {
            if (!awaitingHlsTimeline || reason != Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE || timeline.isEmpty()) return;
            Timeline.Window window = timeline.getWindow(player.getCurrentMediaItemIndex(), new Timeline.Window());
            if (window.isPlaceholder) return;
            awaitingHlsTimeline = false;
            if (canResumeHls(requestedStartMs, window.getDurationMs(), window.isLive(), window.isDynamic, window.isSeekable)) {
                player.seekTo(requestedStartMs);
            }
        }

        @Override
        public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) awaitingHlsTimeline = false;
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
                requestedStartMs = C.TIME_UNSET;
                awaitingHlsTimeline = false;
            }
        }
    };

    public ExoPlayerEngine(int decode, Player.Listener listener) {
        this.subtitles = new com.fongmi.android.tv.player.subtitle.AdvancedSubtitleController();
        this.preloadCoordinator = new PreloadCoordinator();
        this.decodeFallback = new ExoDecodeFallback(decode);
        this.next = new NextMediaPreload(decode, decode, listener, subtitles, preloadCoordinator, decodeFallback.getDolby());
        this.subtitleLocale = LangUtil.getLocale();
        this.player = next.player;
        player.addListener(formatListener);
        this.provider = new ErrorMsgProvider();
        this.preCache = new PreCache(preloadCoordinator);
        this.listener = listener;
        this.decode = decode;
    }

    @Override
    public Type getType() {
        return Type.EXO;
    }

    @Override
    public Player getPlayer() {
        return player;
    }

    @Override
    public AudioSpectrumSource getSpectrumSource() {
        return next.spectrum;
    }

    @Override
    public PlaybackSpecs getPlaybackSpecs() {
        return PlaybackSpecs.fromFormats(player.getVideoFormat(), player.getAudioFormat());
    }

    @Override
    public void release() {
        AiSubtitleRuntime.get().stopSession();
        preCache.release();
        next.release();
        preloadCoordinator.detach();
        player.removeListener(formatListener);
        player.release();
        subtitles.release();
    }

    @Override
    public Player rebuild() {
        preCache.stop();
        next.release();
        preloadCoordinator.detach();
        // Exo may synchronously report a renderer-release timeout before clearing listeners.
        // That error belongs to the retired player, not the replacement being constructed.
        player.removeListener(listener);
        player.removeListener(formatListener);
        player.release();
        subtitles.release();
        subtitles = new com.fongmi.android.tv.player.subtitle.AdvancedSubtitleController();
        next = new NextMediaPreload(decodeFallback.getAudioDecode(), decodeFallback.getVideoDecode(),
                listener, subtitles, preloadCoordinator, decodeFallback.getDolby());
        subtitleLocale = LangUtil.getLocale();
        player = next.player;
        player.addListener(formatListener);
        return player;
    }

    @Override
    public boolean setDecode(int decode) {
        this.decode = decode;
        decodeFallback.setDecode(decode);
        return true;
    }

    @Override
    public boolean resetDecodeFallback() {
        if (decode == SOFT) return setDecode(HARD);
        return decodeFallback.reset();
    }

    @Override
    public void start(PlaySpec spec, long startPositionMs, boolean playWhenReady) {
        this.spec = spec;
        resetRecoveryState(spec == null ? null : spec.getFormat());
        requestedStartMs = startPositionMs;
        AiSubtitleRuntime.get().startSession(player);
        startInternal(startPositionMs, playWhenReady);
    }

    @Override
    public void stop() {
        AiSubtitleRuntime.get().stopSession();
        preCache.stop();
        if (next.hdr10 != null) next.hdr10.begin(null);
        resetRecoveryState(null);
        subtitles.clear();
        player.stop();
    }

    private void resetRecoveryState(String initialFormat) {
        requestedStartMs = C.TIME_UNSET;
        awaitingHlsTimeline = false;
        attemptedFormats.clear();
        if (initialFormat != null && !initialFormat.isEmpty()) attemptedFormats.add(initialFormat);
        formatRetries = 0;
        behindLiveWindowRetries = 0;
        lastBehindLiveWindowMs = 0L;
    }

    @Override
    public boolean isLive() {
        return !isVod();
    }

    @Override
    public boolean isVod() {
        return !player.isCurrentMediaItemLive() && !player.isCurrentMediaItemDynamic()
                && PlayerEngine.hasVodDuration(player.getDuration(), player.isCurrentMediaItemSeekable());
    }

    @Override
    public String getErrorMessage(PlaybackException e) {
        return provider.get(e);
    }

    @Override
    public ErrorAction handleError(PlaybackException e) {
        if (decode == HARD && decodeFallback.getDolby().retryFelFailure(e)) {
            DiagnosticLog.record("exo-video", "FEL unavailable, retrying hardware base layer");
            return ErrorAction.RETRY_DOLBY_BASE;
        }
        if (ExoTunnelFallback.shouldFallback(ExoUtil.isTunnelingActive(decodeFallback.getAudioDecode(), decodeFallback.getVideoDecode()), e.errorCode)) {
            return ErrorAction.TUNNEL;
        }
        return switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> seekToDefaultPosition();
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> retryDecoder(e);
            case PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED -> retryAudioTrackFallback(e);
            case PlaybackException.ERROR_CODE_UNSPECIFIED, PlaybackException.ERROR_CODE_IO_UNSPECIFIED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> retryFormat(e.errorCode);
            default -> ErrorAction.FATAL;
        };
    }

    private ErrorAction retryAudioTrackFallback(PlaybackException error) {
        ErrorAction action = audioTrackFallbackAction(decode, ExoUtil.effectiveAudioDecode(decodeFallback.getAudioDecode()), decodeFallback);
        if (action == ErrorAction.DECODE_TRACK) {
            DiagnosticLog.record("playback", "audioTrackFallback code=" + error.errorCode);
        }
        return action;
    }

    static ErrorAction audioTrackFallbackAction(int requestedDecode, int effectiveAudioDecode, ExoDecodeFallback fallback) {
        if (requestedDecode != HARD || effectiveAudioDecode == SOFT) return ErrorAction.FATAL;
        return fallback.tryFallback(C.TRACK_TYPE_AUDIO) ? ErrorAction.DECODE_TRACK : ErrorAction.FATAL;
    }

    private ErrorAction retryDecoder(PlaybackException error) {
        // Explicit software mode and unidentified failures retain the existing mode retry.
        if (decode != HARD || !(error instanceof ExoPlaybackException rendererError)
                || rendererError.type != ExoPlaybackException.TYPE_RENDERER) return ErrorAction.DECODE;
        int type = rendererError.rendererFormat == null ? C.TRACK_TYPE_UNKNOWN
                : MimeTypes.getTrackType(rendererError.rendererFormat.sampleMimeType);
        if (type == C.TRACK_TYPE_UNKNOWN && rendererError.rendererIndex >= 0
                && rendererError.rendererIndex < player.getRendererCount()) {
            type = player.getRendererType(rendererError.rendererIndex);
        }
        if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_VIDEO) return ErrorAction.DECODE;
        boolean trial = type == C.TRACK_TYPE_VIDEO && next.hdr10 != null && next.hdr10.recordError(rendererError);
        int effective = type == C.TRACK_TYPE_AUDIO
                ? ExoUtil.effectiveAudioDecode(decodeFallback.getAudioDecode())
                : ExoUtil.effectiveVideoDecode(decodeFallback.getVideoDecode());
        if (effective == SOFT) return ErrorAction.FATAL;
        if (type == C.TRACK_TYPE_VIDEO && (rendererError.rendererFormat == null
                || MimeTypes.VIDEO_DOLBY_VISION.equals(rendererError.rendererFormat.sampleMimeType))
                && decodeFallback.getDolby().retryHardware()) {
            DiagnosticLog.record("exo-video", "Retry Dolby Vision on hardware base layer, plain="
                    + decodeFallback.getDolby().getPlainOnly());
            return ErrorAction.RETRY_DOLBY_BASE;
        }
        if (!decodeFallback.tryFallback(type)) return ErrorAction.FATAL;
        DiagnosticLog.record("playback", "decoderFallback track="
                + (type == C.TRACK_TYPE_AUDIO ? "audio" : "video"));
        return trial ? ErrorAction.RETRY_VIDEO_TRIAL : ErrorAction.DECODE_TRACK;
    }

    private void startInternal(long position, boolean playWhenReady) {
        preCache.stop();
        Locale locale = LangUtil.getLocale();
        if (!locale.equals(subtitleLocale)) {
            subtitleLocale = locale;
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setPreferredTextLanguages(LangUtil.getPreferredTextLanguages(locale)).build());
        }
        MediaItem item = MediaItemFactory.forExo(spec);
        if (next.hdr10 != null) next.hdr10.begin(item);
        subtitles.activate(item);
        androidx.media3.exoplayer.source.MediaSource prepared = next.take(item);
        if (prepared != null) {
            player.setMediaSource(prepared, position == C.TIME_UNSET ? 0 : position);
        } else if (position == C.TIME_UNSET) player.setMediaItem(item);
        else player.setMediaItem(item, position);
        preCache.start(player, item);
        player.prepare();
        player.setPlayWhenReady(playWhenReady);
    }

    @Override public boolean preload(PlaySpec spec, long position) {
        next.preload(MediaItemFactory.forExo(spec), position);
        return true;
    }

    @Override public void clearPreload() { next.clear(); }

    @Override public void bindPlayerView(androidx.media3.ui.PlayerView view) {
        VideoDisplayStartup.bind(view);
        subtitles.bind(view);
    }
    @Override public void setSecondaryTrack(String format) { subtitles.select(format); }
    @Override public String getSecondaryTrack() { return subtitles.selected(); }
    @Override public void setSubtitleStyle() { subtitles.refreshStyle(); }

    private ErrorAction seekToDefaultPosition() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!allowBehindLiveWindowRecovery(now)) return ErrorAction.FATAL;
        player.seekToDefaultPosition();
        player.prepare();
        return ErrorAction.RECOVERED;
    }

    boolean allowBehindLiveWindowRecovery(long nowMs) {
        if (lastBehindLiveWindowMs == 0L || nowMs - lastBehindLiveWindowMs > BEHIND_LIVE_WINDOW_RESET_MS) {
            behindLiveWindowRetries = 0;
        }
        lastBehindLiveWindowMs = nowMs;
        return ++behindLiveWindowRetries <= MAX_CONSECUTIVE_BEHIND_LIVE_WINDOW;
    }

    private ErrorAction retryFormat(int errorCode) {
        String format = nextRetryFormat(errorCode);
        if (format == null) return ErrorAction.FATAL;
        spec.setFormat(format);
        // The progressive probe's position may pin live HLS to the trailing edge.
        // Wait for the manifest before applying an explicit VOD resume request.
        boolean hls = MimeTypes.APPLICATION_M3U8.equals(format);
        awaitingHlsTimeline = hls && requestedStartMs > 0;
        startInternal(hls ? C.TIME_UNSET : player.getCurrentPosition(), player.getPlayWhenReady());
        return ErrorAction.RECOVERED;
    }

    static boolean canResumeHls(long positionMs, long durationMs, boolean live, boolean dynamic, boolean seekable) {
        return !live && !dynamic && seekable && positionMs > 0 && positionMs < durationMs;
    }

    String nextRetryFormat(int errorCode) {
        return nextRetryFormat(errorCode, attemptedFormats, formatRetries) ? consumeRetryFormat(errorCode) : null;
    }

    private String consumeRetryFormat(int errorCode) {
        String format = ExoUtil.getMimeType(errorCode);
        if (format == null || formatRetries >= MAX_FORMAT_RETRIES || !attemptedFormats.add(format)) return null;
        formatRetries++;
        return format;
    }

    static boolean nextRetryFormat(int errorCode, Set<String> attempted, int retryCount) {
        String format = ExoUtil.getMimeType(errorCode);
        return format != null && retryCount < MAX_FORMAT_RETRIES && !attempted.contains(format);
    }
}
