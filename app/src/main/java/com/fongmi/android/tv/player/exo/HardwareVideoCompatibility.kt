package com.fongmi.android.tv.player.exo

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

// HEVC conformance cropping can hide part of the picture the decoder must process.
internal val Format.requiredDecodeWidth: Int get() = maxOf(width, decodedWidth)
internal val Format.requiredDecodeHeight: Int get() = maxOf(height, decodedHeight)

/**
 * Prefers the platform hardware video decoder when it functionally supports the format's profile
 * and declares matching size, frame-rate, and bitrate capabilities, but only underreported the
 * codec level (so [FfmpegVideoRenderer]'s unconditional FORMAT_HANDLED would otherwise win).
 */
@UnstableApi
internal object HardwareVideoCompatibility {

    @JvmStatic
    fun wrap(renderer: Renderer, context: Context, selector: MediaCodecSelector): Renderer {
        val platform = renderer.capabilities
        val capabilities = object : RendererCapabilities by platform {
            override fun supportsFormat(format: Format): Int {
                val support = platform.supportsFormat(format)
                val mimeType = format.sampleMimeType ?: return support
                if (!isCandidateFormat(format, support)) return support
                val supported = try {
                    val primary = selector.getDecoderInfos(mimeType, false, false).firstOrNull()
                        ?: return support
                    primary.hardwareAccelerated && !primary.softwareOnly &&
                        primary.isFormatFunctionallySupported(context, format) &&
                        supportsVideoPerformance(primary, format)
                } catch (_: MediaCodecUtil.DecoderQueryException) {
                    return support
                } catch (_: RuntimeException) {
                    return support
                }
                if (!supported) return support
                // Preserve the renderer's flags. Runtime codec failures still fall back via ExoDecodeFallback.
                return (support and RendererCapabilities.FORMAT_SUPPORT_MASK.inv()) or C.FORMAT_HANDLED
            }
        }
        return object : ForwardingRenderer(renderer) {
            override fun getCapabilities(): RendererCapabilities = capabilities
        }
    }

    fun isCandidateFormat(format: Format, support: Int): Boolean {
        if (RendererCapabilities.getFormatSupport(support) != C.FORMAT_EXCEEDS_CAPABILITIES ||
            RendererCapabilities.getHardwareAccelerationSupport(support) != RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED ||
            format.width <= 0 || format.height <= 0
        ) return false
        val mimeType = format.sampleMimeType ?: return false
        // Dolby Vision has its own output/tone-mapping policy; HEVC HDR10 PQ is managed by Hdr10DecodeCompatibility.
        if (mimeType == MimeTypes.VIDEO_DOLBY_VISION) return false
        if (mimeType == MimeTypes.VIDEO_H265 && format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084) return false
        if (format.frameRate != Format.NO_VALUE.toFloat() && (!format.frameRate.isFinite() || format.frameRate < 1f)) {
            return false
        }
        return supportedProfileAndLevel(format) != null
    }

    fun supportedProfileAndLevel(format: Format): CodecSpecificDataUtil.MediaCodecProfileAndLevel? {
        // A DRM session can require a crypto type even on a track without init data.
        if (format.drmInitData != null || format.cryptoType != C.CRYPTO_TYPE_NONE) return null
        val mime = format.sampleMimeType ?: return null
        // Profile constants overlap between codecs. Media3 also returns a non-null UNSUPPORTABLE
        // sentinel for unknown profiles and levels whose accessors would throw.
        if (!MimeTypes.isVideo(mime) || MimeTypes.getMediaMimeType(format.codecs) != mime) return null
        return CodecSpecificDataUtil.getMediaCodecProfileAndLevel(format)?.takeIf { it.isSupportableByMediaCodec }
    }

    fun supportsVideoPerformance(decoder: MediaCodecInfo, format: Format): Boolean {
        val video = decoder.capabilities?.videoCapabilities ?: return false
        val width = format.requiredDecodeWidth
        val height = format.requiredDecodeHeight
        val rate = effectiveFrameRate(format)
        val bitrate = maxOf(format.averageBitrate, format.peakBitrate)
        // The platform size/rate range alone can exceed the decoder's sustained performance
        // points. Keep Media3's performance check when relaxing a codec profile or level.
        return video.areSizeAndRateSupported(width, height, rate) &&
            decoder.isVideoSizeAndRateSupported(width, height, rate) &&
            (bitrate <= 0 || video.bitrateRange.contains(bitrate))
    }

    fun effectiveFrameRate(format: Format): Double =
        if (format.frameRate == Format.NO_VALUE.toFloat()) 30.0 else format.frameRate.toDouble()
}
