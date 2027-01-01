package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil

/** A clear Dolby Vision stream with an independently decodable HDR10 base layer. */
internal class DolbyVisionRoute private constructor(
    val source: Format,
    val profile: Int,
    val baseMime: String,
    private val hasRpu: Boolean,
    private val hasEnhancement: Boolean
) {
    val combinedCsd = if (profile == 7 && hasEnhancement && hasRpu) FelCodecs.splitCombinedCsd(source) else null

    fun preferBase(forceHevc: Boolean, retry: Boolean) = retry || (forceHevc && profile == 7)

    fun decoderMimeTypes(forceHevc: Boolean, nativeDisplay: Boolean): List<String> =
        if (nativeDisplay && !preferBase(forceHevc, false)) listOf(MimeTypes.VIDEO_DOLBY_VISION, baseMime)
        else listOf(baseMime)

    fun canConvert(display: Boolean, decoder: Boolean, plainRetry: Boolean): Boolean =
        !plainRetry && display && decoder && hasRpu && source.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084

    // EL signalling is shared by MEL and FEL. Only a validated per-frame RPU can
    // authorize residual composition, after the base-layer decoder has been selected.
    fun canAttemptFel(forceHevc: Boolean, recovery: DolbyVisionRecovery): Boolean {
        val transfer = source.colorInfo?.colorTransfer
        return profile == 7 && hasRpu && hasEnhancement && !forceHevc && !recovery.skipFel &&
            !recovery.plainOnly && !source.mirrorHorizontal && source.rotationDegrees == 0 && source.pixelWidthHeightRatio == 1f &&
            (transfer == null || transfer == Format.NO_VALUE || transfer == C.COLOR_TRANSFER_ST2084)
    }

    /** Never give an HEVC/AV1 decoder a DV profile or Dolby configuration record. */
    fun baseLayer(): Format {
        val csd = combinedCsd?.first?.duplicate()?.let { data ->
            listOf(ByteArray(data.remaining()).also { data.get(it) })
        } ?: source.initializationData.filterIndexed { i, bytes -> i != 2 && bytes.isNotEmpty() }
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
            return DolbyVisionRoute(format, profile, baseMime, flags and 4 != 0, flags and 2 != 0)
        }
    }
}

/** One video recovery ladder per playback request. Audio retries have independent state. */
class DolbyVisionRecovery {
    enum class Output { OTHER, NATIVE, FEL, HDR10_PLUS, BASE }

    @Volatile var output = Output.OTHER
    @Volatile var preferBase = false
        private set
    @Volatile var plainOnly = false
        private set

    @Volatile var skipFel = false
        private set

    // A custom adapter can fail outside render(), e.g. during a seek or Surface change.
    // Media3 then reports an unexpected playback error rather than a renderer error.
    fun retryFelFailure(error: Throwable): Boolean {
        var cause: Throwable? = error
        repeat(12) {
            val current = cause ?: return false
            if (current is FelCodecException) return disableFel()
            cause = current.cause
        }
        return false
    }

    private fun disableFel(): Boolean {
        if (skipFel) return false
        skipFel = true
        preferBase = true
        return true
    }

    fun retryHardware(): Boolean {
        when (output) {
            Output.FEL -> return disableFel()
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
        skipFel = false
        plainOnly = false
        output = Output.OTHER
        return changed
    }
}
