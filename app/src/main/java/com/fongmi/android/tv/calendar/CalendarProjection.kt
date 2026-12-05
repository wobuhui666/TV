package com.fongmi.android.tv.calendar

import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** One latest snapshot, one worker. Focus changes reuse the completed projection. */
internal class CalendarProjection(
    private val execute: (() -> Unit) -> Unit,
    private val post: (() -> Unit) -> Unit,
    private val project: (List<AiringCalendarEntry>, Boolean, CalendarQuery, LocalDate) -> List<AiringCalendarEntry> = { items, aggregate, query, date ->
        val day = items.filter { it.date == date }
        query.apply(if (aggregate) CalendarMerge.merge(day) else day)
    }
) {
    private data class Request(val ticket: Int, val result: AiringCalendarResult, val aggregate: Boolean,
        val query: CalendarQuery, val date: LocalDate, val listener: (AiringCalendarResult) -> Unit)
    private val generation = AtomicInteger()
    private val pending = AtomicReference<Request?>()
    private val running = AtomicBoolean()
    private var cachedRequest: Request? = null
    private var cachedItems = emptyList<AiringCalendarEntry>()

    fun submit(result: AiringCalendarResult, aggregate: Boolean, query: CalendarQuery, date: LocalDate,
        listener: (AiringCalendarResult) -> Unit) {
        pending.set(Request(generation.incrementAndGet(), result, aggregate, query, date, listener))
        pump()
    }

    private fun pump() {
        if (!running.compareAndSet(false, true)) return
        execute {
            try {
                while (true) {
                    val next = pending.getAndSet(null) ?: break
                    val previous = cachedRequest
                    if (previous == null || previous.result.items !== next.result.items || previous.aggregate != next.aggregate ||
                        previous.query != next.query || previous.date != next.date) {
                        cachedItems = project(next.result.items, next.aggregate, next.query, next.date)
                        cachedRequest = next
                    }
                    val snapshot = next.result.copy(items = cachedItems)
                    post { if (generation.get() == next.ticket) next.listener(snapshot) }
                }
            } finally {
                running.set(false)
                if (pending.get() != null) pump()
            }
        }
    }

    fun cancel() { generation.incrementAndGet(); pending.set(null) }
}
