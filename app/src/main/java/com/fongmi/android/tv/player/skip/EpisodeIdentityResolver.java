package com.fongmi.android.tv.player.skip;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.DiscoverMediaKey;
import com.fongmi.android.tv.source.EpisodeLabel;
import com.fongmi.android.tv.source.EpisodeLabelParser;
import com.fongmi.android.tv.utils.TmdbEndpoint;
import com.fongmi.android.tv.utils.TmdbNetwork;
import com.github.catvod.utils.Trans;
import com.github.catvod.utils.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import okhttp3.Request;
import okhttp3.Response;

/** Runs on a worker; ambiguous titles, seasons, and split episodes leave playback unchanged. */
public final class EpisodeIdentityResolver {

    private static final String NUMBER = "[零〇一二两三四五六七八九十百0-9]{1,6}";
    private static final Pattern SEASON = Pattern.compile("(?i)(?<![a-z0-9])(?:season\\s*|s)([0-9]{1,3})(?![0-9])|第\\s*(" + NUMBER + ")\\s*季");
    private static final Pattern UNSUPPORTED = Pattern.compile("(?i)预告|花絮|合集|全集|trailer|preview|teaser|\\bpart\\s*[0-9]|第\\s*" + NUMBER + "\\s*部分|[上中下](?:部分|半|集|部|篇){0,2}[\\s\\]）)]*$|(?:[零〇一二两三四五六七八九十百0-9]|[集话])\\s*[-~至到+、,/&]\\s*(?:e|ep|第)?\\s*[零〇一二两三四五六七八九十百0-9]|e[0-9]+\\s*e[0-9]+");
    private static final Pattern YEAR = Pattern.compile("(?<![0-9])(?:19|20)[0-9]{2}(?![0-9])");
    // Only a standalone broadcast date, optionally accompanied by the source's issue number.
    private static final Pattern DATE_LABEL = Pattern.compile("(?:第\\s*)?(?:[0-9]{8}|[0-9]{4}[- ./_][0-9]{1,2}[- ./_][0-9]{1,2}|[0-9]{4}年[0-9]{1,2}月[0-9]{1,2}日)\\s*期?(?:\\s*第\\s*" + NUMBER + "\\s*期)?(?:\\s*正片)?");
    private static final Pattern MOVIE = Pattern.compile("(?i)电影|movie|film");
    private static final long CACHE_TTL_MS = TimeUnit.HOURS.toMillis(6);
    private static final Map<String, CacheEntry> CACHE = new LinkedHashMap<>(16, 0.75f, true);

    private final String apiKey;
    private final String apiBase;
    private final Function<Request, Call> callFactory;
    private final long lookupTimeoutNs;
    private volatile boolean cancelled;
    private long deadlineNs;
    private Call activeCall;

    public EpisodeIdentityResolver(@Nullable String apiKey) {
        this(apiKey, TmdbEndpoint.getApiBase(), TmdbNetwork::newCall);
    }

    EpisodeIdentityResolver(@Nullable String apiKey, String apiBase, Function<Request, Call> callFactory) {
        // First-use DNS and TLS setup is noticeably slower on TV boxes than on phones.
        // Keep one bounded budget while allowing a cold connection to finish.
        this(apiKey, apiBase, callFactory, 15_000);
    }

    EpisodeIdentityResolver(@Nullable String apiKey, String apiBase, Function<Request, Call> callFactory, long lookupTimeoutMs) {
        this.apiKey = safe(apiKey);
        this.apiBase = apiBase.endsWith("/") ? apiBase : apiBase + "/";
        this.callFactory = callFactory;
        this.lookupTimeoutNs = TimeUnit.MILLISECONDS.toNanos(lookupTimeoutMs);
    }

    @Nullable
    public EpisodeIdentity resolve(String vodId, String title, String year, String typeName, String episodeName) throws IOException {
        return resolve(vodId, title, year, typeName, episodeName, true);
    }

    public static boolean isMovie(String vodId, String typeName) {
        DiscoverMediaKey key = DiscoverMediaKey.parse(vodId);
        return key == null ? MOVIE.matcher(normalize(typeName)).find() : key.isMovie();
    }

    @Nullable
    public EpisodeIdentity resolve(String vodId, String title, String year, String typeName, String episodeName, boolean reliableEpisodeLabel) throws IOException {
        return resolve(vodId, title, year, typeName, episodeName, reliableEpisodeLabel, 0);
    }

    @Nullable
    public EpisodeIdentity resolve(String vodId, String title, String year, String typeName, String episodeName,
                                   boolean reliableEpisodeLabel, int continuousEpisodeCount) throws IOException {
        deadlineNs = System.nanoTime() + lookupTimeoutNs;
        DiscoverMediaKey mediaKey = DiscoverMediaKey.parse(vodId);
        if (cancelled) return null;
        if (isMovie(vodId, typeName)) {
            if (UNSUPPORTED.matcher(normalize(episodeName)).find()) return null;
            return resolveMovie(mediaKey == null ? 0 : mediaKey.getId(), title, year);
        }
        if (!reliableEpisodeLabel) return null;
        long explicitId = mediaKey == null ? 0 : mediaKey.getId();
        String targetYear = firstYear(year);
        if (targetYear.isEmpty()) targetYear = firstYear(title);
        ParsedEpisode parsed = parseEpisode(title, episodeName);
        if (parsed == null) {
            return resolveDateEpisode(explicitId, title, targetYear, episodeName);
        }
        EpisodeIdentity explicit = explicitId > 0 && parsed.season() != null
                ? new EpisodeIdentity(explicitId, parsed.season(), parsed.episode()) : null;
        if (apiKey.isEmpty()) return explicit;
        if (explicitId > 0) {
            JsonObject detail;
            try {
                detail = get("tv/" + explicitId, null, true);
            } catch (IOException error) {
                if (cancelled) return null;
                // An explicit canonical TMDB id plus explicit season/episode remains usable offline.
                return explicit;
            }
            // Once the detail rules out the given coordinates, never restore them on a group timeout.
            return cancelled ? null : identityFromDetail(detail, explicitId, parsed, targetYear, false, continuousEpisodeCount);
        }
        if (targetYear.isEmpty() || parsed.queryTitle().isEmpty()) return null;
        Metadata search = getMetadata("search/tv", parsed.queryTitle(), false);
        if (search.searchTitle() != null) parsed = new ParsedEpisode(search.searchTitle(), parsed.season(), parsed.episode());
        List<Long> candidates = matchingCandidates(search.body(), parsed.queryTitle(), targetYear, parsed.season());
        EpisodeIdentity found = null;
        // Do not make an unbounded sequence of requests for a common title.
        if (candidates.size() > 3) return null;
        for (long id : candidates) {
            if (cancelled) return null;
            EpisodeIdentity candidate = identityFromDetail(get("tv/" + id, null, true), id, parsed, targetYear, true, continuousEpisodeCount);
            if (candidate == null) continue;
            if (found != null && found.tmdbId() != candidate.tmdbId()) return null;
            found = candidate;
        }
        return cancelled ? null : found;
    }

    @Nullable
    private EpisodeIdentity resolveDateEpisode(long explicitId, String title, String year, String episodeName) throws IOException {
        String name = normalize(episodeName);
        if (cancelled || apiKey.isEmpty() || !DATE_LABEL.matcher(name).matches()) return null;
        EpisodeLabel label = EpisodeLabelParser.parse(name);
        EpisodeLabel show = EpisodeLabelParser.parse(normalize(title));
        if (!label.hasAirDate() || label.isAmbiguous() || !label.variant().isEmpty() || show.isAmbiguous()
                || show.season() != null && show.season() <= 0) return null;
        String query = queryTitle(normalize(title));
        long id = explicitId;
        if (id == 0) {
            if (query.isEmpty()) return null;
            Metadata search = getMetadata("search/tv", query, false);
            if (search.searchTitle() != null) query = search.searchTitle();
            List<Long> candidates = matchingTitleCandidates(search.body(), query, "");
            if (candidates.size() != 1 || cancelled) return null;
            id = candidates.get(0);
        }
        JsonObject detail = get("tv/" + id, null, true);
        if (integer(detail, "id") != id || explicitId == 0 && !matchesTitle(detail, normalizedTitle(query))) return null;
        if (!year.isEmpty() && !year.equals(firstYear(string(detail, "first_air_date")))
                && !year.equals(firstYear(label.airDate()))) return null;
        JsonObject season = seasonForDate(detail, show.season(), label.airDate());
        if (season == null) return null;
        int number = (int) integer(season, "season_number");
        JsonObject data = get("tv/" + id + "/season/" + number, null, false);
        JsonArray episodes = array(data, "episodes");
        if (integer(data, "season_number") != number || episodes == null
                || episodes.size() != integer(season, "episode_count")) return null;
        int match = 0;
        for (JsonElement element : episodes) {
            if (!element.isJsonObject()) return null;
            JsonObject episode = element.getAsJsonObject();
            if (!label.airDate().equals(string(episode, "air_date"))) continue;
            long index = integer(episode, "episode_number");
            if (match != 0 || index <= 0 || index > episodes.size()
                    || episode.has("season_number") && integer(episode, "season_number") != number) return null;
            match = (int) index;
        }
        return cancelled || match == 0 ? null : identityFromDetail(detail, id, new ParsedEpisode(query, number, match), "", false);
    }

    @Nullable
    private static JsonObject seasonForDate(JsonObject detail, @Nullable Integer requested, String date) {
        JsonArray seasons = array(detail, "seasons");
        if (seasons == null) return null;
        JsonObject candidate = null;
        String previous = "";
        long previousNumber = 0;
        for (JsonElement element : seasons) {
            if (!element.isJsonObject()) return null;
            JsonObject season = element.getAsJsonObject();
            long number = integer(season, "season_number");
            long count = integer(season, "episode_count");
            if (number == 0 || count == 0 || requested != null && number != requested) continue;
            String airDate = string(season, "air_date");
            if (number <= previousNumber || number > 999 || count < 0 || count > 9999 || !validDate(airDate)
                    || airDate.compareTo(previous) <= 0) return null;
            previous = airDate;
            previousNumber = number;
            if (airDate.compareTo(date) <= 0) candidate = season;
        }
        return candidate;
    }

    @Nullable
    private EpisodeIdentity resolveMovie(long explicitId, String title, String year) throws IOException {
        EpisodeIdentity explicit = explicitId > 0 ? EpisodeIdentity.movie(explicitId, "") : null;
        if (apiKey.isEmpty()) return explicit;
        if (explicitId > 0) {
            try {
                return movieFromDetail(get("movie/" + explicitId, null, true), explicitId, "", "", false);
            } catch (IOException error) {
                return cancelled ? null : explicit;
            }
        }
        String targetYear = firstYear(year);
        if (targetYear.isEmpty()) targetYear = firstYear(title);
        String query = normalize(title).replaceAll("[（(](?:19|20)[0-9]{2}[）)]\\s*$", "").trim();
        if (query.isEmpty() || targetYear.isEmpty()) return null;
        Metadata search = getMetadata("search/movie", query, false);
        if (search.searchTitle() != null) query = search.searchTitle();
        List<Long> candidates = matchingMovieCandidates(search.body(), query, targetYear);
        if (candidates.size() != 1 || cancelled) return null;
        long id = candidates.get(0);
        return movieFromDetail(get("movie/" + id, null, true), id, query, targetYear, true);
    }

    @Nullable
    private EpisodeIdentity movieFromDetail(JsonObject detail, long expectedId, String title, String year, boolean verifyTitle) {
        if (cancelled || integer(detail, "id") != expectedId) return null;
        if (verifyTitle && (!year.equals(firstYear(string(detail, "release_date")))
                || !normalizedTitle(title).equals(normalizedTitle(string(detail, "title")))
                && !normalizedTitle(title).equals(normalizedTitle(string(detail, "original_title"))))) return null;
        JsonObject external = object(detail, "external_ids");
        String imdb = external == null ? string(detail, "imdb_id") : string(external, "imdb_id");
        return EpisodeIdentity.movie(expectedId, imdb);
    }

    public synchronized void cancel() {
        cancelled = true;
        if (activeCall != null) activeCall.cancel();
        activeCall = null;
    }

    private JsonObject get(String path, @Nullable String query, boolean externalIds) throws IOException {
        return getMetadata(path, query, externalIds).body();
    }

    private Metadata getMetadata(String path, @Nullable String query, boolean externalIds) throws IOException {
        if (cancelled) throw new IOException("Lookup cancelled");
        HttpUrl url = HttpUrl.parse(apiBase + path);
        if (url == null) throw new IOException("Invalid metadata endpoint");
        HttpUrl.Builder builder = url.newBuilder().addQueryParameter("api_key", apiKey)
                .addQueryParameter("language", "zh-CN");
        if (query != null) builder.addQueryParameter("query", query).addQueryParameter("include_adult", "false");
        if (externalIds) builder.addQueryParameter("append_to_response", path.startsWith("tv/") ? "external_ids,episode_groups" : "external_ids");
        HttpUrl requestUrl = builder.build();
        // Include the route and credential in the private cache key, never in logs.
        String cacheKey = requestUrl.toString();
        synchronized (CACHE) {
            CacheEntry cached = CACHE.get(cacheKey);
            if (cached != null && cached.expiresAt() > System.currentTimeMillis())
                return new Metadata(Json.copy(cached.body()), cached.searchTitle());
            CACHE.remove(cacheKey);
        }
        Call call = callFactory.apply(new Request.Builder().url(requestUrl).build());
        long remainingNs = deadlineNs - System.nanoTime();
        if (remainingNs <= 0) throw new IOException("Metadata lookup timed out");
        call.timeout().timeout(remainingNs, TimeUnit.NANOSECONDS);
        synchronized (this) {
            if (cancelled) {
                call.cancel();
                throw new IOException("Lookup cancelled");
            }
            activeCall = call;
        }
        try (Response response = call.execute()) {
            if (cancelled) throw new IOException("Lookup cancelled");
            if (!response.isSuccessful() || response.body() == null) throw new IOException("Metadata unavailable");
            if (response.body().contentLength() > 512 * 1024) throw new IOException("Metadata too large");
            if (response.body().source().request(512 * 1024 + 1)) throw new IOException("Metadata too large");
            String body = response.body().source().readUtf8();
            JsonElement element;
            try {
                element = Json.parse(body);
            } catch (RuntimeException error) {
                throw new IOException("Invalid metadata", error);
            }
            if (!element.isJsonObject()) throw new IOException("Invalid metadata");
            JsonObject result = element.getAsJsonObject();
            HttpUrl responseUrl = response.request().url();
            boolean selectedProxy = !"api.themoviedb.org".equals(requestUrl.host())
                    && requestUrl.scheme().equals(responseUrl.scheme()) && requestUrl.host().equals(responseUrl.host())
                    && requestUrl.port() == responseUrl.port();
            String searchTitle = selectedProxy && query != null
                    ? approvedSearchTitle(query, response.header("X-Tmdb-Query"), response.header("X-Title-Normalizer")) : null;
            synchronized (CACHE) {
                CACHE.put(cacheKey, new CacheEntry(Json.copy(result), searchTitle, System.currentTimeMillis() + CACHE_TTL_MS));
                while (CACHE.size() > 64) CACHE.remove(CACHE.keySet().iterator().next());
            }
            return new Metadata(result, searchTitle);
        } finally {
            synchronized (this) {
                if (activeCall == call) activeCall = null;
            }
        }
    }

    /** A selected proxy may remove release labels; it may not replace or shorten the actual title. */
    @Nullable
    static String approvedSearchTitle(String query, @Nullable String encodedTitle, @Nullable String source) {
        if (encodedTitle == null || encodedTitle.length() > 4096
                || !"rules".equals(source) && !"primary".equals(source)
                && !"groq".equals(source) && !"workers-ai".equals(source)) return null;
        String title;
        try {
            title = URLDecoder.decode(encodedTitle, StandardCharsets.UTF_8.name());
        } catch (IllegalArgumentException | IOException error) {
            return null;
        }
        if (title.isEmpty() || title.length() > 256 || title.indexOf('\uFFFD') >= 0) return null;
        for (int index = 0; index < title.length(); index++) {
            char character = title.charAt(index);
            if (Character.isISOControl(character) || Character.getType(character) == Character.FORMAT) return null;
        }
        title = normalize(title);
        String expected = cleanSearchMetadata(query);
        String output = normalizedTitle(title);
        String cleanedOutput = title.replaceAll("\\s+", " ");
        if (output.isEmpty() || !normalizedTitle(query).contains(output)) return null;
        Matcher numbers = Pattern.compile("[0-9]+").matcher(expected);
        while (numbers.find()) if (!title.contains(numbers.group())) return null;
        if (expected.equalsIgnoreCase(cleanedOutput)) return title;
        if ("rules".equals(source) || output.length() < 2) return null;
        // Only explicit release/source wrappers provide evidence beyond the local metadata rules.
        expected = expected.replaceAll("^\\s*(?:\\[[^\\[\\]\\r\\n]{1,80}\\]|【[^【】\\r\\n]{1,80}】)\\s*", "")
                .replaceAll("\\s*(?:\\[[^\\[\\]\\r\\n]{1,80}\\]|【[^【】\\r\\n]{1,80}】)\\s*$", "")
                .replaceAll("^\\S{1,40}(?:影视|字幕组|资源)\\s+", "")
                .replaceAll("\\s+(?:在线观看|在线播放|下载)\\s*$", "").trim();
        return expected.equalsIgnoreCase(cleanedOutput) ? title : null;
    }

    private static String cleanSearchMetadata(String query) {
        String value = normalize(query)
                .replaceAll("[\\[(【]\\s*(?:19|20)[0-9]{2}\\s*[\\])】]", " ");
        value = SEASON.matcher(value).replaceAll(" ")
                .replaceAll("(?:更新(?:至)?|更至)\\s*(?:第\\s*)?" + NUMBER + "\\s*[集话期]?", " ")
                .replaceAll("第\\s*" + NUMBER + "\\s*[集话期]", " ")
                .replaceAll("(?i)(?<![a-z0-9])(?:s[0-9]{1,3}(?:[ ._-]*e[0-9]{1,4})?|(?:episode|ep|e)\\s*[0-9]{1,4})(?![a-z0-9])", " ")
                .replaceAll("(?i)(?<![a-z0-9])(?:[0-9]{3,4}[pi]|[48]k|uhd|fhd|hd|web[- .]?dl|webrip|blu[- .]?ray)(?![a-z0-9])", " ")
                .replaceAll("(?:中文字幕|中文配音|国语配音|粤语配音|国语版|粤语版|原声版|高清版)(?=$|[\\s\\])】])", " ")
                .replaceAll("(^|[\\s\\[(【])(?:国语|粤语|粤配|中配|原声|高清|更新|连载中|已完结|完结|大结局|全集|最新)(?=$|[\\s\\])】])", "$1")
                .replaceAll("[\\[(【]\\s*[\\])】]", " ").replaceAll("\\s+", " ").trim();
        return value.isEmpty() ? normalize(query) : value;
    }

    @Nullable
    static ParsedEpisode parseEpisode(String title, String episodeName) {
        String name = normalize(episodeName);
        String showTitle = normalize(title);
        if (name.isEmpty() || UNSUPPORTED.matcher(name).find()) return null;
        EpisodeLabel label = EpisodeLabelParser.parse(name);
        EpisodeLabel show = EpisodeLabelParser.parse(showTitle);
        // A source's issue number or air date does not establish a TMDB episode position.
        if (label.isVariety()) return null;
        if (label.isAmbiguous() || show.isAmbiguous()) return null;
        Integer season = label.season() == null ? show.season() : label.season();
        if (show.season() != null && label.season() != null && !show.season().equals(label.season())) return null;
        // A special can be identified by an explicit season zero in the show title.
        boolean titledSpecial = label.isSpecial() && season != null && season == 0
                && label.isSingleEpisode() && label.part().isEmpty() && !label.isPreview();
        if (!label.isApiSafe() && !titledSpecial) return null;
        if (label.number() == null || label.number() <= 0 || label.number() > 9999
                || season != null && season > 999) return null;
        return new ParsedEpisode(queryTitle(showTitle), season, label.number());
    }

    private static String queryTitle(String title) {
        return SEASON.matcher(title).replaceAll("").replaceAll("[（(](?:19|20)[0-9]{2}[）)]\\s*$", "").trim();
    }

    static List<Long> matchingCandidates(JsonObject search, String title, String year, @Nullable Integer season) {
        return matchingTitleCandidates(search, title, season == null || season <= 1 ? year : "");
    }

    private static boolean matchesTitle(JsonObject result, String normalized) {
        return normalized.equals(normalizedTitle(string(result, "name")))
                || normalized.equals(normalizedTitle(string(result, "original_name")));
    }

    private static List<Long> matchingTitleCandidates(JsonObject search, String title, String seriesYear) {
        List<Long> ids = new ArrayList<>();
        JsonArray results = array(search, "results");
        if (results == null) return ids;
        String normalized = normalizedTitle(title);
        if (normalized.isEmpty()) return ids;
        for (JsonElement element : results) {
            if (!element.isJsonObject()) continue;
            JsonObject result = element.getAsJsonObject();
            if (!matchesTitle(result, normalized)) continue;
            if (!seriesYear.isEmpty() && !seriesYear.equals(firstYear(string(result, "first_air_date")))) continue;
            long id = integer(result, "id");
            if (id > 0 && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    static List<Long> matchingMovieCandidates(JsonObject search, String title, String year) {
        List<Long> ids = new ArrayList<>();
        JsonArray results = array(search, "results");
        if (results == null) return ids;
        String normalizedTitle = normalizedTitle(title);
        for (JsonElement element : results) {
            if (!element.isJsonObject()) continue;
            JsonObject result = element.getAsJsonObject();
            if (!year.equals(firstYear(string(result, "release_date")))
                    || !normalizedTitle.equals(normalizedTitle(string(result, "title")))
                    && !normalizedTitle.equals(normalizedTitle(string(result, "original_title")))) continue;
            long id = integer(result, "id");
            if (id > 0 && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    @Nullable
    static EpisodeIdentity identityFromDetail(JsonObject detail, long expectedId, ParsedEpisode parsed, String year, boolean verifyTitle) {
        if (integer(detail, "id") != expectedId) return null;
        if (verifyTitle && !normalizedTitle(parsed.queryTitle()).equals(normalizedTitle(string(detail, "name")))
                && !normalizedTitle(parsed.queryTitle()).equals(normalizedTitle(string(detail, "original_name")))) return null;
        JsonArray seasons = array(detail, "seasons");
        if (seasons == null) return null;
        JsonObject selected = null;
        for (JsonElement element : seasons) {
            if (!element.isJsonObject()) continue;
            JsonObject candidate = element.getAsJsonObject();
            long season = integer(candidate, "season_number");
            long count = integer(candidate, "episode_count");
            if (count <= 0 || season < 0) continue;
            if (parsed.season() == null) {
                if (season == 0) continue;
                // Multiple normal seasons require an explicit season; never choose season one by default.
                if (selected != null) return null;
                selected = candidate;
            } else if (season == parsed.season()) {
                if (selected != null) return null;
                selected = candidate;
            }
        }
        if (selected == null || parsed.episode() > integer(selected, "episode_count")) return null;
        if (!year.isEmpty() && !year.equals(firstYear(string(selected, "air_date")))
                && !year.equals(firstYear(string(detail, "first_air_date")))) return null;
        JsonObject external = object(detail, "external_ids");
        String imdb = external == null ? "" : string(external, "imdb_id");
        return new EpisodeIdentity(expectedId, imdb, (int) integer(selected, "season_number"), parsed.episode());
    }

    @Nullable
    private EpisodeIdentity identityFromDetail(JsonObject detail, long expectedId, ParsedEpisode parsed, String year,
                                               boolean verifyTitle, int continuousEpisodeCount) throws IOException {
        String directYear = verifyTitle ? year : "";
        EpisodeIdentity direct = identityFromDetail(detail, expectedId, parsed, directYear, verifyTitle);
        if (direct != null) return direct;
        if (integer(detail, "id") != expectedId || verifyTitle && !matchesTitle(detail, normalizedTitle(parsed.queryTitle()))) return null;
        if (parsed.season() != null && parsed.season() <= 0) return null;
        if (parsed.season() == null && (continuousEpisodeCount <= 0 || continuousEpisodeCount > 9999
                || parsed.episode() > continuousEpisodeCount || !directYear.isEmpty()
                && !directYear.equals(firstYear(string(detail, "first_air_date"))))) return null;
        JsonArray seasons = array(detail, "seasons");
        if (seasons == null) return null;
        Map<Integer, Integer> seasonCounts = new HashMap<>();
        int maximumCount = 0;
        for (JsonElement element : seasons) {
            if (!element.isJsonObject()) return null;
            JsonObject season = element.getAsJsonObject();
            long number = integer(season, "season_number");
            long count = integer(season, "episode_count");
            if (number < 0 || number > 999 || count < 0 || count > 9999) return null;
            if (count == 0) continue;
            if (seasonCounts.put((int) number, (int) count) != null) return null;
            if (number > 0) maximumCount = Math.max(maximumCount, (int) count);
        }
        JsonObject episodeGroups = object(detail, "episode_groups");
        JsonArray groups = episodeGroups == null ? null : array(episodeGroups, "results");
        if (groups == null) return null;
        if (parsed.season() != null) {
            // A title/year mismatch on valid canonical coordinates must never trigger remapping.
            if (seasonCounts.getOrDefault(parsed.season(), 0) >= parsed.episode()) return null;
            ParsedEpisode mapped = productionEpisode(groups, parsed, seasonCounts,
                    year.equals(firstYear(string(detail, "first_air_date"))) ? "" : year);
            return cancelled || mapped == null ? null : identityFromDetail(detail, expectedId, mapped, "", verifyTitle);
        }
        // A playlist longer than every season establishes continuous rather than season-local numbering.
        seasonCounts.remove(0);
        if (seasonCounts.size() < 2 || continuousEpisodeCount <= maximumCount) return null;
        JsonObject absolute = null;
        for (JsonElement element : groups) {
            if (!element.isJsonObject()) return null;
            JsonObject group = element.getAsJsonObject();
            if (integer(group, "type") != 2) continue;
            if (absolute != null) return null;
            absolute = group;
        }
        if (absolute == null) return null;
        String groupId = string(absolute, "id");
        long groupCount = integer(absolute, "episode_count");
        if (!groupId.matches("[A-Za-z0-9_-]{1,128}") || groupCount < continuousEpisodeCount || groupCount > 9999) return null;
        JsonObject mapping = get("tv/episode_group/" + groupId, null, false);
        ParsedEpisode mapped = absoluteEpisode(mapping, groupId, (int) groupCount, parsed, seasonCounts);
        return cancelled || mapped == null ? null : identityFromDetail(detail, expectedId, mapped, directYear, verifyTitle);
    }

    @Nullable
    private ParsedEpisode productionEpisode(JsonArray summaries, ParsedEpisode parsed,
                                             Map<Integer, Integer> seasonCounts, String year) throws IOException {
        List<JsonObject> production = new ArrayList<>();
        for (JsonElement element : summaries) {
            if (!element.isJsonObject()) return null;
            JsonObject summary = element.getAsJsonObject();
            if (integer(summary, "type") == 6) production.add(summary);
        }
        // Some productions differ only in the specials they include. Bound the lookup and require consensus.
        if (production.size() > 2) return null;
        ParsedEpisode found = null;
        for (JsonObject summary : production) {
            String id = string(summary, "id");
            long episodes = integer(summary, "episode_count");
            long groups = integer(summary, "group_count");
            if (!id.matches("[A-Za-z0-9_-]{1,128}") || episodes <= 0 || episodes > 9999
                    || groups < parsed.season() || groups > 1000) return null;
            JsonObject mapping = get("tv/episode_group/" + id, null, false);
            if (!id.equals(string(mapping, "id")) || integer(mapping, "type") != 6
                    || integer(mapping, "episode_count") != episodes || integer(mapping, "group_count") != groups) return null;
            JsonArray entries = array(mapping, "groups");
            if (entries == null || entries.size() != groups) return null;
            ParsedEpisode candidate = seasonGroupEpisode(entries, (int) episodes, parsed, seasonCounts, year);
            if (candidate == null || found != null && !found.equals(candidate)) return null;
            found = candidate;
        }
        return found;
    }

    @Nullable
    private static ParsedEpisode seasonGroupEpisode(JsonArray groups, int expectedEpisodes, ParsedEpisode parsed,
                                                     Map<Integer, Integer> seasonCounts, String year) {
        boolean[] groupOrders = new boolean[groups.size() + 1];
        Set<String> canonical = new HashSet<>();
        ParsedEpisode selected = null;
        boolean matchesYear = year.isEmpty();
        for (JsonElement element : groups) {
            if (!element.isJsonObject()) return null;
            JsonObject group = element.getAsJsonObject();
            long order = integer(group, "order");
            JsonArray episodes = array(group, "episodes");
            if (order < 0 || order > groups.size() || groupOrders[(int) order] || episodes == null || episodes.size() == 0) return null;
            groupOrders[(int) order] = true;
            boolean[] episodeOrders = new boolean[episodes.size()];
            for (JsonElement item : episodes) {
                if (!item.isJsonObject()) return null;
                JsonObject episode = item.getAsJsonObject();
                long index = integer(episode, "order");
                long season = integer(episode, "season_number");
                long number = integer(episode, "episode_number");
                if (index < 0 || index >= episodes.size() || episodeOrders[(int) index]
                        || season < 0 || season > 999 || (order == 0) != (season == 0)
                        || number <= 0 || number > seasonCounts.getOrDefault((int) season, 0)
                        || !canonical.add(season + ":" + number)) return null;
                episodeOrders[(int) index] = true;
                if (order != parsed.season()) continue;
                // A season can run across New Year. Sources may list the premiere year for every episode.
                if (index == 0 || index == parsed.episode() - 1)
                    matchesYear |= year.equals(firstYear(string(episode, "air_date")));
                if (index == parsed.episode() - 1)
                    selected = new ParsedEpisode(parsed.queryTitle(), (int) season, (int) number);
            }
        }
        // Zero is reserved for specials, all regular group numbers start at one.
        if (groupOrders[0] && groupOrders[groups.size()]) return null;
        return matchesYear && canonical.size() == expectedEpisodes ? selected : null;
    }

    @Nullable
    private static ParsedEpisode absoluteEpisode(JsonObject mapping, String groupId, int count, ParsedEpisode parsed,
                                                  Map<Integer, Integer> seasonCounts) {
        if (!groupId.equals(string(mapping, "id")) || integer(mapping, "type") != 2
                || integer(mapping, "episode_count") != count) return null;
        JsonArray groups = array(mapping, "groups");
        if (groups == null) return null;
        boolean[] orders = new boolean[count];
        Set<String> canonical = new HashSet<>();
        ParsedEpisode selected = null;
        int seen = 0;
        for (JsonElement group : groups) {
            if (!group.isJsonObject()) return null;
            JsonArray episodes = array(group.getAsJsonObject(), "episodes");
            if (episodes == null) return null;
            for (JsonElement element : episodes) {
                if (!element.isJsonObject()) return null;
                JsonObject episode = element.getAsJsonObject();
                long order = integer(episode, "order");
                long season = integer(episode, "season_number");
                long number = integer(episode, "episode_number");
                Integer seasonCount = season > 0 && season <= 999 ? seasonCounts.get((int) season) : null;
                if (order < 0 || order >= count || orders[(int) order] || seasonCount == null
                        || number <= 0 || number > seasonCount || !canonical.add(season + ":" + number)) return null;
                orders[(int) order] = true;
                seen++;
                if (order == parsed.episode() - 1) selected = new ParsedEpisode(parsed.queryTitle(), (int) season, (int) number);
            }
        }
        // Require the complete group to be contiguous so missing entries cannot shift later episodes.
        return seen == count ? selected : null;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(Trans.t2s(false, safe(value)), Normalizer.Form.NFKC).trim();
    }

    private static String normalizedTitle(String value) {
        return normalize(value).replaceAll("[^\\p{L}\\p{Nd}]", "").toLowerCase(Locale.ROOT);
    }

    private static String firstYear(String value) {
        Matcher matcher = YEAR.matcher(safe(value));
        return matcher.find() ? matcher.group() : "";
    }

    private static boolean validDate(String value) {
        try {
            LocalDate.parse(safe(value));
            return true;
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static long integer(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
        try {
            return value.getAsBigDecimal().longValueExact();
        } catch (RuntimeException error) {
            return -1;
        }
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    record ParsedEpisode(String queryTitle, Integer season, int episode) { }
    private record Metadata(JsonObject body, @Nullable String searchTitle) { }
    private record CacheEntry(JsonObject body, @Nullable String searchTitle, long expiresAt) { }
}
