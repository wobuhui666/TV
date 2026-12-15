package com.fongmi.android.tv.player.exo

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.RendererCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Hdr10DecodeCompatibilityTest {
    private val pq = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L150.90")
        .setWidth(3840).setHeight(2160).setFrameRate(24f)
        .setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()).build()

    @Test fun shouldRequireSameLevelMain10WithNoHdr10Declaration() {
        val main10 = CodecProfileLevel.HEVCMainTierLevel5
        assertTrue(Hdr10DecodeCompatibility.allowsMain10Fallback(pq, main10, false))
        assertFalse(Hdr10DecodeCompatibility.allowsMain10Fallback(pq, main10, true))
        assertFalse(Hdr10DecodeCompatibility.allowsMain10Fallback(pq, CodecProfileLevel.HEVCMainTierLevel4, false))
        assertFalse(Hdr10DecodeCompatibility.allowsMain10Fallback(pq, null, false))
    }

    @Test fun shouldLeaveEncryptedUnknownAndOtherVideoFormatsAlone() {
        val main10 = CodecProfileLevel.HEVCMainTierLevel5
        val drm = DrmInitData(DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.VIDEO_MP4, byteArrayOf(1)))
        for (format in listOf(
            pq.buildUpon().setDrmInitData(drm).build(),
            pq.copyWithCryptoType(C.CRYPTO_TYPE_FRAMEWORK),
            pq.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640034").build(),
            pq.buildUpon().setColorInfo(null).build(),
            pq.buildUpon().setFrameRate(Format.NO_VALUE.toFloat()).build(),
            pq.buildUpon().setWidth(Format.NO_VALUE).build(),
        )) assertFalse(Hdr10DecodeCompatibility.allowsMain10Fallback(format, main10, false))
    }

    @Test fun shouldDistinguishCroppedHdrTrialsAndKeepUncroppedCacheKeys() {
        val visible = pq.buildUpon().setWidth(1920).setHeight(1080).build()
        val uncropped = visible.buildUpon().setDecodedWidth(1920).setDecodedHeight(1080).build()
        val cropped = visible.buildUpon().setDecodedWidth(3840).setDecodedHeight(2160).build()
        val signature = Hdr10DecodeCompatibility.formatSignature(visible)
        assertNotNull(signature)
        assertEquals(signature, Hdr10DecodeCompatibility.formatSignature(uncropped))
        assertNotEquals(signature, Hdr10DecodeCompatibility.formatSignature(cropped))
    }

    @Test fun shouldRequireCapabilityMismatchOnThePlatformHardwareRenderer() {
        assertTrue(Hdr10DecodeCompatibility.isHardwareCapabilityMismatch(hardware(C.FORMAT_EXCEEDS_CAPABILITIES)))
        assertFalse(Hdr10DecodeCompatibility.isHardwareCapabilityMismatch(hardware(C.FORMAT_HANDLED)))
        assertFalse(Hdr10DecodeCompatibility.isHardwareCapabilityMismatch(hardware(C.FORMAT_UNSUPPORTED_SUBTYPE)))
        assertFalse(Hdr10DecodeCompatibility.isHardwareCapabilityMismatch(RendererCapabilities.create(C.FORMAT_EXCEEDS_CAPABILITIES)))
    }

    @Test fun shouldLimitTrialsToExplicitProgressiveContainers() {
        assertTrue(Hdr10DecodeCompatibility.isProgressive("mkv", null))
        assertTrue(Hdr10DecodeCompatibility.isProgressive(null, MimeTypes.VIDEO_MP4))
        assertFalse(Hdr10DecodeCompatibility.isProgressive("mp4", MimeTypes.APPLICATION_M3U8))
        assertFalse(Hdr10DecodeCompatibility.isProgressive("m3u8", null))
        assertFalse(Hdr10DecodeCompatibility.isProgressive(null, null))
    }

    private fun hardware(support: Int) = RendererCapabilities.create(
        support, RendererCapabilities.ADAPTIVE_NOT_SEAMLESS,
        RendererCapabilities.TUNNELING_NOT_SUPPORTED, RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED,
        RendererCapabilities.DECODER_SUPPORT_PRIMARY,
    )
}
