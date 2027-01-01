package com.fongmi.android.tv.player.engine;

import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;

import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.player.PlaybackSpecs;
import com.fongmi.android.tv.player.audio.AudioSpectrumSource;
import com.fongmi.android.tv.player.media.PlaySpec;

import java.util.concurrent.TimeUnit;

public interface PlayerEngine {

    int SOFT = 0;
    int HARD = 1;

    Type getType();

    Player getPlayer();

    default AudioSpectrumSource getSpectrumSource() {
        return getPlayer() instanceof AudioSpectrumSource source ? source : null;
    }

    default PlaybackSpecs getPlaybackSpecs() { return PlaybackSpecs.EMPTY; }

    void release();

    Player rebuild();

    boolean setDecode(int decode);

    /** Clears temporary decoder recovery when a new playback request starts. */
    default boolean resetDecodeFallback() { return false; }

    default void start(PlaySpec spec, long startPositionMs) {
        start(spec, startPositionMs, true);
    }

    void start(PlaySpec spec, long startPositionMs, boolean playWhenReady);

    default boolean preload(PlaySpec spec, long position) { return false; }

    default void clearPreload() {}

    default void applyAudioEffects() {}

    default void bindPlayerView(androidx.media3.ui.PlayerView view) {}

    default void setSecondaryTrack(String format) {}

    default String getSecondaryTrack() { return null; }

    default void stop() {
        getPlayer().stop();
    }

    /** Only use the duration heuristic when the source cannot confirm full seeking. */
    static boolean hasVodDuration(long durationMs, boolean seekable) {
        return durationMs > 0 && (seekable || durationMs >= TimeUnit.MINUTES.toMillis(1));
    }

    boolean isLive();

    boolean isVod();

    default void setSubtitleStyle() {
    }

    default boolean addSubtitle(Sub sub) {
        return false;
    }

    String getErrorMessage(PlaybackException e);

    ErrorAction handleError(PlaybackException e);

    enum ErrorAction {
        RECOVERED,
        TUNNEL,
        PLATFORM,
        DECODE,
        DECODE_TRACK,
        RETRY_VIDEO_TRIAL,
        RETRY_DOLBY_BASE,
        FATAL
    }

    enum Type {
        EXO,
        MPV
    }
}
