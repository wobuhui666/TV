package com.fongmi.android.tv.player.skip;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.utils.TmdbEndpoint;
import com.fongmi.android.tv.utils.TmdbNetwork;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** AniSkip fallback guarded by an exact TMDB episode to TVDB episode crosswalk. */
final class AniSkipApi {

    private static final int MAX_BODY_BYTES = 512 * 1024;
    private static final int MAX_MAL_CANDIDATES = 4;
    private static final long LOOKUP_BUDGET_MS = 15_000;
    private static final String ANILIST = "https://graphql.anilist.co/";
    private static final String ANIZIP = "https://api.ani.zip/mappings";
    private static final String ANISKIP = "https://api.aniskip.com/v2/skip-times";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private static final Pattern SEASON_SUFFIX = Pattern.compile("(?i)(?:\\s+season\\s*[0-9]{1,3}|\\s+s[0-9]{1,3}|\\s*第[零〇一二两三四五六七八九十百0-9]{1,4}季)$");

    private final Object lock = new Object();
    private final String tmdbApiKey;
    private final String tmdbApiBase;
    private final String aniListUrl;
    private final String aniZipUrl;
    private final String aniSkipUrl;
    private final Function<Request, Call> tmdbCallFactory;
    private final Function<Request, Call> serviceCallFactory;
    private final long lookupTimeoutMs;
    private Call activeCall;
    private volatile boolean cancelled;

    AniSkipApi() {
        this(BuildConfig.TMDB_API_KEY, TmdbEndpoint.getApiBase(), ANILIST, ANIZIP, ANISKIP,
                TmdbNetwork::newCall, request -> OkHttp.trustedClient().newCall(request), LOOKUP_BUDGET_MS);
    }

    AniSkipApi(@Nullable String tmdbApiKey, String tmdbApiBase, String aniListUrl, String aniZipUrl,
               String aniSkipUrl, Function<Request, Call> tmdbCallFactory,
               Function<Request, Call> serviceCallFactory, long lookupTimeoutMs) {
        this.tmdbApiKey = safe(tmdbApiKey);
        this.tmdbApiBase = tmdbApiBase.endsWith("/") ? tmdbApiBase : tmdbApiBase + "/";
        this.aniListUrl = aniListUrl;
        this.aniZipUrl = aniZipUrl;
        this.aniSkipUrl = aniSkipUrl;
        this.tmdbCallFactory = tmdbCallFactory;
        this.serviceCallFactory = serviceCallFactory;
        this.lookupTimeoutMs = lookupTimeoutMs;
    }

    static boolean isAnimeType(String value) {
        String type = normalize(value).toLowerCase(Locale.ROOT);
        return type.contains("动漫") || type.contains("动画") || type.matches(".*\\banime\\b.*");
    }

    List<SkipSegment> fetch(EpisodeIdentity identity, String typeName, String sourceYear, long durationMs) {
        if (cancelled || identity == null || identity.isMovie() || !isAnimeType(typeName)
                || tmdbApiKey.isEmpty() || durationMs <= 0) return List.of();
        long deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(lookupTimeoutMs);
        try {
            JsonObject episode = get(tmdbCallFactory, tmdbEpisodeRequest(identity), deadlineNs);
            if (!matchesEpisode(episode, identity)) return List.of();
            long tvdbEpisodeId = integer(object(episode, "external_ids"), "tvdb_id");
            if (tvdbEpisodeId <= 0) return List.of();
            String airYear = firstYear(string(episode, "air_date"));

            JsonObject series = get(tmdbCallFactory, tmdbSeriesRequest(identity), deadlineNs);
            if (integer(series, "id") != identity.tmdbId() || !isAnimation(series)) return List.of();
            String title = firstNonEmpty(string(series, "original_name"), string(series, "name"));
            if (title.isEmpty()) return List.of();

            List<Long> candidates = animeCandidates(title, firstYear(sourceYear), airYear, deadlineNs);
            if (candidates.isEmpty() || candidates.size() > MAX_MAL_CANDIDATES) return List.of();
            List<AnimeEpisode> matches = new ArrayList<>();
            for (long malId : candidates) {
                if (cancelled) return List.of();
                AnimeEpisode mapped = crosswalk(malId, identity, tvdbEpisodeId, deadlineNs);
                if (mapped != null) matches.add(mapped);
                if (matches.size() > 1) return List.of();
            }
            if (matches.size() != 1 || cancelled) return List.of();
            JsonObject result = get(serviceCallFactory, aniSkipRequest(matches.get(0)), deadlineNs);
            return cancelled ? List.of() : CommunitySkipParser.aniSkip(result, matches.get(0).malId(),
                    matches.get(0).episodeNumber(), durationMs);
        } catch (IOException | RuntimeException ignored) {
            return List.of();
        }
    }

    void cancel() {
        synchronized (lock) {
            cancelled = true;
            if (activeCall != null) activeCall.cancel();
            activeCall = null;
        }
    }

    private Request tmdbEpisodeRequest(EpisodeIdentity identity) {
        HttpUrl url = HttpUrl.parse(tmdbApiBase + "tv/" + identity.tmdbId() + "/season/" + identity.season()
                + "/episode/" + identity.episode());
        if (url == null) throw new IllegalArgumentException("Invalid TMDB episode route");
        return new Request.Builder().url(url.newBuilder().addQueryParameter("api_key", tmdbApiKey)
                .addQueryParameter("language", "en-US").addQueryParameter("append_to_response", "external_ids").build())
                .header("Accept", "application/json").build();
    }

    private Request tmdbSeriesRequest(EpisodeIdentity identity) {
        HttpUrl url = HttpUrl.parse(tmdbApiBase + "tv/" + identity.tmdbId());
        if (url == null) throw new IllegalArgumentException("Invalid TMDB series route");
        return new Request.Builder().url(url.newBuilder().addQueryParameter("api_key", tmdbApiKey)
                .addQueryParameter("language", "en-US").build()).header("Accept", "application/json").build();
    }

    private List<Long> animeCandidates(String title, String sourceYear, String airYear, long deadlineNs) throws IOException {
        Set<Integer> years = new LinkedHashSet<>();
        addYear(years, sourceYear);
        addYear(years, airYear);
        if (firstYear(sourceYear).isEmpty()) addPreviousYear(years, airYear);
        if (years.isEmpty()) return List.of();
        Set<Long> result = new LinkedHashSet<>();
        for (int year : years) {
            if (cancelled || remainingMs(deadlineNs) <= 0) return List.of();
            JsonObject page = get(serviceCallFactory, aniListRequest(title, year), deadlineNs);
            JsonObject pageData = object(object(page, "data"), "Page");
            JsonArray entries = array(pageData, "media");
            if (entries == null) return List.of();
            for (JsonElement element : entries) {
                if (!element.isJsonObject()) return List.of();
                JsonObject candidate = element.getAsJsonObject();
                if (!"TV".equals(string(candidate, "format")) || integer(candidate, "seasonYear") != year) continue;
                long malId = integer(candidate, "idMal");
                if (malId > 0) result.add(malId);
            }
            if (result.size() > MAX_MAL_CANDIDATES) return List.of();
        }
        return List.copyOf(result);
    }

    private AnimeEpisode crosswalk(long malId, EpisodeIdentity identity, long tvdbEpisodeId, long deadlineNs) throws IOException {
        JsonObject mapping = get(serviceCallFactory, aniZipRequest(malId), deadlineNs);
        JsonObject ids = object(mapping, "mappings");
        if (integer(ids, "mal_id") != malId || !Long.toString(identity.tmdbId()).equals(string(ids, "themoviedb_id"))) return null;
        long tvdbShowId = integer(ids, "thetvdb_id");
        if (tvdbShowId <= 0) return null;
        JsonObject episodes = object(mapping, "episodes");
        if (episodes == null) return null;
        AnimeEpisode selected = null;
        for (Map.Entry<String, JsonElement> entry : episodes.entrySet()) {
            if (!entry.getValue().isJsonObject()) return null;
            JsonObject episode = entry.getValue().getAsJsonObject();
            if (integer(episode, "tvdbId") != tvdbEpisodeId) continue;
            long season = integer(episode, "seasonNumber");
            long number = integer(episode, "episodeNumber");
            long show = integer(episode, "tvdbShowId");
            if (season <= 0 || season > 999 || number <= 0 || number > 9999 || show != tvdbShowId) return null;
            if (selected != null) return null;
            selected = new AnimeEpisode(malId, (int) number);
        }
        return selected;
    }

    private Request aniListRequest(String title, int year) {
        String query = "query($search:String!,$year:Int!){Page(perPage:20){media(search:$search,type:ANIME,format:TV,seasonYear:$year){idMal format seasonYear}}}";
        JsonObject body = new JsonObject();
        body.addProperty("query", query);
        JsonObject variables = new JsonObject();
        variables.addProperty("search", stripSeason(normalize(title)));
        variables.addProperty("year", year);
        body.add("variables", variables);
        return post(aniListUrl, body);
    }

    private Request aniZipRequest(long malId) {
        HttpUrl base = HttpUrl.parse(aniZipUrl);
        if (base == null) throw new IllegalArgumentException("Invalid ani.zip endpoint");
        return request(base.newBuilder().addQueryParameter("mal_id", Long.toString(malId)).build());
    }

    private Request aniSkipRequest(AnimeEpisode episode) {
        HttpUrl base = HttpUrl.parse(aniSkipUrl);
        if (base == null) throw new IllegalArgumentException("Invalid AniSkip endpoint");
        HttpUrl url = base.newBuilder().addPathSegment(Long.toString(episode.malId()))
                .addPathSegment(Integer.toString(episode.episodeNumber()))
                .addQueryParameter("types", "op").addQueryParameter("types", "ed")
                .addQueryParameter("episodeLength", "0").build();
        return request(url);
    }

    private JsonObject get(Function<Request, Call> factory, Request request, long deadlineNs) throws IOException {
        return execute(factory, request, deadlineNs);
    }

    private JsonObject execute(Function<Request, Call> factory, Request request, long deadlineNs) throws IOException {
        long timeout = Math.min(2_000, remainingMs(deadlineNs));
        if (cancelled || timeout <= 0) throw new IOException("AniSkip lookup timed out");
        Call call = factory.apply(request);
        call.timeout().timeout(timeout, TimeUnit.MILLISECONDS);
        synchronized (lock) {
            if (cancelled) {
                call.cancel();
                throw new IOException("AniSkip lookup cancelled");
            }
            activeCall = call;
        }
        try (Response response = call.execute()) {
            if (cancelled) throw new IOException("AniSkip lookup cancelled");
            ResponseBody responseBody = response.body();
            if (!response.isSuccessful() || responseBody == null || responseBody.contentLength() > MAX_BODY_BYTES
                    || responseBody.source().request(MAX_BODY_BYTES + 1)) throw new IOException("AniSkip metadata unavailable");
            JsonElement parsed;
            try {
                parsed = Json.parse(responseBody.source().readUtf8());
            } catch (RuntimeException error) {
                throw new IOException("Invalid AniSkip metadata", error);
            }
            if (!parsed.isJsonObject()) throw new IOException("Invalid AniSkip metadata");
            return parsed.getAsJsonObject();
        } finally {
            synchronized (lock) {
                if (activeCall == call) activeCall = null;
            }
        }
    }

    private Request post(String url, JsonObject body) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) throw new IllegalArgumentException("Invalid AniList endpoint");
        return new Request.Builder().url(parsed).header("Accept", "application/json")
                .post(RequestBody.create(body.toString(), JSON_TYPE)).build();
    }

    private static Request request(HttpUrl url) {
        return new Request.Builder().url(url).header("Accept", "application/json")
                .header("User-Agent", "TV-AniSkip/1.0").build();
    }

    private static boolean matchesEpisode(JsonObject episode, EpisodeIdentity identity) {
        JsonElement showId = episode == null ? null : episode.get("show_id");
        boolean matchingShow = showId == null || showId.isJsonNull() || integer(episode, "show_id") == identity.tmdbId();
        return integer(episode, "id") > 0 && matchingShow
                && integer(episode, "season_number") == identity.season()
                && integer(episode, "episode_number") == identity.episode()
                && string(episode, "air_date").matches("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    }

    private static boolean isAnimation(JsonObject series) {
        JsonArray genres = array(series, "genres");
        if (genres == null) return false;
        for (JsonElement item : genres) {
            if (!item.isJsonObject()) continue;
            JsonObject genre = item.getAsJsonObject();
            if (integer(genre, "id") == 16 || string(genre, "name").equalsIgnoreCase("animation")
                    || string(genre, "name").contains("动画")) return true;
        }
        return false;
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static long integer(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
        try { return value.getAsBigDecimal().longValueExact(); }
        catch (RuntimeException ignored) { return -1; }
    }

    private static void addYear(Set<Integer> years, String value) {
        if (value != null && value.matches("(?:19|20)[0-9]{2}")) years.add(Integer.parseInt(value));
    }

    private static void addPreviousYear(Set<Integer> years, String value) {
        if (value == null || !value.matches("(?:19|20)[0-9]{2}")) return;
        int year = Integer.parseInt(value) - 1;
        if (year >= 1900) years.add(year);
    }

    private static String firstYear(String value) {
        Matcher matcher = Pattern.compile("(?<![0-9])(?:19|20)[0-9]{2}(?![0-9])").matcher(safe(value));
        return matcher.find() ? matcher.group() : "";
    }

    private static String stripSeason(String title) {
        String current = title;
        for (int i = 0; i < 4; i++) {
            String next = SEASON_SUFFIX.matcher(current).replaceFirst("").trim();
            if (next.equals(current)) return current;
            current = next;
        }
        return current;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(safe(value), Normalizer.Form.NFKC).trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static long remainingMs(long deadlineNs) {
        return TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime());
    }

    private static String firstNonEmpty(String first, String second) {
        return first.isEmpty() ? second : first;
    }

    private record AnimeEpisode(long malId, int episodeNumber) { }
}
