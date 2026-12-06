package com.fongmi.android.tv.player.mpv;

import org.junit.Test;
import java.util.Locale;
import static org.junit.Assert.*;

public class MpvLoadFileTest {
    @Test public void shouldKeepTheChineseLanguageListInOneFileLocalOption() {
        String url = "/cache/show.mkv";
        assertArrayEquals(new String[]{"loadfile", url, "replace", "-1", "start=8.125,slang=%16%zh-Hans,zh-CN,zh"},
                MpvLoadFile.command(url, 8_125, null, "zh-Hans,zh-CN,zh"));
        assertArrayEquals(new String[]{"loadfile", url, "replace"}, MpvLoadFile.command(url, 0, null, ""));
    }

    @Test public void declaredNetworkHlsCombinesContentProbeWithNativeResume() {
        String url = "https://media.test/show.m3u8?token=fixture";
        assertArrayEquals(new String[]{"loadfile", url, "replace", "-1", "demuxer=lavf,start=8.125"},
                MpvLoadFile.command(url, 8_125, "application/x-mpegURL"));
        assertFalse(MpvLoadFile.deferInitialSeek(url));
        assertArrayEquals(new String[]{"loadfile", "https://media.test/next.mp4", "replace"},
                MpvLoadFile.command("https://media.test/next.mp4", 0, null));
    }
    @Test public void explicitHlsHintWorksWithMisleadingExtensionAndKeepsDeferredSeek() {
        String url = "https://media.test/cover.php?token=fixture";
        for (String mime : new String[]{"application/x-mpegURL", " APPLICATION/VND.APPLE.MPEGURL ; charset=utf-8", "audio/x-mpegurl"}) {
            assertArrayEquals(new String[]{"loadfile", url, "replace", "-1", "demuxer=lavf"},
                    MpvLoadFile.command(url, 8_000, mime));
        }
    }
    @Test public void explicitDashAndLocalStartShareThePerFileOptionsArgument() {
        assertArrayEquals(new String[]{"loadfile", "/cache/manifest.data", "replace", "-1",
                        "demuxer=lavf,start=8.125"},
                MpvLoadFile.command("/cache/manifest.data", 8_125, "application/dash+xml"));
    }
    @Test public void incorrectManifestHintMustNotForceAContainer() {
        String[] command = MpvLoadFile.command("https://media.test/video.mp4", 0, "application/x-mpegURL");
        assertEquals("demuxer=lavf", command[4]);
        assertFalse(String.join(" ", command).contains("demuxer-lavf-format"));
    }
    @Test public void unknownMimeAndNextFileDoNotInheritOrInjectDemuxerOptions() {
        MpvLoadFile.command("https://media.test/data", 0, "application/x-mpegURL");
        for (String mime : new String[]{null, "", "video/mp4", "image/png", "hls,script=untrusted"}) {
            assertArrayEquals(new String[]{"loadfile", "https://media.test/video.mp4", "replace"},
                    MpvLoadFile.command("https://media.test/video.mp4", 0, mime));
        }
    }

    @Test public void localResumeUsesIntegerIndexBeforePerFileOptions() {
        String url = "file:///data/user/0/fixture/有空格 video.mp4";
        String[] command = MpvLoadFile.command(url, 8_000);
        assertArrayEquals(new String[]{"loadfile", url, "replace", "-1", "start=8.000"}, command);
        assertEquals(-1, Integer.parseInt(command[3]));
        assertFalse(MpvLoadFile.deferInitialSeek(url));
    }
    @Test public void opaqueHttpAndLocalPlaylistsKeepTheirPostLoadSeek() {
        for (String url : new String[]{"https://media.test/file.mp4", "HTTP://media.test/stream", "https://media.test/resolve?name=stream.m3u8", "file:///cache/PLAYLIST.M3U8"}) {
            assertTrue(MpvLoadFile.deferInitialSeek(url));
            assertArrayEquals(new String[]{"loadfile", url, "replace"}, MpvLoadFile.command(url, 8_000));
        }
    }
    @Test public void networkPlaylistPassesResumeToNativeDemuxerAtLoadTime() {
        String url = "HTTPS://media.test/movie/INDEX.M3U8?quality=high#t";
        assertTrue(MpvLoadFile.networkPlaylist(url));
        assertFalse(MpvLoadFile.deferInitialSeek(url));
        assertArrayEquals(new String[]{"loadfile", url, "replace", "-1", "start=68.125"},
                MpvLoadFile.command(url, 68_125));
        assertArrayEquals(new String[]{"loadfile", url, "replace"}, MpvLoadFile.command(url, 0));
    }

    @Test public void startAtZeroAndUnsetPositionDoNotNeedOptionalArguments() {
        for (long position : new long[]{0, -1, Long.MIN_VALUE + 1})
            assertArrayEquals(new String[]{"loadfile", "/data/local.mp4", "replace"}, MpvLoadFile.command("/data/local.mp4", position));
    }
    @Test public void millisecondsAndDecimalSeparatorAreIndependentOfDeviceLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("start=8.123", MpvLoadFile.command("/data/local.mp4", 8_123)[4]);
        } finally { Locale.setDefault(original); }
    }
}
