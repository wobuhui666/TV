package com.fongmi.android.tv.player.exo

import android.media.MediaCodecInfo.CodecProfileLevel
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

@UnstableApi
internal object RockchipVideoCompatibility {

    @JvmStatic
    fun isAffectedDevice(): Boolean = isAffectedDevice(Build.MODEL, Build.DEVICE, Build.VERSION.SDK_INT)

    fun isAffectedDevice(model: String, device: String, api: Int): Boolean =
        model == "DBBOXH3S" && device == "rk356x_box" && api == 30

    @JvmStatic
    fun wrap(renderer: Renderer, selector: MediaCodecSelector): Renderer {
        val platformCapabilities = renderer.capabilities
        val capabilities = object : RendererCapabilities by platformCapabilities {
            override fun supportsFormat(format: Format): Int {
                val support = platformCapabilities.supportsFormat(format)
                val mimeType = format.sampleMimeType ?: return support
                val decoder = compatibleDecoder(format, support) ?: return support
                val sizeSupported = try {
                    val primary = selector.getDecoderInfos(mimeType, false, false).firstOrNull() ?: return support
                    if (primary.name != decoder || !primary.hardwareAccelerated) return support
                    supportsDecodedSize(format) { width, height ->
                        primary.capabilities?.videoCapabilities?.isSizeSupported(width, height) == true
                    }
                } catch (_: MediaCodecUtil.DecoderQueryException) {
                    return support
                } catch (_: RuntimeException) {
                    return support
                }
                if (!sizeSupported) return support
                // Keep the renderer's other flags and try the vendor decoder before FFmpeg.
                // A codec error still uses ExoPlayerEngine's video-only software retry.
                return (support and RendererCapabilities.FORMAT_SUPPORT_MASK.inv()) or C.FORMAT_HANDLED
            }
        }
        return object : ForwardingRenderer(renderer) {
            override fun getCapabilities(): RendererCapabilities = capabilities
        }
    }

    // The measured UHD exception covers the visible size. Check extra rows or columns
    // against the vendor's size range without reapplying its underreported frame-rate limit.
    fun supportsDecodedSize(format: Format, isSizeSupported: (Int, Int) -> Boolean): Boolean =
        (format.requiredDecodeWidth == format.width && format.requiredDecodeHeight == format.height) ||
            isSizeSupported(format.requiredDecodeWidth, format.requiredDecodeHeight)

    fun compatibleDecoder(format: Format, support: Int): String? {
        if (RendererCapabilities.getFormatSupport(support) != C.FORMAT_EXCEEDS_CAPABILITIES ||
            RendererCapabilities.getHardwareAccelerationSupport(support) != RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED ||
            format.width != 3840 || format.height != 2160 ||
            format.frameRate !in 1f..60f
        ) return null

        val profile = HardwareVideoCompatibility.supportedProfileAndLevel(format) ?: return null
        return when (format.sampleMimeType) {
            MimeTypes.VIDEO_H264 -> if (profile.profile == CodecProfileLevel.AVCProfileHigh &&
                profile.level == CodecProfileLevel.AVCLevel52
            ) "OMX.rk.video_decoder.avc" else null
            MimeTypes.VIDEO_H265 -> if (profile.profile == CodecProfileLevel.HEVCProfileMain10HDR10 &&
                profile.level <= CodecProfileLevel.HEVCMainTierLevel5 && format.frameRate <= 30f
            ) "OMX.rk.video_decoder.hevc" else null
            else -> null
        }
    }
}
