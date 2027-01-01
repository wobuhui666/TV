package com.fongmi.android.tv.player.media;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Drm;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Timeshift;
import com.fongmi.android.tv.player.PlaybackReporter;
import com.fongmi.android.tv.player.util.PlayerHelper;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Auth;
import com.google.common.net.HttpHeaders;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlaySpec {

    private Map<String, String> headers;
    private List<Danmaku> danmakus;
    private MediaMetadata metadata;
    private List<Sub> subs;
    private String format;
    private String key;
    private String url;
    private Drm drm;
    private Timeshift timeshift;
    private transient Auth.Context smbAuth;
    private transient PlaybackReporter.Target playbackReporter;
    private int isoEditionIndex = C.INDEX_UNSET;

    private PlaySpec(String key, String url, Map<String, String> headers, String format, Drm drm, List<Sub> subs, List<Danmaku> danmakus, MediaMetadata metadata) {
        this.key = key;
        this.url = url;
        this.drm = drm;
        this.subs = subs;
        this.format = format;
        this.headers = headers;
        this.danmakus = danmakus;
        this.metadata = metadata;
    }

    public static PlaySpec from(String key, String url, Map<String, String> headers, MediaMetadata metadata) {
        return new PlaySpec(key, url, headers, null, null, null, null, metadata);
    }

    public static PlaySpec from(Result result, String key, MediaMetadata metadata) {
        PlaySpec spec = new PlaySpec(key, result.getRealUrl(), result.getHeader(), result.getFormat(), result.getDrm(), result.getSubs(), result.getDanmaku(), metadata);
        spec.timeshift = result.getTimeshift();
        spec.smbAuth = result.getSmbAuth();
        spec.playbackReporter = result.getPlaybackReporter();
        return spec;
    }

    public static PlaySpec fromParse(Result result, String key, MediaMetadata metadata) {
        PlaySpec spec = new PlaySpec(key, null, null, result.getFormat(), result.getDrm(), result.getSubs(), result.getDanmaku(), metadata);
        spec.timeshift = result.getTimeshift();
        spec.smbAuth = result.getSmbAuth();
        spec.playbackReporter = result.getPlaybackReporter();
        return spec;
    }

    public PlaySpec withSource(String url, String format, Map<String, String> headers) {
        PlaySpec result = new PlaySpec(key, url, headers, format, drm, subs, danmakus, metadata);
        result.timeshift = timeshift;
        result.smbAuth = smbAuth;
        result.playbackReporter = playbackReporter;
        return result;
    }

    public Timeshift getTimeshift() {
        return timeshift;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        if (!java.util.Objects.equals(this.url, url)) isoEditionIndex = C.INDEX_UNSET;
        this.url = url;
    }

    public int getIsoEditionIndex() {
        return isoEditionIndex;
    }

    public void setIsoEditionIndex(int index) {
        isoEditionIndex = index;
    }

    public Uri getUri() {
        return UrlUtil.uri(url);
    }

    public Auth.Context getSmbAuth() {
        return smbAuth;
    }

    @Nullable
    public PlaybackReporter.Target getPlaybackReporter() {
        return playbackReporter;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public void setHeaders(Map<String, String> headers) {
        this.headers = headers;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public Drm getDrm() {
        return drm;
    }

    public List<Sub> getSubs() {
        return subs;
    }

    public List<Danmaku> getDanmakus() {
        return danmakus;
    }

    public MediaMetadata getMetadata() {
        return metadata;
    }

    public void setMetadata(MediaMetadata metadata) {
        this.metadata = metadata;
    }

    public PlaySpec checkUa() {
        headers = sanitizeHeaders(headers);
        if (headers.keySet().stream().noneMatch(HttpHeaders.USER_AGENT::equalsIgnoreCase)) headers.put(HttpHeaders.USER_AGENT, Setting.getUa().isEmpty() ? PlayerHelper.getDefaultUa() : Setting.getUa());
        return this;
    }

    static Map<String, String> sanitizeHeaders(Map<String, String> headers) {
        Map<String, String> sanitized = headers == null ? new HashMap<>() : new HashMap<>(headers);
        sanitized.keySet().removeIf(HttpHeaders.RANGE::equalsIgnoreCase);
        return sanitized;
    }

    public void setSub(Sub sub) {
        if (subs == null) subs = new ArrayList<>();
        if (sub == null) return;
        subs.remove(sub);
        clearForcedSubtitles();
        subs.add(0, sub);
    }

    private void clearForcedSubtitles() {
        for (Sub sub : subs) if (sub.isForced()) sub.setFlag(C.SELECTION_FLAG_AUTOSELECT);
    }

    public void setDanmaku(Danmaku item) {
        if (danmakus == null) danmakus = new ArrayList<>();
        if (!item.isEmpty() && !danmakus.contains(item)) danmakus.add(0, item);
        danmakus.forEach(danmaku -> danmaku.setSelected(danmaku.getUrl().equals(item.getUrl())));
    }

    public void addDanmaku(Danmaku item) {
        if (danmakus == null) danmakus = new ArrayList<>();
        if (item.isEmpty() || danmakus.contains(item)) return;
        danmakus.add(item);
    }
}
