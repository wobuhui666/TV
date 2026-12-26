package com.fongmi.android.tv.player.exo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;

import com.fongmi.android.tv.player.engine.PlayerEngine;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class ExoPlaybackRecoveryTest {

    @Test
    public void hlsRetryResumesOnlyAnExplicitPositionInsideASeekableVod() {
        assertTrue(ExoPlayerEngine.canResumeHls(42_000, 96_000, false, false, true));
        assertFalse(ExoPlayerEngine.canResumeHls(42_000, 96_000, true, false, true));
        assertFalse(ExoPlayerEngine.canResumeHls(42_000, 96_000, false, true, true));
        assertFalse(ExoPlayerEngine.canResumeHls(42_000, 96_000, false, false, false));
        assertFalse(ExoPlayerEngine.canResumeHls(42_000, C.TIME_UNSET, false, false, true));
        for (long position : new long[]{C.TIME_UNSET, 0, 96_000, 100_000}) {
            assertFalse(ExoPlayerEngine.canResumeHls(position, 96_000, false, false, true));
        }
    }

    @Test
    public void shouldBoundFormatRetriesAndPreventMimePingPong() {
        Set<String> attempted = new HashSet<>();
        assertTrue(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, attempted, 0));
        attempted.add(MimeTypes.APPLICATION_M3U8);
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, attempted, 1));
        assertTrue(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, attempted, 1));
        attempted.add(MimeTypes.APPLICATION_OCTET_STREAM);
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, attempted, 2));
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, attempted, 2));
    }

    @Test
    public void shouldNeverRetryUnspecifiedErrorWithNullMimeType() {
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_UNSPECIFIED, new HashSet<>(), 0));
    }

    @Test
    public void shouldNotRetryAlreadyConfiguredMimeType() {
        Set<String> attempted = new HashSet<>();
        attempted.add(MimeTypes.APPLICATION_M3U8);
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, attempted, 0));
        assertFalse(ExoPlayerEngine.nextRetryFormat(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, attempted, 0));
    }

    @Test
    public void audioTrackFallbackSwitchesOnlyAudioTrackOnceInHardMode() {
        ExoDecodeFallback fallback = new ExoDecodeFallback(PlayerEngine.HARD);
        assertEquals(PlayerEngine.ErrorAction.DECODE_TRACK,
                ExoPlayerEngine.audioTrackFallbackAction(PlayerEngine.HARD, PlayerEngine.HARD, fallback));
        assertEquals(PlayerEngine.SOFT, fallback.getAudioDecode());
        assertEquals(PlayerEngine.HARD, fallback.getVideoDecode());
        assertEquals(PlayerEngine.ErrorAction.FATAL,
                ExoPlayerEngine.audioTrackFallbackAction(PlayerEngine.HARD, fallback.getAudioDecode(), fallback));
        assertEquals(PlayerEngine.HARD, fallback.getVideoDecode());
    }

    @Test
    public void audioTrackFallbackReturnsFatalWhenAlreadySoftwareAudio() {
        ExoDecodeFallback hardFallback = new ExoDecodeFallback(PlayerEngine.HARD);
        assertEquals(PlayerEngine.ErrorAction.FATAL,
                ExoPlayerEngine.audioTrackFallbackAction(PlayerEngine.HARD, PlayerEngine.SOFT, hardFallback));
        assertEquals(PlayerEngine.HARD, hardFallback.getAudioDecode());
        assertEquals(PlayerEngine.HARD, hardFallback.getVideoDecode());

        ExoDecodeFallback softFallback = new ExoDecodeFallback(PlayerEngine.SOFT);
        assertEquals(PlayerEngine.ErrorAction.FATAL,
                ExoPlayerEngine.audioTrackFallbackAction(PlayerEngine.SOFT, PlayerEngine.SOFT, softFallback));
    }
}
