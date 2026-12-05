package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.fongmi.android.tv.bean.Vod
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.LocalDate

internal interface CalendarCatalogSource {
    fun page(provider: CalendarProvider, date: LocalDate, page: Int, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarPage>)
    fun enrich(entry: AiringCalendarEntry, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarEntry>)
    fun cancel(tag: Any)
}

internal class CalendarCatalogApi(private val apiKey: String, private val clientId: String) : CalendarCatalogSource {
    override fun page(provider: CalendarProvider, date: LocalDate, page: Int, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarPage>) {
        when (provider) {
            CalendarProvider.TMDB -> TmdbLibraryApi.calendarPage(date, page, apiKey, tag, listener)
            CalendarProvider.TRAKT -> TraktCalendarApi.airingOn(date, page, clientId, tag, listener)
            CalendarProvider.BANGUMI -> BangumiCalendarApi.airingOn(date, page, tag, listener)
        }
    }

    override fun enrich(entry: AiringCalendarEntry, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarEntry>) {
        if (entry.provider == CalendarProvider.BANGUMI) { BangumiCalendarApi.detail(entry, tag, listener); return }
        val key = DiscoverMediaKey.parse(entry.media.id)?.takeUnless { it.isMovie }
        if (key == null) { translate(entry, tag, listener); return }
        TmdbLibraryApi.calendarDetail(key, apiKey, tag, object : TmdbLibraryApi.Listener<TmdbLibraryApi.CalendarMetadata> {
            override fun onSuccess(value: TmdbLibraryApi.CalendarMetadata) {
                val detail = value.metadata().detail()
                val media = copyMedia(entry.media).apply {
                    if (detail.title.isNotBlank()) name = detail.title
                    if (detail.originalTitle.isNotBlank()) originalName = detail.originalTitle
                    if (detail.overview.isNotBlank()) content = detail.overview
                    if (detail.poster.isNotBlank()) pic = detail.poster
                    if (detail.backdrop.isNotBlank()) backdrop = detail.backdrop
                    if (year.isBlank()) year = detail.year
                    if (genreText.isBlank()) genreText = detail.genres
                }
                val facts = if (entry.provider == CalendarProvider.TMDB) value.facts() else entry.facts.copy(
                    genres = entry.facts.genres.ifEmpty { value.facts().genres },
                    countries = entry.facts.countries.ifEmpty { value.facts().countries },
                    premiere = entry.facts.premiere ?: value.facts().premiere)
                val enriched = entry.copy(media = media, facts = facts)
                if (entry.provider == CalendarProvider.TRAKT && (!chinese(media.name) || !chinese(media.content))) translate(enriched, tag, listener)
                else listener.onSuccess(enriched)
            }
            override fun onError(error: Exception) {
                if (entry.provider == CalendarProvider.TRAKT) translate(entry, tag, listener) else listener.onError(error)
            }
        })
    }

    private fun translate(entry: AiringCalendarEntry, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarEntry>) {
        if (entry.provider != CalendarProvider.TRAKT || entry.remoteId <= 0 || clientId.isBlank()) { listener.onSuccess(entry); return }
        val url = "https://api.trakt.tv/shows/${entry.remoteId}/translations".toHttpUrl().newBuilder().addQueryParameter("language", "zh").build()
        CalendarHttpClient.get(url, tag, mapOf("trakt-api-key" to clientId, "trakt-api-version" to "2"),
            { translateBody(entry, it) }, listener)
    }

    override fun cancel(tag: Any) { TmdbLibraryApi.cancel(tag); CalendarHttpClient.cancel(tag) }

    companion object {
        internal fun chinese(text: String) = text.any { it in '\u3400'..'\u9fff' }
        internal fun copyMedia(source: Vod) = Vod().apply {
            id = source.id; name = source.name; originalName = source.originalName; pic = source.pic
            backdrop = source.backdrop; year = source.year; remarks = source.remarks
            content = source.content; typeName = source.typeName; genreText = source.genreText
        }
        internal fun translateBody(entry: AiringCalendarEntry, body: String): AiringCalendarEntry {
            val root = JsonParser.parseString(body)
            require(root.isJsonArray) { "Invalid Trakt translations" }
            val translations = root.asJsonArray.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }
                .filter { CalendarFacts.text(it, "language").equals("zh", true) }
                .sortedBy { if (CalendarFacts.text(it, "country").equals("cn", true)) 0 else 1 }
            val media = copyMedia(entry.media)
            if (!chinese(media.name)) translations.firstNotNullOfOrNull { CalendarFacts.text(it, "title").takeIf(String::isNotBlank) }?.let { media.name = it }
            if (!chinese(media.content)) translations.firstNotNullOfOrNull { CalendarFacts.text(it, "overview").takeIf(String::isNotBlank) }?.let { media.content = it }
            return entry.copy(media = media)
        }
    }
}
