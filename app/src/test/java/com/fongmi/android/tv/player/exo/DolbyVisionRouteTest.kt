package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import com.fongmi.android.tv.player.engine.PlayerEngine
import com.fongmi.android.tv.player.exo.DolbyVisionRecovery.Output
import org.junit.Assert.*
import org.junit.Test

class DolbyVisionRouteTest {
    private fun source(profile: Int = 7, compatibility: Int = 6, flags: Int = 5): Format {
        val config = CodecSpecificDataUtil.buildDolbyVisionInitializationData(profile, 6, compatibility, 0)
        config[3] = ((6 shl 3) or flags).toByte()
        return Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs(CodecSpecificDataUtil.buildDolbyVisionCodecString(profile, 6))
            .setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build())
            .setInitializationData(CodecSpecificDataUtil.setDolbyVisionCsd(listOf(byteArrayOf(1, 2)), config))
            .build()
    }

    @Test fun onlyForceHevcForP7AndKeepSourceConfiguration() {
        val p7 = DolbyVisionRoute.from(source())!!
        val p81 = DolbyVisionRoute.from(source(8, 1))!!
        val p101 = DolbyVisionRoute.from(source(10, 1))!!
        assertTrue(p7.preferBase(true, false))
        assertFalse(p81.preferBase(true, false))
        assertFalse(p101.preferBase(true, false))
        assertTrue(p81.preferBase(false, true))
        assertEquals(MimeTypes.VIDEO_H265, p7.baseLayer().sampleMimeType)
        assertNull(p7.baseLayer().codecs)
        assertArrayEquals(byteArrayOf(1, 2), p7.baseLayer().initializationData.single())
        assertEquals(3, p7.source.initializationData.size)
        assertEquals(MimeTypes.VIDEO_AV1, p101.baseLayer().sampleMimeType)
        assertTrue(p101.baseLayer().initializationData.isEmpty())
    }

    @Test fun menuIncludesOnlyDecodersAvailableForTheSelectedOutput() {
        val p7 = DolbyVisionRoute.from(source())!!
        val p81 = DolbyVisionRoute.from(source(8, 1))!!
        val p101 = DolbyVisionRoute.from(source(10, 1))!!
        val hevc = listOf(MimeTypes.VIDEO_H265)
        val nativeAndHevc = listOf(MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.VIDEO_H265)
        assertEquals(hevc, p7.decoderMimeTypes(false, false))
        assertEquals(hevc, p7.decoderMimeTypes(true, true))
        assertEquals(nativeAndHevc, p7.decoderMimeTypes(false, true))
        assertEquals(nativeAndHevc, p81.decoderMimeTypes(true, true))
        assertEquals(listOf(MimeTypes.VIDEO_AV1), p101.decoderMimeTypes(true, false))
    }

    @Test fun rejectNonHdr10BaseMissingOrConflictingCsdAndCrypto() {
        for (format in listOf(
            source(5), source(8, 2), source(8, 4), source(10, 1, 7), source(flags = 4),
            source().copyWithCryptoType(C.CRYPTO_TYPE_FRAMEWORK),
            source().buildUpon().setCodecs("dvhe.08.06").build(),
            source().buildUpon().setInitializationData(null).build(),
            source().buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).build(),
        )) assertNull(DolbyVisionRoute.from(format))
    }

    @Test fun requirePqRpuAndBothHardwareCapabilities() {
        val dv = DolbyVisionRoute.from(source())!!
        assertTrue(dv.canConvert(true, true, false))
        assertFalse(dv.canConvert(false, true, false))
        assertFalse(dv.canConvert(true, false, false))
        assertFalse(dv.canConvert(true, true, true))
        assertFalse(DolbyVisionRoute.from(source(flags = 1))!!.canConvert(true, true, false))
        assertFalse(DolbyVisionRoute.from(source().buildUpon().setColorInfo(null).build())!!.canConvert(true, true, false))
    }

    @Test fun onlyClearDualLayerP7CanTryFel() {
        val recovery = DolbyVisionRecovery()
        val dual = source(flags = 7)
        val route = DolbyVisionRoute.from(dual)!!
        assertTrue(route.canAttemptFel(false, recovery))
        assertFalse(route.canAttemptFel(true, recovery))
        for (format in listOf(
            source(flags = 5), source(flags = 3), source(8, 1, 7), source(10, 1),
            dual.buildUpon().setMirrorHorizontal(true).build(),
            dual.buildUpon().setRotationDegrees(90).build(),
            dual.buildUpon().setPixelWidthHeightRatio(2f).build(),
            dual.buildUpon().setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_HLG).build()).build()
        )) assertFalse(DolbyVisionRoute.from(format)!!.canAttemptFel(false, recovery))
    }

    @Test fun combinedBdmvConfigurationIsOnlySeparatedForHevc() {
        val bl = "0000014001ff0000014201ab000001440111".hexToByteArray()
        val el = "0000014001ff0000014201cd000001440122".hexToByteArray()
        val dual = source(flags = 7)
        val format = dual.buildUpon().setContainerMimeType(MimeTypes.VIDEO_MP2T)
            .setInitializationData(listOf(bl + el, byteArrayOf(), dual.initializationData[2])).build()
        val route = DolbyVisionRoute.from(format)!!
        repeat(2) { assertArrayEquals(bl, route.baseLayer().initializationData.single()) }
        assertArrayEquals(bl + el, route.source.initializationData.first())
        assertEquals(java.nio.ByteBuffer.wrap(el), route.combinedCsd!!.second)
    }

    @Test fun nativeFelAndHdr10PlusCanEachRetryOnceBeforePlainHardware() {
        val fallback = ExoDecodeFallback(PlayerEngine.HARD)
        val recovery = fallback.dolby
        val route = DolbyVisionRoute.from(source(flags = 7))!!
        recovery.output = Output.NATIVE
        assertTrue(recovery.retryHardware())
        assertTrue(route.canAttemptFel(false, recovery))
        recovery.output = Output.FEL
        assertTrue(recovery.retryHardware())
        assertFalse(recovery.retryHardware())
        assertFalse(route.canAttemptFel(false, recovery))
        assertTrue(route.canConvert(true, true, recovery.plainOnly))
        recovery.output = Output.HDR10_PLUS
        assertTrue(recovery.retryHardware())
        assertFalse(recovery.retryHardware())
        assertFalse(route.canAttemptFel(false, recovery))
        assertEquals(PlayerEngine.HARD, fallback.videoDecode)
        assertTrue(fallback.reset())
        assertTrue(route.canAttemptFel(false, recovery))
    }

    @Test fun recoverWrappedAdapterErrorsOutsideRendererWithoutChangingAudio() {
        val fallback = ExoDecodeFallback(PlayerEngine.HARD)
        assertTrue(fallback.tryFallback(C.TRACK_TYPE_AUDIO))
        val recovery = fallback.dolby
        val cause = IllegalStateException("test")
        assertFalse(recovery.retryFelFailure(cause))
        val error = RuntimeException(FelCodecException(cause))
        assertTrue(recovery.retryFelFailure(error))
        assertTrue(recovery.preferBase)
        assertTrue(recovery.skipFel)
        assertFalse(recovery.retryFelFailure(error))
        assertEquals(PlayerEngine.HARD, fallback.videoDecode)
        assertEquals(PlayerEngine.SOFT, fallback.audioDecode)
        assertTrue(fallback.reset())
        assertFalse(recovery.skipFel)
    }

    @Test fun decoderFailuresTryHardwareBeforeSoftwareAndResetForNextItem() {
        val fallback = ExoDecodeFallback(PlayerEngine.HARD)
        val dv = fallback.dolby
        assertFalse(dv.retryHardware())
        dv.output = Output.NATIVE
        assertTrue(dv.retryHardware())
        assertTrue(dv.preferBase)
        assertFalse(dv.plainOnly)
        assertFalse(dv.retryHardware())
        assertTrue(fallback.tryFallback(C.TRACK_TYPE_AUDIO))
        dv.output = Output.HDR10_PLUS
        assertTrue(dv.retryHardware())
        assertTrue(dv.plainOnly)
        assertFalse(dv.retryHardware())
        assertEquals(PlayerEngine.HARD, fallback.videoDecode)
        dv.output = Output.BASE
        assertFalse(dv.retryHardware())
        assertTrue(fallback.reset())
        assertFalse(dv.preferBase)
        assertFalse(dv.plainOnly)
        assertFalse(dv.retryHardware())
        assertFalse(fallback.reset())
    }
}
