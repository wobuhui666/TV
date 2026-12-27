package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.fongmi.android.tv.bean.Vod
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.github.catvod.utils.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

/** Bangumi's current weekly broadcast list; it does not promise a dated episode update. */
object BangumiCalendarApi {
    private val coverHosts = setOf("lain.bgm.tv", "lain.bangumi.tv")
    private val infoMonth = Regex("""(?:^|/)\s*(\d{4})年(?:0?[1-9]|1[0-2])月\s*(?:/|$)""")
    private val infoDate = Regex("""(?:^|/)\s*(\d{4}-\d{2}-\d{2})\s*(?:/|$)""")

    @JvmStatic
    fun airingOn(date: LocalDate, page: Int, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarPage>) {
        val today = LocalDate.now(AiringCalendarIndex.TIME_ZONE)
        if (page > 1 || !inCurrentWeek(date, today)) {
            listener.onSuccess(AiringCalendarPage(emptyList()))
            return
        }
        BangumiNetwork.get("p1/calendar", "calendar", tag, { parse(it, date, today) }, listener)
    }

    @JvmStatic
    fun cancel(tag: Any) = CalendarHttpClient.cancel(tag)

    internal fun parse(body: String, date: LocalDate, today: LocalDate): AiringCalendarPage {
        if (!inCurrentWeek(date, today)) return AiringCalendarPage(emptyList())
        val root = Json.parse(body)
        if (root.isJsonObject) return parseNext(root.asJsonObject, date)
        require(root.isJsonArray) { "Invalid Bangumi calendar response" }
        val entries = linkedMapOf<Long, AiringCalendarEntry>()
        root.asJsonArray.forEach { bucket ->
            val day = bucket.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            if (integer(day.obj("weekday")?.get("id")) != date.dayOfWeek.value.toLong()) return@forEach
            val items = day.get("items")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@forEach
            items.forEach item@ { element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@item
                val id = integer(item.get("id"))?.takeIf { it > 0 } ?: return@item
                if (integer(item.get("type")) != 2L || item.isExplicitlyAdult()) return@item
                val name = item.string("name_cn").ifBlank { item.string("name") }
                if (name.isBlank()) return@item
                val premiere = localDate(item.string("air_date"))
                if (premiere != null && premiere.isAfter(date)) return@item
                val media = parseMedia(item, id)
                entries.putIfAbsent(id, AiringCalendarEntry(media, date,
                    provider = CalendarProvider.BANGUMI, scheduleKind = CalendarScheduleKind.WEEKLY, remoteId = id,
                    facts = facts(item, CalendarFacts.number(item.obj("collection") ?: JsonObject(), "doing"))))
            }
        }
        return AiringCalendarPage(entries.values.toList())
    }

    internal fun parseMedia(item: JsonObject, id: Long) = Vod().apply {
        this.id = "bangumi:subject:$id"
        name = item.string("name_cn").ifBlank { item.string("nameCN") }.ifBlank { item.string("name") }
        originalName = item.string("name")
        typeName = DiscoverMediaKey.TV
        pic = item.obj("images")?.let { images ->
            listOf("large", "common", "medium", "small").asSequence()
                .map { image(images.string(it)) }.firstOrNull { it.isNotBlank() }
        }.orEmpty().ifBlank { image(item.string("image")) }
        // Collection lists carry short_summary; only the full subject has summary.
        content = item.string("summary").ifBlank { item.string("short_summary") }
        // A month-only listing identifies the release year without establishing a premiere day.
        year = premiere(item)?.year?.toString() ?: infoMonth.find(item.string("info"))?.groupValues?.get(1).orEmpty()
        remarks = rating(item.obj("rating")?.get("score") ?: item.get("score"))
        genreText = facts(item).genres.joinToString(" · ")
    }

    internal fun detail(entry: AiringCalendarEntry, tag: Any, listener: TmdbLibraryApi.Listener<AiringCalendarEntry>) {
        BangumiNetwork.get("p1/subjects/${entry.remoteId}", "v0/subjects/${entry.remoteId}", tag, { body ->
            val subject = Json.parse(body).asJsonObject
            require(integer(subject.get("id")) == entry.remoteId && !subject.isExplicitlyAdult()) { "Unexpected Bangumi subject" }
            val media = parseMedia(subject, entry.remoteId)
            if (media.name.isBlank()) media.name = entry.media.name
            if (media.pic.isBlank()) media.pic = entry.media.pic
            if (media.year.isBlank()) media.year = entry.media.year
            val detail = facts(subject)
            entry.copy(media = media, facts = detail.copy(heat = entry.facts.heat,
                genres = entry.facts.genres + detail.genres, countries = entry.facts.countries + detail.countries,
                premiere = detail.premiere ?: entry.facts.premiere, rating = entry.facts.rating ?: detail.rating))
        }, listener)
    }

    private fun parseNext(root: JsonObject, date: LocalDate): AiringCalendarPage {
        require((1..7).all { root.get(it.toString())?.isJsonArray == true }) { "Invalid Bangumi weekly response" }
        val entries = root.getAsJsonArray(date.dayOfWeek.value.toString()).mapNotNull { row ->
            val value = row.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val subject = value.obj("subject") ?: return@mapNotNull null
            val id = integer(subject.get("id"))?.takeIf { it > 0 } ?: return@mapNotNull null
            if (integer(subject.get("type")) != 2L || subject.isExplicitlyAdult() || premiere(subject)?.isAfter(date) == true) return@mapNotNull null
            val media = parseMedia(subject, id)
            if (media.name.isBlank()) return@mapNotNull null
            AiringCalendarEntry(media, date, provider = CalendarProvider.BANGUMI, scheduleKind = CalendarScheduleKind.WEEKLY,
                remoteId = id, facts = facts(subject, CalendarFacts.number(value, "watchers")))
        }.distinctBy { it.remoteId }
        return AiringCalendarPage(entries)
    }

    private fun premiere(item: JsonObject): LocalDate? = localDate(item.string("air_date").ifBlank { item.string("date") }
        .ifBlank { item.obj("airtime")?.string("date").orEmpty() }) ?: run {
        val info = item.string("info")
        val match = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日").find(info)
            ?: return@run infoDate.find(info)?.let { localDate(it.groupValues[1]) }
        runCatching { LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt()) }.getOrNull()
    }

    private fun facts(item: JsonObject, heat: Double? = null): CalendarFacts {
        val tags = CalendarFacts.strings(item, "metaTags") + item.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject?.string("name") }.orEmpty()
        val countries = mapOf("中国" to "CN", "日本" to "JP", "韩国" to "KR", "美国" to "US", "英国" to "GB",
            "法国" to "FR", "德国" to "DE", "台湾" to "TW", "香港" to "HK", "加拿大" to "CA", "意大利" to "IT")
        val genres = mapOf("战斗" to "动作冒险", "冒险" to "动作冒险", "科幻" to "科幻奇幻", "奇幻" to "科幻奇幻",
            "推理" to "悬疑", "悬疑" to "悬疑", "子供向" to "儿童", "喜剧" to "喜剧", "搞笑" to "喜剧",
            "日常" to "剧情", "恋爱" to "爱情", "恐怖" to "恐怖", "运动" to "动作冒险", "音乐" to "音乐")
        return CalendarFacts(setOf("动画") + tags.mapNotNull(genres::get), tags.mapNotNull(countries::get).toSet(), premiere(item),
            CalendarFacts.number(item.obj("rating") ?: item, "score")?.takeIf { it > 0 && it <= 10 }, heat)
    }

    private fun inCurrentWeek(date: LocalDate, today: LocalDate) =
        AiringCalendarIndex.weekStart(date) == AiringCalendarIndex.weekStart(today)

    private fun JsonObject.obj(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.string(name: String): String =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim().orEmpty()

    private fun JsonObject.isExplicitlyAdult(): Boolean = get("nsfw")?.let {
        it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean
    } ?: false

    private fun integer(value: JsonElement?): Long? = try {
        value?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asBigDecimal?.longValueExact()
    } catch (_: RuntimeException) { null }

    private fun localDate(value: String): LocalDate? = try {
        value.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
    } catch (_: RuntimeException) { null }

    private fun rating(value: JsonElement?): String = try {
        val score = value?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asBigDecimal
        if (score != null && score > BigDecimal.ZERO && score <= BigDecimal.TEN)
            String.format(Locale.ROOT, "%.1f", score) else ""
    } catch (_: RuntimeException) { "" }

    private fun image(value: String): String {
        val url = value.toHttpUrlOrNull() ?: return ""
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return ""
        return if (url.scheme == "http" && url.host in coverHosts && url.port == 80)
            url.newBuilder().scheme("https").build().toString() else url.toString()
    }
}
