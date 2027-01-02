package com.fongmi.android.tv.player.exo

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.engine.DecoderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferredCodecSelectorTest {
    @Test fun shouldKeepSecureDecodersWhenSwitchingFromSoftwarePlayback() {
        for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC)) {
            val hardware = MediaCodecInfo.newInstance("vendor.decoder", mime, mime, null,
                true, false, true, false, false)
            val software = MediaCodecInfo.newInstance("software.decoder", mime, mime, null,
                false, true, false, false, false)
            val secureDecoders = listOf(MediaCodecInfo.newInstance("vendor.decoder.secure", mime, mime,
                null, true, false, true, false, true))
            val delegate = MediaCodecSelector { _, secure, _ ->
                if (secure) secureDecoders else listOf(hardware, software)
            }
            val choice = DecoderChoice(DecoderMode.SOFTWARE)
            val selector = PreferredCodecSelector(ExoUtil.softwareCodecSelector(delegate, true, true), choice, choice)

            assertEquals(listOf(software), selector.getDecoderInfos(mime, false, false))
            assertSame(secureDecoders, selector.getDecoderInfos(mime, true, false))
            assertEquals(listOf(software), selector.getDecoderInfos(mime, false, false))
        }
    }

    @Test fun shouldMatchOnlyTheExactPreferredComponentName() {
        val preferred = DecoderChoice(DecoderMode.AUTO, "c2.vendor.avc.decoder")
        assertTrue(PreferredCodecSelector.matches(preferred, preferred.name, hardware = false, software = true))
        assertFalse(PreferredCodecSelector.matches(preferred, preferred.name + ".secure", hardware = true, software = false))
        assertFalse(PreferredCodecSelector.matches(DecoderChoice.AUTO, preferred.name, hardware = true, software = false))
    }

    @Test fun shouldUseCodecFlagsWithoutAssumingUnclassifiedDecodersAreSoftware() {
        val hardware = DecoderChoice(DecoderMode.HARDWARE)
        val software = DecoderChoice(DecoderMode.SOFTWARE)
        val name = "vendor.decoder"
        assertTrue(PreferredCodecSelector.matches(hardware, name, hardware = true, software = false))
        assertFalse(PreferredCodecSelector.matches(hardware, name, hardware = false, software = true))
        assertTrue(PreferredCodecSelector.matches(software, name, hardware = false, software = true))
        assertFalse(PreferredCodecSelector.matches(software, name, hardware = false, software = false))
        assertFalse(PreferredCodecSelector.matches(DecoderChoice(DecoderMode.FFMPEG), name, hardware = false, software = true))
    }
}
