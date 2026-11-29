package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.bean.Vod
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class CalendarLocalizationTest {
    @Test fun shouldParseKazumiWeekShapeWithoutInventingEpisodes() {
        val body = """{"1":[],"2":[],"3":[],"4":[],"5":[],"6":[],"7":[{"watchers":123,"subject":{"id":42,"type":2,"name":"Original","nameCN":"中文名","metaTags":["日本","TV","奇幻"],"info":"12话 / 2026年10月5日","rating":{"score":8.3}}}]}"""
        val day = LocalDate.of(2026, 11, 29)
        val entry = BangumiCalendarApi.parse(body, day, day).items.single()
        assertEquals("中文名", entry.media.name)
        assertEquals(setOf("JP"), entry.facts.countries)
        assertTrue("动画" in entry.facts.genres && "科幻奇幻" in entry.facts.genres)
        assertEquals(123.0, entry.facts.heat!!, 0.0)
        assertEquals(LocalDate.of(2026, 10, 5), entry.facts.premiere)
        assertEquals(CalendarScheduleKind.WEEKLY, entry.scheduleKind)
        assertTrue(entry.episodes.isEmpty())
    }

    @Test fun shouldPreferMainlandTranslationAndKeepOriginalWhenTranslationIsEmpty() {
        val entry = AiringCalendarEntry(Vod().apply { id = "trakt:show:7"; name = "English"; content = "Overview" }, LocalDate.of(2026, 11, 29), provider = CalendarProvider.TRAKT, remoteId = 7)
        val translated = CalendarCatalogApi.translateBody(entry, """[{"language":"zh","country":"tw","title":"繁體"},{"language":"zh","country":"cn","title":"简体","overview":"中文简介"}]""")
        assertEquals("简体", translated.media.name)
        assertEquals("中文简介", translated.media.content)
        assertEquals(entry.date, translated.date)
        assertEquals("English", entry.media.name)
        assertEquals("English", CalendarCatalogApi.translateBody(entry, "[]").media.name)
        assertEquals("简体", CalendarCatalogApi.translateBody(translated, "[]").media.name)
    }

    @Test fun shouldUseNextCalendarPathAndKeepExplicitDirectAndCustomRoutes() {
        val routes = BangumiNetwork.routes("p1/calendar", "calendar", 0, "")
        assertEquals("https://api.kazumi.fyi/p1/calendar", routes.first().toString())
        assertEquals("api.bgm.tv", routes.last().host)
        assertTrue(BangumiNetwork.routes("p1/calendar", "calendar", 1, "").none { it.host == "api.kazumi.fyi" })
        assertEquals("https://example.com/bgm/p1/calendar", BangumiNetwork.routes("p1/calendar", "calendar", 2, "https://example.com/bgm/").single().toString())
        assertNull(BangumiNetwork.root("https://user:password@example.com/"))
        assertNull(BangumiNetwork.root("https://example.com/?token=bad"))
    }

    @Test fun shouldRespectRateLimitsAndAuthErrorsInsteadOfRotatingHosts() {
        assertFalse(BangumiNetwork.canFallback(CalendarAccountHttpException(429, 60)))
        assertFalse(BangumiNetwork.canFallback(CalendarAccountHttpException(401)))
        assertTrue(BangumiNetwork.canFallback(CalendarAccountHttpException(502)))
        assertTrue(BangumiNetwork.canFallback(IOException("offline")))
        assertTrue(BangumiNetwork.canFallback(IllegalArgumentException("shape")))
    }

    @Test fun shouldProxyOnlyBangumiImageRoutes() {
        assertTrue(BangumiNetwork.image("https://lain.bgm.tv/cover.jpg", true).startsWith("https://wsrv.nl/"))
        assertTrue(BangumiNetwork.image("https://api.bgm.tv/v0/subjects/42/image?type=large", true).startsWith("https://wsrv.nl/"))
        assertEquals("https://api.bgm.tv/v0/me", BangumiNetwork.image("https://api.bgm.tv/v0/me", true))
        assertEquals("https://lain.bgm.tv/a.jpg", BangumiNetwork.image("https://lain.bgm.tv/a.jpg", false))
    }

    @Test fun shouldRecognizeOnlyPositiveNativeFavoriteIdentities() {
        assertEquals(CalendarProvider.BANGUMI, CalendarLocalFollows.nativeProvider("bangumi:subject:42"))
        assertEquals(CalendarProvider.TRAKT, CalendarLocalFollows.nativeProvider("trakt:show:7"))
        for (value in listOf("trakt:show:0", "trakt:show:-1", "tmdb:tv:7", "bangumi:subject:1.5", "bangumi:subject:9223372036854775808")) {
            assertNull(CalendarLocalFollows.nativeProvider(value))
        }
    }
}
