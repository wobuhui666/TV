package com.fongmi.android.tv.source

import com.fongmi.android.tv.bean.Episode
import com.fongmi.android.tv.bean.Flag
import com.fongmi.android.tv.bean.History
import com.fongmi.android.tv.bean.Site
import com.fongmi.android.tv.bean.Vod
import org.junit.Assert.*
import org.junit.Test

class LibrarySourceVersionsTest {
    @Test fun shouldFocusTheRequestedDriveFileEvenWhenHistoryPointsAtAnotherLine() {
        val source = source(line("UC", "第1集" to "uc-1"), line("夸克", "第1集" to "quark-1", "第2集" to "quark-2"))
        val history = History().apply { key = "fixture@@@work@@@1"; vodFlag = "UC"; episodeUrl = "uc-1" }
        val versions = LibrarySourceVersions.create(source, null, history, "quark-2")
        assertEquals("夸克", versions.initialLine!!.flag.flag)
        assertEquals("quark-2", versions.initialLine!!.initialFile.episode.url)
        assertFalse(versions.requestedFileMissing)
        assertEquals(3, versions.fileCount)
    }

    @Test fun shouldLeaveOtherFilesAvailableWhenTheRequestedFileIsMissingOrAmbiguous() {
        val source = source(line("UC", "第1集" to "uc-1"), line("夸克", "第1集" to "quark-1"))
        for (request in listOf("unavailable-file", "第1集")) {
            val versions = LibrarySourceVersions.create(source, null, null, request)
            assertTrue(versions.requestedFileMissing)
            assertEquals(2, versions.fileCount)
        }
    }

    @Test fun shouldKeepSeparateLinesAndEditionsEvenWhenUrlsMatch() {
        val source = source(line("one", "剧场版" to "same", "导演剪辑版" to "cut"), line("two", "剧场版" to "same"))
        val versions = LibrarySourceVersions.create(source, null, null)
        assertEquals(3, versions.fileCount)
        assertEquals(2, versions.lines.size)
        assertEquals(3, versions.lines.flatMap { it.files }.map { it.key }.distinct().size)
    }

    @Test fun shouldPreferTheSavedSourceLineAndFileOverTheCurrentTarget() {
        val source = source(line("one", "第1集" to "first"), line("two", "第1集" to "first", "第2集" to "second"))
        val history = History().apply { key = "fixture@@@work@@@1"; vodFlag = "two"; episodeUrl = "second" }
        val versions = LibrarySourceVersions.create(source, EpisodeTarget.coordinate(1, 1), history)
        assertEquals("two", versions.initialLine!!.flag.flag)
        assertEquals("second", versions.initialLine!!.initialFile.episode.url)
    }

    @Test fun shouldIgnoreAnotherSourcesHistoryAndLocateTheRequestedEpisode() {
        val source = source(line("one", "第1集" to "first"), line("two", "第2集" to "second"))
        val history = History().apply { key = "different@@@work@@@1"; vodFlag = "one"; episodeUrl = "first" }
        val versions = LibrarySourceVersions.create(source, EpisodeTarget.coordinate(1, 2), history)
        assertEquals("second", versions.initialLine!!.initialFile.episode.url)
    }

    @Test fun shouldDropEmptyLinesAndUrlsWithoutLosingOriginalFileNames() {
        val source = source(line("empty", "无地址" to ""), line("real", "[Group] S02E01.4K.mkv" to "play"))
        val versions = LibrarySourceVersions.create(source, null, null)
        assertEquals(1, versions.fileCount)
        assertEquals(1, versions.lines.size)
        assertEquals("[Group] S02E01.4K.mkv", versions.initialLine!!.initialFile.episode.name)
        assertNull(LibrarySourceVersions.create(source(line("empty")), null, null).initialLine)
    }

    @Test fun shouldPreserveEveryEntryInALargeCatalogueAndUseStableKeys() {
        val source = source(line("large", *(1..1000).map { "第${it}集" to "file-$it" }.toTypedArray()))
        val versions = LibrarySourceVersions.create(source, EpisodeTarget.coordinate(1, 999), null)
        assertEquals(1000, versions.fileCount)
        assertEquals("file-999", versions.initialLine!!.initialFile.episode.url)
        assertEquals(versions.lines[0].files.map { it.key }, LibrarySourceVersions.create(source, null, null).lines[0].files.map { it.key })
    }

    @Test fun shouldShowOnlyExplicitFormatInformationOnCompactCards() {
        val name = "作品 2160P 国语版 HEVC 内封字幕.mkv"
        val file = LibrarySourceVersions.create(source(line("one", name to "play")), null, null).lines[0].files[0]
        assertEquals("4K 国语版", file.title)
        assertEquals("HEVC · 内封字幕", file.subtitle)
        assertEquals(name, file.episode.name)
    }

    @Test fun shouldKeepEditionAndEpisodeWordsWhenShorteningFileLabels() {
        val source = source(line("one", "作品 导演剪辑版 1080P.mp4" to "cut", "作品 第2集 2160P HEVC.mkv" to "two"))
        val files = LibrarySourceVersions.create(source, null, null).lines[0].files
        assertEquals("导演剪辑版", files[0].title)
        assertEquals("1080P", files[0].subtitle)
        assertEquals("第2集", files[1].title)
        assertEquals("4K · HEVC", files[1].subtitle)
    }

    @Test fun shouldKeepUnknownLabelsAndNeverAddAudioOrSubtitleClaims() {
        val source = source(line("one", "作品2 附录" to "other", "作品 正片" to "main", "作品 4K" to "quality"))
        val files = LibrarySourceVersions.create(source, null, null).lines[0].files
        assertEquals("作品2 附录", files[0].title)
        assertEquals("正片", files[1].title)
        assertEquals("4K", files[2].title)
        assertTrue(files.all { it.subtitle.isEmpty() })
    }

    @Test fun shouldKeepShortSourceLabelsWhenTheyOnlyRepeatTheWorkName() {
        val file = LibrarySourceVersions.create(source(line("one", "作品" to "play")), null, null).lines[0].files[0]
        assertEquals("作品", file.title)
        assertTrue(file.subtitle.isEmpty())
    }

    private fun line(name: String, vararg files: Pair<String, String>) = Flag(name).apply {
        episodes.addAll(files.map { Episode.create(it.first, it.second) })
    }

    private fun source(vararg lines: Flag) = Vod().apply {
        name = "作品"; id = "work"; site = Site.get("fixture", "Fixture"); flags = lines.toList()
    }
}
