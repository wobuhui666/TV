package com.fongmi.android.tv.api;

import android.text.TextUtils;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.collection.ArrayMap;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.player.media.LocalSubtitleScanner;
import com.fongmi.android.tv.setting.BrowseExperienceSettings;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SearchResultFilter;
import com.fongmi.android.tv.utils.Sniffer;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

import org.json.JSONObject;

import okhttp3.Call;
import okhttp3.Response;

public class SiteApi {

    public static final String PUSH = "push_agent";

    public static AutoCloseable danmaku(@NonNull Uri uri, @NonNull Consumer<JSONObject> emit) throws Exception {
        String key = uri.getAuthority();
        List<String> paths = uri.getPathSegments();
        if (!"spider".equalsIgnoreCase(uri.getScheme()) || key == null || key.isEmpty()
                || paths.size() != 1 || paths.get(0).isEmpty() || uri.getQuery() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("Invalid live danmaku source");
        return BaseLoader.get().getSpider(key).danmaku(paths.get(0), Objects.requireNonNull(emit));
    }

    public static String call(@NonNull Site site, @NonNull ArrayMap<String, String> params) throws IOException {
        return call(site, params, null);
    }

    private static String call(@NonNull Site site, @NonNull ArrayMap<String, String> params, @Nullable SearchRequest request) throws IOException {
        if (!site.getExt().isEmpty()) params.put("extend", site.getExt());
        Call call = site.getExt().length() <= 1000 ? OkHttp.newCall(site.getApi(), site.getHeader(), params) : OkHttp.newCall(site.getApi(), site.getHeader(), OkHttp.toBody(params));
        return execute(call, request);
    }

    private static String execute(@NonNull Call call, @Nullable SearchRequest request) throws IOException {
        if (request != null) request.attach(call);
        try (Response response = call.execute()) {
            return response.body().string();
        } finally {
            if (request != null) request.detach(call);
        }
    }

    private static boolean isSpider(@NonNull Site site) {
        return site.getType() == 3;
    }

    private static String ac(int type) {
        return type == 0 ? "videolist" : "detail";
    }

    @NonNull
    public static Result homeContent(@NonNull Site site) throws Exception {
        if (isSpider(site)) {
            Spider spider = site.recent().spider();
            boolean crash = Prefers.getBoolean("crash");
            String home = crash ? "" : spider.homeContent(true);
            String video = crash ? "" : spider.homeVideoContent();
            Prefers.put("crash", false);
            SpiderDebug.log("home", home);
            SpiderDebug.log("homeVideo", video);
            Result result = Result.fromJson(home);
            List<Vod> list = Result.fromJson(video).getList();
            if (!list.isEmpty()) result.setList(list);
            setTypes(site, result);
            return result;
        } else if (site.getType() == 4) {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("filter", "true");
            String homeContent = call(site.fetchExt(), params);
            SpiderDebug.log("home", homeContent);
            Result result = Result.fromJson(homeContent);
            setTypes(site, result);
            return result;
        } else {
            try (Response response = OkHttp.newCall(site.getApi(), site.getHeader()).execute()) {
                String homeContent = response.body().string();
                SpiderDebug.log("home", homeContent);
                Result result = Result.fromType(site.getType(), homeContent);
                fetchPic(site, result);
                setTypes(site, result);
                return result;
            }
        }
    }

    @NonNull
    public static Result categoryContent(@NonNull String key, @NonNull String tid, @NonNull String page, boolean filter, @NonNull HashMap<String, String> extend) throws Exception {
        SpiderDebug.log("category", "key=%s,tid=%s,page=%s,filter=%s,extend=%s", key, tid, page, filter, extend);
        Site site = VodConfig.get().getSite(key);
        if (isSpider(site)) {
            String categoryContent = site.recent().spider().categoryContent(tid, page, filter, extend);
            SpiderDebug.log("category", categoryContent);
            return Result.fromJson(categoryContent);
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            if (site.getType() == 1 && !extend.isEmpty()) params.put("f", App.gson().toJson(extend));
            if (site.getType() == 4) params.put("ext", Util.base64(App.gson().toJson(extend), Util.URL_SAFE));
            params.put("ac", ac(site.getType()));
            params.put("t", tid);
            params.put("pg", page);
            String categoryContent = call(site, params);
            SpiderDebug.log("category", categoryContent);
            return Result.fromType(site.getType(), categoryContent);
        }
    }

    @NonNull
    public static Result detailContent(@NonNull String key, @NonNull String id) throws Exception {
        SpiderDebug.log("detail", "key=%s,id=%s", key, safeId(id));
        Site site = VodConfig.get().getSite(key);
        if (site.isEmpty() && PUSH.equals(key)) {
            Vod vod = new Vod();
            vod.setId(id);
            vod.setName(id);
            vod.setPlayUrl(id);
            vod.setPlayFrom(ResUtil.getString(R.string.push));
            vod.setPic(ResUtil.getString(R.string.push_image));
            Source.get().parse(vod.setFlags());
            return Result.vod(vod);
        } else if (isSpider(site)) {
            var spider = site.recent().spider();
            com.fongmi.android.tv.ui.dialog.SourceActionUi.bind(spider);
            String detailContent = spider.detailContent(Arrays.asList(id));
            SpiderDebug.log("detail", detailContent);
            Result result = Result.fromJson(detailContent);
            Source.get().parse(result.getVod().setFlags());
            return result;
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("ac", ac(site.getType()));
            params.put("ids", id);
            String detailContent = call(site, params);
            SpiderDebug.log("detail", detailContent);
            Result result = Result.fromType(site.getType(), detailContent);
            Source.get().parse(result.getVod().setFlags());
            return result;
        }
    }

    @NonNull
    public static Result playerContent(@NonNull String key, @NonNull String flag, @NonNull String id) throws Exception {
        return playerContent(Source.get().beginResolve(), key, flag, id);
    }

    /** Resolves only the source response. Speculation must not stop the active native extractor. */
    @NonNull
    public static Result preloadContent(String key, String flag, String id) throws Exception {
        return playerContent(null, key, flag, id);
    }

    @NonNull
    public static Result playerContent(@Nullable Source.ResolveRequest resolveRequest, @NonNull String key, @NonNull String flag, @NonNull String id) throws Exception {
        SpiderDebug.log("player", "key=%s,flag=%s,id=%s", key, flag, safeId(id));
        Site site = VodConfig.get().getSite(key);
        Source source = Source.get();
        if (site.getType() == 3) {
            Spider spider = site.recent().spider();
            String playerContent = spider.playerContent(flag, id, VodConfig.get().getFlags());
            Result result = Result.fromJson(playerContent);
            if (result.getFlag().isEmpty()) result.setFlag(flag);
            if (resolveRequest != null) result.setUrl(source.fetch(resolveRequest, result));
            finishPlayerResult(result, playerContent, spider);
            result.setHeader(site.getHeader());
            result.setKey(key);
            return withLocalSubtitles(result, id);
        } else if (site.getType() == 4) {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("play", id);
            params.put("flag", flag);
            String playerContent = call(site, params);
            Result result = Result.fromJson(playerContent);
            if (result.getFlag().isEmpty()) result.setFlag(flag);
            if (resolveRequest != null) result.setUrl(source.fetch(resolveRequest, result));
            finishPlayerResult(result, playerContent, null);
            result.setHeader(site.getHeader());
            return withLocalSubtitles(result, id);
        } else if (site.isEmpty() && "push_agent".equals(key)) {
            Result result = new Result();
            result.setUrl(id);
            result.setParse(0);
            result.setFlag(flag);
            if (resolveRequest != null) result.setUrl(source.fetch(resolveRequest, result));
            finishPlayerResult(result, null, null);
            return withLocalSubtitles(result, id);
        } else {
            Result result = new Result();
            result.setUrl(id);
            result.setFlag(flag);
            result.setHeader(site.getHeader());
            result.setPlayUrl(site.getPlayUrl());
            result.setParse(Sniffer.isVideoFormat(id) && result.getPlayUrl().isEmpty() ? 0 : 1);
            if (resolveRequest != null) result.setUrl(source.fetch(resolveRequest, result));
            finishPlayerResult(result, null, null);
            return withLocalSubtitles(result, id);
        }
    }

    private static String safeId(String id) {
        return id.trim().regionMatches(true, 0, "smb:", 0, 4) ? Auth.stripSmbUserInfo(Uri.parse(id.trim())).toString() : id;
    }

    private static void finishPlayerResult(Result result, @Nullable String raw, @Nullable Spider spider) {
        boolean smb = result.getUrl().captureSmbAuth();
        if (result.consumePlaybackReport(spider)) SpiderDebug.log("player", "parse=%d", result.getParse());
        else SpiderDebug.log("player", smb || raw == null ? result.toString() : raw);
    }

    private static Result withLocalSubtitles(Result result, String original) {
        if (!result.getSubs().isEmpty()) return result;
        List<Sub> subtitles = LocalSubtitleScanner.scan(App.get(), result.getUrl().v());
        // A local STRM may resolve to an HTTP target, while its sidecars remain beside the pointer.
        if (subtitles.isEmpty() && !original.equals(result.getUrl().v())) subtitles = LocalSubtitleScanner.scan(App.get(), original);
        result.setSubs(subtitles);
        return result;
    }

    @NonNull
    public static Result searchContent(@NonNull Site site, @NonNull String keyword, boolean quick, @NonNull String page) throws Exception {
        return searchContent(site, keyword, quick, page, null);
    }

    @NonNull
    public static Result searchContent(@NonNull Site site, @NonNull String keyword, boolean quick, @NonNull String page, @Nullable SearchRequest request) throws Exception {
        Result result = searchRawContent(site, keyword, quick, page, request);
        return SearchResultFilter.apply(result, keyword, quick ? 0 : BrowseExperienceSettings.getSearchFilterMode());
    }

    /** Poster selection supplies its own aliases/year; do not discard those candidates first. */
    @NonNull
    public static Result searchRawContent(@NonNull Site site, @NonNull String keyword, boolean quick, @NonNull String page) throws Exception {
        return searchRawContent(site, keyword, quick, page, null);
    }

    @NonNull
    public static Result searchRawContent(@NonNull Site site, @NonNull String keyword, boolean quick, @NonNull String page, @Nullable SearchRequest request) throws Exception {
        if (request != null) request.checkCancelled();
        SpiderDebug.log("search", "site=%s,keyword=%s,quick=%s,page=%s", site.getName(), keyword, quick, page);
        boolean hasPage = !page.equals("1");
        Result result;
        if (isSpider(site)) {
            String searchContent = hasPage ? site.spider().searchContent(keyword, quick, page) : site.spider().searchContent(keyword, quick);
            SpiderDebug.log("search", searchContent);
            result = Result.fromJson(searchContent);
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("wd", keyword);
            params.put("quick", String.valueOf(quick));
            params.put("extend", "");
            if (hasPage) params.put("pg", page);
            String searchContent = call(site, params, request);
            SpiderDebug.log("search", searchContent);
            result = fetchPic(site, Result.fromType(site.getType(), searchContent), request);
        }
        if (request != null) request.checkCancelled();
        for (Vod vod : result.getList()) vod.setSite(site);
        return result;
    }

    @NonNull
    public static Result action(@NonNull String key, @NonNull String action) throws Exception {
        Site site = VodConfig.get().getSite(key);
        SpiderDebug.log("action", "key=%s,action=%s", key, action);
        if (site.getType() == 3) {
            var spider = site.recent().spider();
            com.fongmi.android.tv.ui.dialog.SourceActionUi.bind(spider);
            return Result.fromJson(spider.action(action));
        }
        if (site.getType() == 4) return Result.fromJson(OkHttp.string(action));
        return Result.empty();
    }

    @NonNull
    public static Result fetchPic(@NonNull Site site, @NonNull Result result) throws Exception {
        return fetchPic(site, result, null);
    }

    @NonNull
    private static Result fetchPic(@NonNull Site site, @NonNull Result result, @Nullable SearchRequest request) throws Exception {
        if (request != null) request.checkCancelled();
        if (site.getType() > 2 || result.getList().isEmpty() || !result.getVod().getPic().isEmpty()) return result;
        ArrayList<String> ids = new ArrayList<>();
        boolean empty = site.getCategories().isEmpty();
        for (Vod item : result.getList()) if (empty || site.getCategories().contains(item.getTypeName())) ids.add(item.getId());
        if (ids.isEmpty()) return result.clear();
        ArrayMap<String, String> params = new ArrayMap<>();
        params.put("ac", ac(site.getType()));
        params.put("ids", TextUtils.join(",", ids));
        String content = execute(OkHttp.newCall(site.getApi(), site.getHeader(), params), request);
        result.setList(Result.fromType(site.getType(), content).getList());
        return result;
    }

    /** Cancels only the built-in HTTP calls belonging to one media-library search. */
    public static final class SearchRequest {

        private final Set<Call> calls = new HashSet<>();
        private boolean cancelled;

        synchronized void checkCancelled() {
            if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }

        synchronized void attach(Call call) {
            if (cancelled || Thread.currentThread().isInterrupted()) {
                call.cancel();
                throw new CancellationException();
            }
            calls.add(call);
        }

        synchronized void detach(Call call) {
            calls.remove(call);
        }

        public void cancel() {
            List<Call> pending;
            synchronized (this) {
                cancelled = true;
                pending = new ArrayList<>(calls);
                calls.clear();
            }
            for (Call call : pending) call.cancel();
        }
    }

    private static void setTypes(@NonNull Site site, @NonNull Result result) {
        result.getTypes().stream().filter(type -> result.getFilters().containsKey(type.getTypeId())).forEach(type -> type.setFilters(result.getFilters().get(type.getTypeId())));
        if (site.getCategories().isEmpty()) return;
        Map<String, Class> typeByName = new HashMap<>();
        result.getTypes().forEach(type -> typeByName.put(type.getTypeName(), type));
        List<Class> types = site.getCategories().stream().map(typeByName::get).filter(Objects::nonNull).toList();
        if (!types.isEmpty()) result.setTypes(types);
    }
}
