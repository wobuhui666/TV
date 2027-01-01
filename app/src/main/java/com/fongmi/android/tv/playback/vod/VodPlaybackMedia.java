package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.api.DanmakuApi;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.DanmakuSetting;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class VodPlaybackMedia {

    public static MediaMetadata metadata(History history, Episode episode) {
        return metadata(history, episode, null);
    }

    public static MediaMetadata metadata(History history, Episode episode, @Nullable Result result) {
        Vod resolved = result == null || result.getList().isEmpty() ? null : result.getVod();
        String title = resolved == null ? "" : resolved.getName();
        if (title.isEmpty()) title = history.getVodName();
        String name = episode.getName();
        String artist = name.equals(title) ? "" : name;
        String artwork = result != null && result.hasArtwork() ? result.getArtwork() : history.getVodPic();
        return PlayerManager.buildMetadata(title, artist, artwork);
    }

    public static void searchDanmaku(Result result, History history, Episode episode, BooleanSupplier isCurrent, Consumer<Danmaku> set, Consumer<Danmaku> add) {
        if (!DanmakuApi.canSearch()) return;
        DanmakuApi.search(history.getVodName(), episode.getName(), result, !episode.isGeneratedLabel(), danmaku -> {
            if (!isCurrent.getAsBoolean()) return;
            if (DanmakuSetting.isSpiderFirst() && !result.getDanmaku().isEmpty()) add.accept(danmaku);
            else set.accept(danmaku);
        });
    }
}
