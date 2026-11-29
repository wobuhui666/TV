package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

enum class CalendarWriteStatus { PENDING, SAVED, REMOVED, FAILED, DISCONNECTED, NO_LINK, UNCHANGED }
private class CalendarNoLinkException : IOException("No reliable title identity")

data class CalendarWriteResult(val mediaId: String, val following: Boolean,
    val targets: Map<CalendarFollowTarget, CalendarWriteStatus>, val busy: Boolean)

internal interface CalendarFollowWriter {
    fun status(entry: AiringCalendarEntry, target: CalendarFollowTarget): CalendarWriteStatus?
    fun followed(entry: AiringCalendarEntry, target: CalendarFollowTarget): Boolean
    fun write(entry: AiringCalendarEntry, target: CalendarFollowTarget, following: Boolean, listener: TmdbLibraryApi.Listener<Boolean>)
    fun cancel()
}

/** Successful writes are never rolled back or replayed because another account failed. */
internal class CalendarFollowCoordinator(
    private val writer: CalendarFollowWriter = AccountFollowWriter(),
    private val listener: (CalendarWriteResult) -> Unit
) {
    private var entry: AiringCalendarEntry? = null
    private var following = true
    private var generation = 0
    private var busy = false
    private val outcomes = linkedMapOf<CalendarFollowTarget, CalendarWriteStatus>()
    fun followed(entry: AiringCalendarEntry, target: CalendarFollowTarget) = writer.followed(entry, target)

    fun apply(entry: AiringCalendarEntry, following: Boolean, targets: Set<CalendarFollowTarget>) {
        if (busy) return
        generation++; this.entry = entry; this.following = following
        outcomes.clear()
        targets.sortedBy { it.ordinal }.forEach { outcomes[it] = CalendarWriteStatus.PENDING }
        busy = true; publish(); next(generation)
    }
    fun retry() {
        if (busy || entry == null) return
        outcomes.replaceAll { _, status -> if (status == CalendarWriteStatus.FAILED) CalendarWriteStatus.PENDING else status }
        busy = true; publish(); next(++generation)
    }
    private fun next(ticket: Int) {
        if (ticket != generation) return
        val work = entry ?: return
        val target = outcomes.entries.firstOrNull { it.value == CalendarWriteStatus.PENDING }?.key
        if (target == null) { busy = false; publish(); return }
        val unavailable = writer.status(work, target)
        if (unavailable != null) { outcomes[target] = unavailable; publish(); next(ticket); return }
        val complete = if (following) CalendarWriteStatus.SAVED else CalendarWriteStatus.REMOVED
        if (writer.followed(work, target) == following) { outcomes[target] = complete; publish(); next(ticket); return }
        try {
            writer.write(work, target, following, object : TmdbLibraryApi.Listener<Boolean> {
                override fun onSuccess(value: Boolean) {
                    if (ticket != generation) return
                    outcomes[target] = if (value) complete else CalendarWriteStatus.UNCHANGED
                    publish(); next(ticket)
                }
                override fun onError(error: Exception) {
                    if (ticket != generation) return
                    outcomes[target] = when {
                        error is CalendarNoLinkException -> CalendarWriteStatus.NO_LINK
                        error is CalendarAccountHttpException && error.status == 401 -> CalendarWriteStatus.DISCONNECTED
                        else -> CalendarWriteStatus.FAILED
                    }
                    publish(); next(ticket)
                }
            })
        } catch (_: Exception) { outcomes[target] = CalendarWriteStatus.FAILED; publish(); next(ticket) }
    }
    private fun publish() { entry?.let { listener(CalendarWriteResult(it.media.id, following, outcomes.toMap(), busy)) } }
    fun cancel() { generation++; busy = false; writer.cancel() }
}

private class AccountFollowWriter : CalendarFollowWriter {
    private val tag = Any()
    private var generation = 0
    private val followLists = mutableMapOf<CalendarProvider, List<CalendarFollow>>()
    private val followIds = mutableMapOf<CalendarProvider, Set<Long>>()
    private val mediaIds = mutableMapOf<CalendarProvider, Set<String>>()
    private fun provider(target: CalendarFollowTarget) = if (target == CalendarFollowTarget.BANGUMI) CalendarProvider.BANGUMI else CalendarProvider.TRAKT
    override fun status(entry: AiringCalendarEntry, target: CalendarFollowTarget): CalendarWriteStatus? {
        if (target == CalendarFollowTarget.LOCAL) return null
        val provider = provider(target)
        if (CalendarAccountStore.token(provider) == null) return CalendarWriteStatus.DISCONNECTED
        if (provider == CalendarProvider.TRAKT && CalendarAccountStore.traktClientId.isBlank()) return CalendarWriteStatus.DISCONNECTED
        val ids = CalendarMerge.references(entry)
        return if (provider !in ids && !(provider == CalendarProvider.TRAKT && CalendarProvider.TMDB in ids)) CalendarWriteStatus.NO_LINK else null
    }
    override fun followed(entry: AiringCalendarEntry, target: CalendarFollowTarget): Boolean {
        if (target == CalendarFollowTarget.LOCAL) return CalendarLocalFollows.matching(entry).isNotEmpty()
        val provider = provider(target)
        val follows = CalendarAccountStore.follows(provider)
        if (followLists[provider] !== follows) {
            followLists[provider] = follows
            followIds[provider] = follows.map { it.remoteId }.toSet()
            mediaIds[provider] = follows.map { it.media.id }.toSet()
        }
        return CalendarMerge.references(entry)[provider] in followIds[provider].orEmpty() || entry.media.id in mediaIds[provider].orEmpty()
    }
    override fun write(entry: AiringCalendarEntry, target: CalendarFollowTarget, following: Boolean, listener: TmdbLibraryApi.Listener<Boolean>) {
        if (target == CalendarFollowTarget.LOCAL) {
            CalendarLocalFollows.setFollowing(entry, following); listener.onSuccess(true); return
        }
        val provider = provider(target)
        val ticket = generation
        fun writeWithId(id: Long) {
            if (ticket != generation) return
            val saved = CalendarAccountStore.follows(provider).firstOrNull { it.remoteId == id }
            val follow = CalendarFollow(provider, id, entry.media, saved?.status ?: 0)
            CalendarAccountSession.withToken(provider, object : TmdbLibraryApi.Listener<CalendarAccountToken> {
                override fun onSuccess(value: CalendarAccountToken) {
                    if (ticket != generation) return
                    CalendarAccountStore.invalidateSync(provider)
                    val callback = object : TmdbLibraryApi.Listener<Boolean> {
                        override fun onSuccess(value: Boolean) {
                            if (ticket != generation) return
                            if (value) {
                                val remaining = CalendarAccountStore.follows(provider).filter { it.remoteId != id }
                                CalendarAccountStore.saveFollows(provider, if (following) remaining + follow else remaining)
                                // The mutation updates a snapshot, not a complete account import.
                                CalendarAccountStore.invalidateSync(provider)
                            }
                            listener.onSuccess(value)
                        }
                        override fun onError(error: Exception) { if (ticket == generation) listener.onError(error) }
                    }
                    if (provider == CalendarProvider.TRAKT) TraktAccountApi.setFollowing(follow, following, CalendarAccountStore.traktClientId, value, tag, callback)
                    else BangumiAccountApi.setFollowing(follow, following, value, tag, callback)
                }
                override fun onError(error: Exception) { if (ticket == generation) listener.onError(error) }
            })
        }
        val id = CalendarMerge.references(entry)[provider]
        if (id != null) { writeWithId(id); return }
        val key = DiscoverMediaKey.parse(entry.media.id)
        if (provider != CalendarProvider.TRAKT || key == null || key.isMovie) { listener.onError(CalendarNoLinkException()); return }
        val url = "https://api.trakt.tv/search/tmdb/${key.id}?type=show".toHttpUrl()
        CalendarHttpClient.get(url, tag, mapOf("trakt-api-key" to CalendarAccountStore.traktClientId, "trakt-api-version" to "2"), { body ->
            val root = JsonParser.parseString(body)
            require(root.isJsonArray) { "Invalid Trakt identity response" }
            root.asJsonArray.mapNotNull { row -> runCatching {
                val ids = row.asJsonObject.getAsJsonObject("show").getAsJsonObject("ids")
                if (ids.get("tmdb")?.asBigDecimal?.longValueExact() == key.id) ids.get("trakt")?.asBigDecimal?.longValueExact()?.takeIf { it > 0 } else null
            }.getOrNull() }.distinct().singleOrNull()
        }, object : TmdbLibraryApi.Listener<Long?> {
            override fun onSuccess(value: Long?) { if (ticket == generation) { if (value == null) listener.onError(CalendarNoLinkException()) else writeWithId(value) } }
            override fun onError(error: Exception) { if (ticket == generation) listener.onError(error) }
        })
    }
    override fun cancel() { generation++; CalendarAccountHttp.cancel(tag); CalendarHttpClient.cancel(tag) }
}
