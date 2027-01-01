package com.fongmi.android.tv.service;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.CommandButton;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaLibraryService.MediaLibrarySession;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.danmaku.DanmakuConfig;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.browse.BrowseTree;
import com.fongmi.android.tv.event.ActionEvent;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.TimeshiftPlayback;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.Task;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class PlaybackService extends MediaLibraryService implements MediaLibrarySession.Callback, PlayerManager.Callback {

    public static final String LOCAL_BIND_ACTION = BuildConfig.APPLICATION_ID.concat(".LOCAL_BIND");

    private static final SessionCommand COMMAND_REPEAT = new SessionCommand(ActionEvent.REPEAT, Bundle.EMPTY);
    private static final String ACTION_MEDIA_BROWSER_SERVICE = "android.media.browse.MediaBrowserService";
    private static final String EXTRA_RESOLUTION_GENERATION = BuildConfig.APPLICATION_ID + ".RESOLUTION_GENERATION";

    private static volatile boolean running;

    private final List<PlayerCallback> playerCallbacks = new CopyOnWriteArrayList<>();
    private final MediaClients clients = new MediaClients();
    private final IBinder binder = new LocalBinder();
    private final NavigationRequestGate navigationGate = new NavigationRequestGate();
    private final MediaResolutionRequestGate mediaResolutionGate = new MediaResolutionRequestGate();
    private final NavigationRequestGate browseGate = new NavigationRequestGate();
    private final AtomicLong localPlaybackGeneration = new AtomicLong();

    private NavigationCallback navigationCallback;
    private MediaLibrarySession session;
    private PendingIntent sessionActivity;
    private Runnable onNewBinding;
    private String controlId;
    private boolean browsePlayback;
    private PlayerManager player;
    private String navigationKey;
    private Player sessionPlayer;
    private PlaybackSessionPlayer exposedPlayer;
    private volatile boolean active;
    private boolean localBound;

    public static boolean isRunning() {
        return running;
    }

    public void replaceBinding(Runnable callback) {
        if (onNewBinding == callback) return;
        Runnable previous = onNewBinding;
        boolean replacing = previous != null || browsePlayback;
        if (browsePlayback) saveProgress();
        browsePlayback = false;
        onNewBinding = callback;
        controlId = UUID.randomUUID().toString();
        setNavigationCallback(null, null);
        if (previous != null) previous.run();
        // A configuration change retains the player and the pending local request.
        if (replacing && player != null && isBindingOwner(callback)) {
            stopAndClear();
            player.clear();
        } else if (!replacing && mediaResolutionGate.isPending()) {
            invalidatePlaybackRequests();
        }
    }

    public boolean isBindingOwner(Runnable callback) {
        return callback != null && onNewBinding == callback;
    }

    public void releaseBinding(Runnable callback) {
        if (!isBindingOwner(callback)) return;
        onNewBinding = null;
        controlId = null;
        setNavigationCallback(null, null);
    }

    @Nullable
    public String getControlId(Runnable owner) {
        return isBindingOwner(owner) ? controlId : null;
    }

    public void renewPlaybackControls(Runnable owner) {
        if (isBindingOwner(owner)) controlId = UUID.randomUUID().toString();
    }

    public void completeCast(Runnable owner) {
        if (!isBindingOwner(owner)) return;
        renewPlaybackControls(owner);
        stopAndClear();
    }

    public boolean hasBrowseSelection() {
        return browsePlayback || mediaResolutionGate.isPending();
    }

    public PlayerManager player() {
        return player;
    }

    public SessionToken getSessionToken() {
        return session.getToken();
    }

    private boolean hasNavigationCallback() {
        return navigationCallback != null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        active = true;
        invalidatePlaybackRequests();
        browseGate.invalidate();
        running = true;
        player = new PlayerManager(this);
        sessionPlayer = player.getPlayer();
        sessionPlayer.addListener(listener);
        exposedPlayer = new PlaybackSessionPlayer(sessionPlayer, new PlaybackSessionPlayer.Callback() {
            @Override public TimeshiftPlayback timeshift() { return player.getTimeshift(); }
            @Override public void setMediaItems(List<MediaItem> items, int startIndex, long startPositionMs) { interceptItems(items, startIndex, startPositionMs); }
            @Override public void previous() { dispatchPrev(); }
            @Override public void next() { dispatchNext(); }
            @Override public void stop() { dispatchStop(); }
        });
        session = new MediaLibrarySession.Builder(this, exposedPlayer, this).build();
        resetSessionActivity();
        EventBus.getDefault().register(this);
        Server.get().setService(this);
        setupNotification();
    }

    private PendingIntent buildDefaultIntent() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (intent == null) intent = new Intent();
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void setupNotification() {
        DefaultMediaNotificationProvider provider = new DefaultMediaNotificationProvider.Builder(this).build();
        session.setMediaButtonPreferences(ImmutableList.of(buildRepeatButton(), buildStopButton()));
        provider.setSmallIcon(R.drawable.ic_notification);
        setMediaNotificationProvider(provider);
    }

    private CommandButton buildStopButton() {
        return new CommandButton.Builder(CommandButton.ICON_STOP).setPlayerCommand(Player.COMMAND_STOP).setDisplayName(getString(R.string.play_stop)).build();
    }

    private CommandButton buildRepeatButton() {
        return new CommandButton.Builder(player.isRepeatOne() ? CommandButton.ICON_REPEAT_ONE : CommandButton.ICON_REPEAT_OFF).setSessionCommand(COMMAND_REPEAT).setDisplayName(getString(R.string.play_repeat)).build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Android can restart a stopped service before it releases the bound instance.
        active = true;
        running = true;
        return super.onStartCommand(intent, flags, startId);
    }

    public void dispatchControl(@Nullable String targetId, @Nullable String action) {
        if (!active || controlId == null || !controlId.equals(targetId) || !isNavigationOwner()
                || mediaResolutionGate.isPending() || player.getCurrentMediaItem() == null) return;
        if (ActionEvent.PLAY.equals(action)) player.play();
        else if (ActionEvent.PAUSE.equals(action)) player.pause();
        else if (ActionEvent.NEXT.equals(action)) dispatchNext();
        else if (ActionEvent.AUDIO.equals(action)) dispatch(NavigationCallback::onAudio);
    }

    private boolean isLocalBind(Intent intent) {
        return LOCAL_BIND_ACTION.equals(intent != null ? intent.getAction() : null);
    }

    private boolean isBrowserBind(Intent intent) {
        return ACTION_MEDIA_BROWSER_SERVICE.equals(intent != null ? intent.getAction() : null);
    }

    @Override
    public IBinder onBind(Intent intent) {
        if (isLocalBind(intent)) {
            localBound = true;
            return binder;
        }
        if (isBrowserBind(intent)) clients.bind();
        return super.onBind(intent);
    }

    @Override
    public void onRebind(Intent intent) {
        if (isLocalBind(intent)) localBound = true;
        if (isBrowserBind(intent)) clients.bind();
        super.onRebind(intent);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (isBrowserBind(intent)) releaseBrowser();
        if (isLocalBind(intent)) {
            localBound = false;
            tryShutdown();
        }
        boolean rebind = super.onUnbind(intent);
        return isLocalBind(intent) || isBrowserBind(intent) || rebind;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        tryShutdown();
    }

    @Override
    public void onDisconnected(@NonNull MediaSession session, @NonNull MediaSession.ControllerInfo controller) {
        if (isAppController(controller)) return;
        releaseController(controller);
    }

    @Override
    public void onDestroy() {
        active = false;
        invalidatePlaybackRequests();
        invalidateBrowseRequests();
        running = false;
        releaseSession();
        player.stop();
        player.release();
        removeForeground();
        Server.get().setService(null);
        EventBus.getDefault().unregister(this);
        super.onDestroy();
    }

    private void stopAndClear() {
        browsePlayback = false;
        invalidatePlaybackRequests();
        player.stop();
        player.clearMediaItems();
    }

    public void suspend() {
        stopAndClear();
        removeForeground();
    }

    private void shutdown() {
        if (!active) return;
        active = false;
        invalidatePlaybackRequests();
        invalidateBrowseRequests();
        running = false;
        stopAndClear();
        stopSelf();
    }

    private void tryShutdown() {
        if (!localBound && !hasNavigationCallback() && !hasMediaClient()) shutdown();
    }

    private void releaseBrowser() {
        clients.unbind();
        if (!hasMediaClient()) releaseMediaState();
        else tryShutdown();
    }

    private void releaseController(@NonNull MediaSession.ControllerInfo controller) {
        clients.disconnect(controller);
        if (!hasMediaClient()) releaseMediaState();
        else tryShutdown();
    }

    private void releaseMediaState() {
        invalidatePlaybackRequests();
        invalidateBrowseRequests();
        saveProgress();
        BrowseTree.clear();
        tryShutdown();
    }

    private void releaseSession() {
        if (session == null) return;
        if (sessionActivity != null) sessionActivity.cancel();
        sessionActivity = null;
        session.release();
        session = null;
    }

    private void removeForeground() {
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    private void saveProgress() {
        if (hasNavigationCallback() || session == null || player.getTimeshift().isActive()) return;
        if (BrowseTree.saveProgress(player.getPosition(), player.getDuration())) {
            session.notifyChildrenChanged("VOD", 0, null);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (session == null) return;
        invalidatePlaybackRequests();
        invalidateBrowseRequests();
        if (event.isVod()) {
            BrowseTree.clearVod();
            session.notifyChildrenChanged("VOD", 0, null);
        } else if (event.isLive()) {
            BrowseTree.clearLive();
            session.notifyChildrenChanged("LIVE", 0, null);
        }
    }

    @Nullable
    @Override
    public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @NonNull
    @Override
    public MediaSession.ConnectionResult onConnect(@NonNull MediaSession session, @NonNull MediaSession.ControllerInfo controller) {
        clients.connect(controller, getPackageName());
        SessionCommands commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(COMMAND_REPEAT).build();
        return new MediaLibrarySession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build();
    }

    private boolean isAppController(@NonNull MediaSession.ControllerInfo controller) {
        return clients.isSelf(controller, getPackageName());
    }

    @NonNull
    @Override
    public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession session, @NonNull MediaSession.ControllerInfo controller, @NonNull SessionCommand customCommand, @NonNull Bundle args) {
        if (COMMAND_REPEAT.customAction.equals(customCommand.customAction)) {
            dispatchRepeat();
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        }
        return MediaLibrarySession.Callback.super.onCustomCommand(session, controller, customCommand, args);
    }

    public boolean hasMediaClient() {
        return clients.hasAny();
    }

    public boolean isMediaResolutionPending() {
        return mediaResolutionGate.isPending();
    }

    public long beginLocalPlaybackRequest() {
        player.getTimeshift().cancelPending();
        invalidateNavigation();
        invalidateMediaResolution();
        return localPlaybackGeneration.incrementAndGet();
    }

    public boolean canApplyLocalPlaybackRequest(long generation) {
        return active && generation == localPlaybackGeneration.get() && !mediaResolutionGate.isPending();
    }

    public void setSessionActivity(PendingIntent pendingIntent) {
        if (session == null || pendingIntent.equals(sessionActivity)) return;
        if (sessionActivity != null) sessionActivity.cancel();
        sessionActivity = pendingIntent;
        session.setSessionActivity(pendingIntent);
    }

    public void resetSessionActivity() {
        setSessionActivity(buildDefaultIntent());
    }

    public void setNavigationCallback(NavigationCallback navigationCallback, String key) {
        if (this.navigationCallback != navigationCallback || !Objects.equals(this.navigationKey, key)) {
            if (navigationCallback != null && this.navigationCallback == navigationCallback) renewPlaybackControls(onNewBinding);
            invalidateNavigation();
        }
        this.navigationCallback = navigationCallback;
        this.navigationKey = key;
    }

    private void invalidateNavigation() {
        navigationGate.invalidate();
    }

    private void invalidateMediaResolution() {
        long generation = mediaResolutionGate.invalidate();
        if (generation != MediaResolutionRequestGate.NO_GENERATION) BrowseTree.discardBrowseResult(generation);
    }

    private void invalidatePlaybackRequests() {
        if (player != null) player.getTimeshift().cancelPending();
        invalidateNavigation();
        invalidateMediaResolution();
        localPlaybackGeneration.incrementAndGet();
    }

    private void invalidateBrowseRequests() {
        browseGate.invalidate();
    }

    private boolean isNavigationOwner() {
        return onNewBinding != null && hasNavigationCallback() && (navigationKey == null || navigationKey.equals(player.getKey()));
    }

    public void addPlayerCallback(PlayerCallback callback) {
        if (!playerCallbacks.contains(callback)) playerCallbacks.add(callback);
    }

    public void removePlayerCallback(PlayerCallback callback) {
        playerCallbacks.remove(callback);
    }

    public boolean hasPlayerCallback() {
        return !playerCallbacks.isEmpty();
    }

    public void dispatchPrev() {
        dispatchNavigate(NavigationCallback::onPrev, -1);
    }

    public void dispatchNext() {
        dispatchNavigate(NavigationCallback::onNext, 1);
    }

    private void dispatchNavigate(Consumer<NavigationCallback> action, int delta) {
        invalidatePlaybackRequests();
        if (isNavigationOwner()) dispatch(action);
        else navigateItem(delta);
    }

    public void dispatchStop() {
        invalidatePlaybackRequests();
        if (player.getCurrentMediaItem() == null) return;
        if (isNavigationOwner()) dispatch(NavigationCallback::onStop);
        else {
            saveProgress();
            stopAndClear();
        }
    }

    public void dispatchRepeat() {
        player.setRepeatOne(!player.isRepeatOne());
    }

    public void dispatchReplay() {
        invalidateNavigation();
        if (isNavigationOwner()) dispatch(NavigationCallback::onReplay);
        else {
            player.seekTo(0);
            player.play();
        }
    }

    private void dispatch(Consumer<NavigationCallback> action) {
        if (!isNavigationOwner()) return;
        NavigationCallback callback = navigationCallback;
        String targetId = controlId;
        long generation = navigationGate.snapshot();
        String remoteMediaKey = player.getRemoteMediaKey();
        String callbackKey = navigationKey;
        String playbackKey = player.getKey();
        MediaItem item = player.getCurrentMediaItem();
        String mediaId = item == null ? null : item.mediaId;
        App.post(() -> {
            if (!active || !navigationGate.isCurrent(generation) || navigationCallback != callback || !Objects.equals(navigationKey, callbackKey)) return;
            if (player == null || player.isReleased() || !Objects.equals(player.getKey(), playbackKey)) return;
            if (mediaResolutionGate.isPending() || !Objects.equals(controlId, targetId)
                    || !Objects.equals(remoteMediaKey, player.getRemoteMediaKey())) return;
            MediaItem current = player.getCurrentMediaItem();
            if (!Objects.equals(mediaId, current == null ? null : current.mediaId)) return;
            action.accept(callback);
        });
    }

    private void navigateItem(int delta) {
        if (mediaResolutionGate.isPending() || player == null || player.isReleased()) return;
        MediaItem current = player.getCurrentMediaItem();
        if (current == null) return;
        String sourceMediaId = current.mediaId;
        String sourcePlaybackKey = player.getKey();
        NavigationRequestGate.Request request = navigationGate.begin(sourceMediaId, sourcePlaybackKey);
        Source.ResolveRequest sourceRequest = Source.get().beginResolve();
        FluentFuture<BrowseTree.NavigationCandidate> task = FluentFuture.from(Task.submitLarge(() -> {
            if (!active || !navigationGate.isCurrent(request)) throw new CancellationException();
            return BrowseTree.navigate(sourceMediaId, delta, sourceRequest);
        }, Constant.TIMEOUT_VOD));
        navigationGate.attach(request, task);
        task.addCallback(new FutureCallback<>() {
            @Override
            public void onSuccess(@Nullable BrowseTree.NavigationCandidate candidate) {
                if (!navigationGate.isCurrent(request) || candidate == null || candidate.item().localConfiguration == null) return;
                App.post(() -> commitNavigation(request, candidate));
            }

            @Override
            public void onFailure(@NonNull Throwable error) {
            }
        }, MoreExecutors.directExecutor());
    }

    private void commitNavigation(NavigationRequestGate.Request request, BrowseTree.NavigationCandidate candidate) {
        if (!isNavigationCurrent(request)) return;
        candidate.commit();
        startBrowse(candidate.item(), candidate.result(), 0);
    }

    private boolean isNavigationCurrent(NavigationRequestGate.Request request) {
        if (!active || player == null || player.isReleased()) return false;
        MediaItem current = player.getCurrentMediaItem();
        return current != null && navigationGate.isCurrent(request, current.mediaId, player.getKey());
    }

    private boolean isSameItem(MediaItem item) {
        if (item == null || item.localConfiguration == null) return false;
        return Objects.equals(item.mediaId, player.getKey()) && item.localConfiguration.uri.toString().equals(player.getUrl());
    }

    private void interceptItem(@NonNull MediaItem item, long startPositionMs) {
        long generation = getResolutionGeneration(item);
        String playbackKey = player == null ? null : player.getKey();
        if (generation != C.TIME_UNSET && !mediaResolutionGate.accept(generation, item.mediaId, playbackKey)) {
            cancelMediaResolution(generation);
            return;
        }
        if (generation == C.TIME_UNSET && mediaResolutionGate.isPending()) return;
        if (browsePlayback && isSameItem(item)) {
            BrowseTree.consumeBrowseResult(item.mediaId, generation);
            return;
        }
        playViaManager(item, startPositionMs);
    }

    private void interceptItems(@NonNull List<MediaItem> items, int startIndex, long startPositionMs) {
        if (items.isEmpty()) {
            return;
        }
        int idx = (startIndex >= 0 && startIndex < items.size()) ? startIndex : 0;
        interceptItem(items.get(idx), startPositionMs);
    }

    private void playViaManager(MediaItem item, long startPositionMs) {
        if (item == null || item.localConfiguration == null) return;
        Result result = BrowseTree.consumeBrowseResult(item.mediaId, getResolutionGeneration(item));
        PlaySpec spec = result == null
                ? PlaySpec.from(item.mediaId, item.localConfiguration.uri.toString(), null, item.mediaMetadata)
                : PlaySpec.from(result, item.mediaId, item.mediaMetadata);
        startBrowse(spec, startPositionMs);
    }

    private void startBrowse(MediaItem item, Result result, long startPositionMs) {
        startBrowse(PlaySpec.from(result, item.mediaId, item.mediaMetadata), startPositionMs);
    }

    private void startBrowse(PlaySpec spec, long startPositionMs) {
        invalidatePlaybackRequests();
        browsePlayback = true;
        Runnable previous = onNewBinding;
        if (previous != null) {
            releaseBinding(previous);
            previous.run();
            resetSessionActivity();
        }
        player.browse(spec, startPositionMs);
    }

    @Override
    public void onPrepare() {
        invalidateNavigation();
        playerCallbacks.forEach(PlayerCallback::onPrepare);
    }

    @Override
    public void onTracksChanged() {
        playerCallbacks.forEach(PlayerCallback::onTracksChanged);
    }

    @Override
    public void onDecodeChanged() {
        playerCallbacks.forEach(PlayerCallback::onDecodeChanged);
    }

    @Override
    public void onMediaOptionsChanged() {
        playerCallbacks.forEach(PlayerCallback::onMediaOptionsChanged);
    }

    @Override
    public boolean onHttpError() {
        return playerCallbacks.stream().anyMatch(PlayerCallback::onHttpError);
    }

    @Override
    public void onError(String msg) {
        playerCallbacks.forEach(callback -> callback.onError(msg));
    }

    @Override
    public void onPlayerRebuild(Player newPlayer) {
        invalidateNavigation();
        sessionPlayer.removeListener(listener);
        sessionPlayer = newPlayer;
        sessionPlayer.addListener(listener);
        if (exposedPlayer != null) exposedPlayer.replacePlayer(newPlayer);
        playerCallbacks.forEach(callback -> callback.onPlayerRebuild(newPlayer));
    }

    @Override
    public void onTimeshiftChanged() {
        if (exposedPlayer != null) exposedPlayer.refreshTimeline();
        playerCallbacks.forEach(PlayerCallback::onTimeshiftChanged);
    }

    @Override
    public void onDanmakuSourceChanged(Uri uri) {
        playerCallbacks.forEach(callback -> callback.onDanmakuSourceChanged(uri));
    }

    @Override
    public void onDanmakuConfigChanged(DanmakuConfig config) {
        playerCallbacks.forEach(callback -> callback.onDanmakuConfigChanged(config));
    }

    @Override
    public void onDanmakuEnabledChanged(boolean enabled) {
        playerCallbacks.forEach(callback -> callback.onDanmakuEnabledChanged(enabled));
    }

    @Override
    public void onDanmakuSent(String text) {
        playerCallbacks.forEach(callback -> callback.onDanmakuSent(text));
    }

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player current, @NonNull Player.Events events) {
            // MediaController can report a local pause before the underlying player applies it.
            if (current != sessionPlayer) return;
            if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED)) {
                playerCallbacks.forEach(PlayerCallback::onPlaybackStatusChanged);
            }
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED && !player.getTimeshift().isActive() && !mediaResolutionGate.isPending() && !isNavigationOwner()) navigateItem(1);
        }

        @Override
        public void onRepeatModeChanged(int repeatMode) {
            if (session != null) session.setMediaButtonPreferences(ImmutableList.of(buildRepeatButton(), buildStopButton()));
        }
    };

    @NonNull
    @Override
    public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(@NonNull MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser, @Nullable MediaLibraryService.LibraryParams params) {
        return Futures.immediateFuture(LibraryResult.ofItem(BrowseTree.getRootItem(), params));
    }

    @NonNull
    @Override
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(@NonNull MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser, @NonNull String parentId, int page, int pageSize, @Nullable MediaLibraryService.LibraryParams params) {
        long browseGeneration = browseGate.snapshot();
        SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        ListenableFuture<?> work = Task.submit(() -> {
            try {
                BrowseTree.ChildrenCandidate candidate = BrowseTree.prepareChildren(parentId, page, pageSize);
                App.post(() -> {
                    if (future.isCancelled() || !active || this.session != session || !browseGate.isCurrent(browseGeneration)) {
                        future.cancel(false);
                        return;
                    }
                    if (future.set(LibraryResult.ofItemList(candidate.items(), params))) candidate.commit();
                });
            } catch (Exception error) {
                future.setException(error);
            }
            return null;
        }, 0, false);
        future.addListener(() -> { if (future.isCancelled()) work.cancel(true); }, MoreExecutors.directExecutor());
        return future;
    }

    @NonNull
    @Override
    public ListenableFuture<LibraryResult<Void>> onSearch(@NonNull MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser, @NonNull String query, @Nullable MediaLibraryService.LibraryParams params) {
        long browseGeneration = browseGate.snapshot();
        Task.submit(() -> {
            BrowseTree.SearchCandidate candidate = BrowseTree.prepareSearch(query);
            App.post(() -> {
                if (!active || this.session != session || !browseGate.isCurrent(browseGeneration)) return;
                candidate.commit();
                session.notifySearchResultChanged(browser, query, candidate.items().size(), params);
            });
            return null;
        }, 0, false);
        return Futures.immediateFuture(LibraryResult.ofVoid(params));
    }

    @NonNull
    @Override
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(@NonNull MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser, @NonNull String query, int page, int pageSize, @Nullable MediaLibraryService.LibraryParams params) {
        return Futures.immediateFuture(LibraryResult.ofItemList(BrowseTree.getSearchResult(query, page, pageSize), params));
    }

    @NonNull
    @Override
    public ListenableFuture<LibraryResult<MediaItem>> onGetItem(@NonNull MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser, @NonNull String mediaId) {
        return Task.submit(() -> {
            MediaItem item = BrowseTree.getItem(mediaId);
            return item != null ? LibraryResult.ofItem(item, null) : LibraryResult.ofError(SessionError.ERROR_BAD_VALUE);
        }, 0, false);
    }

    @NonNull
    @Override
    public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(@NonNull MediaSession session, @NonNull MediaSession.ControllerInfo controller, @NonNull List<MediaItem> mediaItems, int startIndex, long startPositionMs) {
        invalidatePlaybackRequests();
        saveProgress();
        List<MediaItem> requestedItems = List.copyOf(mediaItems);
        int index = requestedItems.isEmpty() ? 0 : Math.clamp(startIndex, 0, requestedItems.size() - 1);
        String mediaId = requestedItems.isEmpty() ? null : requestedItems.get(index).mediaId;
        String playbackKey = player == null ? null : player.getKey();
        NavigationRequestGate.Request request = mediaResolutionGate.begin(mediaId, playbackKey);
        Source.ResolveRequest sourceRequest = Source.get().beginResolve();
        SettableFuture<MediaSession.MediaItemsWithStartPosition> future = SettableFuture.create();
        FluentFuture<BrowseTree.ResolutionCandidate> resolutionTask = FluentFuture.from(Task.submitLarge(() -> {
            if (!active || !mediaResolutionGate.isCurrent(request)) throw new CancellationException();
            return requestedItems.isEmpty() ? null : BrowseTree.prepareOrKeep(requestedItems.get(index), sourceRequest);
        }, Constant.TIMEOUT_VOD));
        mediaResolutionGate.attach(request, resolutionTask);
        future.addListener(() -> {
            if (!future.isCancelled()) return;
            resolutionTask.cancel(true);
            cancelMediaResolution(request);
        }, MoreExecutors.directExecutor());
        resolutionTask.addCallback(new FutureCallback<>() {
            @Override
            public void onSuccess(@Nullable BrowseTree.ResolutionCandidate candidate) {
                App.post(() -> commitMediaItems(request, requestedItems, candidate, index, startPositionMs, future));
            }

            @Override
            public void onFailure(@NonNull Throwable error) {
                cancelMediaResolution(request);
                if (error instanceof CancellationException) future.cancel(false);
                else future.setException(error);
            }
        }, MoreExecutors.directExecutor());
        return future;
    }

    private void commitMediaItems(NavigationRequestGate.Request request, List<MediaItem> requestedItems,
                                  @Nullable BrowseTree.ResolutionCandidate candidate, int index, long startPositionMs,
                                  SettableFuture<MediaSession.MediaItemsWithStartPosition> future) {
        if (future.isCancelled() || !active || !mediaResolutionGate.isCurrent(request)) {
            cancelMediaItems(request, future);
            return;
        }
        try {
            List<MediaItem> resolved = new ArrayList<>(requestedItems);
            if (candidate != null) {
                if (candidate.item().localConfiguration == null) throw new IllegalStateException("Resolved media item has no URI: " + candidate.item().mediaId);
                resolved.set(index, candidate.item());
            }
            if (resolved.isEmpty()) {
                cancelMediaResolution(request);
                future.set(new MediaSession.MediaItemsWithStartPosition(resolved, index, startPositionMs));
                return;
            }
            MediaItem resolvedItem = resolved.get(index);
            String currentPlaybackKey = player == null ? null : player.getKey();
            if (!mediaResolutionGate.stage(request, resolvedItem.mediaId, currentPlaybackKey)) {
                cancelMediaItems(request, future);
                return;
            }
            resolved.set(index, withResolutionGeneration(resolvedItem, request.generation()));
            long resumePositionMs = candidate == null ? C.TIME_UNSET : candidate.resumePositionMs();
            long positionMs = startPositionMs != C.TIME_UNSET ? startPositionMs : resumePositionMs;
            if (candidate != null) candidate.stage(request.generation());
            if (future.set(new MediaSession.MediaItemsWithStartPosition(resolved, index, positionMs))) {
                Task.schedule(() -> cancelMediaResolution(request.generation()), Constant.TIMEOUT_VOD, TimeUnit.MILLISECONDS);
            } else {
                if (candidate != null) candidate.rollback();
                cancelMediaResolution(request);
            }
        } catch (RuntimeException error) {
            if (candidate != null) candidate.rollback();
            cancelMediaResolution(request);
            future.setException(error);
        }
    }

    private void cancelMediaItems(NavigationRequestGate.Request request, SettableFuture<MediaSession.MediaItemsWithStartPosition> future) {
        cancelMediaResolution(request);
        future.cancel(false);
    }

    private void cancelMediaResolution(NavigationRequestGate.Request request) {
        if (mediaResolutionGate.cancel(request)) BrowseTree.discardBrowseResult(request.generation());
    }

    private void cancelMediaResolution(long generation) {
        if (mediaResolutionGate.cancel(generation)) BrowseTree.discardBrowseResult(generation);
    }

    private MediaItem withResolutionGeneration(MediaItem item, long generation) {
        Bundle extras = item.requestMetadata.extras == null ? new Bundle() : new Bundle(item.requestMetadata.extras);
        extras.putLong(EXTRA_RESOLUTION_GENERATION, generation);
        MediaItem.RequestMetadata requestMetadata = item.requestMetadata.buildUpon().setExtras(extras).build();
        return item.buildUpon().setRequestMetadata(requestMetadata).build();
    }

    private long getResolutionGeneration(MediaItem item) {
        Bundle extras = item.requestMetadata.extras;
        return extras != null && extras.containsKey(EXTRA_RESOLUTION_GENERATION) ? extras.getLong(EXTRA_RESOLUTION_GENERATION) : C.TIME_UNSET;
    }

    public interface PlayerCallback {

        default void onPlaybackStatusChanged() {
        }

        default void onTimeshiftChanged() {
        }

        default void onPrepare() {
        }

        default void onTracksChanged() {
        }

        default void onDecodeChanged() {
        }

        default void onMediaOptionsChanged() {
        }

        default boolean onHttpError() {
            return false;
        }

        default void onError(String msg) {
        }

        default void onPlayerRebuild(Player player) {
        }

        default void onDanmakuSourceChanged(Uri uri) {
        }

        default void onDanmakuConfigChanged(DanmakuConfig config) {
        }

        default void onDanmakuEnabledChanged(boolean enabled) {
        }

        default void onDanmakuSent(String text) {
        }
    }

    public interface NavigationCallback {

        default void onPrev() {
        }

        default void onNext() {
        }

        default void onStop() {
        }

        default void onReplay() {
        }

        default void onAudio() {
        }
    }

    public class LocalBinder extends Binder {

        public PlaybackService getService() {
            return PlaybackService.this;
        }
    }
}
