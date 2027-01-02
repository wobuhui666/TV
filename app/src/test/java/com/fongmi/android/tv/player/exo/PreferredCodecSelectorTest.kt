package com.fongmi.android.tv.player.exo

import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.engine.DecoderMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferredCodecSelectorTest {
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
