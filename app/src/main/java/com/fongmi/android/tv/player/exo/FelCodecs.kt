package com.fongmi.android.tv.player.exo

import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.container.NalUnitUtil
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Configuration
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import java.nio.ByteBuffer

/** Two synchronous instances of the selected HEVC component, each outputting linear P010. */
internal object FelCodecs {
    private const val MAX_HEADER_BYTES = 64 * 1024

    fun supports(info: MediaCodecInfo, format: Format): Boolean {
        if (Build.VERSION.SDK_INT < 33 || info.secure || !info.hardwareAccelerated || info.softwareOnly ||
            info.mimeType != MimeTypes.VIDEO_H265 || info.codecMimeType != MimeTypes.VIDEO_H265 ||
            !acceptsInput(format)) return false
        val caps = info.capabilities ?: return false
        return try {
            caps.maxSupportedInstances >= 2 && CodecCapabilities.COLOR_FormatYUVP010 in caps.colorFormats &&
                info.profileLevels.any { it.profile == CodecProfileLevel.HEVCProfileMain10 } &&
                HardwareVideoCompatibility.supportsVideoPerformance(info, format)
        } catch (_: RuntimeException) {
            false
        }
    }

    internal fun acceptsInput(format: Format): Boolean =
        (format.sampleMimeType == MimeTypes.VIDEO_H265 || format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) &&
            format.cryptoType == C.CRYPTO_TYPE_NONE && format.drmInitData == null &&
            format.initializationData.firstOrNull()?.isNotEmpty() == true &&
            format.width > 0 && format.height > 0 && (format.width or format.height) and 1 == 0 &&
            (format.frameRate == Format.NO_VALUE.toFloat() || (format.frameRate.isFinite() && format.frameRate >= 1f))

    fun openBase(config: Configuration): MediaCodec =
        open(config, ByteBuffer.wrap(config.format.initializationData.first()), false)

    fun openEnhancement(config: Configuration, first: ByteBuffer): MediaCodec =
        open(config, first, true)

    private fun open(config: Configuration, first: ByteBuffer, enhancement: Boolean): MediaCodec {
        val base = config.format
        val info = config.codecInfo
        if (Build.VERSION.SDK_INT < 33 || config.crypto != null || base.sampleMimeType != MimeTypes.VIDEO_H265 ||
            config.mediaFormat.containsKey(MediaFormat.KEY_AUDIO_SESSION_ID) || !supports(info, base)) {
            throw IllegalStateException("FEL requires two clear HEVC Main 10 hardware decoders")
        }
        val layer = layerFormat(base, first, enhancement)
        check(HardwareVideoCompatibility.supportsVideoPerformance(info, layer)) { "Unsupported FEL layer size" }

        // Surface, tunneling, rotation and tone mapping belong to the final video output only.
        val format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, layer.width, layer.height)
        MediaFormatUtil.setCsdBuffers(format, layer.initializationData)
        MediaFormatUtil.maybeSetFloat(format, MediaFormat.KEY_FRAME_RATE, layer.frameRate)
        if (!enhancement) MediaFormatUtil.maybeSetColorInfo(format, base.colorInfo)
        if (config.mediaFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, config.mediaFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
        }
        if (config.mediaFormat.containsKey(MediaFormat.KEY_OPERATING_RATE)) {
            format.setFloat(MediaFormat.KEY_OPERATING_RATE, config.mediaFormat.getFloat(MediaFormat.KEY_OPERATING_RATE))
        }
        if (Build.VERSION.SDK_INT >= 35 && config.mediaFormat.containsKey(MediaFormat.KEY_IMPORTANCE)) {
            format.setInteger(MediaFormat.KEY_IMPORTANCE, config.mediaFormat.getInteger(MediaFormat.KEY_IMPORTANCE))
        }
        format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        format.setInteger(MediaFormat.KEY_PROFILE, CodecProfileLevel.HEVCProfileMain10)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatYUVP010)
        val codec = MediaCodec.createByCodecName(info.name)
        try {
            val actual = codec.codecInfo
            check(actual.isHardwareAccelerated && !actual.isSoftwareOnly && !actual.isEncoder)
            codec.configure(format, null, null, 0)
            codec.start()
            return codec
        } catch (failure: Throwable) {
            try {
                codec.release()
            } catch (releaseFailure: RuntimeException) {
                failure.addSuppressed(releaseFailure)
            }
            throw failure
        }
    }

    /** Cache just the parameter sets for a flush before the first decoder output. */
    fun enhancementCsd(first: ByteBuffer): ByteBuffer {
        val (vps, sps, pps) = parameterSets(first)
        return ByteBuffer.wrap(vps + sps + pps).asReadOnlyBuffer()
    }

    internal fun layerFormat(base: Format, first: ByteBuffer, enhancement: Boolean): Format {
        val (vps, sps, pps) = parameterSets(first)
        val data = NalUnitUtil.parseH265SpsNalUnit(sps, NalUnitUtil.NAL_START_CODE.size, sps.size, null)
        val profile = requireNotNull(data.profileTierLevel)
        require(profile.generalProfileSpace == 0 &&
            (profile.generalProfileIdc == 2 || profile.generalProfileCompatibilityFlags and 4 != 0))
        require(data.chromaFormatIdc == 1 && data.bitDepthLumaMinus8 == 2 && data.bitDepthChromaMinus8 == 2)
        require(data.width in 1..data.decodedWidth && data.height in 1..data.decodedHeight)
        require((data.width or data.height) and 1 == 0)
        val full = data.width == base.width && data.height == base.height
        val half = data.width * 2L == base.width.toLong() && data.height * 2L == base.height.toLong()
        require(full || (enhancement && half)) { "Unexpected FEL layer size" }
        return Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265)
            .setWidth(data.width).setHeight(data.height)
            .setDecodedWidth(data.decodedWidth).setDecodedHeight(data.decodedHeight)
            .setFrameRate(base.frameRate).setInitializationData(listOf(vps + sps + pps)).build()
    }

    private fun parameterSets(first: ByteBuffer): List<ByteArray> {
        // A direct access unit may be several MB. Limit the copy to the header preceding its slices.
        val bytes = ByteArray(minOf(MAX_HEADER_BYTES, first.remaining()))
        first.duplicate().get(bytes)
        val flags = BooleanArray(3)
        val sets = arrayOfNulls<ByteArray>(3)
        var start = NalUnitUtil.findNalUnit(bytes, 0, bytes.size, flags)
        while (start < bytes.size) {
            val type = NalUnitUtil.getH265NalUnitType(bytes, start)
            if (type < NalUnitUtil.H265_NAL_UNIT_TYPE_VPS) break
            val header = start + 3
            start = NalUnitUtil.findNalUnit(bytes, header, bytes.size, flags)
            if (type > NalUnitUtil.H265_NAL_UNIT_TYPE_PPS) continue
            require(start < bytes.size || bytes.size == first.remaining()) { "Truncated FEL header" }
            var end = start
            while (end > header && bytes[end - 1].toInt() == 0) end--
            // Standalone HEVC layer, nuh_layer_id = 0 and nuh_temporal_id_plus1 = 1.
            require(end - header > 2 && bytes[header].toInt() == (type shl 1) && bytes[header + 1].toInt() == 1)
            val slot = type - NalUnitUtil.H265_NAL_UNIT_TYPE_VPS
            val nal = CodecSpecificDataUtil.buildNalUnit(bytes, header, end - header)
            require(sets[slot] == null || sets[slot].contentEquals(nal)) { "Conflicting FEL parameter sets" }
            sets[slot] = nal
        }
        return sets.map { requireNotNull(it) { "Missing FEL parameter set" } }
    }
}
