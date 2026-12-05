package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.Keep
import java.time.LocalDate
import java.util.ArrayDeque

/** Whole-day catalogues are loaded before client-side pagination; failed sources remain independent. */
internal class CalendarBrowserRepository(
    private val source: CalendarCatalogSource,
    private val listener: (AiringCalendarResult) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    constructor(apiKey: String, clientId: String, listener: (AiringCalendarResult) -> Unit) :
        this(CalendarCatalogApi(apiKey, clientId), listener)

    private data class Job(val key: String, val provider: CalendarProvider, val priority: Int = 0, val order: Long = 0, val run: (Int) -> Unit)
    private data class Cached(val time: Long, val page: AiringCalendarPage)
    private val tag = Any()
    private val queue = java.util.PriorityQueue<Job>(compareBy<Job> { it.priority }.thenBy { it.order })
    private val queuedKeys = mutableSetOf<String>()
    private var nextOrder = 0L
    private val active = linkedMapOf<String, Job>()
    private val failures = linkedMapOf<String, Job>()
    private val rows = linkedMapOf<String, AiringCalendarEntry>()
    private var rowsDirty = true
    private var rowSnapshot = emptyList<AiringCalendarEntry>()
    private val issues = linkedMapOf<CalendarProvider, String>()
    private val updateDates = linkedSetOf<LocalDate>()
    private val pageCache = object : LinkedHashMap<String, Cached>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 128
    }
    private val enriched = object : LinkedHashMap<String, Pair<Long, AiringCalendarEntry>>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, AiringCalendarEntry>>?) = size > 512
    }
    private val following = ArrayDeque<Pair<CalendarProvider, (() -> Unit) -> Unit>>()
    private val followingFailures = linkedMapOf<CalendarProvider, (() -> Unit) -> Unit>()
    private val accountLoaders = mutableMapOf<CalendarProvider, AccountCalendarLoader>()
    private var localLoader: AiringCalendarRepository? = null
    private var localRetryDone: (() -> Unit)? = null
    private var generation = 0
    private var pumping = false
    private var loadingFollowing = false
    private var closed = false
    private var aggregate = false
    private var hasKeeps = false

    fun loadPublic(selection: CalendarSelection, date: LocalDate) {
        reset(selection)
        val providers = selection.provider?.let(::listOf) ?: CalendarProvider.entries
        providers.forEach { requestPage(it, date, 1) }
        val week = AiringCalendarIndex.weekStart(date)
        providers.forEach { provider -> repeat(7) { day ->
            val other = week.plusDays(day.toLong())
            if (other != date) probe(provider, other)
        } }
        publish(); pump()
    }

    fun loadFollowing(selection: CalendarSelection, week: LocalDate, keeps: List<Keep>, apiKey: String, sync: Boolean = false) {
        reset(selection)
        val ticket = generation
        val providers = selection.provider?.let(::listOf) ?: CalendarProvider.entries
        if (CalendarProvider.TMDB in providers && AiringCalendarIndex.keepsByMedia(keeps).isNotEmpty()) {
            hasKeeps = true
            var started = false
            following.add(CalendarProvider.TMDB to { done ->
                localRetryDone = done
                if (started && localLoader != null) localLoader?.retry()
                else {
                    started = true
                    localLoader?.close()
                    localLoader = AiringCalendarRepository(apiKey) { result ->
                        if (current(ticket)) {
                            acceptFollowing(CalendarProvider.TMDB, result)
                            if (!result.loading) localRetryDone?.also { localRetryDone = null; it() }
                        }
                    }.also { it.loadPersonal(week, keeps) }
                }
            })
        }
        for (provider in CalendarProvider.entries.filter { it != CalendarProvider.TMDB }) {
            val native = keeps.filter { CalendarLocalFollows.nativeProvider(it.key) == provider &&
                (selection == CalendarSelection.ALL || selection == CalendarSelection.TMDB || provider in providers) }
            if (native.isNotEmpty()) {
                hasKeeps = true
                repeat(7) { day ->
                    requestPage(provider, week.plusDays(day.toLong()), 1) { entry ->
                        native.firstOrNull { CalendarLocalFollows.nativeId(it.key) == entry.remoteId }?.let { entry.copy(keep = it) }
                    }
                }
            }
            if (provider !in providers) continue
            if (CalendarAccountStore.token(provider) != null) following.add(provider to { done ->
                accountLoaders.remove(provider)?.close()
                accountLoaders[provider] = AccountCalendarLoader { result ->
                    if (current(ticket)) {
                        acceptFollowing(provider, result)
                        if (!result.loading) done()
                    }
                }.also { it.load(provider, week, sync) }
            }) else if (!aggregate && native.isEmpty()) issues[provider] = "account"
        }
        loadingFollowing = following.isNotEmpty()
        publish()
        nextFollowing()
    }

    private fun acceptFollowing(provider: CalendarProvider, result: AiringCalendarResult) {
        hasKeeps = hasKeeps || result.hasKeeps
        result.items.forEach(::add)
        if (result.failed) issues[provider] = if (result.unauthorized) "account" else "schedule"
        else issues.remove(provider)
        publish()
    }

    private fun nextFollowing() {
        val next = following.pollFirst()
        if (next == null) { loadingFollowing = false; publish(); pump(); return }
        loadingFollowing = true
        var finished = false
        val ticket = generation
        next.second {
            if (current(ticket) && !finished) {
                finished = true
                if (next.first in issues) followingFailures[next.first] = next.second else followingFailures.remove(next.first)
                nextFollowing()
            }
        }
    }

    private fun requestPage(provider: CalendarProvider, date: LocalDate, page: Int,
        select: (AiringCalendarEntry) -> AiringCalendarEntry? = { it }) {
        val cacheKey = "${provider.id}|$date|$page"
        val jobKey = "page|$cacheKey"
        enqueue(Job(jobKey, provider) { ticket ->
            val callback = object : TmdbLibraryApi.Listener<AiringCalendarPage> {
                override fun onSuccess(value: AiringCalendarPage) {
                    if (!current(ticket)) return
                    if (value.page != page || value.totalPages < page) { onError(IllegalArgumentException("Invalid calendar page")); return }
                    pageCache[cacheKey] = Cached(clock(), value)
                    if (value.items.isNotEmpty()) updateDates.add(date)
                    value.items.filter { it.date == date }.mapNotNull(select).forEach(::add)
                    if (page == 1) {
                        if (value.totalPages > 500) issues[provider] = "limit"
                        for (number in 2..value.totalPages.coerceAtMost(500)) requestPage(provider, date, number, select)
                    }
                    finish(jobKey, ticket, null)
                }
                override fun onError(error: Exception) = finish(jobKey, ticket, error)
            }
            val cached = pageCache[cacheKey]?.takeIf { clock() - it.time in 0 until TTL }
            if (cached != null) callback.onSuccess(cached.page) else source.page(provider, date, page, tag, callback)
        })
    }

    private fun probe(provider: CalendarProvider, date: LocalDate) {
        val cacheKey = "${provider.id}|$date|1"
        val key = "indicator|$cacheKey"
        enqueue(Job(key, provider) { ticket ->
            val callback = object : TmdbLibraryApi.Listener<AiringCalendarPage> {
                override fun onSuccess(value: AiringCalendarPage) {
                    if (!current(ticket)) return
                    pageCache[cacheKey] = Cached(clock(), value)
                    if (value.items.isNotEmpty()) updateDates.add(date)
                    finish(key, ticket, null)
                }
                override fun onError(error: Exception) = finish(key, ticket, error)
            }
            val cached = pageCache[cacheKey]?.takeIf { clock() - it.time in 0 until TTL }
            if (cached != null) callback.onSuccess(cached.page) else source.page(provider, date, 1, tag, callback)
        })
    }

    private fun add(entry: AiringCalendarEntry) {
        val key = "${entry.provider.id}|${entry.media.id}|${entry.date}"
        val metadataKey = "${entry.provider.id}|${entry.media.id}"
        val previous = rows[key]
        val incoming = if (previous?.scheduleKind == CalendarScheduleKind.EXACT && entry.scheduleKind == CalendarScheduleKind.WEEKLY)
            previous.copy(keep = previous.keep ?: entry.keep, facts = previous.facts.copy(heat = entry.facts.heat ?: previous.facts.heat))
        else entry.copy(keep = entry.keep ?: previous?.keep)
        val cached = enriched[metadataKey]?.takeIf { clock() - it.first in 0 until TTL }?.second
        val value = if (cached == null) incoming else incoming.copy(media = cached.media, facts = cached.facts)
        rows[key] = value
        rowsDirty = true
        // Public Bangumi's weekly feed already carries filter fields. Fetch its overview only on focus.
        if (cached != null || entry.provider in listOf(CalendarProvider.TMDB, CalendarProvider.BANGUMI) && entry.facts != CalendarFacts()) return
        val jobKey = "metadata|$metadataKey"
        enqueue(Job(jobKey, entry.provider) { ticket ->
            source.enrich(entry, tag, object : TmdbLibraryApi.Listener<AiringCalendarEntry> {
                override fun onSuccess(value: AiringCalendarEntry) {
                    if (!current(ticket)) return
                    enriched[metadataKey] = clock() to value
                    rows.entries.filter { it.value.provider == entry.provider && it.value.media.id == entry.media.id }.forEach {
                        it.setValue(it.value.copy(media = value.media, facts = value.facts))
                    }
                    rowsDirty = true
                    finish(jobKey, ticket, null)
                }
                override fun onError(error: Exception) = finish(jobKey, ticket, error)
            })
        })
    }

    private fun enqueue(job: Job) {
        if (job.key in active || job.key in queuedKeys || job.key in failures) return
        val priority = when {
            job.key.startsWith("page|") -> 0
            job.key.startsWith("metadata|") -> 1
            else -> 2
        }
        queuedKeys.add(job.key)
        queue.add(job.copy(priority = priority, order = ++nextOrder))
    }

    private fun pump() {
        if (pumping || closed || loadingFollowing) return
        pumping = true
        try {
            while (active.size < 4 && queue.isNotEmpty()) {
                val next = queue.peek()
                // Leave one metadata slot for the focused work; other dates never fill the queue.
                if (next.priority > 0 && active.size >= 3 || next.priority == 2 && active.values.any { it.priority == 2 }) break
                val job = queue.remove()
                queuedKeys.remove(job.key)
                active[job.key] = job
                try { job.run(generation) } catch (error: Exception) { finish(job.key, generation, error) }
            }
        } finally { pumping = false }
    }

    private fun finish(key: String, ticket: Int, error: Exception?) {
        if (!current(ticket)) return
        val job = active.remove(key) ?: return
        if (error != null) {
            failures[key] = job
            issues[job.provider] = if (error is CalendarAccountHttpException && error.status == 401) "account"
                else if (key.startsWith("metadata|")) "metadata" else "schedule"
        } else failures.remove(key)
        publish(); pump()
    }

    fun retry() {
        if (closed || loadingFollowing || active.isNotEmpty()) return
        val retry = failures.values.toList()
        failures.clear()
        issues.entries.removeAll { it.value != "limit" }
        retry.forEach(::enqueue)
        following.addAll(followingFailures.map { it.key to it.value })
        publish(); nextFollowing()
    }

    private fun publish() {
        if (closed) return
        if (rowsDirty) { rowSnapshot = rows.values.toList(); rowsDirty = false }
        val jobs = queue.asSequence() + active.values.asSequence()
        val loading = loadingFollowing || following.isNotEmpty() || jobs.any { it.priority == 0 }
        listener(AiringCalendarResult(rowSnapshot, loading,
            issues.isNotEmpty(), hasKeeps = hasKeeps, knownUpdateDates = updateDates + rowSnapshot.map { it.date }, issues = issues.toMap(),
            enriching = !loading && (queue.isNotEmpty() || active.isNotEmpty())))
    }

    private fun reset(selection: CalendarSelection) {
        cancel(); rows.clear(); rowsDirty = true; issues.clear(); updateDates.clear(); followingFailures.clear()
        aggregate = selection == CalendarSelection.ALL; hasKeeps = false
    }
    private fun current(ticket: Int) = !closed && ticket == generation
    fun cancel() {
        generation++; queue.clear(); queuedKeys.clear(); active.clear(); failures.clear(); following.clear(); loadingFollowing = false; localRetryDone = null
        source.cancel(tag); localLoader?.cancel(); accountLoaders.values.forEach { it.cancel() }
    }
    fun close() {
        cancel(); closed = true; localLoader?.close(); accountLoaders.values.forEach { it.close() }
        pageCache.clear(); enriched.clear()
    }
    companion object { private const val TTL = 30 * 60_000L }
}
