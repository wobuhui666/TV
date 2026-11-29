package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.rex.RexGenreDict
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.google.gson.JsonObject
import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** A view selection is deliberately not an account provider. */
enum class CalendarSelection(val id: String, val provider: CalendarProvider?) {
    ALL("all", null), TMDB("tmdb", CalendarProvider.TMDB),
    TRAKT("trakt", CalendarProvider.TRAKT), BANGUMI("bangumi", CalendarProvider.BANGUMI);
    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class CalendarSort { HEAT, RATING, PREMIERE, TITLE }

data class CalendarFacts(
    val genres: Set<String> = emptySet(),
    val countries: Set<String> = emptySet(),
    val premiere: LocalDate? = null,
    val rating: Double? = null,
    val heat: Double? = null
) {
    companion object {
        internal fun date(value: String): LocalDate? = try { LocalDate.parse(value) } catch (_: RuntimeException) { null }
        internal fun number(item: JsonObject, key: String): Double? = try {
            item.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble?.takeIf { it.isFinite() && it >= 0 }
        } catch (_: RuntimeException) { null }
        internal fun text(item: JsonObject, key: String): String =
            item.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
        internal fun strings(item: JsonObject, key: String): Set<String> = item.get(key)?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString }
            ?.filter(String::isNotBlank)?.toSet().orEmpty()

        @JvmStatic fun tmdb(item: JsonObject): CalendarFacts {
            val ids = item.getAsJsonArray("genre_ids")
            val genres = ids?.mapNotNull { runCatching { RexGenreDict.nameOf(it.asInt) }.getOrNull()?.takeIf(String::isNotBlank) }?.toSet()
                ?: item.get("genres")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull {
                    it.takeIf { it.isJsonObject }?.asJsonObject?.let { genre -> number(genre, "id")?.toInt()?.let(RexGenreDict::nameOf) }
                }?.filter(String::isNotBlank)?.toSet().orEmpty()
            return CalendarFacts(genres, strings(item, "origin_country").map { it.uppercase(Locale.ROOT) }
                .filter { it.matches(Regex("[A-Z]{2}")) }.toSet(), date(text(item, "first_air_date")),
                number(item, "vote_average")?.takeIf { it in 0.0..10.0 && (number(item, "vote_count") ?: 0.0) > 0 }, number(item, "popularity"))
        }

        internal fun trakt(item: JsonObject) = CalendarFacts(
            strings(item, "genres").flatMap { genre -> when (genre) {
                "action", "adventure" -> listOf("动作冒险")
                "science-fiction", "fantasy" -> listOf("科幻奇幻")
                "war" -> listOf("战争政治")
                "talk-show" -> listOf("脱口秀")
                "game-show" -> listOf("真人秀")
                else -> listOf(RexGenreDict.normalize(genre))
            } }.toSet(), setOf(text(item, "country").uppercase(Locale.ROOT)).filter { it.matches(Regex("[A-Z]{2}")) }.toSet(),
            date(text(item, "first_aired").take(10)),
            number(item, "rating")?.takeIf { it in 0.0..10.0 && (number(item, "votes") ?: 0.0) > 0 }, number(item, "votes"))
    }
}

data class CalendarQuery(
    val genre: String = "", val country: String = "", val year: Int = 0,
    val minimumRating: Int = 0, val sort: CalendarSort = CalendarSort.HEAT,
    val ascending: Boolean = false
) {
    fun apply(items: List<AiringCalendarEntry>): List<AiringCalendarEntry> {
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
        // Vod.name decodes HTML on Android. Extract and collate it once, never inside the comparator.
        data class Row(val entry: AiringCalendarEntry, val title: java.text.CollationKey, val identity: String)
        return items.filter { entry -> entry.facts.let { facts ->
            (genre.isBlank() || genre in facts.genres) && (country.isBlank() || country in facts.countries) &&
                (year == 0 || facts.premiere?.year == year) &&
                (minimumRating == 0 || facts.rating?.let { it >= minimumRating } == true)
        } }.map { Row(it, collator.getCollationKey(it.media.name), it.stableKey) }.sortedWith { left, right ->
            val a = left.entry
            val b = right.entry
            val first: Comparable<*>? = when (sort) {
                CalendarSort.HEAT -> a.facts.heat; CalendarSort.RATING -> a.facts.rating
                CalendarSort.PREMIERE -> a.facts.premiere; CalendarSort.TITLE -> left.title
            }
            val second: Comparable<*>? = when (sort) {
                CalendarSort.HEAT -> b.facts.heat; CalendarSort.RATING -> b.facts.rating
                CalendarSort.PREMIERE -> b.facts.premiere; CalendarSort.TITLE -> right.title
            }
            val order = if (first == null || second == null) {
                if (first == second) 0 else if (first == null) 1 else -1
            } else {
                @Suppress("UNCHECKED_CAST")
                val compared = (first as Comparable<Any>).compareTo(second)
                if (ascending) compared else -compared
            }
            order.takeIf { it != 0 } ?: left.title.compareTo(right.title).takeIf { it != 0 }
                ?: left.identity.compareTo(right.identity)
        }.map { it.entry }
    }
}

object CalendarMerge {
    fun references(entry: AiringCalendarEntry): Map<CalendarProvider, Long> = buildMap {
        putAll(entry.sourceIds)
        if (entry.remoteId > 0) put(entry.provider, entry.remoteId)
        DiscoverMediaKey.parse(entry.media.id)?.takeUnless { it.isMovie }?.let { put(CalendarProvider.TMDB, it.id) }
    }

    /** Identity and calendar date are both required. Titles never establish a cross-service link. */
    fun merge(items: List<AiringCalendarEntry>): List<AiringCalendarEntry> {
        val ranks = items.groupBy { it.provider to it.date }.mapValues { (_, rows) ->
            val sorted = rows.distinctBy { it.media.id }.mapNotNull { it.facts.heat }.sortedDescending()
            buildMap<Double, Double> {
                sorted.forEachIndexed { index, value -> putIfAbsent(value,
                    if (sorted.size <= 1) 1.0 else 1.0 - index.toDouble() / (sorted.size - 1)) }
            }
        }
        return items.groupBy { "${it.media.id}|${it.date}" }.values.map { group ->
            val ordered = group.sortedWith(compareBy<AiringCalendarEntry>({ it.provider.ordinal }, { it.scheduleKind.ordinal }))
            val base = ordered.first()
            val media = CalendarCatalogApi.copyMedia(base.media)
            if (!CalendarCatalogApi.chinese(media.name)) ordered.firstOrNull { CalendarCatalogApi.chinese(it.media.name) }
                ?.let { media.name = it.media.name }
            if (!CalendarCatalogApi.chinese(media.content)) ordered.firstOrNull { CalendarCatalogApi.chinese(it.media.content) }
                ?.let { media.content = it.media.content }
            if (media.pic.isBlank()) ordered.firstOrNull { it.media.pic.isNotBlank() }?.let { media.pic = it.media.pic }
            if (media.backdrop.isBlank()) ordered.firstOrNull { it.media.backdrop.isNotBlank() }?.let { media.backdrop = it.media.backdrop }
            val facts = base.facts
            val episodes = group.flatMap { it.episodes }.distinctBy { it.season() to it.number() }
                .sortedWith(compareBy({ it.season() }, { it.number() }))
            base.copy(media = media, identity = "${base.media.id}|${base.date}", sourceIds = ordered.flatMap { references(it).entries }.associate { it.toPair() },
                keep = group.firstNotNullOfOrNull { it.keep }, episodes = episodes,
                episodeDetails = ordered.sortedBy { if (it.provider == CalendarProvider.TRAKT) 0 else 1 }
                    .flatMap { it.episodeDetails }.distinctBy { it.season() to it.number() },
                scheduleKind = if (group.any { it.scheduleKind == CalendarScheduleKind.EXACT }) CalendarScheduleKind.EXACT else CalendarScheduleKind.WEEKLY,
                facts = facts.copy(genres = group.flatMap { it.facts.genres }.toSet(), countries = group.flatMap { it.facts.countries }.toSet(),
                    premiere = ordered.firstNotNullOfOrNull { it.facts.premiere }, rating = ordered.firstNotNullOfOrNull { it.facts.rating },
                    heat = group.mapNotNull { entry -> entry.facts.heat?.let { heat ->
                        ranks.getValue(entry.provider to entry.date)[heat]
                    } }.maxOrNull()))
        }
    }
}
