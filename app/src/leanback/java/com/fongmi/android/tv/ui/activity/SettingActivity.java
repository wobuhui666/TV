package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.api.DiscoverApi;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.ActivitySettingBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.impl.DanmakuListener;
import com.fongmi.android.tv.impl.LiveListener;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.impl.SpeedListener;
import com.fongmi.android.tv.impl.UaListener;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.setting.PauseScreensaver;
import com.fongmi.android.tv.setting.PlaybackClockMode;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.ThemeMode;
import com.fongmi.android.tv.setting.SourceSelectionSetting;
import com.fongmi.android.tv.setting.BrowseExperienceSettings;
import com.fongmi.android.tv.ui.rex.RexFeedLoader;
import com.fongmi.android.tv.setting.PosterSourcePrioritySetting;
import com.fongmi.android.tv.ui.dialog.PosterSourcePriorityDialog;
import com.fongmi.android.tv.utils.TmdbNetwork;
import com.fongmi.android.tv.source.SourceSelectionMode;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.JetStreamDialogDecor;
import com.fongmi.android.tv.ui.custom.JetStreamSettingView;
import com.fongmi.android.tv.ui.dialog.AppLanguageDialog;
import com.fongmi.android.tv.ai.subtitle.AiSubtitleSettingsActivity;
import com.fongmi.android.tv.ui.dialog.ConfigDialog;
import com.fongmi.android.tv.ui.dialog.CloudflarePreferredDialog;
import com.fongmi.android.tv.ui.dialog.SyncplayDialog;
import com.fongmi.android.tv.ui.dialog.WebDavSyncDialog;
import com.fongmi.android.tv.sync.WebDavSyncManager;
import com.fongmi.android.tv.sync.WebDavSyncSettings;
import com.fongmi.android.tv.syncplay.SyncplaySession;
import com.fongmi.android.tv.ui.dialog.SyncplayControls;
import com.fongmi.android.tv.ui.dialog.DohDialog;
import com.fongmi.android.tv.ui.dialog.HistoryDialog;
import com.fongmi.android.tv.ui.dialog.LiveDialog;
import com.fongmi.android.tv.ui.dialog.MpvConfDialog;
import com.fongmi.android.tv.ui.dialog.PreloadDialog;
import com.fongmi.android.tv.ui.dialog.RestoreDialog;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.ui.dialog.SpeedDialog;
import com.fongmi.android.tv.ui.dialog.UaDialog;
import com.fongmi.android.tv.ui.theme.JetStreamPalette;
import com.fongmi.android.tv.ui.theme.JetStreamWallpaper;
import com.fongmi.android.tv.ui.theme.RexTheme;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.MpvLogCollector;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TmdbEndpoint;
import com.fongmi.android.tv.utils.Task;
import com.fongmi.quickjs.utils.QuickLog;
import com.github.catvod.bean.Doh;
import com.github.catvod.net.CloudflarePreferredSettings;
import com.github.catvod.net.OkHttp;
import com.github.catvod.net.ech.EchSettings;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class SettingActivity extends BaseActivity implements ConfigListener, SiteListener, LiveListener, DohDialog.Listener, UaListener, SpeedListener, DanmakuListener, PreloadDialog.Listener, JetStreamSettingView.Listener {

    private static final String SELECTED_SECTION = "selected_section";

    private ActivitySettingBinding mBinding;
    private DecimalFormat format;
    private String[] caption;
    private String[] render;
    private String[] scale;
    private String[] engine;
    private String[] size;
    private String[] mpvAnime4K;
    private final java.util.function.Consumer<SyncplaySession.Status> mSyncplayObserver = this::refreshSyncplayRows;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingActivity.class));
    }

    private int getDohIndex() {
        return Math.max(0, VodConfig.get().getDoh().indexOf(Doh.objectFrom(Setting.getDoh())));
    }

    private String[] getDohList() {
        List<String> list = new ArrayList<>();
        for (Doh item : VodConfig.get().getDoh()) list.add(item.getName());
        return list.toArray(new String[0]);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        format = new DecimalFormat("0.#");
        initArrays();
        mBinding.settingView.setListener(this);
        if (savedInstanceState != null) {
            mBinding.settingView.showSection(savedInstanceState.getString(SELECTED_SECTION, JetStreamSettingView.SECTION_SOURCE));
        }
        refreshAll();
        mBinding.settingView.requestInitialFocus();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(SELECTED_SECTION, mBinding.settingView.getSelectedSectionKey());
    }

    private void initArrays() {
        size = ResUtil.getStringArray(R.array.select_size);
        scale = ResUtil.getStringArray(R.array.select_scale);
        engine = ResUtil.getStringArray(R.array.select_engine);
        render = ResUtil.getStringArray(R.array.select_render);
        caption = ResUtil.getStringArray(R.array.select_caption);
        mpvAnime4K = ResUtil.getStringArray(R.array.select_mpv_anime4k);
    }

    private void refreshAll() {
        refreshSourceRows();
        refreshPlaybackRows();
        refreshDecodeRows();
        refreshPreloadRows();
        refreshDanmakuRows();
        refreshAppRows();
        setCacheText();
    }

    private void refreshSourceRows() {
        setRowValue(JetStreamSettingView.KEY_VOD, VodConfig.getDesc());
        setRowValue(JetStreamSettingView.KEY_LIVE, LiveConfig.getDesc());
        setRowValue(JetStreamSettingView.KEY_WALL, WallConfig.getDesc());
        setRowValue(JetStreamSettingView.KEY_WALL_VISIBLE, Setting.getSwitch(JetStreamWallpaper.isVisible()));
        int[] connectionModes = {R.string.setting_tmdb_default_proxy, R.string.setting_tmdb_direct, R.string.setting_tmdb_custom_proxy};
        setRowValue(JetStreamSettingView.KEY_TMDB_CONNECTION, getString(connectionModes[Setting.getTmdbConnectionMode()]));
        setRowValue(JetStreamSettingView.KEY_TMDB_PROXY, getTmdbProxyStatus());
        setRowVisible(JetStreamSettingView.KEY_TMDB_PROXY, Setting.getTmdbConnectionMode() == Setting.TMDB_CUSTOM_PROXY);
    }

    private void refreshPlaybackRows() {
        if (PlayerSetting.isBackgroundPiP()) PlayerSetting.putBackground(1);
        boolean exo = !PlayerSetting.isMpv();
        setRowValue(JetStreamSettingView.KEY_ENGINE, engine[PlayerSetting.getEngine()]);
        setRowValue(JetStreamSettingView.KEY_RENDER, render[PlayerSetting.getRender()]);
        setRowValue(JetStreamSettingView.KEY_SCALE, scale[PlayerSetting.getScale()]);
        setRowValue(JetStreamSettingView.KEY_SPEED, format.format(PlayerSetting.getSpeed()) + " " + getString(R.string.times));
        setRowValue(JetStreamSettingView.KEY_CAPTION, caption[PlayerSetting.isCaption() ? 1 : 0]);
        setRowValue(JetStreamSettingView.KEY_BACKGROUND, Setting.getSwitch(PlayerSetting.isBackgroundOn()));
        setRowValue(JetStreamSettingView.KEY_PLAYBACK_CLOCK, getPlaybackClockLabel(PlayerSetting.getPlaybackClockMode()));
        setRowValue(JetStreamSettingView.KEY_PAUSE_SCREENSAVER, PauseScreensaver.get().label(this));
        setRowValue(JetStreamSettingView.KEY_PLAYBACK_SPECTRUM, Setting.getSwitch(PlayerSetting.isPlaybackSpectrum()));
        setRowValue(JetStreamSettingView.KEY_UA, getStatus(Setting.getUa()));
        setRowValue(JetStreamSettingView.KEY_COMMUNITY_SKIP, Setting.getSwitch(Setting.isCommunitySkipEnabled()));
        setRowValue(JetStreamSettingView.KEY_MPV_ANIME4K, mpvAnime4K[PlayerSetting.getMpvAnime4K()]);
        setRowValue(JetStreamSettingView.KEY_MPV_DIRECT, Setting.getSwitch(PlayerSetting.isMpvDirectVideoOutput()));
        setRowValue(JetStreamSettingView.KEY_MPV_GPU_NEXT, Setting.getSwitch(PlayerSetting.isMpvGpuNext()));
        setRowValue(JetStreamSettingView.KEY_MPV_VULKAN, Setting.getSwitch(PlayerSetting.isMpvVulkan()));
        setRowValue(JetStreamSettingView.KEY_MPV_HDR, ResUtil.getStringArray(R.array.select_mpv_hdr)[PlayerSetting.getMpvHdr()]);
        setRowValue(JetStreamSettingView.KEY_ADBLOCK, Setting.getSwitch(Setting.isAdblock()));
        setRowValue(JetStreamSettingView.KEY_SEEK_ACCELERATE, Setting.getSwitch(Setting.isSeekAccelerate()));
        setRowVisible(JetStreamSettingView.KEY_MPV_CONF, !exo);
        setRowVisible(JetStreamSettingView.KEY_MPV_ANIME4K, !exo);
        setRowVisible(JetStreamSettingView.KEY_MPV_DIRECT, !exo);
        setRowVisible(JetStreamSettingView.KEY_MPV_GPU_NEXT, !exo);
        setRowVisible(JetStreamSettingView.KEY_MPV_VULKAN, !exo);
        setRowVisible(JetStreamSettingView.KEY_MPV_HDR, !exo);
        setRowVisible(JetStreamSettingView.KEY_ADBLOCK, exo);
        setRowVisible(JetStreamSettingView.KEY_CAPTION, PlayerSetting.hasCaption());
    }

    private void refreshDecodeRows() {
        boolean exo = !PlayerSetting.isMpv();
        setRowValue(JetStreamSettingView.KEY_TUNNEL, Setting.getSwitch(PlayerSetting.isTunnel()));
        setRowValue(JetStreamSettingView.KEY_AUDIO_PASS_THROUGH, Setting.getSwitch(PlayerSetting.isAudioPassThrough()));
        setRowValue(JetStreamSettingView.KEY_AUDIO_PREFER, Setting.getSwitch(PlayerSetting.isAudioPrefer()));
        setRowValue(JetStreamSettingView.KEY_VIDEO_PREFER, Setting.getSwitch(PlayerSetting.isVideoPrefer()));
        setRowValue(JetStreamSettingView.KEY_AAC, Setting.getSwitch(PlayerSetting.isPreferAAC()));
        setRowValue(JetStreamSettingView.KEY_AV3A, Setting.getSwitch(PlayerSetting.isAv3a()));
        setRowValue(JetStreamSettingView.KEY_DOLBY, Setting.getSwitch(PlayerSetting.isMpvDolbyHwdecEnabled()));
        setRowValue(JetStreamSettingView.KEY_DV7, Setting.getSwitch(PlayerSetting.isDv7HevcFallback()));
        setRowVisible(JetStreamSettingView.KEY_TUNNEL, exo);
        setRowVisible(JetStreamSettingView.KEY_AUDIO_PASS_THROUGH, exo);
        setRowVisible(JetStreamSettingView.KEY_AUDIO_PREFER, exo);
        setRowVisible(JetStreamSettingView.KEY_VIDEO_PREFER, exo);
        setRowVisible(JetStreamSettingView.KEY_AAC, exo);
        setRowVisible(JetStreamSettingView.KEY_DOLBY, !exo);
        setRowVisible(JetStreamSettingView.KEY_DV7, exo);
        setRowVisible(JetStreamSettingView.KEY_AV3A, exo);
    }

    private void refreshPreloadRows() {
        boolean nextEpisode = PreloadSetting.isNextEpisode();
        setRowValue(JetStreamSettingView.KEY_PRELOAD_NEXT, Setting.getSwitch(nextEpisode));
        setNextPreloadSizeText();
        setNextPreloadTimeText();
        setRowVisible(JetStreamSettingView.KEY_PRELOAD_NEXT_SIZE, nextEpisode);
        setRowVisible(JetStreamSettingView.KEY_PRELOAD_NEXT_TIME, nextEpisode);
        boolean preload = PreloadSetting.isPreload();
        setRowValue(JetStreamSettingView.KEY_PRELOAD, Setting.getSwitch(preload));
        setPreloadSizeText();
        setPreloadTimeText();
        setRowVisible(JetStreamSettingView.KEY_PRELOAD_SIZE, preload);
        setRowVisible(JetStreamSettingView.KEY_PRELOAD_TIME, preload);
    }

    private void refreshDanmakuRows() {
        setRowValue(JetStreamSettingView.KEY_DANMAKU_LOAD, Setting.getSwitch(DanmakuSetting.isLoad()));
        setRowValue(JetStreamSettingView.KEY_DANMAKU_API, getApiStatus());
        setRowValue(JetStreamSettingView.KEY_DANMAKU_LOGVAR_API, getLogvarStatus());
        setRowValue(JetStreamSettingView.KEY_DANMAKU_AUTO, Setting.getSwitch(DanmakuSetting.isAuto()));
        setRowValue(JetStreamSettingView.KEY_DANMAKU_SPIDER, Setting.getSwitch(DanmakuSetting.isSpiderFirst()));
        updateDanmakuVisibility();
    }

    private void refreshAppRows() {
        initArrays();
        String[] doh = getDohList();
        setRowValue(JetStreamSettingView.KEY_APP_LANGUAGE, AppLanguageDialog.value(this));
        setRowValue(JetStreamSettingView.KEY_INCOGNITO, Setting.getSwitch(Setting.isIncognito()));
        setSourceSelectionRows();
        refreshBrowseRows();
        setRowValue(JetStreamSettingView.KEY_DETAIL_FILTER, getStatus(Setting.getDetailFilter()));
        setRowValue(JetStreamSettingView.KEY_FLAG_FILTER, getStatus(Setting.getFlagFilter()));
        setRowValue(JetStreamSettingView.KEY_TOAST_FILTER, Setting.getSwitch(Setting.isToastFilter()));
        setRowValue(JetStreamSettingView.KEY_TOAST_FILTER_KEYS, getStatus(Setting.getToastFilterRaw()));
        setRowVisible(JetStreamSettingView.KEY_TOAST_FILTER_KEYS, Setting.isToastFilter());
        setRowValue(JetStreamSettingView.KEY_DOH, doh.length == 0 ? "" : doh[getDohIndex()]);
        setRowValue(JetStreamSettingView.KEY_ECH, Setting.getSwitch(EchSettings.isEnabled()));
        setRowValue(JetStreamSettingView.KEY_CF_PREFERRED, getCloudflarePreferredStatus());
        refreshSyncplayRows(SyncplaySession.get().status());
        setRowValue(JetStreamSettingView.KEY_WEBDAV, getWebDavStatus());
        setThemeText();
        mBinding.settingView.refreshThemeSelection();
        setRowValue(JetStreamSettingView.KEY_SIZE, size[PlayerSetting.getSize()]);
        setMpvLogText();
        setQuickJsLogText();
        setRowValue(JetStreamSettingView.KEY_VERSION, BuildConfig.VERSION_NAME);
    }

    private void refreshBrowseRows() {
        int[] experiences = {R.string.library_mode_full, R.string.library_mode_simple, R.string.library_mode_classic};
        setRowValue(JetStreamSettingView.KEY_EXPERIENCE_MODE, getString(experiences[com.fongmi.android.tv.setting.ExperienceSettings.getMode().ordinal()]));
        int priorityCount = PosterSourcePrioritySetting.getOrderedKeys().size();
        setRowValue(JetStreamSettingView.KEY_BROWSE_PRIORITY, priorityCount == 0 ? getString(R.string.poster_source_priority_default)
                : getString(R.string.poster_source_priority_count, priorityCount));
        setRowValue(JetStreamSettingView.KEY_TMDB_RECOVERY, Setting.getSwitch(TmdbNetwork.isRouteRecoveryEnabled()));
        int[] homeLayouts = {R.string.browse_home_compact, R.string.browse_home_original, R.string.browse_home_posters};
        setRowValue(JetStreamSettingView.KEY_BROWSE_HOME, getString(homeLayouts[BrowseExperienceSettings.getHomeLayout()]));
        int[] modes = {R.string.browse_filter_original, R.string.browse_filter_relevant, R.string.browse_filter_strict};
        setRowValue(JetStreamSettingView.KEY_BROWSE_FILTER, getString(modes[browseFilterMode()]));
        setRowValue(JetStreamSettingView.KEY_BROWSE_SOURCES, Setting.getSwitch(BrowseExperienceSettings.isDetailSourcesEnabled()));
        setRowValue(JetStreamSettingView.KEY_BROWSE_SMART, Setting.getSwitch(BrowseExperienceSettings.isSmartSourceEnabled()));
        setRowValue(JetStreamSettingView.KEY_BROWSE_HISTORY_ACTIONS, Setting.getSwitch(BrowseExperienceSettings.isHistoryActionsEnabled()));
        setRowValue(JetStreamSettingView.KEY_BROWSE_KEEP_SHELF, Setting.getSwitch(BrowseExperienceSettings.isPosterKeepShelfEnabled()));
        setRowVisible(JetStreamSettingView.KEY_BROWSE_KEEP_SHELF, BrowseExperienceSettings.isPosterHomeEnabled());
        setRowValue(JetStreamSettingView.KEY_BROWSE_BRIDGE_BASE, TextUtils.isEmpty(Setting.getBridgeBase()) ? getString(R.string.setting_default) : Setting.getBridgeBase());
        setRowValue(JetStreamSettingView.KEY_BROWSE_BRIDGE_SK, getStatus(Setting.getBridgeSk()));
        int[] rotationModes = {R.string.browse_hero_rotation_original, R.string.browse_hero_rotation_focus, R.string.browse_hero_rotation_manual};
        setRowValue(JetStreamSettingView.KEY_BROWSE_HERO_ROTATION, getString(rotationModes[BrowseExperienceSettings.getHeroRotationMode()]));
    }

    private void setHeroRotation() {
        String[] modes = {getString(R.string.browse_hero_rotation_original), getString(R.string.browse_hero_rotation_focus), getString(R.string.browse_hero_rotation_manual)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.browse_hero_rotation)
                .setSingleChoiceItems(modes, BrowseExperienceSettings.getHeroRotationMode(), (dialog, which) -> {
                    BrowseExperienceSettings.putHeroRotationMode(which);
                    refreshBrowseRows();
                    dialog.dismiss();
                }).show();
    }

    private void setHomeLayout() {
        String[] layouts = {getString(R.string.browse_home_compact), getString(R.string.browse_home_original), getString(R.string.browse_home_posters)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.browse_home)
                .setSingleChoiceItems(layouts, BrowseExperienceSettings.getHomeLayout(), (dialog, which) -> {
                    BrowseExperienceSettings.putHomeLayout(which);
                    refreshBrowseRows();
                    dialog.dismiss();
                }).show();
    }

    private int browseFilterMode() {
        return com.fongmi.android.tv.setting.ExperienceSettings.usesLibrary()
                ? BrowseExperienceSettings.getLibrarySearchFilterMode() : BrowseExperienceSettings.getSearchFilterMode();
    }

    private void setBrowseFilter() {
        String[] modes = {getString(R.string.browse_filter_original), getString(R.string.browse_filter_relevant), getString(R.string.browse_filter_strict)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.browse_search_filter)
                .setSingleChoiceItems(modes, browseFilterMode(), (dialog, which) -> {
                    if (com.fongmi.android.tv.setting.ExperienceSettings.usesLibrary()) BrowseExperienceSettings.putLibrarySearchFilterMode(which);
                    else BrowseExperienceSettings.putSearchFilterMode(which);
                    refreshBrowseRows();
                    dialog.dismiss();
                }).show();
    }

    private void setSourceSelectionRows() {
        SourceSelectionMode mode = SourceSelectionSetting.getMode();
        int label = mode == SourceSelectionMode.SMART ? R.string.setting_source_mode_smart : mode == SourceSelectionMode.GROUP_ONLY ? R.string.setting_source_mode_group : R.string.setting_source_mode_legacy;
        setRowValue(JetStreamSettingView.KEY_SOURCE_MODE, getString(label));
        setRowValue(JetStreamSettingView.KEY_SOURCE_CROSS_SITE, Setting.getSwitch(SourceSelectionSetting.isCrossSiteEnabled()));
        setRowVisible(JetStreamSettingView.KEY_SOURCE_CROSS_SITE, false);
    }

    private String getWebDavStatus() {
        if (WebDavSyncManager.get().isRunning()) return getString(R.string.webdav_sync_running);
        if (!WebDavSyncSettings.get().configured()) return getString(R.string.setting_sync_not_configured);
        long last = WebDavSyncSettings.lastSuccess();
        if (last == 0) return getString(R.string.setting_sync_configured);
        return getString(R.string.setting_sync_last_success,
                android.text.format.DateFormat.format("MM-dd HH:mm", last));
    }

    private void setRowValue(String key, CharSequence value) {
        mBinding.settingView.setRowValue(key, value);
    }

    private void setRowVisible(String key, boolean visible) {
        mBinding.settingView.setRowVisible(key, visible);
    }

    private String getStatus(String value) {
        return getString(TextUtils.isEmpty(value) ? R.string.none : R.string.yes);
    }

    private String getApiStatus() {
        return getStatus(DanmakuSetting.getEffectiveApiUrl());
    }

    private String getLogvarStatus() {
        return getStatus(DanmakuSetting.getEffectiveLogvarUrl());
    }

    private void setCacheText() {
        FileUtil.getCacheSize(new Callback() {
            @Override
            public void success(String result) {
                setRowValue(JetStreamSettingView.KEY_CACHE, result);
            }
        });
    }

    @Override
    public void onSettingAction(String key) {
        Integer themeColor = JetStreamSettingView.parseThemeColorAction(key);
        if (themeColor != null) {
            setThemeColor(themeColor);
            return;
        }
        switch (key) {
            case JetStreamSettingView.KEY_THEME_MODE -> RexTheme.setMode(switch (Setting.getThemeMode()) {
                case DARK -> ThemeMode.LIGHT;
                case LIGHT -> ThemeMode.SYSTEM;
                case SYSTEM -> ThemeMode.DARK;
            });
            case JetStreamSettingView.KEY_THEME_DARK -> RexTheme.setLight(false);
            case JetStreamSettingView.KEY_THEME_LIGHT -> RexTheme.setLight(true);
            case JetStreamSettingView.KEY_THEME_SYSTEM -> RexTheme.setMode(ThemeMode.SYSTEM);
            case JetStreamSettingView.KEY_VOD -> onVod();
            case JetStreamSettingView.KEY_LIVE -> onLive();
            case JetStreamSettingView.KEY_WALL -> onWall();
            case JetStreamSettingView.KEY_WALL_VISIBLE -> setWallVisible(!JetStreamWallpaper.isVisible());
            case JetStreamSettingView.KEY_TMDB_CONNECTION -> onTmdbConnection();
            case JetStreamSettingView.KEY_TMDB_PROXY -> onTmdbProxy();
            case JetStreamSettingView.KEY_VOD_HOME -> onVodHome();
            case JetStreamSettingView.KEY_VOD_HISTORY -> onVodHistory();
            case JetStreamSettingView.KEY_LIVE_HOME -> onLiveHome();
            case JetStreamSettingView.KEY_LIVE_HISTORY -> onLiveHistory();
            case JetStreamSettingView.KEY_WALL_DEFAULT -> setWallDefault();
            case JetStreamSettingView.KEY_WALL_REFRESH -> setWallRefresh();
            case JetStreamSettingView.KEY_ENGINE -> setEngine();
            case JetStreamSettingView.KEY_RENDER -> setRender();
            case JetStreamSettingView.KEY_SCALE -> setScale();
            case JetStreamSettingView.KEY_SPEED -> onSpeed();
            case JetStreamSettingView.KEY_CAPTION -> setCaption();
            case JetStreamSettingView.KEY_BACKGROUND -> onBackground();
            case JetStreamSettingView.KEY_PLAYBACK_CLOCK -> onPlaybackClock();
            case JetStreamSettingView.KEY_PAUSE_SCREENSAVER -> onPauseScreensaver();
            case JetStreamSettingView.KEY_PLAYBACK_SPECTRUM -> {
                PlayerSetting.putPlaybackSpectrum(!PlayerSetting.isPlaybackSpectrum());
                setRowValue(JetStreamSettingView.KEY_PLAYBACK_SPECTRUM, Setting.getSwitch(PlayerSetting.isPlaybackSpectrum()));
            }
            case JetStreamSettingView.KEY_UA -> onUa();
            case JetStreamSettingView.KEY_AI_SUBTITLE -> AiSubtitleSettingsActivity.start(this);
            case JetStreamSettingView.KEY_COMMUNITY_SKIP -> {
                Setting.putCommunitySkipEnabled(!Setting.isCommunitySkipEnabled());
                setRowValue(JetStreamSettingView.KEY_COMMUNITY_SKIP, Setting.getSwitch(Setting.isCommunitySkipEnabled()));
            }
            case JetStreamSettingView.KEY_MPV_CONF -> onMpvConf();
            case JetStreamSettingView.KEY_MPV_ANIME4K -> setMpvAnime4K();
            case JetStreamSettingView.KEY_MPV_DIRECT -> {
                PlayerSetting.putMpvDirectVideoOutput(!PlayerSetting.isMpvDirectVideoOutput());
                setRowValue(JetStreamSettingView.KEY_MPV_DIRECT, Setting.getSwitch(PlayerSetting.isMpvDirectVideoOutput()));
            }
            case JetStreamSettingView.KEY_MPV_GPU_NEXT -> setMpvGpuNext();
            case JetStreamSettingView.KEY_MPV_VULKAN -> setMpvVulkan();
            case JetStreamSettingView.KEY_MPV_HDR -> setMpvHdr();
            case JetStreamSettingView.KEY_ADBLOCK -> setAdblock();
            case JetStreamSettingView.KEY_SEEK_ACCELERATE -> setSeekAccelerate();
            case JetStreamSettingView.KEY_TUNNEL -> setTunnel();
            case JetStreamSettingView.KEY_AUDIO_PASS_THROUGH -> setAudioPassThrough();
            case JetStreamSettingView.KEY_AUDIO_PREFER -> setAudioPrefer();
            case JetStreamSettingView.KEY_VIDEO_PREFER -> setVideoPrefer();
            case JetStreamSettingView.KEY_AAC -> setAAC();
            case JetStreamSettingView.KEY_AV3A -> setAv3a();
            case JetStreamSettingView.KEY_DOLBY -> setDolby();
            case JetStreamSettingView.KEY_DV7 -> setDv7();
            case JetStreamSettingView.KEY_PRELOAD_NEXT -> { PreloadSetting.putNextEpisode(!PreloadSetting.isNextEpisode()); refreshPreloadRows(); }
            case JetStreamSettingView.KEY_PRELOAD_NEXT_SIZE -> PreloadDialog.show(this, PreloadDialog.NEXT_SIZE);
            case JetStreamSettingView.KEY_PRELOAD_NEXT_TIME -> PreloadDialog.show(this, PreloadDialog.NEXT_TIME);
            case JetStreamSettingView.KEY_PRELOAD -> setPreload();
            case JetStreamSettingView.KEY_PRELOAD_SIZE -> PreloadDialog.show(this, PreloadDialog.SIZE);
            case JetStreamSettingView.KEY_PRELOAD_TIME -> PreloadDialog.show(this, PreloadDialog.TIME);
            case JetStreamSettingView.KEY_DANMAKU_LOAD -> setDanmakuLoad();
            case JetStreamSettingView.KEY_DANMAKU_API -> onDanmakuApi();
            case JetStreamSettingView.KEY_DANMAKU_LOGVAR_API -> onLogvarApi();
            case JetStreamSettingView.KEY_DANMAKU_AUTO -> setDanmakuAuto();
            case JetStreamSettingView.KEY_DANMAKU_SPIDER -> setDanmakuSpider();
            case JetStreamSettingView.KEY_APP_LANGUAGE -> AppLanguageDialog.show(this,
                    value -> setRowValue(JetStreamSettingView.KEY_APP_LANGUAGE, value));
            case JetStreamSettingView.KEY_INCOGNITO -> setIncognito();
            case JetStreamSettingView.KEY_TMDB_RECOVERY -> { TmdbNetwork.setRouteRecoveryEnabled(!TmdbNetwork.isRouteRecoveryEnabled()); refreshBrowseRows(); }
            case JetStreamSettingView.KEY_EXPERIENCE_MODE -> ExperienceModeActivity.start(this);
            case JetStreamSettingView.KEY_BROWSE_HOME -> setHomeLayout();
            case JetStreamSettingView.KEY_BROWSE_PRIORITY -> PosterSourcePriorityDialog.show(this, this::refreshBrowseRows);
            case JetStreamSettingView.KEY_BROWSE_FILTER -> setBrowseFilter();
            case JetStreamSettingView.KEY_BROWSE_SOURCES -> { BrowseExperienceSettings.putDetailSourcesEnabled(!BrowseExperienceSettings.isDetailSourcesEnabled()); refreshBrowseRows(); }
            case JetStreamSettingView.KEY_BROWSE_SMART -> { BrowseExperienceSettings.putSmartSourceEnabled(!BrowseExperienceSettings.isSmartSourceEnabled()); refreshBrowseRows(); }
            case JetStreamSettingView.KEY_BROWSE_HISTORY_ACTIONS -> { BrowseExperienceSettings.putHistoryActionsEnabled(!BrowseExperienceSettings.isHistoryActionsEnabled()); refreshBrowseRows(); }
            case JetStreamSettingView.KEY_BROWSE_KEEP_SHELF -> { BrowseExperienceSettings.putPosterKeepShelfEnabled(!BrowseExperienceSettings.isPosterKeepShelfEnabled()); refreshBrowseRows(); }
            case JetStreamSettingView.KEY_BROWSE_HERO_ROTATION -> setHeroRotation();
            case JetStreamSettingView.KEY_BROWSE_BRIDGE_BASE -> onBridgeBase();
            case JetStreamSettingView.KEY_BROWSE_BRIDGE_SK -> setBridgeSk();
            case JetStreamSettingView.KEY_BROWSE_RESTORE -> { BrowseExperienceSettings.restoreOriginal(); RexFeedLoader.clearCache(); refreshBrowseRows(); Notify.show(R.string.browse_restored); }
            case JetStreamSettingView.KEY_SOURCE_MODE -> setSourceMode();
            case JetStreamSettingView.KEY_SOURCE_CROSS_SITE -> setSourceCrossSite();
            case JetStreamSettingView.KEY_SOURCE_CLEAR -> clearSourceLearning();
            case JetStreamSettingView.KEY_DETAIL_FILTER -> setDetailFilter();
            case JetStreamSettingView.KEY_FLAG_FILTER -> setFlagFilter();
            case JetStreamSettingView.KEY_TOAST_FILTER -> setToastFilter();
            case JetStreamSettingView.KEY_TOAST_FILTER_KEYS -> setToastFilterKeys();
            case JetStreamSettingView.KEY_DOH -> setDoh();
            case JetStreamSettingView.KEY_ECH -> setEch();
            case JetStreamSettingView.KEY_ECH_INFO -> showEchInfo();
            case JetStreamSettingView.KEY_CF_PREFERRED -> setCloudflarePreferred();
            case JetStreamSettingView.KEY_THEME_COLOR -> {
            }
            case JetStreamSettingView.KEY_SIZE -> setSize();
            case JetStreamSettingView.KEY_BACKUP -> onBackup();
            case JetStreamSettingView.KEY_RESTORE -> onRestore();
            case JetStreamSettingView.KEY_SYNCPLAY -> JetStreamDialogDecor.tintButtons(SyncplayDialog.show(this));
            case JetStreamSettingView.KEY_SYNCPLAY_ENABLED -> {
                androidx.appcompat.app.AlertDialog dialog = SyncplayControls.toggle(this);
                if (dialog != null) JetStreamDialogDecor.tintButtons(dialog);
            }
            case JetStreamSettingView.KEY_WEBDAV -> JetStreamDialogDecor.tintButtons(WebDavSyncDialog.show(this, this::refreshAppRows));
            case JetStreamSettingView.KEY_CACHE -> onCache();
            case JetStreamSettingView.KEY_MAINTENANCE -> com.fongmi.android.tv.ui.dialog.MaintenanceDialog.show(this);
            case JetStreamSettingView.KEY_MPV_LOG -> setMpvLog();
            case JetStreamSettingView.KEY_MPV_LOG_EXPORT -> onMpvLog();
            case JetStreamSettingView.KEY_QUICKJS_LOG -> setQuickJsLog();
            case JetStreamSettingView.KEY_QUICKJS_LOG_EXPORT -> onQuickJsLog();
            case JetStreamSettingView.KEY_VERSION -> onVersion();
        }
    }

    @Override
    public void onSettingLongAction(String key) {
        switch (key) {
            case JetStreamSettingView.KEY_VOD -> onVodEdit();
            case JetStreamSettingView.KEY_LIVE -> onLiveEdit();
            case JetStreamSettingView.KEY_WALL -> onWallEdit();
            case JetStreamSettingView.KEY_WALL_REFRESH -> onWallHistory();
            case JetStreamSettingView.KEY_CAPTION -> onCaption();
            case JetStreamSettingView.KEY_ECH -> showEchInfo();
        }
    }

    @Override
    public void setConfig(Config config) {
        if (config.getUrl().startsWith("file")) {
            PermissionUtil.requestFile(this, allGranted -> load(config));
        } else {
            load(config);
        }
    }

    private void load(Config config) {
        switch (config.getType()) {
            case 0 -> VodConfig.load(config, getCallback());
            case 1 -> LiveConfig.load(config, getCallback());
            case 2 -> {
                setWallVisible(true);
                Setting.putWall(0);
                WallConfig.load(config, getCallback());
            }
        }
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void start() {
                Notify.progress(getActivity());
            }

            @Override
            public void success() {
                Notify.dismiss();
                refreshSourceRows();
                refreshDanmakuRows();
                refreshBrowseRows();
                setCacheText();
            }

            @Override
            public void error(String msg) {
                Notify.dismiss();
                Notify.show(msg);
            }
        };
    }

    @Override
    public void setSite(Site item) {
        VodConfig.get().setHome(item);
    }

    @Override
    public void setLive(Live item) {
        LiveConfig.get().setHome(item);
    }

    private void onVod() {
        ConfigDialog.create().vod().show(this);
    }

    private void onLive() {
        ConfigDialog.create().live().show(this);
    }

    private void onWall() {
        ConfigDialog.create().wall().show(this);
    }

    private void onTmdbProxy() {
        setApiUrl(R.string.setting_tmdb_proxy, TmdbEndpoint.getCustomRoot(), this::setTmdbProxy);
    }

    private void onTmdbConnection() {
        String[] modes = {getString(R.string.setting_tmdb_default_proxy), getString(R.string.setting_tmdb_direct), getString(R.string.setting_tmdb_custom_proxy)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.setting_tmdb_connection)
                .setSingleChoiceItems(modes, Setting.getTmdbConnectionMode(), (dialog, which) -> {
                    boolean changed = Setting.getTmdbConnectionMode() != which;
                    Setting.putTmdbConnectionMode(which);
                    if (changed) refreshTmdbConnection();
                    refreshSourceRows();
                    dialog.dismiss();
                    if (which == Setting.TMDB_CUSTOM_PROXY && TmdbEndpoint.getCustomRoot().isEmpty()) onTmdbProxy();
                }).show();
    }

    private void setTmdbProxy(String url) {
        String root = TmdbEndpoint.normalizeRoot(url);
        boolean changed = !TextUtils.equals(root, TmdbEndpoint.getCustomRoot())
                || Setting.getTmdbConnectionMode() != Setting.TMDB_CUSTOM_PROXY;
        Setting.putTmdbProxyUrl(root);
        Setting.putTmdbConnectionMode(Setting.TMDB_CUSTOM_PROXY);
        if (changed) refreshTmdbConnection();
        refreshSourceRows();
    }

    private void refreshTmdbConnection() {
        DiscoverApi.clearTmdbCache();
        RexFeedLoader.clearCache();
        TmdbNetwork.clearRouteCache();
    }

    private String getTmdbProxyStatus() {
        String root = TmdbEndpoint.getCustomRoot();
        return TextUtils.isEmpty(root) ? getString(R.string.setting_default) : root;
    }

    private void onBridgeBase() {
        setApiUrl(R.string.browse_bridge_base, Setting.getBridgeBase(), this::setBridgeBase);
    }

    private void setBridgeBase(String url) {
        Setting.putBridgeBase(url);
        RexFeedLoader.clearCache();
        refreshBrowseRows();
    }

    private void setBridgeSk() {
        EditText input = new EditText(this);
        FrameLayout container = new FrameLayout(this);
        int horizontalPadding = ResUtil.dp2px(24);
        int verticalPadding = ResUtil.dp2px(12);
        input.setHint(R.string.browse_bridge_sk);
        input.setSingleLine(true);
        input.setText(Setting.getBridgeSk());
        input.setMinHeight(ResUtil.dp2px(56));
        input.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSelection(Setting.getBridgeSk().length());
        container.setPadding(0, ResUtil.dp2px(8), 0, 0);
        container.addView(input, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        JetStreamDialogDecor.tintButtons(new MaterialAlertDialogBuilder(this).setTitle(R.string.browse_bridge_sk).setView(container)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                    Setting.putBridgeSk(input.getText().toString().trim());
                    RexFeedLoader.clearCache();
                    refreshBrowseRows();
                }).setNegativeButton(R.string.dialog_negative, null).show());
    }

    private void onVodEdit() {
        ConfigDialog.create().vod().edit().show(this);
    }

    private void onLiveEdit() {
        ConfigDialog.create().live().edit().show(this);
    }

    private void onWallEdit() {
        ConfigDialog.create().wall().edit().show(this);
    }

    private void onVodHome() {
        SiteDialog.create().classic().action().show(this);
    }

    private void onLiveHome() {
        LiveDialog.create().action().show(this);
    }

    private void onVodHistory() {
        HistoryDialog.create().vod().show(this);
    }

    private void onLiveHistory() {
        HistoryDialog.create().live().show(this);
    }

    private void onWallHistory() {
        HistoryDialog.create().wall().show(this);
    }

    private void setWallDefault() {
        Setting.putWall(Setting.getWall() == 4 ? 1 : Setting.getWall() + 1);
        Setting.putWallType(0);
        setWallVisible(true);
        ConfigEvent.wall();
    }

    private void setWallRefresh() {
        setWallVisible(true);
        Setting.putWall(0);
        WallConfig.get().load(getCallback());
    }

    private void setWallVisible(boolean visible) {
        JetStreamWallpaper.setVisible(visible);
        setRowValue(JetStreamSettingView.KEY_WALL_VISIBLE, Setting.getSwitch(visible));
    }

    private void setEngine() {
        int index = (PlayerSetting.getEngine() + 1) % engine.length;
        PlayerSetting.putEngine(index);
        refreshPlaybackRows();
        refreshDecodeRows();
        refreshPreloadRows();
    }

    private void setRender() {
        int index = (PlayerSetting.getRender() + 1) % render.length;
        PlayerSetting.putRender(index);
        refreshPlaybackRows();
        refreshDecodeRows();
    }

    private void setScale() {
        int index = (PlayerSetting.getScale() + 1) % scale.length;
        PlayerSetting.putScale(index);
        setRowValue(JetStreamSettingView.KEY_SCALE, scale[index]);
    }

    private void setCaption() {
        PlayerSetting.putCaption(!PlayerSetting.isCaption());
        setRowValue(JetStreamSettingView.KEY_CAPTION, caption[PlayerSetting.isCaption() ? 1 : 0]);
    }

    private void onCaption() {
        if (PlayerSetting.isCaption()) startActivity(new Intent(Settings.ACTION_CAPTIONING_SETTINGS));
    }

    private void onSpeed() {
        SpeedDialog.show(this);
    }

    @Override
    public void setSpeed(float speed) {
        PlayerSetting.putSpeed(speed);
        setRowValue(JetStreamSettingView.KEY_SPEED, format.format(speed) + " " + getString(R.string.times));
    }

    private void onBackground() {
        PlayerSetting.putBackground(PlayerSetting.isBackgroundOn() ? 0 : 1);
        setRowValue(JetStreamSettingView.KEY_BACKGROUND, Setting.getSwitch(PlayerSetting.isBackgroundOn()));
    }

    private String getPlaybackClockLabel(PlaybackClockMode mode) {
        return getString(switch (mode) {
            case OFF -> R.string.player_clock_off;
            case ALWAYS -> R.string.player_clock_always;
            case WITH_CONTROLS -> R.string.player_clock_with_controls;
        });
    }

    private void onPlaybackClock() {
        PlaybackClockMode[] options = PlaybackClockMode.values();
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) labels[i] = getPlaybackClockLabel(options[i]);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.player_clock)
                .setSingleChoiceItems(labels, PlayerSetting.getPlaybackClockMode().ordinal(), (dialog, which) -> {
                    PlayerSetting.putPlaybackClockMode(options[which]);
                    setRowValue(JetStreamSettingView.KEY_PLAYBACK_CLOCK, labels[which]);
                    dialog.dismiss();
                }).show();
    }

    private void onPauseScreensaver() {
        PauseScreensaver[] options = PauseScreensaver.values();
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) labels[i] = options[i].label(this);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.player_pause_screensaver)
                .setSingleChoiceItems(labels, PauseScreensaver.get().ordinal(), (dialog, which) -> {
                    options[which].save();
                    setRowValue(JetStreamSettingView.KEY_PAUSE_SCREENSAVER, labels[which]);
                    dialog.dismiss();
                }).show();
    }

    private void onUa() {
        UaDialog.show(this);
    }

    @Override
    public void setUa(String ua) {
        Setting.putUa(ua);
        setRowValue(JetStreamSettingView.KEY_UA, getStatus(ua));
    }

    private void onMpvConf() {
        MpvConfDialog.show(this);
    }

    private void setMpvAnime4K() {
        int index = (PlayerSetting.getMpvAnime4K() + 1) % mpvAnime4K.length;
        PlayerSetting.putMpvAnime4K(index);
        setRowValue(JetStreamSettingView.KEY_MPV_ANIME4K, mpvAnime4K[index]);
    }

    private void setMpvGpuNext() {
        PlayerSetting.putMpvGpuNext(!PlayerSetting.isMpvGpuNext());
        setRowValue(JetStreamSettingView.KEY_MPV_GPU_NEXT, Setting.getSwitch(PlayerSetting.isMpvGpuNext()));
    }

    private void setMpvVulkan() {
        PlayerSetting.putMpvVulkan(!PlayerSetting.isMpvVulkan());
        setRowValue(JetStreamSettingView.KEY_MPV_VULKAN, Setting.getSwitch(PlayerSetting.isMpvVulkan()));
    }

    private void setMpvHdr() {
        String[] modes = ResUtil.getStringArray(R.array.select_mpv_hdr);
        int index = (PlayerSetting.getMpvHdr() + 1) % modes.length;
        PlayerSetting.putMpvHdr(index);
        setRowValue(JetStreamSettingView.KEY_MPV_HDR, modes[index]);
    }

    private void setAdblock() {
        Setting.putAdblock(!Setting.isAdblock());
        setRowValue(JetStreamSettingView.KEY_ADBLOCK, Setting.getSwitch(Setting.isAdblock()));
    }

    private void setSeekAccelerate() {
        Setting.putSeekAccelerate(!Setting.isSeekAccelerate());
        setRowValue(JetStreamSettingView.KEY_SEEK_ACCELERATE, Setting.getSwitch(Setting.isSeekAccelerate()));
    }

    private void setTunnel() {
        if (PlayerSetting.isMpv()) return;
        PlayerSetting.putTunnel(!PlayerSetting.isTunnel());
        refreshPlaybackRows();
        refreshDecodeRows();
    }

    private void setAudioPassThrough() {
        PlayerSetting.putAudioPassThrough(!PlayerSetting.isAudioPassThrough());
        setRowValue(JetStreamSettingView.KEY_AUDIO_PASS_THROUGH, Setting.getSwitch(PlayerSetting.isAudioPassThrough()));
    }

    private void setAudioPrefer() {
        PlayerSetting.putAudioPrefer(!PlayerSetting.isAudioPrefer());
        setRowValue(JetStreamSettingView.KEY_AUDIO_PREFER, Setting.getSwitch(PlayerSetting.isAudioPrefer()));
    }

    private void setVideoPrefer() {
        PlayerSetting.putVideoPrefer(!PlayerSetting.isVideoPrefer());
        setRowValue(JetStreamSettingView.KEY_VIDEO_PREFER, Setting.getSwitch(PlayerSetting.isVideoPrefer()));
    }

    private void setAAC() {
        PlayerSetting.putPreferAAC(!PlayerSetting.isPreferAAC());
        setRowValue(JetStreamSettingView.KEY_AAC, Setting.getSwitch(PlayerSetting.isPreferAAC()));
    }

    private void setAv3a() {
        PlayerSetting.putAv3a(!PlayerSetting.isAv3a());
        setRowValue(JetStreamSettingView.KEY_AV3A, Setting.getSwitch(PlayerSetting.isAv3a()));
    }

    private void setDolby() {
        PlayerSetting.putMpvDolbyHwdecEnabled(!PlayerSetting.isMpvDolbyHwdecEnabled());
        setRowValue(JetStreamSettingView.KEY_DOLBY, Setting.getSwitch(PlayerSetting.isMpvDolbyHwdecEnabled()));
    }

    private void setDv7() {
        PlayerSetting.putDv7HevcFallback(!PlayerSetting.isDv7HevcFallback());
        setRowValue(JetStreamSettingView.KEY_DV7, Setting.getSwitch(PlayerSetting.isDv7HevcFallback()));
    }

    private void setPreload() {
        PreloadSetting.putPreload(!PreloadSetting.isPreload());
        refreshPreloadRows();
    }

    @Override
    public void setPreload(int type, int value) {
        if (type == PreloadDialog.SIZE) {
            PreloadSetting.putPreloadSizeMb(value);
            setPreloadSizeText();
        } else if (type == PreloadDialog.TIME) {
            PreloadSetting.putPreloadTimeSeconds(value);
            setPreloadTimeText();
        } else if (type == PreloadDialog.NEXT_SIZE) {
            PreloadSetting.putNextEpisodeSizeMb(value);
            setNextPreloadSizeText();
        } else if (type == PreloadDialog.NEXT_TIME) {
            PreloadSetting.putNextEpisodeTimeSeconds(value);
            setNextPreloadTimeText();
        }
    }

    private void setNextPreloadSizeText() {
        setRowValue(JetStreamSettingView.KEY_PRELOAD_NEXT_SIZE, FileUtil.byteCountToDisplaySize(PreloadSetting.getNextEpisodeSizeBytes()));
    }

    private void setNextPreloadTimeText() {
        setRowValue(JetStreamSettingView.KEY_PRELOAD_NEXT_TIME, getString(R.string.player_preload_time_value, PreloadSetting.getNextEpisodeTimeSeconds()));
    }

    private void setPreloadSizeText() {
        setRowValue(JetStreamSettingView.KEY_PRELOAD_SIZE, FileUtil.byteCountToDisplaySize(PreloadSetting.getPreloadSizeBytes()));
    }

    private void setPreloadTimeText() {
        setRowValue(JetStreamSettingView.KEY_PRELOAD_TIME, getString(R.string.player_preload_time_value, PreloadSetting.getPreloadTimeSeconds()));
    }

    private void setDanmakuLoad() {
        DanmakuSetting.putLoad(!DanmakuSetting.isLoad());
        refreshDanmakuRows();
    }

    private void onDanmakuApi() {
        setApiUrl(R.string.danmaku_api, DanmakuSetting.getApiUrl(), this::setDanmakuApi);
    }

    private void onLogvarApi() {
        setApiUrl(R.string.danmaku_logvar_api, DanmakuSetting.getLogvarUrl(), this::setLogvarApi);
    }

    @Override
    public void setDanmakuApi(String url) {
        DanmakuSetting.putApiUrl(url);
        refreshDanmakuRows();
    }

    @Override
    public void setLogvarApi(String url) {
        DanmakuSetting.putLogvarUrl(url);
        refreshDanmakuRows();
    }

    private void setDanmakuAuto() {
        DanmakuSetting.putAuto(!DanmakuSetting.isAuto());
        refreshDanmakuRows();
    }

    private void setDanmakuSpider() {
        DanmakuSetting.putSpiderFirst(!DanmakuSetting.isSpiderFirst());
        setRowValue(JetStreamSettingView.KEY_DANMAKU_SPIDER, Setting.getSwitch(DanmakuSetting.isSpiderFirst()));
    }

    private void updateDanmakuVisibility() {
        boolean load = DanmakuSetting.isLoad();
        boolean api = DanmakuSetting.hasSearchApi();
        setRowVisible(JetStreamSettingView.KEY_DANMAKU_API, load);
        setRowVisible(JetStreamSettingView.KEY_DANMAKU_LOGVAR_API, load);
        setRowVisible(JetStreamSettingView.KEY_DANMAKU_AUTO, load && api);
        setRowVisible(JetStreamSettingView.KEY_DANMAKU_SPIDER, load && api && DanmakuSetting.isAuto());
    }

    private void setIncognito() {
        Setting.putIncognito(!Setting.isIncognito());
        setRowValue(JetStreamSettingView.KEY_INCOGNITO, Setting.getSwitch(Setting.isIncognito()));
    }

    private void setSourceMode() {
        String[] modes = {getString(R.string.setting_source_mode_legacy), getString(R.string.setting_source_mode_group), getString(R.string.setting_source_mode_smart)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.setting_source_mode)
                .setSingleChoiceItems(modes, SourceSelectionSetting.getMode().ordinal(), (dialog, which) -> {
                    SourceSelectionSetting.putMode(SourceSelectionMode.values()[which]);
                    setSourceSelectionRows();
                    dialog.dismiss();
                }).setNegativeButton(R.string.dialog_negative, null).show();
    }

    private void setSourceCrossSite() {
        SourceSelectionSetting.putCrossSiteEnabled(!SourceSelectionSetting.isCrossSiteEnabled());
        setSourceSelectionRows();
    }

    private void clearSourceLearning() {
        SourceSelectionSetting.clearReliability();
        Notify.show(R.string.setting_source_clear);
    }

    private void setDetailFilter() {
        setTextFilter(R.string.setting_detail_filter, Setting.getDetailFilter(), value -> {
            Setting.putDetailFilter(value);
            setRowValue(JetStreamSettingView.KEY_DETAIL_FILTER, getStatus(value));
        });
    }

    private void setFlagFilter() {
        setTextFilter(R.string.setting_flag_filter, Setting.getFlagFilter(), value -> {
            Setting.putFlagFilter(value);
            setRowValue(JetStreamSettingView.KEY_FLAG_FILTER, getStatus(value));
        });
    }

    private void setToastFilter() {
        Setting.putToastFilter(!Setting.isToastFilter());
        setRowValue(JetStreamSettingView.KEY_TOAST_FILTER, Setting.getSwitch(Setting.isToastFilter()));
        setRowVisible(JetStreamSettingView.KEY_TOAST_FILTER_KEYS, Setting.isToastFilter());
    }

    private void setToastFilterKeys() {
        setTextFilter(R.string.setting_toast_filter_keys, Setting.getToastFilterRaw(), value -> {
            Setting.putToastFilterRaw(value);
            if (!value.isEmpty() && !Setting.isToastFilter()) {
                Setting.putToastFilter(true);
                setRowValue(JetStreamSettingView.KEY_TOAST_FILTER, Setting.getSwitch(true));
                setRowVisible(JetStreamSettingView.KEY_TOAST_FILTER_KEYS, true);
            }
            setRowValue(JetStreamSettingView.KEY_TOAST_FILTER_KEYS, getStatus(value));
        });
    }

    private void setThemeText() {
        setRowValue(JetStreamSettingView.KEY_THEME_MODE, getString(switch (Setting.getThemeMode()) {
            case DARK -> R.string.theme_mode_dark;
            case LIGHT -> R.string.theme_mode_light;
            case SYSTEM -> R.string.theme_mode_system;
        }));
        setRowValue(JetStreamSettingView.KEY_THEME_COLOR, getString(JetStreamPalette.currentLabelRes()));
    }

    private void setThemeColor(int color) {
        if (Setting.getThemeColor() == color) return;
        Setting.putThemeColor(color);
        if (color == Setting.THEME_FOLLOW_WALLPAPER) JetStreamWallpaper.refreshColor();
        setThemeText();
        mBinding.settingView.refreshThemeSelection();
        RefreshEvent.theme();
    }

    private void setTextFilter(int title, String value, Consumer<String> callback) {
        EditText input = new EditText(this);
        int padding = ResUtil.dp2px(24);
        input.setHint(R.string.setting_text_filter_hint);
        input.setMinLines(5);
        input.setText(value);
        input.setPadding(padding, 0, padding, 0);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setSelection(TextUtils.isEmpty(value) ? 0 : value.length());
        JetStreamDialogDecor.tintButtons(new MaterialAlertDialogBuilder(this).setTitle(title).setView(input).setPositiveButton(R.string.dialog_positive, (dialog, which) -> callback.accept(input.getText().toString().trim())).setNegativeButton(R.string.dialog_negative, null).show());
    }

    private void setApiUrl(int title, String value, Consumer<String> callback) {
        EditText input = new EditText(this);
        FrameLayout container = new FrameLayout(this);
        int horizontalPadding = ResUtil.dp2px(24);
        int verticalPadding = ResUtil.dp2px(12);
        input.setHint(title);
        input.setSingleLine(true);
        input.setText(value);
        input.setMinHeight(ResUtil.dp2px(56));
        input.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSelection(TextUtils.isEmpty(value) ? 0 : value.length());
        container.setPadding(0, ResUtil.dp2px(8), 0, 0);
        container.addView(input, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        JetStreamDialogDecor.tintButtons(new MaterialAlertDialogBuilder(this).setTitle(title).setView(container).setPositiveButton(R.string.dialog_positive, (dialog, which) -> callback.accept(input.getText().toString().trim())).setNegativeButton(R.string.dialog_negative, null).show());
    }

    private void setSize() {
        int index = (PlayerSetting.getSize() + 1) % size.length;
        PlayerSetting.putSize(index);
        setRowValue(JetStreamSettingView.KEY_SIZE, size[index]);
        RefreshEvent.size();
    }

    private void setDoh() {
        DohDialog.create().index(getDohIndex()).show(this);
    }

    private void setEch() {
        EchSettings.setEnabled(!EchSettings.isEnabled());
        OkHttp.echConfigurationChanged();
        setRowValue(JetStreamSettingView.KEY_ECH, Setting.getSwitch(EchSettings.isEnabled()));
    }

    private String getCloudflarePreferredStatus() {
        String domain = CloudflarePreferredSettings.getDomain();
        return domain.isEmpty() ? getString(R.string.setting_off) : domain;
    }

    private void setCloudflarePreferred() {
        JetStreamDialogDecor.tintButtons(CloudflarePreferredDialog.show(this, () ->
                setRowValue(JetStreamSettingView.KEY_CF_PREFERRED, getCloudflarePreferredStatus())));
    }

    private void showEchInfo() {
        JetStreamDialogDecor.tintButtons(new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_ech_info)
                .setMessage(R.string.setting_ech_description)
                .setPositiveButton(R.string.dialog_positive, null).show());
    }

    @Override
    public void setDoh(Doh doh) {
        OkHttp.dns().setDoh(doh);
        Setting.putDoh(doh.toString());
        setRowValue(JetStreamSettingView.KEY_DOH, doh.getName());
    }

    private void onCache() {
        com.fongmi.android.tv.ui.dialog.MaintenanceDialog.cache(this, this::setCacheText);
    }

    private String getLogText(boolean enabled, int count) {
        return Setting.getSwitch(enabled) + " / " + count + " 条";
    }

    private void setMpvLogText() {
        setRowValue(JetStreamSettingView.KEY_MPV_LOG, getLogText(MpvLogCollector.isEnabled(), MpvLogCollector.getLogCount()));
    }

    private void setQuickJsLogText() {
        setRowValue(JetStreamSettingView.KEY_QUICKJS_LOG, getLogText(QuickLog.isEnabled(), QuickLog.getLogCount()));
    }

    private void setMpvLog() {
        MpvLogCollector.putEnabled(!MpvLogCollector.isEnabled());
        setMpvLogText();
    }

    private void setQuickJsLog() {
        QuickLog.putEnabled(!QuickLog.isEnabled());
        setQuickJsLogText();
    }

    private void onMpvLog() {
        PermissionUtil.requestFile(this, allGranted -> {
            String path = MpvLogCollector.exportToFile(this);
            if (path != null) {
                Notify.show("日志已导出到: " + path);
                setMpvLogText();
            } else if (MpvLogCollector.getLogCount() == 0) {
                Notify.show("暂无MPV日志可导出");
            } else {
                Notify.show("导出日志失败，请检查存储权限");
            }
        });
    }

    private void onQuickJsLog() {
        PermissionUtil.requestFile(this, allGranted -> {
            String path = QuickLog.exportToFile(this);
            if (path != null) {
                Notify.show("JS日志已导出到: " + path);
                setQuickJsLogText();
            } else if (QuickLog.getLogCount() == 0) {
                Notify.show("暂无JS日志可导出");
            } else {
                Notify.show("导出JS日志失败，请检查存储权限");
            }
        });
    }

    private void onBackup() {
        PermissionUtil.requestFile(this, allGranted -> AppDatabase.backup(new Callback() {
            @Override
            public void success() {
                Notify.show(R.string.backup_success);
            }

            @Override
            public void error() {
                Notify.show(R.string.backup_fail);
            }
        }));
    }

    private void onRestore() {
        PermissionUtil.requestFile(this, allGranted -> RestoreDialog.create().callback(new Callback() {
            @Override
            public void success() {
                Notify.show(R.string.restore_success);
                refreshAll();
                initConfig();
            }

            @Override
            public void error() {
                Notify.show(R.string.restore_fail);
            }
        }).show(this));
    }

    private void onVersion() {
        Updater.create().force().start(this);
    }

    private void initConfig() {
        VodConfig.get().init().load(getCallback());
        LiveConfig.get().init().load();
        WallConfig.get().init().load();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        refreshSourceRows();
        refreshDanmakuRows();
        refreshBrowseRows();
    }

    @Override
    protected void onStart() {
        super.onStart();
        refreshBrowseRows();
        SyncplaySession.get().observe(mSyncplayObserver);
    }

    @Override
    protected void onStop() {
        SyncplaySession.get().removeObserver(mSyncplayObserver);
        super.onStop();
    }

    private void refreshSyncplayRows(SyncplaySession.Status status) {
        if (mBinding == null) return;
        setRowValue(JetStreamSettingView.KEY_SYNCPLAY_ENABLED, Setting.getSwitch(SyncplayControls.enabled(status)));
        setRowValue(JetStreamSettingView.KEY_SYNCPLAY, SyncplayControls.statusText(this, status));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mBinding == null) return;
        refreshPlaybackRows();
        refreshDecodeRows();
        refreshPreloadRows();
        refreshDanmakuRows();
        refreshAppRows();
    }

    @Override
    protected void onThemeChanged() {
        if (mBinding == null) return;
        setTheme(RexTheme.isLight() ? R.style.Theme_App_Light : R.style.Theme_App);
        setThemeText();
        mBinding.settingView.refreshThemeSelection();
    }
}
