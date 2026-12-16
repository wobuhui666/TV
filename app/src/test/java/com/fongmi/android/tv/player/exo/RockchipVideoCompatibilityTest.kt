package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.RendererCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RockchipVideoCompatibilityTest {
    private val exceedsHardware = RendererCapabilities.create(
        C.FORMAT_EXCEEDS_CAPABILITIES,
        RendererCapabilities.ADAPTIVE_NOT_SEAMLESS,
        RendererCapabilities.TUNNELING_NOT_SUPPORTED,
        RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED,
        RendererCapabilities.DECODER_SUPPORT_PRIMARY,
    )
    private val avc = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640034")
        .setWidth(3840).setHeight(2160).setFrameRate(60f).build()
    private val hevc = avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L150.90")
        .setFrameRate(24f).setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()).build()

    @Test fun shouldTryAdvertisedHardwareForTheTwoMisreportedFormats() {
        assertEquals("OMX.rk.video_decoder.avc", RockchipVideoCompatibility.compatibleDecoder(avc, exceedsHardware))
        assertEquals("OMX.rk.video_decoder.hevc", RockchipVideoCompatibility.compatibleDecoder(hevc, exceedsHardware))
    }

    @Test fun shouldScopeCompatibilityToTheTestedBoxAndApi() {
        assertTrue(RockchipVideoCompatibility.isAffectedDevice("DBBOXH3S", "rk356x_box", 30))
        assertFalse(RockchipVideoCompatibility.isAffectedDevice("other", "rk356x_box", 30))
        assertFalse(RockchipVideoCompatibility.isAffectedDevice("DBBOXH3S", "other", 30))
        assertFalse(RockchipVideoCompatibility.isAffectedDevice("DBBOXH3S", "rk356x_box", 33))
    }

    @Test fun shouldOnlyExtendTheMeasuredSizeToSupportedCodedDimensions() {
        assertTrue(RockchipVideoCompatibility.supportsDecodedSize(avc) { _, _ -> false })
        val padded = hevc.buildUpon().setDecodedWidth(3840).setDecodedHeight(2176).build()
        val cropped = hevc.buildUpon().setDecodedWidth(7680).setDecodedHeight(4320).build()
        val supportsSize = { width: Int, height: Int -> width <= 3840 && height <= 2176 }
        assertTrue(RockchipVideoCompatibility.supportsDecodedSize(padded, supportsSize))
        assertFalse(RockchipVideoCompatibility.supportsDecodedSize(cropped, supportsSize))
    }

    @Test fun shouldLeaveOtherFormatsAndCapabilityFlagsAlone() {
        assertNull(RockchipVideoCompatibility.compatibleDecoder(avc.copyWithCryptoType(C.CRYPTO_TYPE_FRAMEWORK), exceedsHardware))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(avc, RendererCapabilities.create(C.FORMAT_EXCEEDS_CAPABILITIES)))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(avc, RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(avc.buildUpon().setFrameRate(120f).build(), exceedsHardware))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(avc.buildUpon().setCodecs("avc1.640033").build(), exceedsHardware))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(hevc.buildUpon().setColorInfo(null).build(), exceedsHardware))
        assertNull(RockchipVideoCompatibility.compatibleDecoder(hevc.buildUpon().setFrameRate(60f).build(), exceedsHardware))
    }
}
