package com.fongmi.android.tv.ui;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.DiscoverApi;
import com.fongmi.android.tv.api.rex.RexFeedDate;
import com.fongmi.android.tv.bean.DiscoverFilterPanel;
import com.fongmi.android.tv.bean.DiscoverQuery;
import com.fongmi.android.tv.bean.DiscoverRequestState;
import com.fongmi.android.tv.bean.RexSection;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.BrowseExperienceSettings;
import com.fongmi.android.tv.setting.ExperienceMode;
import com.fongmi.android.tv.setting.ExperienceSettings;
import com.fongmi.android.tv.test.NativeUiEvidence;
import com.fongmi.android.tv.ui.activity.DiscoverActivity;
import com.fongmi.android.tv.ui.activity.RexSectionActivity;
import com.fongmi.android.tv.ui.custom.JetStreamPageProgressLayout;
import com.fongmi.android.tv.ui.home.PosterHomeCatalog;
import com.fongmi.android.tv.ui.rex.RexFeedLoader;
import com.fongmi.android.tv.ui.rex.RexFeedResult;
import com.fongmi.android.tv.ui.rex.RexSections;
import com.fongmi.android.tv.utils.TmdbNetwork;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Production filter activity and fallback loader, with entirely synthetic responses. */
@RunWith(AndroidJUnit4.class)
public final class CompactDiscoveryIntegrationTest {
    private static final String[] PREFERENCES = {"tmdb_connection_mode", "tmdb_proxy_url", "browse_bridge_base", "browse_bridge_sk", "browse_home_layout_v1", "browse_poster_home", "tv_experience_mode_v1"};
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final List<Activity> activities = new ArrayList<>();
    private final List<HttpUrl> requests = new CopyOnWriteArrayList<>();
    private final Map<String, Object> savedPreferences = new HashMap<>();
    private final Map<Map<Object, Object>, Map<Object, Object>> savedCaches = new IdentityHashMap<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicReference<Call> heldCall = new AtomicReference<>();
    private OkHttpClient originalClient;
    private OkHttpClient originalTmdb;
    private OkHttpClient fixtureClient;
    private RexFeedLoader loader;
    private volatile boolean queryFails;
    private volatile boolean holdQuery;
    private volatile boolean holdFeed;
    private volatile boolean holdDirect;
    private volatile boolean emptyQuery;
    private volatile boolean emptyRecommendations;
    private volatile boolean oversizedTmdb;
    private volatile boolean regionalFixtures;
    private volatile boolean regionalEmpty;
    private volatile int regionalStatus = 200;
    private volatile boolean prepared;

    @Before public void setup() {
        String pkg = instrumentation.getTargetContext().getPackageName();
        assertEquals("Disposable preview application only", "com.fongmi.android.tv.preview", pkg);
        main(() -> {
            for (String key : PREFERENCES) {
                if (Prefers.getPrefers().contains(key)) savedPreferences.put(key, Prefers.getPrefers().getAll().get(key));
            }
            // These fixtures exercise the classic Douban filters before explicitly selecting TMDB.
            ExperienceSettings.putMode(ExperienceMode.CLASSIC);
            originalClient = OkHttp.client();
            originalTmdb = (OkHttpClient) field(TmdbNetwork.class, "client");
            fixtureClient = new OkHttpClient.Builder().addInterceptor(chain -> {
                HttpUrl url = chain.request().url();
                requests.add(url);
                boolean held = holdQuery && url.encodedPath().endsWith("/discover/movie")
                        && "vote_average.desc".equals(url.queryParameter("sort_by"))
                        || holdFeed && url.host().equals("assets.rexnow.tv")
                        || holdDirect && url.encodedPath().endsWith("/search_subjects");
                if (held) {
                    heldCall.set(chain.call());
                    try {
                        if (!release.await(12, TimeUnit.SECONDS)) throw new IOException("Fixture timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                }
                if (url.encodedPath().endsWith("/new_search_subjects") && queryFails) throw new IOException("Synthetic query error");
                String body = response(url);
                int code = regionalFixtures && url.encodedPath().endsWith("/chinese_series.json")
                        ? regionalStatus : 200;
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(code).message("Synthetic discovery fixture")
                        .body(ResponseBody.create(body, MediaType.get("application/json"))).build();
            }).build();
            saveCache(DiscoverApi.class);
            saveCache(RexFeedLoader.class);
            Setting.putTmdbProxyUrl("https://compact-fixture.invalid/");
            Setting.putTmdbConnectionMode(Setting.TMDB_CUSTOM_PROXY);
            Setting.putBridgeSk("");
            // These existing fixtures exercise the legacy Douban filter and its TMDB switch.
            // Library mode intentionally starts with TMDB, independently of home-layout prefs.
            ExperienceSettings.putMode(ExperienceMode.CLASSIC);
            BrowseExperienceSettings.putHomeLayout(BrowseExperienceSettings.HOME_COMPACT);
            setField(OkHttp.get(), "client", fixtureClient);
            // Use a different dispatcher to verify that query cancellation reaches TMDB too.
            setField(TmdbNetwork.class, "client", fixtureClient.newBuilder().dispatcher(new okhttp3.Dispatcher()).build());
            prepared = true;
        });
    }

    @After public void cleanup() {
        release.countDown();
        if (!prepared) return;
        main(() -> {
            if (loader != null) loader.close();
            for (Activity activity : activities) if (!activity.isDestroyed()) activity.finish();
        });
        await("All activities close", () -> activities.stream().allMatch(Activity::isDestroyed));
        await("All synthetic calls finish", () -> fixtureClient.dispatcher().runningCallsCount() == 0
                && ((OkHttpClient) field(TmdbNetwork.class, "client")).dispatcher().runningCallsCount() == 0);
        main(() -> {
            setField(OkHttp.get(), "client", originalClient);
            setField(TmdbNetwork.class, "client", originalTmdb);
            for (Map.Entry<Map<Object, Object>, Map<Object, Object>> entry : savedCaches.entrySet()) {
                entry.getKey().clear();
                entry.getKey().putAll(entry.getValue());
            }
            SharedPreferences.Editor editor = Prefers.getPrefers().edit();
            for (String key : PREFERENCES) {
                Object saved = savedPreferences.get(key);
                if (saved instanceof String text) editor.putString(key, text);
                else if (saved instanceof Integer layout) editor.putInt(key, layout);
                else if (saved instanceof Boolean flag) editor.putBoolean(key, flag);
                else editor.remove(key);
            }
            assertTrue(editor.commit());
            Map<String, ?> restored = Prefers.getPrefers().getAll();
            for (String key : PREFERENCES) {
                assertEquals("Restore exact preference presence for " + key, savedPreferences.containsKey(key), restored.containsKey(key));
                assertEquals("Restore exact preference value for " + key, savedPreferences.get(key), restored.get(key));
            }
            assertSame(originalClient, OkHttp.client());
            assertSame(originalTmdb, field(TmdbNetwork.class, "client"));
            fixtureClient.connectionPool().evictAll();
        });
    }

    @Test public void categoryEntryUsesOneQueryAndKeepsThePageCompact() {
        for (int category : new int[]{PosterHomeCatalog.ALL, PosterHomeCatalog.TV, PosterHomeCatalog.TOP}) {
            requests.clear();
            DiscoverActivity activity = filters(category);
            await("Initial filter response", () -> (boolean) field(activity, "queryFinished"));
            HttpUrl query = requests.stream().filter(url -> url.encodedPath().endsWith("/new_search_subjects")).findFirst().orElseThrow();
            assertEquals(category == PosterHomeCatalog.TV ? "电视剧" : "电影", query.queryParameter("tags"));
            assertEquals(category == PosterHomeCatalog.TOP ? "S" : "T", query.queryParameter("sort"));
            assertEquals("Only the requested query is loaded", 1, requests.size());
            main(() -> {
                ArrayObjectAdapter adapter = (ArrayObjectAdapter) field(activity, "mAdapter");
                assertTrue(adapter.get(0) instanceof DiscoverFilterPanel);
                assertNull(field(activity, "rexSpotlightAdapter"));
                assertTrue(((Map<?, ?>) field(activity, "content")).isEmpty());
                assertTrue(((JetStreamPageProgressLayout) activity.findViewById(R.id.progressLayout)).isContent());
            });
            if (category == PosterHomeCatalog.TV) NativeUiEvidence.capture("compact-filter-tv");
            close(activity);
        }
    }

    @Test public void classicRecommendationUsesTheHeroFilterShortcut() {
        DiscoverActivity activity = recommendations();
        await("Recommendations and filters load", () -> (boolean) field(activity, "featureFinished")
                && (boolean) field(activity, "queryFinished") && isShown(activity, R.id.heroFilterShortcut));
        main(() -> {
            View overlay = activity.findViewById(R.id.heroFilterShortcut);
            View hero = (View) overlay.getParent();
            Rect heroBounds = new Rect();
            Rect filterBounds = new Rect();
            assertTrue(hero.getGlobalVisibleRect(heroBounds));
            assertTrue(overlay.getGlobalVisibleRect(filterBounds));
            assertTrue("The filter overlays the hero", heroBounds.contains(filterBounds));
            assertEquals(View.GONE, activity.findViewById(R.id.filterShortcut).getVisibility());
            assertTrue("The hero accepts remote focus", hero.requestFocus());
        });
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
        await("UP from the hero reaches the overlaid filter", () -> isFocused(activity, R.id.heroFilterShortcut));
        NativeUiEvidence.capture("classic-recommendation-filter-overlay");
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        await("DOWN from the filter returns to the hero", () -> {
            View overlay = activity.findViewById(R.id.heroFilterShortcut);
            return overlay != null && ((View) overlay.getParent()).isFocused();
        });
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
        await("The overlaid filter remains reachable", () -> isFocused(activity, R.id.heroFilterShortcut));
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        await("The filter shortcut reaches the filter panel", () -> isFocused(activity, R.id.summary));
    }

    @Test public void classicRecommendationKeepsAFallbackFilterWithoutAHero() {
        emptyRecommendations = true;
        emptyQuery = true;
        DiscoverActivity activity = recommendations();
        await("Empty recommendations finish loading", () -> (boolean) field(activity, "featureFinished")
                && (boolean) field(activity, "queryFinished")
                && ((JetStreamPageProgressLayout) activity.findViewById(R.id.progressLayout)).isEmpty());
        main(() -> {
            assertFalse(isShown(activity, R.id.heroFilterShortcut));
            View fallback = activity.findViewById(R.id.filterShortcut);
            assertTrue("The fallback filter stays visible", fallback.isShown());
            assertTrue("The fallback filter accepts remote focus", fallback.requestFocus());
        });
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        await("The fallback opens the filter panel from the empty page", () -> isFocused(activity, R.id.summary));
    }

    @Test public void emptyAndFailedQueriesLeaveFiltersAndRetryActionable() {
        emptyQuery = true;
        DiscoverActivity activity = filters(PosterHomeCatalog.ALL);
        await("Empty query finishes", () -> (boolean) field(activity, "queryFinished"));
        main(() -> {
            assertTrue(((JetStreamPageProgressLayout) activity.findViewById(R.id.progressLayout)).isContent());
            activity.onFilterGroupClick(2);
            assertEquals(2, panel(activity).getExpandedRow());
        });
        NativeUiEvidence.capture("compact-filter-empty");
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await("BACK collapses the filter", () -> panel(activity).getExpandedRow() == -1 && !activity.isFinishing());
        queryFails = true;
        choose(activity, 5, DiscoverQuery.SORT_RATING);
        await("Failed query finishes", () -> (boolean) field(activity, "queryFinished") && (boolean) field(activity, "queryError"));
        main(() -> activity.findViewById(R.id.recycler).requestFocus());
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_MENU);
        await("MENU reaches filters despite failed query", () -> activity.findViewById(R.id.summary) != null
                && activity.findViewById(R.id.summary).hasFocus());
        main(() -> {
            ((androidx.leanback.widget.VerticalGridView) activity.findViewById(R.id.recycler)).setSelectedPosition(2);
        });
        await("Retry row binds", () -> activity.findViewById(R.id.retry) != null && activity.findViewById(R.id.retry).isShown());
        NativeUiEvidence.capture("compact-filter-error");
        queryFails = false;
        emptyQuery = false;
        main(() -> activity.findViewById(R.id.retry).performClick());
        await("Retry restores results", () -> (boolean) field(activity, "queryFinished") && !state(activity).isEmpty());
        NativeUiEvidence.capture("compact-filter-results");
    }

    @Test public void changingFiltersCancelsTheSeparateTmdbDispatcherAndIgnoresOldResults() {
        assertFalse("Synthetic TMDB key required", BuildConfig.TMDB_API_KEY.isEmpty());
        DiscoverActivity activity = filters(PosterHomeCatalog.ALL);
        await("Initial query", () -> (boolean) field(activity, "queryFinished"));
        choose(activity, 0, "tmdb");
        await("TMDB query", () -> (boolean) field(activity, "queryFinished"));
        holdQuery = true;
        choose(activity, 5, DiscoverQuery.SORT_RATING);
        await("Slow rating query starts", () -> heldCall.get() != null);
        int generation = value(() -> state(activity).getGeneration());
        choose(activity, 5, DiscoverQuery.SORT_LATEST);
        await("Old query is cancelled", () -> heldCall.get().isCanceled());
        await("Replacement query arrives", () -> (boolean) field(activity, "queryFinished") && !state(activity).isEmpty());
        assertFalse(value(() -> state(activity).accepts(generation)));
        release.countDown();
        await("Cancelled body delivery settles", () -> ((OkHttpClient) field(TmdbNetwork.class, "client")).dispatcher().runningCallsCount() == 0);
        assertEquals(List.of("tmdb:movie:303"), value(() -> state(activity).getItems().stream().map(Vod::getId).toList()));
    }

    @Test public void directDoubanFallbackAlsoWorksInTheSectionList() {
        AtomicReference<List<RexFeedResult>> results = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader(true);
            loader.load(List.of(RexSections.byKey("douban_movie")), results::set);
        });
        await("Independent Douban fallback arrives", () -> results.get() != null && results.get().size() == 1);
        assertEquals("douban:701", results.get().get(0).getItems().get(0).getId());
        assertTrue(requests.stream().anyMatch(url -> url.encodedPath().endsWith("/search_subjects")));
        RexSectionActivity activity = start(new Intent(instrumentation.getTargetContext(), RexSectionActivity.class)
                .putExtra("section_key", "douban_movie"), RexSectionActivity.class);
        await("Section list uses the same fallback", () -> ((ArrayObjectAdapter) field(activity, "mAdapter")).size() > 0);
        NativeUiEvidence.capture("compact-douban-section");
    }

    @Test public void compactPreviewKeepsTheSharedRegularPageAndCapsCacheHits() {
        assertFalse("Synthetic TMDB key required", BuildConfig.TMDB_API_KEY.isEmpty());
        oversizedTmdb = true;
        AtomicReference<List<RexFeedResult>> compact = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader();
            loader.load(List.of(RexSections.byKey("trending_day").limit(12)), compact::set);
        });
        await("The compact preview arrives", () -> compact.get() != null && compact.get().size() == 1);
        assertEquals(12, compact.get().get(0).getItems().size());
        assertEquals("Only the shared trending query was requested", 1, requests.size());
        assertTrue(requests.get(0).encodedPath().endsWith("/trending/all/day"));

        AtomicReference<List<RexFeedResult>> regular = new AtomicReference<>();
        main(() -> loader.load(List.of(RexSections.byKey("trending_day").limit(RexSection.DEFAULT_LIMIT)), regular::set));
        await("The regular page is served from the same shared cache", () -> regular.get() != null);
        assertEquals("A compact preview cannot truncate the shared page", 20, regular.get().get(0).getItems().size());
        assertEquals("No second network request", 1, requests.size());

        AtomicReference<List<RexFeedResult>> compactAgain = new AtomicReference<>();
        main(() -> loader.load(List.of(RexSections.byKey("trending_day").limit(12)), compactAgain::set));
        await("The compact cache hit arrives", () -> compactAgain.get() != null);
        assertEquals("A cache hit still respects the requesting surface's limit", 12, compactAgain.get().get(0).getItems().size());
        assertEquals(1, requests.size());
    }

    @Test public void regionalShelfAndSpotlightShareOneRequestAndKeepTheirCacheLimits() {
        regionalFixtures = true;
        AtomicReference<List<RexFeedResult>> compact = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader();
            loader.load(regionalSections(12), compact::set);
        });
        await("Both regional keys finish the shared request", () -> compact.get() != null
                && compact.get().size() == 2 && !loader.isLoading());
        assertEquals(List.of("cn_tv", "cn_series"), compact.get().stream()
                .map(result -> result.getSection().getKey()).toList());
        assertEquals("Each requested key decrements the pending count", 0, value(() -> (int) field(loader, "pending")).intValue());
        assertEquals(12, compact.get().get(0).getItems().size());
        assertTrue(RexFeedResult.sameItems(compact.get().get(0).getItems(), compact.get().get(1).getItems()));
        assertEquals("One manifest and one dated feed serve both keys", 2, requests.size());
        assertEquals(1, requests.stream().filter(url -> url.encodedPath().endsWith("/chinese_series.json")).count());

        AtomicReference<List<RexFeedResult>> regular = new AtomicReference<>();
        main(() -> loader.load(regionalSections(RexSection.DEFAULT_LIMIT), regular::set));
        await("Both regular pages reuse the shared feed cache", () -> regular.get() != null && !loader.isLoading());
        assertEquals(2, regular.get().size());
        for (RexFeedResult result : regular.get()) assertEquals(20, result.getItems().size());
        assertTrue(RexFeedResult.sameItems(regular.get().get(0).getItems(), regular.get().get(1).getItems()));

        AtomicReference<List<RexFeedResult>> compactAgain = new AtomicReference<>();
        main(() -> loader.load(regionalSections(12), compactAgain::set));
        await("A repeated compact preview finishes from cache", () -> compactAgain.get() != null && !loader.isLoading());
        for (RexFeedResult result : compactAgain.get()) assertEquals(12, result.getItems().size());
        assertEquals("Switching page limits does not fetch the feed again", 2, requests.size());
    }

    @Test public void regionalFailuresUseCurrentDomesticTmdbAndClosureSuppressesFallback() {
        assertFalse("Synthetic TMDB key required", BuildConfig.TMDB_API_KEY.isEmpty());
        regionalFixtures = true;
        for (int status : new int[]{200, 503}) {
            main(() -> {
                if (loader != null) loader.close();
                RexFeedLoader.clearCache();
            });
            requests.clear();
            regionalStatus = status;
            regionalEmpty = true;
            AtomicReference<List<RexFeedResult>> results = new AtomicReference<>();
            main(() -> {
                loader = new RexFeedLoader();
                loader.load(regionalSections(12), results::set);
            });
            await("Empty or unavailable regional data completes both TMDB fallbacks", () -> results.get() != null
                    && results.get().size() == 2 && !loader.isLoading());
            assertTrue(RexFeedResult.sameItems(results.get().get(0).getItems(), results.get().get(1).getItems()));
            assertEquals("tmdb:tv:401", results.get().get(0).getItems().get(0).getId());
            List<HttpUrl> fallbacks = requests.stream().filter(url -> url.encodedPath().endsWith("/discover/tv")).toList();
            assertEquals("The two keys share one fallback query", 1, fallbacks.size());
            HttpUrl query = fallbacks.get(0);
            assertEquals("CN", query.queryParameter("with_origin_country"));
            assertEquals("popularity.desc", query.queryParameter("sort_by"));
            assertEquals(RexFeedDate.dashed(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000), query.queryParameter("air_date.gte"));
            assertEquals(RexFeedDate.dashed(System.currentTimeMillis()), query.queryParameter("air_date.lte"));
            assertNull("Returning seasons must remain eligible", query.queryParameter("first_air_date.gte"));
            assertEquals("10764,10767", query.queryParameter("without_genres"));
            assertEquals(status == 503 ? 1 : RexFeedDate.MAX_BACKTRACK_DAYS,
                    requests.stream().filter(url -> url.encodedPath().endsWith("/chinese_series.json")).count());
            await("Fallback transports finish before the next run", () -> fixtureClient.dispatcher().runningCallsCount() == 0
                    && ((OkHttpClient) field(TmdbNetwork.class, "client")).dispatcher().runningCallsCount() == 0);
        }

        main(() -> {
            loader.close();
            RexFeedLoader.clearCache();
        });
        requests.clear();
        holdFeed = true;
        AtomicReference<List<RexFeedResult>> closedResults = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader();
            loader.load(regionalSections(12), closedResults::set);
        });
        await("The shared regional manifest is held before a failing response", () -> heldCall.get() != null);
        main(loader::close);
        assertTrue(heldCall.get().isCanceled());
        release.countDown();
        await("Cancelled regional transport settles", () -> fixtureClient.dispatcher().runningCallsCount() == 0);
        instrumentation.waitForIdleSync();
        assertNull("A closed generation cannot deliver regional results", closedResults.get());
        assertEquals("Closure suppresses both dated requests and the TMDB fallback", 1, requests.size());
        assertTrue(requests.get(0).encodedPath().endsWith("/regional-tv/latest.json"));
    }

    private List<RexSection> regionalSections(int limit) {
        return List.of(RexSections.byKey("cn_tv").limit(limit), RexSections.byKey("cn_series").limit(limit));
    }

    @Test public void closingLoaderCancelsTheFeedAndDoesNotStartFallback() {
        holdFeed = true;
        AtomicReference<List<RexFeedResult>> results = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader(true);
            loader.load(List.of(RexSections.byKey("douban_movie")), results::set);
        });
        await("Feed body begins", () -> heldCall.get() != null);
        main(loader::close);
        assertTrue(heldCall.get().isCanceled());
        release.countDown();
        await("Feed cancellation settles", () -> fixtureClient.dispatcher().runningCallsCount() == 0);
        instrumentation.waitForIdleSync();
        assertNull(results.get());
        assertEquals("No dated feed or direct fallback after closure", 1, requests.size());
    }

    @Test public void closingLoaderCancelsTheIndependentDoubanFallback() {
        holdDirect = true;
        AtomicReference<List<RexFeedResult>> results = new AtomicReference<>();
        main(() -> {
            loader = new RexFeedLoader(true);
            loader.load(List.of(RexSections.byKey("douban_movie")), results::set);
        });
        await("Direct Douban fallback begins", () -> heldCall.get() != null);
        main(loader::close);
        assertTrue(heldCall.get().isCanceled());
        release.countDown();
        await("Fallback body delivery settles", () -> fixtureClient.dispatcher().runningCallsCount() == 0);
        instrumentation.waitForIdleSync();
        assertNull(results.get());
    }

    private String response(HttpUrl url) {
        String path = url.encodedPath();
        if (url.host().equals("assets.rexnow.tv")) {
            if (regionalFixtures && path.endsWith("/regional-tv/latest.json")) {
                return "{\"schemaVersion\":1,\"date\":\"" + RexFeedDate.compact(System.currentTimeMillis()) + "\"}";
            }
            if (regionalFixtures && path.endsWith("/chinese_series.json")) {
                List<String> items = new ArrayList<>();
                if (!regionalEmpty) for (int i = 0; i < 30; i++) {
                    items.add("{\"id\":" + (2000 + i) + ",\"title\":\"Current regional fixture " + i
                            + "\",\"mediaType\":\"tv\",\"posterPath\":\"/poster.jpg\",\"backdropPath\":\"/backdrop.jpg\"}");
                }
                return "{\"schemaVersion\":1,\"region\":\"chinese\",\"category\":\"series\",\"items\":[" + String.join(",", items) + "]}";
            }
            return "[]";
        }
        if (path.endsWith("/search_subjects") && emptyRecommendations) return "{\"subjects\":[]}";
        if (path.endsWith("/search_subjects")) return "{\"subjects\":[{\"id\":\"701\",\"title\":\"Fallback fixture\",\"cover\":\"android.resource://" + instrumentation.getTargetContext().getPackageName() + "/" + R.drawable.wallpaper_1 + "\",\"rate\":\"8.1\"}]}";
        if (path.endsWith("/new_search_subjects")) return emptyQuery ? "{\"data\":[]}" : "{\"data\":[{\"id\":\"101\",\"title\":\"Query fixture\",\"cover\":\"android.resource://" + instrumentation.getTargetContext().getPackageName() + "/" + R.drawable.wallpaper_1 + "\",\"rate\":\"8.2\"}]}";
        if (path.contains("/genre/")) return "{\"genres\":[]}";
        if (oversizedTmdb && path.endsWith("/trending/all/day")) {
            List<String> items = new ArrayList<>();
            for (int i = 0; i < 30; i++) items.add("{\"id\":" + (1000 + i)
                    + ",\"title\":\"Trending fixture " + i + "\",\"poster_path\":\"/poster.jpg\",\"media_type\":\"movie\"}");
            return "{\"page\":1,\"total_pages\":1,\"results\":[" + String.join(",", items) + "]}";
        }
        if (path.endsWith("/discover/movie")) {
            int id = "vote_average.desc".equals(url.queryParameter("sort_by")) ? 202 : "primary_release_date.desc".equals(url.queryParameter("sort_by")) ? 303 : 201;
            return "{\"page\":1,\"total_pages\":1,\"results\":[{\"id\":" + id + ",\"title\":\"TMDB fixture\",\"poster_path\":\"/poster.jpg\",\"media_type\":\"movie\"}]}";
        }
        if (regionalFixtures && path.endsWith("/discover/tv")) {
            return "{\"page\":1,\"total_pages\":1,\"results\":[{\"id\":401,\"name\":\"Current domestic fallback\",\"poster_path\":\"/poster.jpg\",\"media_type\":\"tv\"}]}";
        }
        return "{}";
    }

    private DiscoverActivity recommendations() {
        return start(new Intent(instrumentation.getTargetContext(), DiscoverActivity.class), DiscoverActivity.class);
    }

    private static boolean isShown(Activity activity, int id) {
        View view = activity.findViewById(id);
        return view != null && view.isShown();
    }

    private static boolean isFocused(Activity activity, int id) {
        View view = activity.findViewById(id);
        return view != null && view.hasFocus();
    }

    private DiscoverActivity filters(int category) {
        return start(new Intent(instrumentation.getTargetContext(), DiscoverActivity.class)
                .putExtra("filters_only", true).putExtra("home_category", category), DiscoverActivity.class);
    }

    private <T extends Activity> T start(Intent intent, Class<T> type) {
        T activity = type.cast(instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        activities.add(activity);
        await("Activity focused", activity::hasWindowFocus);
        return activity;
    }

    private void close(Activity activity) {
        main(activity::finish);
        await("Activity closes", activity::isDestroyed);
    }

    private void choose(DiscoverActivity activity, int row, String value) {
        main(() -> activity.onFilterClick(row, panel(activity).getRow(row).stream()
                .filter(option -> value.equals(option.getValue())).findFirst().orElseThrow()));
    }

    private DiscoverFilterPanel panel(DiscoverActivity activity) { return (DiscoverFilterPanel) field(activity, "filterPanel"); }
    private DiscoverRequestState state(DiscoverActivity activity) { return (DiscoverRequestState) field(activity, "requestState"); }

    @SuppressWarnings("unchecked") private void saveCache(Class<?> owner) {
        Map<Object, Object> cache = (Map<Object, Object>) field(owner, "CACHE");
        savedCaches.put(cache, new HashMap<>(cache));
        cache.clear();
    }

    private static Object field(Object owner, String name) {
        try {
            Field field = (owner instanceof Class<?> type ? type : owner.getClass()).getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner instanceof Class<?> ? null : owner);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            Field field = (owner instanceof Class<?> type ? type : owner.getClass()).getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner instanceof Class<?> ? null : owner, value);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private void main(Runnable task) { instrumentation.runOnMainSync(task); }
    private <T> T value(Supplier<T> task) {
        AtomicReference<T> result = new AtomicReference<>();
        main(() -> result.set(task.get()));
        return result.get();
    }

    private void await(String message, BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        while (SystemClock.uptimeMillis() < deadline) {
            if (value(condition::getAsBoolean)) return;
            SystemClock.sleep(40);
        }
        fail(message);
    }
}
