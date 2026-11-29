package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.LibraryMedia
import com.fongmi.android.tv.bean.Vod
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class CalendarBrowserTest {
    private val day = LocalDate.of(2026, 11, 29)
    private fun entry(id: String, provider: CalendarProvider = CalendarProvider.TMDB, heat: Double? = null,
        rating: Double? = null, title: String = id) = AiringCalendarEntry(Vod().apply { this.id = id; name = title }, day,
        provider = provider, remoteId = if (provider == CalendarProvider.TRAKT) 123 else 0,
        facts = CalendarFacts(setOf("剧情"), setOf("CN"), LocalDate.of(2026, 1, 2), rating, heat))

    @Test fun shouldMergeReliableIdentitiesAndKeepNativeBangumiSeasonsSeparate() {
        val tmdb = entry("tmdb:tv:1", heat = 30.0, rating = 8.0, title = "同名")
        val trakt = entry("tmdb:tv:1", CalendarProvider.TRAKT, 1000.0, 9.0).copy(
            episodes = listOf(LibraryMedia.AiringEpisode(2, 4, "Episode", day.toString(), 24)))
        val bangumi = entry("bangumi:subject:2", CalendarProvider.BANGUMI, title = "同名").copy(remoteId = 2, scheduleKind = CalendarScheduleKind.WEEKLY)
        val merged = CalendarMerge.merge(listOf(trakt, bangumi, tmdb))
        assertEquals(2, merged.size)
        val show = merged.single { it.media.id == tmdb.media.id }
        assertEquals(8.0, show.facts.rating!!, 0.0)
        assertEquals(mapOf(CalendarProvider.TMDB to 1L, CalendarProvider.TRAKT to 123L), show.sourceIds)
        assertEquals(4, show.episodes.single().number())
        assertEquals(CalendarScheduleKind.WEEKLY, merged.single { it.media.id == bangumi.media.id }.scheduleKind)
        assertEquals(show.stableKey, CalendarMerge.merge(listOf(tmdb, trakt)).single().stableKey)
    }

    @Test fun shouldKeepUnknownFieldsLastInBothDirectionsAndFilterAllFields() {
        val known = entry("tmdb:tv:1", rating = 8.0)
        val unknown = entry("tmdb:tv:2").copy(facts = CalendarFacts())
        for (ascending in listOf(true, false)) {
            assertEquals(listOf(known, unknown), CalendarQuery(sort = CalendarSort.RATING, ascending = ascending).apply(listOf(unknown, known)))
        }
        assertEquals(listOf(known), CalendarQuery("剧情", "CN", 2026, 8).apply(listOf(unknown, known)))
        assertTrue(CalendarQuery(country = "JP").apply(listOf(known)).isEmpty())
        assertEquals(2, CalendarQuery().apply(listOf(known, unknown)).size)
    }

    @Test fun shouldCompareHeatWithinEachSourceInsteadOfComparingRawMetrics() {
        val rows = listOf(entry("tmdb:tv:1", heat = 10.0), entry("tmdb:tv:2", heat = 20.0),
            entry("trakt:show:3", CalendarProvider.TRAKT, heat = 10000.0), entry("trakt:show:4", CalendarProvider.TRAKT, heat = 20000.0))
        val values = CalendarMerge.merge(rows).associate { it.media.id to it.facts.heat }
        assertEquals(values["tmdb:tv:1"], values["trakt:show:3"])
        assertEquals(values["tmdb:tv:2"], values["trakt:show:4"])
    }

    @Test fun shouldKeepChineseTranslationFromAnAlternativeSourceWithoutReplacingItsIdentityOrRating() {
        val tmdb = entry("tmdb:tv:1", rating = 7.0, title = "English")
        val trakt = entry("tmdb:tv:1", CalendarProvider.TRAKT, rating = 9.0, title = "中文译名").also { it.media.content = "中文简介" }
        val merged = CalendarMerge.merge(listOf(tmdb, trakt)).single()
        assertEquals("中文译名", merged.media.name)
        assertEquals("中文简介", merged.media.content)
        assertEquals(tmdb.media.id, merged.media.id)
        assertEquals(7.0, merged.facts.rating!!, 0.0)
        assertEquals("English", tmdb.media.name)
    }

    @Test fun shouldReadEveryGenreAndNumericFieldFromTmdb() {
        val body = """{"genre_ids":[10759,16,35,10765],"origin_country":["JP"],"first_air_date":"2005-04-22","vote_average":8.1,"vote_count":266,"popularity":488.2}"""
        val facts = CalendarFacts.tmdb(JsonParser.parseString(body).asJsonObject)
        assertTrue("科幻奇幻" in facts.genres)
        assertEquals(setOf("JP"), facts.countries)
        assertEquals(2005, facts.premiere!!.year)
        assertEquals(488.2, facts.heat!!, .001)
    }

    @Test fun shouldLoadAllPagesAndRetryOnlyFailedPagesWithinFourRequests() {
        val source = FakeCatalog()
        val results = mutableListOf<AiringCalendarResult>()
        val repository = CalendarBrowserRepository(source, results::add)
        repository.loadPublic(CalendarSelection.TMDB, day)
        source.complete(day, 1, AiringCalendarPage(listOf(entry("tmdb:tv:1", rating = 6.0)), 1, 7))
        assertTrue(source.pending.size <= 4)
        var failed = false
        while (source.pending.isNotEmpty()) {
            val request = source.pending.first()
            if (request.day == day && request.page == 4 && !failed) { failed = true; source.fail(request) }
            else source.succeed(request, if (request.day == day) AiringCalendarPage(listOf(entry("tmdb:tv:${request.page}", rating = request.page.toDouble())), request.page, 7)
                else AiringCalendarPage(emptyList()))
            assertTrue(source.pending.size <= 4)
        }
        assertEquals(6, results.last().items.size)
        assertTrue(results.last().failed)
        val before = source.calls.size
        repository.retry()
        assertEquals(1, source.calls.size - before)
        assertEquals(4, source.pending.single().page)
        source.succeed(source.pending.single(), AiringCalendarPage(listOf(entry("tmdb:tv:4", rating = 10.0)), 4, 7))
        assertEquals(7, results.last().items.size)
        assertFalse(results.last().failed)
        assertFalse(results.last().loading)
        assertEquals("tmdb:tv:4", CalendarQuery(sort = CalendarSort.RATING).apply(results.last().items).first().media.id)
        repository.close()
    }

    @Test fun shouldDiscardLateResultsAfterChangingDate() {
        val source = FakeCatalog()
        val results = mutableListOf<AiringCalendarResult>()
        val repository = CalendarBrowserRepository(source, results::add)
        repository.loadPublic(CalendarSelection.TMDB, day)
        val old = source.pending.first()
        repository.loadPublic(CalendarSelection.TMDB, day.plusDays(1))
        val count = results.size
        old.listener.onSuccess(AiringCalendarPage(listOf(entry("tmdb:tv:1"))))
        assertEquals(count, results.size)
        assertTrue(results.last().items.isEmpty())
        repository.close()
    }

    @Test fun shouldKeepOtherSourcesVisibleWhenOneSourceFails() {
        val source = FakeCatalog()
        val results = mutableListOf<AiringCalendarResult>()
        val repository = CalendarBrowserRepository(source, results::add)
        repository.loadPublic(CalendarSelection.ALL, day)
        while (source.pending.isNotEmpty()) {
            val request = source.pending.first()
            if (request.provider == CalendarProvider.TRAKT) source.fail(request)
            else source.succeed(request, AiringCalendarPage(if (request.day == day)
                listOf(entry(if (request.provider == CalendarProvider.TMDB) "tmdb:tv:1" else "bangumi:subject:2", request.provider)) else emptyList()))
        }
        assertEquals(2, results.last().items.size)
        assertTrue(results.last().failed)
        assertEquals(setOf(CalendarProvider.TRAKT), results.last().issues.keys)
        repository.retry()
        assertTrue(source.pending.all { it.provider == CalendarProvider.TRAKT })
        repository.close()
    }

    @Test fun shouldFlagApiLimitWithoutRequestingAnInvalidPage() {
        val source = FakeCatalog()
        val results = mutableListOf<AiringCalendarResult>()
        val repository = CalendarBrowserRepository(source, results::add)
        repository.loadPublic(CalendarSelection.TMDB, day)
        source.complete(day, 1, AiringCalendarPage(emptyList(), 1, 501))
        while (source.pending.isNotEmpty()) {
            val request = source.pending.first()
            source.succeed(request, AiringCalendarPage(emptyList(), request.page, if (request.day == day) 501 else 1))
        }
        assertTrue(source.calls.none { it.page > 500 })
        assertEquals("limit", results.last().issues[CalendarProvider.TMDB])
        assertFalse(results.last().loading)
        repository.close()
    }

    @Test fun shouldShowSelectedDateWithoutWaitingForOtherDatesOrFetchingEveryBangumiDetail() {
        val source = FakeCatalog()
        val results = mutableListOf<AiringCalendarResult>()
        val repository = CalendarBrowserRepository(source, results::add)
        repository.loadPublic(CalendarSelection.BANGUMI, day)
        source.complete(day, 1, AiringCalendarPage((1..30).map { entry("bangumi:subject:$it", CalendarProvider.BANGUMI) }))
        assertEquals(30, results.last().items.size)
        assertFalse(results.last().loading)
        assertTrue(results.last().enriching)
        assertEquals(0, source.detailCalls)
        assertEquals(1, source.pending.size)
        repository.close()
    }

    private class FakeCatalog : CalendarCatalogSource {
        data class Request(val day: LocalDate, val page: Int, val listener: TmdbLibraryApi.Listener<AiringCalendarPage>, val provider: CalendarProvider)
        val pending = mutableListOf<Request>()
        val calls = mutableListOf<Request>()
        var detailCalls = 0
        override fun page(provider: CalendarProvider, date: LocalDate, page: Int, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarPage>) {
            Request(date, page, listener, provider).also { pending.add(it); calls.add(it) }
        }
        override fun enrich(entry: AiringCalendarEntry, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarEntry>) { detailCalls++; listener.onSuccess(entry) }
        override fun cancel(tag: Any) { pending.clear() }
        fun complete(day: LocalDate, page: Int, value: AiringCalendarPage) = succeed(pending.first { it.day == day && it.page == page }, value)
        fun succeed(request: Request, value: AiringCalendarPage) { pending.remove(request); request.listener.onSuccess(value) }
        fun fail(request: Request) { pending.remove(request); request.listener.onError(IOException("offline")) }
    }
}
