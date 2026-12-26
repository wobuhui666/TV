package com.fongmi.android.tv.ui.activity;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityOptionsCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.ui.PlayerSeekView;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.request.transition.Transition;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.custom.PlaybackSpecsController;
import com.fongmi.android.tv.ai.subtitle.AiSubtitlePlaybackUi;
import com.fongmi.android.tv.api.DanmakuApi;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityVideoBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.CustomTarget;
import com.fongmi.android.tv.model.VideoViewModel;
import com.fongmi.android.tv.player.util.PlayerHelper;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.syncplay.SyncplaySession;
import com.fongmi.android.tv.ui.dialog.SyncplayControls;
import com.fongmi.android.tv.ui.custom.CustomKeyDownVod;
import com.fongmi.android.tv.ui.custom.JetStreamAnimator;
import com.fongmi.android.tv.ui.custom.JetStreamChipRow;
import com.fongmi.android.tv.ui.custom.JetStreamVideoDecor;
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView;
import com.fongmi.android.tv.ui.custom.SeekPreview;
import com.fongmi.android.tv.ui.custom.JetStreamVodDetailView;
import com.fongmi.android.tv.ui.custom.JetStreamPlaybackSectionLayout;
import com.fongmi.android.tv.ui.theme.JetStreamAmbient;
import com.fongmi.android.tv.ui.dialog.ChapterDialog;
import com.fongmi.android.tv.ui.dialog.ContentDialog;
import com.fongmi.android.tv.ui.dialog.DanmakuDialog;
import com.fongmi.android.tv.ui.dialog.EditionDialog;
import com.fongmi.android.tv.ui.dialog.ParseDialog;
import com.fongmi.android.tv.ui.dialog.SubtitleDialog;
import com.fongmi.android.tv.ui.dialog.TrackDialog;
import com.fongmi.android.tv.ui.dialog.VodSelectionDialog;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.playback.PlaybackReset;
import com.fongmi.android.tv.playback.vod.VodPlayRequest;
import com.fongmi.android.tv.playback.vod.VodPlaybackController;
import com.fongmi.android.tv.playback.vod.VodPlaybackHost;
import com.fongmi.android.tv.player.skip.SkipSegment;
import com.fongmi.android.tv.playback.vod.VodPlaybackMedia;
import com.fongmi.android.tv.utils.Clock;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.MediaRatingHelper;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PartUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Sniffer;
import com.fongmi.android.tv.utils.Traffic;
import com.fongmi.android.tv.utils.TextFilter;
import com.fongmi.android.tv.utils.TmdbLogoHelper;
import com.fongmi.android.tv.utils.UrlUtil;
import com.fongmi.android.tv.utils.Util;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class VideoActivity extends TvPlaybackActivity implements VodPlaybackHost, CustomKeyDownVod.Listener, TrackDialog.Listener, ParseDialog.Listener, Clock.Callback, com.fongmi.android.tv.ui.dialog.BasePlaybackSideSheetDialog.Listener {

    private static final String HERO_TRANSITION = "jetstream_hero";
    public static final int RESULT_LIBRARY_FAILURE = RESULT_FIRST_USER + 7;

    public static Intent libraryIntent(Activity activity, Vod source, String reference, Integer season, Integer number,
                                       Flag flag, Episode episode, History progress) {
        Intent intent = createIntent(activity, source.getSiteKey(), source.getId(), source.getName(), source.getPic());
        intent.putExtra("libraryPlayback", true);
        Vod work = activity instanceof LibraryDetailActivity ? activity.getIntent().getParcelableExtra("work") : null;
        intent.putExtra("libraryWorkName", work == null || work.getName().isEmpty() ? source.getName() : work.getName());
        intent.putExtra("mediaRef", reference);
        if (season != null) intent.putExtra("mediaSeason", season);
        if (number != null) intent.putExtra("mediaEpisode", number);
        intent.putExtra("playId", episode.getUrl());
        intent.putExtra("libraryEpisodeName", episode.getName());
        intent.putExtra("libraryFlag", flag.getFlag());
        String detailToken = com.fongmi.android.tv.playback.vod.LibraryPlaybackPrefetch.handoffDetail(reference, source, flag, episode);
        if (!detailToken.isEmpty()) intent.putExtra("libraryDetail", detailToken);
        if (progress != null) intent.putExtra("libraryProgress", progress.toString());
        return intent;
    }

    private boolean isLibraryPlayback() { return getIntent().getBooleanExtra("libraryPlayback", false); }

    @Override public boolean strictLibraryEpisodeNavigation() {
        return isLibraryPlayback() && getIntent().hasExtra("mediaSeason") && getIntent().hasExtra("mediaEpisode");
    }

    @Override public String getVodPlayName() {
        return isLibraryPlayback() ? Objects.toString(getIntent().getStringExtra("libraryEpisodeName"), "") : "";
    }

    @Override public Vod takePreparedDetail() {
        if (!isLibraryPlayback()) return null;
        String token = getIntent().getStringExtra("libraryDetail");
        getIntent().removeExtra("libraryDetail");
        Flag flag = new Flag(Objects.toString(getIntent().getStringExtra("libraryFlag"), ""));
        Episode episode = Episode.create(getVodPlayName(), getVodPlayId());
        VodPlayRequest request = VodPlayRequest.create(getVodKey(), flag, episode);
        Vod prepared = com.fongmi.android.tv.playback.vod.LibraryPlaybackPrefetch.consumeDetail(token,
                getIntent().getStringExtra("mediaRef"), VodConfig.getCid(), getVodId(), request);
        if (prepared != null) mViewModel.init();
        return prepared;
    }

    @Override public Result takePrefetchedPlayer(com.fongmi.android.tv.playback.vod.VodPlayRequest request) {
        String token = getIntent().getStringExtra("libraryPrefetch");
        getIntent().removeExtra("libraryPrefetch");
        Result cached = com.fongmi.android.tv.playback.vod.LibraryPlaybackPrefetch.consume(token, getIntent().getStringExtra("mediaRef"), VodConfig.getCid(), getVodId(), request);
        if (cached != null) com.fongmi.android.tv.player.extractor.Source.get().beginResolve();
        return cached;
    }

    private void libraryPlaybackFailed(String message) {
        if (!isLibraryPlayback() || isFinishing()) return;
        Player current = isOwner() ? player().getPlayer() : null;
        PlaybackException error = current == null ? null : current.getPlayerError();
        int reason = LibrarySelectionFailure.playbackMessage(message, error == null ? 0 : error.errorCode, this::getString);
        saveHistory(true);
        setResult(RESULT_LIBRARY_FAILURE, libraryResult(false).putExtra("libraryFailure", reason));
        finish();
    }

    static int libraryFailure(Intent data) {
        return LibrarySelectionFailure.knownPlaybackMessage(data == null ? 0 : data.getIntExtra("libraryFailure", 0));
    }

    private Intent libraryResult(boolean selectResources) {
        Intent data = new Intent();
        if (mHistory != null) data.putExtra("libraryHistory", mHistory.copy().toString());
        return data.putExtra("librarySelectResources", selectResources);
    }

    private ActivityVideoBinding mBinding;
    private PlaybackSpecsController mSpecs;
    private String mContentRating = "";
    private ViewGroup.LayoutParams mFrameParams;
    private Observer<Result> mObserveDetail;
    private Observer<Result> mObservePlayer;
    private Observer<Result> mObserveSearch;
    private List<Flag> mFlagItems = new ArrayList<>();
    private List<Episode> mEpisodeItems = new ArrayList<>();
    private List<String> mArrayItems = new ArrayList<>();
    private List<Vod> mQuickItems = new ArrayList<>();
    private List<String> mPartItems = new ArrayList<>();
    private Result mQualityResult;
    private int mEpisodeSelectedPos = -1;
    private int mFlagSelectedPos = -1;
    private int mQualitySelectedPos = -1;
    private VodPlaybackController mVod;
    private CustomKeyDownVod mKeyDown;
    private final com.fongmi.android.tv.playback.TemporaryPlaybackSpeed temporarySpeed = new com.fongmi.android.tv.playback.TemporaryPlaybackSpeed();
    private VideoViewModel mViewModel;
    private History mHistory;
    private boolean fullscreen;
    private boolean useParse;
    private String playbackPanelCommand;
    private final Runnable restorePlaybackPanel = this::restorePlaybackPanelFocus;
    private Runnable mR1;
    private Runnable mR2;
    private Runnable mR3;
    private Runnable mR4;
    private Clock mClock;
    private View mFocus1;
    private boolean restoreDetailActionFocus;
    private View mFocus2;
    private CharSequence mDetailTitle;
    private CharSequence mDetailTmdbRating;
    private CharSequence mDetailDoubanRating;
    private CharSequence mDetailSite;
    private CharSequence mDetailYear;
    private CharSequence mDetailArea;
    private CharSequence mDetailType;
    private CharSequence mDetailDirector;
    private CharSequence mDetailActor;
    private CharSequence mDetailRemark;
    private String mDetailContent;
    private String mTmdbLogoUrl;
    private String mTmdbLogoRequest;
    private int mRatingRequest;
    private final java.util.function.Consumer<SyncplaySession.Status> mSyncplayObserver = this::syncJetStreamSyncplay;

    public static void push(FragmentActivity activity, String text) {
        Uri uri = UrlUtil.uri(text);
        if (FileChooser.isValid(activity, uri)) file(activity, FileChooser.getPathFromUri(uri));
        else start(activity, Sniffer.getUrl(text));
    }

    public static void file(FragmentActivity activity, String path) {
        if (TextUtils.isEmpty(path)) return;
        String name = new File(path).getName();
        start(activity, SiteApi.PUSH, "file://" + path, name);
    }

    public static void cast(Activity activity, History history) {
        Intent intent = createIntent(activity, history.getSiteKey(), history.getVodId(), history.getVodName(), history.getVodPic());
        intent.putExtra("history", history.toString());
        intent.putExtra("cast", true);
        activity.startActivity(intent);
    }

    public static void start(Activity activity, Vod item, View poster) {
        start(activity, item.getSiteKey(), item, null, poster);
    }

    public static void start(Activity activity, String key, Vod item, String mark, View poster) {
        start(activity, key, item, mark, poster, null);
    }

    public static void start(Activity activity, String key, Vod item, String mark, View poster, Result detail) {
        Intent intent = createIntent(activity, key, item.getId(), item.getName(), item.getPic());
        intent.putExtra("mark", TextUtils.isEmpty(item.getPlayId()) ? mark : null);
        intent.putExtra("playId", item.getPlayId());
        if (detail != null) intent.putExtra("sourceDetail", App.gson().toJson(detail));
        if (!item.getSourceCandidates().isEmpty()) intent.putParcelableArrayListExtra("sources", new ArrayList<>(item.getSourceCandidates()));
        launch(activity, intent, poster);
    }

    public static void collect(Activity activity, String key, String id, String name, String pic) {
        start(activity, key, id, name, pic, null, true, false);
    }

    public static void start(Activity activity, String url) {
        start(activity, SiteApi.PUSH, url, url);
    }

    public static void start(Activity activity, String key, String id, String name) {
        start(activity, key, id, name, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic) {
        start(activity, key, id, name, pic, null, false, false, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark) {
        start(activity, key, id, name, pic, mark, false, false, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, View poster) {
        start(activity, key, id, name, pic, null, false, false, poster);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark, View poster) {
        start(activity, key, id, name, pic, mark, false, false, poster);
    }

    public static void collect(Activity activity, String key, String id, String name, String pic, View poster) {
        start(activity, key, id, name, pic, null, true, false, poster);
    }

    public static void collect(Activity activity, String key, String id, String name, String pic, List<Vod> sources, View poster) {
        start(activity, key, id, name, pic, null, true, false, sources, poster);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark, boolean collect, boolean cast) {
        start(activity, key, id, name, pic, mark, collect, cast, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark, boolean collect, boolean cast, View poster) {
        start(activity, key, id, name, pic, mark, collect, cast, null, poster);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark, boolean collect, boolean cast, List<Vod> sources, View poster) {
        Intent intent = createIntent(activity, key, id, name, pic);
        intent.putExtra("collect", collect);
        intent.putExtra("cast", cast);
        intent.putExtra("mark", mark);
        if (sources != null && !sources.isEmpty()) intent.putParcelableArrayListExtra("sources", new ArrayList<>(sources));
        launch(activity, intent, poster);
    }

    private static Intent createIntent(Activity activity, String key, String id, String name, String pic) {
        Intent intent = new Intent(activity, VideoActivity.class);
        intent.putExtra("name", name);
        intent.putExtra("pic", pic);
        intent.putExtra("key", key);
        intent.putExtra("id", id);
        return intent;
    }

    private static void launch(Activity activity, Intent intent, View poster) {
        if (poster != null) {
            poster.setTransitionName(HERO_TRANSITION);
            activity.startActivity(intent, ActivityOptionsCompat.makeSceneTransitionAnimation(activity, poster, HERO_TRANSITION).toBundle());
            poster.post(() -> poster.setTransitionName(null));
        } else {
            activity.startActivity(intent);
        }
    }

    private boolean isCast() {
        return getIntent().getBooleanExtra("cast", false);
    }

    private String getName() {
        return Objects.toString(getIntent().getStringExtra("name"), "");
    }

    private String getPic() {
        return Objects.toString(getIntent().getStringExtra("pic"), "");
    }

    private String getMark() {
        return Objects.toString(getIntent().getStringExtra("mark"), "");
    }

    private String getKey() {
        return Objects.toString(getIntent().getStringExtra("key"), "");
    }

    private String getId() {
        return Objects.toString(getIntent().getStringExtra("id"), "");
    }

    @Override
    public List<Vod> getSourceCandidates() {
        ArrayList<Vod> sources = getIntent().getParcelableArrayListExtra("sources");
        return sources == null ? new ArrayList<>() : sources;
    }

    @Override
    public String getHistoryKey() {
        return getKey().concat(AppDatabase.SYMBOL).concat(getId()).concat(AppDatabase.SYMBOL) + VodConfig.getCid();
    }

    @Override
    public String getVodPlayId() {
        return Objects.toString(getIntent().getStringExtra("playId"), "");
    }

    @Override
    public void clearVodPlayId() {
        getIntent().removeExtra("playId");
    }

    @Override
    public History takeCastHistory() {
        String history = getIntent().getStringExtra("history");
        getIntent().removeExtra("history");
        try {
            return History.objectFrom(history);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Site getSite() {
        return VodConfig.get().getSite(getKey());
    }

    private Episode getEpisode() {
        if (mEpisodeSelectedPos >= 0 && mEpisodeSelectedPos < mEpisodeItems.size())
            return mEpisodeItems.get(mEpisodeSelectedPos);
        return new Episode();
    }

    private int getScale() {
        return mHistory != null && mHistory.getScale() != -1 ? mHistory.getScale() : PlayerSetting.getScale();
    }

    private void setScale(int scale) {
        mVod.setScale(scale);
        mBinding.player.setResizeMode(scale);
        mBinding.control.action.scale.setText(ResUtil.getStringArray(R.array.select_scale)[scale]);
        syncJetStreamControl();
    }

    @Override
    public boolean isFromCollect() {
        return getIntent().getBooleanExtra("collect", false);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityVideoBinding.inflate(getLayoutInflater());
    }

    @Override
    protected PlaybackService.NavigationCallback getNavigationCallback() {
        return mNavigationCallback;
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
        com.fongmi.android.tv.syncplay.SyncplaySession.get().attach(this, this::player);
        if (isRestoringPlayback() && mVod.restorePlayback()) {
            discardRestoredPlaybackResults();
            updatePlaybackTitle(mHistory.getVodRemarks());
            return;
        }
        checkId();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        cancelPendingSeek();
        String oldId = getId();
        String oldKey = getKey();
        super.onNewIntent(intent);
        String id = Objects.toString(intent.getStringExtra("id"), "");
        boolean sameVideo = id.equals(oldId) && Objects.equals(intent.getStringExtra("key"), oldKey);
        if (TextUtils.isEmpty(id) || (sameVideo && !intent.hasExtra("history") && TextUtils.isEmpty(intent.getStringExtra("playId")))) return;
        saveHistory(false);
        if (sameVideo && !intent.hasExtra("sources") && getIntent().hasExtra("sources")) intent.putParcelableArrayListExtra("sources", getIntent().getParcelableArrayListExtra("sources"));
        setIntent(intent);
        preparePlaybackIntent();
        mVod.reset();
        checkId();
    }

    @Override
    protected void onThemeChanged() {
        // BaseActivity refreshes the Android theme, Compose and bound native controls in place.
        // Recreating for a color change would detach the active player and reset playback UI.
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        super.initView(savedInstanceState);
        mSpecs = new PlaybackSpecsController(mBinding.playbackSpecs, mBinding.player,
                () -> isPlaybackReady() && isOwner() ? player() : null,
                () -> mContentRating,
                () -> !isJetStreamControlVisible() && !isJetStreamInfoVisible());
        mFrameParams = mBinding.video.getLayoutParams();
        mClock = Clock.create();
        mKeyDown = CustomKeyDownVod.create(this);
        clearDetailState();
        mObserveDetail = this::onDetailObserved;
        mObservePlayer = this::onPlayerObserved;
        mObserveSearch = this::onSearchObserved;
        mR1 = () -> {
            if (!mBinding.control.jetstream.isSettingsDrawerOpen()) hideControl();
        };
        mR2 = this::updateFocus;
        mR3 = this::setTraffic;
        mR4 = this::showEmpty;
        setRecyclerView();
        setVideoView();
        setViewModel();
        checkCast();
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    protected void initEvent() {
        mBinding.widget.skipPrompt.setOnClickListener(view -> {
            if (canShowSkipPrompt() && canSkipCommunitySegment()) mVod.confirmSkip(player().getDuration());
            else mBinding.widget.skipPrompt.clear();
        });
        mBinding.video.setOnClickListener(view -> onVideo());
        mBinding.video.setOnFocusChangeListener((view, hasFocus) -> {
            if (isFullscreen()) JetStreamAnimator.reset(view);
            else JetStreamAnimator.animateFocus(view, hasFocus, JetStreamAnimator.FOCUS_SCALE_VIDEO, 10);
        });
        mBinding.detail.setListener(new JetStreamVodDetailView.Listener() {
            @Override
            public void onWatch() {
                onVideo();
            }

            @Override
            public void onSummary() {
                onContent();
            }

            @Override
            public void onKeep() {
                VideoActivity.this.onKeep();
            }

            @Override
            public void onChange() {
                VideoActivity.this.onChange();
            }

            @Override
            public void onFocusVideo() {
                requestFocus(mBinding.video, null);
            }

            @Override
            public void onFocusList() {
                focusFirstMediaList();
            }
        });
        mBinding.control.action.text.setOnClickListener(this::onTrack);
        mBinding.control.action.audio.setOnClickListener(this::onTrack);
        mBinding.control.action.video.setOnClickListener(this::onTrack);
        mBinding.control.action.aiSubtitle.setOnClickListener(view -> AiSubtitlePlaybackUi.toggle(this, mBinding.control.action.aiSubtitle, mBinding.control.action.aiLanguage));
        mBinding.control.action.aiLanguage.setOnClickListener(view -> AiSubtitlePlaybackUi.chooseLanguage(this, mBinding.control.action.aiSubtitle, mBinding.control.action.aiLanguage));
        mBinding.control.action.speed.setUpListener(this::onSpeedAdd);
        mBinding.control.action.speed.setDownListener(this::onSpeedSub);
        mBinding.control.action.ending.setUpListener(this::onEndingAdd);
        mBinding.control.action.ending.setDownListener(this::onEndingSub);
        mBinding.control.action.opening.setUpListener(this::onOpeningAdd);
        mBinding.control.action.opening.setDownListener(this::onOpeningSub);
        mBinding.control.action.text.setUpListener(this::onSubtitleClick);
        mBinding.control.action.text.setDownListener(this::onSubtitleClick);
        mBinding.control.action.next.setOnClickListener(view -> checkNext());
        mBinding.control.action.prev.setOnClickListener(view -> checkPrev());
        mBinding.control.action.scale.setOnClickListener(view -> onScale());
        mBinding.control.action.speed.setOnClickListener(view -> onSpeed());
        mBinding.control.action.reset.setOnClickListener(view -> onReset());
        mBinding.control.action.replay.setOnClickListener(view -> onReplay());
        mBinding.control.action.parse.setOnClickListener(view -> onParse());
        mBinding.control.action.player.setOnClickListener(view -> onChoose());
        mBinding.control.action.decode.setOnClickListener(view -> onDecode());
        mBinding.control.action.ending.setOnClickListener(view -> onEnding());
        mBinding.control.action.repeat.setOnClickListener(view -> onRepeat());
        mBinding.control.action.change2.setOnClickListener(view -> onChange());
        mBinding.control.action.danmaku.setOnClickListener(view -> onDanmaku());
        mBinding.control.action.edition.setOnClickListener(view -> onEdition());
        mBinding.control.action.chapter.setOnClickListener(view -> onChapter());
        mBinding.control.action.opening.setOnClickListener(view -> onOpening());
        mBinding.control.action.ending.setOnLongClickListener(view -> onEndingReset());
        mBinding.control.action.opening.setOnLongClickListener(view -> onOpeningReset());
        mBinding.video.setOnTouchListener((view, event) -> {
            com.fongmi.android.tv.ui.custom.JetStreamTouch.focusDirect(view, event);
            return mKeyDown.onTouchEvent(event);
        });
    }

    private void setRecyclerView() {
        mBinding.flag.setOnChipClickListener(pos -> {
            if (pos >= 0 && pos < mFlagItems.size()) mVod.selectFlag(mFlagItems.get(pos));
        });
        mBinding.episode.setOnChipClickListener(pos -> {
            if (pos >= 0 && pos < mEpisodeItems.size()) {
                Episode item = mEpisodeItems.get(pos);
                if (shouldEnterFullscreen(item)) return;
                mVod.selectEpisode(item);
            }
        });
        mBinding.quality.setOnChipClickListener(pos -> {
            if (mQualityResult != null && pos >= 0 && pos < mQualityResult.getUrl().getValues().size()) {
                mQualityResult.getUrl().set(pos);
                mVod.selectQuality(mQualityResult);
            }
        });
        mBinding.array.setOnChipClickListener(pos -> {
            if (pos < 0 || pos >= mArrayItems.size()) return;
            String text = mArrayItems.get(pos);
            if (text.equals(getString(R.string.play_reverse))) onRevSort();
            else if (text.equals(getString(R.string.play_forward)) || text.equals(getString(R.string.play_backward))) {
                mVod.setRevPlay(!mHistory.isRevPlay());
                mHistory.setRevPlay(!mHistory.isRevPlay());
                Notify.show(mHistory.getRevPlayHint());
                setArrayAdapter(mEpisodeItems.size());
            } else if (mEpisodeItems.size() > 20) {
                int target = (pos - 2) * 20;
                if (target < mEpisodeItems.size()) mBinding.episode.setFocusedPosition(target);
            }
        });
        mBinding.part.setOnChipClickListener(pos -> {
            if (pos >= 0 && pos < mPartItems.size()) mVod.search(mPartItems.get(pos), false);
        });
        mBinding.quick.setOnChipClickListener(pos -> {
            if (pos >= 0 && pos < mQuickItems.size()) mVod.selectSource(mQuickItems.get(pos));
        });
    }

    private void clearDetailState() {
        mContentRating = "";
        mRatingRequest++;
        MediaRatingHelper.cancel();
        mDetailTitle = getName();
        mDetailTmdbRating = "";
        mDetailDoubanRating = "";
        mDetailSite = "";
        mDetailYear = "";
        mDetailArea = "";
        mDetailType = "";
        mDetailDirector = "";
        mDetailActor = "";
        mDetailRemark = "";
        mDetailContent = "";
        mTmdbLogoUrl = "";
        updateDetailView();
    }

    private void updateDetailView() {
        if (mBinding == null) return;
        mBinding.detail.setTitle(getVodName());
        mBinding.detail.setLogoUrl(mTmdbLogoUrl);
        mBinding.detail.setMetadata(mDetailTmdbRating, mDetailDoubanRating, mDetailSite, mDetailYear, mDetailArea, mDetailType, mDetailDirector, mDetailActor, mDetailRemark);
        mBinding.detail.setActions(!TextUtils.isEmpty(mDetailContent), Keep.find(getHistoryKey()) != null);
    }

    private void focusFirstMediaList() {
        for (int id : Arrays.asList(R.id.episode, R.id.array, R.id.flag, R.id.quality, R.id.part, R.id.quick)) {
            View view = findViewById(id);
            if (canRequestFocus(view)) {
                requestFocus(view, mBinding.video);
                return;
            }
        }
        requestFocus(mBinding.video, null);
    }

    private void setVideoView() {
        setSeekNextFocusDown(R.id.jetstream);
        setActionFocusBoundary(mBinding.control.action.getRoot());
        mBinding.control.action.player.setText(PlaybackAction.getEngineText(null));
        mBinding.control.action.danmaku.setVisibility(DanmakuSetting.isLoad() ? View.VISIBLE : View.GONE);
        setJetStreamControl();
        applyWindowVideoStyle();
    }

    private void setPlaybackMode() {
        PlaybackAction.setPlaybackMode(player(), mBinding.control.action.player, mBinding.control.action.decode);
        syncJetStreamControl();
    }

    private void setJetStreamControl() {
        mBinding.control.jetstream.setListener(new JetStreamVodControlView.Listener() {
            @Override
            public void onPlayPause() {
                onJetStreamPlayPause();
            }

            @Override
            public void onPrevious() {
                checkPrev();
            }

            @Override
            public void onNext() {
                checkNext();
            }

            @Override
            public void onRepeat() {
                VideoActivity.this.onRepeat();
            }

            @Override
            public void onCommand(@NonNull String key) {
                onJetStreamCommand(key);
            }

            @Override
            public void onCommandLongClick(@NonNull String key) {
                onJetStreamCommandLongClick(key);
            }

            @Override
            public void onSeekTo(long positionMs) {
                cancelPendingSeek();
                if (isNativePlaybackCurrent() && controller() != null) controller().seekTo(positionMs);
            }

            @Override
            public void onShowControls() {
                setR1Callback();
            }
        });
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(VideoViewModel.class);
        observeForever(mViewModel.getResult(), mObserveDetail);
        observeForever(mViewModel.getPlayer(), mObservePlayer);
        observeForever(mViewModel.getSearch(), mObserveSearch);
        mVod = mViewModel.createPlaybackController(this);
    }

    private void onDetailObserved(Result result) {
        if (result == null || !canApplyPlaybackResult()) return;
        mVod.onDetailResult(result);
    }

    private void onPlayerObserved(Result result) {
        if (result == null || !canApplyPlaybackResult()) return;
        mVod.onPlayerResult(result);
    }

    private void onSearchObserved(Result result) {
        if (result == null || !canApplyPlaybackResult()) return;
        mVod.onSearchResult(result);
    }

    @Override
    public String getVodKey() {
        return getKey();
    }

    @Override
    public String getVodId() {
        return getId();
    }

    @Override
    public String getVodName() {
        String name = Objects.toString(mDetailTitle, "");
        return name.isEmpty() ? getName() : name;
    }

    @Override
    public String getVodPic() {
        return getPic();
    }

    @Override
    public String getVodMark() {
        return getMark();
    }

    @Override
    public boolean isSiteChangeable() {
        return getSite().isChangeable();
    }

    @Override
    public boolean isHostFinishing() {
        return isFinishing() || isDestroyed();
    }

    @Override
    public boolean isPlayerEmpty() {
        return player().isEmpty();
    }

    @Override
    public boolean isFullscreenForPlayback() {
        return isFullscreen();
    }

    @Override
    public long getPlayerPosition() {
        return player().getPosition();
    }

    @Override
    public boolean isRepeatOne() {
        return isNativePlaybackCurrent() && player().isRepeatOne();
    }

    @Override
    public void usePushId(String id) {
        getIntent().putExtra("key", SiteApi.PUSH).putExtra("id", id);
    }

    @Override
    public void requestDetail(String key, String id) {
        mContentRating = "";
        if (mSpecs != null) mSpecs.dismiss();
        beginPlaybackRequest();
        String detail = getIntent().getStringExtra("sourceDetail");
        getIntent().removeExtra("sourceDetail");
        mViewModel.detailContent(key, id, key.equals(getKey()) && id.equals(getId()) ? detail : null);
    }

    @Override
    public boolean canPreloadNext() {
        return player() != null && player().canPreload();
    }

    @Override
    public boolean preloadPlayback(Result result, long position, History history, Episode episode) {
        return player() != null && player().preload(result, position,
                VodPlaybackMedia.metadata(history, episode));
    }

    @Override
    public void clearPreload() {
        if (player() != null) player().clearPreload();
    }

    @Override
    public void requestPlayer(VodPlayRequest request) {
        cancelPendingSeek();
        if (mSpecs != null) mSpecs.dismiss();
        beginPlaybackRequest();
        updatePlaybackTitle(request.getTitle());
        mViewModel.playerContent(request.getKey(), request.getFlag(), request.getId());
        mBinding.widget.title.setSelected(true);
        showProgress();
    }

    @Override
    public void requestSearch(List<Site> sites, String keyword) {
        cancelPendingSeek();
        beginPlaybackRequest();
        mQuickItems.clear();
        mBinding.quick.setItems(new ArrayList<>(), -1);
        setRowVisibility(mBinding.quick, false);
        mViewModel.searchContent(sites, keyword, true);
    }

    @Override
    public void prepareSource(Vod item) {
        cancelPendingSeek();
        if (mSpecs != null) mSpecs.dismiss();
        getIntent().putExtra("key", item.getSiteKey());
        getIntent().putExtra("pic", item.getPic());
        getIntent().putExtra("id", item.getId());
        getIntent().putExtra("playId", item.getPlayId());
        if (!TextUtils.isEmpty(item.getPlayId())) getIntent().removeExtra("mark");
        mBinding.scroll.scrollTo(0, 0);
        mClock.setCallback(null);
        mVod.stopCommunitySkip();
        updateNavigationKey();
        player().reset();
        player().stop();
    }

    @Override
    public void stopPlaybackForRefresh() {
        mBinding.widget.skipPrompt.clear();
        cancelPendingSeek();
        if (mSpecs != null) mSpecs.dismiss();
        player().stop();
        player().clear();
        mClock.setCallback(null);
        mVod.stopCommunitySkip();
    }

    @Override
    public void resetPlaybackForError(String msg) {
        mBinding.widget.skipPrompt.clear();
        if (isLibraryPlayback()) { libraryPlaybackFailed(msg); return; }
        PlaybackReset.afterError(player(), () -> mClock.setCallback(null));
        showError(msg);
    }

    @Override
    public void replay(long position) {
        player().replay(position);
    }

    @Override
    public void startPlayback(Result result, boolean useParse, long startPositionMs, History history, Episode episode) {
        cancelPendingSeek();
        if (mSpecs != null) mSpecs.begin();
        // Prepared episodes can reach playback without a requestPlayer callback.
        updatePlaybackTitle(episode.getName());
        onSpeedEnd();
        claimLocalPlayback();
        startPlayer(getHistoryKey(), result, useParse, getSite().getTimeout(), startPositionMs, VodPlaybackMedia.metadata(history, episode));
    }

    @Override
    public boolean canSkipCommunitySegment() {
        return !isRedirect() && !isScrubbing() && !isFinishing() && isPlaybackReady()
                && isOwner() && player().isPlaying() && player().canSeek();
    }

    private boolean canShowSkipPrompt() {
        return isNativePlaybackCurrent() && hasWindowFocus()
                && !isJetStreamControlVisible() && !mBinding.control.jetstream.isSeekPreviewVisible();
    }

    @Override
    public void showSkipPrompt(SkipSegment.Type type) {
        if (canShowSkipPrompt()) mBinding.widget.skipPrompt.showPrompt(type);
        else hideSkipPrompt();
    }

    @Override
    public void hideSkipPrompt() {
        mBinding.widget.skipPrompt.hidePrompt();
    }

    @Override
    public void showSkipped(SkipSegment.Type type) {
        if (canShowSkipPrompt()) mBinding.widget.skipPrompt.showSkipped(type);
        else hideSkipPrompt();
    }

    @Override
    public void skipCommunitySegment(long positionMs) {
        if (canSkipCommunitySegment()) controller().seekTo(positionMs);
    }

    @Override
    public void loadDanmaku(Result result, History history, Episode episode) {
        VodPlaybackMedia.searchDanmaku(result, history, episode, () -> isNativePlaybackCurrent() && mVod.isCurrentResult(result), player()::setDanmaku, player()::addDanmaku);
    }

    @Override
    public void renderDetail(Vod item, History history) {
        if (isLibraryPlayback()) {
            history.setMediaRef(getIntent().getStringExtra("mediaRef"));
            history.setMediaSeason(getIntent().hasExtra("mediaSeason") ? getIntent().getIntExtra("mediaSeason", 1) : null);
            history.setMediaEpisode(getIntent().hasExtra("mediaEpisode") ? getIntent().getIntExtra("mediaEpisode", 1) : null);
            history.setVodFlag(getIntent().getStringExtra("libraryFlag"));
            history.setEpisodeUrl(getIntent().getStringExtra("playId"));
            history.setVodRemarks(getIntent().getStringExtra("libraryEpisodeName"));
            String saved = getIntent().getStringExtra("libraryProgress");
            if (saved != null) {
                History incoming = History.objectFrom(saved);
                history.setPosition(incoming.getPosition()); history.setDuration(incoming.getDuration());
            } else { history.setPosition(C.TIME_UNSET); history.setDuration(C.TIME_UNSET); }
        }
        mContentRating = item.getContentRating();
        if (mSpecs != null) mSpecs.onMetadataChanged();
        mHistory = history;
        mBinding.progressLayout.showContent();
        updateFullscreenViews();
        showTitleText(item.getName());
        restoreWindowVideoFocus();
        App.removeCallbacks(mR4);
        setArtwork(item.getPic());
        fetchTmdbLogo(item);
        fetchRatings(item);
        checkKeepImg();
        setText(item);
        updateKeep();
    }

    @Override
    public void renderEmptyDetail() {
        showEmpty();
    }

    @Override
    public void renderFallbackName(String name) {
        if (isLibraryPlayback()) { libraryPlaybackFailed(null); return; }
        showTitleText(name);
    }

    @Override
    public void renderFlags(List<Flag> items) {
        mFlagItems = items;
        setRowVisibility(mBinding.flag, !items.isEmpty());
        List<String> texts = new ArrayList<>();
        int selected = -1;
        for (int i = 0; i < items.size(); i++) {
            texts.add(items.get(i).getShow());
            if (items.get(i).isSelected()) selected = i;
        }
        mBinding.flag.setItems(texts, selected);
        mFlagSelectedPos = selected;
        syncJetStreamCommands();
    }

    @Override
    public void renderEpisodes(List<Episode> items) {
        setEpisodeAdapter(items);
    }

    @Override
    public void renderFlagSelection(Flag item) {
        int pos = mFlagItems.indexOf(item);
        mFlagSelectedPos = pos;
        mBinding.flag.setSelectedPosition(pos);
        syncJetStreamCommands();
    }

    @Override
    public void renderEpisodeSelection(Episode item) {
        int pos = findEpisodePosition(item);
        mEpisodeSelectedPos = pos;
        mBinding.episode.setSelectedPosition(pos);
        if (isLibraryPlayback() && mHistory != null && getIntent().hasExtra("mediaEpisode") && !item.isGeneratedLabel() && item.getNumber() > 0) {
            mHistory.setMediaEpisode(item.getNumber());
            if (item.getLabel().season() != null) mHistory.setMediaSeason(item.getLabel().season());
        }
        syncJetStreamCommands();
    }

    @Override
    public void renderReverseEpisodes(List<Episode> items, boolean scroll) {
        setEpisodeAdapter(items);
        if (scroll) mBinding.episode.setSelectedPosition(findEpisodeSelectedPosition());
    }

    @Override
    public void renderQuality(Result result, boolean visible) {
        mQualityResult = result;
        List<String> texts = new ArrayList<>();
        int selected = result.getUrl().getPosition();
        for (int i = 0; i < result.getUrl().getValues().size(); i++) {
            texts.add(result.getUrl().n(i));
        }
        mBinding.quality.setItems(texts, selected);
        setQualityVisible(visible);
    }

    @Override
    public void renderQualityVisible(boolean visible) {
        setQualityVisible(visible);
    }

    @Override
    public void renderSources(List<Vod> items) {
        mQuickItems = items;
        List<String> texts = new ArrayList<>();
        for (Vod item : items) texts.add(item.getSourceCount() > 1 ? item.getName() + " (" + item.getSourceCount() + ")" : item.getName());
        mBinding.quick.setItems(texts, -1);
        setRowVisibility(mBinding.quick, !items.isEmpty());
    }

    @Override
    public void renderHistory(History history) {
        onSpeedEnd();
        mHistory = history;
        mBinding.control.action.opening.setText(history.getOpening() <= 0 ? getString(R.string.play_op) : Util.timeMs(history.getOpening()));
        mBinding.control.action.ending.setText(history.getEnding() <= 0 ? getString(R.string.play_ed) : Util.timeMs(history.getEnding()));
        PlaybackAction.setSpeed(player(), mBinding.control.action.speed, history.getSpeed());
        setScale(getScale());
        setPartAdapter();
        syncJetStreamControl();
    }

    @Override
    public void renderUseParse(boolean useParse) {
        setUseParse(useParse);
        boolean restoreFocus = hasFocus(mBinding.control.action.parse);
        mBinding.control.action.parse.setVisibility(isUseParse() ? View.VISIBLE : View.GONE);
        restoreControlFocusIfHidden(restoreFocus, mBinding.control.action.parse);
        syncJetStreamControl();
    }

    @Override
    public void renderArtwork(String url) {
        setArtwork(url);
    }

    @Override
    public void renderDescription(String desc) {
        mDetailContent = desc;
        updateDetailView();
    }

    @Override
    public void onDetailFallbackScheduled() {
        App.post(mR4, 10000);
    }

    @Override
    public void onDetailFallbackCancelled() {
        App.removeCallbacks(mR4);
    }

    @Override
    public void onSearchStarted(String keyword) {
        mBinding.part.setTag(keyword);
    }

    @Override
    public void onSearchResult() {
        App.removeCallbacks(mR4);
    }

    @Override
    public void showDetailMessage(String msg) {
        Notify.show(msg);
    }

    @Override
    public void showSwitchLine(Flag flag) {
        Notify.show(getString(R.string.play_switch_flag, flag.getFlag()));
    }

    @Override
    public void showSwitchSource(Vod item) {
        Notify.show(getString(R.string.play_switch_site, item.getSiteName()));
    }

    @Override
    public void showEpisodeReady(Episode item) {
        Notify.show(getString(R.string.play_ready, item.getName()));
    }

    @Override
    public void showNoNext(boolean reversed) {
        Notify.show(reversed ? R.string.error_play_prev : R.string.error_play_next);
    }

    @Override
    public void showNoPrev(boolean reversed) {
        Notify.show(reversed ? R.string.error_play_next : R.string.error_play_prev);
    }

    @Override
    public void finishVod() {
        finish();
    }

    private void checkCast() {
        if ((isCast() || isLibraryPlayback()) && !isFullscreen()) enterFullscreen();
        else mBinding.progressLayout.showProgress();
    }

    private void checkId() {
        mVod.checkId();
    }

    private void showEmpty() {
        mBinding.progressLayout.showEmpty();
    }

    private void setText(Vod item) {
        mDetailContent = TextFilter.detail(item.getContent());
        mDetailYear = buildDetailText(mDetailYear, R.string.detail_year, item.getYear());
        mDetailArea = buildDetailText(mDetailArea, R.string.detail_area, item.getArea());
        mDetailType = buildDetailText(mDetailType, R.string.detail_type, item.getTypeName());
        mDetailSite = buildDetailText(mDetailSite, R.string.detail_site, getSite().getName());
        mDetailDirector = buildDetailText(mDetailDirector, R.string.detail_director, item.getDirector());
        mDetailActor = buildDetailText(mDetailActor, R.string.detail_actor, item.getActor());
        mDetailRemark = buildDetailText(mDetailRemark, 0, item.getRemarks());
        updateDetailView();
    }

    private CharSequence buildDetailText(CharSequence current, int resId, String text) {
        boolean sourceEmpty = TextUtils.isEmpty(text);
        text = TextFilter.detail(text);
        if (sourceEmpty && !TextUtils.isEmpty(current)) return current;
        if (TextUtils.isEmpty(text)) return "";
        return Sniffer.buildClickable(resId > 0 ? getString(resId, text) : text, this::clickableSpan);
    }

    private ClickableSpan clickableSpan(Result result) {
        return new ClickableSpan() {
            @Override
            public void onClick(@NonNull View view) {
                VodActivity.start(getActivity(), getKey(), result);
                setRedirect(true);
            }
        };
    }

    private void setEpisodeAdapter(List<Episode> items) {
        mEpisodeItems = items;
        setRowVisibility(mBinding.episode, !items.isEmpty());
        List<String> texts = new ArrayList<>();
        int selected = -1;
        for (int i = 0; i < items.size(); i++) {
            Episode ep = items.get(i);
            texts.add(ep.getDesc().concat(ep.getName()));
            if (ep.isSelected()) selected = i;
        }
        mBinding.episode.setItems(texts, selected);
        mEpisodeSelectedPos = selected;
        setArrayAdapter(items.size());
        syncJetStreamCommands();
        setR2Callback();
    }

    private void setQualityVisible(boolean visible) {
        setRowVisibility(mBinding.quality, visible);
        syncJetStreamCommands();
        setR2Callback();
    }

    private void setArrayAdapter(int size) {
        List<String> items = new ArrayList<>();
        items.add(getString(R.string.play_reverse));
        items.add(getString(mHistory.getRevPlayText()));
        setRowVisibility(mBinding.array, size > 1);
        if (mHistory.isRevSort()) for (int i = size; i > 0; i -= 20) items.add(i + "-" + Math.max(i - 19, 1));
        else for (int i = 0; i < size; i += 20) items.add((i + 1) + "-" + Math.min(i + 20, size));
        mArrayItems = items;
        mBinding.array.setItems(items, -1);
    }

    private int findEpisodePosition(Episode item) {
        for (int i = 0; i < mEpisodeItems.size(); i++) {
            if (mEpisodeItems.get(i).equals(item)) return i;
        }
        return -1;
    }

    private int findEpisodeSelectedPosition() {
        for (int i = 0; i < mEpisodeItems.size(); i++) {
            if (mEpisodeItems.get(i).isSelected()) return i;
        }
        return -1;
    }

    public void onRevSort() {
        mVod.setRevSort(!mHistory.isRevSort());
        mVod.reverseEpisode(false);
    }

    private boolean shouldEnterFullscreen(Episode item) {
        boolean enter = !isFullscreen() && item.isSelected();
        if (enter) enterFullscreen();
        return enter;
    }

    private void enterFullscreen() {
        mFocus1 = getCurrentFocus();
        restoreDetailActionFocus = mBinding.detail.hasFocus();
        if (canRequestFocus(mBinding.video)) mBinding.video.requestFocus();
        JetStreamAnimator.reset(mBinding.video);
        mBinding.video.setForeground(null);
        mBinding.video.setBackgroundColor(android.graphics.Color.BLACK);
        mBinding.video.setClipToOutline(false);
        mBinding.player.setRender(getPlaybackRender());
        mBinding.video.setLayoutParams(new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        mBinding.flag.setSelectedPosition(mFlagSelectedPos);
        mKeyDown.setFull(true);
        setFullscreen(true);
        if (mSpecs != null) mSpecs.setFullscreen(true);
        updateFullscreenViews();
        mFocus2 = null;
    }

    private void exitFullscreen() {
        mBinding.video.setForeground(JetStreamVideoDecor.windowForeground(mBinding.video));
        mBinding.video.setBackgroundResource(R.drawable.shape_video_window);
        mBinding.video.setLayoutParams(mFrameParams);
        mKeyDown.setFull(false);
        setFullscreen(false);
        if (mSpecs != null) mSpecs.setFullscreen(false);
        updateFullscreenViews();
        applyWindowVideoStyle();
        if (restoreDetailActionFocus) mBinding.detail.restoreActionFocus();
        else requestFocus(getFocus1(), mBinding.video);
        restoreDetailActionFocus = false;
        mFocus2 = null;
        hideInfo();
    }

    private void applyWindowVideoStyle() {
        if (isFullscreen()) return;
        mBinding.player.setRender(PlayerSetting.RENDER_TEXTURE);
        mBinding.video.setForeground(JetStreamVideoDecor.windowForeground(mBinding.video));
        mBinding.video.setBackgroundResource(R.drawable.shape_video_window);
        mBinding.video.setClipToOutline(true);
        mBinding.video.post(() -> {
            if (isFullscreen()) return;
            mBinding.video.invalidateOutline();
            mBinding.video.postInvalidateOnAnimation();
        });
    }

    @Override
    protected int getPlaybackRender() {
        boolean mpv = service() == null ? PlayerSetting.isMpv() : player().getEngine() == PlayerSetting.ENGINE_MPV;
        return mpv ? PlayerSetting.RENDER_TEXTURE : super.getPlaybackRender();
    }

    private void restoreWindowVideoFocus() {
        mBinding.video.post(() -> {
            if (isFullscreen()) return;
            applyWindowVideoStyle();
            restoreWindowVideoVisibility();
            if (canRequestFocus(mBinding.video)) mBinding.video.requestFocus();
            mBinding.video.refreshDrawableState();
            mBinding.video.postInvalidateOnAnimation();
        });
    }

    private void restoreWindowVideoVisibility() {
        mBinding.video.setVisibility(View.VISIBLE);
        mBinding.video.setAlpha(1f);
        mBinding.video.setTranslationX(0f);
        mBinding.video.setTranslationY(0f);
    }

    private void updateFullscreenViews() {
        int visibility = isFullscreen() ? View.GONE : View.VISIBLE;
        mBinding.detail.setVisibility(visibility);
        mBinding.scroll.setVisibility(visibility);
        updateFocus();
    }

    private void onContent() {
        if (TextUtils.isEmpty(mDetailContent)) return;
        ContentDialog.create().content(mDetailContent).show(this);
    }

    private void onKeep() {
        Keep keep = Keep.find(getHistoryKey());
        Notify.show(keep != null ? R.string.keep_del : R.string.keep_add);
        if (keep != null) keep.delete();
        else createKeep();
        checkKeepImg();
    }

    private void onVideo() {
        if (!isFullscreen()) enterFullscreen();
    }

    private void onChange() {
        if (isLibraryPlayback()) {
            saveHistory(true);
            setResult(RESULT_OK, libraryResult(true));
            onPaused();
            finish();
        } else mVod.manualSwitchSource();
    }

    private void onRepeat() {
        player().setRepeatOne(!player().isRepeatOne());
        mBinding.control.action.repeat.setSelected(player().isRepeatOne());
        syncJetStreamControl();
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {
        if (mVod != null) mVod.clearPreload();
        mBinding.control.action.repeat.setSelected(player().isRepeatOne());
        syncJetStreamControl();
    }

    private void checkNext() {
        checkNext(true);
    }

    private void checkNext(boolean notify) {
        mVod.nextEpisode(notify);
    }

    private void checkPrev() {
        mVod.prevEpisode(true);
    }

    private void onNext(boolean notify) {
        mVod.nextEpisode(notify);
    }

    private void onPrev(boolean notify) {
        mVod.prevEpisode(notify);
    }

    private void onScale() {
        int index = getScale();
        String[] array = ResUtil.getStringArray(R.array.select_scale);
        setScale(index == array.length - 1 ? 0 : ++index);
    }

    private void onSpeed() {
        mVod.setSpeed(PlaybackAction.addSpeed(player(), mBinding.control.action.speed));
        syncJetStreamControl();
    }

    private void onSpeedAdd() {
        mVod.setSpeed(PlaybackAction.addSpeed(player(), mBinding.control.action.speed, 0.25f));
        syncJetStreamControl();
    }

    private void onSpeedSub() {
        mVod.setSpeed(PlaybackAction.subSpeed(player(), mBinding.control.action.speed, 0.25f));
        syncJetStreamControl();
    }

    private void onReset() {
        onRefresh();
    }

    private void onParse() {
        ParseDialog.create().show(this);
        hideControl(false);
    }

    private void onReplay() {
        mVod.replay();
    }

    private void onRefresh() {
        mVod.refresh();
    }

    private void onOpening() {
        long position = player().getPosition();
        long duration = player().getDuration();
        if (player().canSetOpening(position, duration)) setOpening(position);
    }

    private void onOpeningAdd() {
        setOpening(Math.max(0, Math.max(0, mHistory.getOpening()) + 1000));
    }

    private void onOpeningSub() {
        setOpening(Math.max(0, Math.max(0, mHistory.getOpening()) - 1000));
    }

    private boolean onOpeningReset() {
        setOpening(0);
        return true;
    }

    private void setOpening(long opening) {
        mVod.setOpening(opening);
        mBinding.control.action.opening.setText(opening <= 0 ? getString(R.string.play_op) : Util.timeMs(mHistory.getOpening()));
        syncJetStreamControl();
    }

    private void onEnding() {
        long position = player().getPosition();
        long duration = player().getDuration();
        if (player().canSetEnding(position, duration)) setEnding(duration - position);
    }

    private void onEndingAdd() {
        setEnding(Math.max(0, Math.max(0, mHistory.getEnding()) + 1000));
    }

    private void onEndingSub() {
        setEnding(Math.max(0, Math.max(0, mHistory.getEnding()) - 1000));
    }

    private boolean onEndingReset() {
        setEnding(0);
        return true;
    }

    private void setEnding(long ending) {
        mVod.setEnding(ending);
        mBinding.control.action.ending.setText(ending <= 0 ? getString(R.string.play_ed) : Util.timeMs(mHistory.getEnding()));
        syncJetStreamControl();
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
        mClock.setCallback(null);
        PlaybackAction.toggleDecode(player());
    }

    private void onTrack(View view) {
        TrackDialog.create().type(Integer.parseInt(view.getTag().toString())).player(player()).show(this);
        hideControl(false);
    }

    private void onEdition() {
        EditionDialog.create().player(player()).show(this);
        hideControl(false);
    }

    private void onChapter() {
        ChapterDialog.create().player(player()).show(this);
        hideControl(false);
    }

    private void onDanmaku() {
        DanmakuDialog.create().player(player()).show(this);
        hideControl(false);
    }

    private void onDanmakuToggle() {
        if (service() == null || !isOwner()) return;
        boolean enabled = !(DanmakuSetting.isLoad() && DanmakuSetting.isShow());
        if (enabled && !DanmakuSetting.isLoad()) DanmakuSetting.putLoad(true);
        DanmakuSetting.putShow(enabled);
        player().setDanmakuEnabled(enabled);
        if (enabled && !player().haveDanmaku()) {
            if (!player().isEmpty() && mQualityResult != null) {
                // The original result retains its sources while loading is disabled.
                List<Danmaku> items = new ArrayList<>(mQualityResult.getDanmaku());
                for (Danmaku item : items) player().addDanmaku(item);
                if (!items.isEmpty()) player().setDanmaku(items.get(0));
            }
            if (!player().haveDanmaku()) Notify.show(R.string.danmaku_no_source);
        }
    }

    private void onToggle() {
        if (isJetStreamControlVisible()) hideControl();
        else showControl(getFocus2());
    }

    private void showProgress() {
        JetStreamAnimator.show(mBinding.progress.getRoot(), 0, 0, JetStreamAnimator.FOCUS_DURATION);
        App.post(mR3, 0);
        hideCenter();
        hideError();
    }

    private void hideProgress() {
        JetStreamAnimator.hide(mBinding.progress.getRoot(), 0, 0, View.GONE, JetStreamAnimator.EXIT_DURATION);
        App.removeCallbacks(mR3);
        Traffic.reset();
    }

    private void showError(String text) {
        if (mSpecs != null) mSpecs.dismiss();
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
        if (mSpecs != null) mSpecs.dismiss();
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

    private void showControl(View view) {
        mBinding.widget.skipPrompt.clear();
        cancelPendingSeek();
        mBinding.widget.feedback.hideSeek();
        if (mSpecs != null) mSpecs.dismiss();
        hideInfo();
        mBinding.control.jetstream.setControlsVisible(true);
        syncJetStreamControl();
        setJetStreamOverlayVisible(true);
        View focus = getJetStreamFocus(view);
        requestFocus(focus, mBinding.control.jetstream);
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
        if (shouldShowPausedInfo()) showInfo();
        else updateJetStreamVisibility();
        if (restoreVideoFocus) requestFocus(mBinding.video, null);
    }

    /**
     * The paused card belongs on screen only while playback is really stopped. A resume issued from
     * the remote reaches the service before the controller reports it, so {@code isPlaying()} is
     * still false for a moment; that window used to re-show the pause card (and its play icon)
     * after playback had already resumed.
     */
    private boolean shouldShowPausedInfo() {
        if (!isFullscreen() || service() == null || !isPaused()) return false;
        return !player().isPlaying() && !isPlaybackRequested();
    }

    private boolean isPlaybackRequested() {
        return controller() != null && controller().getPlayWhenReady();
    }

    /** Whether the card currently on screen is the paused card rather than a seek indicator. */
    private boolean isPausedInfoVisible() {
        return isJetStreamInfoVisible() && !mBinding.control.jetstream.isSeekPreviewVisible();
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

    private void setRowVisibility(View row, boolean visible) {
        if (!visible && row.hasFocus()) requestFocus(mBinding.video, null);
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (row.getParent() instanceof JetStreamPlaybackSectionLayout) {
            ((View) row.getParent()).setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        updateFocus();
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
        requestFocus(mBinding.control.jetstream, mBinding.video);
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

    private View getJetStreamFocus(View view) {
        if (!canRequestFocus(view) || view == mBinding.video || isLegacyControlAction(view)) return mBinding.control.jetstream;
        return view;
    }

    private void requestFocus(View target, View fallback) {
        if (target == null) return;
        target.post(() -> {
            if (canRequestFocus(target) && target.requestFocus()) return;
            if (fallback == null || fallback == target) return;
            if (canRequestFocus(fallback)) fallback.requestFocus();
        });
    }

    private boolean canRequestFocus(View view) {
        return view != null && view.isShown() && view.isEnabled();
    }

    private boolean isLegacyControlAction(View view) {
        return view == mBinding.control.action.opening || view == mBinding.control.action.ending || view == mBinding.control.action.next || view == mBinding.control.action.prev;
    }

    private void onJetStreamPlayPause() {
        if (service() == null || controller() == null) return;
        if (player().isEmpty()) onRefresh();
        else if (isPlaybackRequested()) onPaused();
        else onPlay();
        syncJetStreamControl();
    }

    private void onJetStreamCommand(String key) {
        switch (key) {
            case "episodes", "line", "quality", "parse", "subtitle", "text", "audio", "video", "danmaku", "edition", "chapter", "syncplay" -> playbackPanelCommand = key;
        }
        switch (key) {
            case "episodes" -> showEpisodeSelection();
            case "line" -> showLineSelection();
            case "quality" -> showQualitySelection();
            case "timeshift_live" -> returnToLive();
            case "prev" -> checkPrev();
            case "next" -> checkNext();
            case "change" -> onChange();
            case "parse" -> onParse();
            case "replay" -> onReplay();
            case "reset" -> onReset();
            case "subtitle" -> onSubtitleClick();
            case "text" -> onTrack(mBinding.control.action.text);
            case "audio" -> onTrack(mBinding.control.action.audio);
            case "video" -> onTrack(mBinding.control.action.video);
            case "danmaku" -> onDanmaku();
            case "danmaku_toggle" -> onDanmakuToggle();
            case "speed" -> onSpeed();
            case "scale" -> onScale();
            case "player" -> onChoose();
            case "decode" -> onDecode();
            case "opening" -> onOpening();
            case "ending" -> onEnding();
            case "edition" -> onEdition();
            case "chapter" -> onChapter();
            case "syncplay_toggle" -> {
                AlertDialog dialog = SyncplayControls.toggle(this);
                if (dialog != null) {
                    playbackPanelCommand = key;
                    com.fongmi.android.tv.ui.custom.JetStreamDialogDecor.tintButtons(dialog);
                }
            }
            case "syncplay" -> com.fongmi.android.tv.ui.custom.JetStreamDialogDecor.tintButtons(
                    com.fongmi.android.tv.ui.dialog.SyncplayDialog.show(this));
        }
        syncJetStreamControl();
    }

    private void showEpisodeSelection() {
        if (mEpisodeItems.size() < 2 || mVod == null) return;
        List<Episode> choices = List.copyOf(mEpisodeItems);
        String source = getHistoryKey();
        String flag = mHistory == null ? "" : mHistory.getVodFlag();
        VodSelectionDialog.show(this, getString(R.string.vod_control_episodes), choices.size(),
                Math.max(0, findEpisodeSelectedPosition()), position -> choices.get(position).getName(), position -> {
                    Episode episode = choices.get(position);
                    if (!source.equals(getHistoryKey()) || mHistory == null || !flag.equals(mHistory.getVodFlag()) || !mEpisodeItems.contains(episode)) return;
                    if (!episode.isSelected()) {
                        cancelPendingSeek();
                        mVod.selectEpisode(episode);
                    }
                });
        hideControl(false);
    }

    private void showLineSelection() {
        if (mFlagItems.size() < 2 || mVod == null) return;
        List<Flag> choices = List.copyOf(mFlagItems);
        String source = getHistoryKey();
        VodSelectionDialog.show(this, getString(R.string.vod_control_line), choices.size(),
                Math.max(0, mFlagSelectedPos), position -> choices.get(position).getShow(), position -> {
                    if (!source.equals(getHistoryKey()) || !mFlagItems.contains(choices.get(position))) return;
                    cancelPendingSeek();
                    mVod.selectFlag(choices.get(position));
                });
        hideControl(false);
    }

    private void showQualitySelection() {
        Result result = mQualityResult;
        if (result == null || result.getUrl().getValues().size() < 2 || mVod == null) return;
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < result.getUrl().getValues().size(); i++) labels.add(result.getUrl().n(i));
        VodSelectionDialog.show(this, getString(R.string.vod_control_quality), labels, result.getUrl().getPosition(), position -> {
            if (mQualityResult != result) return;
            cancelPendingSeek();
            result.getUrl().set(position);
            mVod.selectQuality(result);
        });
        hideControl(false);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && playbackPanelCommand != null) {
            App.removeCallbacks(restorePlaybackPanel);
            App.post(restorePlaybackPanel);
        }
    }

    @Override
    public void onPlaybackPanelClosed() {
        App.removeCallbacks(restorePlaybackPanel);
        App.post(restorePlaybackPanel);
    }

    private void restorePlaybackPanelFocus() {
        if (playbackPanelCommand == null || isFinishing() || isDestroyed() || !hasWindowFocus()) return;
        for (androidx.fragment.app.Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof androidx.fragment.app.DialogFragment dialog
                    && dialog.getDialog() != null && dialog.getDialog().isShowing()) return;
        }
        String key = playbackPanelCommand;
        playbackPanelCommand = null;
        showControl(mBinding.control.jetstream);
        if ("episodes".equals(key)) mBinding.control.jetstream.restoreEpisodeSelectionFocus();
        else mBinding.control.jetstream.showGroup(mBinding.control.jetstream.groupForCommand(key), key);
    }

    private void onJetStreamCommandLongClick(String key) {
        switch (key) {
            case "opening" -> onOpeningReset();
            case "ending" -> onEndingReset();
        }
        syncJetStreamControl();
    }

    @Override
    protected void onTimeshiftChanged() {
        super.onTimeshiftChanged();
        if (mBinding != null) mBinding.control.jetstream.setTimeshiftEnabled(isTimeshiftPlayback());
    }

    private void syncJetStreamControl() {
        if (mBinding == null) return;
        boolean owner = service() != null && isOwner();
        boolean playing = owner && player().isPlaying();
        boolean repeating = owner && player().isRepeatOne();
        boolean danmakuEnabled = DanmakuSetting.isLoad() && DanmakuSetting.isShow();
        if (owner) player().setDanmakuEnabled(danmakuEnabled);
        mBinding.control.jetstream.setPlayer(controller());
        mBinding.control.jetstream.setSpectrumSource(owner ? player().getSpectrumSource() : null);
        mBinding.control.jetstream.setTimeshiftEnabled(isTimeshiftPlayback());
        syncJetStreamTitle();
        mBinding.control.jetstream.setPlaybackState(playing, repeating);
        mBinding.control.jetstream.setTransportActions(mEpisodeItems.size() > 1, mEpisodeItems.size() > 1, true);
        mBinding.control.jetstream.setDanmakuToggle(owner, danmakuEnabled);
        mBinding.control.jetstream.setTopActions(true, true, true);
        syncJetStreamCommands();
        updateActionFocusBoundary(mBinding.control.action.getRoot());
    }

    private void syncJetStreamCommands() {
        if (mBinding == null) return;
        mBinding.control.jetstream.setEpisodeSelectionVisible(mEpisodeItems.size() > 1);
        setJetStreamCommand("episodes", getString(R.string.vod_control_episodes), mEpisodeItems.size() > 1, false);
        setJetStreamCommand("line", getString(R.string.vod_control_line), mFlagItems.size() > 1, false);
        setJetStreamCommand("quality", getString(R.string.vod_control_quality), mQualityResult != null
                && mBinding.quality.getVisibility() == View.VISIBLE && mQualityResult.getUrl().getValues().size() > 1, false);
        setJetStreamCommand("prev", mBinding.control.action.prev, mEpisodeItems.size() > 1);
        setJetStreamCommand("next", mBinding.control.action.next, mEpisodeItems.size() > 1);
        setJetStreamCommand("change", mBinding.control.action.change2, true);
        setJetStreamCommand("parse", mBinding.control.action.parse, isVisible(mBinding.control.action.parse));
        setJetStreamCommand("replay", mBinding.control.action.replay, true);
        setJetStreamCommand("reset", mBinding.control.action.reset, true);
        setJetStreamCommand("subtitle", getString(R.string.play_subtitle), true, false);
        setJetStreamCommand("text", mBinding.control.action.text, isVisible(mBinding.control.action.text));
        setJetStreamCommand("audio", mBinding.control.action.audio, isVisible(mBinding.control.action.audio));
        setJetStreamCommand("video", mBinding.control.action.video, isVisible(mBinding.control.action.video));
        setJetStreamCommand("danmaku", mBinding.control.action.danmaku, DanmakuSetting.isLoad());
        setJetStreamCommand("speed", mBinding.control.action.speed, true);
        setJetStreamCommand("scale", mBinding.control.action.scale, true);
        setJetStreamCommand("player", mBinding.control.action.player, true);
        mBinding.control.jetstream.updatePlayerEngine(getPlaybackEngine());
        setJetStreamCommand("decode", mBinding.control.action.decode, isVisible(mBinding.control.action.decode));
        setJetStreamCommand("opening", mBinding.control.action.opening, true);
        setJetStreamCommand("ending", mBinding.control.action.ending, true);
        setJetStreamCommand("edition", mBinding.control.action.edition, isVisible(mBinding.control.action.edition));
        setJetStreamCommand("chapter", mBinding.control.action.chapter, isVisible(mBinding.control.action.chapter));
        syncJetStreamSyncplay(SyncplaySession.get().status());
    }

    private void syncJetStreamSyncplay(SyncplaySession.Status status) {
        if (mBinding == null) return;
        setJetStreamCommand("syncplay_toggle", SyncplayControls.statusText(this, status), true, SyncplayControls.enabled(status));
        setJetStreamCommand("syncplay", getString(R.string.syncplay_connection_settings), true, false);
    }

    private void setJetStreamCommand(String key, TextView view, boolean visible) {
        setJetStreamCommand(key, view.getText(), visible, view.isSelected());
    }

    private void setJetStreamCommand(String key, CharSequence label, boolean visible, boolean selected) {
        mBinding.control.jetstream.setCommand(key, label, visible, selected);
    }

    private void updatePlaybackTitle(String episodeName) {
        String title = getVodName();
        mBinding.widget.title.setText(TextUtils.isEmpty(episodeName) ? title : getString(R.string.detail_title, title, episodeName));
        syncJetStreamTitle();
    }

    private void syncJetStreamTitle() {
        mBinding.control.jetstream.setMediaTitle(getJetStreamTitle(), getJetStreamSecondaryText(), getJetStreamTertiaryText());
    }

    private CharSequence getJetStreamTitle() {
        if (isLibraryPlayback()) {
            String title = getIntent().getStringExtra("libraryWorkName");
            return TextUtils.isEmpty(title) ? getVodName() : title;
        }
        CharSequence widgetTitle = mBinding.widget.title.getText();
        return TextUtils.isEmpty(widgetTitle) ? getVodName() : widgetTitle;
    }

    private CharSequence getJetStreamSecondaryText() {
        if (isLibraryPlayback()) {
            String episode = getEpisode().getName();
            if (episode.isEmpty() && mHistory != null) episode = mHistory.getVodRemarks();
            if (episode.isEmpty()) episode = Objects.toString(getIntent().getStringExtra("libraryEpisodeName"), "");
            Integer number = mHistory == null ? null : mHistory.getMediaEpisode();
            // Only normalize an exact, already-confirmed number. File/version labels remain intact.
            if (number != null && (episode.isEmpty() || episode.equals(number.toString()))) return getString(R.string.library_episode, number);
            return episode;
        }
        if (!TextUtils.isEmpty(mDetailRemark)) return mDetailRemark;
        return TextUtils.isEmpty(mDetailYear) ? mDetailSite : mDetailYear;
    }

    private CharSequence getJetStreamTertiaryText() {
        if (isLibraryPlayback()) {
            String site = getSite().getName();
            String line = mFlagSelectedPos >= 0 && mFlagSelectedPos < mFlagItems.size() ? mFlagItems.get(mFlagSelectedPos).getShow()
                    : mHistory == null ? "" : mHistory.getVodFlag();
            if (line.isEmpty() || line.equals(site)) return site;
            return site.isEmpty() ? line : site + " · " + line;
        }
        return TextUtils.isEmpty(mDetailDirector) ? mDetailSite : mDetailDirector;
    }

    private void hideCenter() {
        mBinding.widget.action.setImageResource(R.drawable.ic_widget_play);
        hideInfo();
    }

    private void setTraffic() {
        Traffic.setSpeed(mBinding.progress.traffic);
        App.post(mR3, 1000);
    }

    private void updatePausedJetStreamInfo() {
        if (!isFullscreen() || service() == null || isJetStreamControlVisible()) return;
        if (player().isPlaying() || isPlaybackRequested()) {
            // Hiding used to depend on a single edge-triggered callback. Any missed or late hide
            // left the pause icon over the resumed video, so converge on the real state instead.
            if (isPausedInfoVisible()) hideInfo();
            return;
        }
        if (!player().isPlaying() && isPaused() && isPausedInfoVisible()) showInfo();
    }

    private void setR1Callback() {
        App.removeCallbacks(mR1);
        if (isScrubbing() || mBinding.control.jetstream.isSettingsDrawerOpen()) return;
        App.post(mR1, Constant.INTERVAL_HIDE);
    }

    @Override
    protected void onScrubbingChanged(boolean scrubbing) {
        if (scrubbing) App.removeCallbacks(mR1);
        else if (isJetStreamControlVisible()) setR1Callback();
    }

    private void setR2Callback() {
        App.post(mR2, 500);
    }

    private void updateFocus() {
        if (isFullscreen()) {
            mBinding.video.setNextFocusDownId(R.id.video);
            mBinding.detail.setNextFocusDownId(R.id.video);
            return;
        }
        List<View> rows = new ArrayList<>();
        for (int id : Arrays.asList(R.id.episode, R.id.array, R.id.flag, R.id.quality, R.id.part, R.id.quick)) {
            View row = findViewById(id);
            if (row != null && row.getVisibility() == View.VISIBLE && mBinding.scroll.getVisibility() == View.VISIBLE) rows.add(row);
        }
        int first = rows.isEmpty() ? R.id.video : rows.get(0).getId();
        mBinding.video.setNextFocusDownId(first);
        mBinding.detail.setNextFocusDownId(first);
        for (int i = 0; i < rows.size(); i++) {
            View row = rows.get(i);
            int up = i == 0 ? R.id.video : rows.get(i - 1).getId();
            int down = i == rows.size() - 1 ? row.getId() : rows.get(i + 1).getId();
            row.setNextFocusLeftId(row.getId());
            row.setNextFocusRightId(row.getId());
            row.setNextFocusUpId(up);
            row.setNextFocusDownId(down);
        }
    }

    private void showTitleText(String name) {
        mTmdbLogoRequest = null;
        mTmdbLogoUrl = "";
        mDetailTitle = name;
        updateDetailView();
    }

    private void fetchTmdbLogo(Vod item) {
        String apiKey = BuildConfig.TMDB_API_KEY;
        String title = item.getName();
        if (TextUtils.isEmpty(title)) return;
        String request = title + "\n" + item.getYear() + "\n" + item.getTypeName();
        mTmdbLogoRequest = request;
        TmdbLogoHelper.findLogo(apiKey, title, item.getYear(), item.getTypeName(), BuildConfig.TMDB_LOGO_SIZE, new TmdbLogoHelper.LogoCallback() {
            @Override
            public void onFound(@NonNull String logoUrl) {
                loadTmdbLogo(request, title, logoUrl);
            }

            @Override
            public void onNotFound() {
                if (isTmdbLogoRequestActive(request)) showTitleText(title);
            }

            @Override
            public void onError(@NonNull Exception error) {
                if (isTmdbLogoRequestActive(request)) showTitleText(title);
            }
        });
    }

    private void loadTmdbLogo(String request, String title, String logoUrl) {
        if (!isTmdbLogoRequestActive(request)) return;
        mDetailTitle = title;
        mTmdbLogoUrl = logoUrl;
        updateDetailView();
    }

    private boolean isTmdbLogoRequestActive(String request) {
        return !isHostFinishing() && TextUtils.equals(request, mTmdbLogoRequest);
    }

    private void fetchRatings(Vod item) {
        String title = item.getName();
        mRatingRequest++;
        MediaRatingHelper.cancel();
        mDetailTmdbRating = "";
        mDetailDoubanRating = "";
        updateDetailView();
        if (TextUtils.isEmpty(title)) return;
        int request = mRatingRequest;
        MediaRatingHelper.findTmdbRating(BuildConfig.TMDB_API_KEY, title, item.getYear(), item.getTypeName(), new MediaRatingHelper.RatingCallback() {
            @Override
            public void onFound(@NonNull MediaRatingHelper.Rating rating) {
                if (!isRatingRequestActive(request)) return;
                mDetailTmdbRating = getString(R.string.detail_rating_tmdb, rating.getText());
                updateDetailView();
            }

            @Override
            public void onNotFound() {
            }

            @Override
            public void onError(@NonNull Exception error) {
            }
        });
        MediaRatingHelper.findDoubanRating(title, item.getYear(), item.getTypeName(), new MediaRatingHelper.RatingCallback() {
            @Override
            public void onFound(@NonNull MediaRatingHelper.Rating rating) {
                if (!isRatingRequestActive(request)) return;
                mDetailDoubanRating = getString(R.string.detail_rating_douban, rating.getText());
                updateDetailView();
            }

            @Override
            public void onNotFound() {
            }

            @Override
            public void onError(@NonNull Exception error) {
            }
        });
    }

    private boolean isRatingRequestActive(int request) {
        return !isHostFinishing() && request == mRatingRequest;
    }

    private void setArtwork(String url) {
        mHistory.setVodPic(url);
        setArtwork();
    }

    private void setArtwork() {
        JetStreamAmbient.push(mHistory.getVodPic());
        ImgUtil.load(this, mHistory.getVodPic(), mArtworkTarget);
    }

    private final CustomTarget<Drawable> mArtworkTarget = new CustomTarget<>() {
        @Override
        public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
            mBinding.player.setDefaultArtwork(resource);
        }

        @Override
        public void onLoadFailed(@Nullable Drawable errorDrawable) {
            mBinding.player.setDefaultArtwork(errorDrawable);
        }

        @Override
        public void onLoadCleared(@Nullable Drawable placeholder) {
            mBinding.player.setDefaultArtwork(null);
        }
    };

    private void setPartAdapter() {
        mPartItems = PartUtil.split(mHistory.getVodName());
        mBinding.part.setItems(mPartItems, -1);
        setRowVisibility(mBinding.part, !mPartItems.isEmpty());
        setR2Callback();
    }

    private void saveHistory(boolean exit) {
        boolean owner = service() != null && isOwner();
        long position = owner ? player().getPosition() : C.TIME_UNSET;
        long duration = owner ? player().getDuration() : C.TIME_UNSET;
        if (mVod != null) mVod.saveHistory(exit, System.currentTimeMillis(), position, duration);
    }

    private void syncHistory() {
        if (mVod != null) mVod.syncHistory();
    }

    private void checkKeepImg() {
        updateDetailView();
    }

    private void createKeep() {
        Keep keep = new Keep();
        keep.setKey(getHistoryKey());
        keep.setCid(VodConfig.getCid());
        keep.setVodPic(mHistory.getVodPic());
        keep.setVodName(mHistory.getVodName());
        keep.setSiteName(getSite().getName());
        keep.setCreateTime(System.currentTimeMillis());
        keep.save();
    }

    private void updateKeep() {
        Keep keep = Keep.find(getHistoryKey());
        if (keep != null) {
            keep.setVodName(mHistory.getVodName());
            keep.setVodPic(mHistory.getVodPic());
            keep.save();
        }
    }

    private void updateVod(Vod item) {
        boolean id = !item.getId().isEmpty();
        boolean pic = !item.getPic().isEmpty();
        boolean name = !item.getName().isEmpty();
        if (id) getIntent().putExtra("id", item.getId());
        if (id) mHistory.replace(getHistoryKey());
        if (name) mHistory.setVodName(item.getName());
        if (name) showTitleText(item.getName());
        if (name) updatePlaybackTitle(getEpisode().getName());
        mVod.mergeFlags(item.getFlags());
        if (pic) setArtwork(item.getPic());
        if (name) fetchTmdbLogo(item);
        if (name) fetchRatings(item);
        if (pic || name) setMetadata();
        if (pic || name) syncHistory();
        if (pic || name) updateKeep();
        if (id) updateNavigationKey();
        if (name) setPartAdapter();
        setText(item);
    }

    private final PlaybackService.NavigationCallback mNavigationCallback = new PlaybackService.NavigationCallback() {
        @Override
        public void onNext() {
            checkNext();
        }

        @Override
        public void onPrev() {
            checkPrev();
        }

        @Override
        public void onStop() {
            finish();
        }

        @Override
        public void onReplay() {
            VideoActivity.this.onReplay();
        }
    };

    @Override
    protected String getPlaybackKey() {
        return getHistoryKey();
    }

    @Override
    protected void onPrepare() {
        setPlaybackMode();
        applyWindowVideoStyle();
    }

    @Override
    protected void onDecodeChanged() {
        setPlaybackMode();
        applyWindowVideoStyle();
    }

    @Override
    public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (isNativePlaybackCurrent() && mVod != null) mVod.onPositionDiscontinuity(oldPosition, newPosition, reason);
    }

    @Override
    protected void onTracksChanged() {
        setTrackVisible();
        if (mSpecs != null) mSpecs.onMetadataChanged();
    }

    @Override
    protected void onMediaOptionsChanged() {
        setMediaOptionVisible();
    }

    @Override
    protected void onError(String msg) {
        if (isLibraryPlayback()) { libraryPlaybackFailed(msg); return; }
        if (mSpecs != null) mSpecs.dismiss();
        mVod.playbackError(msg);
    }

    @Override
    protected void onReclaim() {
        mVod.reclaim(reclaimPositionMs());
    }

    @Override
    protected void onPlaybackOwnershipLost() {
        mBinding.widget.skipPrompt.clear();
        cancelPendingSeek();
        mClock.setCallback(null);
        if (mVod != null) mVod.stopCommunitySkip();
    }

    @Override
    protected void onPlaybackEnded() {
        mVod.playbackEnded();
    }

    @Override
    protected void onStateChanged(int state) {
        switch (state) {
            case Player.STATE_BUFFERING:
                showProgress();
                mClock.setCallback(null);
                break;
            case Player.STATE_READY:
                hideProgress();
                player().reset();
                mClock.setCallback(this);
                applyWindowVideoStyle();
                break;
            case Player.STATE_ENDED:
                if (mSpecs != null) mSpecs.dismiss();
                hideProgress();
                mClock.setCallback(null);
                break;
        }
        syncJetStreamControl();
    }

    @Override
    protected void onPlayingChanged(boolean isPlaying) {
        if (!isPlaying) hideSkipPrompt();
        if (!isPlaying) cancelPendingSeek();
        if (isPlaying) {
            hideCenter();
            if (isJetStreamControlVisible() && !mBinding.control.jetstream.isSettingsDrawerOpen()) hideControl();
            if (mSpecs != null) mSpecs.onMetadataChanged();
        } else if (isPaused() && !(mSpecs != null && mSpecs.isPending()
                && isPlaybackReady() && player().getPlayer().getPlayWhenReady())) {
            if (isFullscreen() && !isJetStreamControlVisible()) showInfo();
            else hideInfo();
        }
        syncJetStreamControl();
    }

    @Override
    protected void onSizeChanged(VideoSize size) {
        if (mSpecs != null) mSpecs.onMetadataChanged();
        mBinding.widget.size.setText(player().getSizeText());
        updatePausedJetStreamInfo();
    }

    @Override
    public void onSubtitleClick() {
        SubtitleDialog.create().view(mBinding.player.getSubtitleView()).player(player()).show(this);
        hideControl(false);
    }

    @Override
    public void onTimeChanged(long time) {
        updatePausedJetStreamInfo();
        if (!isOwner() || !player().isVod()) return;
        long position = player().getPosition();
        long duration = player().getDuration();
        if (position < 0 || duration <= 0) return;
        mVod.onTimeChanged(time, position, duration);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (isRedirect() || !isBindingOwner()) return;
        if (event.getType() == RefreshEvent.Type.DETAIL) mVod.requestDetail();
        else if (event.getType() == RefreshEvent.Type.PLAYER) mVod.refresh();
        else if (event.getType() == RefreshEvent.Type.VOD) updateVod(event.getVod());
        else if (event.getType() == RefreshEvent.Type.SUBTITLE && isNativePlaybackCurrent()) player().setSub(Sub.from(event.getPath()));
        else if (event.getType() == RefreshEvent.Type.DANMAKU && isNativePlaybackCurrent()) player().setDanmaku(Danmaku.from(event.getPath()));
    }

    @Override
    protected long startPositionMs() {
        return mVod == null ? C.TIME_UNSET : mVod.startPositionMs();
    }

    private void setTrackVisible() {
        boolean restoreFocus = hasFocus(mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video);
        PlaybackAction.setTracks(player(), mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video);
        restoreControlFocusIfHidden(restoreFocus, mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video);
        syncJetStreamControl();
    }

    private void setMediaOptionVisible() {
        boolean restoreFocus = hasFocus(mBinding.control.action.edition, mBinding.control.action.chapter);
        PlaybackAction.setMediaOptions(player(), mBinding.control.action.edition, mBinding.control.action.chapter);
        restoreControlFocusIfHidden(restoreFocus, mBinding.control.action.edition, mBinding.control.action.chapter);
        syncJetStreamControl();
    }

    private MediaMetadata buildMetadata() {
        return VodPlaybackMedia.metadata(mHistory, getEpisode());
    }

    private void setMetadata() {
        player().setMetadata(buildMetadata());
    }

    public void onItemClick(Vod item) {
        mVod.selectSource(item);
    }

    @Override
    public void onParse(Parse item) {
        mVod.selectParse(item);
    }

    private void onPaused() {
        cancelPendingSeek();
        if (!isNativePlaybackCurrent()) return;
        controller().pause();
    }

    private void onPlay() {
        if (!isNativePlaybackCurrent()) return;
        if (mHistory != null && isEnded()) controller().seekTo(mHistory.getOpening());
        if (!player().isEmpty() && isIdle()) controller().prepare();
        controller().play();
        hideCenter();
    }

    private void showMediaKeySeek(long deltaMs) {
        if (isJetStreamControlVisible() || mBinding.control.jetstream.isSeekPreviewVisible()) return;
        if (mSpecs != null) mSpecs.dismiss();
        mBinding.widget.feedback.showBriefSeek(SeekPreview.offset(player().getPosition(), player().getDuration(), deltaMs));
    }

    private boolean onSeekBack() {
        if (!isPlaybackReady()) return false;
        cancelPendingSeek();
        if (controller().isCommandAvailable(Player.COMMAND_SEEK_BACK)) showMediaKeySeek(-controller().getSeekBackIncrement());
        controller().seekBack();
        return true;
    }

    private boolean onSeekForward() {
        if (!isPlaybackReady()) return false;
        cancelPendingSeek();
        if (controller().isCommandAvailable(Player.COMMAND_SEEK_FORWARD)) showMediaKeySeek(controller().getSeekForwardIncrement());
        controller().seekForward();
        return true;
    }

    @Override
    protected boolean supportsPauseScreensaver() {
        return isFullscreen();
    }

    private boolean isFullscreen() {
        return fullscreen;
    }

    private void setFullscreen(boolean fullscreen) {
        this.fullscreen = fullscreen;
        resetPauseScreensaver();
    }

    public boolean isUseParse() {
        return useParse;
    }

    public void setUseParse(boolean useParse) {
        this.useParse = useParse;
    }

    private View getFocus1() {
        return canRequestFocus(mFocus1) ? mFocus1 : mBinding.video;
    }

    private View getFocus2() {
        return !canRequestFocus(mFocus2) || isLegacyControlAction(mFocus2) ? mBinding.control.jetstream : mFocus2;
    }

    @Override
    protected boolean dispatchPlaybackKeyEvent(KeyEvent event) {
        if (mKeyDown != null && mKeyDown.finishSpeedKey(event)) return true;
        if (mBinding.control.jetstream.consumeSeekConfirmKey(event)) return true;
        if (KeyUtil.isEnterKey(event) && mBinding.widget.skipPrompt.consumeConfirm(event,
                isFullscreen() && canShowSkipPrompt())) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            App.removeCallbacks(restorePlaybackPanel);
            playbackPanelCommand = null;
        }
        if (isFullscreen() && KeyUtil.isMenuKey(event)) onToggle();
        if (isJetStreamControlVisible()) setR1Callback();
        // 只有焦点确实在控制面板内才记忆，否则 onToggle 同帧内会把还未交接的 video 记成 mFocus2，
        // 下次弹控制条焦点落在 video 上导致方向键失效。
        if (isJetStreamControlVisible() && mBinding.control.getRoot().hasFocus()) mFocus2 = getCurrentFocus();
        if (isFullscreen() && !isJetStreamControlVisible() && mKeyDown.hasEvent(event)
                && (isPlaybackReady() || KeyUtil.isUpKey(event) || KeyUtil.isDownKey(event) || KeyUtil.isEnterKey(event))) return mKeyDown.onKeyDown(event);
        if (KeyUtil.isMediaFastForward(event)) return onSeekForward();
        if (KeyUtil.isMediaRewind(event)) return onSeekBack();
        return super.dispatchPlaybackKeyEvent(event);
    }

    @Override
    public void onSeeking(long time) {
        hideSkipPrompt();
        if (!mBinding.control.jetstream.isSeekPreviewVisible()) {
            if (mSpecs != null) mSpecs.dismiss();
            hideProgress();
            if (isJetStreamInfoVisible()) hideInfo();
        }
        mBinding.control.jetstream.showSeekPreview(mBinding.widget.feedback, player().getPosition(), player().getDuration(), time);
    }

    @Override
    public void onSeekEnd(long time) {
        if (!isNativePlaybackCurrent()) return;
        if (mVod != null) mVod.onSeek();
        mBinding.control.jetstream.finishSeekPreview();
        seekTo(time);
        mKeyDown.reset();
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
        if (mBinding != null) {
            mBinding.widget.feedback.hideSeek();
            mBinding.widget.skipPrompt.clear();
        }
        cancelPendingSeek();
    }

    @Override
    public boolean onSpeedUp() {
        if (!isPlaybackReady() || mHistory == null || !player().isPlaying()) return false;
        if (!temporarySpeed.begin(player().getSpeed())) return true;
        float speed = PlaybackAction.setSpeed(player(), mBinding.control.action.speed, PlayerSetting.getSpeed());
        mBinding.widget.feedback.showSpeed(speed);
        syncJetStreamControl();
        return true;
    }

    @Override
    public void onSpeedEnd() {
        Float previousSpeed = temporarySpeed.end();
        mBinding.widget.feedback.dismissSpeed();
        if (!isPlaybackReady() || previousSpeed == null) return;
        PlaybackAction.setSpeed(player(), mBinding.control.action.speed, previousSpeed);
        syncJetStreamControl();
    }

    @Override
    public void onKeyUp() {
        showControl(getFocus2());
    }

    @Override
    public void onKeyDown() {
        showControl(getFocus2());
    }

    @Override
    public void onKeyCenter() {
        if (!isPlaybackReady()) { showControl(getFocus2()); return; }
        if (player().isPlaying()) onPaused();
        else if (player().isEmpty()) onRefresh();
        else onPlay();
        hideControl();
    }

    @Override
    public void onSingleTap() {
        if (isFullscreen()) onToggle();
    }

    @Override
    public void onDoubleTap() {
        if (isFullscreen()) onKeyCenter();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && requestCode == 1001 && isPlaybackReady()) PlayerHelper.onExternalResult(data, service()::dispatchNext, controller()::seekTo);
    }

    @Override
    protected void onStart() {
        super.onStart();
        mBinding.control.jetstream.setPlaybackClock(mBinding.playbackClock.getRoot(), PlayerSetting.getPlaybackClockMode());
        if (mSpecs != null) mSpecs.setStarted(true);
        SyncplaySession.get().observe(mSyncplayObserver);
        AiSubtitlePlaybackUi.refresh(mBinding.control.action.aiSubtitle, mBinding.control.action.aiLanguage);
        mClock.stop().start();
    }

    @Override
    protected void onStop() {
        mBinding.widget.skipPrompt.clear();
        if (mSpecs != null) mSpecs.setStarted(false);
        if (mKeyDown != null) mKeyDown.reset();
        mBinding.control.jetstream.clearPendingSeek();
        SyncplaySession.get().removeObserver(mSyncplayObserver);
        super.onStop();
        if (PlayerSetting.isBackgroundOff()) mClock.stop();
    }

    @Override
    protected void onBackInvoked() {
        if (isFullscreen() && mBinding.widget.skipPrompt.isOffering()) {
            mVod.dismissSkipPrompt();
            return;
        }
        if (mBinding.control.jetstream.dismissPlayerEngineMenu()) return;
        if (isJetStreamControlVisible()) {
            hideControl();
        } else if (isJetStreamCenterVisible()) {
            cancelPendingSeek();
            hideCenter();
        } else if (isFullscreen()) {
            if (isLibraryPlayback()) {
                saveHistory(true);
                setResult(RESULT_OK, libraryResult(false));
                onPaused();
                finish();
            } else exitFullscreen();
        } else {
            mViewModel.stopSearch();
            if (isTaskRoot()) startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            super.onBackInvoked();
        }
    }

    @Override
    protected void onDestroy() {
        if (mSpecs != null) mSpecs.dismiss();
        SyncplaySession.get().removeObserver(mSyncplayObserver);
        com.fongmi.android.tv.syncplay.SyncplaySession.get().detach(this);
        if (mVod != null && isBindingOwner()) mVod.clearPreload();
        if (mKeyDown != null) mKeyDown.reset();
        if (mVod != null) mVod.stopCommunitySkip();
        mRatingRequest++;
        MediaRatingHelper.cancel();
        mClock.release();
        saveHistory(true);
        if (isBindingOwner()) DanmakuApi.cancel();
        RefreshEvent.keep();
        App.removeCallbacks(restorePlaybackPanel);
        App.removeCallbacks(mR1, mR2, mR3, mR4);
        super.onDestroy();
    }
}
