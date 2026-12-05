package com.fongmi.android.tv.player.exo

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.github.catvod.crawler.diagnostics.DiagnosticLog
import java.util.concurrent.ConcurrentHashMap

/** Tries decoding PQ as Main 10 when the platform only omitted the HDR10 profile declaration. */
@UnstableApi
internal class Hdr10DecodeCompatibility(private val context: Context) : AnalyticsListener, Player.Listener {
    private class Session(val item: MediaItem) {
        val candidates = ConcurrentHashMap<String, String>()
    }

    private val results = context.getSharedPreferences("exo_hdr10_compatibility_v1", Context.MODE_PRIVATE)
    private val window = VideoDecodeTrialWindow()
    private lateinit var player: ExoPlayer
    private lateinit var listener: Player.Listener
    private lateinit var handler: Handler
    private val poll = Runnable { sample() }
    @Volatile private var session: Session? = null
    private var decoder: String? = null
    private var firstFrame = false
    private var finished = false

    fun attach(player: ExoPlayer, listener: Player.Listener) {
        this.player = player
        this.listener = listener
        handler = Handler(player.applicationLooper)
        player.addAnalyticsListener(this)
        player.addListener(this)
    }

    fun begin(item: MediaItem?) {
        val local = item?.localConfiguration
        val extension = local?.uri?.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
        session = if (item != null && local != null && local.drmConfiguration == null &&
            isProgressive(extension, local.mimeType) && hasHdr10Display()
        ) {
            Session(item)
        } else null
        if (item == null) decoder = null
        firstFrame = false
        finished = false
        resetWindow()
    }

    fun release() {
        begin(null)
        player.removeAnalyticsListener(this)
        player.removeListener(this)
    }

    private fun hasHdr10Display(): Boolean = try {
        context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes
            ?.contains(Display.HdrCapabilities.HDR_TYPE_HDR10) == true
    } catch (_: RuntimeException) {
        false
    }

    fun wrap(renderer: Renderer, selector: MediaCodecSelector): Renderer = object : ForwardingRenderer(renderer) {
        @Volatile private var foreground = false
        private val platform = renderer.capabilities
        private val capabilities = object : RendererCapabilities by platform {
            override fun supportsFormat(format: Format): Int {
                val support = platform.supportsFormat(format)
                val current = session ?: return support
                if (!foreground || !isHardwareCapabilityMismatch(support)) return support
                val signature = formatSignature(format) ?: return support
                if (current.candidates.size >= MAX_CANDIDATES && !current.candidates.containsKey(signature)) return support
                val name = try {
                    val decoders = MediaCodecUtil.getDecoderInfosSoftMatch(selector, format, false, false)
                    val candidate = MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, decoders, format)
                        .firstOrNull() ?: return support
                    val video = candidate.capabilities?.videoCapabilities ?: return support
                    val profiles = candidate.profileLevels
                    val main10Level = profiles.filter { it.profile == CodecProfileLevel.HEVCProfileMain10 }.maxOfOrNull { it.level }
                    val declaresHdr10 = profiles.any { it.profile == CodecProfileLevel.HEVCProfileMain10HDR10 }
                    val rate = format.frameRate.toDouble()
                    val bitrate = maxOf(format.averageBitrate, format.peakBitrate)
                    if (!candidate.hardwareAccelerated || !allowsMain10Fallback(format, main10Level, declaresHdr10) ||
                        !video.areSizeAndRateSupported(format.width, format.height, rate) ||
                        (bitrate > 0 && !video.bitrateRange.contains(bitrate))
                    ) return support
                    candidate.name
                } catch (_: MediaCodecUtil.DecoderQueryException) {
                    return support
                } catch (_: RuntimeException) {
                    return support
                }
                if (isRejected(cacheKey(name, signature))) return support
                current.candidates[signature] = name
                return (support and RendererCapabilities.FORMAT_SUPPORT_MASK.inv()) or C.FORMAT_HANDLED
            }
        }

        override fun init(index: Int, playerId: PlayerId, clock: Clock) {
            foreground = playerId != PlayerId.PRELOAD && playerId != PlayerId.UNSET
            super.init(index, playerId, clock)
        }

        override fun getCapabilities(): RendererCapabilities = capabilities
    }

    fun recordError(error: ExoPlaybackException): Boolean {
        if (error.rendererName != "MediaCodecVideoRenderer") return false
        val current = session ?: return false
        if (!isCurrent(current) || player.isCurrentMediaItemLive) return false
        val signature = error.rendererFormat?.let(::formatSignature) ?: return false
        val failedDecoder = (error.cause as? MediaCodecRenderer.DecoderInitializationException)?.codecInfo?.name ?: decoder
        if (failedDecoder == null || current.candidates[signature] != failedDecoder) return false
        remember(cacheKey(failedDecoder, signature), false)
        return true
    }

    override fun onVideoDecoderInitialized(time: AnalyticsListener.EventTime, name: String, timestampMs: Long, durationMs: Long) {
        decoder = name
        firstFrame = false
        finished = false
        resetWindow()
    }

    override fun onVideoInputFormatChanged(time: AnalyticsListener.EventTime, format: Format, reuse: DecoderReuseEvaluation?) {
        firstFrame = false
        finished = false
        resetWindow()
    }

    override fun onRenderedFirstFrame() {
        firstFrame = true
        resetWindow()
    }

    override fun onSurfaceSizeChanged(width: Int, height: Int) = resetWindow()
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = resetWindow()
    override fun onPlaybackStateChanged(state: Int) = resetWindow()
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = resetWindow()
    override fun onPlaybackParametersChanged(parameters: PlaybackParameters) = resetWindow()

    private fun resetWindow() {
        window.reset()
        arm()
    }

    private fun arm() {
        handler.removeCallbacks(poll)
        if (session?.candidates?.isNotEmpty() == true && decoder != null && !finished && player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        ) handler.postDelayed(poll, 500)
    }

    private fun sample() {
        val current = session ?: return
        val name = decoder ?: return
        val format = player.videoFormat ?: return
        val signature = formatSignature(format) ?: return
        if (!isCurrent(current) || current.candidates[signature] != name) return
        val key = cacheKey(name, signature)
        val counters = player.videoDecoderCounters ?: return
        val surface = player.surfaceSize
        val playing = player.isPlaying
        val valid = player.playWhenReady && player.playbackParameters.speed == 1f &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            !player.isCurrentMediaItemLive && surface.width > 0 && surface.height > 0 &&
            player.totalBufferedDuration >= 2_000 &&
            (playing || (!firstFrame && player.playbackState == Player.STATE_BUFFERING))
        if (!valid) {
            resetWindow()
            return
        }
        counters.ensureUpdated()
        val pending = counters.queuedInputBufferCount - counters.renderedOutputBufferCount -
            counters.skippedOutputBufferCount - (counters.droppedBufferCount - counters.droppedInputBufferCount)
        val observation = VideoDecodeTrialWindow.Sample(SystemClock.elapsedRealtime(), player.currentPosition,
            counters.renderedOutputBufferCount, counters.droppedBufferCount, counters.queuedInputBufferCount, pending)
        when (window.sample(observation, format.frameRate, playing)) {
            VideoDecodeTrialWindow.Result.WAIT -> arm()
            VideoDecodeTrialWindow.Result.VERIFIED -> {
                finished = true
                val cached = results.getLong(key, 0) > 0
                if (!cached) remember(key, true)
                DiagnosticLog.record("exo-video", "hdr10TrialVerified decoder=$name cached=$cached")
            }
            VideoDecodeTrialWindow.Result.FAILED -> {
                finished = true
                DiagnosticLog.record("exo-video", "hdr10TrialOutputStalled decoder=$name")
                // Invoke the owner's normal video-decoder recovery on the application looper.
                listener.onPlayerError(ExoPlaybackException.createForRenderer(
                    IllegalStateException("HDR10 compatibility trial did not sustain video output"),
                    "MediaCodecVideoRenderer", C.INDEX_UNSET, format, C.FORMAT_EXCEEDS_CAPABILITIES,
                    null, false, PlaybackException.ERROR_CODE_DECODING_FAILED,
                ))
            }
        }
    }

    private fun isCurrent(session: Session): Boolean {
        val active = player.currentMediaItem ?: return false
        // The preload handoff may reuse the same source with earlier presentation metadata.
        return active.mediaId == session.item.mediaId && active.localConfiguration == session.item.localConfiguration
    }

    private fun cacheKey(decoder: String, signature: String) = "${Build.FINGERPRINT}|$decoder|$signature"

    private fun isRejected(key: String): Boolean {
        val value = results.getLong(key, 0)
        return value < 0 && System.currentTimeMillis() + value in 0L until RETRY_MS
    }

    private fun remember(key: String, passed: Boolean) = synchronized(results) {
        val time = System.currentTimeMillis()
        val edit = results.edit()
        val others = results.all.entries.filter { it.key != key }
        if (others.size >= MAX_RESULTS) {
            others.sortedBy { kotlin.math.abs(it.value as? Long ?: 0) }
                .take(others.size - MAX_RESULTS + 1).forEach { edit.remove(it.key) }
        }
        edit.putLong(key, if (passed) time else -time).apply()
    }

    companion object {
        private const val MAX_RESULTS = 32
        private const val MAX_CANDIDATES = 16
        private const val RETRY_MS = 24 * 60 * 60 * 1_000L

        fun isHardwareCapabilityMismatch(support: Int): Boolean =
            RendererCapabilities.getFormatSupport(support) == C.FORMAT_EXCEEDS_CAPABILITIES &&
                RendererCapabilities.getHardwareAccelerationSupport(support) == RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED

        fun isProgressive(extension: String?, mime: String?): Boolean = when (mime) {
            MimeTypes.VIDEO_MP4, MimeTypes.VIDEO_MATROSKA, "video/quicktime" -> true
            null -> extension == "mp4" || extension == "mkv" || extension == "mov" || extension == "m4v"
            else -> false
        }

        private fun hdr10Level(format: Format): Int? {
            if (format.sampleMimeType != MimeTypes.VIDEO_H265 || format.drmInitData != null ||
                format.width <= 0 || format.height <= 0 || !format.frameRate.isFinite() || format.frameRate < 1f ||
                format.colorInfo?.colorTransfer != C.COLOR_TRANSFER_ST2084
            ) return null
            val profile = CodecSpecificDataUtil.getMediaCodecProfileAndLevel(format) ?: return null
            return profile.level.takeIf { profile.profile == CodecProfileLevel.HEVCProfileMain10HDR10 }
        }

        fun allowsMain10Fallback(format: Format, main10Level: Int?, declaresHdr10: Boolean): Boolean {
            val level = hdr10Level(format) ?: return false
            return !declaresHdr10 && main10Level != null && main10Level >= level
        }

        private fun formatSignature(format: Format): String? {
            val level = hdr10Level(format) ?: return null
            val color = format.colorInfo ?: return null
            return "hevc-hdr10|$level|${format.width}x${format.height}@${format.frameRate}|" +
                "${format.averageBitrate}:${format.peakBitrate}|${color.lumaBitdepth}:${color.chromaBitdepth}:${color.colorSpace}"
        }
    }
}
