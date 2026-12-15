package com.fongmi.android.tv.player.exo

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Log
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareVideoCompatibilityTest {
    private val hardware = RendererCapabilities.create(
        C.FORMAT_EXCEEDS_CAPABILITIES,
        RendererCapabilities.ADAPTIVE_NOT_SEAMLESS,
        RendererCapabilities.TUNNELING_NOT_SUPPORTED,
        RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED,
        RendererCapabilities.DECODER_SUPPORT_PRIMARY,
    )
    private val avc = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640029")
        .setWidth(1920).setHeight(1080).build()

    @Test fun shouldAcceptCommonAvcAndNonPqHevcAspectRatiosAndLevels() {
        for (format in listOf(
            avc,
            avc.buildUpon().setWidth(1920).setHeight(800).setFrameRate(24f).build(),
            avc.buildUpon().setWidth(1920).setHeight(1088).setFrameRate(25f).build(),
            avc.buildUpon().setWidth(1280).setHeight(720).setFrameRate(60f).build(),
            avc.buildUpon().setCodecs("avc1.64002a").setFrameRate(30f).build(),
            avc.buildUpon().setCodecs("avc1.640033").setFrameRate(24f).build(),
            avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.1.6.L123.B0")
                .setWidth(1920).setHeight(1080).setFrameRate(30f).build(),
        )) {
            assertTrue("Expected candidate: $format", HardwareVideoCompatibility.isCandidateFormat(format, hardware))
        }
    }

    @Test fun shouldRejectDrmDolbyVisionPqHdr10MissingCodecsAndInvalidRates() {
        val drm = DrmInitData(DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.VIDEO_MP4, byteArrayOf(1)))
        val pq = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()
        for (format in listOf(
            avc.buildUpon().setDrmInitData(drm).build(),
            avc.copyWithCryptoType(C.CRYPTO_TYPE_FRAMEWORK),
            avc.buildUpon().setCodecs(null).build(),
            avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.08.06").build(),
            avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L150.90").setColorInfo(pq).build(),
            avc.buildUpon().setWidth(Format.NO_VALUE).build(),
            avc.buildUpon().setHeight(0).build(),
            avc.buildUpon().setFrameRate(0.5f).build(),
        )) {
            assertFalse("Expected rejection: $format", HardwareVideoCompatibility.isCandidateFormat(format, hardware))
        }
    }

    @Test fun shouldCheckCodedDimensionsWithoutShrinkingTheVisiblePicture() {
        val hevc = avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265)
            .setCodecs("hvc1.1.6.L150.90").build()
        assertEquals(1920, hevc.requiredDecodeWidth)
        assertEquals(1080, hevc.requiredDecodeHeight)
        val cropped = hevc.buildUpon().setDecodedWidth(3840).setDecodedHeight(2160).build()
        assertEquals(3840, cropped.requiredDecodeWidth)
        assertEquals(2160, cropped.requiredDecodeHeight)
        val padded = hevc.buildUpon().setDecodedWidth(1280).setDecodedHeight(1088).build()
        assertEquals(1920, padded.requiredDecodeWidth)
        assertEquals(1088, padded.requiredDecodeHeight)
    }

    @Test fun shouldRejectProfilesFromAnUnrelatedCodec() {
        val wrongMime = avc.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).build()
        assertFalse(HardwareVideoCompatibility.isCandidateFormat(wrongMime, hardware))
        val wrongCodec = avc.buildUpon().setCodecs("hvc1.2.4.L150.90").build()
        assertFalse(HardwareVideoCompatibility.isCandidateFormat(wrongCodec, hardware))
    }

    @Test fun shouldSkipAllHardwareOverridesForUnknownProfilesAndLevels() {
        // The local Android stub cannot format Media3's warning for an unknown codec profile.
        val previousLevel = Log.getLogLevel()
        Log.setLogLevel(Log.LOG_LEVEL_ERROR)
        try {
            val uhd = avc.buildUpon().setWidth(3840).setHeight(2160).setFrameRate(24f).build()
            val pq = uhd.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265)
                .setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()).build()
            for (format in listOf(
                uhd.buildUpon().setCodecs("avc1.ff0034").build(),
                pq.buildUpon().setCodecs("hvc1.4.4.L150.90").build(),
                pq.buildUpon().setCodecs("hvc1.2.4.L999.90").build(),
            )) {
                assertFalse(HardwareVideoCompatibility.isCandidateFormat(format, hardware))
                assertNull(RockchipVideoCompatibility.compatibleDecoder(format, hardware))
                assertFalse(Hdr10DecodeCompatibility.allowsMain10Fallback(format, CodecProfileLevel.HEVCMainTierLevel5, false))
            }
        } finally {
            Log.setLogLevel(previousLevel)
        }
    }

    @Test fun shouldRequireExceedingHardwareSupportFlag() {
        assertFalse(HardwareVideoCompatibility.isCandidateFormat(avc, RendererCapabilities.create(C.FORMAT_EXCEEDS_CAPABILITIES)))
        for (support in listOf(C.FORMAT_HANDLED, C.FORMAT_UNSUPPORTED_SUBTYPE, C.FORMAT_UNSUPPORTED_DRM)) {
            val flags = (hardware and RendererCapabilities.FORMAT_SUPPORT_MASK.inv()) or support
            assertFalse(HardwareVideoCompatibility.isCandidateFormat(avc, flags))
        }
    }

    @Test fun shouldReturnPlatformSupportWhenSelectorThrowsDecoderQueryException() {
        val ctor = MediaCodecUtil.DecoderQueryException::class.java.getDeclaredConstructor(Throwable::class.java)
        ctor.isAccessible = true
        val failingSelector = MediaCodecSelector { _, _, _ -> throw ctor.newInstance(RuntimeException("binder failure")) }
        val base = stubRenderer(hardware)
        val wrapped = HardwareVideoCompatibility.wrap(base, nullContext(), failingSelector)
        assertEquals(hardware, wrapped.capabilities.supportsFormat(avc))
    }

    @Test fun shouldReturnPlatformSupportWhenRockchipSelectorThrowsDecoderQueryException() {
        val ctor = MediaCodecUtil.DecoderQueryException::class.java.getDeclaredConstructor(Throwable::class.java)
        ctor.isAccessible = true
        val failingSelector = MediaCodecSelector { _, _, _ -> throw ctor.newInstance(RuntimeException("binder failure")) }
        val rkAvc = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640034")
            .setWidth(3840).setHeight(2160).setFrameRate(60f).build()
        val wrapped = RockchipVideoCompatibility.wrap(stubRenderer(hardware), failingSelector)
        assertEquals(hardware, wrapped.capabilities.supportsFormat(rkAvc))
    }

    @Test fun shouldDefaultUnknownFrameRateToThirtyFps() {
        assertEquals(30.0, HardwareVideoCompatibility.effectiveFrameRate(avc), 0.0)
        assertEquals(25.0, HardwareVideoCompatibility.effectiveFrameRate(avc.buildUpon().setFrameRate(25f).build()), 0.0)
    }

    private fun stubRenderer(support: Int) = object : BaseRenderer(C.TRACK_TYPE_VIDEO) {
        override fun getName(): String = "MediaCodecVideoRenderer"
        override fun supportsFormat(format: Format): Int = support
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {}
        override fun isReady(): Boolean = true
        override fun isEnded(): Boolean = false
    }

    private fun nullContext(): android.content.Context = android.content.ContextWrapper(null)
}
