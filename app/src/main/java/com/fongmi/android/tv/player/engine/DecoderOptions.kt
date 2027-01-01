package com.fongmi.android.tv.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.fongmi.android.tv.App
import com.fongmi.android.tv.player.mpv.MpvDecoderOptions
import com.fongmi.android.tv.setting.PlayerSetting

/** Generated for the selected track, including the format of a failed renderer after Exo clears tracks. */
data class DecoderOptions(val modes: List<DecoderMode>, val names: List<String>) {
    fun accepts(choice: DecoderChoice): Boolean = choice.mode in modes &&
        (choice.name.isEmpty() || (choice.mode == DecoderMode.AUTO && choice.name in names))

    companion object {
        @JvmField val EMPTY = DecoderOptions(emptyList(), emptyList())

        @JvmStatic fun forPlayer(player: Player, engine: Int, type: Int): DecoderOptions {
            if (type != C.TRACK_TYPE_VIDEO && type != C.TRACK_TYPE_AUDIO) return EMPTY
            if (engine == PlayerSetting.ENGINE_MPV) {
                val modes = mutableListOf(DecoderMode.AUTO)
                if (MpvDecoderOptions.hasNativeModes(type)) {
                    modes.add(DecoderMode.HARDWARE)
                    if (type == C.TRACK_TYPE_AUDIO) modes.add(DecoderMode.SOFTWARE)
                    modes.add(DecoderMode.FFMPEG)
                }
                return DecoderOptions(modes, if (MpvDecoderOptions.hasNativeModes(type)) MpvDecoderOptions.names(type) else emptyList())
            }
            val format = selectedFormat(player, type) ?: return DecoderOptions(listOf(DecoderMode.AUTO), emptyList())
            val protected = format.cryptoType != C.CRYPTO_TYPE_NONE || format.drmInitData != null
            val canName = !protected && format.sampleMimeType != null
            val decoders = if (!canName) emptyList() else try {
                MediaCodecSelector.DEFAULT.getDecoderInfos(format.sampleMimeType!!, false, false)
                    .filter { info -> info.isFormatSupported(App.get(), format) }
                    .distinctBy { it.name }
            } catch (_: MediaCodecUtil.DecoderQueryException) {
                emptyList()
            } catch (_: RuntimeException) {
                emptyList()
            }
            val modes = mutableListOf(DecoderMode.AUTO)
            if (decoders.any { it.hardwareAccelerated }) modes.add(DecoderMode.HARDWARE)
            if (decoders.any { it.softwareOnly }) modes.add(DecoderMode.SOFTWARE)
            if (!protected && supportsFfmpeg(player, format, type)) modes.add(DecoderMode.FFMPEG)
            return DecoderOptions(modes, decoders.map { it.name })
        }

        private fun selectedFormat(player: Player, type: Int): Format? {
            val failed = (player.playerError as? ExoPlaybackException)?.rendererFormat
            if (failed != null && MimeTypes.getTrackType(failed.sampleMimeType) == type) return failed
            if (player is ExoPlayer) {
                val current = if (type == C.TRACK_TYPE_AUDIO) player.audioFormat else player.videoFormat
                if (current != null) return current
            }
            for (group in player.currentTracks.groups) {
                if (group.type != type) continue
                for (index in 0 until group.length) if (group.isTrackSelected(index)) return group.getTrackFormat(index)
            }
            return null
        }

        // The FFmpeg extension is optional in builds without the Media3 composite.
        private fun supportsFfmpeg(player: Player, format: Format, type: Int): Boolean {
            if (player !is ExoPlayer) return false
            val name = if (type == C.TRACK_TYPE_AUDIO) "FfmpegAudioRenderer" else "FfmpegVideoRenderer"
            return try {
                (0 until player.rendererCount).any { index ->
                    val renderer = player.getRenderer(index)
                    renderer.name == name && RendererCapabilities.getFormatSupport(
                        renderer.capabilities.supportsFormat(format)
                    ) == C.FORMAT_HANDLED
                }
            } catch (_: ExoPlaybackException) {
                false
            } catch (_: LinkageError) {
                false
            }
        }

        @JvmStatic fun canRetry(error: PlaybackException?, type: Int): Boolean {
            if (error == null) return true
            val format = (error as? ExoPlaybackException)?.rendererFormat
            if (format != null && MimeTypes.getTrackType(format.sampleMimeType) != type) return false
            return when (error.errorCode) {
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> true
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED -> type == C.TRACK_TYPE_AUDIO
                else -> false
            }
        }
    }
}
