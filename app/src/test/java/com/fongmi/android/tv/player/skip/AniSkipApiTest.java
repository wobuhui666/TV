package com.fongmi.android.tv.player.skip;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AniSkipApiTest {

    private static final EpisodeIdentity BLUE_BOX_S2_E1 = new EpisodeIdentity(207347, "tt32639706", 1, 26);
    private static final long DURATION_MS = 1_542_135;

    @Test
    public void shouldUseAniSkipOnlyAfterTheEpisodeTvdbIdMatchesOneMALSeason() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            enqueueTmdb(tmdb);
            aniList.enqueue(animeSearch(2024, 57181));
            aniList.enqueue(animeSearch(2026, 61323));
            aniZip.enqueue(aniZipMapping(57181, 10152847));
            aniZip.enqueue(aniZipMapping(61323, 11055279));
            aniSkip.enqueue(new MockResponse().setBody("{\"found\":true,\"statusCode\":200,\"results\":["
                    + "{\"episodeLength\":1542.1068,\"skipType\":\"op\",\"interval\":{\"startTime\":353.99692,\"endTime\":444.05045}},"
                    + "{\"episodeLength\":1542.1068,\"skipType\":\"ed\",\"interval\":{\"startTime\":1344.0458,\"endTime\":1434.0193}}]}"));

            AniSkipApi api = api(tmdb, aniList, aniZip, aniSkip, 10_000);
            assertEquals(List.of(new SkipSegment(SkipSegment.Type.INTRO, 353_997, 444_050, "aniskip"),
                            new SkipSegment(SkipSegment.Type.CREDITS, 1_344_046, 1_434_019, "aniskip")),
                    api.fetch(BLUE_BOX_S2_E1, "日韩动漫", "2024", DURATION_MS));

            assertTrue(tmdb.takeRequest(1, TimeUnit.SECONDS).getPath().startsWith("/3/tv/207347/season/1/episode/26?"));
            assertTrue(tmdb.takeRequest(1, TimeUnit.SECONDS).getPath().startsWith("/3/tv/207347?"));
            assertEquals("/graphql", aniList.takeRequest(1, TimeUnit.SECONDS).getPath());
            assertEquals("/graphql", aniList.takeRequest(1, TimeUnit.SECONDS).getPath());
            assertEquals("/mappings?mal_id=57181", aniZip.takeRequest(1, TimeUnit.SECONDS).getPath());
            assertEquals("/mappings?mal_id=61323", aniZip.takeRequest(1, TimeUnit.SECONDS).getPath());
            assertEquals("/v2/skip-times/61323/1?types=op&types=ed&episodeLength=0",
                    aniSkip.takeRequest(1, TimeUnit.SECONDS).getPath());
        }
    }

    @Test
    public void shouldBeUsedAsFallbackAfterAllExistingProvidersReturnNoRanges() throws Exception {
        try (MockWebServer providers = new MockWebServer(); MockWebServer tmdb = new MockWebServer();
             MockWebServer aniList = new MockWebServer(); MockWebServer aniZip = new MockWebServer();
             MockWebServer aniSkip = new MockWebServer()) {
            providers.enqueue(new MockResponse().setResponseCode(404));
            providers.enqueue(new MockResponse().setResponseCode(404));
            providers.enqueue(new MockResponse().setBody("{\"items\":[]}"));
            enqueueTmdb(tmdb);
            aniList.enqueue(animeSearch(2024, 57181));
            aniList.enqueue(animeSearch(2026, 61323));
            aniZip.enqueue(aniZipMapping(57181, 10152847));
            aniZip.enqueue(aniZipMapping(61323, 11055279));
            aniSkip.enqueue(new MockResponse().setBody("{\"found\":true,\"statusCode\":200,\"results\":["
                    + "{\"episodeLength\":1542.1068,\"skipType\":\"op\",\"interval\":{\"startTime\":353.99692,\"endTime\":444.05045}}]}"));
            OkHttpClient client = new OkHttpClient();
            CommunitySkipApi api = new CommunitySkipApi(client, providers.url("/theintrodb").toString(),
                    providers.url("/introdb").toString(), providers.url("/theotherdb").toString(), false,
                    api(tmdb, aniList, aniZip, aniSkip, 10_000));

            assertEquals(List.of(new SkipSegment(SkipSegment.Type.INTRO, 353_997, 444_050, "aniskip")),
                    api.fetch(BLUE_BOX_S2_E1, DURATION_MS, "2024", "日韩动漫", null));
            assertEquals(3, providers.getRequestCount());
            assertEquals(1, aniSkip.getRequestCount());
        }
    }

    @Test
    public void shouldOnlyFillTheMissingMarkerTypeFromAniSkip() throws Exception {
        try (MockWebServer providers = new MockWebServer(); MockWebServer tmdb = new MockWebServer();
             MockWebServer aniList = new MockWebServer(); MockWebServer aniZip = new MockWebServer();
             MockWebServer aniSkip = new MockWebServer()) {
            providers.enqueue(new MockResponse().setBody("{\"tvdb_id\":429934,\"type\":\"tv\",\"season\":1,\"episode\":26,"
                    + "\"group_duration_ms\":1542135,\"intro\":[{\"start_ms\":80000,\"end_ms\":169000}]}"));
            providers.enqueue(new MockResponse().setResponseCode(404));
            providers.enqueue(new MockResponse().setResponseCode(404));
            enqueueTmdb(tmdb);
            aniList.enqueue(animeSearch(2026, 61323));
            aniZip.enqueue(aniZipMapping(61323, 11055279));
            aniSkip.enqueue(new MockResponse().setBody("{\"found\":true,\"statusCode\":200,\"results\":["
                    + "{\"episodeLength\":1542.1068,\"skipType\":\"op\",\"interval\":{\"startTime\":353.99692,\"endTime\":444.05045}},"
                    + "{\"episodeLength\":1542.1068,\"skipType\":\"ed\",\"interval\":{\"startTime\":1344.0458,\"endTime\":1434.0193}}]}"));
            CommunitySkipApi api = new CommunitySkipApi(new OkHttpClient(), providers.url("/theintrodb").toString(),
                    providers.url("/introdb").toString(), providers.url("/theotherdb").toString(), false,
                    api(tmdb, aniList, aniZip, aniSkip, 10_000));

            assertEquals(List.of(new SkipSegment(SkipSegment.Type.INTRO, 80_000, 169_000, "theintrodb"),
                            new SkipSegment(SkipSegment.Type.CREDITS, 1_344_046, 1_434_019, "aniskip")),
                    api.fetch(BLUE_BOX_S2_E1, DURATION_MS, "2026", "动漫", null));
        }
    }

    @Test
    public void shouldSkipAniSkipWhenExistingProvidersAlreadyHaveBothMarkerTypes() throws Exception {
        try (MockWebServer providers = new MockWebServer(); MockWebServer tmdb = new MockWebServer();
             MockWebServer aniList = new MockWebServer(); MockWebServer aniZip = new MockWebServer();
             MockWebServer aniSkip = new MockWebServer()) {
            providers.enqueue(new MockResponse().setBody("{\"tvdb_id\":429934,\"type\":\"tv\",\"season\":1,\"episode\":26,"
                    + "\"group_duration_ms\":1542135,\"intro\":[{\"start_ms\":80000,\"end_ms\":169000}],"
                    + "\"credits\":[{\"start_ms\":1346000,\"end_ms\":1434000}]}"));
            CommunitySkipApi api = new CommunitySkipApi(new OkHttpClient(), providers.url("/theintrodb").toString(),
                    providers.url("/introdb").toString(), providers.url("/theotherdb").toString(), false,
                    api(tmdb, aniList, aniZip, aniSkip, 10_000));

            assertEquals(List.of(new SkipSegment(SkipSegment.Type.INTRO, 80_000, 169_000, "theintrodb"),
                            new SkipSegment(SkipSegment.Type.CREDITS, 1_346_000, 1_434_000, "theintrodb")),
                    api.fetch(BLUE_BOX_S2_E1, DURATION_MS, "2026", "动漫", null));
            assertEquals(1, providers.getRequestCount());
            assertEquals(0, aniList.getRequestCount());
        }
    }

    @Test
    public void shouldRejectWhenMoreThanOneMALSeasonMapsToTheSameTvdbEpisode() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            enqueueTmdb(tmdb);
            aniList.enqueue(animeSearch(2024, 57181));
            aniZip.enqueue(aniZipMapping(57181, 11055279));
            aniSkip.enqueue(new MockResponse().setBody("{\"found\":true,\"statusCode\":200,\"results\":[]}"));
            aniList.enqueue(animeSearch(2026, 61323));
            aniZip.enqueue(aniZipMapping(61323, 11055279));

            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "动漫", "2024", DURATION_MS).isEmpty());
            assertEquals(0, aniSkip.getRequestCount());
        }
    }

    @Test
    public void shouldRejectUnverifiedEpisodeAndNonAnimeBeforeAniListLookup() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            enqueueTmdb(tmdb);
            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "电视剧", "2026", DURATION_MS).isEmpty());
            assertEquals(0, tmdb.getRequestCount());

            tmdb.enqueue(new MockResponse().setBody("{\"id\":7906157,\"show_id\":207347,\"season_number\":1,\"episode_number\":25,"
                    + "\"air_date\":\"2026-10-04\",\"external_ids\":{\"tvdb_id\":11055279}}"));
            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "动漫", "2026", DURATION_MS).isEmpty());
            assertEquals(0, aniList.getRequestCount());
        }
    }

    @Test
    public void shouldRequireTmdbAnimationGenreEvenWhenSourceTypeSaysAnime() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            tmdb.enqueue(new MockResponse().setBody("{\"id\":7906156,\"season_number\":1,"
                    + "\"episode_number\":26,\"air_date\":\"2026-10-04\",\"external_ids\":{\"tvdb_id\":11055279}}"));
            tmdb.enqueue(new MockResponse().setBody("{\"id\":207347,\"name\":\"Blue Box\","
                    + "\"original_name\":\"アオのハコ\",\"genres\":[{\"id\":18,\"name\":\"Drama\"}]}"));
            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "动漫", "2026", DURATION_MS).isEmpty());
            assertEquals(0, aniList.getRequestCount());
        }
    }

    @Test
    public void shouldRejectEpisodeResponseWithAConflictingShowId() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            tmdb.enqueue(new MockResponse().setBody("{\"id\":7906156,\"show_id\":999999,\"season_number\":1,"
                    + "\"episode_number\":26,\"air_date\":\"2026-10-04\",\"external_ids\":{\"tvdb_id\":11055279}}"));
            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "动漫", "2026", DURATION_MS).isEmpty());
            assertEquals(0, aniList.getRequestCount());
        }
    }

    @Test
    public void shouldRejectAniskipIntervalsForAnotherDurationOrUnsafeRanges() throws Exception {
        try (MockWebServer tmdb = new MockWebServer(); MockWebServer aniList = new MockWebServer();
             MockWebServer aniZip = new MockWebServer(); MockWebServer aniSkip = new MockWebServer()) {
            enqueueTmdb(tmdb);
            aniList.enqueue(animeSearch(2026, 61323));
            aniZip.enqueue(aniZipMapping(61323, 11055279));
            aniSkip.enqueue(new MockResponse().setBody("{\"found\":true,\"statusCode\":200,\"results\":["
                    + "{\"episodeLength\":1300,\"skipType\":\"op\",\"interval\":{\"startTime\":10,\"endTime\":40}},"
                    + "{\"episodeLength\":1542,\"skipType\":\"ed\",\"interval\":{\"startTime\":5,\"endTime\":30}}]}"));
            assertTrue(api(tmdb, aniList, aniZip, aniSkip, 10_000)
                    .fetch(BLUE_BOX_S2_E1, "动漫", "2026", DURATION_MS).isEmpty());
        }
    }

    private static AniSkipApi api(MockWebServer tmdb, MockWebServer aniList, MockWebServer aniZip,
                                  MockWebServer aniSkip, long timeoutMs) {
        OkHttpClient client = new OkHttpClient();
        return new AniSkipApi("fixture-key", tmdb.url("/3/").toString(), aniList.url("/graphql").toString(),
                aniZip.url("/mappings").toString(), aniSkip.url("/v2/skip-times").toString(),
                client::newCall, client::newCall, timeoutMs);
    }

    private static void enqueueTmdb(MockWebServer server) {
        server.enqueue(new MockResponse().setBody("{\"id\":7906156,\"season_number\":1,\"episode_number\":26,"
                + "\"air_date\":\"2026-10-04\",\"external_ids\":{\"tvdb_id\":11055279}}"));
        server.enqueue(new MockResponse().setBody("{\"id\":207347,\"name\":\"Blue Box\","
                + "\"original_name\":\"アオのハコ\",\"genres\":[{\"id\":16,\"name\":\"Animation\"}]}"));
    }

    private static MockResponse animeSearch(int year, long malId) {
        return new MockResponse().setBody("{\"data\":{\"Page\":{\"media\":[{\"idMal\":" + malId
                + ",\"format\":\"TV\",\"seasonYear\":" + year + "}]}}}");
    }

    private static MockResponse aniZipMapping(long malId, long episodeTvdbId) {
        return new MockResponse().setBody("{\"mappings\":{\"mal_id\":" + malId
                + ",\"thetvdb_id\":429934,\"themoviedb_id\":\"207347\"},\"episodes\":{\"1\":{\"tvdbId\":"
                + episodeTvdbId + ",\"tvdbShowId\":429934,\"seasonNumber\":2,\"episodeNumber\":1,\"absoluteEpisodeNumber\":26}}}");
    }
}
