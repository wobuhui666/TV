package com.fongmi.android.tv.player.mpv

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.engine.DecoderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvDecoderOptionsTest {
    private val name = "c2.vendor.decoder"

    @Test fun shouldAllowSelectingAMatchingDecoderBeforeTheModernRuntimeIsLoaded() {
        val components = mapOf(name to setOf(MimeTypes.VIDEO_H265), "other" to setOf(MimeTypes.VIDEO_H264))
        val options = MpvDecoderOptions.forTrack(C.TRACK_TYPE_VIDEO, MimeTypes.VIDEO_H265, components)
        assertEquals(listOf(name), options.names)
        assertTrue(options.accepts(DecoderChoice(DecoderMode.AUTO, name)))
        assertFalse(options.accepts(DecoderChoice(DecoderMode.AUTO, "other")))
        assertTrue(options.accepts(DecoderChoice(DecoderMode.FFMPEG)))
    }

    @Test fun shouldHideSystemDecodersForUnmappedOrUnknownTracks() {
        val components = mapOf(name to setOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_AAC))
        for (mime in listOf(MimeTypes.AUDIO_AC3, null)) {
            val options = MpvDecoderOptions.forTrack(C.TRACK_TYPE_AUDIO, mime, components)
            assertTrue(options.names.isEmpty())
            assertFalse(options.accepts(DecoderChoice(DecoderMode.HARDWARE)))
        }
    }

    @Test fun shouldKeepCompatibilityRuntimeForAutomaticAndFfmpegVideo() {
        val auto = DecoderChoice.AUTO
        val ffmpeg = DecoderChoice(DecoderMode.FFMPEG)
        assertFalse(MpvDecoderOptions.requiresModernEngine(auto, auto))
        assertFalse(MpvDecoderOptions.requiresModernEngine(auto, ffmpeg))
        assertTrue(MpvDecoderOptions.requiresModernEngine(auto, DecoderChoice(DecoderMode.AUTO, name)))
        assertTrue(MpvDecoderOptions.requiresModernEngine(ffmpeg, auto))
    }

    @Test fun shouldMapSupportedMimeTypesToNativeCodecNamesForOnlyTheSelectedTrack() {
        val types = setOf(MimeTypes.AUDIO_AAC, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H264, "video/unknown")
        val video = MpvDecoderOptions.mappings(C.TRACK_TYPE_VIDEO, name, types)
        assertEquals(setOf("h264=$name", "hevc=$name"), video.split(',').toSet())
        assertEquals("aac=$name", MpvDecoderOptions.mappings(C.TRACK_TYPE_AUDIO, name, types))
    }

    @Test fun shouldClearMappingsWhenNoCompatibleCodecIsAvailable() {
        assertEquals("", MpvDecoderOptions.mappings(C.TRACK_TYPE_VIDEO, name, setOf(MimeTypes.AUDIO_AAC)))
        assertEquals("", MpvDecoderOptions.mappings(C.TRACK_TYPE_AUDIO, name, setOf("audio/unknown")))
        assertEquals("", MpvDecoderOptions.mappings(C.TRACK_TYPE_VIDEO, "", emptySet()))
    }
}
