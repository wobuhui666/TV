package com.fongmi.android.tv.player.mpv

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class MpvDecoderOptionsTest {
    private val name = "c2.vendor.decoder"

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
