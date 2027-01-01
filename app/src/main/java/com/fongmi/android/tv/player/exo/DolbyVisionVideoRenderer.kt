package com.fongmi.android.tv.player.exo

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCrypto
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import com.fongmi.android.tv.player.HdrDisplayCapabilities
import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.exo.DolbyVisionRecovery.Output
import com.github.catvod.crawler.diagnostics.DiagnosticLog
import java.nio.ByteBuffer

/** Preserve the source format for track selection. Convert only after a hardware BL decoder wins. */
internal class DolbyVisionVideoRenderer(
    builder: Builder,
    private val app: Context,
    private val forceHevc: Boolean,
    private val recovery: DolbyVisionRecovery,
    private val video: DecoderChoice,
    private val fel: FelAdapterFactory?
) : MediaCodecVideoRenderer(builder) {
    private var route: DolbyVisionRoute? = null
    private var converter = 0L
    private var checked = false
    private var checkFirstFrame = false
    private var outputTransfer = Format.NO_VALUE
    private var transition: VideoDisplayStartup.Transition? = null
    private var heldOutput = false

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        super.onEnabled(joining, mayRenderStartOfStream)
        checkFirstFrame = mayRenderStartOfStream && !joining && !configuration.tunneling
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        super.onOutputFormatChanged(format, mediaFormat)
        outputTransfer = format.colorInfo?.colorTransfer ?: Format.NO_VALUE
    }

    override fun renderOutputBufferV21(
        codec: MediaCodecAdapter, index: Int, presentationTimeUs: Long, releaseTimeNs: Long
    ) {
        super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs)
        if (!checkFirstFrame) return
        val info = codecInfo ?: return
        // A player can start on a placeholder before the SurfaceView has been attached.
        val layer = VideoDisplayStartup.layer(surface) ?: return
        checkFirstFrame = false
        if (!info.hardwareAccelerated || info.secure || fel?.active == true) return
        if (layer.transitionTo(outputTransfer)) {
            transition = VideoDisplayStartup.Transition(layer, clock.elapsedRealtime())
        }
    }

    override fun processOutputBuffer(
        positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?,
        bufferIndex: Int, bufferFlags: Int, sampleCount: Int, bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format
    ): Boolean {
        val processed = super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer,
            bufferIndex, bufferFlags, sampleCount, bufferPresentationTimeUs, isDecodeOnlyBuffer,
            isLastBuffer, format)
        heldOutput = !processed
        return processed
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs, elapsedRealtimeUs)
        val current = transition ?: return
        if (isEnded || hasReadStreamToEnd() || VideoDisplayStartup.layer(surface) !== current.layer) {
            transition = null
            return
        }
        if (state == Renderer.STATE_STARTED && current.finished(clock.elapsedRealtime(), positionUs,
                lastProcessedOutputBufferTimeUs, largestQueuedPresentationTimeUs, heldOutput,
                decoderCounters.droppedBufferCount)) transition = null
    }

    override fun isReady(): Boolean {
        if (!super.isReady()) return false
        if (state != Renderer.STATE_ENABLED) return true
        val current = transition ?: return true
        return current.ready(clock.elapsedRealtime(), heldOutput,
            largestQueuedPresentationTimeUs > lastProcessedOutputBufferTimeUs)
    }

    override fun onStopped() {
        transition = null
        super.onStopped()
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        transition = null
        heldOutput = false
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    override fun onDisabled() {
        checkFirstFrame = false
        transition = null
        heldOutput = false
        outputTransfer = Format.NO_VALUE
        super.onDisabled()
    }

    /** Let Media3 rank its normal alternative decoders, including secure/tunneling constraints. */
    private fun outputSelector(original: MediaCodecSelector, dv: DolbyVisionRoute?): MediaCodecSelector {
        if (dv == null || !dv.preferBase(forceHevc, recovery.preferBase)) return original
        return MediaCodecSelector { mime, secure, tunneled ->
            if (!secure && mime == MimeTypes.VIDEO_DOLBY_VISION) emptyList()
            else original.getDecoderInfos(mime, secure, tunneled)
        }
    }

    override fun supportsFormat(selector: MediaCodecSelector, format: Format): Int =
        super.supportsFormat(outputSelector(selector, DolbyVisionRoute.from(format)), format)

    override fun onInputFormatChanged(holder: FormatHolder): DecoderReuseEvaluation? {
        // Media3 removes AV1 initialization data after this point. Keep the original dvcC.
        closeConverter()
        route = if (holder.drmSession == null) DolbyVisionRoute.from(holder.format) else null
        recovery.output = Output.OTHER
        return super.onInputFormatChanged(holder)
    }

    override fun getDecoderInfos(
        selector: MediaCodecSelector, format: Format, requiresSecureDecoder: Boolean
    ): List<MediaCodecInfo> {
        val dv = route ?: return super.getDecoderInfos(selector, format, requiresSecureDecoder)
        if (requiresSecureDecoder) return super.getDecoderInfos(selector, format, true)
        val infos = super.getDecoderInfos(outputSelector(selector, dv), dv.source, false)
        val plus = !recovery.plainOnly && HdrDisplayCapabilities.supportsHdr10Plus(app)
        // Media3 concatenates candidates per MIME. Rank the combined list so a software DV
        // component cannot take precedence over a usable hardware base-layer decoder.
        return infos.sortedBy { info ->
            when {
                !info.isFormatSupported(app, dv.source) -> 5
                info.name == video.name -> 0
                !info.hardwareAccelerated || info.softwareOnly -> 4
                info.mimeType == MimeTypes.VIDEO_DOLBY_VISION -> 1
                plus && supportsHdr10Plus(info, dv) -> 2
                else -> 3
            }
        }
    }

    override fun getMediaCodecConfiguration(
        info: MediaCodecInfo, format: Format, crypto: MediaCrypto?, operatingRate: Float
    ): MediaCodecAdapter.Configuration {
        val dv = route
        val useBase = dv != null && crypto == null && !info.secure && info.mimeType == dv.baseMime
        recovery.output = when {
            dv == null || crypto != null || info.secure || !info.hardwareAccelerated || info.softwareOnly -> Output.OTHER
            useBase -> Output.BASE
            else -> Output.NATIVE
        }
        val input = if (useBase && dv != null) dv.baseLayer() else format
        val config = super.getMediaCodecConfiguration(info, input, crypto, operatingRate)
        if (fel != null) {
            fel.candidate = if (
                useBase && dv != null && dv.canAttemptFel(forceHevc, recovery) &&
                    config.surface?.isValid == true && FelCodecs.supports(info, input)
            ) FelAdapterFactory.Candidate(config, dv) else null
        }
        return config
    }

    override fun canReuseCodec(
        info: MediaCodecInfo, old: Format, new: Format, adaptive: Boolean
    ): DecoderReuseEvaluation {
        // Both hardware decoders and their in-band parameter sets belong to one stream.
        if (fel?.active == true) {
            return DecoderReuseEvaluation(info.name, old, new, DecoderReuseEvaluation.REUSE_RESULT_NO,
                DecoderReuseEvaluation.DISCARD_REASON_APP_OVERRIDE)
        }
        // Reconfiguration would prepend the full DV csd-2 record to the next base-layer sample.
        if (info.mimeType != MimeTypes.VIDEO_DOLBY_VISION && new.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION &&
            !old.initializationDataEquals(new)) {
            return DecoderReuseEvaluation(info.name, old, new, DecoderReuseEvaluation.REUSE_RESULT_NO,
                DecoderReuseEvaluation.DISCARD_REASON_INITIALIZATION_DATA_CHANGED)
        }
        return super.canReuseCodec(info, old, new, adaptive)
    }

    private fun supportsHdr10Plus(info: MediaCodecInfo, dv: DolbyVisionRoute): Boolean {
        if (Build.VERSION.SDK_INT < 29 || info.mimeType != dv.baseMime) return false
        val profile = if (dv.baseMime == MimeTypes.VIDEO_AV1) CodecProfileLevel.AV1ProfileMain10HDR10Plus
            else CodecProfileLevel.HEVCProfileMain10HDR10Plus
        return info.profileLevels.any { it.profile == profile }
    }

    private fun prepareConverter(dv: DolbyVisionRoute, info: MediaCodecInfo) {
        checked = true
        if (!info.hardwareAccelerated || info.softwareOnly || info.secure) return
        if (info.mimeType == MimeTypes.VIDEO_DOLBY_VISION) {
            recovery.output = Output.NATIVE
            return
        }
        if (info.mimeType != dv.baseMime) return
        recovery.output = Output.BASE
        if (!dv.canConvert(HdrDisplayCapabilities.supportsHdr10Plus(app), supportsHdr10Plus(info, dv),
                recovery.plainOnly)) return
        val format = if (dv.combinedCsd == null) dv.source else dv.baseLayer()
        converter = DolbyVisionBitstream.open(dv.profile, format.initializationData.first(), format.width, format.height)
        if (converter != 0L) recovery.output = Output.HDR10_PLUS
        DiagnosticLog.record("exo-video", "DV P${dv.profile} decoder=${info.name} hdr10PlusFilter=${converter != 0L}")
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        val data = buffer.data
        val dv = route
        val info = codecInfo
        if (fel?.active != true && dv != null && info != null && data != null && !buffer.isEncrypted && data.isDirect &&
            !data.isReadOnly && data.position() == 0 && data.hasRemaining()) {
            if (!checked) prepareConverter(dv, info)
            if (dv.combinedCsd != null && info.mimeType == dv.baseMime) {
                FelNative.retainBase(data, keepRpu = converter != 0L)
            }
            if (converter != 0L) {
                val size = DolbyVisionBitstream.convert(converter, data, data.limit(), buffer.timeUs)
                if (size > 0) {
                    data.limit(size)
                } else {
                    // The filter commits only a complete packet. Keep this sample and decoder.
                    closeConverter()
                    checked = true
                    recovery.output = Output.BASE
                    DiagnosticLog.record("exo-video", "DV conversion unavailable, keeping hardware base layer")
                }
            }
        }
        super.onQueueInputBuffer(buffer)
    }

    override fun resetCodecStateForFlush() {
        transition = null
        heldOutput = false
        super.resetCodecStateForFlush()
        if (converter != 0L) DolbyVisionBitstream.flush(converter)
    }

    override fun resetCodecStateForRelease() {
        transition = null
        heldOutput = false
        // Media3 always invokes this hook, even when releasing the platform codec throws.
        closeConverter()
        super.resetCodecStateForRelease()
    }

    private fun closeConverter() {
        if (converter != 0L) DolbyVisionBitstream.release(converter)
        converter = 0L
        checked = false
    }
}

/** One instance per video renderer. Media3 passes the configuration back synchronously. */
internal class FelAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val context: Context,
    private val recovery: DolbyVisionRecovery
) : MediaCodecAdapter.Factory {
    class Candidate(val configuration: MediaCodecAdapter.Configuration, val route: DolbyVisionRoute)
    var candidate: Candidate? = null
    var active = false
        private set

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        active = false
        val selected = candidate
        candidate = null
        if (selected != null && selected.configuration === configuration && Build.VERSION.SDK_INT >= 33) {
            try {
                val adapter = FelCodecAdapter(configuration, HdrDisplayCapabilities.supportsHdr10(context),
                    selected.route.combinedCsd?.second)
                active = true
                recovery.output = Output.FEL
                DiagnosticLog.record("exo-video", "FEL hardware trial decoder=${configuration.codecInfo.name}")
                return adapter
            } catch (failure: FelCodecException) {
                // No sample has been consumed yet. Keep Media3's normal HEVC Surface
                // adapter for this same hardware component, without restarting playback.
                DiagnosticLog.record("exo-video", "FEL init unavailable: ${failure.cause?.javaClass?.simpleName}")
            }
        }
        return delegate.createAdapter(configuration)
    }
}
