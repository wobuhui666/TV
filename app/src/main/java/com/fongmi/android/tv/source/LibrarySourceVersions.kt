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
    val fileCount: Int
) {
    class File(val key: String, val episode: Episode)
    class Line(val key: String, val flag: Flag, val files: List<File>, val initialFile: File)

    companion object {
        @JvmStatic
        fun create(source: Vod, target: EpisodeTarget?, history: History?): LibrarySourceVersions {
            val sourceKey = LibraryIdentity.sourceKey(source)
            val previous = history?.takeIf { it.siteKey == source.siteKey && it.vodId == source.id }
            val season = if (target == null) null else SmartSourceSelector.implicitEpisodeSeason(source)
            val lines = source.flags.mapIndexedNotNull { lineIndex, flag ->
                val files = flag.episodes.mapIndexedNotNull { fileIndex, episode ->
                    if (episode.url.isBlank()) null
                    else File("versionFile:$sourceKey:$lineIndex:$fileIndex", episode)
                }
                if (files.isEmpty()) null else {
                    val initial = files.firstOrNull { previous != null && it.episode.url == previous.episodeUrl }
                        ?: files.firstOrNull { target?.matches(it.episode, season) == true }
                        ?: files.first()
                    Line("versionLine:$sourceKey:$lineIndex", flag, files, initial)
                }
            }
            val savedLines = lines.filter { line -> previous != null && line.files.any { it.episode.url == previous.episodeUrl } }
            val initial = savedLines.firstOrNull { it.flag.flag == previous?.vodFlag } ?: savedLines.firstOrNull()
                ?: lines.firstOrNull { line -> line.files.any { target?.matches(it.episode, season) == true } }
                ?: lines.firstOrNull()
            return LibrarySourceVersions(source, lines, initial, lines.sumOf { it.files.size })
        }
    }
}
