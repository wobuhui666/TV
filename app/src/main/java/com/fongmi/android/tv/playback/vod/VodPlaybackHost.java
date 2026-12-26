package com.fongmi.android.tv.playback.vod;

import androidx.annotation.StringRes;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.player.skip.SkipSegment;
import com.fongmi.android.tv.setting.Setting;

import java.util.List;
import java.util.ArrayList;

public interface VodPlaybackHost {

    default boolean isTimeshiftPlayback() { return false; }

    default boolean isRepeatOne() { return false; }

    default boolean canPreloadNext() { return false; }

    default boolean preloadPlayback(Result result, long position, History history, Episode episode) { return false; }

    default void clearPreload() {}

    default Result takePrefetchedPlayer(VodPlayRequest request) { return null; }

    default Vod takePreparedDetail() { return null; }

    default boolean strictLibraryEpisodeNavigation() { return false; }

    default boolean canSkipCommunitySegment() { return false; }

    default boolean shouldPromptCommunitySkip() { return Setting.isCommunitySkipManual(); }

    default void showSkipPrompt(SkipSegment.Type type) {}

    default void hideSkipPrompt() {}

    default void showSkipped(SkipSegment.Type type) {}

    default void skipCommunitySegment(long positionMs) {}

    default List<Vod> getSourceCandidates() {
        return new ArrayList<>();
    }

    String getVodKey();

    String getVodId();

    String getVodName();

    String getVodPic();

    String getVodMark();

    default String getVodPlayId() { return ""; }

    default String getVodPlayName() { return ""; }

    default void clearVodPlayId() {}

    default History takeCastHistory() { return null; }

    String getHistoryKey();

    String getString(@StringRes int id);

    boolean isSiteChangeable();

    boolean isFromCollect();

    boolean isHostFinishing();

    boolean isPlayerEmpty();

    boolean isIdle();

    boolean isFullscreenForPlayback();

    long getPlayerPosition();

    void usePushId(String id);

    void requestDetail(String key, String id);

    void requestPlayer(VodPlayRequest request);

    void requestSearch(List<Site> sites, String keyword);

    void prepareSource(Vod item);

    void stopPlaybackForRefresh();

    void resetPlaybackForError(String msg);

    void replay(long position);

    void startPlayback(Result result, boolean useParse, long startPositionMs, History history, Episode episode);

    void loadDanmaku(Result result, History history, Episode episode);

    void renderDetail(Vod item, History history);

    void renderEmptyDetail();

    void renderFallbackName(String name);

    void renderFlags(List<Flag> items);

    void renderEpisodes(List<Episode> items);

    void renderFlagSelection(Flag item);

    void renderEpisodeSelection(Episode item);

    void renderReverseEpisodes(List<Episode> items, boolean scroll);

    void renderQuality(Result result, boolean visible);

    void renderQualityVisible(boolean visible);

    void renderSources(List<Vod> items);

    void renderHistory(History history);

    void renderUseParse(boolean useParse);

    void renderArtwork(String url);

    void renderDescription(String desc);

    void onDetailFallbackScheduled();

    void onDetailFallbackCancelled();

    void onSearchStarted(String keyword);

    void onSearchResult();

    void showDetailMessage(String msg);

    void showSwitchLine(Flag flag);

    void showSwitchSource(Vod item);

    void showEpisodeReady(Episode item);

    void showNoNext(boolean reversed);

    void showNoPrev(boolean reversed);

    void finishVod();
}
