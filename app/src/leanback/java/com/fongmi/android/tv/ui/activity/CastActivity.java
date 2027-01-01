package com.fongmi.android.tv.ui.activity;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.ui.PlayerSeekView;
import androidx.media3.ui.PlayerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.databinding.ActivityCastBinding;
import com.fongmi.android.tv.dlna.CastAction;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.service.DLNARendererService;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.ui.custom.CustomKeyDownVod;
import com.fongmi.android.tv.ui.custom.JetStreamAnimator;
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView;
import com.fongmi.android.tv.ui.dialog.SubtitleDialog;
import com.fongmi.android.tv.ui.dialog.TrackDialog;
import com.fongmi.android.tv.ui.dialog.DecoderSettingDialog;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Traffic;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.jupnp.support.contentdirectory.DIDLParser;

public class CastActivity extends TvPlaybackActivity implements CustomKeyDownVod.Listener, TrackDialog.Listener {

    private ActivityCastBinding mBinding;
    private DLNARendererService mRenderer;
    private CustomKeyDownVod mKeyDown;
    private final com.fongmi.android.tv.playback.TemporaryPlaybackSpeed temporarySpeed = new com.fongmi.android.tv.playback.TemporaryPlaybackSpeed();
    private String mPlaybackKey;
    private CastAction mAction;
    private int castToken;
    private Runnable mR1;
    private Runnable mR2;
    private boolean bound;
    private boolean pendingCast = true;
    private long position;
    private int scale;

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityCastBinding.inflate(getLayoutInflater());
    }

    @Override
    protected PlaybackService.NavigationCallback getNavigationCallback() {
        return mNavigationCallback;
    }

    @Override
    protected String getPlaybackKey() {
        return mPlaybackKey;
    }

    @Override
    protected PlayerView getPlayerView() {
        return mBinding.player;
    }

    @Override
    protected PlayerSeekView getSeekView() {
        return mBinding.control.seek;
    }

    @Override
    protected void onServiceConnected() {
        mBinding.control.action.decode.setText(player().getDecodeText());
        mBinding.control.action.speed.setText(player().getSpeedText());
        syncJetStreamControl();
        if (isRestoringPlayback()) {
            pendingCast = false;
            mAction = getIntent().getParcelableExtra(CastAction.KEY_EXTRA);
            mPlaybackKey = player().getKey();
            mBinding.widget.title.setText(getName());
            if (mRenderer != null) mRenderer.setDlnaActive(true);
        } else startPendingCast();
    }

    @Override
    protected boolean closeOnPlaybackReplacement() {
        return true;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!intent.hasExtra(CastAction.KEY_EXTRA)) return;
        castToken = intent.getIntExtra(DLNARendererService.EXTRA_CAST_TOKEN, castToken);
        setPlaybackIntent(intent);
        pendingCast = true;
        startPendingCast();
    }

    @Override
    protected void onThemeChanged() {
        // BaseActivity refreshes colors in place; retain the active DLNA session and player.
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        castToken = getIntent().getIntExtra(DLNARendererService.EXTRA_CAST_TOKEN, 0);
        super.initView(savedInstanceState);
        bound = bindService(new Intent(this, DLNARendererService.class), mRendererConnection, Context.BIND_AUTO_CREATE);
        mKeyDown = CustomKeyDownVod.create(this);
        mKeyDown.setFull(true);
        mR1 = this::hideControl;
        mR2 = this::setTraffic;
        setVideoView();
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    protected void initEvent() {
        mBinding.control.action.speed.setUpListener(this::onSpeedAdd);
        mBinding.control.action.speed.setDownListener(this::onSpeedSub);
        mBinding.control.action.text.setUpListener(this::onSubtitleClick);
        mBinding.control.action.text.setDownListener(this::onSubtitleClick);
        mBinding.control.action.text.setOnClickListener(this::onTrack);
        mBinding.control.action.audio.setOnClickListener(this::onTrack);
        mBinding.control.action.video.setOnClickListener(this::onTrack);
        mBinding.control.action.scale.setOnClickListener(view -> onScale());
        mBinding.control.action.speed.setOnClickListener(view -> onSpeed());
        mBinding.control.action.reset.setOnClickListener(view -> onReset());
        mBinding.control.action.player.setOnClickListener(view -> onChoose());
        mBinding.control.action.decode.setOnClickListener(view -> onDecode());
        mBinding.video.setOnTouchListener((view, event) -> {
            com.fongmi.android.tv.ui.custom.JetStreamTouch.focusDirect(view, event);
            return mKeyDown.onTouchEvent(event);
        });
    }

    private void setVideoView() {
        setSeekNextFocusDown(R.id.jetstream);
        setScale(scale = PlayerSetting.getScale());
        setActionFocusBoundary(mBinding.control.action.getRoot());
        mBinding.control.action.player.setText(PlaybackAction.getEngineText(null));
        setJetStreamControl();
    }

    private void setJetStreamControl() {
        mBinding.control.jetstream.setListener(new JetStreamVodControlView.Listener() {
            @Override
            public void onPlayPause() {
                onJetStreamPlayPause();
            }

            @Override
            public void onPrevious() {
            }

            @Override
            public void onNext() {
            }

            @Override
            public void onRepeat() {
            }

            @Override
            public void onCommand(@NonNull String key) {
                onJetStreamCommand(key);
            }

            @Override
            public void onCommandLongClick(@NonNull String key) {
            }

            @Override
            public void onSeekTo(long positionMs) {
                cancelPendingSeek();
                if (!isNativePlaybackCurrent() || player().isEmpty()) return;
                controller().seekTo(positionMs);
            }

            @Override
            public void onShowControls() {
                setR1Callback();
            }
        });
        mBinding.control.jetstream.setTransportActions(false, false, false);
    }

    private String getName() {
        try {
            return new DIDLParser().parse(mAction.getCurrentURIMetaData()).getItems().get(0).getTitle();
        } catch (Exception e) {
            return mAction.getCurrentURI();
        }
    }

    private void startPendingCast() {
        if (!pendingCast || !isBindingOwner() || !isPlaybackReady() || isFinishing()) return;
        pendingCast = false;
        mAction = getIntent().getParcelableExtra(CastAction.KEY_EXTRA);
        if (mAction == null) return;
        if (mRenderer != null) mRenderer.setDlnaActive(true);
        mBinding.widget.title.setText(getName());
        mBinding.widget.title.setSelected(true);
        resetMedia();
        syncJetStreamControl();
        start();
    }

    private void resetMedia() {
        endTemporarySpeed();
        mBinding.widget.feedback.hideSeek();
        hideError();
        hideControl();
        hideInfo();
        PlaybackAction.setSpeed(player(), mBinding.control.action.speed, 1.0f);
        player().setRepeatOne(false);
        syncJetStreamControl();
    }

    private void start() {
        cancelPendingSeek();
        preparePlaybackIntent();
        claimLocalPlayback();
        mPlaybackKey = mAction.getCurrentURI();
        startPlayer(mPlaybackKey, mAction.result(), false, Constant.TIMEOUT_PLAY, buildMetadata());
    }

    private void setPlaybackMode() {
        PlaybackAction.setPlaybackMode(player(), mBinding.control.action.player, mBinding.control.action.decode);
        syncJetStreamControl();
    }

    private void setScale(int scale) {
        mBinding.player.setResizeMode(scale);
        mBinding.control.action.scale.setText(ResUtil.getStringArray(R.array.select_scale)[scale]);
        syncJetStreamControl();
    }

    private void onScale() {
        String[] array = ResUtil.getStringArray(R.array.select_scale);
        scale = scale == array.length - 1 ? 0 : ++scale;
        setScale(scale);
    }

    private void onSpeed() {
        mBinding.control.action.speed.setText(player().addSpeed());
        syncJetStreamControl();
    }

    private void onSpeedAdd() {
        mBinding.control.action.speed.setText(player().addSpeed(0.25f));
        syncJetStreamControl();
    }

    private void onSpeedSub() {
        mBinding.control.action.speed.setText(player().subSpeed(0.25f));
        syncJetStreamControl();
    }

    private void onReset() {
        if (player().isEmpty()) return;
        position = player().getPosition();
        start();
    }

    private void onChoose() {
        mBinding.control.jetstream.showPlayerEngineMenu(getPlaybackEngine(), isDebugViewVisible(),
                engine -> {
                    selectPlaybackEngine(engine, mBinding.control.action.player);
                    syncJetStreamControl();
                },
                () -> chooseOtherPlayer(mBinding.widget.title.getText()),
                this::toggleDebugView);
    }

    private void onDecode() {
        if (player().isEmpty()) return;
        DecoderSettingDialog.show(this, player());
        hideControl(false);
    }

    private void onTrack(View view) {
        TrackDialog.create().type(Integer.parseInt(view.getTag().toString())).player(player()).show(this);
        hideControl(false);
    }

    private void onToggle() {
        if (isJetStreamControlVisible()) hideControl();
        else showControl();
    }

    private void showProgress() {
        JetStreamAnimator.show(mBinding.progress.getRoot(), 0, 0, JetStreamAnimator.FOCUS_DURATION);
        App.post(mR2, 0);
        hideCenter();
        hideError();
    }

    private void hideProgress() {
        JetStreamAnimator.hide(mBinding.progress.getRoot(), 0, 0, View.GONE, JetStreamAnimator.EXIT_DURATION);
        App.removeCallbacks(mR2);
        Traffic.reset();
    }

    private void showError(String text) {
        mBinding.widget.error.setVisibility(View.VISIBLE);
        mBinding.widget.text.setText(text);
        hideProgress();
    }

    private void hideError() {
        mBinding.widget.error.setVisibility(View.GONE);
        mBinding.widget.text.setText("");
    }

    private void showInfo() {
        if (service() == null || isJetStreamControlVisible()) return;
        syncJetStreamControl();
        mBinding.widget.top.setVisibility(View.GONE);
        mBinding.widget.center.setVisibility(View.GONE);
        mBinding.control.jetstream.setInfoState(true, true, mBinding.widget.size.getText(), player().getPosition(), player().getDuration());
        updateJetStreamVisibility();
    }

    private void hideInfo() {
        mBinding.widget.top.setVisibility(View.GONE);
        mBinding.widget.center.setVisibility(View.GONE);
        mBinding.control.jetstream.setInfoState(false, false, "", 0, 0);
        updateJetStreamVisibility();
    }

    private void showControl() {
        cancelPendingSeek();
        mBinding.widget.feedback.hideSeek();
        hideInfo();
        syncJetStreamControl();
        mBinding.control.jetstream.setControlsVisible(true);
        setJetStreamOverlayVisible(true);
        App.post(() -> {
            if (canRequestFocus(mBinding.control.jetstream) && mBinding.control.jetstream.requestFocus()) return;
            if (canRequestFocus(mBinding.video)) mBinding.video.requestFocus();
        }, 25);
        setR1Callback();
    }

    private void hideControl() {
        hideControl(true);
    }

    private void hideControl(boolean restoreFocus) {
        boolean restoreVideoFocus = restoreFocus && mBinding.control.getRoot().hasFocus();
        mBinding.control.jetstream.setControlsVisible(false);
        mBinding.control.jetstream.showGroup(null);
        App.removeCallbacks(mR1);
        if (service() != null && !player().isPlaying() && isPaused()) showInfo();
        else updateJetStreamVisibility();
        if (restoreVideoFocus) requestVideoFocusLater();
    }

    private void hideCenter() {
        mBinding.widget.action.setImageResource(R.drawable.ic_widget_play);
        hideInfo();
    }

    private void updateJetStreamVisibility() {
        setJetStreamOverlayVisible(isJetStreamControlVisible() || isJetStreamInfoVisible());
    }

    private void setJetStreamOverlayVisible(boolean visible) {
        View root = mBinding.control.getRoot();
        if (visible) {
            root.animate().cancel();
            if (root.getVisibility() != View.VISIBLE || root.getAlpha() < 1f || root.getTranslationX() != 0f || root.getTranslationY() != 0f) {
                JetStreamAnimator.show(root, 0, 0, JetStreamAnimator.FOCUS_DURATION);
            } else {
                root.setVisibility(View.VISIBLE);
            }
        } else {
            JetStreamAnimator.hide(root, 0, 0, View.GONE, JetStreamAnimator.EXIT_DURATION);
        }
    }

    private void requestVideoFocusLater() {
        mBinding.video.post(() -> {
            if (canRequestFocus(mBinding.video)) mBinding.video.requestFocus();
        });
    }

    private void requestControlFocusLater() {
        mBinding.control.jetstream.post(() -> {
            if (canRequestFocus(mBinding.control.jetstream) && mBinding.control.jetstream.requestFocus()) return;
            if (canRequestFocus(mBinding.video)) mBinding.video.requestFocus();
        });
    }

    private boolean canRequestFocus(View view) {
        return view != null && view.isShown() && view.isEnabled();
    }

    private boolean hasFocus(View... views) {
        for (View view : views) {
            if (view != null && view.hasFocus()) return true;
        }
        return false;
    }

    private void restoreControlFocusIfHidden(boolean restoreFocus, View... views) {
        if (!restoreFocus) return;
        for (View view : views) if (canRequestFocus(view) && view.hasFocus()) return;
        requestControlFocusLater();
    }

    private boolean isJetStreamControlVisible() {
        return mBinding.control.jetstream.isControlsVisible();
    }

    private boolean isJetStreamInfoVisible() {
        return mBinding.control.jetstream.isInfoVisible();
    }

    private boolean isJetStreamCenterVisible() {
        return mBinding.control.jetstream.isCenterInfoVisible();
    }

    private void setTraffic() {
        Traffic.setSpeed(mBinding.progress.traffic);
        App.post(mR2, 1000);
    }

    private void setR1Callback() {
        if (mBinding.control.jetstream.isPlayerEngineMenuOpen()) {
            App.removeCallbacks(mR1);
            return;
        }
        App.post(mR1, Constant.INTERVAL_HIDE);
    }

    private void onJetStreamPlayPause() {
        if (!isPlaybackReady()) return;
        if (player().isPlaying()) onPaused();
        else onPlay();
        syncJetStreamControl();
    }

    private void onJetStreamCommand(String key) {
        switch (key) {
            case "reset" -> onReset();
            case "subtitle" -> onSubtitleClick();
            case "text" -> onTrack(mBinding.control.action.text);
            case "audio" -> onTrack(mBinding.control.action.audio);
            case "video" -> onTrack(mBinding.control.action.video);
            case "speed" -> onSpeed();
            case "scale" -> onScale();
            case "player" -> onChoose();
            case "decode" -> onDecode();
        }
        syncJetStreamControl();
    }

    private void syncJetStreamControl() {
        if (mBinding == null) return;
        boolean owner = service() != null && isOwner();
        boolean playing = owner && player().isPlaying();
        mBinding.control.jetstream.setPlayer(controller());
        mBinding.control.jetstream.setSpectrumSource(owner ? player().getSpectrumSource() : null);
        mBinding.control.jetstream.setMediaTitle(getJetStreamTitle(), getJetStreamSecondaryText(), getJetStreamTertiaryText());
        mBinding.control.jetstream.setPlaybackState(playing, false);
        mBinding.control.jetstream.setTransportActions(false, false, false);
        mBinding.control.jetstream.setTopInfoSubtitleVisible(false);
        mBinding.control.jetstream.setCommandGroup(JetStreamVodControlView.GROUP_PLAYLIST, R.drawable.ic_push_cast, getString(R.string.push), true, "reset");
        mBinding.control.jetstream.setCommandGroup(JetStreamVodControlView.GROUP_CAPTIONS, R.drawable.msr_closed_caption, getString(R.string.play_subtitle), true, "subtitle", "text", "audio", "video");
        mBinding.control.jetstream.setCommandGroup(JetStreamVodControlView.GROUP_SETTINGS, R.drawable.msr_settings, getString(R.string.setting_section_playback), true, "scale", "player", "decode");
        syncJetStreamCommands();
        updateActionFocusBoundary(mBinding.control.action.getRoot());
    }

    private void syncJetStreamCommands() {
        setJetStreamCommand("reset", mBinding.control.action.reset, true);
        setJetStreamCommand("subtitle", getString(R.string.play_subtitle), true, false);
        setJetStreamCommand("text", mBinding.control.action.text, isVisible(mBinding.control.action.text));
        setJetStreamCommand("audio", mBinding.control.action.audio, isVisible(mBinding.control.action.audio));
        setJetStreamCommand("video", mBinding.control.action.video, isVisible(mBinding.control.action.video));
        setJetStreamCommand("speed", mBinding.control.action.speed, true);
        setJetStreamCommand("scale", mBinding.control.action.scale, true);
        setJetStreamCommand("player", mBinding.control.action.player, true);
        mBinding.control.jetstream.updatePlayerEngine(getPlaybackEngine());
        setJetStreamCommand("decode", mBinding.control.action.decode, isVisible(mBinding.control.action.decode));
    }

    private void setJetStreamCommand(String key, TextView view, boolean visible) {
        setJetStreamCommand(key, view.getText(), visible, view.isSelected());
    }

    private void setJetStreamCommand(String key, CharSequence label, boolean visible, boolean selected) {
        mBinding.control.jetstream.setCommand(key, label, visible, selected);
    }

    private CharSequence getJetStreamTitle() {
        CharSequence title = mBinding.widget.title.getText();
        return title == null ? "" : title;
    }

    private CharSequence getJetStreamSecondaryText() {
        CharSequence size = mBinding.widget.size.getText();
        return size == null ? "" : size;
    }

    private CharSequence getJetStreamTertiaryText() {
        return "";
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (!isNativePlaybackCurrent()) return;
        if (event.getType() == RefreshEvent.Type.PLAYER) onReset();
        else if (event.getType() == RefreshEvent.Type.SUBTITLE) player().setSub(Sub.from(event.getPath()));
    }

    private void setTrackVisible() {
        boolean restoreFocus = hasFocus(mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video);
        mBinding.control.action.text.setVisibility(player().haveTrack(C.TRACK_TYPE_TEXT) || player().isVod() ? View.VISIBLE : View.GONE);
        mBinding.control.action.audio.setVisibility(player().haveTrack(C.TRACK_TYPE_AUDIO) ? View.VISIBLE : View.GONE);
        mBinding.control.action.video.setVisibility(player().haveTrack(C.TRACK_TYPE_VIDEO) ? View.VISIBLE : View.GONE);
        restoreControlFocusIfHidden(restoreFocus, mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video);
        syncJetStreamControl();
    }

    private MediaMetadata buildMetadata() {
        return PlayerManager.buildMetadata(mBinding.widget.title.getText().toString(), "", "");
    }

    private void onPaused() {
        cancelPendingSeek();
        if (!isNativePlaybackCurrent()) return;
        controller().pause();
    }

    private void onPlay() {
        if (!isNativePlaybackCurrent()) return;
        if (isEnded()) controller().seekTo(0);
        if (!player().isEmpty() && isIdle()) controller().prepare();
        controller().play();
        hideCenter();
    }

    private void consumePendingSeek() {
        if (!isNativePlaybackCurrent() || player().isEmpty() || mRenderer == null) return;
        long seekMs = mRenderer.consumePendingSeekMs();
        if (seekMs >= 0) player().seekTo(seekMs);
    }

    private final ServiceConnection mRendererConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound || isFinishing()) return;
            mRenderer = ((DLNARendererService.LocalBinder) binder).getService();
            if (isBindingOwner() && !pendingCast) mRenderer.setDlnaActive(true);
            consumePendingSeek();
            syncJetStreamControl();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mRenderer = null;
        }
    };

    private final PlaybackService.NavigationCallback mNavigationCallback = new PlaybackService.NavigationCallback() {
        @Override
        public void onStop() {
            finish();
        }
    };

    @Override
    protected void onPrepare() {
        setPosition();
        setPlaybackMode();
        consumePendingSeek();
    }

    @Override
    protected void onDecodeChanged() {
        setPlaybackMode();
    }

    @Override
    protected void onTracksChanged() {
        setTrackVisible();
    }

    @Override
    protected void onError(String msg) {
        if (mRenderer != null) mRenderer.notifyError();
        player().resetTrack();
        player().reset();
        player().stop();
        showError(msg);
    }

    @Override
    protected void onStateChanged(int state) {
        switch (state) {
            case Player.STATE_BUFFERING:
                showProgress();
                break;
            case Player.STATE_READY:
                hideProgress();
                player().reset();
                break;
            case Player.STATE_ENDED:
                break;
        }
    }

    @Override
    protected void onPlaybackEnded() {
        checkEnded();
    }

    @Override
    protected void onPlaybackOwnershipLost() {
        DLNARendererService.clearCasting(castToken);
        endTemporarySpeed();
        cancelPendingSeek();
    }

    private void setPosition() {
        if (position <= 0) return;
        player().seekTo(position);
        position = 0;
    }

    private void checkEnded() {
        CastAction next = mRenderer != null ? mRenderer.consumeNext() : null;
        if (next == null) return;
        mAction = next;
        mBinding.widget.title.setText(getName());
        mBinding.widget.title.setSelected(true);
        resetMedia();
        start();
    }

    @Override
    protected void onSizeChanged(VideoSize size) {
        mBinding.widget.size.setText(player().getSizeText());
        syncJetStreamControl();
    }

    @Override
    protected void onPlayingChanged(boolean isPlaying) {
        if (!isPlaying) cancelPendingSeek();
        syncJetStreamControl();
        if (isPlaying) {
            hideCenter();
        } else if (isPaused()) {
            showInfo();
        }
    }

    @Override
    public void onSubtitleClick() {
        SubtitleDialog.create().view(mBinding.player.getSubtitleView()).player(player()).show(this);
        App.post(this::hideControl, 100);
    }

    @Override
    protected boolean dispatchPlaybackKeyEvent(KeyEvent event) {
        if (mKeyDown != null && mKeyDown.finishSpeedKey(event)) return true;
        if (mBinding.control.jetstream.consumeSeekConfirmKey(event)) return true;
        if (KeyUtil.isMenuKey(event)) onToggle();
        if (isJetStreamControlVisible()) setR1Callback();
        if (!isJetStreamControlVisible() && mKeyDown.hasEvent(event) && isPlaybackReady()) return mKeyDown.onKeyDown(event);
        return super.dispatchPlaybackKeyEvent(event);
    }

    @Override
    public void onSeeking(long time) {
        if (player().isEmpty()) return;
        if (!mBinding.control.jetstream.isSeekPreviewVisible()) {
            hideProgress();
            if (isJetStreamInfoVisible()) hideInfo();
        }
        mBinding.control.jetstream.showSeekPreview(mBinding.widget.feedback, player().getPosition(), player().getDuration(), time);
    }

    @Override
    public void onSeekEnd(long time) {
        mKeyDown.reset();
        if (!isNativePlaybackCurrent() || player().isEmpty()) return;
        mBinding.control.jetstream.finishSeekPreview();
        seekTo(time);
    }

    @Override
    public boolean canSeek() {
        return isNativePlaybackCurrent() && player().canSeek();
    }

    @Override
    public void onSeekCancel() {
        hideCenter();
    }

    private void cancelPendingSeek() {
        if (mBinding != null) mBinding.control.jetstream.clearPendingSeek();
        if (mKeyDown != null) mKeyDown.cancelSeek();
    }

    @Override
    public void onMediaItemTransition(@Nullable androidx.media3.common.MediaItem item, int reason) {
        if (!isNativePlaybackCurrent()) return;
        if (mBinding != null) mBinding.widget.feedback.hideSeek();
        cancelPendingSeek();
    }

    @Override
    public boolean onSpeedUp() {
        if (!isPlaybackReady() || !player().isPlaying()) return false;
        if (!temporarySpeed.begin(player().getSpeed())) return true;
        float speed = PlaybackAction.setSpeed(player(), mBinding.control.action.speed, PlayerSetting.getSpeed());
        mBinding.widget.feedback.showSpeed(speed);
        syncJetStreamControl();
        return true;
    }

    // A new cast owns its own speed. Consume the old key release without restoring it.
    private Float endTemporarySpeed() {
        Float previousSpeed = temporarySpeed.end();
        if (previousSpeed != null) mBinding.widget.feedback.dismissSpeed();
        return previousSpeed;
    }

    @Override
    public void onSpeedEnd() {
        Float previousSpeed = endTemporarySpeed();
        if (previousSpeed == null || !isNativePlaybackCurrent()) return;
        PlaybackAction.setSpeed(player(), mBinding.control.action.speed, previousSpeed);
        syncJetStreamControl();
    }

    @Override
    public void onKeyUp() {
        showControl();
    }

    @Override
    public void onKeyDown() {
        showControl();
    }

    @Override
    public void onKeyCenter() {
        if (!isPlaybackReady()) return;
        if (player().isPlaying()) onPaused();
        else onPlay();
        hideControl();
    }

    @Override
    public void onSingleTap() {
        onToggle();
    }

    @Override
    public void onDoubleTap() {
        onKeyCenter();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mBinding.control.jetstream.setPlaybackClock(mBinding.playbackClock.getRoot(), PlayerSetting.getPlaybackClockMode());
    }

    @Override
    protected void onResume() {
        super.onResume();
        startPendingCast();
    }

    @Override
    protected void onStop() {
        if (mKeyDown != null) mKeyDown.reset();
        mBinding.control.jetstream.clearPendingSeek();
        super.onStop();
    }

    @Override
    protected void onBackInvoked() {
        if (mBinding.control.jetstream.dismissPlayerEngineMenu()) return;
        if (isJetStreamControlVisible()) {
            hideControl();
        } else if (isJetStreamCenterVisible() || isVisible(mBinding.widget.center)) {
            cancelPendingSeek();
            hideCenter();
        } else {
            super.onBackInvoked();
        }
    }

    private void releaseRenderer() {
        if (bound) unbindService(mRendererConnection);
        mRenderer = null;
        bound = false;
    }

    @Override
    protected void onDestroy() {
        if (mKeyDown != null) mKeyDown.reset();
        if (!isChangingConfigurations()) DLNARendererService.clearCasting(castToken);
        releaseRenderer();
        App.removeCallbacks(mR1, mR2);
        super.onDestroy();
    }
}
