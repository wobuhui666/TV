package com.fongmi.android.tv.player.exo

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil

/** A clear Dolby Vision stream with an independently decodable HDR10 base layer. */
internal class DolbyVisionRoute private constructor(
    val source: Format,
    val profile: Int,
    val baseMime: String,
    private val hasRpu: Boolean
) {
    fun preferBase(forceHevc: Boolean, retry: Boolean) = retry || (forceHevc && profile == 7)

    fun decoderMimeTypes(forceHevc: Boolean, nativeDisplay: Boolean): List<String> =
        if (nativeDisplay && !preferBase(forceHevc, false)) listOf(MimeTypes.VIDEO_DOLBY_VISION, baseMime)
        else listOf(baseMime)

    fun canConvert(display: Boolean, decoder: Boolean, plainRetry: Boolean): Boolean =
        !plainRetry && display && decoder && hasRpu && source.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084

    fun hdr10PlusProfile(): Int = if (profile == 10) CodecProfileLevel.AV1ProfileMain10HDR10Plus
        else CodecProfileLevel.HEVCProfileMain10HDR10Plus

    /** Never give an HEVC/AV1 decoder a DV profile or Dolby configuration record. */
    fun baseLayer(): Format {
        val csd = source.initializationData.filterIndexed { i, bytes -> i != 2 && bytes.isNotEmpty() }
        return source.buildUpon().setSampleMimeType(baseMime).setCodecs(null)
            .setInitializationData(if (profile == 10) null else csd).build()
    }

    companion object {
        fun from(format: Format?): DolbyVisionRoute? {
            if (format == null || format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION ||
                format.drmInitData != null || format.cryptoType != C.CRYPTO_TYPE_NONE) return null
            // Media3 places dvcC/dvvC at csd-2. Cross-check the codec string and the actual
            // record. In particular, profile 8 alone doesn't distinguish HDR10, SDR and HLG.
            val csd = format.initializationData.getOrNull(2) ?: return null
            if (csd.size < 5 || csd[0].toInt() != 1) return null
            val profile = (csd[2].toInt() and 0xfe) ushr 1
            val flags = csd[3].toInt()
            if (flags and 1 == 0 || (profile == 10 && flags and 2 != 0)) return null
            val level = CodecSpecificDataUtil.getMediaCodecProfileAndLevel(format) ?: return null
            if (!level.isSupportableByMediaCodec ||
                CodecSpecificDataUtil.dolbyVisionConstantToProfileNumber(level.profile) != profile) return null
            val compatibility = (csd[4].toInt() and 0xf0) ushr 4
            val baseMime = when {
                profile == 7 || (profile == 8 && compatibility == 1) -> MimeTypes.VIDEO_H265
                profile == 10 && compatibility == 1 -> MimeTypes.VIDEO_AV1
                else -> return null
            }
            return DolbyVisionRoute(format, profile, baseMime, flags and 4 != 0)
        }
    }
}

/** One video recovery ladder per playback request. Audio retries have independent state. */
class DolbyVisionRecovery {
    enum class Output { OTHER, NATIVE, HDR10_PLUS, BASE }

    @Volatile var output = Output.OTHER
    @Volatile var preferBase = false
        private set
    @Volatile var plainOnly = false
        private set

    fun retryHardware(): Boolean {
        when (output) {
            Output.NATIVE -> if (preferBase) return false
            Output.HDR10_PLUS -> if (plainOnly) return false else plainOnly = true
            else -> return false
        }
        preferBase = true
        return true
    }

    fun reset(): Boolean {
        val changed = preferBase
        preferBase = false
        plainOnly = false
        output = Output.OTHER
        return changed
    }
}
