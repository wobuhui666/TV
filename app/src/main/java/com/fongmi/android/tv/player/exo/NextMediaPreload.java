package com.fongmi.android.tv.player.exo;

import android.os.Handler;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.source.preload.PreloadException;
import androidx.media3.exoplayer.source.preload.PreloadManagerListener;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;

/** One bounded next-item buffer, sharing a network slot with current-item pre-cache. */
final class NextMediaPreload implements Player.Listener {
    private final DefaultPreloadManager manager;
    private final PreloadCoordinator coordinator;
    private final Handler handler;
    private final Runnable task = this::update;
    private final Runnable stopped = this::clearIfStopped;
    final ExoPlayer player;
    final ExoAudioSpectrum spectrum = new ExoAudioSpectrum();
    @Nullable final Hdr10DecodeCompatibility hdr10;
    private MediaItem pending;
    private MediaItem foreground;
    private AbortableCallFactory calls;
    private PreloadBudget.Lease lease;
    private PreloadManagerListener completion;
    private long startMs;
    private boolean added;
    private boolean consumed;
    private boolean completed;
    private boolean allowed;
    private boolean released;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener preferences = (prefs, key) -> {
        boolean limitsChanged = "preload_next_size".equals(key) || "preload_next_time".equals(key);
        if ("preload_next".equals(key) || limitsChanged) App.post(() -> {
            if (released) return;
            if (limitsChanged && !consumed) pause();
            update();
        });
    };

    NextMediaPreload(int audioDecode, int videoDecode, Player.Listener listener,
                     com.fongmi.android.tv.player.subtitle.AdvancedSubtitleController subtitles,
                     PreloadCoordinator coordinator) {
        this(audioDecode, videoDecode, listener, subtitles, coordinator, new DolbyVisionRecovery());
    }

    NextMediaPreload(int audioDecode, int videoDecode, Player.Listener listener,
                     com.fongmi.android.tv.player.subtitle.AdvancedSubtitleController subtitles,
                     PreloadCoordinator coordinator, DolbyVisionRecovery dolby) {
        this.coordinator = coordinator;
        hdr10 = Build.VERSION.SDK_INT >= 29
                && ExoUtil.effectiveVideoDecode(videoDecode) == PlayerEngine.HARD
                && !ExoUtil.isTunnelingActive(audioDecode, videoDecode) ? new Hdr10DecodeCompatibility(App.get()) : null;
        boolean[] buildingPreloadCapabilities = {true};
        androidx.media3.exoplayer.RenderersFactory preloadRenderers = subtitles.renderers(
                ExoUtil.buildPlaybackRenderersFactory(audioDecode, videoDecode, null, hdr10, true), true);
        androidx.media3.exoplayer.RenderersFactory playbackRenderers = subtitles.renderers(
                ExoUtil.buildPlaybackRenderersFactory(audioDecode, videoDecode, spectrum, hdr10, false, dolby), false);
        DefaultPreloadManager.Builder builder = new DefaultPreloadManager.Builder(App.get(),
                ignored -> allowed ? DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(startMs, PreloadSetting.getNextEpisodeDurationMs()) : null)
                .setMediaSourceFactory(new MediaSourceFactory(subtitles) {
                    @Override public MediaSource createMediaSource(MediaItem item) {
                        // A prepared source retains its own factory after take(). Canceling a later
                        // preload must never close the connections now used by foreground playback.
                        AbortableCallFactory request = calls;
                        return request != null && pending != null && sameMedia(item, pending)
                                ? super.createMediaSource(item, request) : super.createMediaSource(item);
                    }
                })
                .setTrackSelectorFactory(context -> {
                    com.fongmi.android.tv.player.track.DualSubtitleTrackSelector selector = new com.fongmi.android.tv.player.track.DualSubtitleTrackSelector(
                            (androidx.media3.exoplayer.trackselection.DecodeTrackSelector) ExoUtil.buildTrackSelector(audioDecode, videoDecode), subtitles.secondaryRendererCount());
                    subtitles.addSelector(selector);
                    return selector;
                })
                .setRenderersFactory((eventHandler, videoListener, audioListener, textOutput, metadataOutput) ->
                        (buildingPreloadCapabilities[0] ? preloadRenderers : playbackRenderers)
                                .createRenderers(eventHandler, videoListener, audioListener, textOutput, metadataOutput))
                .setLoadControl(new DefaultLoadControl() {
                    @Override protected int calculateTargetBufferBytes(Parameters parameters, ExoTrackSelection[] trackSelections) {
                        // Read each new speculative source's limit without rebuilding the foreground player.
                        return parameters.playerId.equals(PlayerId.PRELOAD) ? PreloadSetting.getNextEpisodeSizeBytes()
                                : super.calculateTargetBufferBytes(parameters, trackSelections);
                    }
                });
        manager = builder.build();
        buildingPreloadCapabilities[0] = false;
        player = ExoUtil.buildPlayer(audioDecode, videoDecode, listener, builder);
        handler = new Handler(player.getApplicationLooper());
        if (hdr10 != null) hdr10.attach(player, listener);
        coordinator.attach(player);
        player.addListener(this);
        Prefers.getPrefers().registerOnSharedPreferenceChangeListener(preferences);
    }

    void preload(MediaItem item, long positionMs) {
        clear();
        pending = item;
        startMs = Math.max(0, positionMs);
        update();
    }

    MediaSource take(MediaItem item) {
        if (pending == null || !added || consumed || !sameMedia(pending, item)) {
            clear();
            return null;
        }
        MediaSource source = manager.getMediaSource(pending);
        consumed = source != null;
        if (consumed) {
            handler.removeCallbacks(task);
            removeCompletionListener();
            coordinator.release(lease);
            coordinator.cancelWaiting(PreloadBudget.Owner.NEXT);
            lease = null;
            // Ownership of calls has moved to the source/player. clear() must not abort them.
        }
        return source;
    }

    static boolean sameMedia(MediaItem a, MediaItem b) {
        return a.mediaId.equals(b.mediaId) && java.util.Objects.equals(a.localConfiguration, b.localConfiguration)
                && ExoUtil.extractHeaders(a).equals(ExoUtil.extractHeaders(b));
    }

    private void update() {
        handler.removeCallbacks(task);
        if (released) return;
        updateInternal();
        if (pending != null && !consumed) handler.postDelayed(task, 1_000);
    }

    private void updateInternal() {
        if (!PreloadSetting.isNextEpisode()) { clear(); return; }
        if (pending == null || consumed) return;
        if (!coordinator.hasResources()) { pause(); return; }
        // The coordinator defers IDLE cancellation by one application-loop turn, allowing
        // synchronous stop()/take() to transfer even a partially prepared source.
        if (player.getPlaybackState() == Player.STATE_IDLE) return;
        if (added || completed) return;
        lease = coordinator.acquire(PreloadBudget.Owner.NEXT, this::pause);
        if (lease == null) return;
        allowed = true;
        calls = new AbortableCallFactory(OkHttp.player());
        AbortableCallFactory request = calls;
        completion = new PreloadManagerListener() {
            @Override public void onCompleted(MediaItem item) {
                if (calls != request || consumed) return;
                completed = true;
                coordinator.release(lease);
                lease = null;
            }
            @Override public void onError(PreloadException error) {
                if (calls == request && !consumed) clear();
            }
        };
        manager.addListener(completion);
        manager.add(pending, 0);
        added = true;
        manager.invalidate();
    }

    private void pause() {
        if (consumed) return;
        allowed = false;
        // manager.remove() cancels asynchronously; abort the actual HTTP calls first.
        if (calls != null) calls.abort();
        removeCompletionListener();
        if (pending != null && added) manager.remove(pending);
        calls = null;
        added = false;
        completed = false;
        coordinator.release(lease);
        lease = null;
    }

    private void removeCompletionListener() {
        if (completion != null) manager.removeListener(completion);
        completion = null;
    }

    void clear() {
        handler.removeCallbacks(task);
        handler.removeCallbacks(stopped);
        if (!consumed) pause();
        else {
            removeCompletionListener();
            if (pending != null && added) manager.remove(pending);
        }
        coordinator.cancelWaiting(PreloadBudget.Owner.NEXT);
        pending = null;
        calls = null;
        added = false;
        consumed = false;
        completed = false;
        allowed = false;
    }

    void release() {
        released = true;
        if (hdr10 != null) hdr10.release();
        spectrum.close();
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(preferences);
        player.removeListener(this);
        clear();
        manager.release();
    }

    private void clearIfStopped() {
        if (!released && player.getPlaybackState() == Player.STATE_IDLE && !consumed) clear();
    }

    @Override public void onPlaybackStateChanged(int state) {
        handler.removeCallbacks(stopped);
        // Keep synchronous stop()/take() handoff valid, then release unused completed buffers.
        if (state == Player.STATE_IDLE) handler.post(stopped);
        update();
    }
    @Override public void onIsLoadingChanged(boolean loading) { update(); }
    @Override public void onMediaItemTransition(MediaItem item, int reason) {
        if (foreground != null && !consumed && (item == null || !sameMedia(foreground, item))) clear();
        foreground = item;
    }
    @Override public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
            boolean sameItem = oldPosition.mediaItemIndex == newPosition.mediaItemIndex
                    && (oldPosition.mediaItem == null || newPosition.mediaItem == null
                    ? oldPosition.mediaItem == newPosition.mediaItem : sameMedia(oldPosition.mediaItem, newPosition.mediaItem));
            // Finished buffers no longer consume the network lease. Retain their source and
            // samples when only the current episode's position changes. In-flight work still
            // yields immediately to the coordinator's foreground/seek cooldown budget.
            if (!completed || !sameItem) pause();
            update();
        }
    }
}
