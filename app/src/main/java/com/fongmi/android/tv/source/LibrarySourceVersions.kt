package com.fongmi.android.tv.source

import com.fongmi.android.tv.bean.Episode
import com.fongmi.android.tv.bean.Flag
import com.fongmi.android.tv.bean.History
import com.fongmi.android.tv.bean.Vod

/** A source-detail snapshot for explicit choices; a suggested focus never authorizes playback. */
class LibrarySourceVersions private constructor(
    val source: Vod,
    val lines: List<Line>,
    val initialLine: Line?,
    val fileCount: Int,
    val requestedFileMissing: Boolean,
    private val previous: History?
) {
    class File(val key: String, val episode: Episode, val title: String, val subtitle: String)
    class Line(val key: String, val flag: Flag, val files: List<File>, val initialFile: File)

    fun progress(flag: Flag, episode: Episode): History? =
        previous?.takeIf { it.vodFlag == flag.flag && it.episodeUrl == episode.url }

    companion object {
        private val extension = Regex("(?i)\\.(?:mkv|mp4|m4v|avi|mov|wmv|ts|m2ts|webm|strm)$")
        private val properties = Regex("(?i)(?<![a-z0-9])(?:2160p|1080p|720p|480p|4k|8k|uhd|remux|blu[- .]?ray|web[- .]?dl|webrip|hevc|avc|av1|h[ .]?26[45]|x26[45]|aac|flac|dts(?:-hd)?|truehd|e?ac3|hdr10\\+?|hdr|dolby[ .-]?vision)(?![a-z0-9])|国英双语|國英雙語|国语(?:中字|版)?|國語(?:中字|版)?|粤语(?:中字|版)?|粵語(?:中字|版)?|英语版|英語版|内封字幕|內封字幕|中文字幕|简体中字|繁体中字|简中|繁中|中字|原盘|原盤")
        private val emptyBrackets = Regex("\\[\\s*]|【\\s*】|\\(\\s*\\)|（\\s*）")
        private val whitespace = Regex("\\s+")

        /** Display-only cleanup; retain edition/episode text and the untouched playback label. */
        private fun caption(name: String, workName: String): Pair<String, String> {
            val original = name.trim()
            if (original.length > 4096) return original to ""
            var title = extension.replace(original, "")
            val work = workName.trim()
            if (work.isNotEmpty() && title.startsWith(work, ignoreCase = true)
                && (title.length == work.length || title[work.length] in " ._-·—[【(（")) {
                title = title.substring(work.length).trim()
            }
            val tags = properties.findAll(title).map { match ->
                if (match.value.equals("2160p", true)) "4K" else match.value
            }.distinctBy { it.lowercase(java.util.Locale.ROOT) }.toList()
            if (tags.isEmpty()) return title.ifBlank { original } to ""
            title = properties.replace(title, " ")
            title = emptyBrackets.replace(title, " ")
            title = whitespace.replace(title.replace(Regex("[._]+"), " "), " ").trim(' ', '-', '·', '—', '/', '|')
            return if (title.isNotBlank()) title to tags.joinToString(" · ")
            else tags.take(2).joinToString(" ") to tags.drop(2).joinToString(" · ")
        }

        @JvmStatic
        @JvmOverloads
        fun create(source: Vod, target: EpisodeTarget?, history: History?, playId: String = ""): LibrarySourceVersions {
            val sourceKey = LibraryIdentity.sourceKey(source)
            val previous = history?.takeIf { it.siteKey == source.siteKey && it.vodId == source.id }
            val requested = SmartSourceSelector.selectExplicitEpisode(source, playId, previous?.vodFlag.orEmpty())
                ?.takeIf { it.episode().url.isNotBlank() }
            val season = if (target == null) null else SmartSourceSelector.implicitEpisodeSeason(source)
            val lines = source.flags.mapIndexedNotNull { lineIndex, flag ->
                val files = flag.episodes.mapIndexedNotNull { fileIndex, episode ->
                    if (episode.url.isBlank()) null
                    else {
                        val (title, subtitle) = caption(episode.name, source.name)
                        File("versionFile:$sourceKey:$lineIndex:$fileIndex", episode, title, subtitle)
                    }
                }
                if (files.isEmpty()) null else {
                    val requestedFile = if (requested != null && flag === requested.flag())
                        files.firstOrNull { it.episode === requested.episode() } else null
                    val initial = requestedFile ?: files.firstOrNull { previous != null && it.episode.url == previous.episodeUrl }
                        ?: files.firstOrNull { target?.matches(it.episode, season) == true }
                        ?: files.first()
                    Line("versionLine:$sourceKey:$lineIndex", flag, files, initial)
                }
            }
            val savedLines = lines.filter { line -> previous != null && line.files.any { it.episode.url == previous.episodeUrl } }
            val initial = lines.firstOrNull { it.flag === requested?.flag() }
                ?: savedLines.firstOrNull { it.flag.flag == previous?.vodFlag } ?: savedLines.firstOrNull()
                ?: lines.firstOrNull { line -> line.files.any { target?.matches(it.episode, season) == true } }
                ?: lines.firstOrNull()
            return LibrarySourceVersions(source, lines, initial, lines.sumOf { it.files.size }, playId.isNotEmpty() && requested == null, previous)
        }
    }
}
