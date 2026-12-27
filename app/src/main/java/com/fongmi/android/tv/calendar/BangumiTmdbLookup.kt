package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.fongmi.android.tv.bean.Vod
import java.text.Normalizer

/** A match is only a navigation target. It never changes the subject used for follows or merging. */
internal object BangumiTmdbLookup {
    private val season = Regex(
        """(?:第\s*([零〇一二两三四五六七八九十百0-9]+)\s*(?:季|期|部分|クール|シリーズ)""" +
            """|(?<![a-z])(?:season|s|part)\s*(\d{1,2})|(\d{1,2})(?:st|nd|rd|th)\s+season)$""",
        RegexOption.IGNORE_CASE
    )
    private val romanSuffix = Regex("""(?<![a-zA-Z])(?:II|III|IV|V|VI|VII|VIII|IX|X)$""")

    private fun normalize(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).trim()
    private fun titleKey(value: String) = normalize(value).lowercase().filter(Char::isLetterOrDigit)

    fun resolve(entry: AiringCalendarEntry, search: (String, TmdbLibraryApi.Listener<List<Vod>>) -> Unit,
        done: (Vod?) -> Unit) {
        val year = entry.facts.premiere?.year ?: entry.media.year.toIntOrNull() ?: return done(null)
        if (year !in 1..entry.date.year) return done(null)
        var seasonal = false
        var sequel = false
        val names = listOf(entry.media.name, entry.media.originalName).map { name ->
            var title = normalize(name)
            // Bangumi can label both the season and the cour, e.g. 第二季 第2部分.
            while (true) {
                val suffix = season.find(title) ?: break
                seasonal = true
                val number = suffix.groupValues.drop(1).first(String::isNotEmpty)
                if (number.toIntOrNull()?.let { it > 1 } ?: (number != "一")) sequel = true
                title = title.take(suffix.range.first).trimEnd()
            }
            title
        }
        val queries = names.map { if (sequel) it.replace(romanSuffix, "").trimEnd() else it }
            .filter { titleKey(it).isNotEmpty() }.distinct()
        val titles = queries.map(::titleKey).toSet()
        val seriesOnly = seasonal || entry.episodeLabel.isNotBlank() || entry.episodes.isNotEmpty()

        fun lookup(index: Int) {
            val query = queries.getOrNull(index) ?: return done(null)
            search(query, object : TmdbLibraryApi.Listener<List<Vod>> {
                override fun onSuccess(value: List<Vod>) {
                    val matches = value.filter { item ->
                        val key = DiscoverMediaKey.parse(item.id) ?: return@filter false
                        if (seriesOnly && key.isMovie) return@filter false
                        val firstYear = item.year.toIntOrNull() ?: return@filter false
                        if (firstYear !in 1..year) return@filter false
                        val original = titleKey(item.originalName)
                        // A returning series can predate its Bangumi season. Reject unrelated older namesakes.
                        if (firstYear < year) {
                            if (!sequel) return@filter false
                            if (original.isNotEmpty() && entry.media.originalName.isNotBlank()) return@filter original in titles
                        }
                        titleKey(item.name) in titles || original in titles
                    }.distinctBy { it.id }
                    if (matches.isEmpty()) lookup(index + 1) else done(matches.singleOrNull())
                }
                override fun onError(error: Exception) = done(null)
            })
        }
        lookup(0)
    }
}
