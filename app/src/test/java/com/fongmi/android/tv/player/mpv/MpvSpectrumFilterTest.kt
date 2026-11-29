package com.fongmi.android.tv.player.mpv

import org.junit.Assert.*
import org.junit.Test

class MpvSpectrumFilterTest {
    @Test fun shouldRejectEncodedAndUnknownAudioFormats() {
        listOf("spdif-ac3", "spdif-dts", "iec61937", "", "unknown").forEach {
            assertFalse(it, MpvSpectrumFilter.supportsOutput(it, ""))
        }
        listOf("s16", "s32", "float", "floatp", "double").forEach {
            assertTrue(it, MpvSpectrumFilter.supportsOutput(it, ""))
        }
        assertFalse(MpvSpectrumFilter.supportsOutput("s16", "ac3,dts"))
        assertFalse(MpvSpectrumFilter.supportsOutput("float", "truehd"))
    }

    @Test fun shouldRejectUnknownLayoutsAndInvalidSampleRates() {
        assertNull(MpvSpectrumFilter.graph("unknown8", 48000))
        assertNull(MpvSpectrumFilter.graph("stereo;volume=0", 48000))
        assertNull(MpvSpectrumFilter.graph("stereo", 0))
        assertNull(MpvSpectrumFilter.graph("stereo", 384000))
    }

    @Test fun shouldClampMalformedSilenceAndExtremeLevels() {
        listOf(null, "", "NaN", "Infinity", "-inf", "-Infinity", "broken", "-100", "-60").forEach {
            assertEquals(0f, MpvSpectrumFilter.level(it), 0f)
        }
        assertEquals(0.5f, MpvSpectrumFilter.level("-35"), 0.001f)
        assertEquals(1f, MpvSpectrumFilter.level("-10"), 0f)
        assertEquals(1f, MpvSpectrumFilter.level("12"), 0f)
    }

    @Test fun shouldKeepOriginalMultichannelRouting() {
        val stereo = requireNotNull(MpvSpectrumFilter.graph("stereo", 48000))
        assertTrue(stereo.endsWith(",pan=stereo|c0=c6|c1=c7,aformat=sample_fmts=dbl[out]"))
        val surround = requireNotNull(MpvSpectrumFilter.graph("7.1", 48000))
        assertTrue(surround.endsWith(",pan=7.1|c0=c6|c1=c7|c2=c8|c3=c9|c4=c10|c5=c11|c6=c12|c7=c13,aformat=sample_fmts=dbl[out]"))
        assertFalse(surround.contains("volume="))
        assertTrue(requireNotNull(MpvSpectrumFilter.graph("stereo", 48000, "s16")).endsWith("aformat=sample_fmts=s16[out]"))
        assertNull(MpvSpectrumFilter.graph("stereo", 48000, "spdif-ac3"))
    }
}
