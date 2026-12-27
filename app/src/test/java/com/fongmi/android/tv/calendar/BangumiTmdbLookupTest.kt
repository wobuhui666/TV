package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.bean.Keep
import com.fongmi.android.tv.bean.Vod
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class BangumiTmdbLookupTest {
    private val queries = mutableListOf<String>()

    private fun media(title: String, original: String = "", year: String = "2026", id: String = "tmdb:tv:1") =
        Vod().apply { name = title; originalName = original; this.year = year; this.id = id }

    private fun subject(title: String, original: String = "", year: String = "2026") =
        AiringCalendarEntry(media(title, original, year, "bangumi:subject:4"), LocalDate.of(2026, 12, 27),
            provider = CalendarProvider.BANGUMI, remoteId = 4)

    private fun resolve(entry: AiringCalendarEntry, vararg pages: List<Vod>): Vod? {
        queries.clear()
        val results = mutableListOf<Vod?>()
        BangumiTmdbLookup.resolve(entry, { query, listener ->
            queries.add(query)
            val page = pages.getOrNull(queries.lastIndex)
            if (page == null) listener.onError(IOException()) else listener.onSuccess(page)
        }, results::add)
        return results.single()
    }

    @Test fun shouldUsePremiereYearForRemakesAndPreserveNativeFollow() {
        val entry = subject("魔法骑士雷阿斯", "魔法騎士レイアース", "").copy(
            facts = CalendarFacts(premiere = LocalDate.of(2026, 10, 7)),
            keep = Keep().apply { key = "bangumi:subject:4" }, scheduleKind = CalendarScheduleKind.WEEKLY)
        val old = media("魔法骑士", "魔法騎士レイアース", "1994", "tmdb:tv:2")
        val remake = media("魔法骑士雷阿斯", "魔法騎士レイアース")
        assertSame(remake, resolve(entry, listOf(old, remake, remake)))
        assertEquals(listOf("魔法骑士雷阿斯"), queries)
        assertEquals("bangumi:subject:4", entry.media.id)
        assertEquals(entry.media.id, entry.keep!!.key)
        assertEquals(mapOf(CalendarProvider.BANGUMI to 4L), CalendarMerge.references(entry))
    }

    @Test fun shouldTryOriginalNameForTranslatedSequelAndIgnoreMovie() {
        val entry = subject("侦探已经死了。 第二季", "探偵はもう、死んでいる。 Season 2")
        val show = media("侦探已死", "探偵はもう、死んでいる", "2021")
        val movie = media("侦探已经死了", id = "tmdb:movie:9")
        assertSame(show, resolve(entry, listOf(movie), listOf(show)))
        assertEquals(listOf("侦探已经死了。", "探偵はもう、死んでいる。"), queries)
    }

    @Test fun shouldHandleSeasonAndCourWithoutUsingTheEpisodeYearAsPremiere() {
        val show = media("夜樱家的大作战", year = "2024")
        assertSame(show, resolve(subject("夜樱家的大作战 第二季 第2部分"), listOf(show)))
        assertEquals(listOf("夜樱家的大作战"), queries)
        assertNull(resolve(subject("夜樱家的大作战 第一季"), listOf(show)))
        assertNull(resolve(subject("夜樱家的大作战 第2期", year = "2023"), listOf(show)))
    }

    @Test fun shouldRecognizeRomanNumeralsInTheOriginalNameOnlyWithAnExplicitSeason() {
        val show = media("转生成为魔剑了", "転生したら剣でした", "2022")
        assertSame(show, resolve(subject("转生就是剑 第二季", "転生したら剣でしたⅡ"), emptyList(), listOf(show)))
        assertEquals(listOf("转生就是剑", "転生したら剣でした"), queries)
        assertNull(resolve(subject("転生したら剣でしたⅡ", year = "2022"), listOf(show)))
    }

    @Test fun shouldFallBackOnAmbiguityWithoutPickingTheFirstResult() {
        val rows = listOf(media("乱马½", year = "1989"), media("乱马1/2", year = "2024", id = "tmdb:tv:2"))
        assertNull(resolve(subject("乱马1/2 第三季", "らんま1/2 第3期"), rows))
        assertEquals(listOf("乱马1/2"), queries)
    }

    @Test fun shouldRejectOlderNamesakesAndMoviesForDatedEpisodes() {
        val old = media("同名", "Other", "1990")
        val entry = subject("同名 第二季", "Original Season 2")
        assertNull(resolve(entry, listOf(old), emptyList()))
        val movie = media("同名", id = "tmdb:movie:9")
        assertNull(resolve(subject("同名").copy(episodeLabel = "EP 7"), listOf(movie)))
    }

    @Test fun shouldAllowAnExactMovieButRejectPartialTitlesAndUnmarkedNumbers() {
        val movie = media("仙逆剧场版：弑仙之战", id = "tmdb:movie:9")
        assertSame(movie, resolve(subject("仙逆剧场版 弑仙之战"), listOf(movie)))
        assertNull(resolve(subject("仙逆"), listOf(movie)))
        assertNull(resolve(subject("作品2"), listOf(media("作品"))))
    }

    @Test fun shouldFallBackOnMissingYearMissingResultsOrNetworkError() {
        assertNull(resolve(subject("作品", year = "")))
        assertTrue(queries.isEmpty())
        assertNull(resolve(subject("作品", "作品"), emptyList()))
        assertEquals(listOf("作品"), queries)
        assertNull(resolve(subject("作品", "Original")))
        assertEquals(listOf("作品"), queries)
    }
}
