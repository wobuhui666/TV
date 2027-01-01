package com.fongmi.android.tv.player.engine

import androidx.media3.common.C
import com.fongmi.android.tv.setting.PlayerSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderChoiceTest {
    private val name = "c2.vendor.avc.decoder"

    @Test fun shouldKeepAudioAndVideoPreferencesSeparateForEachEngine() {
        assertEquals("decode_exo_audio_mode", DecoderChoice.key(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_AUDIO))
        assertEquals("decode_exo_video_mode", DecoderChoice.key(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_VIDEO))
        assertEquals("decode_mpv_audio_mode", DecoderChoice.key(PlayerSetting.ENGINE_MPV, C.TRACK_TYPE_AUDIO))
        assertEquals("decode_mpv_video_mode", DecoderChoice.key(PlayerSetting.ENGINE_MPV, C.TRACK_TYPE_VIDEO))
        assertNull(DecoderChoice.key(PlayerSetting.ENGINE_EXO, C.TRACK_TYPE_TEXT))
        assertNull(DecoderChoice.key(-1, C.TRACK_TYPE_AUDIO))
    }

    @Test fun shouldIgnoreStaleNamesWhenReadingUnknownOrExplicitModes() {
        assertEquals(DecoderChoice.AUTO, DecoderChoice.decode("", name))
        assertEquals(DecoderChoice.AUTO, DecoderChoice.decode("unknown", name))
        for (mode in listOf(DecoderMode.HARDWARE, DecoderMode.SOFTWARE, DecoderMode.FFMPEG)) {
            assertEquals(DecoderChoice(mode), DecoderChoice.decode(mode.name, name))
        }
    }

    @Test fun shouldDistinguishNamedDecoderFromAutomaticSelection() {
        val choice = DecoderChoice.decode("AUTO", name)
        assertEquals(DecoderChoice(DecoderMode.AUTO, name), choice)
        assertFalse(choice.automatic)
        assertTrue(DecoderChoice.decode("AUTO", "").automatic)
    }

    @Test fun shouldRecheckModeAndNameAgainstTheCurrentTrack() {
        val options = DecoderOptions(listOf(DecoderMode.AUTO, DecoderMode.HARDWARE), listOf(name))
        val preferred = DecoderChoice(DecoderMode.AUTO, name)
        assertTrue(options.accepts(DecoderChoice.AUTO))
        assertTrue(options.accepts(preferred))
        assertTrue(options.accepts(DecoderChoice(DecoderMode.HARDWARE)))
        assertFalse(options.accepts(DecoderChoice(DecoderMode.HARDWARE, name)))
        assertFalse(options.accepts(DecoderChoice(DecoderMode.SOFTWARE)))
        assertFalse(options.copy(names = listOf("c2.vendor.hevc.decoder")).accepts(preferred))
        assertFalse(DecoderOptions.EMPTY.accepts(DecoderChoice.AUTO))
    }
}
