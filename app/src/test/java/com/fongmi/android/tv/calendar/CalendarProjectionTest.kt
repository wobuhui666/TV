package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.bean.Vod
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CalendarProjectionTest {
    private val date = LocalDate.of(2026, 11, 29)

    @Test fun shouldCoalescePendingSnapshotsAndNeverCalculateOnTheCaller() {
        val work = mutableListOf<() -> Unit>()
        val deliveries = mutableListOf<() -> Unit>()
        val results = mutableListOf<AiringCalendarResult>()
        var computations = 0
        val projection = CalendarProjection(work::add, deliveries::add) { rows, _, _, _ -> computations++; rows }
        repeat(100) { index ->
            projection.submit(AiringCalendarResult(listOf(entry(index)), true, false), false, CalendarQuery(), date, results::add)
        }
        assertEquals(0, computations)
        assertEquals(1, work.size)
        work.removeAt(0).invoke()
        assertEquals(1, computations)
        deliveries.forEach { it() }
        assertEquals("tmdb:tv:100", results.single().items.single().media.id)
    }

    @Test fun shouldReuseSortedRowsForStatusUpdatesAndDropCancelledDeliveries() {
        val work = mutableListOf<() -> Unit>()
        val deliveries = mutableListOf<() -> Unit>()
        val results = mutableListOf<AiringCalendarResult>()
        var computations = 0
        val projection = CalendarProjection(work::add, deliveries::add) { rows, _, _, _ -> computations++; rows }
        val rows = listOf(entry(1))
        projection.submit(AiringCalendarResult(rows, true, false), true, CalendarQuery(), date, results::add)
        work.removeAt(0).invoke(); deliveries.removeAt(0).invoke()
        projection.submit(AiringCalendarResult(rows, false, true), true, CalendarQuery(), date, results::add)
        work.removeAt(0).invoke(); deliveries.removeAt(0).invoke()
        assertEquals(1, computations)
        assertFalse(results.last().loading)
        assertTrue(results.last().failed)
        assertSame(results.first().items, results.last().items)
        projection.submit(AiringCalendarResult(rows, false, false), true, CalendarQuery(country = "JP"), date, results::add)
        work.removeAt(0).invoke()
        projection.cancel()
        deliveries.removeAt(0).invoke()
        assertEquals(2, results.size)
        assertEquals(2, computations)
    }

    @Test fun shouldReadEachTitleOncePerSortInsteadOfOncePerComparison() {
        var reads = 0
        val entries = (1..1000).map { index -> AiringCalendarEntry(object : Vod() {
            override fun getName(): String { reads++; return "作品 $index" }
        }.apply { id = "tmdb:tv:$index" }, date, facts = CalendarFacts(heat = 1.0)) }
        val sorted = CalendarQuery().apply(entries)
        assertEquals(1000, reads)
        assertEquals(1000, sorted.size)
    }

    private fun entry(index: Int) = AiringCalendarEntry(Vod().apply { id = "tmdb:tv:${index + 1}"; name = "Title $index" }, date)
}
