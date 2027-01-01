package com.fongmi.android.tv.playback.vod;

import static org.junit.Assert.assertEquals;

import android.net.Uri;

import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;

import org.junit.Test;

public class VodPlaybackMediaTest {

    @Test
    public void shouldPublishResolvedTitleForPreloadedEpisode() {
        History history = new History();
        history.setVodName("old title");
        history.setVodPic("https://img.test/old.jpg");
        Episode episode = Episode.create("02", "episode://2");
        Vod resolved = new Vod();
        resolved.setName("resolved title");
        Result result = Result.vod(resolved);

        MediaMetadata metadata = VodPlaybackMedia.metadata(history, episode, result);

        assertEquals("resolved title", metadata.title);
        assertEquals("02", metadata.artist);
        assertEquals(Uri.parse("https://img.test/old.jpg"), metadata.artworkUri);
    }

    @Test
    public void shouldKeepHistoryMetadataWhenResultHasNoVod() {
        History history = new History();
        history.setVodName("history title");
        history.setVodPic("https://img.test/history.jpg");
        Episode episode = Episode.create("history title", "episode://1");

        MediaMetadata metadata = VodPlaybackMedia.metadata(history, episode, Result.empty());

        assertEquals("history title", metadata.title);
        assertEquals("", metadata.artist);
        assertEquals(Uri.parse("https://img.test/history.jpg"), metadata.artworkUri);
    }
}
